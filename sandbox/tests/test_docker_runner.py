import os
import subprocess
import sys
from pathlib import Path
from unittest.mock import MagicMock, patch

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from execution.docker_runner import SandboxLimits, build_docker_command, run_sandboxed


def cmd(profile="pytest", workspace="/tmp/ws"):
    return build_docker_command("img:1", workspace, profile, "abc123", SandboxLimits())


def test_every_hardening_flag_asserted():
    c = cmd()
    # 1. Network none
    assert c[c.index("--network") + 1] == "none"
    # 2. Cap-drop ALL
    assert c[c.index("--cap-drop") + 1] == "ALL"
    # 3. No new privileges
    assert c[c.index("--security-opt") + 1] == "no-new-privileges"
    # 4. Read-only root filesystem
    assert "--read-only" in c
    # 5. Non-root user
    assert c[c.index("--user") + 1] == "10001:10001"
    # 6. Memory and memory-swap limits equal (disabling swap)
    mem_idx = c.index("--memory")
    assert c[mem_idx + 1] == "512m"
    swap_idx = c.index("--memory-swap")
    assert c[swap_idx + 1] == "512m"
    # 7. Pids limit
    pids_idx = c.index("--pids-limit")
    assert c[pids_idx + 1] == "256"
    # 8. CPUs limit
    cpus_idx = c.index("--cpus")
    assert c[cpus_idx + 1] == "1.0"
    # 9. Tmpfs with noexec
    tmpfs_idx = c.index("--tmpfs")
    assert "noexec" in c[tmpfs_idx + 1]
    assert "nosuid" in c[tmpfs_idx + 1]


def test_no_privileged_no_docker_sock_no_extra_mounts():
    c = cmd()
    full_str = " ".join(c)
    assert "--privileged" not in full_str
    assert "docker.sock" not in full_str
    assert "host" not in c[c.index("--network") + 1]

    # Exactly one -v mount, and it must mount to /workspace:rw
    v_indices = [i for i, arg in enumerate(c) if arg == "-v"]
    assert len(v_indices) == 1
    mount_arg = c[v_indices[0] + 1]
    assert mount_arg.endswith(":/workspace:rw")


def test_unknown_and_shell_injection_profiles_rejected():
    with pytest.raises(ValueError, match="Unknown command profile"):
        cmd("unknown-profile")

    with pytest.raises(ValueError, match="Unknown command profile"):
        cmd("pytest; rm -rf /")

    with pytest.raises(ValueError, match="Unknown command profile"):
        cmd("$(whoami)")

    with pytest.raises(ValueError, match="Unknown command profile"):
        cmd("`id`")


def test_workspace_paths_validation_and_normalization(tmp_path):
    # 1. Leading '-' must be rejected to prevent flag injection
    with pytest.raises(ValueError, match="Workspace path cannot start with '-'"):
        build_docker_command("img:1", "-v /secret:/secret", "pytest", "123")

    with pytest.raises(ValueError, match="Workspace path cannot start with '-'"):
        build_docker_command("img:1", "--privileged", "pytest", "123")

    # 2. Path containing '..' is normalized
    parent_dir = tmp_path / "parent"
    child_dir = parent_dir / "child"
    child_dir.mkdir(parents=True)
    traversal_path = str(child_dir / ".." / "child")
    c = build_docker_command("img:1", traversal_path, "pytest", "123")
    mount_arg = c[c.index("-v") + 1]
    assert ".." not in mount_arg
    assert str(child_dir.resolve()) in mount_arg

    # 3. Path with spaces is preserved as a single safe argument
    spaced_dir = tmp_path / "path with spaces"
    spaced_dir.mkdir()
    c_spaced = build_docker_command("img:1", str(spaced_dir), "pytest", "123")
    mount_arg_spaced = c_spaced[c_spaced.index("-v") + 1]
    assert str(spaced_dir.resolve()) + ":/workspace:rw" == mount_arg_spaced

    # 4. Symlinks are rejected
    symlink_path = tmp_path / "symlink_dir"
    os.symlink(spaced_dir, symlink_path)
    with pytest.raises(ValueError, match="Workspace path cannot be a symlink"):
        build_docker_command("img:1", str(symlink_path), "pytest", "123")


def test_timeout_triggers_container_cleanup():
    with patch("subprocess.run") as mock_run:
        mock_run.side_effect = [
            subprocess.TimeoutExpired(cmd=["docker", "run"], timeout=5),
            MagicMock(returncode=0),
        ]

        result = run_sandboxed("img:1", "/tmp/ws", "pytest", SandboxLimits(timeout_s=5))

        assert result.timed_out is True
        assert result.exit_code is None
        assert mock_run.call_count == 2
        cleanup_call = mock_run.call_args_list[1][0][0]
        assert cleanup_call[:3] == ["docker", "rm", "-f"]
        assert cleanup_call[3] == f"sbx-{result.execution_id}"


def test_non_zero_exit_code_returned_as_data():
    with patch("subprocess.run") as mock_run:
        mock_run.return_value = MagicMock(
            returncode=2,
            stdout="pytest failed 2 tests",
            stderr="warning",
        )

        result = run_sandboxed("img:1", "/tmp/ws", "pytest")

        assert result.timed_out is False
        assert result.exit_code == 2
        assert "pytest failed 2 tests" in result.stdout
        assert result.stderr == "warning"


def test_docker_runtime_isolation_skipped_if_docker_unavailable():
    has_docker = False
    try:
        res = subprocess.run(["docker", "info"], check=False, capture_output=True, timeout=2)
        has_docker = (res.returncode == 0)
    except (subprocess.SubprocessError, OSError):
        has_docker = False

    if not has_docker:
        pytest.skip("Docker daemon not running in this environment - skipping live container test")

    res = subprocess.run(
        ["docker", "run", "--rm", "--network", "none", "alpine:latest", "ping", "-c", "1", "8.8.8.8"],
        check=False,
        capture_output=True,
    )
    assert res.returncode != 0
