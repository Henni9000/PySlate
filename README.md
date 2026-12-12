<div align="center">

# PySlate

**A minimalist, adaptive Python IDE & on-device runtime built natively for Android.**

[![Version](https://img.shields.io/badge/Version-v0.4.0%20%28Pre--1.0%20Dev%29-F59E0B?style=for-the-badge)](https://github.com/henni9000/pyslate/releases/tag/v0.4.0)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%7C%20Compose%20M3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Python Runtime](https://img.shields.io/badge/Python-3.13%20On--Device-3776AB?style=for-the-badge&logo=python&logoColor=white)](#on-device-python-runtime--packages)
[![Android Dev APK CI](https://github.com/henni9000/pyslate/actions/workflows/android-dev-apk.yml/badge.svg?style=for-the-badge)](.github/workflows/android-dev-apk.yml)
[![Built with Google AI Studio](https://img.shields.io/badge/Built%20with-Google%20AI%20Studio-4285F4?style=for-the-badge&logo=google&logoColor=white)](#ai-development-disclosure)

[Latest Release](#latest-release) · [What's New](#whats-new) · [Core Capabilities](#core-capabilities) · [Extensions](community-extensions/CONTRIBUTING.md) · [Architecture](#architecture) · [Build & CI](#building-from-source)

</div>

---

> [!NOTE]
> ### AI Development Disclosure
> PySlate was designed, engineered, and iterated using **Google AI Studio**. From Jetpack Compose Material 3 screens and adaptive tablet layouts to the on-device Python interpreter, intelligent `.pyi` code completion engine, Git/Checkpoint systems, and Robolectric test suite, Google AI Studio played a central role across the entire development lifecycle.

---

## Latest Release

<!-- LATEST_RELEASE_START -->
### Latest Release Overview — [v0.4.0](https://github.com/henni9000/pyslate/releases/tag/v0.4.0)

> **Version:** `v0.4.0` (build `400`) · **Date:** `2026-12-12` · **Type:** Feature / Minor Release  
> **APK Artifact:** [`pyslate-v0.4.0-build400.apk`](https://github.com/henni9000/pyslate/releases/tag/v0.4.0) · [**Open Release on GitHub ↗**](https://github.com/henni9000/pyslate/releases/tag/v0.4.0)

**Features & Improvements**
- Pro-IDE UI overhaul with compact micro-buttons, refined dark sidebar tabs (`Files`, `Outline`, `Envs`, `Git`, `Ext`), and reliable wide-screen terminal toggling
- Working live Search & Replace (`Ctrl+F`) with Regex, Case-Sensitive (`Aa`), Whole-Word (`\b`), real-time match navigation, and Replace / Replace All
- Universal `.pyi` stub & chained attribute Python autocomplete plus automatic missing-import detection and package installer prompts
- Optional Code Checkpoints (toggleable in Settings) with automatic pre-run history, manual snapshots, line diffs, and one-tap restore
- PyPI package version selector with real active network verification and Android ABI / dependency compatibility warnings
- Community GitHub extension registry (`community-extensions/`) and local `.zip` plugin support for declarative packs and Python runtime hooks
- Pro Dev Tools: Symbol Outline tree, Run Configurations (CLI args, env vars, cwd), live Regex & JSON inspector, clickable tracebacks, and REPL history
- Automated CI release sync that updates the README Version badge link and publishes a categorized release overview on every build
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
- **Auto-Updated README Version Badge & Overview** — Every CI release automatically updates the Version button at the top of `README.md` to link directly to the newest release tag alongside a short overview of every update.

---

## Core Capabilities

| Area | Highlights |
| :--- | :--- |
| **Code Editor & UX** | Built on **Sora Editor**, customizable accent colors & 6 dark syntax presets (*PySlate Slate, Monokai, Dracula, One Dark, Nord, GitHub Dark*), bracket matching, line-start `#` comment toggle, responsive hardware/IME keyboard handling, and **Zen Mode**. |
| **Smart Tooling** | Universal `.pyi` & chained autocomplete, missing-import detector, live PEP 8 linting with `+import` quick-fix, PEP 8 formatter, **Symbol Outline**, **Search & Replace**, **Dev Tools** (Regex & JSON), **Docs & Snippets Hub**, and **Command Palette** (`Ctrl+P` / `:line`). |
| **Python 3.13 Engine** | On-device execution supporting classes, inheritance, `@property`, decorators, generators (`yield` / `yield from`), `match`/`case`, closures, f-strings with format specs, exceptions hierarchy, relative package imports, custom **Run Configurations**, and clickable tracebacks. |
| **Packages & Venvs** | Isolated virtual environments, full **PyPI version selector** for pure-Python `.whl` packages, live connectivity checks, Android ABI / dependency compatibility warnings, and `requirements.txt` export. |
| **Checkpoints & Git** | Optional automatic + manual **Code Checkpoints** with line diffs & restore, paired with full **Eclipse JGit** (`init`, `clone`, `commit`, `pull`, `push`, inline diffs) and optional **Google Sign-In + Firebase Firestore** sync. |
| **Extensions System** | Dual-mode plugin engine loading community registry packages from GitHub (`community-extensions/`) or local `.zip` archives — supporting declarative snippets, themes, commands, and sandboxed Python hooks. |
| **Graphics & Output** | Live `pygame` window dialog (touch-to-mouse translation, virtual D-Pad + A/B buttons, FPS readout, PNG snapshot export), `PIL.Image` / `ImageDraw` rendering, and automatic file-tree sync. |
| **Debugger & Service** | Gutter breakpoints, **Step Over / Step Into / Step Out / Continue**, call stack & variable inspector, watch expressions, persistent **REPL history**, and an Android **Foreground Service** for background execution. |

---

## Stdlib & Android Bridge

<details>
<summary><strong>Included Python Modules & Native Android APIs</strong></summary>

### Built-in Python & Enriched Stdlib
`math`, `cmath`, `random`, `statistics`, `decimal`, `fractions`, `json`, `csv`, `re`, `datetime`, `time`, `collections` (`Counter`, `deque`, `defaultdict`, `namedtuple`), `itertools`, `functools` (`lru_cache`, `reduce`), `dataclasses`, `typing`, `pathlib`, `io` (`StringIO`), `os`, `sys`, `hashlib`, `base64`, `heapq`, `bisect`, `sqlite3`, `asyncio`, `uuid`, `urllib.parse`, `yaml`, `pygame`, `PIL` (`Image`, `ImageDraw`, `ImageFont`), `android`.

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
│   ├── scripts/                   # Smart SemVer resolver, README & release notes updater, keystore tools
│   └── workflows/                 # Automated CI unit/Robolectric tests, APK build & README/release sync
├── community-extensions/          # Approved community extension registry & contributor guide
├── app/src/main/java/com/example/
│   ├── auth/                      # Google Sign-In via Credential Manager
│   ├── checkpoint/                # Optional automatic & manual Code Checkpoints + diff engine
│   ├── editor/                    # Sora bindings, .pyi/chained autocomplete, missing-import detector, linter
│   ├── extension/                 # Community GitHub & ZIP extension installer + Python hook runner
│   ├── git/                       # Eclipse JGit wrapper (clone, commit, pull, push, diff)
│   ├── model/                     # IDE UI models, syntax palettes, DataStore preferences
│   ├── runtime/                   # On-device Python 3.13 interpreter, stdlib, Pygame, PyPI version resolver
│   ├── service/                   # Foreground Service for background script execution
│   ├── sync/                      # Optional Firebase cloud sync repository
│   ├── ui/
│   │   ├── components/            # Pro-IDE dialogs, Search & Replace, Dev Tools, Sidebar, Terminal, Docs Hub
│   │   ├── screens/               # Workspace IDE, Settings, Sync Center, Welcome screens
│   │   └── theme/                 # Slate + Accent M3 theme and JetBrains Mono typography
│   ├── update/                    # Pre-1.0 GitHub Release checker & animated in-app APK installer
│   ├── viewmodel/                 # IdeViewModel state orchestration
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

### Versioning & Smart In-App Updates
PySlate is in active pre-1.0 development (`v0.4.0`, tracked in [`version.properties`](version.properties)). Every release increments `VERSION_CODE` monotonically so Android can upgrade in-place over previous installs.

The automated GitHub Actions pipeline uses a **Smart SemVer Resolver** ([`.github/scripts/resolve_version.py`](.github/scripts/resolve_version.py)) alongside [`.github/scripts/update_readme.py`](.github/scripts/update_readme.py):
- **Small Code Changes (`x.x.+1`)** — Triggered by bug fixes, refactoring, documentation, or small diffs (`fix:`, `chore:`, `docs:`, under 8 files or 250 lines changed). For example, `v0.4.0` → `v0.4.1`.
- **Big Updates (`x.+1.0`)** — Triggered by feature additions, breaking changes, or large updates (`feat:`, `feat!:`, `BREAKING CHANGE:`, `major:`, or diffs of 8+ files / 250+ lines). For example, `v0.4.x` → `v0.5.0`.
- **Automatic README & Release Overview Sync** — After publishing each release, CI automatically updates the Version button in `README.md` to link directly to the newest release tag (`releases/tag/vX.Y.Z`) and refreshes the categorized **Latest Release Overview** in both `README.md` and the GitHub Release notes.
- **Manual Overrides** — Push a git tag (e.g. `git tag v0.5.0 && git push --tags`) or use the GitHub Actions **Run workflow** dropdown to select `auto`, `minor`, or `patch`, or specify an exact version override.
- **In-App Installation** — Every published release attaches the built APK (`pyslate-vX.Y.Z-buildNNN.apk`) so installed copies check, download, verify, and launch the Android package installer directly inside PySlate.
