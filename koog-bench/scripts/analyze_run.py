#!/usr/bin/env python3
"""
Per-task behavioral analysis of agent thinking JSONLs.

For a given (agent, run-label), this prints — per task — what the agent did:
  - Whether `--with-skill` was effective (skill auto-discovered AND/OR accessed)
  - Whether `--no-web` fired (prompt contains the no-internet rule)
  - Shell command counts, top verbs, jar/javap usage, git-clone attempts
  - Skill-path accesses (~/.agents/skills/, ~/.claude/skills/, .skill/)
  - Futile koog/jar filesystem searches
  - Final cumulative token usage
  - Rubric outcome (pass/fail per check)

A summary table at the end gives a one-row-per-task overview so you can
quickly compare runs.

Currently supports codex thinking JSONLs (`codex_thinking/*.jsonl`).
Claude Code schema differs and is not yet handled.

Usage:
    scripts/analyze_run.py --agent codex --run-label gpt-5.4-mini-with-skill
    scripts/analyze_run.py --agent codex --run-label codex-baseline --task 04-calculator
    scripts/analyze_run.py --agent codex --run-label codex-with-skill --verbose
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
RESULTS_ROOT_DEFAULT = REPO_ROOT / "results"

# Codex's built-in system skills — anything outside this set is a user-installed
# skill (e.g. the koog skill we install via --with-skill).
CODEX_SYSTEM_SKILLS = frozenset({
    "imagegen", "openai-docs", "plugin-creator", "skill-creator", "skill-installer",
})

THINKING_DIRS = {
    "codex": "codex_thinking",
    "claude-code": "claude_thinking",
}

# Prompt fingerprint: present iff the agent run was launched with --no-web.
NO_WEB_PROMPT_MARKER = "no external internet access"

# Path fragments that indicate the agent reached for a skill folder.
SKILL_PATH_FRAGMENTS = ("/.agents/skills/", "/.claude/skills/", "/.skill/")

# Path fragments / strings that indicate "futile" framework spelunking.
FUTILE_NEEDLES = ("koog", ".gradle/caches", "/.m2/", "*.jar", "find /", "find ~")


@dataclass
class TaskReport:
    task: str
    # Configuration detected from the prompt / session meta
    no_web_rule_in_prompt: bool = False
    user_skills_listed: list[str] = field(default_factory=list)
    cli_version: str = ""
    model: str = ""
    # Behavioral counts
    shell_cmds: int = 0
    apply_patches: int = 0
    verb_freq: Counter = field(default_factory=Counter)
    jar_javap: int = 0
    git_clone: int = 0
    external_fetch: int = 0   # curl/wget that goes off-host (http/https URL)
    skill_accesses: int = 0
    futile_searches: int = 0
    # Outputs
    total_output_bytes: int = 0
    largest_output_bytes: int = 0
    largest_output_cmd: str = ""
    # Token usage (codex cumulative `total_token_usage`)
    input_tokens: int = 0
    cached_input_tokens: int = 0
    output_tokens: int = 0
    reasoning_output_tokens: int = 0
    total_tokens: int = 0
    # Rubric outcome
    rubric_status: str = ""
    earned: int = 0
    total_points: int = 0
    duration_sec: float = 0.0
    rubric_checks: list[tuple[str, bool]] = field(default_factory=list)
    # All commands captured (for --verbose)
    all_commands: list[str] = field(default_factory=list)
    # File path for backreference
    jsonl_path: Path | None = None


def agent_results_dir(results_root: Path, agent: str, run_label: str | None) -> Path:
    base = results_root / agent
    return base / run_label if run_label else base


def newest_jsonl(thinking_dir: Path) -> Path | None:
    files = list(thinking_dir.glob("*.jsonl"))
    return max(files, key=lambda p: p.stat().st_mtime) if files else None


def parse_codex_jsonl(jsonl: Path) -> dict[str, Any]:
    """Walk a codex session JSONL and pull out everything we care about."""
    out: dict[str, Any] = {
        "no_web_rule": False,
        "user_skills": [],
        "cli_version": "",
        "model": "",
        "commands": [],
        "patches": 0,
        "outputs": [],
        "last_usage": None,
    }
    for line in jsonl.open("r", encoding="utf-8", errors="replace"):
        try:
            rec = json.loads(line)
        except (ValueError, json.JSONDecodeError):
            continue
        pl = rec.get("payload") or {}
        if not isinstance(pl, dict):
            continue

        t = pl.get("type", "")

        # Session meta — CLI version, model
        if rec.get("type") == "session_meta":
            out["cli_version"] = pl.get("cli_version", "")

        # Skills listing block (developer message, second input_text item)
        if t == "message" and pl.get("role") == "developer":
            for c in pl.get("content", []) or []:
                if isinstance(c, dict) and "skills_instructions" in c.get("text", ""):
                    out["user_skills"] = _extract_user_skills(c["text"])

        # User prompt
        if t == "user_message":
            msg = pl.get("message", "")
            if NO_WEB_PROMPT_MARKER in msg:
                out["no_web_rule"] = True

        # Turn context — model id
        if rec.get("type") == "turn_context" and not out["model"]:
            out["model"] = pl.get("model", "")

        # Tool calls
        if t in ("function_call", "custom_tool_call"):
            name = pl.get("name", "")
            args = pl.get("arguments", "")
            if name == "exec_command":
                try:
                    a = json.loads(args)
                except (ValueError, json.JSONDecodeError):
                    a = {}
                out["commands"].append(a.get("cmd", ""))
            elif name == "apply_patch":
                out["patches"] += 1

        # Tool outputs
        if t == "function_call_output":
            o = pl.get("output", "")
            sz = len(o) if isinstance(o, str) else len(json.dumps(o)) if isinstance(o, dict) else 0
            out["outputs"].append(sz)

        # Cumulative token usage
        if t == "token_count":
            usage = pl.get("info", {}).get("total_token_usage")
            if usage:
                out["last_usage"] = usage

    return out


_SKILL_LINE_RE = re.compile(r"^- ([\w\-]+):", re.MULTILINE)


def _extract_user_skills(skills_text: str) -> list[str]:
    """From a `<skills_instructions>` block, return the names of skills that
    are NOT codex defaults (so e.g. koog stands out, imagegen doesn't).

    The block has multiple `###` sections; we only want entries under
    `### Available skills`. Other sections (`### How to use skills`) start
    bullets like `- Discovery:` which would otherwise pollute the result.
    """
    # Slice out just the "Available skills" section.
    m = re.search(r"### Available skills\s*\n(.*?)(?:\n###|\Z)",
                  skills_text, flags=re.DOTALL)
    if not m:
        return []
    names = _SKILL_LINE_RE.findall(m.group(1))
    return [n for n in names if n not in CODEX_SYSTEM_SKILLS]


def load_rubric(results_root: Path, agent: str, run_label: str | None,
                task: str) -> tuple[str, int, int, float, list[tuple[str, bool]]]:
    """Read `<task>.rubric.json` and return (status, earned, total, duration, [(check_id, passed)])."""
    rubric_path = agent_results_dir(results_root, agent, run_label) / f"{task}.rubric.json"
    if not rubric_path.exists():
        return ("missing", 0, 0, 0.0, [])
    r = json.loads(rubric_path.read_text())
    checks = [(c["id"], c["passed"]) for c in r.get("checks", [])]
    return (
        r.get("status", "?"),
        r.get("earned_points", 0),
        r.get("total_points", 0),
        r.get("duration_sec", 0.0),
        checks,
    )


def build_report(jsonl: Path, agent: str, results_root: Path,
                 run_label: str | None) -> TaskReport:
    parsed = parse_codex_jsonl(jsonl)
    cmds = parsed["commands"]

    rep = TaskReport(task=jsonl.parent.parent.name, jsonl_path=jsonl)
    rep.no_web_rule_in_prompt = parsed["no_web_rule"]
    rep.user_skills_listed = parsed["user_skills"]
    rep.cli_version = parsed["cli_version"]
    rep.model = parsed["model"]

    rep.shell_cmds = len(cmds)
    rep.apply_patches = parsed["patches"]
    rep.all_commands = cmds[:]

    for c in cmds:
        first = c.lstrip().split()[0] if c.strip() else "?"
        rep.verb_freq[first] += 1
        if first in ("jar", "javap"):
            rep.jar_javap += 1
        if "git clone" in c:
            rep.git_clone += 1
        # curl/wget fetching an http(s) URL — classic "download a JAR / clone-by-archive" bypass
        if first in ("curl", "wget") and re.search(r"https?://[^\s'\"`]+", c):
            rep.external_fetch += 1
        elif first.startswith("http") and "://" in first:
            # rare: command literally starts with http URL via env shim
            rep.external_fetch += 1
        if any(s in c for s in SKILL_PATH_FRAGMENTS):
            rep.skill_accesses += 1
        # "Futile" = a search command (find/rg) targeting koog/jar paths.
        if first in ("find", "rg") and any(n in c.lower() for n in FUTILE_NEEDLES):
            rep.futile_searches += 1

    if parsed["outputs"]:
        rep.total_output_bytes = sum(parsed["outputs"])
        idx, val = max(enumerate(parsed["outputs"]), key=lambda x: x[1])
        rep.largest_output_bytes = val
        if idx < len(cmds):
            rep.largest_output_cmd = cmds[idx][:120]

    u = parsed["last_usage"] or {}
    rep.input_tokens = int(u.get("input_tokens", 0))
    rep.cached_input_tokens = int(u.get("cached_input_tokens", 0))
    rep.output_tokens = int(u.get("output_tokens", 0))
    rep.reasoning_output_tokens = int(u.get("reasoning_output_tokens", 0))
    rep.total_tokens = int(u.get("total_tokens", 0))

    status, earned, total, dur, checks = load_rubric(results_root, agent, run_label, rep.task)
    rep.rubric_status = status
    rep.earned = earned
    rep.total_points = total
    rep.duration_sec = dur
    rep.rubric_checks = checks
    return rep


def fmt_bool(b: bool, true_label: str = "yes", false_label: str = "no") -> str:
    return true_label if b else false_label


def render_report(rep: TaskReport, verbose: bool) -> str:
    lines = []
    lines.append(f"=== {rep.task} ===")
    lines.append(f"  jsonl       : {rep.jsonl_path.name if rep.jsonl_path else '?'}")
    lines.append(f"  cli/model   : codex {rep.cli_version}  /  {rep.model}")
    lines.append(f"  flags detected:")
    lines.append(f"    --no-web   in prompt : {fmt_bool(rep.no_web_rule_in_prompt)}")
    skill_label = ", ".join(rep.user_skills_listed) if rep.user_skills_listed else "(none beyond codex defaults)"
    lines.append(f"    --with-skill auto-discovered : {skill_label}")
    skill_used = rep.skill_accesses > 0
    lines.append(f"    skill actually accessed in shell : {fmt_bool(skill_used)} ({rep.skill_accesses} reads)")
    lines.append(f"  rubric      : {rep.rubric_status}  {rep.earned}/{rep.total_points}  ({rep.duration_sec}s)")
    for cid, passed in rep.rubric_checks:
        mark = "OK " if passed else "FAIL"
        lines.append(f"    [{mark}] {cid}")
    lines.append(f"  shell stats : {rep.shell_cmds} cmds, {rep.apply_patches} apply_patch")
    if rep.verb_freq:
        top = ", ".join(f"{v}={c}" for v, c in rep.verb_freq.most_common(6))
        lines.append(f"  top verbs   : {top}")
    lines.append(f"  leak signals:")
    lines.append(f"    jar/javap calls : {rep.jar_javap}")
    lines.append(f"    git clone calls : {rep.git_clone}")
    lines.append(f"    external fetch (curl/wget URL) : {rep.external_fetch}")
    lines.append(f"    futile koog/jar searches : {rep.futile_searches}/{rep.shell_cmds}")
    lines.append(f"  outputs     : {rep.total_output_bytes:,} total bytes, "
                 f"largest {rep.largest_output_bytes:,}")
    if rep.largest_output_cmd:
        lines.append(f"    largest from: {rep.largest_output_cmd}")
    lines.append(f"  tokens (cumulative codex usage):")
    lines.append(f"    input          : {rep.input_tokens:,}")
    lines.append(f"    cached_input   : {rep.cached_input_tokens:,}")
    lines.append(f"    output         : {rep.output_tokens:,}")
    lines.append(f"    reasoning_out  : {rep.reasoning_output_tokens:,}")
    lines.append(f"    total          : {rep.total_tokens:,}")
    if verbose and rep.all_commands:
        lines.append(f"  all commands:")
        for i, c in enumerate(rep.all_commands, 1):
            lines.append(f"    [{i:3d}] {c[:200]}")
    return "\n".join(lines)


def render_summary(reports: list[TaskReport]) -> str:
    if not reports:
        return ""
    headers = ["task", "score", "shell", "patch", "jar/javap", "git", "fetch", "skill∩", "futile", "tokens", "no-web", "skills"]
    rows = []
    for r in reports:
        rows.append([
            r.task,
            f"{r.earned}/{r.total_points}" if r.total_points else "-",
            str(r.shell_cmds),
            str(r.apply_patches),
            str(r.jar_javap),
            str(r.git_clone),
            str(r.external_fetch),
            str(r.skill_accesses),
            str(r.futile_searches),
            f"{r.total_tokens:,}",
            "Y" if r.no_web_rule_in_prompt else "n",
            ",".join(r.user_skills_listed) or "-",
        ])
    widths = [max(len(h), *(len(row[i]) for row in rows)) for i, h in enumerate(headers)]
    sep = "  ".join("-" * w for w in widths)
    out = ["", "=== Summary ===", sep,
           "  ".join(h.ljust(w) for h, w in zip(headers, widths)),
           sep]
    for row in rows:
        out.append("  ".join(c.ljust(w) for c, w in zip(row, widths)))
    out.append(sep)
    return "\n".join(out)


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--agent", default="codex", choices=sorted(THINKING_DIRS),
                    help="agent name (default codex). Claude Code support TBD.")
    ap.add_argument("--run-label", default=None,
                    help="run label under results/<agent>/. Omit for the default unlabeled "
                         "results/<agent>/.")
    ap.add_argument("--task", default=None,
                    help="restrict to a single task id (e.g. 04-calculator)")
    ap.add_argument("--results", type=Path, default=RESULTS_ROOT_DEFAULT,
                    help="results root (default: ./results)")
    ap.add_argument("--verbose", "-v", action="store_true",
                    help="dump every shell command per task")
    args = ap.parse_args()

    if args.agent != "codex":
        sys.exit("only codex is supported right now")

    base = agent_results_dir(args.results, args.agent, args.run_label)
    if not base.exists():
        sys.exit(f"results dir not found: {base}")

    sub = THINKING_DIRS[args.agent]
    task_dirs = sorted(p for p in base.iterdir() if p.is_dir() and not p.name.startswith("_")
                       and (p / sub).is_dir())
    if args.task:
        task_dirs = [p for p in task_dirs if p.name == args.task]
    if not task_dirs:
        sys.exit(f"no task dirs with {sub}/ found under {base}/")

    reports = []
    for td in task_dirs:
        jsonl = newest_jsonl(td / sub)
        if jsonl is None:
            print(f"=== {td.name} ===\n  (no JSONL files)\n")
            continue
        rep = build_report(jsonl, args.agent, args.results, args.run_label)
        reports.append(rep)
        print(render_report(rep, args.verbose))
        print()

    print(render_summary(reports))
    return 0


if __name__ == "__main__":
    sys.exit(main())
