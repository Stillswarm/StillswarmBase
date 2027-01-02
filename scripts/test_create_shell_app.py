#!/usr/bin/env python3
"""Unit tests for scripts/create-shell-app.sh."""

from __future__ import annotations

import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

REPO_ROOT = Path(__file__).resolve().parent.parent
GENERATOR = REPO_ROOT / "scripts" / "create-shell-app.sh"


class CreateShellAppTest(unittest.TestCase):
    def test_rejects_invalid_package_and_reserved_prefixes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "BadApp"
            for bad_pkg in ("InvalidPkg", "com.stillswarm.base.foo", "com.stillswarm.starter"):
                result = subprocess.run(
                    [
                        shutil.which("bash") or "bash",
                        str(GENERATOR),
                        "--name",
                        "Bad App",
                        "--package",
                        bad_pkg,
                        "--output",
                        str(out),
                    ],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertNotEqual(result.returncode, 0, f"Expected failure for {bad_pkg}")

    def test_scaffolds_standalone_app_without_template_leftovers(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "FocusTimer"
            result = subprocess.run(
                [
                    shutil.which("bash") or "bash",
                    str(GENERATOR),
                    "--name",
                    "Focus Timer",
                    "--package",
                    "com.stillswarm.focustimer",
                    "--output",
                    str(out),
                    "--scheme",
                    "focus-timer",
                    "--foundation-version",
                    "0.1.3",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)

            # Required top-level structure
            self.assertTrue((out / "gradlew").is_file())
            self.assertTrue((out / "AGENTS.md").is_file())
            self.assertTrue((out / ".github" / "workflows" / "ci.yml").is_file())
            self.assertTrue((out / ".github" / "workflows" / "release.yml").is_file())
            self.assertTrue((out / ".agents" / "skills" / "triage-feedback" / "SKILL.md").is_file())
            self.assertTrue((out / "build-logic" / "src" / "main" / "groovy" / "com" / "stillswarm" / "buildlogic" / "DetektConventionPlugin.groovy").is_file())
            self.assertFalse((out / "build-logic" / "src" / "main" / "groovy" / "com" / "stillswarm" / "buildlogic" / "AndroidLibraryConventionPlugin.groovy").exists())
            self.assertTrue((out / "app" / "src" / "main" / "java" / "com" / "stillswarm" / "focustimer" / "MainActivity.kt").is_file())
            self.assertFalse((out / "app" / "src" / "main" / "java" / "com" / "stillswarm" / "starter").exists())
            self.assertFalse((out / "app" / "google-services.json").exists())

            gs_ci = json.loads((out / "app" / "google-services.ci.json").read_text(encoding="utf-8"))
            self.assertEqual(
                gs_ci["client"][0]["client_info"]["android_client_info"]["package_name"],
                "com.stillswarm.focustimer",
            )

            # Ensure no leftover com.stillswarm.starter or stillswarm-starter strings anywhere.
            for path in out.rglob("*"):
                if not path.is_file():
                    continue
                if path.suffix.lower() not in {".kt", ".kts", ".java", ".xml", ".json", ".properties", ".pro", ".md"}:
                    continue
                text = path.read_text(encoding="utf-8")
                self.assertNotIn("com.stillswarm.starter", text, f"Leftover package in {path}")
                self.assertNotIn("stillswarm-starter", text, f"Leftover scheme in {path}")
                self.assertNotIn("Theme.StillswarmStarter", text, f"Leftover theme in {path}")

            build_text = (out / "app" / "build.gradle.kts").read_text(encoding="utf-8")
            for variant in ("debug", "release"):
                provider = out / f"app/src/{variant}/java/com/stillswarm/focustimer/di/AppCheckProvider.kt"
                self.assertTrue(provider.is_file())
                self.assertEqual("DebugAppCheckProviderFactory" in provider.read_text(), variant == "debug")
            self.assertIn("libs.plugins.play.publisher", build_text)
            workflow = (out / ".github/workflows/release.yml").read_text()
            self.assertEqual(workflow.count("id: screenshots"), 1)
            self.assertIn('python3 scripts/verify-release-config.py "$aab"', workflow)
            self.assertIn('publishReleaseBundle --artifact-dir "$RUNNER_TEMP/verified-bundle"', workflow)
            self.assertIn("FEEDBACK_RELAY_URL:", workflow)
            self.assertIn("com.stillswarm.focustimer", (out / "scripts/verify-release-config.py").read_text())
            self.assertTrue((out / "scripts/test-release-config.py").is_file())
            self.assertIn('applicationId = "com.stillswarm.focustimer"', build_text)
            self.assertIn('com.stillswarm.base:foundation-app-shell:$foundationVersion', build_text)
            self.assertNotIn('project(":libraries:', build_text)


if __name__ == "__main__":
    unittest.main()
