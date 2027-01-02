# StillswarmBase plan for bug reports and shared shell fixes

Implemented locally in StillswarmBase. The Android client and relay use separate requests for text and images. Screenshots stay disabled on the relay until staging verification, storage setup and explicit enablement. No release version has changed.

## Big picture

**Send the report first. A screenshot is optional.** Someone reporting a bug can pick one existing screenshot, check the preview, remove it and tap Send once. The report reaches support even when image processing, storage or upload fails. No second tap, second issue or later background photo upload.

- Keep **Add screenshot** under **Bug** only. Use the system photo picker. Never capture the screen automatically or request broad media access. Keep **Idea** and **Usability** text-only.
- Remove the long diagnostics paragraph. Put the details behind **What's included?** and show **Check for personal details before sending** beside an actual preview. Keep the existing diagnostics contract.
- Let the user continue once text is accepted. Do not hold the sheet open while uploading. Give one final, accurate status. If the user leaves the app, losing the optional image is acceptable.
- Deliver this through Base so Cutoff and subsequent shells share the same behavior. Keep app-specific tracking, currencies, premium copy and business rules in each shell.

## Architecture and module hierarchy

```text
Cutoff / generated shell
  └─ foundation-app-shell       Feedback sheet, picker, preview and status
       └─ foundation-feedback   Report ID, text queue and optional image delivery
            ├─ AttestationTokenProvider ← foundation-firebase-appcheck
            └─ feedback-worker
                 ├─ POST /v1/feedback             → GitHub issue → acknowledgement
                 └─ optional authenticated JPEG   → Images → private R2
```

| Owner | Responsibility |
| --- | --- |
| [app-shell](../libraries/app-shell) | Reuse the draft picker and preview. Handle disclosure, category changes, accessibility, progress and result messages. |
| [feedback](../libraries/feedback) | Preserve the existing text transport, public submit API and queued JSON. Add optional upload support behind a capability. Keep image bytes, URI and upload authorization in memory only. |
| [firebase-appcheck](../integrations/firebase-appcheck) | Supply attestation through the existing interface. Keep Firebase out of the foundation libraries. |
| [feedback-worker](../relay/feedback-worker) | Authorize both requests, create the issue once, enforce quotas, validate and re-encode images, and control private storage. |
| [testing](../testing) and [demo-app](../demo-app) | Provide deterministic fakes, preview states and a working reference consumer with failures that can be simulated locally. |
| [starter-template](../starter-template) and Cutoff | Provide the actual relay URL and environment-specific App Check setup. Update the generator for future apps and integrate the published artifacts separately in existing apps. |

## Key decisions and runtime behaviours

### 1. Keep the text path independent

The logical report owns its ID. Freeze the validated draft, diagnostics and ID once at Send, prevent double taps, and preserve that ID across text retries. A corrected or new report gets a new ID. Keep the report's identity independent of picker state.

1. **Discover support.** Check capability when Bug is selected. A slow, disabled, old or unavailable relay must never block the text form. Version the new capability so a client cannot mistake the draft's combined endpoint for the new image-only endpoint.
2. **Submit text.** Use the existing JSON endpoint and normal auth, validation, rate limits and retry rules. Signal screenshot intent separately from the v1 body, for example with an optional header. The issue must be created even when image storage, quota checks or authorization issuance are unavailable.
3. **Authorize one optional upload.** Only after a newly created, attested bug report, the Worker may return a short-lived upload authorization in the acknowledgement. Bind it to the verified app, installation, report, issue, expiry and one server-chosen random object key. Use a standard signed-token library and a Worker-only secret. Missing configuration disables images. Never log or persist the authorization on Android. A duplicate acknowledgement confirms text delivery without granting another upload.
4. **Send the image once.** Outside the text queue lock, use a session-owned coroutine with a short total timeout, set to 10 seconds. Require valid App Check and the scoped authorization. The upload endpoint can store an image only. It cannot create or modify a GitHub issue. A timeout, interruption or failure ends the image attempt. Release the preview and bytes promptly.
5. **Find screenshots privately.** Use a private object prefix derived from the verified repository and issue number, with a random suffix. Provide reviewers a documented lookup by repository and issue number. No read endpoint, GitHub comment, public URL or expiring access token in an issue. Only report an attachment as present after storage confirms success.

This adds one request when a screenshot is selected. It avoids resending the bug report after an ambiguous upload timeout. Preserve the relay's existing duplicate checks for text. Its current KV deduplication is best effort under concurrent requests, so test lost acknowledgements and avoid claiming exactly-once delivery.

### 2. Tell the user what happened

| Situation | Result and user-facing copy |
| --- | --- |
| No screenshot requested | Existing text submission. **Report sent.** |
| Picker cancelled or image unreadable | Keep the draft editable. For an invalid selection, explain the problem and leave Send available for text. |
| Text accepted and image stored | **Report sent with screenshot.** |
| Text accepted but image unavailable, rejected, over quota or storage failed | **Report sent without the screenshot.** Close normally. No manual retry or second report. |
| Text accepted but image acknowledgement lost | **Report sent. Screenshot upload couldn’t be confirmed.** Never retry the image automatically. |
| Text temporarily undeliverable, including offline or a missing temporary attestation token | Queue only the text and usual diagnostics under the same ID. **Report saved. We’ll send it without the screenshot when you’re back online.** Retry on resume. If no image was selected, omit the reference to a screenshot. Only promise this after the queue write succeeds. |
| Text invalid, permanently rejected or unable to save | Preserve the draft, explain the failure and allow correction or retry. Do not upload anything or claim success. Never bypass authentication, report limits or the global kill switch. |
| Relay URL missing | Hide the entry point in intentionally unconfigured builds. Fail release validation for shells that enable feedback but lack a valid HTTPS relay. Never discard pending reports through a fake success. |

Remove the draft's retry-or-remove error. Keep the result of text delivery independent from the attachment result. If the user changes category, removes the preview or cancels before Send, clear the image and ignore late picker results. Do not retain screenshots in saved state, analytics, breadcrumbs, crash reports, backups or the offline queue. After process death, retry only already queued text.

### 3. Guardrails and operating costs

- Keep the draft limits of one PNG, JPEG or WebP input up to 12 MiB. Bound the decode and downsample off the main thread. Re-encode to one JPEG up to 1 MiB and 2,048 pixels per side. Keep the 32 KiB text limit separate. No video.
- Retain IP, installation, app and global limits. Check App Check, upload scope, expiry, replay and actual streamed size before expensive processing. Require a bug report and enforce a conditional create for the authorized object. Count image attempts separately so they do not consume a second GitHub issue allowance. Never trust a client-supplied issue number, filename or storage path.
- Verify decoded format and dimensions on the Worker and store only a fresh metadata-stripped JPEG. Test malformed, oversized, animated and disguised inputs. Reject images independently from the text route.
- Start with the draft's shared 100 image-processing attempts per UTC day. This is a best-effort KV quota. At the target limit, 100 successful 1 MiB images daily for 30 days would occupy about 2.93 GiB before expiry lag. Track attempts, successful writes and fallback rates. Set alerts and disable images independently if needed.
- Keep R2 private with reviewer-only access. Verify 30-day expiry and deletion on request before enabling uploads. Never log report contents, image bytes, client IDs, tokens or storage keys. Treat everything inside a submitted screenshot as untrusted user content.

### 4. Other shared work to plan separately

| Priority | Work | Acceptance |
| --- | --- | --- |
| P0 for publishing | Port the Cutoff release checks into the generated shell workflows and scripts. Parameterize the app ID and default branch. Require live Firebase configuration and nonblank billing values when those integrations are enabled. Require a relay URL for feedback-enabled releases. | Generated projects reject placeholders before building, verify the actual release bundle, and use consistent configuration at upload. Ordinary test builds can use fixtures. Wire the Play publishing tasks currently absent in Cutoff and verify task registration in a generated project. Test a dry run without uploading to Play. |
| P1 for analytics | Add reusable, explicit impression and click helpers in app-shell over the existing telemetry interface. Keep screen tracking in navigation. Start with sheets and shared actions. Use stable action IDs and allowlisted outcomes only. | One impression per visible presentation, one click per accepted action, no duplicates on recomposition, no typed content or payment data. Respect the app's analytics switch and independent crash switch. Delivery must work with telemetry off. |
| P1 for shared UI | Evaluate moving the resolved-theme system bar handling, full-row picker action and accessible time input toggle into shared UI. Keep Cutoff's domain-specific labels and options local. | Demo and a consumer pass light/dark, keyboard, touch and accessibility tests. Migrate Cutoff only once Base provides equivalent behavior. |

These are independent changes. Resolve the missing-relay behavior in both the starter and Cutoff before rollout. The screenshot rollout does not need to wait for the analytics helpers or UI migration. Updating the template will not retrofit existing shell repositories.

## Deliverables checklist

- [x] **Worker implementation.** Accept text independently, authorize a single private attachment, and support disabling images separately. Type checking and 21 local Worker tests passed using test doubles for external services.
- [x] **Feedback and testing libraries.** Keep text, the submission ID and the offline queue independent of images. Test the timeout, offline replay, rejection, disabled relay and queue write failures.
- [x] **App shell, UI and demo.** Build the picker, disclosure, removal, result messages, shell analytics helpers and shared picker controls. Build and verify the demo and starter APKs. In demo Settings, enable **Simulate screenshot failure**, open **Send feedback**, select **Bug**, add an image and send. This local demo simulates delivery without contacting GitHub.
- [x] **Starter and release tooling.** Hide unconfigured feedback, separate debug and release App Check setup, validate release configuration and dry-run Play tasks in a generated app. Apply equivalent release checks and missing-relay handling to Cutoff on its pinned version.
- [ ] **Device verification.** Run the compiled Android instrumentation tests. Check rotation, picker cancellation, large fonts, TalkBack, both system bar themes, keyboard mode and a slow connection.
- [ ] **Staging.** Deploy with images off. Configure private storage, 30-day retention, Images, upload signing and quotas. Use a staging build and a test repository. Force an image failure and confirm one text issue and no image. Verify reviewer lookup, metadata removal, private access and expiry on successful uploads.
- [ ] **Rollout.** Publish Base through its release process and update Cutoff separately. Replace the temporary host wrapper and migrate the matching UI helpers. Provide the shared analytics instance. Confirm text delivery before enabling screenshots. Turn off images to roll back while leaving text available.
