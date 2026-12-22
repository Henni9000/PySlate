<div align="center">

# PySlate

**A minimalist, adaptive Python IDE & on-device Python-subset runtime built natively for Android.**

[![Version](https://img.shields.io/badge/Version-v0.11.0__a%20%28Pre--1.0%20Dev%29-F59E0B?style=for-the-badge)](https://github.com/Henni9000/PySlate/releases/tag/v0.11.0_a)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg?style=for-the-badge)](LICENSE)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%7C%20Compose%20M3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Python Runtime](https://img.shields.io/badge/Runtime-Python%20Subset%20(Kotlin)-3776AB?style=for-the-badge&logo=python&logoColor=white)](#core-capabilities)
[![Android Dev APK CI](https://github.com/henni9000/pyslate/actions/workflows/android-dev-apk.yml/badge.svg?style=for-the-badge)](.github/workflows/android-dev-apk.yml)
[![Built with Google AI Studio](https://img.shields.io/badge/Built%20with-Google%20AI%20Studio-4285F4?style=for-the-badge&logo=google&logoColor=white)](#ai-development-disclosure)

[Install on Android](#easy-installation-guide) · [Screenshots](#screenshots) · [Latest Release](#latest-release) · [What's New](#whats-new) · [Core Capabilities](#core-capabilities) · [Extensions](community-extensions/CONTRIBUTING.md) · [Build & CI](#building-from-source) · [License](#license)

</div>

---

> [!NOTE]
> ### AI Development Disclosure
> PySlate was designed, engineered, and iterated using **Google AI Studio**. From Jetpack Compose Material 3 screens and adaptive tablet layouts to the on-device Kotlin Python-subset interpreter, intelligent `.pyi` code completion engine, Git/Checkpoint systems, and Robolectric test suite, Google AI Studio played a central role across the entire development lifecycle.

---

## Latest Release

<!-- LATEST_RELEASE_START -->
### Latest Release Overview — [v0.11.0_a](https://github.com/Henni9000/PySlate/releases/tag/v0.11.0_a)

> **Version:** `v0.11.0_a` (build `1100`) · **Date:** `2026-12-20` · **Type:** Feature / Minor Release  
> **APK Artifact:** [`pyslate-v0.11.0_a-build1100.apk`](https://github.com/Henni9000/PySlate/releases/tag/v0.11.0_a) · [**Open Release on GitHub ↗**](https://github.com/Henni9000/PySlate/releases/tag/v0.11.0_a)

**Features & Improvements**
- Add calendar Day IntEnum support to Python runtime
- Expand Python stdlib parity, REPL input, and UI/UX features
- Support optional Firebase configuration in CI builds
- Add loading states and improved error handling for sign-in
- Add Python language features and improve test stability
- Enhance Python completion engine and AST support

**Bug Fixes**
- Improve workflow secrets parsing and UI tests
- Enforce Locale.ROOT for string formatting and UTF-8 encoding

**Maintenance & Docs**
- Improve test isolation and DataStore configuration
<!-- LATEST_RELEASE_END -->

---

> [!IMPORTANT]
> ### Major Security Update
> PySlate has completed a comprehensive **three-pass security and stability hardening update** protecting users across extensions, Git credentials, cloud sync, package/app downloads, local storage, file imports, image decoding, and the built-in Python runtime. Key highlights include strict isolation of sideloaded extensions and pre-save hooks, automatic stripping and blocking of sensitive credentials and `.git` internals in Git and cloud sync, stricter HTTPS-only download and update verification with archive size/entry guards, safer image/archive/XML/SQLite handling, and stronger protection against crashes or freezes inside user scripts — all backed by expanded automated security regression tests.

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/ide_workspace_tablet.png" width="760" alt="PySlate adaptive tablet workspace showing file explorer, syntax-highlighted editor, and REPL side pane" />
  <br />
  <sub><strong>Adaptive Tablet & Foldable Workspace</strong> — Side-by-side file tree, syntax-highlighted Sora editor, REPL console, and custom coding bar.</sub>
</p>

<table align="center">
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/ide_workspace_phone.png" width="230" alt="PySlate mobile code editor and REPL console" /><br />
      <sub><strong>Code Editor & REPL</strong><br />Syntax highlighting, quick toolbar & console</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/bottom_pane_debugger.png" width="230" alt="PySlate visual step debugger with call stack, locals, and watch expressions" /><br />
      <sub><strong>Visual Step Debugger</strong><br />Breakpoints, locals, call stack & watch</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/sidebar_git.png" width="230" alt="PySlate built-in Git panel with inline diff and commit history" /><br />
      <sub><strong>Built-in Git & Diffs</strong><br />Stage, commit, pull, push & inline diffs</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/settings_appearance.png" width="230" alt="PySlate theme studio with live syntax preview and accent colors" /><br />
      <sub><strong>Live Theme Studio</strong><br />Accent swatches, syntax presets & token colors</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/docs_snippets_dialog.png" width="230" alt="PySlate searchable Python docs and code snippets hub" /><br />
      <sub><strong>Docs & Snippets Hub</strong><br />Offline reference with 1-tap code insert</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/pygame_window_dialog.png" width="230" alt="PySlate interactive Pygame canvas window" /><br />
      <sub><strong>Pygame Canvas Window</strong><br />Live graphics, FPS counter & virtual gamepad</sub>
    </td>
  </tr>
</table>

---

## Easy Installation Guide

> **No coding tools, computer, or Android Studio required.** You can install PySlate directly on any Android phone or tablet (Android 7.0+) in about two minutes.

### Step 1 — Download the App File (`.apk`)
1. On your Android phone or tablet, tap the orange **Version** button at the top of this page (or open [**Latest GitHub Releases**](https://github.com/Henni9000/PySlate/releases/latest)).
2. Scroll down to **Assets** *(on mobile, tap **Assets** if the list is collapsed)*.
3. Tap the file ending in **`.apk`** (for example `pyslate-v0.6.0_a-build600.apk`) to download it.

### Step 2 — Open & Allow Installation
1. When the download finishes, tap **Open** *(or open your phone's **Files** / **My Files** app → **Downloads** and tap the `.apk` file)*.
2. Android blocks apps outside Google Play by default. When a security popup appears:
   - Tap **Settings** in the popup.
   - Turn ON **"Allow from this source"**.
   - Tap the **Back** button, then tap **Install**.
3. If **Google Play Protect** shows a warning because the app came from GitHub instead of the Play Store, tap **More details** → **Install anyway**.

### Step 3 — Start Coding
1. Open **PySlate** from your home screen or app drawer.
2. On the welcome screen, tap **Continue Offline (Local Workspace)** to start coding immediately — no account required *(you can also choose **Sign in with Google** anytime if you want optional cloud backup)*.

### Updating PySlate Later
PySlate checks for new versions automatically (**Settings → Updates**):
- **Regular updates (same ending letter, e.g. `v0.6.0_a` → `v0.6.1_a`):** Tap **Update** inside the app and PySlate will download and install the new version for you.
- **Major structure updates (new letter, e.g. `_a` → `_b`, or upgrading from `v0.5.0` or earlier):** Android prevents updating across different security/signing setups. PySlate will save the new `.apk` to your **Downloads** folder — simply back up any important files if needed, **uninstall** the old PySlate app, and tap the new `.apk` in **Downloads** to install cleanly. See [`UPDATE_NOTICE.md`](UPDATE_NOTICE.md) for details.

---

## What's New

- **Big Security & Stability Hardening Update (3 Audit Passes)** — Major end-to-end hardening across the entire app:
  - **Extensions & Hooks:** Blocked built-in extension ID spoofing, enforced folder-to-manifest ID matching, capped extension archive/snippet sizes, required HTTPS without downgrade redirects, and isolated pre-save hooks from `.git`, `.env`, credential files, and keystores.
  - **Git & Cloud Sync:** Blocked unsafe Git remote schemes, required HTTPS when sending tokens, automatically stripped embedded credentials from remote URLs before storing or syncing, blocked `.git`/internal/traversal paths on cloud pull and conflict resolution, excluded `.env` variants, certificates, and key files from sync, and added pre-read, download, and file-count caps.
  - **App Updater, PyPI & File Sharing:** Hardened updater URL validation and bounded API/notice responses, replaced automatic updater redirects with a manual HTTPS-only loop, enforced download size limits and package identity checks, restricted `FileProvider` and external `file://` intent access away from private app storage, and bounded ZIP/wheel/SAF imports and search/replace operations.
  - **Python Runtime & Storage Safety:** Added decompression and file-read size caps (`zlib`, `gzip`, `zipfile`, `tarfile`, `filecmp`, `urllib`/`requests`), hardened XML (`ElementTree`, `plistlib`) and SQLite filtering, fixed `fnmatch` glob translation, added recursion/cycle/memory guards across expression evaluation, JSON, `ast.literal_eval`, `difflib`, `struct`, `numpy`, `pygame`/`PIL` image decoding, and `turtle.circle`, switched `tempfile.mkdtemp` to UUID-based names, sanitized persisted runtime package records, capped checkpoints, and hardened CI workflow environment handling.
- **Expanded Python Parity & Niche Stdlib Suite (140+ Differential Tests)** — Verified against CPython across 40 core scripts and 100 niche stdlib parity tests, adding/fixing `graphlib`, `colorsys`, `binascii`, `shlex`, `configparser`, `tomllib`, `quopri`, `reprlib`, `array`, `calendar`, `posixpath`, `ntpath`, `stat`, `html.entities`, `xml.sax.saxutils`, `xml.dom.minidom`, `getopt`, `contextvars`, `builtins`, `__future__`, `ast.literal_eval`, `plistlib`, `tarfile`, `filecmp`, `sched`, `zoneinfo`, `timeit`, `token`, `copyreg`, docstring extraction (`inspect.getdoc`), `numbers` ABCs, `IntEnum`, `string.Template`, `base64` b16/b32, `urllib.parse`, `re.subn`/`finditer`, `itertools.pairwise`/`compress`/`chain.from_iterable`, `fractions.limit_denominator`, `ipaddress` networks, `uuid5`, `codecs` (`rot_13`/`hex`/`base64`), `difflib.SequenceMatcher`, `zipfile` (`BytesIO`), `operator.methodcaller`, `contextlib.closing`, `heapq`, and `textwrap.shorten`.
- **Interactive Console `input()` & `sys.stdin` Support** — Blocking `input(prompt)` and `sys.stdin` reads now display a live inline prompt bar inside the terminal pane with empty-Enter submission and an `EOF` button for clean EOF handling.
- **Responsive Window Scaling for Graphics Libraries** — `pygame`, `matplotlib`, `PIL.Image.show()`, `turtle`, and `tkinter` windows automatically aspect-fit to the available screen or split-pane viewport across phones, tablets, foldables, and orientation changes without clipping or distortion.
- **UI/UX, Overflow & Accessibility Polish** — Full screen/dialog audit upgrading remaining controls and activity rail items to `48dp` minimum touch targets, adding scrollable `WelcomeGateScreen` and `RunConfigurationDialog` layouts for compact/landscape screens, giving Search & Replace a full-width query input with scrollable option chips, enabling horizontal scrolling for code/doc/diff blocks, adding ellipsis truncation across long headers/paths/changelogs, clarifying debugger empty-state and toolbar-key hints, and surfacing external file-open errors.
- **Pro-IDE Visual Overhaul & Micro-Toolbar** — Compact dark workspace aesthetic with flat micro-buttons, tabbed left drawer (`Files`, `Envs`, `Git`, `History`, `Plugins`), accidental swipe-lock on code scroll, and persistent tablet terminal reopen controls.
- **Live Search & Replace Engine** — Rebuilt project-wide and single-file Search & Replace (`Ctrl+F`) featuring Regex, Case-Sensitive (`Aa`), and Whole-Word (`\b`) toggles, live match indexing, click-to-jump results, and instant Replace / Replace All.
- **Universal `.pyi` & Chained Python Autocomplete** — Deep type-inference completion resolving `.pyi` type stubs, chained attribute calls (`obj.method().attr`), installed `site-packages`, workspace modules, aliases, and missing-import package prompts.
- **Optional Code Checkpoints (File History)** — Toggleable in **Settings** (`Auto-Checkpoints`), saving automatic pre-run / pre-edit snapshots alongside manual named checkpoints with inline diffs and one-click rollback.
- **PyPI Version Picker & Compatibility Guard** — Pick any released package version from PyPI instead of forcing latest, guarded by real OS network checks and warnings for native C-extension (`cpXX`/ABI) or dependency mismatches.
- **Community & Custom Extensions** — Browse and install approved extensions from [`community-extensions/`](community-extensions/CONTRIBUTING.md) on GitHub or import local `.zip` bundles supporting both declarative snippets/themes and Python lifecycle hooks.
- **Developer Quality-of-Life Suite** — Live **Symbol Outline**, custom **Run Configurations** (`args`, `env`, `cwd`), **Dev Tools Pane** (Regex tester + JSON formatter), clickable **Traceback** file/line links, and persistent **REPL History**.
- **Auto-Updated README Version Badge & Epoch Update Notices** — Every CI release automatically updates the Version button at the top of `README.md`, includes [`UPDATE_NOTICE.md`](UPDATE_NOTICE.md), and flags breaking epoch boundaries (`x.x.x_a`, `x.x.x_b`) so PySlate saves the APK cleanly to `Downloads` for manual reinstall.

---

## Core Capabilities

| Area | Highlights |
| :--- | :--- |
| **Code Editor & UX** | Built on **Sora Editor**, customizable accent colors & 6 dark syntax presets (*PySlate Slate, Monokai, Dracula, One Dark, Nord, GitHub Dark*), bracket matching, line-start `#` comment toggle, responsive hardware/IME keyboard handling, and **Zen Mode**. |
| **Smart Tooling** | Universal `.pyi` & chained autocomplete, missing-import detector, live PEP 8 linting with `+import` quick-fix, PEP 8 formatter, **Symbol Outline**, **Search & Replace**, **Dev Tools** (Regex & JSON), **Docs & Snippets Hub**, and **Command Palette** (`Ctrl+P` / `:line`). |
| **Python-Subset Engine** | Built-in token/AST **Kotlin Python-subset interpreter** (plus optional external native CPython binary if bundled/installed on device). Supports classes, inheritance, `@property`, decorators, generators (`yield` / `yield from`), `match`/`case`, closures, comprehensions, f-strings with format specs, exception hierarchy, relative imports, interactive **`input()` / `sys.stdin`**, docstrings, custom **Run Configurations**, and clickable tracebacks. Verified against CPython with **140+ differential parity tests**. *(Compiled C-extension wheels such as NumPy/SciPy are not supported without a native CPython binary.)* |
| **Packages & Venvs** | Isolated virtual environments, full **PyPI version selector** for pure-Python `.whl` packages, live connectivity checks, Android ABI / C-extension compatibility warnings, built-in `requests`/`PyYAML` shims, and `requirements.txt` export. |
| **Checkpoints & Git** | Optional automatic + manual **Code Checkpoints** with line diffs & restore, paired with full **Eclipse JGit** (`init`, `clone`, `commit`, `pull`, `push`, inline diffs) and optional **Google Sign-In + Firebase Firestore** sync. |
| **Extensions System** | Dual-mode plugin engine loading community registry packages from GitHub (`community-extensions/`) or local `.zip` archives — supporting declarative snippets, themes, commands, and sandboxed Python hooks. |
| **Graphics & Output** | Live **aspect-fit responsive windows** for `pygame`, `matplotlib`, `PIL.Image.show()`, `turtle`, and `tkinter` (touch-to-mouse translation, virtual D-Pad + A/B buttons, FPS readout, PNG snapshot export), `PIL.Image` / `ImageDraw` rendering, and automatic file-tree sync. |
| **Debugger & Service** | Gutter breakpoints, **Step Over / Step Into / Step Out / Continue**, call stack & variable inspector, watch expressions, persistent **REPL history**, and an Android **Foreground Service** for background execution. |

---

## Stdlib & Android Bridge

<details>
<summary><strong>Included Python-Subset Modules & Native Android APIs</strong></summary>

### Built-in Stdlib Modules
`math`, `cmath`, `random`, `statistics`, `decimal`, `fractions`, `numbers`, `json`, `csv`, `re`, `string` (`Template`, `capwords`), `textwrap`, `difflib`, `datetime`, `zoneinfo`, `time`, `timeit`, `calendar`, `sched`, `collections` (`Counter`, `deque`, `defaultdict`, `namedtuple`), `itertools` (`pairwise`, `compress`, `chain.from_iterable`), `functools` (`lru_cache`, `reduce`), `operator` (`methodcaller`), `contextlib` (`closing`), `contextvars`, `dataclasses`, `typing`, `enum` (`IntEnum`), `abc`, `inspect` (`getdoc`), `ast` (`literal_eval`), `token`, `copyreg`, `builtins`, `__future__`, `graphlib`, `array`, `reprlib`, `pathlib`, `posixpath`, `ntpath`, `stat`, `filecmp`, `io` (`StringIO`, `BytesIO`), `os`, `sys`, `getopt`, `shlex`, `hashlib`, `hmac`, `secrets`, `base64` (`b16`, `b32`, `b64`), `binascii`, `quopri`, `codecs`, `colorsys`, `zlib`, `zipfile`, `tarfile`, `configparser`, `tomllib`, `plistlib`, `html.entities`, `xml.sax.saxutils`, `xml.dom.minidom`, `email.utils`, `ipaddress`, `heapq`, `bisect`, `sqlite3`, `asyncio`, `uuid` (`uuid5`), `urllib.parse`, `yaml`, `requests`, `pygame`, `matplotlib`, `turtle`, `tkinter`, `PIL` (`Image`, `ImageDraw`, `ImageFont`), `android`.

### Native `android` Python Module
| Function | Description |
| :--- | :--- |
| `android.toast(msg, long=False)` | Displays a native Android toast notification. |
| `android.notify(title, msg, id=1001)` | Posts a system notification in the Android notification shade. |
| `android.vibrate(ms=100)` | Triggers haptic vibration feedback. |
| `android.set_clipboard(text)` / `android.get_clipboard()` | Reads and writes to the Android system clipboard. |
| `android.device_info()` | Returns a dictionary of device model, manufacturer, ABI, and SDK level. |
| `android.battery_info()` | Returns current battery percentage, charging status, and temperature. |
| `android.share_text(text, title="Share")` | Opens the system share chooser with generated text. |

</details>

---

## Keyboard & Navigation Shortcuts

| Shortcut / Gesture | Action |
| :--- | :--- |
| `Ctrl + R` | Run active script (or active Run Configuration) |
| `F5` | Start visual debugger with breakpoints |
| `Ctrl + S` | Save active file (runs PEP 8 format if enabled) |
| `Ctrl + P` | Open Command Palette (`:42` jumps to line 42) |
| `Ctrl + F` | Open live Search & Replace |
| Toolbar `#` | Toggle `# ` comment at line start (configurable in Settings) |
| Menu button / Tablet toggle | Open `Files`, `Outline`, `Envs`, `Git`, and `Extensions` sidebar |

---

## Architecture

<details>
<summary><strong>Tech Stack & Project Structure</strong></summary>

### Tech Stack
- **Language:** Kotlin `2.4.21` + Coroutines & `StateFlow`
- **UI Framework:** Jetpack Compose (`BOM 2024.09.00`) + Material Design 3
- **Editor Component:** Sora Editor `0.23.6`
- **Version Control:** Eclipse JGit `5.13.5` + Built-in File Checkpoints
- **Cloud & Auth:** Firebase Auth + Firestore (`BOM 35.1.0`), Jetpack Credential Manager (Google Sign-In)
- **Persistence:** Jetpack DataStore Preferences `1.1.7`
- **Verification:** JUnit `4.13.2` + Robolectric `4.16.1`

### Repository Layout
```text
├── .github/
│   ├── scripts/                   # Smart SemVer resolver, README & release notes updater, keystore helpers
│   └── workflows/                 # Automated CI unit/Robolectric tests, signed release APK build & README sync
├── community-extensions/          # Approved community extension registry & contributor guide
├── app/src/main/java/de/henni9000/
│   ├── auth/                      # Google Sign-In via Credential Manager
│   ├── checkpoint/                # Optional automatic & manual Code Checkpoints + diff engine
│   ├── editor/                    # Sora bindings, .pyi/chained autocomplete, missing-import detector, linter
│   ├── extension/                 # Community GitHub & ZIP extension installer + Python hook runner
│   ├── git/                       # Eclipse JGit wrapper (clone, commit, pull, push, diff)
│   ├── model/                     # IDE UI models, syntax palettes, DataStore preferences
│   ├── runtime/                   # Modular Python-subset Lexer/AST/Parser/Evaluator, stdlib, Pygame, PyPI resolver
│   ├── service/                   # Foreground Service for background script execution
│   ├── sync/                      # Optional Firebase cloud sync repository
│   ├── ui/
│   │   ├── components/            # Pro-IDE dialogs, Search & Replace, Dev Tools, Sidebar, Terminal, Docs Hub
│   │   ├── screens/               # Workspace IDE, Settings, Sync Center, Welcome screens
│   │   └── theme/                 # Slate + Accent M3 theme and JetBrains Mono typography
│   ├── update/                    # Pre-1.0 GitHub Release checker & animated in-app APK installer
│   ├── viewmodel/                 # IdeUiState + feature coordinators & IdeViewModel facade
│   └── workspace/                 # Local project storage, SAF trees & device-wide file repository
└── app/src/test/java/de/henni9000/  # Interpreter, completion, checkpoint, extension & Robolectric UI/VM tests
```

</details>

---

## Building from Source

### Prerequisites
- **JDK 21** (Eclipse Temurin 21 recommended — required by AGP 9.1.1 & Gradle 9.3.1)
- **Android SDK 36** (`minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`)
- Android Studio Meerkat / Ladybug Feature Drop or newer

### Local Build & Test Commands
```bash
git clone https://github.com/henni9000/pyslate.git
cd pyslate

# Run JVM unit + Robolectric tests and assemble the debug APK
./gradlew :app:testDebugUnitTest assembleDebug
```
The compiled debug APK is written to:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Release Signing & CI Secrets
GitHub Releases are built with `:app:assembleRelease` and signed strictly using a **private release keystore** stored in GitHub Actions Secrets (no signing keys or passwords are committed to the repository):
- `RELEASE_KEYSTORE_BASE64` — Base64-encoded `.jks`/`.keystore` containing the `upload` key alias
- `RELEASE_STORE_PASSWORD` — Keystore password
- `RELEASE_KEY_PASSWORD` — Key password for alias `upload`

> [!IMPORTANT]
> Releases prior to private release signing used a public debug key. Existing users upgrading to a privately signed release APK must perform a **one-time uninstall and reinstall** so Android accepts the new signing certificate. Subsequent privately signed updates upgrade in-place seamlessly.

### Versioning & Smart In-App Updates
PySlate is in active pre-1.0 development (`v0.11.0_a`, tracked in [`version.properties`](version.properties)). Every release increments `VERSION_CODE` monotonically so Android can upgrade in-place within the same signing/structure epoch.

The automated GitHub Actions pipeline uses a **Smart SemVer Resolver** ([`.github/scripts/resolve_version.py`](.github/scripts/resolve_version.py)) alongside [`.github/scripts/update_readme.py`](.github/scripts/update_readme.py) and [`UPDATE_NOTICE.md`](UPDATE_NOTICE.md):
- **Small Code Changes (`x.x.+1_a`)** — Triggered by commits prefixed with `fix:`, `bugfix:`, `patch:`, `chore:`, `docs:`, etc. (regardless of diff size) or small unprefixed diffs under 8 files and 250 lines, preserving the active epoch letter (`v0.6.0_a` → `v0.6.1_a`).
- **Big Updates (`x.+1.0_a`)** — Triggered by feature additions, breaking changes (`feat:`, `feat!:`, `fix!:`, `BREAKING CHANGE:`, `major:`), or large unprefixed diffs of 8+ files / 250+ lines.
- **Breaking Security / Structure Epochs (`x.x.x_a` → `x.+1.0_b`)** — Triggered via `epoch:` / `[epoch]` commits or the `epoch` workflow input whenever a signing key rotation or major structural shift prevents safe in-place Android upgrades. When PySlate detects a new epoch letter, direct in-app installation is blocked, `UPDATE_NOTICE.md` is displayed, and the APK is saved directly into your phone's **Downloads** folder for a clean uninstall + reinstall.
- **Tag & Manual Release Publishing** — Branch pushes run Android/Robolectric tests, Python CI tests, and Firestore security rules tests without publishing releases. Official GitHub Releases (and README badge/overview syncs) are published only from `v*` tags (e.g. `git tag v0.8.1_a && git push --tags`) or manual **Run workflow** triggers.
- **In-App Installation** — Within the same epoch letter, PySlate downloads, verifies, and launches the Android package installer directly inside the app.

---

## License

PySlate is licensed under the **MIT License** — see [`LICENSE`](LICENSE) for the full text (`Copyright (c) 2026 Henni9000`). Community contributions and third-party extensions are welcome under these terms.
