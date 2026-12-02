import { createHash, randomBytes, randomUUID } from "node:crypto";
import { CloudTaskError } from "./cloudTaskStore.js";
const PAIRING_CODE = /^[A-Za-z0-9_-]{10,16}$/;
const DEVICE_NAME_MAX = 48;
export function hashCredential(value) { return createHash("sha256").update(value, "utf8").digest("hex"); }
export function createPairingCode() { return randomBytes(9).toString("base64url"); }
export function createDeviceToken() { return randomBytes(32).toString("base64url"); }
export function normalizeDeviceName(value) {
  if (typeof value !== "string") throw new CloudTaskError("Device name is required");
  const name = value.trim().replace(/[\\u0000-\\u001f\\u007f]/g, "").slice(0, DEVICE_NAME_MAX);
  if (!name) throw new CloudTaskError("Device name is required");
  return name;
}
export function validatePairingCode(value) {
  if (typeof value !== "string" || !PAIRING_CODE.test(value)) throw new CloudTaskError("Invalid or expired pairing code", 401);
  return value;
}
export async function ensureDevicePairingSchema(sql) {
  await sql`CREATE TABLE IF NOT EXISTS veer_cloud_pairing_codes (code_hash CHAR(64) PRIMARY KEY, owner TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), expires_at TIMESTAMPTZ NOT NULL, consumed_at TIMESTAMPTZ, failed_attempts INTEGER NOT NULL DEFAULT 0)`;
  await sql`CREATE INDEX IF NOT EXISTS veer_cloud_pairing_expiry_idx ON veer_cloud_pairing_codes(expires_at)`;
  await sql`CREATE TABLE IF NOT EXISTS veer_cloud_devices (device_id UUID PRIMARY KEY, owner TEXT NOT NULL, device_name TEXT NOT NULL, token_hash CHAR(64) NOT NULL UNIQUE, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), last_used_at TIMESTAMPTZ, revoked_at TIMESTAMPTZ)`;
  await sql`CREATE INDEX IF NOT EXISTS veer_cloud_devices_owner_idx ON veer_cloud_devices(owner, created_at DESC)`;
}
export async function issueDevicePairingCode(sql, owner) {
  const code = createPairingCode();
  await sql`DELETE FROM veer_cloud_pairing_codes WHERE expires_at <= NOW() OR consumed_at IS NOT NULL`;
  await sql`INSERT INTO veer_cloud_pairing_codes(code_hash,owner,expires_at) VALUES (${hashCredential(code)},${owner},NOW() + INTERVAL '5 minutes')`;
  return { code, expires_in_seconds: 300 };
}
export async function redeemDevicePairingCode(sql, codeValue, deviceNameValue) {
  const code = validatePairingCode(codeValue);
  const deviceName = normalizeDeviceName(deviceNameValue);
  const codeHash = hashCredential(code);
  const consumed = await sql`UPDATE veer_cloud_pairing_codes SET consumed_at=NOW() WHERE code_hash=${codeHash} AND consumed_at IS NULL AND expires_at>NOW() AND failed_attempts<5 RETURNING owner`;
  if (!consumed.length) {
    await sql`UPDATE veer_cloud_pairing_codes SET failed_attempts=failed_attempts+1 WHERE code_hash=${codeHash} AND consumed_at IS NULL AND expires_at>NOW()`;
    throw new CloudTaskError("Invalid, expired, or already-used pairing code", 401);
  }
  const owner = consumed[0].owner, token = createDeviceToken(), deviceId = randomUUID();
  await sql`INSERT INTO veer_cloud_devices(device_id,owner,device_name,token_hash) VALUES (${deviceId},${owner},${deviceName},${hashCredential(token)})`;
  return { device_id: deviceId, device_name: deviceName, device_token: token };
}
export async function revokeCloudDevice(sql, owner, deviceId) {
  if (typeof deviceId !== "string" || !/^[0-9a-f-]{36}$/i.test(deviceId)) throw new CloudTaskError("Invalid device ID");
  const rows = await sql`UPDATE veer_cloud_devices SET revoked_at=NOW() WHERE device_id=${deviceId} AND owner=${owner} AND revoked_at IS NULL RETURNING device_id`;
  return rows.length > 0;
}