"""Shared workspace utilities.

Per-framework workspace population (which files get copied for the agent
vs the grader) lives on the adapter; this module just provides the
ignore filter and the workspace-root helper that everyone agrees on.
"""
from __future__ import annotations

import shutil
from pathlib import Path

from .docker_ops import log

# Directory/file names we never copy into a sandboxed workspace.
_DIRTY_DIRNAMES = frozenset({
    "build", ".gradle", ".kotlin", ".idea",
    "target", ".mvn",                       # Maven
    "__pycache__", ".venv", ".pytest_cache", # Python
    ".vscode",
    "results", ".eval-workspaces",
})


def ignore_dirty(_src: str, names: list[str]) -> list[str]:
    """For use with shutil.copytree's `ignore=` parameter."""
    return [n for n in names if n in _DIRTY_DIRNAMES or n.endswith(".iml")]


def workspaces_root(repo_root: Path) -> Path:
    """Where per-run sandboxes get materialised. Per-framework so concurrent
    benches don't fight over the same temp dir."""
    return repo_root / ".eval-workspaces"


def copy_skill_into_workspace(workspace: Path, skill_src: Path) -> Path:
    """Channel-1 workspace copy at `<workspace>/.skill/<skill-name>/`."""
    skill_dst = workspace / ".skill" / skill_src.name
    shutil.copytree(skill_src, skill_dst, ignore=ignore_dirty)
    log(f"copied skill into workspace: {skill_dst.relative_to(workspace)}")
    return skill_dst


def copy_docs_into_workspace(workspace: Path, docs_src: Path) -> Path:
    """`--with-docs` plain folder copy at `<workspace>/<docs-name>/`.

    No SKILL.md required, no auto-discovery, no CLI hook. Surfaced only via
    the prompt hint.
    """
    docs_dst = workspace / docs_src.name
    shutil.copytree(docs_src, docs_dst, ignore=ignore_dirty)
    log(f"copied docs into workspace: {docs_dst.relative_to(workspace)}")
    return docs_dst