#!/usr/bin/env python3
"""Stillswarm Incremental Test Runner (SITR).

Computes the minimal set of Gradle verification tasks for a git diff using a
two-tier Direct + ABI-propagation dependency graph:
  1. Direct module edits always run that module's detekt, apiCheck, unit tests, and lintRelease.
  2. Downstream consumers only run unit tests and lintRelease when an upstream
     module's public surface (api/*.api, build.gradle.kts, manifest, resources,
     consumer-rules.pro) changed.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from collections import deque
from dataclasses import dataclass
from pathlib import Path

DOC_ONLY_EXACT = {
    "README.md",
    "AGENTS.md",
    "PUBLISHING.md",
    "LICENSE",
}
DOC_ONLY_EXTENSIONS = {".md"}
GLOBAL_PATTERNS = (
    "gradle/",
    "build-logic/",
    "config/detekt/",
    "build.gradle.kts",
    "settings.gradle.kts",
    "gradle.properties",
)
ABI_SURFACE_SUFFIXES = (
    "/build.gradle.kts",
    "/src/main/AndroidManifest.xml",
    "/consumer-rules.pro",
    "/src/main/baseline-prof.txt",
)


@dataclass(frozen=True)
class ModuleInfo:
    path: str          # e.g. ":libraries:ui"
    directory: str     # e.g. "libraries/ui"
    kind: str          # "library" | "application" | "test"
    dependencies: tuple[str, ...]


@dataclass(frozen=True)
class SitrPlan:
    global_trigger: bool
    direct_modules: tuple[str, ...]
    abi_changed_modules: tuple[str, ...]
    downstream_modules: tuple[str, ...]
    tasks: tuple[str, ...]
    changed_files: tuple[str, ...]


def parse_settings(repo_root: Path) -> list[str]:
    settings_file = repo_root / "settings.gradle.kts"
    content = settings_file.read_text(encoding="utf-8")
    modules: list[str] = []
    for match in re.finditer(r'include\(\s*"([^"]+)"\s*\)', content):
        mod = match.group(1)
        if not mod.startswith(":"):
            mod = f":{mod}"
        if mod not in modules:
            modules.append(mod)
    return modules


def module_dir_for_path(module_path: str) -> str:
    return module_path.lstrip(":").replace(":", "/")


FOUNDATION_ARTIFACT_TO_MODULE = {
    "foundation-ui": ":libraries:ui",
    "foundation-navigation": ":libraries:navigation",
    "foundation-app-shell": ":libraries:app-shell",
    "foundation-config": ":libraries:config",
    "foundation-telemetry": ":libraries:telemetry",
    "foundation-storage": ":libraries:storage",
    "foundation-storage-room": ":libraries:storage-room",
    "foundation-billing": ":libraries:billing",
    "foundation-feedback": ":libraries:feedback",
    "foundation-growth": ":libraries:growth",
    "foundation-notifications": ":libraries:notifications",
    "foundation-firebase-config": ":integrations:firebase-config",
    "foundation-firebase-telemetry": ":integrations:firebase-telemetry",
    "foundation-firebase-appcheck": ":integrations:firebase-appcheck",
    "foundation-play-billing": ":integrations:play-billing",
    "foundation-play-review": ":integrations:play-review",
    "foundation-testing": ":testing",
}


def parse_modules(repo_root: Path) -> dict[str, ModuleInfo]:
    modules: dict[str, ModuleInfo] = {}
    for mod_path in parse_settings(repo_root):
        rel_dir = module_dir_for_path(mod_path)
        build_file = repo_root / rel_dir / "build.gradle.kts"
        if not build_file.exists():
            continue
        text = build_file.read_text(encoding="utf-8")
        if "android.test" in text or "com.android.test" in text:
            kind = "test"
        elif "android.application" in text or "com.android.application" in text:
            kind = "application"
        else:
            kind = "library"

        deps: list[str] = []
        for match in re.finditer(r'project\(\s*"([^"]+)"\s*\)', text):
            dep = match.group(1)
            if not dep.startswith(":"):
                dep = f":{dep}"
            if dep != mod_path and dep not in deps:
                deps.append(dep)
        for match in re.finditer(r'com\.stillswarm\.base:(foundation-[a-z-]+)', text):
            dep = FOUNDATION_ARTIFACT_TO_MODULE.get(match.group(1))
            if dep and dep != mod_path and dep not in deps:
                deps.append(dep)
        modules[mod_path] = ModuleInfo(
            path=mod_path,
            directory=rel_dir,
            kind=kind,
            dependencies=tuple(deps),
        )
    return modules


def is_doc_only(file_path: str) -> bool:
    if file_path in DOC_ONLY_EXACT or file_path.startswith("docs/") or file_path.startswith(".cursor/"):
        return True
    return Path(file_path).suffix.lower() in DOC_ONLY_EXTENSIONS


def is_global_build_file(file_path: str) -> bool:
    return any(
        file_path == p or file_path.startswith(p)
        for p in GLOBAL_PATTERNS
    )


def is_abi_surface_file(rel_in_module: str) -> bool:
    if rel_in_module.startswith("api/") and rel_in_module.endswith(".api"):
        return True
    if rel_in_module.startswith("src/main/res/"):
        return True
    return any(
        f"/{rel_in_module}" == suffix
        for suffix in ABI_SURFACE_SUFFIXES
    )


def find_owning_module(file_path: str, modules: dict[str, ModuleInfo]) -> ModuleInfo | None:
    best: ModuleInfo | None = None
    for info in modules.values():
        prefix = f"{info.directory}/"
        if file_path.startswith(prefix):
            if best is None or len(info.directory) > len(best.directory):
                best = info
    return best


def compute_plan(changed_files: list[str], modules: dict[str, ModuleInfo]) -> SitrPlan:
    normalized = sorted({f.strip().lstrip("./") for f in changed_files if f.strip()})
    if not normalized or all(is_doc_only(f) for f in normalized):
        return SitrPlan(
            global_trigger=False,
            direct_modules=(),
            abi_changed_modules=(),
            downstream_modules=(),
            tasks=(),
            changed_files=tuple(normalized),
        )

    if any(is_global_build_file(f) for f in normalized):
        all_mods = tuple(sorted(m for m, info in modules.items() if info.kind != "test"))
        tasks = _tasks_for_modules(all_mods, all_mods, modules)
        return SitrPlan(
            global_trigger=True,
            direct_modules=all_mods,
            abi_changed_modules=all_mods,
            downstream_modules=(),
            tasks=tasks,
            changed_files=tuple(normalized),
        )

    direct: set[str] = set()
    abi_changed: set[str] = set()
    for f in normalized:
        owner = find_owning_module(f, modules)
        if owner is None or owner.kind == "test":
            continue
        direct.add(owner.path)
        rel_in_module = f[len(owner.directory) + 1 :]
        if is_abi_surface_file(rel_in_module):
            abi_changed.add(owner.path)

    reverse_graph: dict[str, list[str]] = {m: [] for m in modules}
    for mod, info in modules.items():
        for dep in info.dependencies:
            if dep in reverse_graph:
                reverse_graph[dep].append(mod)

    visited: set[str] = set(abi_changed)
    queue: deque[str] = deque(sorted(abi_changed))
    downstream: set[str] = set()
    while queue:
        current = queue.popleft()
        for consumer in sorted(reverse_graph.get(current, [])):
            if consumer not in visited:
                visited.add(consumer)
                if modules[consumer].kind != "test":
                    downstream.add(consumer)
                    queue.append(consumer)

    downstream_only = sorted(downstream - direct)
    tasks = _tasks_for_modules(sorted(direct), downstream_only, modules)
    return SitrPlan(
        global_trigger=False,
        direct_modules=tuple(sorted(direct)),
        abi_changed_modules=tuple(sorted(abi_changed)),
        downstream_modules=tuple(downstream_only),
        tasks=tasks,
        changed_files=tuple(normalized),
    )


def _tasks_for_modules(
    direct_mods: list[str] | tuple[str, ...],
    downstream_mods: list[str] | tuple[str, ...],
    modules: dict[str, ModuleInfo],
) -> tuple[str, ...]:
    tasks: list[str] = []
    seen: set[str] = set()

    def add(task: str) -> None:
        if task not in seen:
            seen.add(task)
            tasks.append(task)

    for m in direct_mods:
        info = modules[m]
        add(f"{m}:detekt")
        if info.kind == "library":
            add(f"{m}:apiCheck")
            add(f"{m}:testDebugUnitTest")
            add(f"{m}:lintRelease")
        elif info.kind == "application":
            add(f"{m}:testDebugUnitTest")
            add(f"{m}:lintRelease")
            add(f"{m}:assembleDebug")

    for m in downstream_mods:
        info = modules[m]
        if info.kind == "library":
            add(f"{m}:testDebugUnitTest")
            add(f"{m}:lintRelease")
        elif info.kind == "application":
            add(f"{m}:testDebugUnitTest")
            add(f"{m}:lintRelease")
            add(f"{m}:assembleDebug")

    return tuple(tasks)


def git_changed_files(repo_root: Path, base_ref: str) -> list[str]:
    effective_base = "origin/master" if (not base_ref or set(base_ref) == {"0"}) else base_ref
    result = subprocess.run(
        ["git", "diff", "--name-only", f"{effective_base}...HEAD"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        fallback = subprocess.run(
            ["git", "diff-tree", "--no-commit-id", "--name-only", "-r", "HEAD"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=True,
        )
        files = fallback.stdout.splitlines()
    else:
        files = result.stdout.splitlines()

    dirty = subprocess.run(
        ["git", "status", "--porcelain", "-uall"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    for line in dirty.stdout.splitlines():
        if len(line) > 3:
            path = line[3:].split(" -> ")[-1].strip()
            if path and path not in files:
                files.append(path)
    return files


def format_summary(plan: SitrPlan) -> str:
    lines = ["## SITR (Stillswarm Incremental Test Runner)", ""]
    lines.append(f"- **Changed files:** {len(plan.changed_files)}")
    lines.append(f"- **Global build trigger:** `{'yes' if plan.global_trigger else 'no'}`")
    lines.append(
        "- **Direct modules:** "
        + (", ".join(f"`{m}`" for m in plan.direct_modules) if plan.direct_modules else "_none_")
    )
    lines.append(
        "- **ABI-surface modules:** "
        + (", ".join(f"`{m}`" for m in plan.abi_changed_modules) if plan.abi_changed_modules else "_none_")
    )
    lines.append(
        "- **Downstream impacted:** "
        + (", ".join(f"`{m}`" for m in plan.downstream_modules) if plan.downstream_modules else "_none_")
    )
    lines.append(f"- **Gradle tasks ({len(plan.tasks)}):**")
    if plan.tasks:
        lines.append("```text")
        lines.extend(plan.tasks)
        lines.append("```")
    else:
        lines.append("  _No Gradle tasks required (docs/CI-only change)._")
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Stillswarm Incremental Test Runner (SITR)")
    parser.add_argument("--base", default="origin/master", help="Git base ref to diff against (default: origin/master)")
    parser.add_argument("--dry-run", action="store_true", help="Print plan without executing Gradle")
    parser.add_argument("--all", action="store_true", help="Force full verification across all modules")
    parser.add_argument("--changed-file", action="append", default=[], help="Override changed files (repeatable)")
    args = parser.parse_args(argv)

    repo_root = Path(__file__).resolve().parent.parent
    modules = parse_modules(repo_root)

    if args.all:
        changed = ["build.gradle.kts"]
    elif args.changed_file:
        changed = args.changed_file
    else:
        changed = git_changed_files(repo_root, args.base)

    plan = compute_plan(changed, modules)
    summary = format_summary(plan)
    print(summary)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as handle:
            handle.write(summary)

    if args.dry_run or not plan.tasks:
        return 0

    gradlew = repo_root / "gradlew"
    cmd = [str(gradlew), *plan.tasks, "--console=plain"]
    print("Running:", " ".join(cmd), flush=True)
    completed = subprocess.run(cmd, cwd=repo_root, check=False)
    return completed.returncode


if __name__ == "__main__":
    sys.exit(main())
