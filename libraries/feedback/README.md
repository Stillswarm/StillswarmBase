# foundation-feedback

Vendor-free in-app feedback: models, diagnostics, offline retry queue and relay transport. UI is in `:libraries:app-shell`
(`FeedbackHost`, `FeedbackBottomSheet`, auto "Send feedback" row in `SettingsScreen`/`AboutScreen`).

## Pieces
- `FeedbackDraft` (category bug/feature/ux, message 10–2000 chars, contact ≤120) → `FeedbackPayload` (schemaVersion 1).
  Public models do not expose `kotlinx.serialization` types in the module ABI.
- `FeedbackDiagnosticsCollector`: app id/version, SDK, coarse physical-RAM device tier (`<3 GiB` low, `3–6 GiB` mid, `>=6 GiB` high),
  ID-scrubbed route, config flags, entitlement text, and breadcrumbs from `BreadcrumbProvider` (e.g. `BufferedTelemetry`).
  All providers are app-supplied; never add PII or purchase tokens.
- `FeedbackSession(storage, transport, diagnostics)`: `submit(draft)` → `Sent | QueuedOffline | InvalidDraft | Rejected`;
  `flushPending()` retries the DataStore-backed queue (max 10, drop oldest). `5xx`/`408`/`429`/IO errors and temporarily
  unavailable attestation tokens are transient; other `4xx` responses are permanent.
- `HttpUrlConnectionFeedbackTransport(relayBaseUrl, attestation, clientIdProvider)` POSTs to `<base>/v1/feedback` (HTTPS only,
  cleartext allowed for `localhost`) with `Idempotency-Key`, optional `X-Firebase-AppCheck`, and optional `X-Feedback-Client-Id`
  (`preferenceFeedbackClientIdProvider(storage, namespace)`). Attestation comes from `:integrations:firebase-appcheck`.
- Test double: `FakeFeedbackTransport` in `:testing`. This module's own tests use a local map store (`:testing` depends on it).

## Rules
No GitHub token or secret in the app. The relay (`relay/feedback-worker`) owns issue creation. Wire contract: see its README.

## Bug screenshots

The existing `submit(draft)` and v1 text queue are unchanged. For an optional bug image, use `submitReport(draft, requestScreenshot = true)`. The receipt tells you whether text was sent, queued or rejected. After text is sent, dismiss the form and call `attach` once from the host scope. Stored, omitted and unconfirmed outcomes describe only the image. A timeout or missing grant never retries the text. Offline retries keep the original report ID and never persist images, URIs or grants.

Use `DisabledFeedbackTransport` when the integration is intentionally unavailable. It cannot acknowledge or remove queued text. The shared host hides entry points. For the protocol and retention policy see the [Worker guide](../../relay/feedback-worker/README.md).
