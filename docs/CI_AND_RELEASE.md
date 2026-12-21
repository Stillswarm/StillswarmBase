# Stillswarm CI/CD & Option A Release Guide

This document is the source of truth for **branching, incremental CI (SITR), Detekt, ABI tracking, Baseline Profiles, and Option A releases** across `StillswarmBase` and downstream Play Store shell apps.

---

## 1. Daily Workflow (All Agents & Developers)

1. **Always branch off `master`:** Use `feature/<short-name>`, `fix/<short-name>`, or `chore/<short-name>`. Never push directly to `master`.
2. **Do NOT bump `foundationVersion` (or shell-app `versionName`) on regular feature/bugfix PRs.**
   - `StillswarmBase` uses **Option A (Manual Release Trigger)**: `master` stays continuously green and releasable, and versions are bumped only when cutting a release.
3. **Every push to any branch and every PR to `master` runs [`.github/workflows/ci.yml`](../.github/workflows/ci.yml):**
   - Secret scan (`gitleaks`)
   - Python CI script unit tests (`python3 -m unittest discover -s scripts -p 'test_*.py' -v`)
   - **SITR (`scripts/sitr.py`)** — runs only the Gradle tasks needed for your diff.
4. **Before pushing, run the local preflight:**
   ```sh
   python3 scripts/sitr.py
   ```
   (Use `--dry-run` to preview which modules and tasks SITR will run.)

---

## 2. How SITR (Stillswarm Incremental Test Runner) Works

[`scripts/sitr.py`](../scripts/sitr.py) parses `settings.gradle.kts` and every module's `build.gradle.kts` to build the live module dependency graph, then classifies `git diff origin/master...HEAD`:

| Diff Type | What Runs |
| :--- | :--- |
| **Docs-only** (`*.md`, `docs/**`, `.cursor/**`) | `0` Gradle tasks (instant pass). |
| **Implementation-only inside module `M`** (`src/main/**`, `src/test/**`, `api/*.api` unchanged) | Only `M`: `:M:detekt`, `:M:apiCheck`, `:M:testDebugUnitTest`, `:M:lintRelease` (or `assembleDebug` for apps). Downstream consumers are skipped. |
| **Public surface / ABI change in `M`** (`api/*.api`, `build.gradle.kts`, `AndroidManifest.xml`, `consumer-rules.pro`, `src/main/res/**`, `baseline-prof.txt`) | `M` runs all checks **plus** all transitive downstream consumers run `testDebugUnitTest` + `lintRelease`. |
| **Global build/config change** (`gradle/**`, `build-logic/**`, `config/detekt/**`, root `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`) | All library & application modules run full `detekt`, `apiCheck`, `testDebugUnitTest`, `lintRelease`. |

---

## 3. Public ABI Snapshots (`apiDump` & `apiCheck`)

Because AGP 9.4.1 uses built-in Kotlin (where upstream BCV tasks are not registered), `build-logic` provides ASM + Kotlin-Metadata-based `:module:apiDump` and `:module:apiCheck` tasks inspecting the compiled release AAR (excluding `internal` declarations and synthetic classes).

- Tracked snapshots live at `<module>/api/<module-name>.api` for all 12 published modules.
- If you intentionally add, rename, or remove a `public` or `protected` class, constructor, method, or field in a published module:
  ```sh
  ./gradlew :<group>:<module>:apiDump
  ```
  Commit the updated `api/*.api` file in your PR. Seeing `api/*.api` in the diff tells SITR to test all downstream consumers.
- If you accidentally break a public API without running `apiDump`, `:module:apiCheck` fails in CI.

---

## 4. Detekt & Layering Guardrails

- Configuration lives in [`config/detekt/detekt.yml`](../config/detekt/detekt.yml).
- Core `:libraries:*` modules automatically apply [`config/detekt/detekt-libraries.yml`](../config/detekt/detekt-libraries.yml), which forbids importing `com.google.firebase.*`, `com.android.billingclient.*`, `com.google.android.gms.*`, and `android.content.SharedPreferences`.
- Run locally on a module with `./gradlew :<group>:<module>:detekt` (or `./gradlew detekt` for all modules).

---

## 5. Cutting an Option A Release (`StillswarmBase`)

Releases are triggered manually via [`.github/workflows/release.yml`](../.github/workflows/release.yml) in **two clean steps** (keeping `master` 100% PR-protected on GitHub Free):

1. **Step 1 — Prepare Release PR (`mode = prepare-pr`)**
   - In GitHub Actions → **Release foundation (Option A)** → **Run workflow** (or `gh workflow run release.yml -f mode=prepare-pr -f version=0.1.4`):
     - Validates `version > current foundationVersion` and that tag `v<version>` does not exist.
     - Optionally regenerates consumer Baseline Profiles (`refresh_baseline_profile = true`) on GitHub's KVM emulator and splits module rules into `libraries/ui/src/main/baseline-prof.txt` and `libraries/app-shell/src/main/baseline-prof.txt` via `scripts/filter-baseline-profile.py`.
     - Bumps `foundationVersion` in `gradle.properties` and opens/updates a `release/v0.1.4` PR to `master`.
   - Wait for `CI` to pass and merge the Release PR into `master`.
2. **Step 2 — Publish (`mode = publish`)**
   - Run **Release foundation (Option A)** on `master` with `mode = publish` (or `gh workflow run release.yml --ref master -f mode=publish`):
     - Verifies `v<foundationVersion>` tag does not already exist.
     - Runs `detekt`, `apiCheck`, `testDebugUnitTest`, and `lintRelease` across all 12 published modules.
     - Stages artifacts locally and runs [`scripts/verify-maven-consumer.sh`](../scripts/verify-maven-consumer.sh).
     - Publishes to GitHub Packages, re-verifies hosted artifacts, pushes tag `v<foundationVersion>`, and creates the GitHub Release.

---

## 6. Downstream Shell-App CI & Play Store Release Blueprint

`starter-template` ships reusable templates for generated Play Store shell apps:
- `starter-template/ci-templates/ci.yml` — Fast `gitleaks` + `detekt` + `testDebugUnitTest` + `lintRelease` on every branch/PR.
- `starter-template/ci-templates/release.yml` — Symmetric two-mode Option A release (`prepare-pr` and `publish`) to **Google Play Closed Testing** (`--track alpha`):
  1. **Single-source `versionName` + SemVer Tag Gate (`scripts/verify-release-version.py`):**
     - `version.properties` (`versionName=x.y.z`) is read directly by `build.gradle.kts`.
     - `mode = prepare-pr` validates `target > current versionName` and `> highest v* tag`, bumps `version.properties` + `screenshots-review.json`, and opens a `release/vx.y.z` PR.
     - `mode = publish` reads `versionName` from `app/version.properties` on `master` and asserts it is strictly greater than all existing `v*` git tags before building anything.
  2. **Deterministic `versionCode`:** `starter-template/build.gradle.kts` derives `versionCode` from `git rev-list --count HEAD` (no CI commit-back loops).
  3. **Play Store Screenshot Gate (`scripts/verify-play-screenshots.py`):**
     - Every release requires `app/src/main/play/screenshots-review.json` with `"reviewedVersionName"` matching `app/version.properties`'s `versionName`.
     - If UI/features changed, update images in `app/src/main/play/listings/en-US/graphics/phone-screenshots/` (`2–8` PNG/JPEGs, `320–3840px`, max `2:1` aspect ratio, `< 8 MB`).
     - If no UI changes occurred, set `"updated": false` with a `"reason"`. CI skips uploading unchanged graphics to Play Store.
  4. **R8 & Size Guard (`scripts/check-artifact-size.py`):** Enforces R8 shrinking and verifies the `.aab` stays under `15.0 MiB`.
  5. **Baseline Profiles:** Foundation AARs (`foundation-ui`, `foundation-app-shell`) bundle `src/main/baseline-prof.txt`, and `starter-template` includes `androidx.profileinstaller` so shell apps inherit AOT startup profiles automatically.

---

## 7. One-Time Repo Setup (Branch Ruleset)

To enforce PRs, 1 write-access approving review (with `pull_request`-only Repository Admin bypass so the solo owner is never deadlocked on self-authored PRs while direct pushes to `master` remain blocked), and up-to-date green `CI` checks on `master`:
```sh
bash scripts/configure-branch-ruleset.sh Stillswarm/StillswarmBase
```
