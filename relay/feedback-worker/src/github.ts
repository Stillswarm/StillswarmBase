import { b64urlEncode } from "./appcheck";
import type { RegistryEntry } from "./ratelimit";
import { escapeFencedBlock, escapeInline, type Category, type FeedbackPayload } from "./schema";
import type { Deps, Env } from "./types";

const CATEGORY_LABEL: Record<Category, string> = { bug: "bug", feature: "enhancement", ux: "ux" };
const CATEGORY_PREFIX: Record<Category, string> = { bug: "[Bug]", feature: "[Feature]", ux: "[UX]" };

export function buildTitle(p: FeedbackPayload): string {
  const first = escapeInline(p.message.split(/\r?\n/)[0].trim());
  const t = `${CATEGORY_PREFIX[p.category]} ${first}`;
  return t.length <= 72 ? t : `${t.slice(0, 71).trimEnd()}\u2026`;
}

/**
 * Labels applied to newly reported issues. Intentionally uses `needs-triage` (NOT `agent-ready`) so
 * raw untrusted end-user text is never ingested by unattended coding agents before human review.
 */
export function buildLabels(p: FeedbackPayload): string[] {
  return ["user-feedback", "needs-triage", CATEGORY_LABEL[p.category]];
}

export function buildBody(p: FeedbackPayload, app: RegistryEntry): string {
  const d = p.diagnostics;
  const row = (k: string, v: string | number) => `| ${k} | ${escapeInline(String(v))} |`;
  const lines: string[] = [
    "## Summary",
    "",
    `**Category:** ${p.category}`,
    "",
    "~~~text",
    escapeFencedBlock(p.message),
    "~~~",
    "",
    "## Diagnostics",
    "",
    "| Field | Value |",
    "| --- | --- |",
    row("Application", app.applicationId || d.applicationId),
    row("Version", `${d.versionName} (${d.versionCode})`),
    row("Android SDK", d.sdkInt),
    row("Device", `${d.deviceModel} (${d.deviceTier}, ${d.ramClassMb} MB)`),
    row("Locale", d.localeTag),
    row("Route", d.currentRoute),
    row("Entitlement", d.entitlementStatus),
    "",
  ];
  const flags = Object.entries(d.configFlags);
  if (flags.length) {
    lines.push("## Config flags", "", "| Key | Value |", "| --- | --- |");
    for (const [k, v] of flags) lines.push(row(k, v));
    lines.push("");
  }
  if (app.privateRepo === true && p.contact) {
    lines.push("## Contact", "", "~~~text", escapeFencedBlock(p.contact), "~~~", "");
  }
  if (d.breadcrumbs.length) {
    lines.push("## Recent Breadcrumbs", "", "~~~text");
    for (const b of d.breadcrumbs) lines.push(escapeFencedBlock(b).replace(/\n/g, " "));
    lines.push("~~~", "");
  }
  // Machine block: contact is never included; '<' and '>' are JSON-escaped so '-->' cannot appear.
  const machine = JSON.stringify({
    schemaVersion: p.schemaVersion,
    idempotencyKey: p.idempotencyKey,
    createdAtEpochMillis: p.createdAtEpochMillis,
    category: p.category,
    message: p.message,
    diagnostics: { ...d, applicationId: app.applicationId || d.applicationId },
  })
    .replace(/>/g, "\\u003e")
    .replace(/</g, "\\u003c");
  lines.push(`<!-- stillswarm-feedback-v1 ${machine} -->`);
  return lines.join("\n");
}

function pemToDer(pem: string): Uint8Array {
  const b64 = pem.replace(/-----[A-Z ]+-----/g, "").replace(/\s+/g, "");
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export async function signAppJwt(appId: string, pem: string, nowMs: number): Promise<string> {
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(pem),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const nowS = Math.floor(nowMs / 1000);
  const enc = (o: unknown) => b64urlEncode(new TextEncoder().encode(JSON.stringify(o)));
  const input = `${enc({ alg: "RS256", typ: "JWT" })}.${enc({ iat: nowS - 30, exp: nowS + 9 * 60, iss: appId })}`;
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(input));
  return `${input}.${b64urlEncode(new Uint8Array(sig))}`;
}

const GH_HEADERS = {
  Accept: "application/vnd.github+json",
  "X-GitHub-Api-Version": "2022-11-28",
  "User-Agent": "stillswarm-feedback-relay",
};

export class GitHubClient {
  private tokens = new Map<string, { value: string; expiresAt: number }>();
  constructor(private deps: Deps) {}

  private async installationToken(env: Env, installationId: string): Promise<string> {
    const now = this.deps.now();
    const cached = this.tokens.get(installationId);
    if (cached && cached.expiresAt > now) return cached.value;
    const jwt = await signAppJwt(env.GITHUB_APP_ID, env.GITHUB_APP_PRIVATE_KEY_PEM, now);
    const res = await this.deps.fetch(
      `https://api.github.com/app/installations/${installationId}/access_tokens`,
      { method: "POST", headers: { ...GH_HEADERS, Authorization: `Bearer ${jwt}` } },
    );
    if (!res.ok) throw new Error(`github_token_${res.status}`);
    const j = (await res.json()) as { token: string };
    this.tokens.set(installationId, { value: j.token, expiresAt: now + 50 * 60 * 1000 });
    return j.token;
  }

  async createIssue(env: Env, app: RegistryEntry, p: FeedbackPayload): Promise<number> {
    const installId = app.installationId ?? env.GITHUB_APP_INSTALLATION_ID;
    const token = await this.installationToken(env, installId);
    const res = await this.deps.fetch(`https://api.github.com/repos/${app.repo}/issues`, {
      method: "POST",
      headers: { ...GH_HEADERS, Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ title: buildTitle(p), body: buildBody(p, app), labels: buildLabels(p) }),
    });
    if (!res.ok) throw new Error(`github_issue_${res.status}`);
    return ((await res.json()) as { number: number }).number;
  }
}
