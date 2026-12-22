# Stillswarm Feedback Relay (Cloudflare Worker)

Receives attested in-app feedback (`POST /v1/feedback`, schemaVersion 1) from Stillswarm shell apps and opens
structured GitHub Issues (labels `user-feedback`, `needs-triage`, `bug|enhancement|ux`). Zero runtime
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
