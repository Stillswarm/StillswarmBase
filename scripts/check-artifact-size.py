#!/usr/bin/env python3
"""Checks release artifact (.aab / .apk) size against a ceiling and writes a summary."""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Check Android release artifact size")
    parser.add_argument("--artifact", required=True, help="Path to .aab or .apk")
    parser.add_argument("--max-mb", type=float, default=15.0, help="Max allowed size in MiB (default: 15.0)")
    args = parser.parse_args(argv)

    path = Path(args.artifact)
    if not path.exists():
        print(f"ERROR: Artifact not found: {path}", file=sys.stderr)
        return 1

    size_bytes = path.stat().st_size
    size_mib = size_bytes / (1024 * 1024)
    status = "PASS" if size_mib <= args.max_mb else "FAIL"
    summary = (
        f"### Release Artifact Size Check: **{status}**\n"
        f"- Artifact: `{path.name}`\n"
        f"- Size: **{size_mib:.2f} MiB** ({size_bytes:,} bytes) / ceiling `{args.max_mb:.2f} MiB`\n"
    )
    print(summary)
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as handle:
            handle.write(summary)
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    sys.exit(main())
