#!/usr/bin/env python3
import os
import tempfile
import unittest

from resolve_version import resolve_version
from update_readme import (
    build_overview_markdown,
    categorize_commits,
    format_version_badge,
    update_readme_content,
    update_version_properties,
)


class TestReadmeAndReleaseUpdater(unittest.TestCase):

    def test_resolve_version_returns_prev_tag(self):
        with tempfile.TemporaryDirectory() as tmp:
            prop_path = os.path.join(tmp, "version.properties")
            with open(prop_path, "w", encoding="utf-8") as f:
                f.write("VERSION_NAME=0.3.0\nVERSION_CODE=300\nUPDATE_REPO=henni9000/pyslate\n")
            res = resolve_version(
                prop_file=prop_path,
                github_ref="refs/heads/main",
                existing_tags={"v0.3.0", "v0.3.3"},
                mock_commits=["feat: add checkpoints and extension manager"],
                mock_diff_stats=(12, 400),
            )
            self.assertEqual(res["prev_tag"], "v0.3.3")
            self.assertEqual(res["name"], "0.4.0")

    def test_format_version_badge_prerelease_and_stable(self):
        pre_badge = format_version_badge("0.4.0", "henni9000/pyslate", is_prerelease=True)
        self.assertIn("Version-v0.4.0%20%28Pre--1.0%20Dev%29-F59E0B", pre_badge)
        self.assertTrue(
            pre_badge.endswith("(https://github.com/henni9000/pyslate/releases/tag/v0.4.0)")
        )

        stable_badge = format_version_badge("1.0.0", "Henni9000/PySlate", is_prerelease=False)
        self.assertIn("Version-v1.0.0%20%28Release%29-10B981", stable_badge)
        self.assertTrue(
            stable_badge.endswith("(https://github.com/Henni9000/PySlate/releases/tag/v1.0.0)")
        )

    def test_categorize_commits_filters_and_groups(self):
        grouped = categorize_commits([
            "feat(editor): add chained completion",
            "fix: prevent crash in file browser",
            "docs: refresh architecture section",
            "Improve sidebar spacing",
        ])
        self.assertEqual(
            grouped["Features & Improvements"],
            ["Add chained completion", "Improve sidebar spacing"],
        )
        self.assertEqual(grouped["Bug Fixes"], ["Prevent crash in file browser"])
        self.assertEqual(grouped["Maintenance & Docs"], ["Refresh architecture section"])

    def test_update_readme_content_updates_legacy_badge_and_markers(self):
        legacy_readme = """<div align="center">

[![Version](https://img.shields.io/badge/Version-v0.3.3%20(Pre--1.0%20Dev)-F59E0B?style=for-the-badge)](#versioning--in-app-updates)

</div>

<!-- LATEST_RELEASE_START -->
old release block
<!-- LATEST_RELEASE_END -->

PySlate is in active pre-1.0 development (`v0.3.0`, tracked in `version.properties`).
"""
        updated = update_readme_content(
            readme_text=legacy_readme,
            version_name="0.4.1",
            version_code="401",
            repo_slug="Henni9000/PySlate",
            is_prerelease=True,
            bump_type="patch",
            bump_reason="fix",
            commits=["fix: restore tablet terminal reopen button"],
            release_date="2026-12-12",
        )
        self.assertIn(
            "[![Version](https://img.shields.io/badge/Version-v0.4.1%20%28Pre--1.0%20Dev%29-F59E0B?style=for-the-badge)](https://github.com/Henni9000/PySlate/releases/tag/v0.4.1)",
            updated,
        )
        self.assertIn("### Latest Release Overview — [v0.4.1](https://github.com/Henni9000/PySlate/releases/tag/v0.4.1)", updated)
        self.assertIn("- Restore tablet terminal reopen button", updated)
        self.assertNotIn("old release block", updated)
        self.assertIn("PySlate is in active pre-1.0 development (`v0.4.1`", updated)

        # Idempotent re-run produces identical output
        updated_again = update_readme_content(
            readme_text=updated,
            version_name="0.4.1",
            version_code="401",
            repo_slug="Henni9000/PySlate",
            is_prerelease=True,
            bump_type="patch",
            bump_reason="fix",
            commits=["fix: restore tablet terminal reopen button"],
            release_date="2026-12-12",
        )
        self.assertEqual(updated, updated_again)

    def test_update_version_properties_preserves_existing_repo(self):
        with tempfile.TemporaryDirectory() as tmp:
            prop_path = os.path.join(tmp, "version.properties")
            with open(prop_path, "w", encoding="utf-8") as f:
                f.write("VERSION_NAME=0.3.0\nVERSION_CODE=300\nUPDATE_REPO=henni9000/pyslate\n")
            update_version_properties(prop_path, "0.4.1", "401", "Henni9000/PySlate")
            with open(prop_path, "r", encoding="utf-8") as f:
                content = f.read()
            self.assertIn("VERSION_NAME=0.4.1", content)
            self.assertIn("VERSION_CODE=401", content)
            self.assertIn("UPDATE_REPO=henni9000/pyslate", content)


if __name__ == "__main__":
    unittest.main()
