"""Copy agent JSONL/trajectory artifacts from the container to host."""
from __future__ import annotations

from pathlib import Path

from .agents import AgentSpec
from .docker_ops import docker_exec, docker_cp_from, log


def collect_thinking_jsonls(cid: str, agent: AgentSpec, dst_dir: Path,
                            workspace_path: str) -> None:
    """Copy every *.jsonl session file from the agent's session dir to host.

    Per-agent quirks:
      - claude-code: also captures /tmp/claude.out (the teed stream-json output)
      - mini-swe-agent: no sessions dir; pulls /tmp/mini-trajectory.json
        (single file written via `mini -o`) and /tmp/mini.out (teed stdout).
    """
    copied = 0
    if agent.name == "claude-code":
        r = docker_exec(cid, "test -s /tmp/claude.out && printf yes || true", workspace_path)
        if r.stdout.strip() == "yes":
            dst_dir.mkdir(parents=True, exist_ok=True)
            docker_cp_from(cid, "/tmp/claude.out", dst_dir / "tmp_claude.out.jsonl")
            copied += 1

    if agent.name == "mini-swe-agent":
        # mini-swe-agent doesn't have a sessions dir; it writes a single
        # trajectory file at the path passed via -o, plus the teed stdout.
        for src in ("/tmp/mini-trajectory.json", "/tmp/mini.out"):
            r = docker_exec(cid, f"test -s {src} && printf yes || true", workspace_path)
            if r.stdout.strip() == "yes":
                dst_dir.mkdir(parents=True, exist_ok=True)
                docker_cp_from(cid, src, dst_dir / Path(src).name)
                copied += 1

    files: list[str] = []
    if agent.sessions_dir:
        r = docker_exec(cid, f"find {agent.sessions_dir} -name '*.jsonl' 2>/dev/null",
                        workspace_path)
        files = [f for f in r.stdout.splitlines() if f.strip()]
        if not files and copied == 0:
            log(f"no JSONL session files found in {agent.sessions_dir}")

    dst_dir.mkdir(parents=True, exist_ok=True)
    for f in files:
        # flatten path: replace / with _ for a unique destination filename
        flat = f.lstrip("/").replace("/", "_")
        docker_cp_from(cid, f, dst_dir / flat)
        copied += 1

    if copied:
        log(f"copied {copied} JSONL/session artifact(s) → {dst_dir}")