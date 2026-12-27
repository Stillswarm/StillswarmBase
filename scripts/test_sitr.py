#!/usr/bin/env python3
"""Unit tests for SITR incremental task planner."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import sitr


REPO_ROOT = Path(__file__).resolve().parent.parent


class SitrTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.modules = sitr.parse_modules(REPO_ROOT)

    def test_parses_all_repo_modules(self) -> None:
        self.assertIn(":libraries:ui", self.modules)
        self.assertIn(":libraries:storage", self.modules)
        self.assertIn(":libraries:notifications", self.modules)
        self.assertIn(":integrations:play-billing", self.modules)
        self.assertIn(":demo-app", self.modules)
        self.assertIn(":starter-template", self.modules)
        self.assertEqual(self.modules[":demo-app"].kind, "application")
        self.assertEqual(self.modules[":libraries:billing"].kind, "library")

    def test_docs_only_runs_zero_tasks(self) -> None:
        plan = sitr.compute_plan(["README.md", "docs/CI_AND_RELEASE.md", "AGENTS.md"], self.modules)
        self.assertFalse(plan.global_trigger)
        self.assertEqual(plan.tasks, ())

    def test_internal_implementation_edit_skips_downstream(self) -> None:
        plan = sitr.compute_plan(
            ["libraries/billing/src/main/java/com/stillswarm/base/billing/BillingSession.kt"],
            self.modules,
        )
        self.assertEqual(plan.direct_modules, (":libraries:billing",))
        self.assertEqual(plan.abi_changed_modules, ())
        self.assertEqual(plan.downstream_modules, ())
        self.assertEqual(
            plan.tasks,
            (
                ":libraries:billing:detekt",
                ":libraries:billing:apiCheck",
                ":libraries:billing:testDebugUnitTest",
                ":libraries:billing:lintRelease",
            ),
        )

    def test_abi_edit_propagates_to_transitive_consumers(self) -> None:
        plan = sitr.compute_plan(
            ["libraries/storage/api/storage.api"],
            self.modules,
        )
        self.assertEqual(plan.direct_modules, (":libraries:storage",))
        self.assertEqual(plan.abi_changed_modules, (":libraries:storage",))
        for expected_consumer in (
            ":libraries:config",
            ":libraries:billing",
            ":integrations:firebase-config",
            ":integrations:play-billing",
            ":testing",
            ":demo-app",
        ):
            self.assertIn(expected_consumer, plan.downstream_modules)
            self.assertIn(f"{expected_consumer}:testDebugUnitTest", plan.tasks)
        self.assertNotIn(":libraries:ui", plan.downstream_modules)
        self.assertIn(":libraries:feedback", plan.downstream_modules)
        self.assertIn(":integrations:firebase-appcheck", plan.downstream_modules)
        # Starter consumes app-shell, which now exposes feedback and therefore storage.
        self.assertIn(":starter-template", plan.downstream_modules)

    def test_global_build_file_triggers_all_modules(self) -> None:
        plan = sitr.compute_plan(["gradle/libs.versions.toml"], self.modules)
        self.assertTrue(plan.global_trigger)
        self.assertIn(":libraries:ui:detekt", plan.tasks)
        self.assertIn(":libraries:ui:apiCheck", plan.tasks)
        self.assertIn(":starter-template:assembleDebug", plan.tasks)
        self.assertIn(":demo-app:assembleDebug", plan.tasks)

    def test_starter_template_tracks_maven_coordinates(self) -> None:
        starter_deps = self.modules[":starter-template"].dependencies
        for expected in (
            ":libraries:ui",
            ":libraries:navigation",
            ":libraries:app-shell",
            ":libraries:storage",
            ":libraries:config",
            ":libraries:telemetry",
            ":libraries:billing",
            ":libraries:feedback",
            ":integrations:firebase-config",
            ":integrations:firebase-telemetry",
            ":integrations:firebase-appcheck",
            ":integrations:play-billing",
            ":testing",
        ):
            self.assertIn(expected, starter_deps)


if __name__ == "__main__":
    unittest.main()
