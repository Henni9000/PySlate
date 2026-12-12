# PySlate Community Extensions & Contribution Guide

Willkommen im Community-Extensions-Repository für **PySlate**!
Hier können Entwickler und Community-Mitglieder eigene Erweiterungen einreichen, weiterentwickeln und per Pull Request (PR) / Merge Request zur Überprüfung bereitstellen.

## 📁 Ordnerstruktur für neue Extensions

Erstelle für deine Extension einen neuen Unterordner unter `community-extensions/<extension-id>/`:

```text
community-extensions/
├── registry.json                    # Zentraler Index aller freigegebenen Extensions
├── CONTRIBUTING.md                  # Diese Anleitung
└── <extension-id>/
    ├── manifest.json                # Erforderliche Metadaten
    ├── README.md                    # Dokumentation & Anwendungsbeispiele
    ├── snippets.json                # Optional: Zusätzliche Autocomplete-Snippets
    ├── theme.json                   # Optional: Syntax-Farbpalette
    ├── lint_rules.json              # Optional: Benutzerdefinierte Linter-Muster
    └── hooks.py                     # Optional: Sandboxed Python-Hooks
```

## 📄 Manifest-Format (`manifest.json`)

```json
{
  "id": "meine-coole-extension",
  "name": "Meine Coole Extension",
  "version": "1.0.0",
  "description": "Erkläre kurz, was die Extension für Entwickler tut.",
  "author": "Dein Name / GitHub-Handle",
  "source": "COMMUNITY_GITHUB",
  "capabilities": ["SNIPPETS", "PYTHON_HOOK"],
  "permissions": ["editor.read", "editor.write"],
  "repoUrl": "https://github.com/DeinUser/DeinRepo"
}
```

### Unterstützte `capabilities`:
- `THEME`: Eigene Dark/Syntax-Paletten für den Code-Editor.
- `SNIPPETS`: Produktiv-Snippets, die automatisch in PySlates Autocomplete und Docs-Hub erscheinen.
- `LINT_RULES`: Benutzerdefinierte PEP-8- oder Clean-Code-Prüfungen.
- `PYTHON_HOOK`: Python-Funktionen, die über PySlates Interpreter für Editor-Aktionen ausgeführt werden (z. B. Formatierer, Import-Sortierung).

## 🚀 Einreichung per Pull Request

1. Forke das Repository und erstelle einen Branch: `git checkout -b ext/meine-extension`.
2. Füge deinen Ordner unter `community-extensions/<deine-id>/` hinzu.
3. Trage deine Extension in `community-extensions/registry.json` ein.
4. Eröffne einen Pull Request. Nach Überprüfung wird deine Extension gemerged und erscheint direkt in der PySlate-App aller Nutzer!
