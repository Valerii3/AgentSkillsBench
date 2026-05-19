"""Background thread that prints what the agent is currently doing.

Polls the agent container periodically: checks the process is alive (pgrep)
and tails the newest JSONL session file to extract a one-line status. Works
end-to-end for agents that emit Claude Code's JSONL schema; for others it
falls back to raw tail output (still proves liveness).
"""
from __future__ import annotations

import json
import shlex
import subprocess
import sys
import threading

from .agents import AgentSpec
from .docker_ops import CONTAINER_USER, DOCKER_OP_TIMEOUT


def format_thinking_action(line: str) -> str | None:
    """Try to render one JSONL line from ~/.claude/projects/*.jsonl as a short status."""
    try:
        rec = json.loads(line)
    except (ValueError, json.JSONDecodeError):
        return None

    msg = rec.get("message") or {}
    for content in msg.get("content", []) or []:
        if not isinstance(content, dict):
            continue
        if content.get("type") == "tool_use":
            tool = content.get("name", "?")
            inp = content.get("input") or {}
            for hint_key in ("file_path", "path", "command", "pattern", "url"):
                if hint_key in inp:
                    val = str(inp[hint_key])
                    if len(val) > 80:
                        val = val[:77] + "..."
                    return f"{tool}({hint_key}={val})"
            return f"{tool}()"
        if content.get("type") == "text":
            text = (content.get("text") or "").strip().splitlines()
            if text:
                first = text[0][:80]
                return f"text: {first}"
    return None


class StatusPoller(threading.Thread):
    """Background thread that prints a one-line status of what the agent is doing.

    Currently only formats Claude Code's JSONL session schema; for other agents
    it still proves liveness (process is up) but prints the raw tail line.
    """

    def __init__(self, cid: str, agent: AgentSpec, interval: float = 5.0):
        super().__init__(daemon=True)
        self.cid = cid
        self.agent = agent
        self.interval = interval
        self._stop_event = threading.Event()

    def stop(self) -> None:
        self._stop_event.set()

    def _poll(self) -> str | None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return None
        # One docker exec: check the agent process is alive and tail newest JSONL.
        # `pgrep -x <name>` avoids matching the wrapping shell or paths containing the name.
        # `find -printf` avoids relying on bash globstar.
        cmd = (
            f"pgrep -x {shlex.quote(self.agent.process_name)} >/dev/null || exit 0; "
            f"find {self.agent.sessions_dir} -name '*.jsonl' -printf '%T@ %p\\n' 2>/dev/null "
            "| sort -nr | head -1 | cut -d' ' -f2- "
            '| xargs -r tail -n 1'
        )
        try:
            r = subprocess.run(
                ["docker", "exec", "-u", CONTAINER_USER, self.cid, "bash", "-lc", cmd],
                capture_output=True, text=True, timeout=DOCKER_OP_TIMEOUT,
            )
        except subprocess.TimeoutExpired:
            return None
        return r.stdout.strip() or None

    def run(self) -> None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return
        last_status = ""
        while not self._stop_event.is_set():
            line = self._poll()
            if line:
                # Claude's JSONL has structured fields; codex's currently doesn't,
                # so fall back to a truncated raw tail so the user still sees liveness.
                status = format_thinking_action(line) or line[:120]
            else:
                status = None
            if status and status != last_status:
                sys.stderr.write(f"\r[{self.agent.name}] {status:120s}")
                sys.stderr.flush()
                last_status = status
            self._stop_event.wait(self.interval)
        sys.stderr.write("\n")