#!/usr/bin/env python3
"""
Smart SemVer & Android versionCode resolver for PySlate GitHub Actions CI.

Rules:
  - Big update (features, breaking changes, high code churn): bumps minor (x.+1.0)
  - Small code changes (fixes, docs, refactoring, small diffs): bumps patch (x.x.+1)
  - Breaking security/signing/structure epoch (_a, _b, ...): advances epoch letter
    and signals to installed clients that a clean reinstall via Downloads is required.
  - Explicit tag (v*), workflow input override, or --bump-type override is respected.
  - Automatically avoids colliding with already-published release tags.
  - Generates strictly monotonic Android versionCode (major*10000 + minor*100 + patch).
"""

import argparse
import os
import re
import subprocess
from typing import Dict, List, Optional, Set, Tuple

SEMVER_REGEX = re.compile(
    r"^[vV]?(?P<major>\d+)\.(?P<minor>\d+)(?:\.(?P<patch>\d+))?"
    r"(?:_(?P<epoch>[A-Za-z]+))?(?:-(?P<pre>[0-9A-Za-z.-]+))?$"
)

EPOCH_UPDATE_COMMIT_PATTERNS = [
    re.compile(r"^(?:epoch|security-epoch|structure-epoch)\s*!?\s*:", re.IGNORECASE),
    re.compile(r"\[(?:epoch|breaking-epoch)\]", re.IGNORECASE),
]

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


def parse_version(raw: str) -> Optional[Tuple[int, int, int, Optional[str], Optional[str]]]:
    if not raw:
        return None
    m = SEMVER_REGEX.match(raw.strip())
    if not m:
        return None
    major = int(m.group("major"))
    minor = int(m.group("minor"))
    patch = int(m.group("patch") or 0)
    epoch = m.group("epoch").lower() if m.group("epoch") else None
    pre = m.group("pre")
    return (major, minor, patch, epoch, pre)


def parse_semver(raw: str) -> Optional[Tuple[int, int, int, Optional[str]]]:
    parsed = parse_version(raw)
    if not parsed:
        return None
    return (parsed[0], parsed[1], parsed[2], parsed[4])


def epoch_rank(epoch: Optional[str]) -> Tuple[int, str]:
    if not epoch:
        return (0, "")
    clean = epoch.lower()
    return (len(clean), clean)


def next_epoch_letter(epoch: Optional[str]) -> str:
    if not epoch:
        return "a"
    chars = list(epoch.lower())
    idx = len(chars) - 1
    while idx >= 0:
        if chars[idx] < "z":
            chars[idx] = chr(ord(chars[idx]) + 1)
            return "".join(chars)
        chars[idx] = "a"
        idx -= 1
    return "a" + "".join(chars)


def format_semver(
    major: int,
    minor: int,
    patch: int,
    pre: Optional[str] = None,
    epoch: Optional[str] = None
) -> str:
    base = f"{major}.{minor}.{patch}"
    if epoch:
        base = f"{base}_{epoch.lower()}"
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


def get_latest_released_version(existing_tags: Set[str]) -> Optional[Tuple[int, int, int, Optional[str]]]:
    candidates = []
    for tag in existing_tags:
        parsed = parse_version(tag)
        if parsed and parsed[4] is None:  # Stable / non-prerelease tags
            candidates.append((parsed[0], parsed[1], parsed[2], parsed[3]))
    if not candidates:
        return None
    candidates.sort(key=lambda item: (item[0], item[1], item[2], epoch_rank(item[3])))
    return candidates[-1]


def classify_changes(
    since_ref: Optional[str] = None,
    commits: Optional[List[str]] = None,
    diff_stats: Optional[Tuple[int, int]] = None
) -> Tuple[str, str]:
    """
    Classifies changes as 'epoch', 'minor' (big update), or 'patch' (small update).
    Returns (bump_type, reason).
    """
    if commits is None:
        commits = []
        if since_ref:
            rc, out = run_cmd(["git", "log", f"{since_ref}..HEAD", "--pretty=format:%s", "-n", "30"])
            if rc == 0 and out:
                commits = out.splitlines()
        if not commits:
            rc, out = run_cmd(["git", "log", "-n", "10", "--pretty=format:%s"])
            if rc == 0 and out:
                commits = out.splitlines()

    clean_commits = [
        c.strip() for c in commits
        if c.strip() and "[skip ci]" not in c.lower()
    ]

    for commit in clean_commits:
        for pat in EPOCH_UPDATE_COMMIT_PATTERNS:
            if pat.search(commit):
                return "epoch", f"Commit triggers breaking security/structure epoch ({pat.pattern}): '{commit}'"

    for commit in clean_commits:
        for pat in BIG_UPDATE_COMMIT_PATTERNS:
            if pat.search(commit):
                return "minor", f"Commit matches big update keyword ({pat.pattern}): '{commit}'"

    # Check small-update prefixes (fix:, bugfix:, patch:, chore:, docs:, etc.) BEFORE code churn thresholds
    # so large bugfixes or refactors aren't mislabeled as feature/minor releases.
    unprefixed_commits = [
        commit for commit in clean_commits
        if not any(pat.search(commit) for pat in SMALL_UPDATE_COMMIT_PATTERNS)
    ]
    if clean_commits and not unprefixed_commits:
        first_commit = clean_commits[0]
        return "patch", f"Commit matches small update keyword: '{first_commit}'"

    if diff_stats is None and since_ref:
        rc, out = run_cmd(["git", "diff", "--shortstat", f"{since_ref}..HEAD"])
        if rc == 0 and out:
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

    for commit in clean_commits:
        for pat in SMALL_UPDATE_COMMIT_PATTERNS:
            if pat.search(commit):
                return "patch", f"Commit matches small update keyword ({pat.pattern}): '{commit}'"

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
      - name: e.g. '0.6.0_a'
      - code: e.g. '600'
      - epoch: e.g. 'a' or ''
      - prerelease: 'true'/'false'
      - bump_type: 'epoch'/'minor'/'patch'/'explicit'
      - bump_reason: human readable explanation
    """
    props = read_version_properties(prop_file)
    prop_name = props.get("VERSION_NAME", "0.3.0").strip()
    prop_code_raw = props.get("VERSION_CODE", "300").strip()
    prop_code = int(prop_code_raw) if prop_code_raw.isdigit() else 300

    # 1. Explicit git tag (e.g. refs/tags/v0.6.0_a)
    if github_ref.startswith("refs/tags/v"):
        explicit_tag = github_ref.removeprefix("refs/tags/v").strip()
        parsed = parse_version(explicit_tag)
        if parsed:
            maj, min_v, pat, epoch, pre = parsed
            code = override_code or compute_version_code(maj, min_v, pat, floor_code=prop_code)
            is_pre = "true" if (maj == 0 or pre is not None) else "false"
            return {
                "name": format_semver(maj, min_v, pat, pre=pre, epoch=epoch),
                "code": str(code),
                "epoch": epoch or "",
                "prerelease": is_pre,
                "bump_type": "explicit",
                "bump_reason": f"Explicit git tag {github_ref}",
                "prev_tag": ""
            }

    # 2. Explicit workflow input override
    if override_name:
        parsed = parse_version(override_name)
        if parsed:
            maj, min_v, pat, epoch, pre = parsed
            code = override_code or compute_version_code(maj, min_v, pat, floor_code=prop_code)
            is_pre = "true" if (maj == 0 or pre is not None) else "false"
            return {
                "name": format_semver(maj, min_v, pat, pre=pre, epoch=epoch),
                "code": str(code),
                "epoch": epoch or "",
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
    base_parsed = parse_version(prop_name) or (0, 3, 0, None, None)
    base_maj, base_min, base_pat, base_epoch, _ = base_parsed

    # Preserve highest epoch from either version.properties or existing releases
    active_epoch = base_epoch
    if latest_released:
        rel_maj, rel_min, rel_pat, rel_epoch = latest_released
        if epoch_rank(rel_epoch) > epoch_rank(active_epoch):
            active_epoch = rel_epoch
        if (rel_maj, rel_min, rel_pat, epoch_rank(rel_epoch)) >= (base_maj, base_min, base_pat, epoch_rank(base_epoch)):
            base_maj, base_min, base_pat = rel_maj, rel_min, rel_pat

    # 4. Determine bump type
    base_tag_name = f"v{format_semver(base_maj, base_min, base_pat, epoch=latest_released[3] if latest_released else base_epoch)}"
    base_tag_ref = base_tag_name if base_tag_name in existing_tags else None
    lower_bump = bump_type.lower()
    if lower_bump == "epoch":
        selected_bump = "epoch"
        reason = "Manual override: breaking security/structure epoch bump requested"
    elif lower_bump == "minor":
        selected_bump = "minor"
        reason = "Manual override: minor bump requested"
    elif lower_bump == "patch":
        selected_bump = "patch"
        reason = "Manual override: patch bump requested"
    else:
        selected_bump, reason = classify_changes(
            since_ref=base_tag_ref,
            commits=mock_commits,
            diff_stats=mock_diff_stats
        )

    # 5. Apply bump
    new_epoch = active_epoch
    if selected_bump == "epoch":
        new_maj = base_maj
        new_min = base_min + 1
        new_pat = 0
        new_epoch = next_epoch_letter(active_epoch)
    elif selected_bump == "minor":
        new_maj = base_maj
        new_min = base_min + 1
        new_pat = 0
    else:
        new_maj = base_maj
        new_min = base_min
        new_pat = base_pat + 1

    # 6. Ensure tag collision prevention with existing releases
    collision_count = 0
    while f"v{format_semver(new_maj, new_min, new_pat, epoch=new_epoch)}" in existing_tags and collision_count < 100:
        new_pat += 1
        collision_count += 1

    # 7. Monotonic versionCode calculation
    computed_code = compute_version_code(new_maj, new_min, new_pat, floor_code=prop_code)
    final_code = override_code or computed_code
    is_pre = "true" if new_maj == 0 else "false"

    resolved_name = format_semver(new_maj, new_min, new_pat, epoch=new_epoch)
    prev_tag_str = (
        f"v{format_semver(latest_released[0], latest_released[1], latest_released[2], epoch=latest_released[3])}"
        if latest_released else ""
    )
    return {
        "name": resolved_name,
        "code": str(final_code),
        "epoch": new_epoch or "",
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
    parser.add_argument("--bump-type", default=os.getenv("INPUT_BUMP_TYPE", "auto"), help="auto / minor / patch / epoch")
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

    print("=== PySlate Smart Version Resolver ===")
    print(f"Resolved Version : v{result['name']}")
    print(f"Version Code     : {result['code']}")
    print(f"Epoch            : {result['epoch'] or '(none)'}")
    print(f"Pre-release      : {result['prerelease']}")
    print(f"Bump Type        : {result['bump_type']}")
    print(f"Bump Reason      : {result['bump_reason']}")

    gh_output = os.getenv("GITHUB_OUTPUT")
    if gh_output and os.path.exists(os.path.dirname(gh_output) or "."):
        with open(gh_output, "a", encoding="utf-8") as f:
            f.write(f"name={result['name']}\n")
            f.write(f"code={result['code']}\n")
            f.write(f"epoch={result['epoch']}\n")
            f.write(f"prerelease={result['prerelease']}\n")
            f.write(f"bump_type={result['bump_type']}\n")
            f.write(f"bump_reason={result['bump_reason']}\n")
            f.write(f"prev_tag={result.get('prev_tag', '')}\n")


if __name__ == "__main__":
    main()
