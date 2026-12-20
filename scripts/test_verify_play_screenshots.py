#!/usr/bin/env python3
"""Unit tests for verify-play-screenshots.py."""

import importlib.util
import json
import struct
import tempfile
import unittest
import zlib
from pathlib import Path

SPEC = importlib.util.spec_from_file_location(
    "verify_play_screenshots",
    Path(__file__).resolve().parent / "verify-play-screenshots.py",
)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)


def write_png(path: Path, width: int, height: int) -> None:
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IEND", b""))


class VerifyPlayScreenshotsTest(unittest.TestCase):
    def test_valid_screenshots_and_review(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            play_dir = Path(tmp)
            shots = play_dir / "listings" / "en-US" / "graphics" / "phone-screenshots"
            shots.mkdir(parents=True)
            write_png(shots / "01.png", 1080, 1920)
            write_png(shots / "02.png", 1080, 1920)
            (play_dir / "screenshots-review.json").write_text(
                json.dumps({"reviewedVersionName": "1.2.0", "updated": False, "reason": "No UI changes"}),
                encoding="utf-8",
            )
            errors = MODULE.validate_screenshots(play_dir, "1.2.0")
            self.assertEqual(errors, [])

    def test_mismatched_version_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            play_dir = Path(tmp)
            shots = play_dir / "listings" / "en-US" / "graphics" / "phone-screenshots"
            shots.mkdir(parents=True)
            write_png(shots / "01.png", 1080, 1920)
            write_png(shots / "02.png", 1080, 1920)
            (play_dir / "screenshots-review.json").write_text(
                json.dumps({"reviewedVersionName": "1.1.0", "updated": True}),
                encoding="utf-8",
            )
            errors = MODULE.validate_screenshots(play_dir, "1.2.0")
            self.assertTrue(any("does not match" in e for e in errors))

    def test_invalid_aspect_ratio_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            play_dir = Path(tmp)
            shots = play_dir / "listings" / "en-US" / "graphics" / "phone-screenshots"
            shots.mkdir(parents=True)
            write_png(shots / "01.png", 1000, 2500)
            write_png(shots / "02.png", 1080, 1920)
            (play_dir / "screenshots-review.json").write_text(
                json.dumps({"reviewedVersionName": "1.2.0", "updated": True}),
                encoding="utf-8",
            )
            errors = MODULE.validate_screenshots(play_dir, "1.2.0")
            self.assertTrue(any("aspect ratio" in e for e in errors))


if __name__ == "__main__":
    unittest.main()
