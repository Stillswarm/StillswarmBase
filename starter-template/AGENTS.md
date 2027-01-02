# Stillswarm Starter — Agent Guide

This Android shell app consumes published `com.stillswarm.base:foundation-*` artifacts from GitHub Packages (version pinned in `gradle.properties` as `foundationVersion`).

---

## 1. Architecture

- **`StarterApplication` + `di/AppContainer.kt`:** Process-scoped manual DI container wiring:
  - **Storage:** `defaultPreferenceStore` (`stillswarm_preferences`, backed up) for user preferences; dedicated `stillswarm_entitlements` (backup-excluded) for cached Play Billing entitlements; dedicated `stillswarm_feedback` (backup-excluded) for the offline feedback queue and client ID; dedicated `stillswarm_growth` (backup-excluded) for update snooze and in-app review counters.
  - **Preferences:** `data/AppPreferencesRepository.kt` (theme mode, opt-in analytics, opt-in crash reporting).
  - **Config:** `config/AppConfigKeys.kt` + `ConfigSession` (`FirebaseRemoteConfigSource`, `5_000ms` cold-start timeout).
  - **Telemetry:** `telemetry/AppTelemetry.kt` (`FirebaseTelemetry` wrapped in `BufferedTelemetry`; collection defaults to `false` until user opts in via Settings).
  - **Billing:** Optional `PlayBilling` + `LocalSignatureVerifier` + `PreferenceEntitlementCache` (active when `billing.productId` and `billing.publicKey` are set in `local.properties` or CI env vars).
  - **Feedback:** `FeedbackSession` + `HttpUrlConnectionFeedbackTransport` + `FirebaseAppCheckTokenProvider` (active when `feedback.relayUrl` is set).
  - **Growth:** `UpdateGateSession` + `ReviewSession` + `PlayReviewLauncher` + `PlayStoreListingOpener` wired to `GrowthHost` for Force/Soft updates, Play In-App Review, and friction feedback nudges.
- **Navigation:** Typed `@kotlinx.serialization.Serializable` `Destination` objects and `ValidatingDeepLinkResolver` in `navigation/AppDestinations.kt`. ViewModels depend on `Navigator`, never `NavController` or `Activity`.
- **UI:** `ui/StarterAppRoot.kt` applies `StillswarmTheme`, wraps `NavHost` in `FeedbackHost` and `GrowthHost`, and wires `NavigationHandler` to report sanitized routes to telemetry and feedback diagnostics.

---

## 2. Mandatory Coding & UI Conventions

- **Implementation plans (human-first):** Structure plans for a human reader first — lead with the **Big Picture** (user/app flow in plain English), **Architecture & Module Hierarchy** (diagram + ownership table), and **Key Decisions & Runtime Behaviours** (defaults, edge cases, failure modes), followed by a concise deliverables checklist without dumping code-level method signatures.
- **Named arguments:** For Kotlin calls/constructors with **more than two parameters**, name every supplied argument (`parameterName = value`) on its own line, including `modifier`. Pass composable content lambdas as a **trailing** argument whenever the content lambda is the callee's last parameter (keep a named lambda only when it is not last or when passing an existing function value).
- **Dimensions & theming:** Use `Dimens` tokens (`com.stillswarm.base.ui.Dimens`) instead of raw `.dp` literals. Keep dynamic wallpaper colours disabled. Wrap shared system pages (`SettingsScreen`, `AboutScreen`, `PremiumScreen`) in `StillswarmBaseTheme`.
- **Icons:** Do not invent fallback icons for `null` icon slots; omit the slot.
- **Built-in Kotlin (AGP 9.4.1):** Do **NOT** apply `org.jetbrains.kotlin.android` / `kotlin("android")`. Keep `firebase-bom` aligned with Kotlin (`2.2.10` / BoM `34.7.0`).
- **Secrets:** Never commit `google-services.json`, `local.properties`, keystores, PATs, or service-account keys. Never embed GitHub tokens in app code.

---

## 3. Common Tasks

- **Add a screen:** Add a `@Serializable data object/class : Destination` to `navigation/AppDestinations.kt`, register `composable<...>` in `ui/StarterAppRoot.kt`, and expose navigation via `Navigator` in the caller ViewModel.
- **Add a remote config flag:** Define a `ConfigKey` in `config/AppConfigKeys.kt` and add it to `AppConfigKeys.all`.
- **Enable live Play Billing:** Set `billing.productId` and `billing.publicKey` (Base64 Play licensing public key, not a secret) in `local.properties` or CI env vars (`BILLING_PRODUCT_ID`, `BILLING_PUBLIC_KEY`).
- **Enable live Feedback relay:** Set `feedback.relayUrl` in `local.properties` (or `FEEDBACK_RELAY_URL` in CI) and register this app's `applicationId` → repo in the relay's `APP_REGISTRY_JSON`.
- **Triage user feedback:** Follow `.agents/skills/triage-feedback/SKILL.md`.

---

## 4. Verification & Releases

Run locally before pushing a `feature/*` branch:

```sh
./gradlew detekt testDebugUnitTest lintRelease assembleDebug assembleRelease
```

Releases use **Option A (Manual Trigger)** via `.github/workflows/release.yml`:
1. Trigger `mode = prepare-pr` with `version = x.y.z` (bumps `app/version.properties` and `app/src/main/play/screenshots-review.json`).
2. Merge the release PR once `CI` is green.
3. Configure `FIREBASE_GOOGLE_SERVICES_JSON`, `BILLING_PRODUCT_ID`, `BILLING_PUBLIC_KEY` and `FEEDBACK_RELAY_URL` for publication.
4. Trigger `mode = publish` on the default branch (verifies SemVer tag + screenshots, builds signed R8 AAB `< 15 MiB`, uploads to Play Closed Testing, and tags `v<versionName>`).
