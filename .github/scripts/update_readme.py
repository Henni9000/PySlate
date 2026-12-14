#!/usr/bin/env python3
"""
Updates README.md (and optionally version.properties) for every PySlate release,
and generates concise release notes summarizing all updates in the release.

Behavior:
  1. Updates the custom Version badge button in README.md so its label shows the
     newest release tag (vX.Y.Z) and clicking it opens that exact GitHub Release URL.
  2. Updates inline version text in README.md ("Versioning & Smart In-App Updates").
  3. Collects commit updates since the previous release tag (excluding bot/skip-ci
     commits) and formats a short categorized overview.
  4. Replaces the <!-- LATEST_RELEASE_START --> ... <!-- LATEST_RELEASE_END -->
     section in README.md with the latest release metadata and update overview.
  5. Writes the formatted release notes to --notes-out (for GitHub Release creation).
"""

import argparse
import datetime
import os
import re
import subprocess
from typing import Dict, List, Optional, Tuple
from urllib.parse import quote


VERSION_BADGE_PATTERN = re.compile(
    r"\[\!\[Version\]\(https://img\.shields\.io/badge/Version-.+?\)\]\([^\r\n)]+\)"
)

LATEST_RELEASE_BLOCK_PATTERN = re.compile(
    r"<!-- LATEST_RELEASE_START -->.*?<!-- LATEST_RELEASE_END -->",
    re.DOTALL
)

INLINE_DEV_VERSION_PATTERN = re.compile(
    r"(PySlate is in active pre-1\.0 development \(`)v?[0-9A-Za-z._\-]+(`)"
)


def extract_update_notice(notice_path: str) -> str:
    if not notice_path or not os.path.isfile(notice_path):
        return ""
    with open(notice_path, "r", encoding="utf-8", errors="ignore") as f:
        raw = f.read()
    m = re.search(r"<!-- UPDATE_NOTICE_START -->(.*?)<!-- UPDATE_NOTICE_END -->", raw, re.DOTALL)
    return (m.group(1) if m else raw).strip()


def run_git(args: List[str]) -> Tuple[int, str]:
    try:
        proc = subprocess.run(
            ["git"] + args,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            check=False
        )
        return proc.returncode, proc.stdout.strip()
    except Exception:
        return -1, ""


def find_previous_tag(current_tag: str) -> Optional[str]:
    rc, out = run_git(["tag", "--sort=-v:refname"])
    if rc != 0 or not out:
        return None
    for line in out.splitlines():
        tag = line.strip()
        if tag.startswith("v") and tag != current_tag:
            return tag
    return None


def collect_release_commits(prev_tag: Optional[str], max_items: int = 25) -> List[str]:
    if prev_tag:
        rc, out = run_git(["log", f"{prev_tag}..HEAD", "--pretty=format:%s", "-n100"])
        if rc != 0 or not out:
            rc, out = run_git(["log", "--pretty=format:%s", f"-n{max_items}"])
    else:
        rc, out = run_git(["log", "--pretty=format:%s", f"-n{max_items}"])

    if rc != 0 or not out:
        return []

    commits: List[str] = []
    seen = set()
    for raw in out.splitlines():
        msg = raw.strip()
        if not msg:
            continue
        lower = msg.lower()
        if "[skip ci]" in lower or lower.startswith("merge pull request") or lower.startswith("merge branch"):
            continue
        if msg not in seen:
            seen.add(msg)
            commits.append(msg)
        if len(commits) >= max_items:
            break
    return commits


def categorize_commits(commits: List[str]) -> Dict[str, List[str]]:
    categories: Dict[str, List[str]] = {
        "Features & Improvements": [],
        "Bug Fixes": [],
        "Maintenance & Docs": [],
    }
    feat_re = re.compile(r"^(?:feat|feature|add|ui|ux|perf|refactor)(?:\([^)]+\))?\s*:\s*", re.IGNORECASE)
    fix_re = re.compile(r"^(?:fix|bugfix|hotfix|patch)(?:\([^)]+\))?\s*:\s*", re.IGNORECASE)
    chore_re = re.compile(r"^(?:chore|docs|ci|test|build|style)(?:\([^)]+\))?\s*:\s*", re.IGNORECASE)

    for c in commits:
        if feat_re.match(c):
            clean = feat_re.sub("", c).strip()
            categories["Features & Improvements"].append(clean[0].upper() + clean[1:] if clean else c)
        elif fix_re.match(c):
            clean = fix_re.sub("", c).strip()
            categories["Bug Fixes"].append(clean[0].upper() + clean[1:] if clean else c)
        elif chore_re.match(c):
            clean = chore_re.sub("", c).strip()
            categories["Maintenance & Docs"].append(clean[0].upper() + clean[1:] if clean else c)
        else:
            categories["Features & Improvements"].append(c[0].upper() + c[1:] if c else c)

    return {k: v for k, v in categories.items() if v}


def format_version_badge(version_name: str, repo_slug: str, is_prerelease: bool) -> str:
    clean_ver = version_name.lstrip("vV").strip()
    tag = f"v{clean_ver}"
    release_url = f"https://github.com/{repo_slug}/releases/tag/{tag}"
    suffix = " (Pre-1.0 Dev)" if is_prerelease else " (Release)"
    # Shields.io uses '__' for literal underscores and '--' for literal hyphens in path segments
    badge_text = f"{tag}{suffix}".replace("_", "__").replace("-", "--")
    encoded_text = quote(badge_text, safe="-_")
    color = "F59E0B" if is_prerelease else "10B981"
    return (
        f"[![Version](https://img.shields.io/badge/Version-{encoded_text}-{color}?style=for-the-badge)]"
        f"({release_url})"
    )


def build_overview_markdown(
    version_name: str,
    version_code: str,
    repo_slug: str,
    is_prerelease: bool,
    bump_type: str,
    bump_reason: str,
    commits: List[str],
    release_date: Optional[str] = None
) -> str:
    clean_ver = version_name.lstrip("vV").strip()
    tag = f"v{clean_ver}"
    release_url = f"https://github.com/{repo_slug}/releases/tag/{tag}"
    apk_name = f"pyslate-{tag}-build{version_code}.apk"
    date_str = release_date or datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    kind_label = (
        "Breaking Security / Structure Epoch" if bump_type == "epoch"
        else "Feature / Minor Release" if bump_type == "minor"
        else "Patch Release" if bump_type == "patch"
        else "Tagged Release"
    )

    lines = [
        f"### Latest Release Overview — [{tag}]({release_url})",
        "",
        f"> **Version:** `{tag}` (build `{version_code}`) · **Date:** `{date_str}` · **Type:** {kind_label}  ",
        f"> **APK Artifact:** [`{apk_name}`]({release_url}) · [**Open Release on GitHub ↗**]({release_url})",
        "",
    ]

    categorized = categorize_commits(commits)
    if categorized:
        for heading, items in categorized.items():
            lines.append(f"**{heading}**")
            for item in items:
                lines.append(f"- {item}")
            lines.append("")
    else:
        lines.append("**Updates in This Release**")
        if bump_reason:
            lines.append(f"- {bump_reason}")
        else:
            lines.append(f"- Automated release build `{tag}` (build `{version_code}`).")
        lines.append("")

    return "\n".join(lines).rstrip()


def update_readme_content(
    readme_text: str,
    version_name: str,
    version_code: str,
    repo_slug: str,
    is_prerelease: bool,
    bump_type: str,
    bump_reason: str,
    commits: List[str],
    release_date: Optional[str] = None
) -> str:
    clean_ver = version_name.lstrip("vV").strip()
    tag = f"v{clean_ver}"
    new_badge = format_version_badge(clean_ver, repo_slug, is_prerelease)

    updated = readme_text
    if VERSION_BADGE_PATTERN.search(updated):
        updated = VERSION_BADGE_PATTERN.sub(new_badge, updated, count=1)

    updated = INLINE_DEV_VERSION_PATTERN.sub(rf"\g<1>{tag}\g<2>", updated)

    overview_md = build_overview_markdown(
        version_name=clean_ver,
        version_code=version_code,
        repo_slug=repo_slug,
        is_prerelease=is_prerelease,
        bump_type=bump_type,
        bump_reason=bump_reason,
        commits=commits,
        release_date=release_date
    )
    marked_block = f"<!-- LATEST_RELEASE_START -->\n{overview_md}\n<!-- LATEST_RELEASE_END -->"

    if LATEST_RELEASE_BLOCK_PATTERN.search(updated):
        updated = LATEST_RELEASE_BLOCK_PATTERN.sub(lambda _: marked_block, updated, count=1)

    return updated


def update_version_properties(prop_path: str, version_name: str, version_code: str, repo_slug: str) -> None:
    clean_ver = version_name.lstrip("vV").strip()
    existing_repo = repo_slug
    if os.path.isfile(prop_path):
        with open(prop_path, "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                stripped = line.strip()
                if stripped.startswith("UPDATE_REPO=") and "=" in stripped:
                    val = stripped.split("=", 1)[1].strip()
                    if val:
                        existing_repo = val
                    break
    content = (
        "# Canonical pre-1.0.0 version configuration for PySlate.\n"
        "# Increment VERSION_CODE monotonically so Android can upgrade in-place over older installs.\n"
        "# Epoch suffix (_a, _b, ...) indicates breaking signing/security/structural boundaries requiring clean reinstall.\n"
        f"VERSION_NAME={clean_ver}\n"
        f"VERSION_CODE={version_code}\n"
        f"UPDATE_REPO={existing_repo}\n"
    )
    with open(prop_path, "w", encoding="utf-8") as f:
        f.write(content)


def main() -> None:
    parser = argparse.ArgumentParser(description="Update README.md and generate release notes overview")
    parser.add_argument("--readme", default="README.md", help="Path to README.md")
    parser.add_argument("--version-name", required=True, help="Release version (e.g. 0.6.0_a)")
    parser.add_argument("--version-code", required=True, help="Release versionCode (e.g. 600)")
    parser.add_argument("--repo", required=True, help="GitHub repository owner/name")
    parser.add_argument("--prerelease", default="true", help="'true' or 'false'")
    parser.add_argument("--bump-type", default="auto", help="epoch / minor / patch / explicit")
    parser.add_argument("--bump-reason", default="", help="Reason from resolve_version.py")
    parser.add_argument("--prev-tag", default="", help="Previous release tag for commit diff")
    parser.add_argument("--notes-out", default="", help="Optional path to write GitHub Release notes")
    parser.add_argument("--version-properties", default="", help="Optional version.properties path to sync")
    parser.add_argument("--update-notice", default="UPDATE_NOTICE.md", help="Optional UPDATE_NOTICE.md path")
    args = parser.parse_args()

    clean_ver = args.version_name.lstrip("vV").strip()
    tag = f"v{clean_ver}"
    is_pre = args.prerelease.strip().lower() == "true"

    prev_tag = args.prev_tag.strip() or find_previous_tag(tag)
    commits = collect_release_commits(prev_tag)

    overview_md = build_overview_markdown(
        version_name=clean_ver,
        version_code=args.version_code.strip(),
        repo_slug=args.repo.strip(),
        is_prerelease=is_pre,
        bump_type=args.bump_type.strip(),
        bump_reason=args.bump_reason.strip(),
        commits=commits
    )

    if args.notes_out:
        notice_md = extract_update_notice(args.update_notice)
        notes_parts = [
            f"Pre-1.0 development release ({tag}, versionCode: {args.version_code.strip()})",
            overview_md,
        ]
        if notice_md:
            notes_parts.append(f"---\n\n{notice_md}")
        notes_content = "\n\n".join(notes_parts).rstrip() + "\n"
        with open(args.notes_out, "w", encoding="utf-8") as f:
            f.write(notes_content)

    if os.path.isfile(args.readme):
        with open(args.readme, "r", encoding="utf-8") as f:
            original = f.read()
        updated = update_readme_content(
            readme_text=original,
            version_name=clean_ver,
            version_code=args.version_code.strip(),
            repo_slug=args.repo.strip(),
            is_prerelease=is_pre,
            bump_type=args.bump_type.strip(),
            bump_reason=args.bump_reason.strip(),
            commits=commits
        )
        if updated != original:
            with open(args.readme, "w", encoding="utf-8") as f:
                f.write(updated)
            print(f"Updated {args.readme} to {tag}")
        else:
            print(f"{args.readme} already up-to-date for {tag}")

    if args.version_properties:
        update_version_properties(
            prop_path=args.version_properties,
            version_name=clean_ver,
            version_code=args.version_code.strip(),
            repo_slug=args.repo.strip()
        )
        print(f"Synced {args.version_properties} to {clean_ver} ({args.version_code.strip()})")


if __name__ == "__main__":
    main()
