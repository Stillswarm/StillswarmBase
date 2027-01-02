import { SignJWT, jwtVerify } from "jose";
import { allowScreenshot, type RegistryEntry } from "./ratelimit";
import type { Env } from "./types";

export const MAX_JPEG_BYTES = 1024 * 1024;
const AUDIENCE = "feedback-screenshot-v2";

export function screenshotsEnabled(env: Env): boolean {
  return env.SCREENSHOTS_ENABLED === "true" && !!env.SCREENSHOTS && !!env.IMAGES &&
    (env.SCREENSHOT_SIGNING_SECRET?.trim().length ?? 0) >= 32;
}

function secret(env: Env) {
  return new TextEncoder().encode(env.SCREENSHOT_SIGNING_SECRET);
}

export async function issueGrant(env: Env, app: RegistryEntry, client: string, report: string,
                                 issue: number, now: number): Promise<string> {
  const issued = Math.floor(now / 1000);
  return new SignJWT({ repo: app.repo, client, report, issue })
    .setProtectedHeader({ alg: "HS256" })
    .setAudience(AUDIENCE).setSubject(app.firebaseAppId).setJti(crypto.randomUUID())
    .setIssuedAt(issued).setExpirationTime(issued + 90).sign(secret(env));
}

async function objectKey(req: Request, env: Env, app: RegistryEntry, now: number): Promise<string | null> {
  const grant = req.headers.get("X-Screenshot-Grant");
  if (!grant || grant.length > 2048) return null;
  try {
    const { payload } = await jwtVerify(grant, secret(env), {
      algorithms: ["HS256"], audience: AUDIENCE, subject: app.firebaseAppId,
      currentDate: new Date(now), requiredClaims: ["exp", "jti", "report", "client"],
    });
    if (payload.client !== req.headers.get("X-Feedback-Client-Id") ||
        payload.report !== req.headers.get("Idempotency-Key") || payload.repo !== app.repo ||
        !Number.isSafeInteger(payload.issue)) return null;
    return "bugs/" + app.repo + "/" + payload.issue + "/" + payload.jti + ".jpg";
  } catch {
    return null;
  }
}

export async function uploadScreenshot(req: Request, env: Env, app: RegistryEntry, now: number): Promise<Response> {
  const key = await objectKey(req, env, app, now);
  const bucket = env.SCREENSHOTS;
  if (!key || !bucket || !env.IMAGES) return new Response(null, { status: 403 });
  try {
    if (await bucket.head(key)) return new Response(null, { status: 409 });
    const bytes = await readLimited(req, MAX_JPEG_BYTES);
    if (!bytes) return new Response(null, { status: 413 });
    if (!await allowScreenshot(env.FEEDBACK_KV, now)) return new Response(null, { status: 429 });
    const image = await sanitizeJpeg(env.IMAGES, bytes);
    if (!image) return new Response(null, { status: 422 });
    const stored = await bucket.put(key, image, {
      onlyIf: { etagDoesNotMatch: "*" }, httpMetadata: { contentType: "image/jpeg" },
    });
    return new Response(null, { status: stored ? 201 : 409 });
  } catch {
    return new Response(null, { status: 503 });
  }
}

// Bound the stream even when Content-Length is absent or incorrect.
export async function readLimited(request: Request, limit: number): Promise<Uint8Array | null> {
  if (!request.body) return new Uint8Array();
  const reader = request.body.getReader();
  const bytes = new Uint8Array(limit);
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return bytes.subarray(0, size);
    if (size + value.length > limit) {
      await reader.cancel();
      return null;
    }
    bytes.set(value, size);
    size += value.length;
  }
}

export async function sanitizeJpeg(images: ImagesBinding, bytes: Uint8Array): Promise<ArrayBuffer | null> {
  if (bytes.length > MAX_JPEG_BYTES || bytes[0] !== 0xff || bytes[1] !== 0xd8 ||
      bytes[2] !== 0xff || bytes.at(-2) !== 0xff || bytes.at(-1) !== 0xd9) return null;
  const input = new Blob([bytes]);
  try {
    const info = await images.info(input.stream());
    if (!("width" in info) || info.format !== "image/jpeg" ||
        info.width < 1 || info.height < 1 || Math.max(info.width, info.height) > 2048) return null;
    // Store only freshly encoded pixels. Never persist the client file or filename.
    const output = await images.input(input.stream()).output({ format: "image/jpeg", quality: 85, anim: false });
    const response = output.response();
    if (!response.ok) return null;
    const data = await response.arrayBuffer();
    if (data.byteLength > MAX_JPEG_BYTES) return null;
    const jpeg = new Uint8Array(data);
    if (jpeg[0] !== 0xff || jpeg[1] !== 0xd8 || jpeg.at(-2) !== 0xff || jpeg.at(-1) !== 0xd9) return null;
    // Fail closed if the encoder ever returns EXIF/XMP, IPTC or JPEG comment markers.
    for (let i = 2; i < jpeg.length - 1; i++) {
      if (jpeg[i] === 0xff && (jpeg[i + 1] === 0xe1 || jpeg[i + 1] === 0xed || jpeg[i + 1] === 0xfe)) return null;
    }
    return data;
  } catch {
    return null;
  }
}
