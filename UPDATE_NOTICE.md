# PySlate Update Notice

<!-- UPDATE_NOTICE_START -->
## Epoch `_a` (v0.6.0_a+) — Private Release Signing & Architecture Update

**Manual Reinstall Required** when upgrading from `v0.5.0` (or earlier) to `v0.6.0_a`:

1. **Why direct in-app updates are disabled for this release:** PySlate switched from the legacy public debug signing key to a private release signing certificate, alongside modularizing the Python-subset AST interpreter and app architecture. Android blocks overwriting an APK signed with a different certificate.
2. **How to update safely:**
   - Tap **Save APK to Downloads** in PySlate (or download the latest `.apk` directly from **GitHub Releases** into your phone's **Downloads** folder).
   - *(Optional)* Export or back up any local projects via **Git**, **Cloud Sync**, or **Share**.
   - **Uninstall** your older PySlate app.
   - Open your **Files / Downloads** app and tap the newly downloaded `PySlate-v0.6.0_a.apk` (or `pyslate-v0.6.0_a-buildNNN.apk`) to install.
3. **Future updates (`_a` series):** All subsequent `x.x.x_a` releases share the same private key and will install directly in-place inside PySlate—until a future breaking security or structural epoch (`_b`, `_c`, …) requires another clean reinstall.
<!-- UPDATE_NOTICE_END -->
