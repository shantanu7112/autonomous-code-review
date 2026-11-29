"""Builds and runs hardened `docker run` invocations for untrusted code.

Design rules (see docs/security/sandbox.md):
- Commands come from an allowlist of profiles, never from LLM output.
- No network, no capabilities, non-root, read-only rootfs, resource limits, hard timeout.
- Docker socket is never mounted. Ordinary containers are NOT a sufficient boundary for hostile
  code in production: use gVisor/Kata or ephemeral VMs there.
"""
from __future__ import annotations

import os
import subprocess
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path

COMMAND_PROFILES: dict[str, list[str]] = {
    "maven-test": ["mvn", "-B", "-o", "test"],  # -o: offline; dependencies pre-cached in the image
    "pytest": ["pytest", "-q", "-p", "no:cacheprovider"],
}


@dataclass(frozen=True)
class SandboxLimits:
    cpus: float = 1.0
    memory: str = "512m"
    pids: int = 256
    timeout_s: int = 300
    tmpfs_size: str = "256m"


@dataclass
class SandboxResult:
    execution_id: str
    exit_code: int | None
    timed_out: bool
    duration_ms: int
    stdout: str = ""
    stderr: str = ""
    command: list[str] = field(default_factory=list)


def build_docker_command(
    image: str, workspace: str, profile: str, execution_id: str, limits: SandboxLimits = SandboxLimits()
) -> list[str]:
    if not workspace or not workspace.strip():
        raise ValueError("Workspace path cannot be empty")
    if workspace.startswith("-"):
        raise ValueError("Workspace path cannot start with '-'")
    if os.path.islink(workspace):
        raise ValueError("Workspace path cannot be a symlink")
    if profile not in COMMAND_PROFILES:
        raise ValueError(f"Unknown command profile: {profile!r}")

    normalized_workspace = str(Path(workspace).resolve())

    return [
        "docker", "run", "--rm",
        "--name", f"sbx-{execution_id}",
        "--network", "none",
        "--read-only",
        "--cap-drop", "ALL",
        "--security-opt", "no-new-privileges",
        "--user", "10001:10001",
        "--cpus", str(limits.cpus),
        "--memory", limits.memory,
        "--memory-swap", limits.memory,
        "--pids-limit", str(limits.pids),
        "--tmpfs", f"/tmp:rw,noexec,nosuid,size={limits.tmpfs_size}",
        "-v", f"{normalized_workspace}:/workspace:rw",
        "-w", "/workspace",
        image,
        *COMMAND_PROFILES[profile],
    ]


def run_sandboxed(
    image: str, workspace: str, profile: str, limits: SandboxLimits = SandboxLimits()
) -> SandboxResult:
    execution_id = uuid.uuid4().hex[:12]
    cmd = build_docker_command(image, workspace, profile, execution_id, limits)
    start = time.monotonic()
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=limits.timeout_s, check=False)
        return SandboxResult(execution_id, proc.returncode, False, int((time.monotonic() - start) * 1000),
                             proc.stdout, proc.stderr, cmd)
    except subprocess.TimeoutExpired:
        subprocess.run(["docker", "rm", "-f", f"sbx-{execution_id}"], capture_output=True, check=False)
        return SandboxResult(execution_id, None, True, int((time.monotonic() - start) * 1000), command=cmd)
