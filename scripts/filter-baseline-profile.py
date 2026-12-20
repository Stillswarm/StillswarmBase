#!/usr/bin/env python3
"""Splits a generated app baseline-prof.txt into module-scoped consumer baseline profiles."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

UI_PREFIX = "Lcom/stillswarm/base/ui/"
SHELL_PREFIX = "Lcom/stillswarm/base/shell/"


def split_profile_lines(lines: list[str]) -> tuple[list[str], list[str]]:
    ui_rules: set[str] = set()
    shell_rules: set[str] = set()
    for raw in lines:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if UI_PREFIX in line:
            ui_rules.add(line)
        elif SHELL_PREFIX in line:
            shell_rules.add(line)
    return sorted(ui_rules), sorted(shell_rules)


def write_module_profile(dest: Path, module_name: str, rules: list[str]) -> None:
    if not rules:
        return
    header = [
        f"# Consumer Baseline Profile for {module_name}.",
        f"# Bundled into {module_name}.aar and merged into downstream shell apps by AGP/R8.",
    ]
    dest.parent.mkdirs() if hasattr(dest.parent, "mkdirs") else dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text("\n".join([*header, *rules]) + "\n", encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Filter generated baseline profile into foundation modules")
    parser.add_argument("--input", required=True, help="Generated demo-app baseline-prof.txt")
    parser.add_argument("--ui-output", required=True, help="Output path for foundation-ui baseline-prof.txt")
    parser.add_argument("--shell-output", required=True, help="Output path for foundation-app-shell baseline-prof.txt")
    args = parser.parse_args(argv)

    src = Path(args.input)
    if not src.exists():
        print(f"ERROR: Generated baseline profile not found: {src}", file=sys.stderr)
        return 1

    ui_rules, shell_rules = split_profile_lines(src.read_text(encoding="utf-8").splitlines())
    write_module_profile(Path(args.ui_output), "foundation-ui", ui_rules)
    write_module_profile(Path(args.shell_output), "foundation-app-shell", shell_rules)
    print(f"Split baseline profile: {len(ui_rules)} ui rules, {len(shell_rules)} app-shell rules.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
