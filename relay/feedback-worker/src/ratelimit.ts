import type { Env, KV } from "./types";

interface RawRegistryEntry {
  repo: string;
  firebaseProjectNumber: string;
  firebaseAppId?: string;
  applicationId?: string;
  privateRepo?: boolean;
  installationId?: string;
}

export interface RegistryEntry {
  applicationId: string;
  firebaseAppId: string;
  firebaseProjectNumber: string;
  repo: string;
  privateRepo: boolean;
  installationId?: string;
}

/**
 * Parses `APP_REGISTRY_JSON`, supporting entries keyed either by `firebaseAppId` (JWT `sub`)
 * or by `applicationId` (with `firebaseAppId` inside the entry).
 */
function parseRegistry(env: Env): RegistryEntry[] {
  let raw: Record<string, RawRegistryEntry>;
  try {
    raw = JSON.parse(env.APP_REGISTRY_JSON ?? "{}");
  } catch {
    return [];
  }
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return [];
  const entries: RegistryEntry[] = [];
  for (const [key, val] of Object.entries(raw)) {
    if (!val || typeof val !== "object") continue;
    if (typeof val.repo !== "string" || typeof val.firebaseProjectNumber !== "string") continue;
    const keyLooksLikeFirebaseId = key.includes(":android:");
    const firebaseAppId = val.firebaseAppId ?? (keyLooksLikeFirebaseId ? key : "");
    const applicationId = val.applicationId ?? (keyLooksLikeFirebaseId ? "" : key);
    if (!firebaseAppId) continue;
    entries.push({
      applicationId,
      firebaseAppId,
      firebaseProjectNumber: val.firebaseProjectNumber,
      repo: val.repo,
      privateRepo: val.privateRepo === true,
      ...(typeof val.installationId === "string" ? { installationId: val.installationId } : {}),
    });
  }
  return entries;
}

/** Authoritative allowlist lookup by verified App Check JWT `sub` (`firebaseAppId`). */
export function lookupAppByTokenSub(env: Env, sub: string): RegistryEntry | null {
  if (!sub) return null;
  return parseRegistry(env).find((e) => e.firebaseAppId === sub) ?? null;
}

/** Fallback used ONLY in local dev mode when `ALLOW_UNATTESTED_DEV === "true"`. */
export function lookupAppByApplicationId(env: Env, applicationId: string): RegistryEntry | null {
  if (!applicationId) return null;
  return parseRegistry(env).find((e) => e.applicationId === applicationId) ?? null;
}

const HOUR = 3_600;
const DAY = 86_400;

export const LIMITS = {
  // CGNAT-tolerant IP limits + tighter secondary per-install limits:
  ipPerHour: 15,
  ipPerDay: 60,
  clientPerHour: 5,
  clientPerDay: 15,
  // Per-app fairness caps (keyed by verified firebaseAppId):
  appPerHour: 60,
  appPerDay: 250,
  screenshotsPerDay: 100,
  // Global GitHub App installation secondary-rate-limit protection (< 80/min & < 500/hr):
  githubGlobalPerMinute: 30,
  githubGlobalPerHour: 300,
};

async function shortHash(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  const bytes = new Uint8Array(digest).subarray(0, 8);
  let hex = "";
  for (const b of bytes) hex += b.toString(16).padStart(2, "0");
  return hex;
}

export async function getDuplicate(kv: KV, firebaseAppId: string, key: string): Promise<number | null> {
  const v = await kv.get(`idem:${firebaseAppId}:${key}`);
  if (v === null) return null;
  const n = Number(v);
  return Number.isFinite(n) ? n : null;
}

export async function recordIdempotency(
  kv: KV,
  firebaseAppId: string,
  key: string,
  issueNumber: number,
): Promise<void> {
  await kv.put(`idem:${firebaseAppId}:${key}`, String(issueNumber), { expirationTtl: 7 * DAY });
}

async function bump(kv: KV, key: string, limit: number, ttl: number): Promise<boolean> {
  const n = Number((await kv.get(key)) ?? "0");
  if (n >= limit) return false;
  await kv.put(key, String(n + 1), { expirationTtl: ttl });
  return true;
}

/**
 * Cheap pre-auth client rate limit (hashed IP + optional hashed `X-Feedback-Client-Id`).
 * Runs BEFORE App Check verification so floods cannot burn crypto or per-app/GitHub quotas.
 */
export async function enforceClientRateLimit(
  kv: KV,
  ip: string,
  clientId: string | null,
  nowMs: number,
  scope: "text" | "image" = "text",
): Promise<number | null> {
  const hour = Math.floor(nowMs / 3_600_000);
  const day = Math.floor(nowMs / 86_400_000);
  const retryHour = Math.max(1, HOUR - Math.floor((nowMs / 1000) % HOUR));
  const retryDay = Math.max(1, DAY - Math.floor((nowMs / 1000) % DAY));
  const prefix = scope === "image" ? "image:" : "";
  const ipKey = await shortHash(`${prefix}ip:${ip}`);
  if (!(await bump(kv, `rl:ip:${ipKey}:${hour}`, LIMITS.ipPerHour, 2 * HOUR))) return retryHour;
  if (!(await bump(kv, `rl:ipd:${ipKey}:${day}`, LIMITS.ipPerDay, 2 * DAY))) return retryDay;

  const trimmedClient = clientId?.trim() ?? "";
  if (trimmedClient.length >= 8 && trimmedClient.length <= 128) {
    const cidKey = await shortHash(`${prefix}cid:${trimmedClient}`);
    if (!(await bump(kv, `rl:cid:${cidKey}:${hour}`, LIMITS.clientPerHour, 2 * HOUR))) return retryHour;
    if (!(await bump(kv, `rl:cidd:${cidKey}:${day}`, LIMITS.clientPerDay, 2 * DAY))) return retryDay;
  }
  return null;
}

// Shared across apps to bound transformation spend. KV quotas are best-effort.
export async function allowScreenshot(kv: KV, nowMs: number): Promise<boolean> {
  const day = Math.floor(nowMs / 86_400_000);
  return bump(kv, "rl:shots:" + day, LIMITS.screenshotsPerDay, 2 * DAY);
}

/**
 * Post-auth, post-dedupe quota caps: per-verified-app hourly/daily caps + global GitHub secondary-rate-limit guard.
 * Runs AFTER token verification and duplicate detection so unauthenticated callers and offline retries cannot exhaust quotas.
 */
export async function enforceQuotaCaps(
  kv: KV,
  firebaseAppId: string,
  nowMs: number,
): Promise<number | null> {
  const minute = Math.floor(nowMs / 60_000);
  const hour = Math.floor(nowMs / 3_600_000);
  const day = Math.floor(nowMs / 86_400_000);
  const retryMinute = Math.max(1, 60 - Math.floor((nowMs / 1000) % 60));
  const retryHour = Math.max(1, HOUR - Math.floor((nowMs / 1000) % HOUR));
  const retryDay = Math.max(1, DAY - Math.floor((nowMs / 1000) % DAY));

  if (!(await bump(kv, `rl:app:${firebaseAppId}:${hour}`, LIMITS.appPerHour, 2 * HOUR))) return retryHour;
  if (!(await bump(kv, `rl:appd:${firebaseAppId}:${day}`, LIMITS.appPerDay, 2 * DAY))) return retryDay;
  if (!(await bump(kv, `rl:ghm:${minute}`, LIMITS.githubGlobalPerMinute, 120))) return retryMinute;
  if (!(await bump(kv, `rl:ghh:${hour}`, LIMITS.githubGlobalPerHour, 2 * HOUR))) return retryHour;
  return null;
}
