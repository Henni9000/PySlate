#!/usr/bin/env python3
import os
import tempfile
import unittest
from resolve_version import (
    classify_changes,
    compute_version_code,
    format_semver,
    next_epoch_letter,
    parse_semver,
    parse_version,
    resolve_version
)


class TestSmartVersionResolver(unittest.TestCase):

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.prop_path = os.path.join(self.temp_dir.name, "version.properties")
        with open(self.prop_path, "w", encoding="utf-8") as f:
            f.write("VERSION_NAME=0.3.0\nVERSION_CODE=300\nUPDATE_REPO=henni9000/pyslate\n")

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_parse_and_format_semver(self):
        self.assertEqual(parse_semver("v0.3.0"), (0, 3, 0, None))
        self.assertEqual(parse_semver("0.4.1-beta.2"), (0, 4, 1, "beta.2"))
        self.assertEqual(parse_version("v0.6.0_a"), (0, 6, 0, "a", None))
        self.assertEqual(parse_semver("invalid"), None)
        self.assertEqual(format_semver(0, 3, 1), "0.3.1")
        self.assertEqual(format_semver(0, 6, 0, epoch="a"), "0.6.0_a")
        self.assertEqual(format_semver(0, 4, 0, "rc.1"), "0.4.0-rc.1")
        self.assertEqual(next_epoch_letter(None), "a")
        self.assertEqual(next_epoch_letter("a"), "b")
        self.assertEqual(next_epoch_letter("z"), "aa")

    def test_compute_version_code_monotonic(self):
        self.assertEqual(compute_version_code(0, 3, 0), 300)
        self.assertEqual(compute_version_code(0, 3, 1), 301)
        self.assertEqual(compute_version_code(0, 4, 0), 400)
        # Floor code prevents downgrade even if raw formula was lower
        self.assertEqual(compute_version_code(0, 3, 0, floor_code=350), 351)

    def test_small_code_change_bumps_patch(self):
        # Small changes: commits with fix/chore or under diff thresholds
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["fix: handle null pointer in toolbar", "chore: clean up unused comments"],
            mock_diff_stats=(2, 45)
        )
        self.assertEqual(res["name"], "0.3.1")
        self.assertEqual(res["code"], "301")
        self.assertEqual(res["bump_type"], "patch")
        self.assertEqual(res["prerelease"], "true")
        self.assertIn("small update keyword", res["bump_reason"].lower())

    def test_big_update_feat_keyword_bumps_minor(self):
        # Big update: commit with 'feat:'
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["feat: add direct in-app APK installer with animation"],
            mock_diff_stats=(5, 120)
        )
        self.assertEqual(res["name"], "0.4.0")
        self.assertEqual(res["code"], "400")
        self.assertEqual(res["bump_type"], "minor")
        self.assertIn("matches big update keyword", res["bump_reason"].lower())

    def test_big_update_breaking_change_bumps_minor(self):
        # Big update: breaking change commit
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["refactor!: migrate editor to Sora v2 bindings"],
            mock_diff_stats=(4, 90)
        )
        self.assertEqual(res["name"], "0.4.0")
        self.assertEqual(res["bump_type"], "minor")

    def test_big_update_large_churn_bumps_minor(self):
        # Big update: > 8 files changed or > 250 lines with no commit prefix
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["update workspace modules"],
            mock_diff_stats=(11, 480)
        )
        self.assertEqual(res["name"], "0.4.0")
        self.assertEqual(res["code"], "400")
        self.assertEqual(res["bump_type"], "minor")
        self.assertIn("large code churn", res["bump_reason"].lower())

    def test_large_fix_prefix_stays_patch_despite_high_churn(self):
        # Large bugfix prefixed with 'fix:' must stay a patch bump
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["fix: resolve parser & edge case regressions", "chore: tidy tests"],
            mock_diff_stats=(18, 720)
        )
        self.assertEqual(res["name"], "0.3.1")
        self.assertEqual(res["code"], "301")
        self.assertEqual(res["bump_type"], "patch")

        # Breaking fix ('fix!:') still triggers minor
        res_breaking = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0"},
            mock_commits=["fix!: overhaul credential storage format"],
            mock_diff_stats=(2, 40)
        )
        self.assertEqual(res_breaking["name"], "0.4.0")
        self.assertEqual(res_breaking["bump_type"], "minor")

    def test_small_update_advances_patch_from_latest_release(self):
        # If v0.4.0 already exists, small fix resolves to v0.4.1
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0", "v0.4.0"},
            mock_commits=["fix: small bug in editor"],
            mock_diff_stats=(1, 10)
        )
        self.assertEqual(res["name"], "0.4.1")
        self.assertEqual(res["code"], "401")
        self.assertEqual(res["bump_type"], "patch")

    def test_big_update_advances_minor_from_latest_release(self):
        # If v0.4.0 already exists, big feature resolves to v0.5.0
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.3.0", "v0.4.0"},
            mock_commits=["feat: add new feature"],
            mock_diff_stats=(10, 300)
        )
        self.assertEqual(res["name"], "0.5.0")
        self.assertEqual(res["code"], "500")
        self.assertEqual(res["bump_type"], "minor")

    def test_epoch_suffix_preserved_on_normal_bumps_and_advanced_on_epoch_bump(self):
        with open(self.prop_path, "w", encoding="utf-8") as f:
            f.write("VERSION_NAME=0.6.0_a\nVERSION_CODE=600\nUPDATE_REPO=henni9000/pyslate\n")

        res_patch = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.5.0", "v0.6.0_a"},
            mock_commits=["fix: refine update notice banner"],
            mock_diff_stats=(2, 24)
        )
        self.assertEqual(res_patch["name"], "0.6.1_a")
        self.assertEqual(res_patch["epoch"], "a")
        self.assertEqual(res_patch["code"], "601")

        res_epoch = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            existing_tags={"v0.6.0_a", "v0.6.1_a"},
            mock_commits=["epoch: rotate release certificate and storage layout"],
            mock_diff_stats=(3, 80)
        )
        self.assertEqual(res_epoch["name"], "0.7.0_b")
        self.assertEqual(res_epoch["epoch"], "b")
        self.assertEqual(res_epoch["bump_type"], "epoch")
        self.assertEqual(res_epoch["code"], "700")

        res_manual_epoch = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            bump_type="epoch",
            existing_tags={"v0.6.0_a"}
        )
        self.assertEqual(res_manual_epoch["name"], "0.7.0_b")
        self.assertEqual(res_manual_epoch["epoch"], "b")

    def test_manual_bump_type_overrides(self):
        # Override to minor
        res_minor = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            bump_type="minor",
            existing_tags={"v0.3.0"}
        )
        self.assertEqual(res_minor["name"], "0.4.0")
        self.assertEqual(res_minor["bump_type"], "minor")

        # Override to patch
        res_patch = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/heads/main",
            bump_type="patch",
            existing_tags={"v0.3.0"}
        )
        self.assertEqual(res_patch["name"], "0.3.1")
        self.assertEqual(res_patch["bump_type"], "patch")

    def test_explicit_git_tag(self):
        res = resolve_version(
            prop_file=self.prop_path,
            github_ref="refs/tags/v0.5.2",
            existing_tags={"v0.3.0"}
        )
        self.assertEqual(res["name"], "0.5.2")
        self.assertEqual(res["code"], "502")
        self.assertEqual(res["bump_type"], "explicit")

    def test_prepare_keystore_ephemeral_and_release_decode(self):
        import base64
        import prepare_keystore
        out_ks = os.path.join(self.temp_dir.name, "ephemeral_debug.keystore")
        self.assertTrue(prepare_keystore.ensure_debug_keystore(out_ks, "non_existent.base64"))
        self.assertTrue(os.path.isfile(out_ks))
        self.assertGreater(os.path.getsize(out_ks), 100)

        # Verify private release keystore decoding from base64 secret payload
        with open(out_ks, "rb") as f:
            b64_payload = base64.b64encode(f.read()).decode("ascii")
        rel_ks = os.path.join(self.temp_dir.name, "release-upload.jks")
        self.assertTrue(prepare_keystore.prepare_release_keystore(rel_ks, b64_payload))
        self.assertTrue(os.path.isfile(rel_ks))
        self.assertEqual(os.path.getsize(rel_ks), os.path.getsize(out_ks))
        self.assertFalse(prepare_keystore.prepare_release_keystore(rel_ks, "too-short"))


if __name__ == "__main__":
    unittest.main()

