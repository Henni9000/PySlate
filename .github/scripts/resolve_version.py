#!/usr/bin/env python3
"""
Smart SemVer & Android versionCode resolver for PySlate GitHub Actions CI.

Rules:
  - Big update (features, breaking changes, high code churn): bumps minor (x.+1.0)
  - Small code changes (fixes, docs, refactoring, small diffs): bumps patch (x.x.+1)
  - Explicit tag (v*), workflow input override, or --bump-type override is respected.
  - Automatically avoids colliding with already-published release tags.
  - Generates strictly monotonic Android versionCode (major*10000 + minor*100 + patch).
"""

import argparse
import os
import re
import subprocess
import sys
from typing import Dict, List, Optional, Set, Tuple

SEMVER_REGEX = re.compile(
    r"^[vV]?(?P<major>\d+)\.(?P<minor>\d+)(?:\.(?P<patch>\d+))?(?:-(?P<pre>[0-9A-Za-z.-]+))?$"
)

BIG_UPDATE_COMMIT_PATTERNS = [
    re.compile(r"^(?:feat|fix|refactor|perf|build)!\s*:", re.IGNORECASE),
    re.compile(r"^break(?:ing)?(?:\s+change|\s*!)?:", re.IGNORECASE),
    re.compile(r"BREAKING[ -]CHANGE", re.IGNORECASE),
    re.compile(r"^(?:feat|feature)(?:\([^)]+\))?\s*:", re.IGNORECASE),
    re.compile(r"^major(?:\([^)]+\))?\s*:", re.IGNORECASE),
    re.compile(r"\[(?:major|feat|feature)\]", re.IGNORECASE),
    re.compile(r"\b(?:big update|major update|major feature|new feature)\b", re.IGNORECASE),
]

SMALL_UPDATE_COMMIT_PATTERNS = [
    re.compile(r"^(?:fix|bugfix|patch)(?:\([^)]+\))?\s*:", re.IGNORECASE),
    re.compile(r"^(?:chore|docs|style|refactor|test|ci|perf)(?:\([^)]+\))?\s*:", re.IGNORECASE),
]


def parse_semver(raw: str) -> Optional[Tuple[int, int, int, Optional[str]]]:
    if not raw:
        return None
    m = SEMVER_REGEX.match(raw.strip())
    if not m:
        return None
    major = int(m.group("major"))
    minor = int(m.group("minor"))
    patch = int(m.group("patch") or 0)
    pre = m.group("pre")
    return (major, minor, patch, pre)


def format_semver(major: int, minor: int, patch: int, pre: Optional[str] = None) -> str:
    base = f"{major}.{minor}.{patch}"
    if pre:
        return f"{base}-{pre}"
    return base


def compute_version_code(major: int, minor: int, patch: int, floor_code: int = 0) -> int:
    computed = major * 10000 + minor * 100 + patch
    return max(computed, floor_code + 1 if floor_code > 0 else computed)


def read_version_properties(path: str) -> Dict[str, str]:
    props = {}
    if not os.path.isfile(path):
        return props
    with open(path, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    return props


def run_cmd(cmd: List[str]) -> Tuple[int, str]:
    try:
        proc = subprocess.run(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            check=False
        )
        return proc.returncode, proc.stdout.strip()
    except Exception:
        return -1, ""


def query_existing_github_releases() -> Set[str]:
    """Returns set of release tag names from GitHub CLI if available."""
    rc, out = run_cmd(["gh", "release", "list", "--limit", "100", "--json", "tagName", "--jq", ".[].tagName"])
    if rc == 0 and out:
        return {line.strip() for line in out.splitlines() if line.strip()}
    return set()


def query_local_git_tags() -> Set[str]:
    """Returns set of local git tags matching v*."""
    rc, out = run_cmd(["git", "tag", "-l", "v*"])
    if rc == 0 and out:
        return {line.strip() for line in out.splitlines() if line.strip()}
    return set()


def get_latest_released_version(existing_tags: Set[str]) -> Optional[Tuple[int, int, int]]:
    candidates = []
    for tag in existing_tags:
        parsed = parse_semver(tag)
        if parsed and parsed[3] is None:  # Stable or base releases
            candidates.append((parsed[0], parsed[1], parsed[2]))
    if not candidates:
        return None
    candidates.sort()
    return candidates[-1]


def classify_changes(
    since_ref: Optional[str] = None,
    commits: Optional[List[str]] = None,
    diff_stats: Optional[Tuple[int, int]] = None
) -> Tuple[str, str]:
    """
    Classifies changes as 'minor' (big update) or 'patch' (small update).
    Returns (bump_type, reason).
    """
    # 1. Commit messages check
    if commits is None:
        commits = []
        if since_ref:
            rc, out = run_cmd(["git", "log", f"{since_ref}..HEAD", "--oneline", "-n", "30"])
            if rc == 0 and out:
                commits = out.splitlines()
        if not commits:
            rc, out = run_cmd(["git", "log", "-n", "10", "--oneline"])
            if rc == 0 and out:
                commits = out.splitlines()

    for commit in commits:
        for pat in BIG_UPDATE_COMMIT_PATTERNS:
            if pat.search(commit):
                return "minor", f"Commit matches big update keyword ({pat.pattern}): '{commit.strip()}'"

    # 2. Churn / diff stats check
    if diff_stats is None and since_ref:
        rc, out = run_cmd(["git", "diff", "--shortstat", f"{since_ref}..HEAD"])
        if rc == 0 and out:
            # Format: 'X files changed, Y insertions(+), Z deletions(-)'
            files_m = re.search(r"(\d+)\s+file", out)
            ins_m = re.search(r"(\d+)\s+insertion", out)
            del_m = re.search(r"(\d+)\s+deletion", out)
            files = int(files_m.group(1)) if files_m else 0
            lines = (int(ins_m.group(1)) if ins_m else 0) + (int(del_m.group(1)) if del_m else 0)
            diff_stats = (files, lines)

    if diff_stats:
        files, lines = diff_stats
        if files >= 8 or lines >= 250:
            return "minor", f"Large code churn: {files} files changed, {lines} lines modified"

    # 3. Check for specific small-update keywords or default
    for commit in commits:
        for pat in SMALL_UPDATE_COMMIT_PATTERNS:
            if pat.search(commit):
                return "patch", f"Commit matches small update keyword ({pat.pattern}): '{commit.strip()}'"

    return "patch", "Small code change (under threshold and no major keywords)"


def resolve_version(
    prop_file: str = "version.properties",
    github_ref: str = "",
    override_name: Optional[str] = None,
    override_code: Optional[int] = None,
    bump_type: str = "auto",
    existing_tags: Optional[Set[str]] = None,
    mock_commits: Optional[List[str]] = None,
    mock_diff_stats: Optional[Tuple[int, int]] = None
) -> Dict[str, str]:
    """
    Main resolution routine returning dictionary with:
      - name: e.g. '0.3.1'
      - code: e.g. 301
      - prerelease: 'true'/'false'
      - bump_type: 'minor'/'patch'/'explicit'
      - bump_reason: human readable explanation
    """
    props = read_version_properties(prop_file)
    prop_name = props.get("VERSION_NAME", "0.3.0").strip()
    prop_code_raw = props.get("VERSION_CODE", "300").strip()
    prop_code = int(prop_code_raw) if prop_code_raw.isdigit() else 300

    # 1. Check for explicit git tag (e.g. refs/tags/v0.4.0)
    if github_ref.startswith("refs/tags/v"):
        explicit_tag = github_ref.removeprefix("refs/tags/v").strip()
        parsed = parse_semver(explicit_tag)
        if parsed:
            maj, min_v, pat, pre = parsed
            code = override_code or compute_version_code(maj, min_v, pat, floor_code=prop_code)
            is_pre = "true" if (maj == 0 or pre is not None) else "false"
            return {
                "name": format_semver(maj, min_v, pat, pre),
                "code": str(code),
                "prerelease": is_pre,
                "bump_type": "explicit",
                "bump_reason": f"Explicit git tag {github_ref}",
                "prev_tag": ""
            }

    # 2. Check for explicit input override
    if override_name:
        parsed = parse_semver(override_name)
        if parsed:
            maj, min_v, pat, pre = parsed
            code = override_code or compute_version_code(maj, min_v, pat, floor_code=prop_code)
            is_pre = "true" if (maj == 0 or pre is not None) else "false"
            return {
                "name": format_semver(maj, min_v, pat, pre),
                "code": str(code),
                "prerelease": is_pre,
                "bump_type": "explicit",
                "bump_reason": f"Explicit version input {override_name}",
                "prev_tag": ""
            }

    # 3. Discover existing release tags
    if existing_tags is None:
        existing_tags = query_existing_github_releases()
        if not existing_tags:
            existing_tags = query_local_git_tags()

    latest_released = get_latest_released_version(existing_tags)
    base_parsed = parse_semver(prop_name) or (0, 3, 0, None)
    base_maj, base_min, base_pat, base_pre = base_parsed

    # If GitHub has already seen this base version (or newer), advance from the highest released
    if latest_released:
        rel_maj, rel_min, rel_pat = latest_released
        if (rel_maj, rel_min, rel_pat) >= (base_maj, base_min, base_pat):
            base_maj, base_min, base_pat = rel_maj, rel_min, rel_pat

    # 4. Determine bump type
    base_tag_ref = f"v{base_maj}.{base_min}.{base_pat}" if f"v{base_maj}.{base_min}.{base_pat}" in existing_tags else None
    if bump_type.lower() == "minor":
        selected_bump = "minor"
        reason = "Manual override: minor bump requested"
    elif bump_type.lower() == "patch":
        selected_bump = "patch"
        reason = "Manual override: patch bump requested"
    else:
        selected_bump, reason = classify_changes(
            since_ref=base_tag_ref,
            commits=mock_commits,
            diff_stats=mock_diff_stats
        )

    # 5. Apply bump
    # For small code changes: x.x.+1
    # For big updates: x.+1.0
    if selected_bump == "minor":
        new_maj = base_maj
        new_min = base_min + 1
        new_pat = 0
    else:
        new_maj = base_maj
        new_min = base_min
        new_pat = base_pat + 1

    # 6. Ensure tag collision prevention with existing releases
    collision_count = 0
    while f"v{new_maj}.{new_min}.{new_pat}" in existing_tags and collision_count < 100:
        new_pat += 1
        collision_count += 1

    # 7. Monotonic versionCode calculation
    computed_code = compute_version_code(new_maj, new_min, new_pat, floor_code=prop_code)
    final_code = override_code or computed_code
    is_pre = "true" if new_maj == 0 else "false"

    resolved_name = format_semver(new_maj, new_min, new_pat)
    prev_tag_str = f"v{latest_released[0]}.{latest_released[1]}.{latest_released[2]}" if latest_released else ""
    return {
        "name": resolved_name,
        "code": str(final_code),
        "prerelease": is_pre,
        "bump_type": selected_bump,
        "bump_reason": reason,
        "prev_tag": prev_tag_str
    }


def main():
    parser = argparse.ArgumentParser(description="Resolve smart version and versionCode for Android CI")
    parser.add_argument("--properties-file", default="version.properties", help="Path to version.properties")
    parser.add_argument("--github-ref", default=os.getenv("GITHUB_REF", ""), help="Current git ref")
    parser.add_argument("--version-name", default=os.getenv("INPUT_VERSION_NAME", ""), help="Explicit version name")
    parser.add_argument("--version-code", default=os.getenv("INPUT_VERSION_CODE", ""), help="Explicit version code")
    parser.add_argument("--bump-type", default=os.getenv("INPUT_BUMP_TYPE", "auto"), help="auto / minor / patch")
    args = parser.parse_args()

    v_code = int(args.version_code) if args.version_code.strip().isdigit() else None
    v_name = args.version_name.strip() or None

    result = resolve_version(
        prop_file=args.properties_file,
        github_ref=args.github_ref,
        override_name=v_name,
        override_code=v_code,
        bump_type=args.bump_type
    )

    print(f"=== PySlate Smart Version Resolver ===")
    print(f"Resolved Version : v{result['name']}")
    print(f"Version Code     : {result['code']}")
    print(f"Pre-release      : {result['prerelease']}")
    print(f"Bump Type        : {result['bump_type']}")
    print(f"Bump Reason      : {result['bump_reason']}")

    # Export to GitHub Actions output if available
    gh_output = os.getenv("GITHUB_OUTPUT")
    if gh_output and os.path.exists(os.path.dirname(gh_output) or "."):
        with open(gh_output, "a", encoding="utf-8") as f:
            f.write(f"name={result['name']}\n")
            f.write(f"code={result['code']}\n")
            f.write(f"prerelease={result['prerelease']}\n")
            f.write(f"bump_type={result['bump_type']}\n")
            f.write(f"bump_reason={result['bump_reason']}\n")
            f.write(f"prev_tag={result.get('prev_tag', '')}\n")


if __name__ == "__main__":
    main()
