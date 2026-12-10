<div align="center">

# PySlate

**A minimalist, adaptive Python IDE & on-device runtime built natively for Android.**

[![Version](https://img.shields.io/badge/Version-v0.2.0%20(Pre--1.0%20Dev)-F59E0B?style=for-the-badge)](#versioning--in-app-updates)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4%20%7C%20Compose%20M3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Python Runtime](https://img.shields.io/badge/Python-3.13%20On--Device-3776AB?style=for-the-badge&logo=python&logoColor=white)](#on-device-python-runtime--packages)
[![Android Dev APK CI](https://github.com/henni9000/pyslate/actions/workflows/android-dev-apk.yml/badge.svg?style=for-the-badge)](.github/workflows/android-dev-apk.yml)
[![Built with Google AI Studio](https://img.shields.io/badge/Built%20with-Google%20AI%20Studio-4285F4?style=for-the-badge&logo=google&logoColor=white)](#ai-development-disclosure)

[What's New](#whats-new) · [Core Capabilities](#core-capabilities) · [Stdlib & Android Bridge](#stdlib--android-bridge) · [Architecture](#architecture) · [Build & CI](#building-from-source)

</div>

---

> [!NOTE]
> ### AI Development Disclosure
> PySlate was designed, engineered, and iterated using **Google AI Studio**. From Jetpack Compose Material 3 screens and adaptive tablet layouts to the on-device Python interpreter, intelligent code completion engine, Git integration, and Robolectric test suite, Google AI Studio played a central role across the entire development lifecycle.

---

## What's New

- **Context-Aware Python Autocomplete** — Real-time completion popup triggered automatically as you type or immediately after `.`, resolving:
  - Imported packages and aliases (`import math`, `import json as js`, `from collections import Counter`)
  - Workspace `.py` modules and installed pure-Python `site-packages` libraries
  - Locally defined functions, classes, methods, `self.` / `cls.` fields, and inferred variable types
  - Built-in functions, Python keywords, and multi-line snippet templates
- **In-App Docs & Code Snippets Hub** — Searchable reference catalog categorized into **Builtins**, **Stdlib**, **Android & GUI**, and **Snippets**, featuring signatures, explanations, one-tap clipboard copy, and direct cursor-indented insertion into the active editor.
- **Accidental Drawer Swipe Lock** — The left sidebar drawer no longer opens unintentionally while scrolling or panning horizontally through long code lines on phones; it opens cleanly via the menu button or command palette and closes on scrim tap, swipe-left, or system Back.
- **Device-Wide File Explorer & Hex Inspector** — Browse local app workspaces, scoped external storage (SAF), or device directories anywhere you have permission, with MIME classification, text previews, image viewing, and an embedded binary hex dump viewer.
- **Responsive Tablet & Foldable Graphics** — Adaptive side-by-side workspace panes on wide screens (`>= 720dp`) and aspect-ratio-accurate `pygame` / `PIL` rendering windows that scale seamlessly across portrait phones, tablets, and foldables.
- **Deep Android System Integration** — Native `android` Python module (`toast`, `notify`, `vibrate`, clipboard, device & battery telemetry, share sheets), Android **Open With PySlate** intent support for `.py` / `.pyi` / `.txt` / `.json` files, Share-to-IDE snippet import, and App Launcher shortcuts.
- **Pre-1.0 Versioning & In-App Updates (`v0.2.0`)** — Tracks semantic pre-1.0 versions (`0.x.y`) from `version.properties`, compares against GitHub Releases (including optional pre-releases), and opens new APK downloads cleanly when a newer version is published.
- **Repaired GitHub Actions CI Pipeline** — Updated CI workflow to Temurin **JDK 21** (matching AGP 9.1.1 / Gradle 9.3.1 / Android SDK 36), hardened SDK license acceptance, resilient `debug.keystore` decoding, and automated versioned APK & GitHub Release publishing on `v*` tags.

---

## Core Capabilities

| Area | Highlights |
| :--- | :--- |
| **Code Editor & UX** | Built on **Sora Editor**, customizable accent colors & 6 dark syntax presets (*PySlate Slate, Monokai, Dracula, One Dark, Nord, GitHub Dark*), bracket matching, line-start `#` comment toggle, hardware-keyboard detection with manual IME toggle, and distraction-free **Zen Mode**. |
| **Smart Tooling** | Live PEP 8 / unused-import linting, one-tap `+import` quick-fix chip, PEP 8 formatter, **Docs & Snippets Hub**, Quick Doc hover inspector, duplicate/delete line actions, and **Command Palette** (`Ctrl+P` / `:line` jump). |
| **Python 3.13 Engine** | On-device execution supporting classes, inheritance, `@property`, decorators, generators (`yield` / `yield from`), `match`/`case`, `nonlocal`/`global` closures, f-strings with format specs, exceptions hierarchy, relative package imports, and circular import handling. |
| **Packages & Venvs** | Multiple isolated virtual environments, one-tap PyPI pure-Python wheel (`.whl`) installation into `site-packages`, missing import auto-detection, and `requirements.txt` export. |
| **Graphics & Output** | Live `pygame` window dialog (touch-to-mouse translation, toggleable virtual D-Pad + A/B buttons, FPS readout, PNG snapshot export), `PIL.Image` / `ImageDraw` rendering, and automatic file-tree sync when scripts generate files. |
| **Debugger & Service** | Gutter breakpoints, **Step Over / Step Into / Step Out / Continue**, call stack & local/global variable inspector, watch expressions, interactive REPL, and an Android **Foreground Service** for background execution. |
| **Files, Git & Sync** | Local multi-project workspaces, SAF external folders, **Device File Explorer**, project-wide regex Search & Replace, **Eclipse JGit** (`init`, `clone`, `commit`, `pull`, `push`, inline diffs), and optional **Google Sign-In + Firebase Firestore** project & settings sync. |

---

## Stdlib & Android Bridge

<details>
<summary><strong>Included Python Modules & Native Android APIs</strong></summary>

### Built-in Python & Enriched Stdlib
`math`, `cmath`, `random`, `statistics`, `decimal`, `fractions`, `json`, `csv`, `re`, `datetime`, `time`, `collections` (`Counter`, `deque`, `defaultdict`, `namedtuple`), `itertools`, `functools` (`lru_cache`, `reduce`), `dataclasses`, `typing`, `pathlib`, `io` (`StringIO`), `os`, `sys`, `hashlib`, `base64`, `heapq`, `bisect`, `sqlite3`, `asyncio`, `uuid`, `urllib.parse`, `yaml`, `pygame`, `PIL` (`Image`, `ImageDraw`, `ImageFont`).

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
| `Ctrl + R` | Run active script |
| `F5` | Start visual debugger with breakpoints |
| `Ctrl + S` | Save active file (runs PEP 8 format if enabled) |
| `Ctrl + P` | Open Command Palette (`:42` jumps to line 42) |
| `Ctrl + F` | Open project-wide Search & Replace |
| Toolbar `#` | Toggle `# ` comment at line start (configurable in Settings) |
| Menu button / Tablet toggle | Open file, environment, Git, and plugin sidebar |

---

## Architecture

<details>
<summary><strong>Tech Stack & Project Structure</strong></summary>

### Tech Stack
- **Language:** Kotlin `2.4.21` + Coroutines & `StateFlow`
- **UI Framework:** Jetpack Compose (`BOM 2024.09.00`) + Material Design 3
- **Editor Component:** Sora Editor `0.23.6`
- **Version Control:** Eclipse JGit `5.13.5`
- **Cloud & Auth:** Firebase Auth + Firestore (`BOM 35.1.0`), Jetpack Credential Manager (Google Sign-In)
- **Persistence:** Jetpack DataStore Preferences `1.1.7`
- **Verification:** JUnit `4.13.2` + Robolectric `4.16.1`

### Repository Layout
```text
├── .github/workflows/
│   └── android-dev-apk.yml        # Automated CI unit tests & debug APK artifact build
├── app/src/main/java/com/example/
│   ├── editor/                    # Sora language bindings, autocomplete engine, docs catalog, linter
│   ├── git/                       # Eclipse JGit wrapper (clone, commit, pull, push, diff)
│   ├── model/                     # IDE UI models, syntax palettes, DataStore preferences
│   ├── runtime/                   # On-device Python interpreter, stdlib modules, Pygame & Wheel resolver
│   ├── service/                   # Foreground Service for background script execution
│   ├── sync/                      # Optional Firebase cloud sync & Google Sign-In repository
│   ├── ui/
│   │   ├── components/            # Editor bridge, Docs & Snippets Hub, Device Explorer, Toolbar, Terminal
│   │   ├── screens/               # Workspace IDE, Settings, Sync Center, Welcome screens
│   │   └── theme/                 # Slate + Accent M3 theme and JetBrains Mono typography
│   ├── viewmodel/                 # IdeViewModel state orchestration
│   └── workspace/                 # Local project storage, SAF trees & device-wide file repository
└── app/src/test/java/com/example/ # Core interpreter, completion, scaling & Robolectric UI/VM tests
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

### Versioning & In-App Updates
PySlate is currently in pre-1.0 development (`v0.2.0`, configured in [`version.properties`](version.properties)). Every release must increment `VERSION_CODE` monotonically so Android upgrades in-place cleanly over earlier installs. Pushing a version tag (e.g. `git tag v0.2.1 && git push --tags`) triggers [`.github/workflows/android-dev-apk.yml`](.github/workflows/android-dev-apk.yml), computes a monotonic `versionCode`, runs `:app:testDebugUnitTest` and `:app:assembleDebug`, and publishes a GitHub Release with the versioned APK attached so installed copies detect the update in **Settings → Updates**.
