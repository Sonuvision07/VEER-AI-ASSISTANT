export type ExternalConnection = {
  id: string;
  kind: "tool-connector";
  auth: "official-oauth" | "mcp";
  status: "planned" | "unsupported";
  scopes: string[];
  requiresServerConfiguration: boolean;
};

const catalog: ExternalConnection[] = [
  { id: "google-drive", kind: "tool-connector", auth: "official-oauth", status: "planned", scopes: ["drive.readonly"], requiresServerConfiguration: true },
  { id: "google-calendar", kind: "tool-connector", auth: "official-oauth", status: "planned", scopes: ["calendar.readonly"], requiresServerConfiguration: true },
  { id: "github", kind: "tool-connector", auth: "official-oauth", status: "planned", scopes: ["repo"], requiresServerConfiguration: true },
  { id: "mcp-server", kind: "tool-connector", auth: "mcp", status: "planned", scopes: [], requiresServerConfiguration: true }
];

/** Metadata only: no secrets, tokens, or user connection state are exposed. */
export function listExternalConnections(): ExternalConnection[] {
  return catalog.map(item => ({ ...item, scopes: [...item.scopes] }));
}

/** OAuth cannot be safely activated until VEER has a user-authenticated callback, state/PKCE and token vault. */
export function connectionReadiness(id: string): { ready: false; reason: string } | undefined {
  if (!catalog.some(item => item.id === id)) return undefined;
  return { ready: false, reason: "Connection flow is not yet activated. OAuth app registration, user authentication, PKCE/state validation and encrypted token storage are required." };
}
