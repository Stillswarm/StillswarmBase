# Stillswarm Base

Reusable Android library modules with a demo and a buildable starter. Open this directory in Android Studio and sync Gradle. Run `demo-app` or `starter-template`.

## Current scope

All library modules have Android build files, namespaces, manifests, resources, consumer rules, main/test/androidTest source sets, and Maven publications. Shared theme, buttons, cards, top bar, FAB, dismiss-only snackbar, arbitrary-content bottom sheet, confirmation dialog, text fields, status screens, chips, segmented controls, list rows, bottom bar, and shell are implemented. Typed navigation, a latest-pending-request coordinator, a lifecycle-aware UI handler, multi-tab bottom-bar back stacks, and validated deep links into tabs are also implemented. The demo exercises component interactions and ViewModel-driven navigation. Typed Preferences DataStore storage and an in-memory testing implementation are also available. Core config supports typed values, cached remote snapshots, and persisted local overrides. The Firebase Remote Config adapter is connected to the demo project. Core telemetry and Firebase Analytics/Crashlytics integration are implemented. Lifetime billing, a Google Play adapter, and a simulated payments demo are implemented; subscriptions and consumables remain deferred. Validated deep-link routing and cold/warm demo intent handling are implemented; notification creation remains deferred. No Firebase project or credentials are required to build. Remote publishing is configured for GitHub Packages; see PUBLISHING.md for releases and consumer authentication.

The existing `app` scaffold was moved to `demo-app`, preserving its application ID, resources, and tests. The missing launcher activity was supplied.

## Build & CI

Use the Android Studio bundled JDK (or JDK 21) and Android SDK 37 (compile/target 37, min 24). AGP provides built-in Kotlin support; do not add the legacy Kotlin Android plugin.

```sh
python3 scripts/sitr.py          # Incremental Detekt + ABI check + unit tests + release lint
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew detekt
./gradlew publishAllPublicationsToVerificationRepository
```

`publishAllPublicationsToVerificationRepository` stages libraries locally to `build/maven-repository` for standalone consumer verification (`scripts/verify-maven-consumer.sh`). `publishToMavenLocal` is also available. Branch CI (`ci.yml`), consumer Baseline Profiles (`:baseline-profile`), and Option A manual releases (`release.yml`) are documented in [docs/CI_AND_RELEASE.md](docs/CI_AND_RELEASE.md) and [PUBLISHING.md](PUBLISHING.md).

To scaffold a new standalone shell app from `starter-template`:

```sh
bash scripts/create-shell-app.sh --name "Focus Timer" --package com.stillswarm.focustimer --output ../FocusTimer --init-git
```

## Modules

- `libraries:ui`: Compose theme and shared visual components.
- `libraries:navigation`: typed destination contracts, Navigator, and the conflated Channel coordinator.
- `libraries:app-shell`: root scaffold, snackbar host, and lifecycle-aware Navigation Compose handler; depends on UI and navigation.
- `libraries:config`: configuration contracts and session policies.
- `libraries:telemetry`: vendor-independent analytics/crash contracts.
- `libraries:storage-room`: optional Room BaseDao; app-owned database and query example in demo-app.
- `libraries:storage`: typed local preferences, atomic updates, and DataStore integration.
- `libraries:billing`: lifetime purchase reconciliation and cached entitlements.
- `libraries:feedback`: in-app feedback models, diagnostics, offline queue, relay transport (see `relay/feedback-worker`).
- `libraries:growth`: SemVer update gating, Play-policy-compliant review eligibility/cooldowns, friction nudges, and store listing opener.
- `libraries:notifications`: vendor-free local notifications, channels, unified AlarmManager/WorkManager scheduler, and reboot/timezone persistence.
- `integrations:firebase-appcheck`: App Check (Play Integrity) attestation for feedback.
- `integrations:play-billing`: Google Play checkout, verification, and acknowledgement.
- `integrations:play-review`: Google Play In-App Review adapter (`PlayReviewLauncher`).
- `integrations:firebase-config`: optional adapter depending on config.
- `integrations:firebase-telemetry`: optional adapter depending on telemetry.
- `testing`: test-only utilities depending on config, telemetry, and billing.
- `build-logic`: included Gradle build supplying shared Android library and publication defaults.

Artifacts use `com.stillswarm.base:foundation-<module-name>:0.1.3`. Group and version are configurable in `gradle.properties`. Kotlin files can live under `src/main/java`; the package-info files keep empty package/source-set directories visible and versioned without fake implementations.
