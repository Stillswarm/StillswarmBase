# foundation-firebase-appcheck

Firebase App Check (Play Integrity) adapter for `:libraries:feedback`.

- `FirebaseAppCheckTokenProvider` implements `AttestationTokenProvider`; the token is sent as `X-Firebase-AppCheck`
  to the feedback relay (`relay/feedback-worker`). Failures return `null` (report stays queued/retried).
- `FirebaseAppCheckTokenProvider.installPlayIntegrity()` registers the Play Integrity provider; call it once in
  `Application.onCreate` after Firebase initialises. Use the debug provider in debug builds if desired.
- Owns no credentials: `google-services.json` stays in the consuming app. Firebase BoM stays at 34.7.0.
