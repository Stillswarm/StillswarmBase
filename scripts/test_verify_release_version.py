#!/usr/bin/env python3
"""Unit tests for verify-release-version.py."""

import importlib.util
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location(
    "verify_release_version",
    Path(__file__).resolve().parent / "verify-release-version.py",
)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)


class VerifyReleaseVersionTest(unittest.TestCase):
    def test_publish_accepts_strictly_bumped_version(self) -> None:
        ver, prev = MODULE.verify_version_bump("0.1.4", ["v0.1.0", "v0.1.3"])
        self.assertEqual(ver, "0.1.4")
        self.assertEqual(prev, "v0.1.3")

    def test_publish_rejects_unbumped_or_downgraded_version(self) -> None:
        with self.assertRaises(ValueError):
            MODULE.verify_version_bump("0.1.3", ["v0.1.0", "v0.1.3"])
        with self.assertRaises(ValueError):
            MODULE.verify_version_bump("0.1.2", ["v0.1.0", "v0.1.3"])

    def test_prepare_pr_validates_target_gt_current_and_tags(self) -> None:
        ver, prev = MODULE.verify_version_bump("0.1.3", ["v0.1.3"], target_version_str="0.2.0")
        self.assertEqual(ver, "0.2.0")
        self.assertEqual(prev, "v0.1.3")
        with self.assertRaises(ValueError):
            MODULE.verify_version_bump("0.1.3", ["v0.1.3"], target_version_str="0.1.3")
        with self.assertRaises(ValueError):
            MODULE.verify_version_bump("0.1.2", ["v0.1.3"], target_version_str="0.1.3")

    def test_read_property_parses_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "version.properties"
            p.write_text("# App version\nversionName=1.2.0\n", encoding="utf-8")
            self.assertEqual(MODULE.read_property(p, "versionName"), "1.2.0")


if __name__ == "__main__":
    unittest.main()
