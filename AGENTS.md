# StillswarmBase — Agent Guide

## 1. Repository Purpose

`StillswarmBase` is the reusable Android foundation library monorepo for Stillswarm's Play Store shell apps.
- Published modules release together to GitHub Packages as `com.stillswarm.base:foundation-<module>:<foundationVersion>` (configured in `gradle.properties`).
- Downstream shell apps consume these published Maven artifacts so every app shares consistent UI, navigation, storage, remote config, telemetry, billing, feedback, and testability.
- Keep core foundation code app-agnostic: app branding, copy, routes, product IDs, and project credentials belong in downstream apps, never hardcoded in foundation libraries.

---

## 2. Mandatory Coding & UI Conventions

### Implementation plan style (human-first)
When proposing or writing implementation plans, optimize for a human reviewer first rather than low-level code specifications:
1. **Big Picture:** What problem is being solved and how the end-to-end user/app flow works in plain English.
2. **Architecture & Module Hierarchy:** How responsibilities split across `libraries/*`, `integrations/*`, `app-shell`, `testing`, and apps (with a simple diagram + responsibility table).
3. **Key Decisions & Runtime Behaviours:** Important trade-offs, edge-case behaviours, defaults, failure modes, and policy constraints.
4. **Concise Deliverables Checklist:** Brief, high-level list of module deliverables and verification steps — avoid dumping full Kotlin function signatures, parameter lists, or line-by-line code details into the plan.

### Kotlin call-site conventions
For Kotlin functions/constructors with **more than two parameters**, name **every** supplied argument (`parameterName = value`), including `modifier`, and place each argument on its own line. Apply this to production code, demo code, and tests. Java methods and varargs that Kotlin cannot call with named arguments retain positional syntax. This rule does not apply to side-effect helpers: `LaunchedEffect`, `DisposableEffect`, `SideEffect`, `remember`, and `rememberSaveable` keep their keys on one line without named `key1 =`-style arguments and pass their block as a trailing lambda. When invoking composables, prefer passing the content lambda as a **trailing** argument instead of a named `content =` argument whenever the content lambda is the callee's last parameter; keep a named lambda only when it is not last (e.g. `label = { ... }` on Material chips or `icon = { ... }` on `NavigationBarItem`) or when passing an existing function value (`content = content`).

Example:
```kotlin
AppTopBar(
    title = stringResource(R.string.settings_title),
    modifier = Modifier.fillMaxWidth(),
    navigationIcon = AppBarIcon(
        contentDescription = stringResource(R.string.back),
        onClick = onBack,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
            )
        },
    ),
)
```

### Dimensions, icons, and theming
- Use resource-backed `Dimens` tokens (`com.stillswarm.base.ui.Dimens`) instead of raw `.dp` literals. The spacing scale is:
  `xxsmall = 4dp`, `xsmall = 8dp`, `small = 12dp`, `medium = 16dp`, `large = 20dp`, `xlarge = 24dp`, `xxlarge = 28dp`.
- Add purpose-named Android dimension resources (`res/values/dimens.xml`) for component measurements outside the spacing scale (touch targets, strokes, widths, icon sizes).
- Do **not** invent a fallback icon when an optional icon slot is `null`; omit the slot completely.
- Use Material icons (`Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`) in app modules; keep `libraries:ui` on `material-icons-core` rather than pulling `material-icons-extended` into foundation modules.
- Keep dynamic wallpaper colours **disabled**. Shared system pages (`SettingsScreen`, `AboutScreen`, future `FeedbackScreen` / `PaywallScreen`) wrap content in `StillswarmBaseTheme` so light/dark mode is respected while neutral base colours are preserved.

---

## 3. Architecture & Module Boundaries

Read a module's `<module>/README.md` before modifying it. Respect strict dependency layering:

1. **`libraries/*` (Vendor-independent foundation — published)**
   Must **never** depend on Firebase, Google Play Billing, AdMob, or network/vendor SDKs.
   - `:libraries:ui` (`foundation-ui`, `com.stillswarm.base.ui`) — `StillswarmTheme`, colours, offline Manrope/Inter typography, `Dimens`, and shared Compose components (`SuperButton`, `InlineButton`, `AppCard`/`VLCard`/`HLCard`, `AppTopBar`, `AppFab`, `AppSnackbar`, `AppBottomSheet`, `AppDialog`).
   - `:libraries:navigation` (`foundation-navigation`, `com.stillswarm.base.navigation`) — `Destination` marker, `Navigator` interface for ViewModels, `NavigationCoordinator` (Activity-scoped conflated channel), `ValidatingDeepLinkResolver`, and `DeepLinkHandler`. ViewModels depend on `Navigator`, never `NavController` or `Activity`.
   - `:libraries:app-shell` (`foundation-app-shell`, `com.stillswarm.base.shell`) — `StillswarmAppShell` scaffold, lifecycle-aware `NavigationHandler` (collects only while `RESUMED`), and shared pages (`SettingsScreen`, `AboutScreen`).
   - `:libraries:storage` (`foundation-storage`, `com.stillswarm.base.storage`) — Typed Preferences DataStore (`PreferenceKey`, `PreferenceStore`, `DataStorePreferenceStore`) with atomic `update`/`edit`. Never use legacy `SharedPreferences`.
   - `:libraries:storage-room` (`foundation-storage-room`, `com.stillswarm.base.storage.room`) — Optional generic `BaseDao<T>` (`insert`, `update`, `delete`, `upsert` + transactional batch methods). Apps own `@Entity`, `@Database`, queries, and migrations.
   - `:libraries:config` (`foundation-config`, `com.stillswarm.base.config`) — Typed `ConfigKey`, `ConfigSession` (`LocalOverride > RemoteSnapshot > Default`), validation, cold-start fetch timeout, and DataStore snapshot caching.
   - `:libraries:telemetry` (`foundation-telemetry`, `com.stillswarm.base.telemetry`) — Vendor-free `Analytics` and `CrashReporter` contracts with independent collection switches. Never auto-log PII, tokens, or raw deep-link query values.
   - `:libraries:billing` (`foundation-billing`, `com.stillswarm.base.billing`) — Store-independent `Billing`, `BillingSession`, `BillingBackend`, `PurchaseVerifier`, and `PreferenceEntitlementCache`.
   - `:libraries:feedback` (`foundation-feedback`, `com.stillswarm.base.feedback`) — `FeedbackSession` (offline queue), `FeedbackDiagnosticsCollector`, `FeedbackTransport`/`HttpUrlConnectionFeedbackTransport`, `AttestationTokenProvider`. UI lives in `:libraries:app-shell` (`FeedbackHost`, auto "Send feedback" row in Settings/About). Never embed a GitHub token; reports go to `relay/feedback-worker` (Cloudflare Worker, wire contract in its README).
   - `:libraries:growth` (`foundation-growth`, `com.stillswarm.base.growth`) — `SemVer`, `UpdateConfigKeys`/`UpdateGateSession`, `ReviewConfigKeys`/`ReviewSession`, `ReviewLauncher`, and `PlayStoreListingOpener`. UI lives in `:libraries:app-shell` (`GrowthHost`, `UpdateGateHost`, auto "Rate on Google Play" row in Settings/About).

2. **`integrations/*` (Vendor SDK adapters — published)**
   Implement contracts from `libraries/*`. Own zero app credentials (`google-services.json` and Play keys stay in the consuming app).
   - `:integrations:firebase-config` (`foundation-firebase-config`) — `FirebaseRemoteConfigSource`.
   - `:integrations:firebase-telemetry` (`foundation-firebase-telemetry`) — `FirebaseTelemetry` (Analytics + Crashlytics; collection defaults to `false` until app opts in).
   - `:integrations:firebase-appcheck` (`foundation-firebase-appcheck`) — `FirebaseAppCheckTokenProvider` (Play Integrity).
   - `:integrations:play-billing` (`foundation-play-billing`) — `PlayBilling` (Play Billing 8.3.0) and `LocalSignatureVerifier`.
   - `:integrations:play-review` (`foundation-play-review`) — `PlayReviewLauncher` (Play In-App Review 2.0.2).

3. **`testing` (`foundation-testing`, `com.stillswarm.base.testing` — published)**
   Deterministic in-memory fakes for consumer `testImplementation`: `InMemoryPreferenceStore`, `FakeRemoteConfigSource`, `RecordingTelemetry`, `FakeBilling`, `FakeFeedbackTransport`, `FakeReviewLauncher`, `FakeStoreListingOpener`. Never wire fakes into production feature gates.

4. **Apps & Build Logic (not published)**
   - `:demo-app` — Interactive gallery + device test host exercising every module.
   - `:starter-template` — Full production reference shell app consuming published `com.stillswarm.base:foundation-*` Maven coordinates (locally substituted to workspace modules inside this monorepo via root `build.gradle.kts`), paired with `scripts/create-shell-app.sh` to scaffold standalone shell-app repositories.
   - `build-logic` — Included build defining `id("stillswarm.android.library")` (`compileSdk = 37`, `minSdk = 24`, Java 11, sources JAR, Maven publication).

---

## 4. Toolchain Rules & Common Pitfalls

- **Built-in Kotlin in AGP 9.4.1:** Do **NOT** apply `org.jetbrains.kotlin.android` / `kotlin("android")` in any `build.gradle.kts`. Apply `alias(libs.plugins.android.library)` (or `android.application`) plus `alias(libs.plugins.kotlin.compose)` when Compose is used.
- **Dependency catalog:** Manage all versions centrally in `gradle/libs.versions.toml`. Do not bump `firebase-bom` (`34.7.0`) to a version compiled with newer Kotlin metadata without upgrading Kotlin (`2.2.10`).
- **`starter-template` keeps pure Maven coordinates:** Its `build.gradle.kts` must stay on published `com.stillswarm.base:foundation-*` coordinates because it copies verbatim into generated shell apps. The root `build.gradle.kts` substitutes those coordinates with workspace modules at configuration time — do not replace them with `project(...)` dependencies.
- **Layering enforced by Detekt:** Core `:libraries:*` modules auto-apply `config/detekt/detekt-libraries.yml`, which fails the build on imports of `com.google.firebase.*`, `com.android.billingclient.*`, `com.google.android.gms.*`, or `android.content.SharedPreferences`.
- **Secrets & credentials:** Never commit `google-services.json`, `local.properties`, keystores, PATs, or service-account keys. Never embed GitHub tokens or backend secrets inside Android client code (route sensitive integrations such as feedback-to-GitHub-Issue creation through a server/serverless relay).
- **`demo-app` without `google-services.json`:** `demo-app` applies `com.google.gms.google-services`, and `**/google-services.json` is gitignored. When no local `demo-app/google-services.json` exists, `demo-app/build.gradle.kts` automatically copies the non-secret placeholder `demo-app/google-services.ci.json` so unit tests, lint, Detekt, and SITR work out of the box without real Firebase credentials.
- **`demo-app` BuildConfig comes from `local.properties`:** `billing.productId`, `billing.publicKey`, and `feedback.relayUrl` are read from `local.properties` into BuildConfig fields; missing values are empty strings, invalid characters fail configuration.
- **Room is app-owned:** Foundation only provides generic `BaseDao<T>`. `@Entity`/`@Database`, queries, and migrations live in apps; Room schemas are tracked under `demo-app/schemas`.
- **`scripts/*.py` have paired unit tests:** CI runs `python3 -m unittest discover -s scripts -p 'test_*.py'`. When changing a script (e.g. `sitr.py`, `create-shell-app.sh` helpers), update its `test_*.py`.

---

## 5. Workflow, Build, CI & Verification Commands

Branching & releases (Option A — manual trigger, see [docs/CI_AND_RELEASE.md](docs/CI_AND_RELEASE.md)):
- Always branch off `master` as `feature/*`, `fix/*`, or `chore/*`; never push directly to `master` (PRs require 1 approving review; admin bypass exists for the solo owner).
- Do **not** bump `foundationVersion` (or shell-app `versionName`) on regular feature/bugfix PRs — versions are bumped only when cutting a release via `.github/workflows/release.yml` (`mode=prepare-pr` opens a release PR; merge it; then `mode=publish` publishes and tags).

Every push/PR runs `.github/workflows/ci.yml`: gitleaks secret scan, `scripts/*.py` unit tests, and SITR.

See [docs/CI_AND_RELEASE.md](docs/CI_AND_RELEASE.md) for the full CI/CD, SITR, Baseline Profile, and Option A release guide.

Run the **Stillswarm Incremental Test Runner (SITR)** locally before pushing a `feature/*` branch (runs `detekt`, `apiCheck`, `testDebugUnitTest`, and `lintRelease` on impacted modules, and propagates across ABI boundaries):

```sh
python3 scripts/sitr.py
```

Useful flags: `--dry-run` (preview plan), `--all` (force full verification), `--base <ref>` (diff base; default `origin/master`). SITR classifies `git diff origin/master...HEAD`: docs-only diffs run zero tasks, ABI-touching module changes also test all transitive downstream consumers, and global build changes (`gradle/**`, `build-logic/**`, `config/detekt/**`, root/`settings.gradle.kts`, `gradle.properties`) run everything.

If you intentionally change a `public` or `protected` API in any published module, regenerate and commit its `.api` snapshot:

```sh
./gradlew :<group>:<module>:apiDump
```

Full-repo verification across all 14 published modules plus `starter-template` (works without `google-services.json` or emulator — SITR runs `detekt`, `apiCheck`, `testDebugUnitTest`, `lintRelease` on every library and `assembleDebug` + tests on apps):

```sh
python3 scripts/sitr.py --all
```

Verify Maven publication and standalone external consumer resolution whenever dependencies, public APIs, or modules change:

```sh
./gradlew publishAllPublicationsToVerificationRepository --no-configuration-cache
FOUNDATION_MAVEN_URL="file://$PWD/build/maven-repository" \
  bash scripts/verify-maven-consumer.sh "$(sed -n 's/^foundationVersion=//p' gradle.properties)"
```

If `demo-app/google-services.json` is provisioned locally (or copied from `demo-app/google-services.ci.json` in CI), also verify `:demo-app:assembleDebug` and `:demo-app:testDebugUnitTest`.

---

### Feedback pipeline & triage
- Relay: `relay/feedback-worker/` (verify with `npm --prefix relay/feedback-worker test` and `run typecheck`). No webhooks: the relay creates GitHub Issues; agents pull them on demand.
- To process user feedback, follow `.agents/skills/triage-feedback/SKILL.md` (per-issue Approve → PR with `Closes #N`, Deny → close as "not planned", Skip).
- Spec/plan: see `docs/` and the module READMEs of `libraries/feedback`, `integrations/firebase-appcheck`, `relay/feedback-worker`.

## 6. Checklist for Adding a New Published Module

1. Create `<group>/<name>/build.gradle.kts` applying `alias(libs.plugins.android.library)` and `id("stillswarm.android.library")` (produces artifact `foundation-<name>`).
2. Set a unique `android { namespace = "com.stillswarm.base...." }`, add `consumer-rules.pro` and `src/main/AndroidManifest.xml`, and write `<group>/<name>/README.md`.
3. Include the module in `settings.gradle.kts`.
4. Add a fake/test double in `:testing` if the module introduces external I/O or stateful services, plus unit tests in `src/test`.
5. Run `./gradlew :<group>:<name>:apiDump` to commit its initial `api/<name>.api` baseline.
6. Register the module in **both** `.github/workflows/release.yml` (`modules=(...)`) and `scripts/verify-maven-consumer.sh` (dependencies list + `Smoke.java` class check), and update `README.md` and `PUBLISHING.md`.
7. Do **not** bump `foundationVersion` or push a `v*` release tag unless explicitly cutting an Option A release (see [docs/CI_AND_RELEASE.md](docs/CI_AND_RELEASE.md) and `PUBLISHING.md`).

---

## 7. Current Roadmap Direction

Foundation `v0.1.3` covers theme/core UI, single-stack navigation + validated deep links, preferences + Room `BaseDao`, remote config, telemetry, one-time lifetime Play Billing, the in-app feedback pipeline, and CI/CD + Option A releases. `feature/production-starter-template-generator` (unmerged) carries the production `starter-template` + `scripts/create-shell-app.sh`.

Upcoming work (P1): multi-tab `bottomBar` + multi-back-stack navigation; missing UI primitives (`AppTextField`, empty/loading/error states, chips, list rows); subscription billing + reusable config-driven Paywall UI; optional Ads + UMP privacy consent module.

Later (P2/P3): smart rating prompt + `min_supported_version` update gate; reusable onboarding/consent flow; Play Store CD template; local/scheduled notifications; SAF offline backup/export/import.
