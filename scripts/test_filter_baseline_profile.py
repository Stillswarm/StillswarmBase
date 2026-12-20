#!/usr/bin/env python3
"""Unit tests for filter-baseline-profile.py."""

import importlib.util
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location(
    "filter_baseline_profile",
    Path(__file__).resolve().parent / "filter-baseline-profile.py",
)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)


class FilterBaselineProfileTest(unittest.TestCase):
    def test_splits_ui_and_shell_and_drops_demo_classes(self) -> None:
        raw = [
            "# Comment line",
            "HSPLcom/example/stillswarmbase/MainActivity;->onCreate(Landroid/os/Bundle;)V",
            "HSPLcom/stillswarm/base/ui/StillswarmThemeKt;->StillswarmTheme()V",
            "PLcom/stillswarm/base/shell/StillswarmAppShellKt;",
        ]
        ui_rules, shell_rules = MODULE.split_profile_lines(raw)
        self.assertEqual(
            ui_rules,
            ["HSPLcom/stillswarm/base/ui/StillswarmThemeKt;->StillswarmTheme()V"],
        )
        self.assertEqual(
            shell_rules,
            ["PLcom/stillswarm/base/shell/StillswarmAppShellKt;"],
        )


if __name__ == "__main__":
    unittest.main()
