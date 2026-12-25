# foundation-play-review

Artifact: `com.stillswarm.base:foundation-play-review:0.1.3`.

Thin Google Play In-App Review adapter (`com.google.android.play:review:2.0.2`) implementing
`ReviewLauncher` from `:libraries:growth`.

## Behaviour
- Uses `ReviewManagerFactory.create(context.applicationContext)` and never retains the `Activity`.
- Requests a fresh `ReviewInfo` token right at launch time and checks `!isFinishing && !isDestroyed`.
- Swallows Play Store unavailability and API errors silently, returning `ReviewLaunchOutcome.Unavailable`
  as required by Google Play In-App Review guidelines.
- Never wire `PlayReviewLauncher` to a user-tapped button; use `PlayStoreListingOpener` for explicit
  *"Rate on Google Play"* actions.
