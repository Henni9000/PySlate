# PySlate

> A modern, minimalist, and distraction-free Python IDE designed for Android.

PySlate provides an on-device Python development environment built with Jetpack Compose and Material Design 3. It combines code editing, an interactive REPL, an on-device Python runtime, interactive graphical window support (`pygame` & `PIL`), a visual debugger, built-in Git version control, and optional cloud synchronization.

---

## AI Development Disclosure

This application was engineered and developed with the assistance of **Google AI Studio**. From architecture design and Jetpack Compose user interfaces to the on-device Python interpreter, debugger, and automated testing suite, Google AI Studio was used as an integral part of the development lifecycle.

---

## Highlights & Features

### 1. Minimalist & Distraction-Free Mobile Coding
- **Monochrome & Custom Theming:** Dark slate design system with customizable primary accent colors and a live preview palette.
- **Multiple Syntax Themes:** Choose between PySlate Slate, Monokai, Dracula, One Dark, Nord, and GitHub Dark.
- **Mobile Coding Toolbar:** Quick access toolbar docked above the soft keyboard for essential symbols (`Tab`, indent/outdent, `()`, `[]`, `{}`, `:`, quotes, and arrow keys).
- **Line-Start Hashtag (#) Shortcut:** Toggling `#` inserts comments at column 0 for clean formatting (configurable in Settings).
- **Physical & Soft Keyboard Aware:** Detects hardware keyboards while offering a one-tap soft keyboard toggle whenever needed.
- **Zen Mode:** Fullscreen distraction-free editor mode with a single tap.

### 2. Built-in On-Device Python Runtime & Graphics
- **Python 3.13 Runtime:** Executes scripts directly on-device without requiring external servers or root access.
- **Interactive REPL & Terminal:** Real-time output streaming, standard input support, and instant code snippet evaluation.
- **File Generation & Live Workspace Sync:** Scripts generating output files (`open()`, `csv`, `pathlib.Path`, `PIL.Image`, `pygame.image.save()`) immediately sync with the workspace file explorer.
- **Integrated Image Viewer:** Preview generated `.png`, `.jpg`, `.webp`, and `.bmp` files directly inside the IDE.
- **Interactive Pygame Window Support:** Live graphical window dialog with touch-to-mouse event translation, toggleable virtual D-Pad and action buttons, live FPS counter, and PNG snapshot export.
- **Smart Import Resolution:** Automatic detection for missing imports with one-click PyPI installation support.
- **Background Execution:** Android Foreground Service support for long-running scripts and local servers.

### 3. Visual Debugger
- **Breakpoints:** Tap line numbers in the gutter to set or clear active breakpoints.
- **Stepping Controls:** Step Over, Step Into, Step Out, and Continue execution flow.
- **Inspect State:** Live Call Stack inspection, local and global variable evaluation, and custom watch expressions.

### 4. Project & File Management
- **Local & Scoped Storage:** Manage multiple local workspaces or open external directory trees using Android Storage Access Framework (SAF).
- **Command Palette:** Quick-action modal (`Ctrl+P`) with jump-to-line (`:42`), file search, and IDE actions.
- **Project-Wide Search & Replace:** Multi-file text search with case sensitivity and regular expression matching.
- **Project Templates:** One-tap starter templates for Pygame games, Pillow digital art, and CSV reports.
- **Developer QoL Tools:** Quick-fix auto-import chip (`+import`), duplicate line (`DUP`), delete line (`DEL`), and PEP 8 code formatting.

### 5. Version Control & Cloud Sync
- **Built-in Git (JGit):** Initialize repositories, clone via HTTPS, stage and commit changes, push/pull with remote branches, and view visual line diffs.
- **Optional Firebase Cloud Sync:** Sign in with Google to back up and synchronize workspace source files and IDE settings across devices while excluding virtual environments and build caches.

---

## Tech Stack & Architecture

- **Language:** Kotlin 2.0+
- **UI Framework:** Jetpack Compose with Material Design 3
- **Code Editor Component:** [Sora Editor](https://github.com/Rosemoe/sora-editor)
- **Version Control Engine:** Eclipse JGit
- **Persistence & Preferences:** Android Jetpack DataStore & Coroutines Flow
- **Cloud Backend:** Firebase Firestore & Google Sign-In via Android Credential Manager
- **Testing:** JUnit 4 & Robolectric for JVM-based verification
- **CI/CD:** GitHub Actions automated workflow for continuous dev APK builds

---

## Project Structure

```text
├── .github/workflows/         # Continuous integration (dev APK builds)
├── app/
│   ├── src/main/java/com/example/
│   │   ├── editor/            # Sora editor bindings, diagnostics, syntax highlighters
│   │   ├── git/               # Git repository management via JGit
│   │   ├── model/             # IDE state models, settings, and DataStore persistence
│   │   ├── runtime/           # On-device Python interpreter, Pygame engine, stdlib
│   │   ├── service/           # Background foreground execution service
│   │   ├── sync/              # Firebase Firestore cloud sync repository
│   │   ├── ui/
│   │   │   ├── components/    # Coding toolbar, terminal pane, Pygame & image dialogs
│   │   │   ├── screens/       # Workspace, settings, sync, and welcome screens
│   │   │   └── theme/         # Material 3 colors, typography, and dark palette
│   │   └── workspace/         # Local workspace and SAF document repository
│   └── src/test/java/         # Unit and Robolectric tests
├── build.gradle.kts           # Top-level Gradle configuration
└── metadata.json              # Platform metadata
```

---

## Building from Source

### Prerequisites
- Android Studio Ladybug (or newer)
- JDK 17
- Android SDK 36 (Minimum SDK: 24)

### Steps
1. Clone the repository:
   ```bash
   git clone https://github.com/your-username/pyslate.git
   cd pyslate
   ```
2. Build the debug APK with Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
3. Run the unit and Robolectric tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```
4. Output APK location:
   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```

---

## Automated Builds (CI)

A GitHub Actions workflow is configured under `.github/workflows/android-dev-apk.yml`. Every push and pull request runs unit tests and automatically produces downloadable debug APK artifacts.
