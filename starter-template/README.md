# Starter template

`starter-template` is the full production reference Play Store shell app for `StillswarmBase`. Its `build.gradle.kts` declares published `com.stillswarm.base:foundation-*` Maven coordinates directly so it scaffolds verbatim into new standalone shell-app repositories (while root `build.gradle.kts` substitutes local workspace modules inside this monorepo so CI/SITR stay token-free).

## One-command generator

Scaffold a new standalone shell-app repository:

```sh
bash scripts/create-shell-app.sh \
  --name "Focus Timer" \
  --package com.stillswarm.focustimer \
  --output ../FocusTimer \
  --init-git
```

Optional flags: `--scheme <uri-scheme>` and `--foundation-version <x.y.z>`.

## Included architecture & production defaults

- **Manual DI (`StarterApplication` + `di/AppContainer.kt`):**
  - Dedicated DataStores: `stillswarm_preferences` (backed up), `stillswarm_entitlements` (backup-excluded), and `stillswarm_feedback` (backup-excluded).
  - `AppPreferencesRepository` (theme mode, opt-in analytics, opt-in crash reporting).
  - `ConfigSession` + `FirebaseRemoteConfigSource` (`5_000ms` cold-start timeout, typed `AppConfigKeys`).
  - `BufferedTelemetry` + `FirebaseTelemetry` (privacy-first defaults: collection disabled in manifest and runtime until user opts in).
  - Optional `PlayBilling` + `LocalSignatureVerifier` + `PreferenceEntitlementCache` (active when `billing.productId` and `billing.publicKey` are configured).
  - `FeedbackSession` + `HttpUrlConnectionFeedbackTransport` + `FirebaseAppCheckTokenProvider` (register `applicationId` → repo in `relay/feedback-worker`'s `APP_REGISTRY_JSON`).
- **Navigation & UI:** `NavHost` + `NavigationHandler`, `ValidatingDeepLinkResolver` (`<scheme>://app/{home|premium|settings|about}`), `HomeScreen`, `PremiumScreen`, `SettingsScreen`, `AboutScreen`, and `FeedbackHost` (automatic "Send feedback" row in Settings/About).
- **Backup exclusions:** `src/main/res/xml/backup_rules.xml` and `data_extraction_rules.xml` exclude `stillswarm_entitlements.preferences_pb` and `stillswarm_feedback.preferences_pb`.
- **R8, Baseline Profiles & Release gates:** Release minification + resource shrinking (`proguard-rules.pro` keeps Crashlytics line numbers and typed `Destination` serializers), `androidx.profileinstaller`, `version.properties`, deterministic git-commit-count `versionCode`, `src/main/play/screenshots-review.json`, and `google-services.ci.json` fallback.
- **Agent guide & CI:** App-level `AGENTS.md`, `.agents/skills/triage-feedback/SKILL.md`, and hardened `ci-templates/` (`ci.yml` with R8 `assembleRelease` and Option A `release.yml`). See [../docs/CI_AND_RELEASE.md](../docs/CI_AND_RELEASE.md) for details.

Generated release workflows require a live Firebase secret, Play billing variables and an HTTPS feedback relay. Debug builds use the Firebase App Check debug provider. Release uses Play Integrity. A missing relay hides the feedback entry point. Run the generated configuration tests and dry-run both Play tasks before publishing.
