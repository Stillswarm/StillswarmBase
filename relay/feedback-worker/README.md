# Stillswarm Feedback Relay (Cloudflare Worker)

Receives attested in-app feedback (`POST /v1/feedback`, schemaVersion 1) from Stillswarm shell apps and opens
structured GitHub Issues (labels `user-feedback`, `needs-triage`, `bug|enhancement|ux`). Uses `jose` for scoped screenshot grants. No other runtime
dependencies (WebCrypto only). `GET /healthz` returns `200`.

## Security & Pipeline Order (Cheap Checks First)

1. **Kill switch:** `FEEDBACK_DISABLED="true"` immediately rejects all `POST`s with `503` + `Retry-After: 3600` (clients queue offline).
2. **Body size cap:** `<= 32 KiB` (`413 payload_too_large`).
3. **Pre-auth client limits:** hashed IP (`15/h`, `60/day`, CGNAT-tolerant) + optional hashed `X-Feedback-Client-Id` (`5/h`, `15/day`) (`429 rate_limited`).
4. **Firebase App Check RS256 JWT (`X-Firebase-AppCheck`):** verified against Google's cached JWKS (`iss`, `aud`, `sub`, `exp`, `iat`). The target GitHub repository is chosen **strictly from the verified JWT `sub` (`firebaseAppId`)** in `APP_REGISTRY_JSON`, never from the untrusted request body (`401`).
5. **Schema validation & cross-check:** validates JSON bounds and confirms `diagnostics.applicationId` matches the allowlist entry (`400 / 422`).
6. **Idempotency dedupe:** `idem:<firebaseAppId>:<idempotencyKey>` (7-day TTL) returns `200 {status:"duplicate",issueNumber}` without burning per-app or GitHub quotas.
7. **Post-auth & GitHub secondary-rate-limit caps:** per-app (`60/h`, `250/day`) and global GitHub App quota (`30/min`, `300/h` across all apps, staying well below GitHub's `80/min` & `500/h` content-creation limits).
8. **Issue creation:** renders user `message` (and `contact` only when `privateRepo: true`) inside `~~~text` fenced code blocks so `@mentions`, external image links, and HTML comments (`-->`) remain completely inert. New issues receive `needs-triage` (never `agent-ready` automatically).

## Setup

1. **GitHub App**: create "Stillswarm Feedback" with **only** `Issues: Read & write` (webhooks disabled); install it on target app repos. Note the App ID and Installation ID, generate a private key, and convert it to PKCS#8:
   `openssl pkcs8 -topk8 -inform PEM -outform PEM -nocrypt -in app-key.pem -out app-key.pkcs8.pem`.
2. **Firebase App Check**: register each Android app with **Play Integrity**; note the project number and Firebase App ID (`1:…:android:…`).
3. **KV**: `npx wrangler kv namespace create FEEDBACK_KV`, paste the `id` into `wrangler.toml`.
4. **Allowlist**: edit `APP_REGISTRY_JSON` in `wrangler.toml`, keyed by `firebaseAppId` (`sub`).
5. **Secrets**:
   ```sh
   npx wrangler secret put GITHUB_APP_ID
   npx wrangler secret put GITHUB_APP_INSTALLATION_ID
   npx wrangler secret put GITHUB_APP_PRIVATE_KEY_PEM < app-key.pkcs8.pem
   ```
6. **Deploy**: `npx wrangler deploy`.

`ALLOW_UNATTESTED_DEV=true` (local `.dev.vars` only) permits local dev requests without an App Check token.

## Development

```sh
npm ci
npm test
npm run typecheck
```

## Optional private bug screenshots

The Stillswarm deployment enables screenshots for Bug reports. Existing text clients continue to work. The relay creates the issue before authorizing an optional upload. Image failure never removes or resubmits the original text. For a new deployment, leave `SCREENSHOTS_ENABLED` set to `"false"` until storage and credentials are ready.

1. Use a private R2 Standard bucket. The Stillswarm bucket is `stillswarm-feedback-screenshots` in APAC. The Worker binds it as `SCREENSHOTS` and uses `IMAGES` for transformations. Keep public access and custom domains disabled. Restrict reviewers to read-only access. Configure expiration after 30 days on `bugs/` and test deletion before enabling uploads. The lifecycle rule lives on the bucket and is independent of Worker deployments. Verify it from this directory with `npx wrangler r2 bucket lifecycle list stillswarm-feedback-screenshots`.
2. Set `SCREENSHOT_SIGNING_SECRET` using Wrangler secrets with at least 32 random bytes encoded as text. Never give this secret to an app or commit it. Rotation invalidates outstanding grants.
3. Turn on `SCREENSHOTS_ENABLED` in staging. `GET /v1/feedback/screenshots` returns 204 when configured, otherwise 404. Disable this flag to stop images alone. `FEEDBACK_DISABLED` still controls both routes.
4. Submit a test bug with valid App Check. Verify exactly one issue before uploading anything. Check the private bucket in the R2 console under `bugs/<owner>/<repo>/<issue-number>/`. An empty prefix means there is no available attachment. Test both success and forced image failure. Verify expiry, metadata removal and anonymous read denial before rollout. To remove an attachment on request, delete the object at that prefix using an authorized operator account.

### Wire protocol

- POST the standard v1 JSON to `/v1/feedback` with `X-Feedback-Screenshot: v2` when a screenshot is selected. The text path keeps its 32 KiB cap and normal dedupe rules. Only a newly accepted, attested bug with a valid installation ID can receive an optional `screenshotGrant` in the 201 response. Duplicate acknowledgements never mint a grant.
- POST the JPEG alone to `/v1/feedback/screenshots` with `Content-Type: image/jpeg`, the same `Idempotency-Key`, `X-Feedback-Client-Id`, valid `X-Firebase-AppCheck`, and the grant as `X-Screenshot-Grant`. The 90-second authorization is scoped to the verified app, repo, issue, report and installation. Its random ID determines one private object. No arbitrary keys, read endpoint or GitHub attachment URLs. Treat all user-supplied content as untrusted.
- The upload uses separate IP and installation counters and no GitHub quota. Reject replay before transformation and use conditional creation to prevent overwrites. Only 201 confirms storage. Never resubmit the text after an upload failure. A lost image acknowledgement leaves storage uncertain.
- Cap input and output at 1 MiB and JPEG dimensions at 2,048 pixels per side. Only newly encoded pixels enter R2. Allow 100 processing attempts per UTC day across all apps. KV counters and text deduplication are best effort under concurrency. Monitor aggregate status counts, set cost alerts and never log request bodies, headers, keys or tokens.

## Returning to text-only feedback

1. In the Cloudflare dashboard, open **Workers & Pages → stillswarm-feedback-relay → Settings → Variables and Secrets**. Set `SCREENSHOTS_ENABLED` to the string `false` and deploy. Keep `FEEDBACK_DISABLED` and `ALLOW_UNATTESTED_DEV` set to `false`. Update `wrangler.toml` to match before another CLI deployment. Alternatively, change the file first and run `npx wrangler deploy` from this directory.
2. Confirm `GET /healthz` returns 200 and `GET /v1/feedback/screenshots` returns 404. Reopening the Bug form hides the picker without an Android release. An upload attempted after the switch is rejected while its text issue remains available.
3. For a temporary pause, keep the bucket and lifecycle rule. Re-enable the flag when ready and verify that the capability endpoint returns 204.
4. For a permanent shutdown, remove the R2 and Images bindings from the configuration and redeploy with the flag off. Retire the screenshot signing secret. Leave the GitHub App secrets and feedback KV namespace intact. Allow existing screenshots to expire or obtain approval for earlier deletion. Check that the bucket is empty before removing it.
5. Check other apps and buckets before cancelling the account-wide R2 subscription under **Manage Account → Billing → Subscriptions**. Pausing uploads alone does not cancel billing or erase usage already incurred. Review [R2 pricing](https://developers.cloudflare.com/r2/pricing/), [lifecycle timing](https://developers.cloudflare.com/r2/buckets/object-lifecycles/) and [billing controls](https://developers.cloudflare.com/billing/understand/faq/).
