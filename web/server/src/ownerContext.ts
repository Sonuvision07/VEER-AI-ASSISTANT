import { readCookie } from "./auth.js";
import { findOwnerSession } from "./sessionStore.js";

export type OwnerContext = {
  ownerId: string;
  expiresAt: Date;
};

export type OwnerSessionLookup = (token: string) => Promise<OwnerContext | null>;

/**
 * Resolves identity exclusively from the HttpOnly session cookie and server-side
 * session store. Request body/query owner IDs are deliberately not accepted.
 */
export async function resolveOwnerContext(
  cookieHeader: string | undefined,
  lookup: OwnerSessionLookup = findOwnerSession,
  now = Date.now()
): Promise<OwnerContext | null> {
  const token = readCookie(cookieHeader, "veer_session");
  if (!token) return null;

  const session = await lookup(token);
  if (!session) return null;
  if (typeof session.ownerId !== "string" || !session.ownerId.trim() || session.ownerId.length > 128) return null;
  if (!(session.expiresAt instanceof Date) || !Number.isFinite(session.expiresAt.getTime()) || session.expiresAt.getTime() <= now) return null;

  return { ownerId: session.ownerId, expiresAt: session.expiresAt };
}

/** Owner-cookie mutations require an exact trusted application Origin. */
export function isOwnerMutationOriginAllowed(
  owner: OwnerContext | null,
  requestOrigin: string | undefined,
  expectedOrigin: string,
  validateOrigin: (actual: string | undefined, expected: string) => boolean
): boolean {
  return owner === null || validateOrigin(requestOrigin, expectedOrigin);
}
