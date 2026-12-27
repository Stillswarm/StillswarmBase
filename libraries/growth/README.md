# foundation-growth

Artifact: `com.stillswarm.base:foundation-growth:0.1.3`.

Vendor-free growth primitives: SemVer force/soft update gating, Play-policy-compliant In-App Review
eligibility & cooldowns, decoupled error-time feedback nudges, and Play Store listing intents.
Compose UI hosts (`GrowthHost`, `UpdateGateHost`, automatic *"Rate on Google Play"* rows in
`SettingsScreen` / `AboutScreen`) live in `:libraries:app-shell`.

## Play Policy Guardrails
- **No review gating:** Never ask opinion/pre-screening questions (such as *"Enjoying the app?"*)
  before or while calling `ReviewLauncher.launchReview`.
- **No button-triggered In-App Review:** Never call `ReviewLauncher.launchReview` from a user CTA.
  Use `StoreListingOpener` (*"Rate on Google Play"*) for explicit taps.
- **Consume before launch:** Call `ReviewSession.consumeReviewTrigger()` before launching the Play
  sheet so rotation or Play quota suppression never loops.

## Pieces
- `SemVer`: `parseStrictOrNull` (for Remote Config keys) and `parseInstalledOrNull` (accepts
  `MAJOR.MINOR[.PATCH]` and ignores `-prerelease`/`+build` suffixes; fails open on malformed strings).
- `UpdateConfigKeys` (`min_supported_version`, `recommended_version`) + `UpdateGateSession`:
  Force updates always override soft updates. Soft updates snooze for 7 days by default, or reset
  immediately when Remote Config bumps `recommended_version`.
- `ReviewConfigKeys` + `ReviewSession`: evaluates positive action count (default 5), distinct UTC
  active days (default 3), cooldown (default 90 days), rolling yearly cap (default 3), and friction /
  feedback suppression window (default 14 days).
- `ReviewLauncher`: implemented by `PlayReviewLauncher` in `:integrations:play-review`.
- `PlayStoreListingOpener`: tries `market://details?id=<pkg>` (Play Store app), generic `market://`,
  then the HTTPS Play Store web page, failing safely with `false`.
- Test doubles: `FakeReviewLauncher` and `FakeStoreListingOpener` in `:testing`.
