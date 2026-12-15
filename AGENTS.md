# Multipath installation guide for coding agents

Read [AI_INSTALL.md](AI_INSTALL.md) and [SECURITY.md](SECURITY.md) first. Run commands from the repository root. Use the same reviewed revision and mode on both machines.

- A request to build or test uses unprivileged builds only. Deployment needs an identified dedicated Linux host, its reachable IPv4 address and the intended Android device(s). Clarify missing targets before changing them. Do not collect passwords or private keys in chat.
- Use `scripts/install.sh` on Linux and `scripts/install_android.py` on the workstation. Use `--check` for preflight. The default builds do not deploy. Choose `redundancy`, `aggregation` or `mesh` consistently. Never substitute an example IP for a real endpoint.
- Explain privileged changes before running them. Keep UDP 18881/18882 restricted to test clients. Do not flush firewall rules, open cloud security groups automatically, or change another tunnel. Run the server in a dedicated foreground session and report how to stop it.
- Target each phone by its explicit ADB serial. All three modes share `com.neu.acceleration`. Do not use `--replace` without permission to overwrite that app. Do not uninstall, downgrade, reset app data, bypass VPN consent or accept SDK licenses for the user.
- Report build, server readiness, package verification and on-device traffic separately. Only call the tunnel verified after observing real traffic. Redact IPs, serials, logs and signing data before sharing results.
- When maintaining the installer, run `python -B scripts/test_android_install.py`, check each shell file with `bash -n` and follow [.github/workflows/ci.yml](.github/workflows/ci.yml). The integration test is for an isolated disposable runner only. Never commit local configuration, chat exports, credentials or build outputs.
