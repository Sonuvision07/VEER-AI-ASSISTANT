import test from "node:test";
import assert from "node:assert/strict";
import { listExternalConnections, connectionReadiness } from "../dist/connectionEngine.js";

test("catalog is metadata-only and separates connection types", () => {
  const entries = listExternalConnections();
  assert.ok(entries.length >= 3);
  assert.ok(entries.every(e => e.kind === "tool-connector" && e.status === "planned"));
  assert.ok(entries.every(e => !("token" in e) && !("secret" in e)));
});
test("catalog returns defensive copies", () => {
  const entries = listExternalConnections();
  entries[0].scopes.push("changed");
  assert.equal(listExternalConnections()[0].scopes.includes("changed"), false);
});
test("readiness clearly denies activation and handles unknown ids", () => {
  assert.equal(connectionReadiness("github").ready, false);
  assert.equal(connectionReadiness("unknown"), undefined);
});
