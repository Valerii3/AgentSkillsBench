"""Host-side docker helpers + the --no-web /etc/hosts blackhole."""
from __future__ import annotations

import os
import shlex
import subprocess
from pathlib import Path

from .agents import AgentSpec

CONTAINER_USER = "dev"
DOCKER_OP_TIMEOUT = 30  # docker cp / stop / short execs

_REDACT_KEYS = ("API_KEY", "TOKEN", "SECRET")


def log(msg: str) -> None:
    print(f"[eval] {msg}", flush=True)


def _redact_for_log(token: str) -> str:
    """Redact `-e VAR=secret` style tokens so API keys don't land in stdout/logs."""
    if "=" in token:
        name, _, value = token.partition("=")
        if any(k in name.upper() for k in _REDACT_KEYS) and value:
            return f"{name}=***REDACTED***"
    return token


def run(cmd: list[str], **kwargs) -> subprocess.CompletedProcess:
    """Run a host-side command; raises on failure unless check=False."""
    log("$ " + " ".join(shlex.quote(_redact_for_log(c)) for c in cmd))
    return subprocess.run(cmd, **kwargs)


def docker_image_exists(image: str) -> bool:
    r = subprocess.run(
        ["docker", "image", "inspect", image],
        capture_output=True,
    )
    return r.returncode == 0


def build_image(image_tag: str, dockerfile: Path, context_dir: Path) -> None:
    log(f"Building docker image '{image_tag}'...")
    run(
        ["docker", "build", "-t", image_tag, "-f", str(dockerfile), str(context_dir)],
        check=True,
    )


def stop_container(cid: str) -> None:
    log(f"stopping container {cid[:12]}")
    subprocess.run(["docker", "stop", cid], capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def docker_exec(cid: str, cmd: str, workspace_path: str,
                timeout: int = DOCKER_OP_TIMEOUT,
                capture: bool = True) -> subprocess.CompletedProcess:
    """Run a shell command inside the container as the dev user, in workspace_path."""
    full = ["docker", "exec", "-u", CONTAINER_USER, "-w", workspace_path,
            cid, "bash", "-lc", cmd]
    return subprocess.run(full, timeout=timeout, capture_output=capture, text=True)


def docker_cp_from(cid: str, src_in_container: str, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["docker", "cp", f"{cid}:{src_in_container}", str(dst)],
                   capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def write_run_log(path: Path, r: subprocess.CompletedProcess) -> None:
    """Save stdout + stderr of a CompletedProcess to a single log file."""
    path.write_text((r.stdout or "") + "\n--- stderr ---\n" + (r.stderr or ""))


# ---------------------------------------------------------------------------
# Container lifecycle
# ---------------------------------------------------------------------------

def start_container(
    *,
    name: str,
    image_tag: str,
    workspace_path: str,
    mount_source: Path,
    memory_limit: str,
    cache_mount: tuple[Path, str] | None,
    with_api_key: bool,
    agent: AgentSpec,
    skill_src: Path | None,
    forward_envs: bool,
) -> str:
    """Start a long-running container with `mount_source` bind-mounted at workspace_path.

    `cache_mount`, if set, is a (host_dir, container_path) pair for the
    framework's dependency cache (e.g. Gradle's ~/.gradle, Maven's ~/.m2).

    `skill_src`, if set, is the host path to the skill folder. It is bind-mounted
    read-only at agent.skill_install_path/<skill-name>/ when the agent has a
    non-empty skill_install_path. Channel 2 of the three-channel design.

    `forward_envs` controls whether we forward the agent's env-var prefixes
    (ANTHROPIC_*, OPENAI_*, ...) into the container. Grader containers don't
    need credentials, so they pass False.
    """
    cmd = [
        "docker", "run", "-d", "--rm",
        "--name", name,
        "-v", f"{mount_source}:{workspace_path}",
        "-w", workspace_path,
        # cap resources to keep one rogue task from eating the host
        "--cpus", "2",
        "--memory", memory_limit,
    ]
    if cache_mount is not None:
        host_dir, container_path = cache_mount
        host_dir.mkdir(exist_ok=True)
        cmd += ["-v", f"{host_dir}:{container_path}"]
    if skill_src and agent.skill_install_path:
        skill_target = f"{agent.skill_install_path}/{skill_src.name}"
        cmd += ["-v", f"{skill_src.resolve()}:{skill_target}:ro"]
        log(f"installing skill: {skill_src} → {skill_target} (auto-discovered by {agent.name})")
    if agent.host_config_mount:
        host_subdir, container_path = agent.host_config_mount
        host_path = Path.home() / host_subdir
        if host_path.exists():
            cmd += ["-v", f"{host_path}:{container_path}"]
            log(f"mounting host config: {host_path} → {container_path}")
        else:
            log(f"[warn] host config dir not found: {host_path} "
                f"(run `{agent.name} login` on host if the agent needs interactive auth)")
    if with_api_key:
        if not os.environ.get(agent.api_key_env):
            raise SystemExit(f"{agent.api_key_env} not set in env (use --skip-agent to bypass).")
    if forward_envs:
        # Forward every env var matching this agent's prefixes (e.g. ANTHROPIC_*,
        # OPENAI_*). Lets the user pin models without editing this script.
        for k, v in os.environ.items():
            if any(k.startswith(p) for p in agent.forward_env_prefixes):
                cmd += ["-e", f"{k}={v}"]
                if k != agent.api_key_env:
                    shown = "***REDACTED***" if any(s in k.upper() for s in _REDACT_KEYS) else v
                    log(f"forwarding env: {k}={shown}")
    cmd += [image_tag, "sleep", "infinity"]

    r = run(cmd, check=True, capture_output=True, text=True)
    cid = r.stdout.strip()
    log(f"container started: {cid[:12]} (name={name}, mount={mount_source})")
    return cid


# ---------------------------------------------------------------------------
# Optional egress block for the agent run
# ---------------------------------------------------------------------------
#
# When --no-web (or --web-allow-from-skill) is passed, the agent must not be
# able to `git clone` the framework's source from GitHub or fetch JARs
# directly from package mirrors. We blackhole the relevant hostnames in
# /etc/hosts (as root, so the dev user can't undo it). The model API
# hostnames (api.openai.com, api.anthropic.com) are NOT in this list, so the
# agent CLI itself keeps working.

# Framework-agnostic blocklist. Adapters extend this with their own
# package-mirror hosts (e.g. "packages.jetbrains.team" for Koog,
# "packages.spring.io" for Spring AI).
SHARED_BLOCKLIST_HOSTS: tuple[str, ...] = (
    # Code hosting (the git-clone leak we observed).
    "github.com", "www.github.com", "gist.github.com",
    "raw.githubusercontent.com", "codeload.github.com",
    "objects.githubusercontent.com",
    "gitlab.com", "www.gitlab.com",
    "bitbucket.org",
    "codeberg.org",
    "gitee.com",
    "sourceforge.net",
    # Generic dependency mirrors (in case the agent tries to curl a framework
    # JAR directly and `javap`/extract it). The grader container is unaffected.
    "repo1.maven.org",
    "repo.maven.apache.org",
    "jcenter.bintray.com",
    "jitpack.io",
)


def block_external_web(cid: str, extra_hosts: tuple[str, ...] = ()) -> None:
    """Append blackhole entries to /etc/hosts in the agent container so the
    agent can't reach popular code-hosting / dep-mirror domains. Performed
    as root; the unprivileged dev user the agent runs under can't revert it.
    Idempotent — a marker comment prevents double-appending."""
    hosts = SHARED_BLOCKLIST_HOSTS + tuple(extra_hosts)
    marker = "# bench --no-web blocklist"
    body = "\n".join(f"127.0.0.1 {h}" for h in hosts)
    payload = f"{marker}\n{body}\n"
    cmd = (
        f"grep -qF {shlex.quote(marker)} /etc/hosts || "
        f"printf %s {shlex.quote(payload)} >> /etc/hosts"
    )
    r = subprocess.run(
        ["docker", "exec", "-u", "root", cid, "bash", "-lc", cmd],
        capture_output=True, text=True, timeout=DOCKER_OP_TIMEOUT,
    )
    if r.returncode != 0:
        log(f"[warn] --no-web setup failed: {(r.stderr or r.stdout or '').strip()}")
    else:
        log(f"--no-web: blackholed {len(hosts)} domains in /etc/hosts")