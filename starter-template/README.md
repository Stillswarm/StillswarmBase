# Starter template

This is a buildable reference application scaffold for downstream Play Store shell apps. Copy it into a new Android project, change the namespace/application ID/package and branding, and replace project dependencies with published `com.stillswarm.base:foundation-…` coordinates. Copy the root wrapper, catalog, and plugin setup as needed. Do not copy `local.properties`, build output, signing credentials, or IDE state.

Included production & CI defaults:
- Single-source `version.properties` (`versionName=0.1.0`) wired into `build.gradle.kts` and validated against `v*` git tags by `scripts/verify-release-version.py`.
- Deterministic git-commit-count `versionCode` in `build.gradle.kts` (monotonic without CI commit-back loops).
- Release R8 minification + resource shrinking (`proguard-rules.pro`) and `androidx.profileinstaller` (merges bundled consumer Baseline Profiles from `foundation-ui` and `foundation-app-shell`).
- Play Store screenshot review marker (`src/main/play/screenshots-review.json`) validated by `scripts/verify-play-screenshots.py`.
- GitHub Actions templates in `ci-templates/` (`ci.yml` and two-mode Option A `release.yml` for Google Play Closed Testing uploads and `< 15 MiB` AAB size checks). See [../docs/CI_AND_RELEASE.md](../docs/CI_AND_RELEASE.md) for details.

The demo and starter have different application IDs and can be installed together.

## User feedback
The starter ships `.agents/skills/triage-feedback/SKILL.md`. To collect feedback, create a `FeedbackSession`
(`:libraries:feedback`) with `HttpUrlConnectionFeedbackTransport` pointing at the shared relay and
`FirebaseAppCheckTokenProvider` (`:integrations:firebase-appcheck`), wrap your root in `FeedbackHost`, and register the app's
`applicationId` → repo in the relay's `APP_REGISTRY_JSON` (`relay/feedback-worker/README.md`).
