import { resolveOwnerContext, type OwnerContext, type OwnerSessionLookup } from "./ownerContext.js";
import { findOwnerSession } from "./sessionStore.js";

export type KnowledgeRouteAccess =
  | { scope: "owner"; owner: OwnerContext }
  | { scope: "legacy-admin" };

/**
 * Resolve Knowledge route access without ever accepting an owner ID from request
 * input. Owner identity comes only from the session cookie + server lookup.
 * The legacy administrator bearer token remains a distinct global scope.
 */
export async function resolveKnowledgeRouteAccess(
  cookieHeader: string | undefined,
  authorization: string | undefined,
  lookup: OwnerSessionLookup = findOwnerSession,
  isAdministrator: (header: string | undefined) => boolean
): Promise<KnowledgeRouteAccess | null> {
  let owner: OwnerContext | null = null;
  try {
    owner = await resolveOwnerContext(cookieHeader, lookup);
  } catch {
    // A failed session lookup must not create an owner identity.
    owner = null;
  }
  if (owner) return { scope: "owner", owner };
  if (isAdministrator(authorization)) return { scope: "legacy-admin" };
  return null;
}
