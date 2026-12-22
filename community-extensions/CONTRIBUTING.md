# PySlate Community Extensions — Developer & Contribution Guide

Welcome to the **PySlate Community Extensions** documentation! Extensions let you customize PySlate with reusable Python code snippets, pre-save formatting/automation hooks, and editor extensions — either **locally via `.zip` sideloading** or **publicly in the in-app Community tab** via Pull Request.

---

## Table of Contents

1. [How PySlate Extensions Work](#how-pyslate-extensions-work)
2. [Folder Structure](#folder-structure)
3. [Manifest Schema (`manifest.json`)](#manifest-schema-manifestjson)
4. [Supported Capabilities](#supported-capabilities)
5. [Writing Snippets (`snippets.json`)](#writing-snippets-snippetsjson)
6. [Writing Python Hooks (`hooks.py`)](#writing-python-hooks-hookspy)
7. [Testing Locally on Android (`.zip` Sideload)](#testing-locally-on-android-zip-sideload)
8. [Publishing to the Community Registry](#publishing-to-the-community-registry)
9. [Review & Security Guidelines](#review--security-guidelines)

---

## How PySlate Extensions Work

PySlate loads extensions in two ways:

| Mode | How Users Install It | Best For |
| :--- | :--- | :--- |
| **Community Registry** | **Sidebar → Extensions → Community** | Public extensions listed in [`registry.json`](registry.json) |
| **Local `.zip` Sideload** | **Sidebar → Extensions → ZIP** | Testing your extension before submitting a PR, or private workflows |

> [!NOTE]
> The built-in Community browser currently reads metadata from [`registry.json`](registry.json) and installs starter payloads for `SNIPPETS` and `PYTHON_HOOK` extensions. When sideloading via **ZIP**, PySlate extracts your exact `manifest.json`, `snippets.json`, `hooks.py`, and supporting files directly.

---

## Folder Structure

Create a folder named after your extension's unique kebab-case ID inside `community-extensions/<extension-id>/`:

```text
community-extensions/
├── README.md                        # Overview & installed extension index
├── CONTRIBUTING.md                  # This guide
├── registry.json                    # Central catalog fetched by the PySlate app
└── <extension-id>/                  # Example: python-async-helpers
    ├── manifest.json                # Required: extension metadata & capabilities
    ├── README.md                    # Recommended: usage docs & examples
    ├── snippets.json                # Optional: autocomplete & snippet entries
    └── hooks.py                     # Optional: sandboxed Python pre-save hooks
```

---

## Manifest Schema (`manifest.json`)

Every extension **must** include a valid `manifest.json` file at its root.

```json
{
  "id": "clean-code-hooks",
  "name": "Clean Code Auto-Hooks",
  "version": "1.0.0",
  "description": "Strips trailing whitespace and normalizes newlines automatically on file save.",
  "author": "your-github-handle",
  "source": "COMMUNITY_GITHUB",
  "capabilities": ["PYTHON_HOOK", "SNIPPETS"],
  "permissions": ["editor.read", "editor.write"],
  "repoUrl": "https://github.com/Henni9000/PySlate/tree/main/community-extensions/clean-code-hooks"
}
```

### Field Reference

| Field | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `id` | `string` | Yes | Unique lowercase kebab-case identifier (must match folder name, e.g. `my-python-helper`). |
| `name` | `string` | Yes | Short human-readable title displayed in the Extensions sidebar. |
| `version` | `string` | Yes | Semantic version string (e.g. `1.0.0`). |
| `description` | `string` | Yes | Concise 1-sentence summary of what the extension adds. |
| `author` | `string` | Yes | Your name or GitHub username. |
| `source` | `string` | No | Use `"COMMUNITY_GITHUB"` for registry PRs (`"LOCAL"` is assigned automatically for local ZIP imports). |
| `capabilities` | `string[]` | No | List of capabilities (defaults to `["SNIPPETS"]` if omitted). See below. |
| `permissions` | `string[]` | Required for hooks | Enforced least-privilege scopes (deny-by-default if omitted): `"editor.read"`, `"editor.write"`, `"workspace.read"`, `"workspace.write"`. |
| `repoUrl` | `string` | Recommended | Direct link to your extension folder or upstream repository. |

---

## Supported Capabilities

| Capability | Status in Current Runtime | Expected File / Behavior |
| :--- | :--- | :--- |
| `SNIPPETS` | **Active** | Loads entries from `snippets.json` into editor autocomplete whenever enabled. |
| `PYTHON_HOOK` | **Active** | Runs `on_pre_save(file_path, content)` in `hooks.py` before a file is saved. |
| `LINT_RULES` | **Manifest badge / metadata** | Displays capability badge in the UI; custom declarative JSON rule loading is planned. |
| `THEME` | **Manifest badge / metadata** | Displays capability badge in the UI; custom JSON theme loading is planned. |
| `TEMPLATES` | **Manifest badge / metadata** | Reserved in `ExtensionCapability` for future project/file templates. |

---

## Writing Snippets (`snippets.json`)

If your extension includes `SNIPPETS`, place a JSON array in `snippets.json`:

```json
[
  {
    "trigger": "reqget",
    "title": "Requests GET (with timeout)",
    "summary": "Safe HTTP GET request checking status code",
    "code": "resp = requests.get(url, timeout=5)\nif resp.status_code == 200:\n    data = resp.json()"
  },
  {
    "trigger": "dataclass_model",
    "title": "Dataclass Template",
    "summary": "Standard typed Python dataclass boilerplate",
    "code": "from dataclasses import dataclass\n\n@dataclass\nclass Item:\n    name: str\n    count: int = 0"
  }
]
```

### Snippet Rules
- **`trigger`** *(required)*: Keyword typed in the editor to match this snippet. Keep it short and alphanumeric/underscore (no spaces).
- **`title`** *(optional)*: Friendly label shown alongside the completion (defaults to `trigger`).
- **`summary`** *(optional)*: Short explanation of what the snippet inserts.
- **`code`** *(required)*: Snippet body inserted into the editor. Escape newlines as `\n` and quotes cleanly inside JSON.

---

## Writing Python Hooks (`hooks.py`)

Extensions declaring `PYTHON_HOOK` can include a `hooks.py` file. PySlate runs it inside its **on-device Kotlin Python-subset interpreter** in **sandboxed hook mode** whenever a user saves a file and your extension is enabled:
- **Positive module allowlist:** Only safe pure-Python modules (`re`, `json`, `math`, `cmath`, `decimal`, `fractions`, `statistics`, `string`, `textwrap`, `datetime`, `time`, `hashlib`, `base64`, `uuid`, `collections`, `itertools`, `functools`, `dataclasses`, `enum`, `contextlib`, `io`, `heapq`, `bisect`, `copy`, `pprint`, `struct`, `typing`, `abc`, `csv`, `yaml`) can be imported. Everything else (`android`, `os`, `sys`, `pathlib`, `shutil`, `glob`, `sqlite3`, `requests`, `urllib`, `socket`, `ssl`, `http`, `pygame`, `PIL`, workspace modules, etc.) is rejected with `PermissionError`.
- **Interpreter-enforced execution timeout:** Each hook has a strict `1.5s` execution budget checked inside statements, loops, comprehensions, function calls, and `time.sleep(...)` so endless loops or deep recursion abort cleanly without stalling saves.
- **Workspace-confined paths:** `open(...)` is strictly confined to canonicalized paths inside the active local project workspace (parent traversal `..`, symlinks pointing outside the workspace, prefix-matching sibling directories, and arbitrary absolute paths are rejected; external SAF/device saves disable disk access completely).

### `on_pre_save(file_path, content)`

```python
# hooks.py

def on_pre_save(file_path, content):
    """
    Called right before PySlate writes a file to disk.

    Args:
        file_path (str): Relative or workspace file path (e.g. "main.py").
        content (str): Current buffer text.

    Returns:
        str | None: Updated file content, or None to keep the file unchanged.
    """
    if not file_path.endswith(".py"):
        return None

    lines = [line.rstrip() for line in content.splitlines()]
    normalized = "\n".join(lines).rstrip("\n") + "\n"
    return normalized
```

### Best Practices for Hooks
- **Guard by file extension** (`if not file_path.endswith(".py"): return None`) so you don't rewrite `README.md`, `.json`, or `.txt` files unintentionally.
- **Stay within PySlate's Python subset:** Avoid native C-extension imports (`numpy`, `ctypes`, `subprocess`, etc.) and keep execution fast, since `on_pre_save` runs synchronously on save.
- **Be idempotent:** Running `on_pre_save` twice on the same file should produce identical output.
- **Fail safely:** Avoid mutating anything outside the returned string.

---

## Testing Locally on Android (`.zip` Sideload)

Before submitting a Pull Request, test your package directly on your device:

1. Create a folder containing your `manifest.json` and extension files (`snippets.json`, `hooks.py`).
2. Compress it into a `.zip` archive (either zip the contents directly so `manifest.json` is at the archive root, or zip the single extension folder):
   ```bash
   cd community-extensions/my-extension
   zip -r ../my-extension.zip manifest.json snippets.json hooks.py README.md
   ```
3. Copy `my-extension.zip` to your Android device.
4. Open **PySlate → Sidebar → Extensions → ZIP** and select `my-extension.zip`.
5. Confirm your extension appears under **Installed**, toggle it **ON**, and verify your snippets and/or save hooks behave as expected.

---

## Publishing to the Community Registry

1. **Fork** the `Henni9000/PySlate` repository and create a feature branch:
   ```bash
   git checkout -b ext/my-extension
   ```
2. **Add your extension folder** under `community-extensions/<extension-id>/` with at least `manifest.json` and a `README.md`.
3. **Register your extension** by adding an entry to [`community-extensions/registry.json`](registry.json):
   ```json
   {
     "id": "my-extension",
     "name": "My Extension",
     "version": "1.0.0",
     "description": "Short 1-sentence description of what this extension does",
     "author": "your-github-handle",
     "capabilities": ["SNIPPETS"],
     "permissions": [],
     "repoUrl": "https://github.com/Henni9000/PySlate/tree/main/community-extensions/my-extension"
   }
   ```
4. **Validate all JSON files** (`manifest.json`, `snippets.json`, and `registry.json`) before committing:
   ```bash
   python3 -m json.tool community-extensions/registry.json > /dev/null
   python3 -m json.tool community-extensions/my-extension/manifest.json > /dev/null
   ```
5. **Open a Pull Request** describing what your extension does, how it was tested (via `.zip` sideload), and any permissions requested.

---

## Review & Security Guidelines

To protect PySlate users, every community PR is checked against these rules:
- **No obfuscated code:** `hooks.py` must be clean, readable Python source — no `base64`/`exec` payloads or hidden network calls.
- **Minimal permissions (enforced):** Extensions are deny-by-default. Declare only what your hook actually requires (`"editor.read"` to run/inspect on save, `"editor.write"` to modify saved content, `"workspace.read"`/`"workspace.write"` for non-sensitive files inside the active project).
- **Valid JSON & matching IDs:** The `id` in `manifest.json`, `registry.json`, and the folder name must match exactly.
- **License compatibility:** All community contributions are shared under terms compatible with PySlate's [MIT License](../LICENSE).
