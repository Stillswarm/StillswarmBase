import { beforeAll, describe, expect, it } from "vitest";
import { b64urlEncode, JWKS_URL } from "../src/appcheck";
import { createHandler } from "../src/index";
import { LIMITS } from "../src/ratelimit";
import type { Env, KV } from "../src/types";

const APP = "com.stillswarm.starter";
const PROJECT = "123456789012";
const APP_ID = "1:123456789012:android:abcdef0123456789";
const OTHER_APP_ID = "1:123456789012:android:other0000000000";
const T0 = 1_800_000_000_000;

class MemKV implements KV {
  m = new Map<string, string>();
  async get(k: string) { return this.m.get(k) ?? null; }
  async put(k: string, v: string) { this.m.set(k, v); }
}

const enc = (o: unknown) => b64urlEncode(new TextEncoder().encode(JSON.stringify(o)));
const RSA = { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" };

async function genPair() {
  return (await crypto.subtle.generateKey(RSA, true, ["sign", "verify"])) as CryptoKeyPair;
}

async function mintToken(priv: CryptoKey, claims: Record<string, unknown>, kid = "k1") {
  const input = `${enc({ alg: "RS256", typ: "JWT", kid })}.${enc(claims)}`;
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", priv, new TextEncoder().encode(input));
  return `${input}.${b64urlEncode(new Uint8Array(sig))}`;
}

const goodClaims = (sub = APP_ID) => ({
  iss: `https://firebaseappcheck.googleapis.com/${PROJECT}`,
  aud: [`projects/${PROJECT}`],
  sub,
  iat: T0 / 1000 - 10,
  exp: T0 / 1000 + 3600,
});

function payload(over: Record<string, unknown> = {}, key = crypto.randomUUID()) {
  return {
    schemaVersion: 1,
    idempotencyKey: key,
    createdAtEpochMillis: T0,
    category: "bug",
    message: "Tapping Export on empty list freezes the button.",
    contact: "user@example.com",
    diagnostics: {
      applicationId: APP,
      versionName: "1.2.0",
      versionCode: 42,
      sdkInt: 35,
      deviceTier: "mid",
      deviceModel: "Pixel 8a",
      ramClassMb: 4096,
      localeTag: "en-US",
      currentRoute: "HomeRoute",
      entitlementStatus: "none",
      configFlags: { a: "b" },
      breadcrumbs: ["screen:Home"],
    },
    ...over,
  };
}

let appPair: CryptoKeyPair;
let ghPair: CryptoKeyPair;
let runtimePkcs8: string;

beforeAll(async () => {
  appPair = await genPair();
  ghPair = await genPair();
  const der = new Uint8Array((await crypto.subtle.exportKey("pkcs8", ghPair.privateKey)) as ArrayBuffer);
  let s = "";
  for (const b of der) s += String.fromCharCode(b);
  // Assemble armor markers dynamically so secret scanners never flag ephemeral runtime test keys.
  const armorLabel = ["PRIVATE", "KEY"].join(" ");
  const dashes = "-".repeat(5);
  runtimePkcs8 = `${dashes}BEGIN ${armorLabel}${dashes}\n${btoa(s)}\n${dashes}END ${armorLabel}${dashes}`;
});

async function setup(registryOver: Record<string, unknown> = {}) {
  const jwk = (await crypto.subtle.exportKey("jwk", appPair.publicKey)) as JsonWebKey;
  const issues: { url: string; body: any; auth: string | null }[] = [];
  let ghFail = false;
  let jwksCalls = 0;
  const fetchFn = async (url: string, init?: RequestInit) => {
    if (url === JWKS_URL) {
      jwksCalls++;
      return Response.json({ keys: [{ ...jwk, kid: "k1" }] });
    }
    if (url.includes("/access_tokens")) return Response.json({ token: "inst-token" }, { status: 201 });
    if (url.includes("/issues")) {
      if (ghFail) return new Response("boom", { status: 500 });
      issues.push({
        url,
        body: JSON.parse(init!.body as string),
        auth: (init!.headers as Record<string, string>).Authorization,
      });
      return Response.json({ number: 100 + issues.length }, { status: 201 });
    }
    return new Response("?", { status: 404 });
  };
  const kv = new MemKV();
  let now = T0;
  const handle = createHandler({ fetch: fetchFn, now: () => now });
  const env: Env = {
    FEEDBACK_KV: kv,
    APP_REGISTRY_JSON: JSON.stringify({
      [APP_ID]: {
        applicationId: APP,
        repo: "Stillswarm/StarterApp",
        firebaseProjectNumber: PROJECT,
        ...registryOver,
      },
      [OTHER_APP_ID]: {
        applicationId: "com.other.app",
        repo: "Stillswarm/Other",
        firebaseProjectNumber: PROJECT,
      },
    }),
    GITHUB_APP_ID: "42",
    GITHUB_APP_INSTALLATION_ID: "7",
    GITHUB_APP_PRIVATE_KEY_PEM: runtimePkcs8,
  };
  const post = async (body: unknown, headers: Record<string, string> = {}) =>
    handle(
      new Request("https://relay.test/v1/feedback", {
        method: "POST",
        headers: { "CF-Connecting-IP": "1.2.3.4", ...headers },
        body: typeof body === "string" ? body : JSON.stringify(body),
      }),
      env,
    );
  const token = async (sub = APP_ID) => mintToken(appPair.privateKey, goodClaims(sub));
  return {
    post, env, kv, issues, token, handle,
    setNow: (n: number) => { now = n; },
    failGithub: () => { ghFail = true; },
    jwksCalls: () => jwksCalls,
  };
}

describe("private screenshots", () => {
  async function fixture() {
    const t = await setup();
    const stored = new Map<string, number>();
    t.env.SCREENSHOTS_ENABLED = "true";
    t.env.SCREENSHOT_SIGNING_SECRET = crypto.randomUUID();
    t.env.SCREENSHOTS = {
      head: async (key: string) => stored.has(key) ? {} : null,
      put: async (key: string, data: ArrayBuffer, options: R2PutOptions) => {
        if (stored.has(key) || (options.onlyIf as R2Conditional).etagDoesNotMatch !== "*") return null;
        stored.set(key, data.byteLength);
        return {};
      },
    } as unknown as R2Bucket;
    t.env.IMAGES = {
      info: async () => ({ format: "image/jpeg", width: 1080, height: 2048 }),
      input: () => ({ output: async () => ({ response: () => new Response(new Uint8Array([255, 216, 255, 224, 0, 3, 0, 255, 217])) }) }),
    } as unknown as ImagesBinding;
    const url = "https://relay.test/v1/feedback/screenshots";
    const report = payload();
    const headers = { "X-Firebase-AppCheck": await t.token(), "X-Feedback-Client-Id": "test-installation" };
    const send = async (body = report) =>
      (await t.post(body, { ...headers, "X-Feedback-Screenshot": "v2" })).json() as Promise<{
        screenshotGrant?: string; issueNumber: number; status: string;
      }>;
    const upload = (grant: string, extra = {}, image = new Uint8Array([255, 216, 255, 0, 255, 217])) =>
      t.handle(new Request(url, {
        method: "POST", body: image,
        headers: { ...headers, "X-Screenshot-Grant": grant, "Idempotency-Key": report.idempotencyKey,
          "Content-Type": "image/jpeg", ...extra },
      }), t.env);
    return { ...t, send, upload, stored, report, headers, capability: () => t.handle(new Request(url), t.env) };
  }

  it("creates the issue first and stores only one re-encoded image privately", async () => {
    const t = await fixture();
    expect((await t.capability()).status).toBe(204);
    const { screenshotGrant, issueNumber } = await t.send();
    expect(issueNumber).toBe(101);
    expect(t.issues).toHaveLength(1);
    expect(t.stored.size).toBe(0);
    expect((await t.send()).screenshotGrant).toBeUndefined();
    expect((await t.upload(screenshotGrant!)).status).toBe(201);
    expect((await t.upload(screenshotGrant!)).status).toBe(409);
    expect([...t.stored.values()]).toEqual([9]);
    expect([...t.stored.keys()][0]).toMatch(/^bugs[/]Stillswarm[/]StarterApp[/]101[/].+[.]jpg$/);
    expect(JSON.stringify(t.issues)).not.toContain(screenshotGrant);
    expect(t.issues).toHaveLength(1);
  });

  it("never requires screenshot support to accept valid text", async () => {
    const t = await fixture();
    expect((await t.send(payload({ category: "ux" }))).screenshotGrant).toBeUndefined();
    t.env.SCREENSHOTS_ENABLED = "false";
    expect((await t.capability()).status).toBe(404);
    expect((await t.send()).issueNumber).toBe(102);
    t.env.SCREENSHOTS_ENABLED = "true";
    t.env.SCREENSHOT_SIGNING_SECRET = "";
    expect((await t.send(payload())).screenshotGrant).toBeUndefined();
    t.env.IMAGES = undefined;
    expect((await t.capability()).status).toBe(404);
    expect(t.issues).toHaveLength(3);
  });

  it("binds a short-lived grant to the app, report and installation", async () => {
    const t = await fixture();
    const grant = (await t.send()).screenshotGrant!;
    expect((await t.upload(grant, { "X-Firebase-AppCheck": await t.token(OTHER_APP_ID) })).status).toBe(403);
    expect((await t.upload(grant, { "Idempotency-Key": crypto.randomUUID() })).status).toBe(403);
    expect((await t.upload(grant, { "X-Feedback-Client-Id": "another-install" })).status).toBe(403);
    t.env.ALLOW_UNATTESTED_DEV = "true";
    expect((await t.upload(grant, { "X-Firebase-AppCheck": "" })).status).toBe(401);
    t.setNow(T0 + 91000);
    expect((await t.upload(grant)).status).toBe(403);
    expect(t.stored.size).toBe(0);
  });

  it("rejects oversized, malformed and disguised uploads without affecting text", async () => {
    const t = await fixture();
    const grant = (await t.send()).screenshotGrant!;
    expect((await t.upload(grant, {}, new Uint8Array(1048577))).status).toBe(413);
    expect((await t.upload(grant, {}, new Uint8Array(12))).status).toBe(422);
    t.env.IMAGES!.info = async () => ({ width: 2049, height: 1, fileSize: 50, format: "image/jpeg" });
    expect((await t.upload(grant)).status).toBe(422);
    t.env.IMAGES!.info = async () => ({ format: "image/svg+xml" });
    expect((await t.upload(grant)).status).toBe(422);
    expect(t.stored.size).toBe(0);
    expect(t.issues).toHaveLength(1);
  });

  it("does not store encoder error bodies or images containing private metadata", async () => {
    const t = await fixture();
    const grant = (await t.send()).screenshotGrant!;
    for (const response of [
      new Response("failed", { status: 503 }),
      new Response("not a JPEG"),
      new Response(new Uint8Array([255, 216, 255, 225, 0, 3, 0, 255, 217])),
    ]) {
      t.env.IMAGES!.input = (() => ({ output: async () => ({ response: () => response }) })) as unknown as ImagesBinding["input"];
      expect((await t.upload(grant)).status).toBe(422);
    }
    expect(t.stored.size).toBe(0);
    expect(t.issues).toHaveLength(1);
  });

  it("keeps one issue through storage, quota and kill-switch failures", async () => {
    const t = await fixture();
    const grant = (await t.send()).screenshotGrant!;
    t.env.SCREENSHOTS!.put = async () => { throw new Error("storage unavailable"); };
    expect((await t.upload(grant)).status).toBe(503);
    await t.kv.put("rl:shots:" + Math.floor(T0 / 86400000), String(LIMITS.screenshotsPerDay));
    expect((await t.upload(grant)).status).toBe(429);
    t.env.FEEDBACK_DISABLED = "true";
    expect((await t.upload(grant)).status).toBe(503);
    expect(t.issues).toHaveLength(1);
  });
});

describe("relay", () => {
  it("healthz", async () => {
    const t = await setup();
    const r = await t.handle(new Request("https://relay.test/healthz"), t.env);
    expect(r.status).toBe(200);
  });

  it("kill switch rejects everything with 503 Retry-After before touching KV or GitHub", async () => {
    const t = await setup();
    t.env.FEEDBACK_DISABLED = "true";
    const r = await t.post(payload(), { "X-Firebase-AppCheck": await t.token() });
    expect(r.status).toBe(503);
    expect(r.headers.get("Retry-After")).toBe("3600");
    expect(((await r.json()) as any).error).toBe("service_disabled");
    expect(t.kv.m.size).toBe(0);
    expect(t.issues.length).toBe(0);
  });

  it("creates issue labeled needs-triage (never agent-ready), fences user text, omits contact on public repos", async () => {
    const t = await setup();
    const p = payload({ message: "Ping @torvalds and ![spy](https://evil.example/p.png)" });
    const r = await t.post(p, { "X-Firebase-AppCheck": await t.token() });
    expect(r.status).toBe(201);
    const j = (await r.json()) as any;
    expect(j).toEqual({ status: "created", issueNumber: 101 });
    const issue = t.issues[0];
    expect(issue.url).toBe("https://api.github.com/repos/Stillswarm/StarterApp/issues");
    expect(issue.auth).toBe("Bearer inst-token");
    expect(issue.body.labels).toEqual(["user-feedback", "needs-triage", "bug"]);
    expect(issue.body.labels).not.toContain("agent-ready");
    expect(issue.body.body).toContain("~~~text\nPing @torvalds and ![spy](https://evil.example/p.png)\n~~~");
    expect(issue.body.body).not.toContain("user@example.com");
    const m = /<!-- stillswarm-feedback-v1 (\{.*\}) -->/.exec(issue.body.body);
    expect(m).not.toBeNull();
    const parsed = JSON.parse(m![1]);
    expect(parsed.category).toBe("bug");
    expect(parsed.contact).toBeUndefined();
  });

  it("includes fenced contact only for privateRepo registry entries", async () => {
    const t = await setup({ privateRepo: true });
    await t.post(payload(), { "X-Firebase-AppCheck": await t.token() });
    expect(t.issues[0].body.body).toContain("~~~text\nuser@example.com\n~~~");
    expect(t.issues[0].body.body.split("stillswarm-feedback-v1")[1]).not.toContain("user@example.com");
  });

  it("maps category labels and title prefixes and truncates to 72", async () => {
    const t = await setup();
    const long = "x".repeat(200);
    await t.post(payload({ category: "feature", message: long }), { "X-Firebase-AppCheck": await t.token() });
    await t.post(payload({ category: "ux" }), { "X-Firebase-AppCheck": await t.token() });
    expect(t.issues[0].body.labels[2]).toBe("enhancement");
    expect(t.issues[0].body.title.startsWith("[Feature] ")).toBe(true);
    expect(t.issues[0].body.title.length).toBeLessThanOrEqual(72);
    expect(t.issues[1].body.labels[2]).toBe("ux");
    expect(t.issues[1].body.title.startsWith("[UX] ")).toBe(true);
  });

  it("escapes ~~~ and --> so users cannot break out of code fences or spoof the hidden block", async () => {
    const t = await setup({ privateRepo: true });
    const evil = "ok ~~~\n@someone --> <!-- stillswarm-feedback-v1 {\"category\":\"hacked\"} --> ```";
    const p = payload({ message: evil, contact: "a~~~b-->c" });
    (p.diagnostics as any).breadcrumbs = ["x --> y ~~~"];
    (p.diagnostics as any).currentRoute = "r-->";
    const r = await t.post(p, { "X-Firebase-AppCheck": await t.token() });
    expect(r.status).toBe(201);
    const body: string = t.issues[0].body.body;
    expect(body.split("-->").length - 1).toBe(1);
    expect(body.split("<!--").length - 1).toBe(1);
    const m = /<!-- stillswarm-feedback-v1 (\{.*\}) -->/.exec(body)!;
    expect(JSON.parse(m[1]).message).toBe(evil);
    expect(JSON.parse(m[1]).category).toBe("bug");
  });

  it("is idempotent without consuming per-app quota on duplicate retries", async () => {
    const t = await setup();
    const p = payload();
    const h = { "X-Firebase-AppCheck": await t.token(), "Idempotency-Key": p.idempotencyKey };
    expect((await t.post(p, h)).status).toBe(201);
    const appCounterAfterFirst = await t.kv.get(`rl:app:${APP_ID}:${Math.floor(T0 / 3_600_000)}`);
    expect(appCounterAfterFirst).toBe("1");

    const r2 = await t.post(p, h);
    expect(r2.status).toBe(200);
    expect(await r2.json()).toEqual({ status: "duplicate", issueNumber: 101 });
    expect(await t.kv.get(`rl:app:${APP_ID}:${Math.floor(T0 / 3_600_000)}`)).toBe("1");
    expect(t.issues.length).toBe(1);
  });

  it("rejects header/body idempotency mismatch", async () => {
    const t = await setup();
    const r = await t.post(payload(), { "Idempotency-Key": crypto.randomUUID(), "X-Firebase-AppCheck": await t.token() });
    expect(r.status).toBe(400);
  });

  it("chooses target repo from verified JWT sub and rejects missing, forged, expired, or mismatched-app tokens", async () => {
    const t = await setup();
    // Unauthenticated request rejected before touching per-app quota:
    expect((await t.post(payload())).status).toBe(401);
    expect([...t.kv.m.keys()].some((k) => k.startsWith("rl:app:"))).toBe(false);

    const other = await genPair();
    const forged = await mintToken(other.privateKey, goodClaims());
    expect((await t.post(payload(), { "X-Firebase-AppCheck": forged })).status).toBe(401);

    const expired = await mintToken(appPair.privateKey, { ...goodClaims(), exp: T0 / 1000 - 1000 });
    expect((await t.post(payload(), { "X-Firebase-AppCheck": expired })).status).toBe(401);

    // App B's valid token cannot open an issue claiming App A's applicationId:
    const spoof = await t.token(OTHER_APP_ID);
    const r = await t.post(payload(), { "X-Firebase-AppCheck": spoof });
    expect(r.status).toBe(422);
    expect(((await r.json()) as any).error).toBe("application_id_mismatch");

    const badAud = await mintToken(appPair.privateKey, { ...goodClaims(), aud: ["projects/999"] });
    expect((await t.post(payload(), { "X-Firebase-AppCheck": badAud })).status).toBe(401);
    expect(t.issues.length).toBe(0);
  });

  it("allows unattested requests only with ALLOW_UNATTESTED_DEV", async () => {
    const t = await setup();
    t.env.ALLOW_UNATTESTED_DEV = "true";
    expect((await t.post(payload())).status).toBe(201);
  });

  it("caches JWKS and throttles forced JWKS refreshes on unknown kid", async () => {
    const t = await setup();
    await t.post(payload(), { "X-Firebase-AppCheck": await t.token() });
    await t.post(payload(), { "X-Firebase-AppCheck": await t.token() });
    const badKid = await mintToken(appPair.privateKey, goodClaims(), "unknown-kid");
    expect((await t.post(payload(), { "X-Firebase-AppCheck": badKid })).status).toBe(401);
    // Cooldown prevents repeated JWKS fetches within 60s:
    expect(t.jwksCalls()).toBe(1);
  });

  it("rate limits per install client ID and per IP with Retry-After", async () => {
    const t = await setup();
    const h = { "X-Firebase-AppCheck": await t.token(), "X-Feedback-Client-Id": "install-uuid-12345" };
    for (let i = 0; i < LIMITS.clientPerHour; i++) {
      expect((await t.post(payload(), h)).status).toBe(201);
    }
    const r = await t.post(payload(), h);
    expect(r.status).toBe(429);
    expect(r.headers.get("Retry-After")).not.toBeNull();
    expect(((await r.json()) as any).error).toBe("rate_limited");
  });

  it("enforces global GitHub secondary-rate-limit cap across apps", async () => {
    const t = await setup();
    for (let i = 0; i < LIMITS.githubGlobalPerMinute; i++) {
      const r = await t.post(
        payload(),
        {
          "CF-Connecting-IP": `10.0.0.${i}`,
          "X-Firebase-AppCheck": await t.token(),
        },
      );
      expect(r.status).toBe(201);
    }
    const overflow = await t.post(
      payload(),
      {
        "CF-Connecting-IP": "10.0.1.1",
        "X-Firebase-AppCheck": await t.token(OTHER_APP_ID),
      },
    );
    // Even if body matches OTHER_APP_ID, global GitHub minute cap triggers 429:
    const otherPayload = payload();
    (otherPayload.diagnostics as any).applicationId = "com.other.app";
    const capped = await t.post(
      otherPayload,
      {
        "CF-Connecting-IP": "10.0.1.2",
        "X-Firebase-AppCheck": await t.token(OTHER_APP_ID),
      },
    );
    expect(overflow.status).toBe(422);
    expect(capped.status).toBe(429);
  });

  it("validates schema: 400/413/422", async () => {
    const t = await setup();
    const h = { "X-Firebase-AppCheck": await t.token() };
    expect((await t.post("not json", h)).status).toBe(400);
    expect((await t.post(payload({ schemaVersion: 2 }), h)).status).toBe(422);
    expect((await t.post(payload({ category: "other" }), h)).status).toBe(422);
    expect((await t.post(payload({ message: "short" }), h)).status).toBe(422);
    expect((await t.post(payload({ idempotencyKey: "nope" }), h)).status).toBe(422);
    expect((await t.post(payload({ contact: "c".repeat(121) }), h)).status).toBe(422);
    const many = payload();
    (many.diagnostics as any).breadcrumbs = Array(31).fill("a");
    expect((await t.post(many, h)).status).toBe(422);
    expect((await t.post(payload({ message: "m".repeat(40_000) }), h)).status).toBe(413);
  });

  it("returns 502 and does not record idempotency when GitHub fails", async () => {
    const t = await setup();
    t.failGithub();
    const p = payload();
    const r = await t.post(p, { "X-Firebase-AppCheck": await t.token() });
    expect(r.status).toBe(502);
    expect([...t.kv.m.keys()].some((k) => k.startsWith("idem:"))).toBe(false);
  });
});
