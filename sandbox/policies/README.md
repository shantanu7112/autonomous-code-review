# Sandbox policies

Place seccomp profiles, gVisor (`runsc`) runtime configuration and egress allowlists here.
Dev uses hardened plain Docker flags (see `execution/docker_runner.py`).
Production must use gVisor, Kata Containers or ephemeral VMs.
