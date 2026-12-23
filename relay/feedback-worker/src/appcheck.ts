import { lookupAppByTokenSub, type RegistryEntry } from "./ratelimit";
import type { Deps, Env } from "./types";

export const JWKS_URL = "https://firebaseappcheck.googleapis.com/v1/jwks";
const JWKS_TTL_MS = 6 * 3600 * 1000;
const JWKS_MIN_REFRESH_MS = 60 * 1000;

interface Jwk { kid: string; kty: string; n: string; e: string; alg?: string }
interface JwksCache { at: number; keys: Jwk[] }

/** Per-isolate cache; create one per handler so tests stay isolated. */
export class AppCheckVerifier {
  private cache: JwksCache | null = null;
  constructor(private deps: Deps) {}

  private async keys(force: boolean): Promise<Jwk[]> {
    const now = this.deps.now();
    if (this.cache) {
      if (!force && now - this.cache.at < JWKS_TTL_MS) return this.cache.keys;
      if (force && now - this.cache.at < JWKS_MIN_REFRESH_MS) return this.cache.keys;
    }
    const res = await this.deps.fetch(JWKS_URL);
    if (!res.ok) throw new Error("jwks_unavailable");
    const body = (await res.json()) as { keys?: Jwk[] };
    this.cache = { at: now, keys: body.keys ?? [] };
    return this.cache.keys;
  }

  /**
   * Verifies the RS256 App Check JWT and resolves the target app strictly from the verified `sub` claim
   * against the allowlist in `env.APP_REGISTRY_JSON` (never trusting `applicationId` from the request body).
   */
  async verifyAndResolveApp(token: string, env: Env): Promise<RegistryEntry | null> {
    try {
      const parts = token.split(".");
      if (parts.length !== 3) return null;
      const header = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[0])));
      if (header.alg !== "RS256" || header.typ !== "JWT" || typeof header.kid !== "string") return null;

      const c = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[1])));
      if (typeof c?.sub !== "string") return null;
      const app = lookupAppByTokenSub(env, c.sub);
      if (!app) return null;

      const nowS = Math.floor(this.deps.now() / 1000);
      const claimsValid =
        c.iss === `https://firebaseappcheck.googleapis.com/${app.firebaseProjectNumber}` &&
        Array.isArray(c.aud) &&
        c.aud.includes(`projects/${app.firebaseProjectNumber}`) &&
        typeof c.exp === "number" && c.exp > nowS - 60 &&
        typeof c.iat === "number" && c.iat <= nowS + 60;
      if (!claimsValid) return null;

      let jwk = (await this.keys(false)).find((k) => k.kid === header.kid);
      if (!jwk) jwk = (await this.keys(true)).find((k) => k.kid === header.kid);
      if (!jwk) return null;

      const key = await crypto.subtle.importKey(
        "jwk",
        { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
        { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
        false,
        ["verify"],
      );
      const ok = await crypto.subtle.verify(
        "RSASSA-PKCS1-v1_5",
        key,
        b64urlDecode(parts[2]),
        new TextEncoder().encode(`${parts[0]}.${parts[1]}`),
      );
      return ok ? app : null;
    } catch {
      return null;
    }
  }
}

export function b64urlDecode(s: string): Uint8Array {
  const b = atob(s.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(s.length / 4) * 4, "="));
  const out = new Uint8Array(b.length);
  for (let i = 0; i < b.length; i++) out[i] = b.charCodeAt(i);
  return out;
}

export function b64urlEncode(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
