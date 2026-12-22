# Security Policy

## Supported Versions

Security fixes are applied to the latest pre-1.0 release branch (`main`).

| Version | Supported |
| :--- | :--- |
| Latest release (`v0.11.x_a`+) | Yes |
| Older pre-1.0 builds | Please upgrade to the latest release |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, pull requests, or discussions.**

Instead, please report them privately using **GitHub Private Vulnerability Reporting**:

1. Open the repository's **Security** tab on GitHub (`https://github.com/Henni9000/PySlate/security/advisories`).
2. Click **Report a vulnerability**.
3. Include a clear description of the issue, affected version/commit, steps to reproduce (or a minimal proof-of-concept), and the expected vs. actual behavior.

If Private Vulnerability Reporting is temporarily unavailable, you can open a minimal issue asking the maintainer for a private contact channel without posting exploit details publicly.

## What to Expect

- **Acknowledgment:** We aim to acknowledge new reports within **3–5 days**.
- **Assessment & Fix:** Confirmed vulnerabilities are prioritized by severity and fixed in an upcoming release with regression tests.
- **Disclosure:** Once a fix is released, we will coordinate public disclosure and credit reporters who wish to be acknowledged.

## Security Model & Scope

In scope for PySlate:
- **Extension Sandbox & Permissions:** Escaping `hooks.py` isolation, bypassing hook timeouts (including regex backtracking), bypassing manifest permission enforcement (`editor.read`, `editor.write`, `workspace.read`, `workspace.write`), built-in ID spoofing, or archive extraction vulnerabilities.
- **Git & Cloud Sync:** Credential/token exposure, unsafe remote URL handling, or path traversal / `.git` tampering during sync or conflict resolution.
- **App Updater & PyPI Installer:** Redirect downgrades, URL spoofing, package integrity/identity bypasses, or archive bombs.
- **Local Storage & Intents:** Unauthorized access to private app storage via `FileProvider`, incoming intents, or workspace operations.
- **Python Runtime Crashes / Resource Exhaustion:** Unbounded allocations, stack overflows, decompression bombs, XML entity expansion, or SQLite escape vectors.

Note: PySlate is an on-device Python IDE where **user-authored scripts run directly in the user's own workspace** by design. The strict sandbox and permission gates apply specifically to third-party/community extensions and their `hooks.py` scripts.
