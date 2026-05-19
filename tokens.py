#!/usr/bin/env python3
"""
Total uncached input tokens for a benchmark run.

For each task subdir under <run_dir>, finds the transcript JSONL and takes
the LAST entry with a usage block. Sums across tasks.

Auto-detects format:
  - Claude Code:  <task>/claude_thinking/tmp_claude.out.jsonl
                  last entry has top-level "usage" with
                  input_tokens, cache_creation_input_tokens,
                  cache_read_input_tokens, output_tokens
                  uncached_input = input_tokens + cache_creation_input_tokens

  - Codex:        <task>/codex_thinking/*.jsonl
                  last entry with payload.type=="token_count"; use
                  info.total_token_usage with input_tokens (includes cache),
                  cached_input_tokens, output_tokens
                  uncached_input = input_tokens - cached_input_tokens

Usage:
    ./tokens.py <run_dir> [--include-demo]
"""
import json
import sys
from pathlib import Path


def claude_usage(jsonl: Path):
    """Return (uncached_input, cache_read, output) from last usage entry."""
    last = None
    with jsonl.open() as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                obj = json.loads(line)
            except json.JSONDecodeError:
                continue
            if isinstance(obj, dict) and "usage" in obj and isinstance(obj["usage"], dict):
                u = obj["usage"]
                if "input_tokens" in u:
                    last = u
    if last is None:
        return None
    inp = last.get("input_tokens", 0)
    cc = last.get("cache_creation_input_tokens", 0)
    cr = last.get("cache_read_input_tokens", 0)
    out = last.get("output_tokens", 0)
    return (inp + cc, cr, out)


def codex_usage(jsonl: Path):
    last = None
    with jsonl.open() as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                obj = json.loads(line)
            except json.JSONDecodeError:
                continue
            payload = obj.get("payload") if isinstance(obj, dict) else None
            if isinstance(payload, dict) and payload.get("type") == "token_count":
                info = payload.get("info", {})
                tot = info.get("total_token_usage")
                if isinstance(tot, dict):
                    last = tot
    if last is None:
        return None
    inp = last.get("input_tokens", 0)
    cached = last.get("cached_input_tokens", 0)
    out = last.get("output_tokens", 0)
    return (inp - cached, cached, out)


def task_tokens(task_dir: Path):
    """Return (uncached_input, cache_read_or_cached, output, source_path) or None."""
    cc_dir = task_dir / "claude_thinking"
    if cc_dir.is_dir():
        jl = cc_dir / "tmp_claude.out.jsonl"
        if not jl.exists():
            jls = sorted(cc_dir.glob("*.jsonl"))
            if jls:
                jl = jls[-1]
        if jl.exists():
            r = claude_usage(jl)
            if r is not None:
                return (*r, jl)

    cx_dir = task_dir / "codex_thinking"
    if cx_dir.is_dir():
        jls = sorted(cx_dir.glob("*.jsonl"))
        if jls:
            jl = jls[-1]
            r = codex_usage(jl)
            if r is not None:
                return (*r, jl)

    return None


def main():
    args = sys.argv[1:]
    if not args:
        print("usage: tokens.py <run_dir> [--include-demo]", file=sys.stderr)
        sys.exit(1)

    run_dir = Path(args[0])
    include_demo = "--include-demo" in args[1:]

    task_dirs = sorted(
        p for p in run_dir.iterdir()
        if p.is_dir() and (p / "claude_thinking").is_dir() or (p / "codex_thinking").is_dir()
    )
    if not task_dirs:
        print(f"no task subdirs with transcripts under {run_dir}", file=sys.stderr)
        sys.exit(1)

    total_uncached = 0
    total_cached = 0
    total_output = 0
    rows = []

    for td in task_dirs:
        if td.name == "00-demo" and not include_demo:
            continue
        result = task_tokens(td)
        if result is None:
            rows.append((td.name, None, None, None, "no usage entry"))
            continue
        uncached, cached, output, path = result
        total_uncached += uncached
        total_cached += cached
        total_output += output
        rows.append((td.name, uncached, cached, output, ""))

    width = max(len(name) for name, *_ in rows)
    for name, uncached, cached, output, note in rows:
        if uncached is None:
            print(f"  {name:<{width}}  -- {note}")
        else:
            print(f"  {name:<{width}}  uncached={uncached:>10}  cached={cached:>10}  output={output:>8}")
    n_ok = sum(1 for r in rows if r[1] is not None)
    print(
        f"\ntasks={n_ok}  uncached_input={total_uncached}  "
        f"cached={total_cached}  output={total_output}"
    )


if __name__ == "__main__":
    main()