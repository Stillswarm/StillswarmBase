#!/usr/bin/env python3
"""Validates Play Store screenshot review state and image constraints for shell apps."""

from __future__ import annotations

import argparse
import json
import os
import struct
import subprocess
import sys
from pathlib import Path

MAX_BYTES = 8 * 1024 * 1024
MIN_DIM = 320
MAX_DIM = 3840
MAX_ASPECT = 2.0
MIN_COUNT = 2
MAX_COUNT = 8


def image_dimensions(path: Path) -> tuple[int, int]:
    data = path.read_bytes()
    if data.startswith(b"\x89PNG\r\n\x1a\n") and len(data) >= 24:
        width, height = struct.unpack(">II", data[16:24])
        return width, height
    if data[:2] == b"\xff\xd8":
        idx = 2
        while idx + 4 < len(data):
            if data[idx] != 0xFF:
                break
            marker = data[idx + 1]
            if marker in (0xC0, 0xC1, 0xC2, 0xC3):
                height, width = struct.unpack(">HH", data[idx + 5 : idx + 9])
                return width, height
            if marker in (0xD8, 0xD9):
                idx += 2
                continue
            seg_len = struct.unpack(">H", data[idx + 2 : idx + 4])[0]
            idx += 2 + seg_len
    raise ValueError(f"Unsupported or corrupt image format (expected PNG or JPEG): {path}")


def validate_screenshots(play_dir: Path, expected_version_name: str) -> list[str]:
    errors: list[str] = []
    review_file = play_dir / "screenshots-review.json"
    if not review_file.exists():
        return [f"Missing {review_file}"]

    try:
        review = json.loads(review_file.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        return [f"Invalid JSON in {review_file}: {exc}"]

    reviewed_ver = review.get("reviewedVersionName")
    if reviewed_ver != expected_version_name:
        errors.append(
            f"screenshots-review.json reviewedVersionName={reviewed_ver!r} "
            f"does not match release versionName={expected_version_name!r}"
        )

    updated = review.get("updated")
    if not isinstance(updated, bool):
        errors.append("screenshots-review.json 'updated' must be a boolean")
    elif not updated and not str(review.get("reason", "")).strip():
        errors.append("screenshots-review.json requires a non-empty 'reason' when updated=false")

    listings_dir = play_dir / "listings"
    if not listings_dir.exists():
        errors.append(f"Missing Play listings directory: {listings_dir}")
        return errors

    screenshot_dirs = sorted(listings_dir.glob("*/graphics/phone-screenshots"))
    if not screenshot_dirs:
        errors.append(f"No phone-screenshots directory found under {listings_dir}")
        return errors

    for sdir in screenshot_dirs:
        images = sorted(
            p for p in sdir.iterdir()
            if p.is_file() and p.suffix.lower() in {".png", ".jpg", ".jpeg"}
        )
        if not (MIN_COUNT <= len(images) <= MAX_COUNT):
            errors.append(f"{sdir}: expected {MIN_COUNT}-{MAX_COUNT} screenshots, found {len(images)}")
        for img in images:
            size = img.stat().st_size
            if size > MAX_BYTES:
                errors.append(f"{img}: size {size} bytes exceeds 8 MB limit")
            try:
                w, h = image_dimensions(img)
            except ValueError as exc:
                errors.append(str(exc))
                continue
            if min(w, h) < MIN_DIM or max(w, h) > MAX_DIM:
                errors.append(f"{img}: dimensions {w}x{h} outside {MIN_DIM}..{MAX_DIM}px")
            aspect = max(w, h) / max(1, min(w, h))
            if aspect > MAX_ASPECT:
                errors.append(f"{img}: aspect ratio {aspect:.2f} exceeds {MAX_ASPECT}:1")
    return errors


def detect_graphics_changed(play_dir: Path, since_ref: str | None) -> bool:
    if not since_ref:
        return True
    rel = str(play_dir / "listings")
    result = subprocess.run(
        ["git", "diff", "--name-only", f"{since_ref}..HEAD", "--", rel],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return True
    return any("/graphics/" in line for line in result.stdout.splitlines())


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate Play Store screenshots and review marker")
    parser.add_argument("--play-dir", required=True, help="Path to src/main/play")
    parser.add_argument("--version-name", required=True, help="Expected versionName")
    parser.add_argument("--since-ref", default="", help="Optional git tag/ref to detect graphics diff")
    args = parser.parse_args(argv)

    play_dir = Path(args.play_dir)
    errors = validate_screenshots(play_dir, args.version_name)
    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    changed = detect_graphics_changed(play_dir, args.since_ref or None)
    print(f"Screenshots verified for {args.version_name} (graphics_changed={'true' if changed else 'false'})")
    gh_out = os.environ.get("GITHUB_OUTPUT")
    if gh_out:
        with open(gh_out, "a", encoding="utf-8") as handle:
            handle.write(f"graphics_changed={'true' if changed else 'false'}\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
