#!/usr/bin/env python3
"""
Keystore preparation helper for PySlate CI and local builds.

Security policy:
  - Production / GitHub Release APKs MUST be signed with a private upload keystore
    supplied via GitHub Secrets (RELEASE_KEYSTORE_BASE64, RELEASE_STORE_PASSWORD,
    RELEASE_KEY_PASSWORD).
  - No private or pinned release signing key is ever embedded in source code.
  - Debug/PR builds use an ephemeral debug keystore generated on demand if no
    local debug keystore is present.
"""
import base64
import os
import subprocess
import sys
from typing import Optional


def prepare_release_keystore(
    keystore_path: str,
    raw_b64: Optional[str] = None,
) -> bool:
    """Decodes a private release keystore from RELEASE_KEYSTORE_BASE64 env/arg."""
    payload = (raw_b64 if raw_b64 is not None else os.getenv("RELEASE_KEYSTORE_BASE64", "")).strip()
    if len(payload) < 64:
        return False
    try:
        decoded = base64.b64decode("".join(payload.split()), validate=True)
        parent = os.path.dirname(os.path.abspath(keystore_path))
        if parent:
            os.makedirs(parent, exist_ok=True)
        with open(keystore_path, "wb") as f:
            f.write(decoded)
        print(f"Prepared private release keystore at '{keystore_path}' ({len(decoded)} bytes).")
        return True
    except Exception as e:
        print(f"Error decoding release keystore: {e}", file=sys.stderr)
        return False


def ensure_debug_keystore(
    keystore_path: str = "debug.keystore",
    base64_path: str = "debug.keystore.base64",
) -> bool:
    """Ensures a debug-only keystore exists for debug compilation and Robolectric tests."""
    if os.path.isfile(keystore_path) and os.path.getsize(keystore_path) > 100:
        print(f"Using existing debug keystore at '{keystore_path}' ({os.path.getsize(keystore_path)} bytes).")
        return True

    if os.path.isfile(base64_path) and os.path.getsize(base64_path) > 100:
        try:
            with open(base64_path, "r", encoding="utf-8") as f:
                content = f.read().strip()
            if len(content) > 100:
                decoded = base64.b64decode("".join(content.split()))
                with open(keystore_path, "wb") as out:
                    out.write(decoded)
                print(f"Loaded local debug keystore from '{base64_path}' ({len(decoded)} bytes).")
                return True
        except Exception as e:
            print(f"Warning: could not read '{base64_path}': {e}", file=sys.stderr)

    # Generate a fresh ephemeral debug keystore via keytool instead of embedding keys in repo
    try:
        proc = subprocess.run(
            [
                "keytool", "-genkeypair", "-v",
                "-keystore", keystore_path,
                "-storetype", "PKCS12",
                "-storepass", "android",
                "-keypass", "android",
                "-alias", "androiddebugkey",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "365",
                "-dname", "CN=PySlate CI Debug,O=PySlate,C=US",
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            check=False,
        )
        if proc.returncode == 0 and os.path.isfile(keystore_path) and os.path.getsize(keystore_path) > 100:
            print(f"Generated ephemeral debug keystore at '{keystore_path}'.")
            return True
        print(f"Error generating ephemeral debug keystore: {proc.stderr.strip()}", file=sys.stderr)
        return False
    except Exception as e:
        print(f"Error running keytool for ephemeral debug keystore: {e}", file=sys.stderr)
        return False


def verify_keystore(keystore_path: str = "debug.keystore", storepass: str = "android") -> None:
    try:
        proc = subprocess.run(
            ["keytool", "-list", "-v", "-keystore", keystore_path, "-storepass", storepass],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            check=False,
        )
        if proc.returncode == 0:
            for line in proc.stdout.splitlines():
                if any(k in line for k in ("Alias name:", "Certificate fingerprints:", "SHA1:", "SHA-1:", "SHA256:", "SHA-256:", "Valid from:")):
                    print(f"  {line.strip()}")
        else:
            print(f"Warning: keytool inspection returned code {proc.returncode}: {proc.stderr.strip()}", file=sys.stderr)
    except Exception as e:
        print(f"Note: keytool execution skipped: {e}")


def main() -> None:
    mode = sys.argv[1] if len(sys.argv) > 1 and sys.argv[1] in ("debug", "release") else "debug"
    args = sys.argv[2:] if sys.argv[1:2] == [mode] else sys.argv[1:]

    if mode == "release":
        target = args[0] if len(args) > 0 else "release-upload.jks"
        if not prepare_release_keystore(target):
            print("FATAL: RELEASE_KEYSTORE_BASE64 secret is missing or invalid.", file=sys.stderr)
            sys.exit(1)
        store_pw = os.getenv("RELEASE_STORE_PASSWORD", "")
        if store_pw:
            print("Release signing certificate fingerprint:")
            verify_keystore(target, store_pw)
    else:
        target = args[0] if len(args) > 0 else "debug.keystore"
        b64_file = args[1] if len(args) > 1 else "debug.keystore.base64"
        if not ensure_debug_keystore(target, b64_file):
            print("FATAL: Failed to prepare debug.keystore", file=sys.stderr)
            sys.exit(1)
        print("Debug signing certificate fingerprint:")
        verify_keystore(target)


if __name__ == "__main__":
    main()
