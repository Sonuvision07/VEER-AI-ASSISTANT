/**
 * Owner-scoped Knowledge writes remain disabled until the operator confirms
 * the matching owner-scoped database migration has been applied and verified.
 * The owner ID must come from a validated server-side session.
 */
export function ownerKnowledgeWritesAllowed(ownerId: string | undefined, migrationReady: boolean): boolean {
  return typeof ownerId === "string" && ownerId.trim().length > 0 && ownerId.length <= 128 && migrationReady;
}
