export type Category = "bug" | "feature" | "ux";

export interface Diagnostics {
  applicationId: string;
  versionName: string;
  versionCode: number;
  sdkInt: number;
  deviceTier: string;
  deviceModel: string;
  ramClassMb: number;
  localeTag: string;
  currentRoute: string;
  entitlementStatus: string;
  configFlags: Record<string, string>;
  breadcrumbs: string[];
}

export interface FeedbackPayload {
  schemaVersion: 1;
  idempotencyKey: string;
  createdAtEpochMillis: number;
  category: Category;
  message: string;
  contact?: string;
  diagnostics: Diagnostics;
}

export const MAX_BODY_BYTES = 32_768;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export type ParseResult =
  | { ok: true; value: FeedbackPayload }
  | { ok: false; status: 400 | 413 | 422; error: string };

const bad = (error: string): ParseResult => ({ ok: false, status: 422, error });

function str(v: unknown, max: number, min = 0): string | null {
  return typeof v === "string" && v.length >= min && v.length <= max ? v : null;
}
function int(v: unknown): number | null {
  return typeof v === "number" && Number.isFinite(v) && Number.isInteger(v) ? v : null;
}

export function utf8ByteLength(raw: string): number {
  return new TextEncoder().encode(raw).length;
}

export function parseFeedback(raw: string): ParseResult {
  if (utf8ByteLength(raw) > MAX_BODY_BYTES) {
    return { ok: false, status: 413, error: "payload_too_large" };
  }
  let j: any;
  try {
    j = JSON.parse(raw);
  } catch {
    return { ok: false, status: 400, error: "invalid_json" };
  }
  if (j === null || typeof j !== "object" || Array.isArray(j)) return { ok: false, status: 400, error: "invalid_json" };
  if (j.schemaVersion !== 1) return bad("unsupported_schema_version");
  if (typeof j.idempotencyKey !== "string" || !UUID.test(j.idempotencyKey)) return bad("invalid_idempotency_key");
  const created = int(j.createdAtEpochMillis);
  if (created === null) return bad("invalid_created_at");
  if (j.category !== "bug" && j.category !== "feature" && j.category !== "ux") return bad("invalid_category");
  const message = str(j.message, 2000, 10);
  if (message === null) return bad("invalid_message");
  let contact: string | undefined;
  if (j.contact !== undefined && j.contact !== null) {
    const c = str(j.contact, 120);
    if (c === null) return bad("invalid_contact");
    contact = c;
  }
  const d = j.diagnostics;
  if (d === null || typeof d !== "object" || Array.isArray(d)) return bad("invalid_diagnostics");
  const applicationId = str(d.applicationId, 200, 1);
  const versionName = str(d.versionName, 100);
  const deviceTier = str(d.deviceTier, 50);
  const deviceModel = str(d.deviceModel, 100);
  const localeTag = str(d.localeTag, 50);
  const currentRoute = str(d.currentRoute, 300);
  const entitlementStatus = str(d.entitlementStatus, 200);
  const versionCode = int(d.versionCode);
  const sdkInt = int(d.sdkInt);
  const ramClassMb = int(d.ramClassMb);
  if (
    applicationId === null || versionName === null || deviceTier === null || deviceModel === null ||
    localeTag === null || currentRoute === null || entitlementStatus === null ||
    versionCode === null || sdkInt === null || ramClassMb === null
  ) return bad("invalid_diagnostics");
  if (!Array.isArray(d.breadcrumbs) || d.breadcrumbs.length > 30) return bad("invalid_breadcrumbs");
  const breadcrumbs: string[] = [];
  for (const b of d.breadcrumbs) {
    const s = str(b, 200);
    if (s === null) return bad("invalid_breadcrumbs");
    breadcrumbs.push(s);
  }
  const cf = d.configFlags;
  if (cf === null || typeof cf !== "object" || Array.isArray(cf)) return bad("invalid_config_flags");
  const configFlags: Record<string, string> = {};
  const keys = Object.keys(cf);
  if (keys.length > 25) return bad("invalid_config_flags");
  for (const k of keys) {
    const v = str(cf[k], 200);
    if (v === null || k.length > 100) return bad("invalid_config_flags");
    configFlags[k] = v;
  }
  return {
    ok: true,
    value: {
      schemaVersion: 1,
      idempotencyKey: j.idempotencyKey.toLowerCase(),
      createdAtEpochMillis: created,
      category: j.category,
      message,
      ...(contact !== undefined ? { contact } : {}),
      diagnostics: {
        applicationId, versionName, versionCode, sdkInt, deviceTier, deviceModel,
        ramClassMb, localeTag, currentRoute, entitlementStatus, configFlags, breadcrumbs,
      },
    },
  };
}

/** Neutralises HTML/Markdown breakouts (notably "-->") in user-controlled text; keeps newlines. */
export function escapeUserText(s: string): string {
  return s
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/`/g, "\u02cb");
}

/**
 * Sanitises multi-line user text for placement inside a `~~~text ... ~~~` fenced code block so
 * `@mentions`, external image links, issue references, tilde fences, and HTML comments (`-->`) stay inert.
 */
export function escapeFencedBlock(s: string): string {
  return s
    .replace(/\r\n?/g, "\n")
    .replace(/~/g, "\u02dc")
    .replace(/`/g, "\u02cb")
    .replace(/<!--/g, "< !--")
    .replace(/-->/g, "-- >");
}

/** Single-line variant for table cells and titles. */
export function escapeInline(s: string): string {
  return escapeUserText(s).replace(/\|/g, "\\|").replace(/\s*\r?\n\s*/g, " ");
}
