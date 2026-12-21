#!/usr/bin/env python3
"""Validates that a release version in a .properties file was bumped above all v* git tags."""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

SEMVER_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)$")


def parse_semver(raw: str) -> tuple[int, int, int]:
    match = SEMVER_RE.match(raw.strip())
    if not match:
        raise ValueError(f"Expected stable MAJOR.MINOR.PATCH version, got {raw!r}")
    return int(match.group(1)), int(match.group(2)), int(match.group(3))


def read_property(props_file: Path, key: str) -> str:
    if not props_file.exists():
        raise FileNotFoundError(f"Properties file not found: {props_file}")
    for raw_line in props_file.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        if k.strip() == key:
            return v.strip()
    raise KeyError(f"Key {key!r} not found in {props_file}")


def list_git_semver_tags(repo_root: Path | None = None) -> list[str]:
    result = subprocess.run(
        ["git", "tag", "--list", "v*"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=True,
    )
    valid: list[str] = []
    for line in result.stdout.splitlines():
        tag = line.strip()
        if tag.startswith("v") and SEMVER_RE.match(tag[1:]):
            valid.append(tag)
    return valid


def verify_version_bump(
    version_str: str,
    existing_tags: list[str],
    target_version_str: str | None = None,
) -> tuple[str, str]:
    """Verifies release version ordering.

    - In publish mode (target_version_str is None): asserts version_str > max(existing_tags)
      and v<version_str> is not in existing_tags. Returns (version_str, highest_existing_tag).
    - In prepare-pr mode (target_version_str provided): asserts target > version_str
      and target > max(existing_tags). Returns (target_version_str, highest_existing_tag).
    """
    current_tuple = parse_semver(version_str)
    tag_pairs = sorted((parse_semver(t[1:]), t) for t in existing_tags)
    highest_tuple = tag_pairs[-1][0] if tag_pairs else None
    highest_tag = tag_pairs[-1][1] if tag_pairs else ""

    if target_version_str is not None:
        target_tuple = parse_semver(target_version_str)
        if f"v{target_version_str}" in existing_tags:
            raise ValueError(f"Tag v{target_version_str} already exists")
        if target_tuple <= current_tuple:
            raise ValueError(
                f"Target version {target_version_str} must be strictly greater than "
                f"current configured version {version_str}"
            )
        if highest_tuple is not None and target_tuple <= highest_tuple:
            raise ValueError(
                f"Target version {target_version_str} must be strictly greater than "
                f"latest release tag {highest_tag}"
            )
        return target_version_str.strip(), highest_tag

    if f"v{version_str}" in existing_tags:
        raise ValueError(
            f"Tag v{version_str} already exists; bump version via prepare-pr before publishing"
        )
    if highest_tuple is not None and current_tuple <= highest_tuple:
        raise ValueError(
            f"Configured version {version_str} must be strictly greater than "
            f"latest release tag {highest_tag} (version was not bumped)"
        )
    return version_str.strip(), highest_tag


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify SemVer release version against git tags")
    parser.add_argument("--file", required=True, help="Path to .properties file")
    parser.add_argument("--key", required=True, help="Property key (e.g. foundationVersion or versionName)")
    parser.add_argument("--target", default="", help="Optional target version (for prepare-pr validation)")
    args = parser.parse_args(argv)

    try:
        configured = read_property(Path(args.file), args.key)
        tags = list_git_semver_tags()
        resolved_version, prev_tag = verify_version_bump(
            configured,
            tags,
            args.target.strip() or None,
        )
    except (FileNotFoundError, KeyError, ValueError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    print(
        f"Verified release version {resolved_version} "
        f"(configured={configured}, previous_tag={prev_tag or 'none'})"
    )
    gh_out = os.environ.get("GITHUB_OUTPUT")
    if gh_out:
        with open(gh_out, "a", encoding="utf-8") as handle:
            handle.write(f"version={resolved_version}\n")
            handle.write(f"previous_tag={prev_tag}\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
