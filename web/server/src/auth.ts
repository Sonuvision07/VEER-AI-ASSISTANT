import { createHash, randomBytes, scrypt as scryptCallback, timingSafeEqual } from "node:crypto";
const PASSWORD_KEY_BYTES = 64;
const SESSION_TOKEN_BYTES = 32;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };

function derivePasswordKey(password: string, salt: Buffer): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    scryptCallback(password, salt, PASSWORD_KEY_BYTES, SCRYPT_OPTIONS, (error, derived) => {
      if (error) reject(error);
      else resolve(derived as Buffer);
    });
  });
}

export async function createPasswordVerifier(password: string): Promise<string> {
  if (typeof password !== "string" || password.length < 12 || password.length > 1024) {
    throw new Error("Owner password must contain 12 to 1024 characters.");
  }
  const salt = randomBytes(16);
  const derived = await derivePasswordKey(password, salt);
  return `scrypt$${salt.toString("hex")}$${derived.toString("hex")}`;
}

export async function verifyPassword(password: string, verifier: string): Promise<boolean> {
  if (typeof password !== "string" || typeof verifier !== "string" || password.length > 1024) return false;
  const parts = verifier.split("$");
  if (parts.length !== 3 || parts[0] !== "scrypt" || !/^[a-f0-9]{32}$/i.test(parts[1]) || !/^[a-f0-9]{128}$/i.test(parts[2])) return false;
  const salt = Buffer.from(parts[1], "hex");
  const expected = Buffer.from(parts[2], "hex");
  const actual = await derivePasswordKey(password, salt);
  return timingSafeEqual(actual, expected);
}

export function createSessionToken(): string {
  return randomBytes(SESSION_TOKEN_BYTES).toString("base64url");
}

export function hashSessionToken(token: string): string {
  if (!/^[A-Za-z0-9_-]{40,60}$/.test(token)) throw new Error("Invalid session token.");
  return createHash("sha256").update(token, "utf8").digest("hex");
}

export function readCookie(cookieHeader: string | undefined, name: string): string | null {
  if (!cookieHeader || !/^[A-Za-z0-9_-]+$/.test(name)) return null;
  for (const part of cookieHeader.split(";")) {
    const separator = part.indexOf("=");
    if (separator < 0 || part.slice(0, separator).trim() !== name) continue;
    const value = part.slice(separator + 1).trim();
    return /^[A-Za-z0-9_-]{40,60}$/.test(value) ? value : null;
  }
  return null;
}

export function sessionCookie(token: string, secure: boolean, maxAgeSeconds: number): string {
  if (!/^[A-Za-z0-9_-]{40,60}$/.test(token)) throw new Error("Invalid session token.");
  if (!Number.isInteger(maxAgeSeconds) || maxAgeSeconds < 1 || maxAgeSeconds > 60 * 60 * 24 * 30) {
    throw new Error("Session lifetime must be between 1 second and 30 days.");
  }
  return `veer_session=${token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${maxAgeSeconds}${secure ? "; Secure" : ""}`;
}

export function clearSessionCookie(secure: boolean): string {
  return `veer_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0${secure ? "; Secure" : ""}`;
}

export function isAllowedOrigin(origin: string | undefined, expectedOrigin: string): boolean {
  if (!origin) return false;
  try {
    const actual = new URL(origin);
    const expected = new URL(expectedOrigin);
    return actual.origin === expected.origin && (actual.protocol === "https:" || actual.hostname === "localhost" || actual.hostname === "127.0.0.1");
  } catch {
    return false;
  }
}
