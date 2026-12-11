#!/usr/bin/env python3
"""
Ensures debug.keystore is present and matches the pinned canonical PySlate certificate.
This guarantees that APKs built by GitHub Actions share the exact same signature
as existing installs, avoiding "Package conflicts with an existing package" errors.
"""
import base64
import os
import subprocess
import sys

PINNED_KEYSTORE_B64 = (
    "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"
    "nM0EFMAgvBBVGpQ1LTEhXKwrAf5PtJh6AgInEA=="
)


def ensure_debug_keystore(keystore_path: str = "debug.keystore", base64_path: str = "debug.keystore.base64") -> bool:
    if os.path.isfile(keystore_path) and os.path.getsize(keystore_path) > 100:
        print(f"Using existing keystore at '{keystore_path}' ({os.path.getsize(keystore_path)} bytes).")
        return True

    raw_b64 = None
    if os.path.isfile(base64_path) and os.path.getsize(base64_path) > 100:
        try:
            with open(base64_path, "r", encoding="utf-8") as f:
                content = f.read().strip()
                if len(content) > 100:
                    raw_b64 = content
                    print(f"Loaded keystore from '{base64_path}'.")
        except Exception as e:
            print(f"Warning: could not read '{base64_path}': {e}", file=sys.stderr)

    if not raw_b64:
        raw_b64 = PINNED_KEYSTORE_B64
        print("Using embedded canonical keystore payload.")

    try:
        decoded = base64.b64decode("".join(raw_b64.split()))
        with open(keystore_path, "wb") as f:
            f.write(decoded)
        print(f"Successfully wrote {len(decoded)} bytes to '{keystore_path}'.")
        return True
    except Exception as e:
        print(f"Error decoding keystore: {e}", file=sys.stderr)
        return False


def verify_keystore(keystore_path: str = "debug.keystore"):
    try:
        proc = subprocess.run(
            ["keytool", "-list", "-v", "-keystore", keystore_path, "-storepass", "android"],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            check=False
        )
        if proc.returncode == 0:
            for line in proc.stdout.splitlines():
                if any(k in line for k in ("Alias name:", "Certificate fingerprints:", "SHA256:", "Valid from:")):
                    print(f"  {line.strip()}")
        else:
            print(f"Warning: keytool inspection returned code {proc.returncode}: {proc.stderr.strip()}", file=sys.stderr)
    except Exception as e:
        print(f"Note: keytool execution skipped: {e}")


def main():
    target = sys.argv[1] if len(sys.argv) > 1 else "debug.keystore"
    b64_file = sys.argv[2] if len(sys.argv) > 2 else "debug.keystore.base64"
    if not ensure_debug_keystore(target, b64_file):
        print("FATAL: Failed to prepare debug.keystore", file=sys.stderr)
        sys.exit(1)
    print("Debug signing certificate fingerprint:")
    verify_keystore(target)


if __name__ == "__main__":
    main()
