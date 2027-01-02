import { AppCheckVerifier } from "./appcheck";
import { GitHubClient } from "./github";
import {
  enforceClientRateLimit,
  enforceQuotaCaps,
  getDuplicate,
  lookupAppByApplicationId,
  recordIdempotency,
  type RegistryEntry,
} from "./ratelimit";
import { MAX_JPEG_BYTES, issueGrant, readLimited, uploadScreenshot, screenshotsEnabled } from "./screenshots";
import { MAX_BODY_BYTES, parseFeedback } from "./schema";
import type { Deps, Env } from "./types";

const json = (status: number, body: unknown, headers: Record<string, string> = {}): Response =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...headers },
  });

const err = (status: number, error: string, extra: Record<string, unknown> = {}, headers: Record<string, string> = {}) =>
  json(status, { error, ...extra }, headers);

export function createHandler(deps: Deps) {
  const appCheck = new AppCheckVerifier(deps);
  const github = new GitHubClient(deps);

  return async function handle(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/healthz" && request.method === "GET") return new Response("OK", { status: 200 });
    const attachment = url.pathname === "/v1/feedback/screenshots";
    if (attachment && request.method === "GET") {
      return new Response(null, { status: screenshotsEnabled(env) && env.FEEDBACK_DISABLED !== "true" ? 204 : 404, headers: { "Cache-Control": "no-store" } });
    }
    if ((!attachment && url.pathname !== "/v1/feedback") || request.method !== "POST") return err(404, "not_found");

    // 0. Kill switch (incident circuit breaker — 503 causes clients to queue offline).
    if (env.FEEDBACK_DISABLED === "true") {
      return err(503, "service_disabled", { retryAfterSeconds: 3600 }, { "Retry-After": "3600" });
    }

    // 1. Body size cap (cheap header check + actual UTF-8 byte check).
    const declared = Number(request.headers.get("Content-Length") ?? "0");
    if (declared > (attachment ? MAX_JPEG_BYTES : MAX_BODY_BYTES)) return err(413, "payload_too_large");
    if (attachment && !screenshotsEnabled(env)) return err(503, "screenshots_disabled");
    if (attachment && request.headers.get("Content-Type") !== "image/jpeg") return err(415, "expected_jpeg");
    // Retain early size rejection for the original text-only endpoint.
    const textBytes = attachment ? undefined : await readLimited(request, MAX_BODY_BYTES);
    if (textBytes === null) return err(413, "payload_too_large");

    // 2. Pre-auth client rate limit (hashed IP + optional hashed X-Feedback-Client-Id).
    const ip = request.headers.get("CF-Connecting-IP") ?? "unknown";
    const clientId = request.headers.get("X-Feedback-Client-Id");
    const clientRetry = await enforceClientRateLimit(env.FEEDBACK_KV, ip, clientId, deps.now(), attachment ? "image" : "text");
    if (clientRetry !== null) {
      return err(429, "rate_limited", { retryAfterSeconds: clientRetry }, { "Retry-After": String(clientRetry) });
    }

    // 3. Token verification: resolve target repo strictly from verified App Check JWT `sub`.
    const token = request.headers.get("X-Firebase-AppCheck");
    let app: RegistryEntry | null = null;
    if (token) {
      app = await appCheck.verifyAndResolveApp(token, env);
      if (!app) return err(401, "invalid_attestation");
    } else if (attachment || env.ALLOW_UNATTESTED_DEV !== "true") {
      return err(401, "missing_attestation");
    }

    // No path from the image handler to GitHub issue creation.
    if (attachment) {
      if (!app) return err(401, "missing_attestation");
      const result = await uploadScreenshot(request, env, app, deps.now());
      console.log("feedback_screenshot", result.status);
      return result;
    }
    const parsed = parseFeedback(new TextDecoder().decode(textBytes));
    if (!parsed.ok) return err(parsed.status, parsed.error);
    const p = parsed.value;

    const headerKey = request.headers.get("Idempotency-Key");
    if (headerKey !== null && headerKey.toLowerCase() !== p.idempotencyKey) return err(400, "idempotency_mismatch");

    if (!app) {
      // Reachable only when ALLOW_UNATTESTED_DEV === "true" and no token header was supplied.
      app = lookupAppByApplicationId(env, p.diagnostics.applicationId);
      if (!app) return err(404, "unknown_app");
    } else if (app.applicationId && p.diagnostics.applicationId !== app.applicationId) {
      return err(422, "application_id_mismatch");
    }

    // 5. Dedupe retries before charging per-app or global GitHub quotas.
    const dup = await getDuplicate(env.FEEDBACK_KV, app.firebaseAppId, p.idempotencyKey);
    if (dup !== null) return json(200, { status: "duplicate", issueNumber: dup });

    // 6. Per-app hourly/daily caps + global GitHub secondary-rate-limit protection.
    const quotaRetry = await enforceQuotaCaps(env.FEEDBACK_KV, app.firebaseAppId, deps.now());
    if (quotaRetry !== null) {
      return err(429, "rate_limited", { retryAfterSeconds: quotaRetry }, { "Retry-After": String(quotaRetry) });
    }

    let issueNumber: number;
    try {
      issueNumber = await github.createIssue(env, app, p);
    } catch {
      console.error("feedback_relay_upstream_error");
      return err(502, "upstream_error");
    }
    // Never encourage a second submission after GitHub accepted the text.
    try {
      await recordIdempotency(env.FEEDBACK_KV, app.firebaseAppId, p.idempotencyKey, issueNumber);
    } catch {
      console.error("feedback_dedupe_write_failed");
      return json(201, { status: "created", issueNumber });
    }
    let screenshotGrant: string | undefined;
    if (token && p.category === "bug" && request.headers.get("X-Feedback-Screenshot") === "v2" &&
        clientId && /^[a-zA-Z0-9-]{8,128}$/.test(clientId) && screenshotsEnabled(env)) {
      try {
        screenshotGrant = await issueGrant(env, app, clientId, p.idempotencyKey, issueNumber, deps.now());
      } catch {
        console.error("feedback_grant_unavailable");
      }
    }
    return json(201, { status: "created", issueNumber, screenshotGrant }, { "Cache-Control": "no-store" });
  };
}

const handler = createHandler({ fetch: (i, init) => fetch(i, init), now: () => Date.now() });

export default {
  fetch: (request: Request, env: Env): Promise<Response> => handler(request, env),
};
