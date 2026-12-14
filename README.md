<div align="center">

# PySlate

**A minimalist, adaptive Python IDE & on-device Python-subset runtime built natively for Android.**

[![Version](https://img.shields.io/badge/Version-v0.6.0__a%20%28Pre--1.0%20Dev%29-F59E0B?style=for-the-badge)](https://github.com/Henni9000/PySlate/releases/tag/v0.6.0_a)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg?style=for-the-badge)](LICENSE)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%7C%20Compose%20M3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Python Runtime](https://img.shields.io/badge/Runtime-Python%20Subset%20(Kotlin)-3776AB?style=for-the-badge&logo=python&logoColor=white)](#core-capabilities)
[![Android Dev APK CI](https://github.com/henni9000/pyslate/actions/workflows/android-dev-apk.yml/badge.svg?style=for-the-badge)](.github/workflows/android-dev-apk.yml)
[![Built with Google AI Studio](https://img.shields.io/badge/Built%20with-Google%20AI%20Studio-4285F4?style=for-the-badge&logo=google&logoColor=white)](#ai-development-disclosure)

[Latest Release](#latest-release) · [What's New](#whats-new) · [Core Capabilities](#core-capabilities) · [Extensions](community-extensions/CONTRIBUTING.md) · [Architecture](#architecture) · [Build & CI](#building-from-source) · [License](#license)

</div>

---

> [!NOTE]
> ### AI Development Disclosure
> PySlate was designed, engineered, and iterated using **Google AI Studio**. From Jetpack Compose Material 3 screens and adaptive tablet layouts to the on-device Kotlin Python-subset interpreter, intelligent `.pyi` code completion engine, Git/Checkpoint systems, and Robolectric test suite, Google AI Studio played a central role across the entire development lifecycle.

---

## Latest Release

<!-- LATEST_RELEASE_START -->
### Latest Release Overview — [v0.6.0_a](https://github.com/Henni9000/PySlate/releases/tag/v0.6.0_a)

> **Version:** `v0.6.0_a` (build `600`) · **Date:** `2026-12-13` · **Type:** Breaking Security / Structure Epoch  
> **APK Artifact:** [`pyslate-v0.6.0_a-build600.apk`](https://github.com/Henni9000/PySlate/releases/tag/v0.6.0_a) · [**Open Release on GitHub ↗**](https://github.com/Henni9000/PySlate/releases/tag/v0.6.0_a)

**Features & Improvements**
- Switch to private release keystore signing (`epoch _a`) with modularized AST Python-subset engine & ViewModel coordinators
- Add [`UPDATE_NOTICE.md`](UPDATE_NOTICE.md) release guidance surfaced in GitHub Releases and inside the in-app updater
- Automatically detect new epoch letters (`x.x.x_a`, `x.x.x_b`, …) in-app and save the APK into `Downloads` instead of attempting blocked in-place installation
<!-- LATEST_RELEASE_END -->

---

## What's New

- **Pro-IDE Visual Overhaul & Micro-Toolbar** — Compact dark workspace aesthetic with flat micro-buttons, tabbed left drawer (`Files`, `Outline`, `Envs`, `Git`, `Ext`), accidental swipe-lock on code scroll, and persistent tablet terminal reopen controls.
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
| **Python-Subset Engine** | Built-in token/AST **Kotlin Python-subset interpreter** (plus optional external native CPython binary if bundled/installed on device). Supports classes, inheritance, `@property`, decorators, generators (`yield` / `yield from`), `match`/`case`, closures, comprehensions, f-strings with format specs, exception hierarchy, relative imports, custom **Run Configurations**, and clickable tracebacks. *(Compiled C-extension wheels such as NumPy/SciPy are not supported without a native CPython binary.)* |
| **Packages & Venvs** | Isolated virtual environments, full **PyPI version selector** for pure-Python `.whl` packages, live connectivity checks, Android ABI / C-extension compatibility warnings, built-in `requests`/`PyYAML` shims, and `requirements.txt` export. |
| **Checkpoints & Git** | Optional automatic + manual **Code Checkpoints** with line diffs & restore, paired with full **Eclipse JGit** (`init`, `clone`, `commit`, `pull`, `push`, inline diffs) and optional **Google Sign-In + Firebase Firestore** sync. |
| **Extensions System** | Dual-mode plugin engine loading community registry packages from GitHub (`community-extensions/`) or local `.zip` archives — supporting declarative snippets, themes, commands, and sandboxed Python hooks. |
| **Graphics & Output** | Live `pygame` window dialog (touch-to-mouse translation, virtual D-Pad + A/B buttons, FPS readout, PNG snapshot export), `PIL.Image` / `ImageDraw` rendering, and automatic file-tree sync. |
| **Debugger & Service** | Gutter breakpoints, **Step Over / Step Into / Step Out / Continue**, call stack & variable inspector, watch expressions, persistent **REPL history**, and an Android **Foreground Service** for background execution. |

---

## Stdlib & Android Bridge

<details>
<summary><strong>Included Python-Subset Modules & Native Android APIs</strong></summary>

### Built-in Stdlib Modules
`math`, `cmath`, `random`, `statistics`, `decimal`, `fractions`, `json`, `csv`, `re`, `datetime`, `time`, `collections` (`Counter`, `deque`, `defaultdict`, `namedtuple`), `itertools`, `functools` (`lru_cache`, `reduce`), `dataclasses`, `typing`, `pathlib`, `io` (`StringIO`), `os`, `sys`, `hashlib`, `base64`, `heapq`, `bisect`, `sqlite3`, `asyncio`, `uuid`, `urllib.parse`, `yaml`, `requests`, `pygame`, `PIL` (`Image`, `ImageDraw`, `ImageFont`), `android`.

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
├── app/src/main/java/com/example/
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
└── app/src/test/java/com/example/ # Interpreter, completion, checkpoint, extension & Robolectric UI/VM tests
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
PySlate is in active pre-1.0 development (`v0.6.0_a`, tracked in [`version.properties`](version.properties)). Every release increments `VERSION_CODE` monotonically so Android can upgrade in-place within the same signing/structure epoch.

The automated GitHub Actions pipeline uses a **Smart SemVer Resolver** ([`.github/scripts/resolve_version.py`](.github/scripts/resolve_version.py)) alongside [`.github/scripts/update_readme.py`](.github/scripts/update_readme.py) and [`UPDATE_NOTICE.md`](UPDATE_NOTICE.md):
- **Small Code Changes (`x.x.+1_a`)** — Triggered by bug fixes, refactoring, documentation, or small diffs (`fix:`, `chore:`, `docs:`, under 8 files or 250 lines changed), preserving the active epoch letter (`v0.6.0_a` → `v0.6.1_a`).
- **Big Updates (`x.+1.0_a`)** — Triggered by feature additions, breaking changes, or large updates (`feat:`, `feat!:`, `BREAKING CHANGE:`, `major:`, or diffs of 8+ files / 250+ lines).
- **Breaking Security / Structure Epochs (`x.x.x_a` → `x.+1.0_b`)** — Triggered via `epoch:` / `[epoch]` commits or the `epoch` workflow input whenever a signing key rotation or major structural shift prevents safe in-place Android upgrades. When PySlate detects a new epoch letter, direct in-app installation is blocked, `UPDATE_NOTICE.md` is displayed, and the APK is saved directly into your phone's **Downloads** folder for a clean uninstall + reinstall.
- **Automatic README & Release Overview Sync** — After publishing each release, CI automatically updates the Version button in `README.md` to link directly to the newest release tag (`releases/tag/vX.Y.Z_a`) and attaches `UPDATE_NOTICE.md` to the release overview.
- **Manual Overrides** — Push a git tag (e.g. `git tag v0.6.0_a && git push --tags`) or use the GitHub Actions **Run workflow** dropdown to select `auto`, `minor`, `patch`, or `epoch`, or specify an exact version override.
- **In-App Installation** — Within the same epoch letter, PySlate downloads, verifies, and launches the Android package installer directly inside the app.

---

## License

PySlate is licensed under the **MIT License** — see [`LICENSE`](LICENSE) for the full text (`Copyright (c) 2026 Henni9000`). Community contributions and third-party extensions are welcome under these terms.
