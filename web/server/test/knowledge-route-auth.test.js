import test from "node:test";
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { createServer } from "node:net";

async function unusedPort() {
  const probe = createServer();
  await new Promise((resolve, reject) => {
    probe.once("error", reject);
    probe.listen(0, "127.0.0.1", resolve);
  });
  const address = probe.address();
  if (!address || typeof address === "string") throw new Error("Could not reserve a test port.");
  const port = address.port;
  await new Promise((resolve, reject) => probe.close(error => error ? reject(error) : resolve()));
  return port;
}

test("Knowledge HTTP routes deny anonymous and client-forged owner identities", async (t) => {
  const port = await unusedPort();
  const child = spawn(process.execPath, ["dist/index.js"], {
    cwd: process.cwd(),
    env: {
      ...process.env,
      PORT: String(port),
      CLIENT_ORIGIN: "http://localhost:5173",
      DATABASE_URL: "",
      POSTGRES_URL: "",
      VEER_CLOUD_API_TOKEN: "",
      VEER_OWNER_PASSWORD_HASH: ""
    },
    stdio: "ignore"
  });
  t.after(() => {
    child.kill("SIGTERM");
  });

  const base = `http://127.0.0.1:${port}`;
  let ready = false;
  for (let attempt = 0; attempt < 50; attempt++) {
    if (child.exitCode !== null) throw new Error("VEER test server exited before becoming ready.");
    try {
      const response = await fetch(`${base}/api/knowledge/search?q=voltage`);
      if (response.status === 401) { ready = true; break; }
    } catch {
      await new Promise(resolve => setTimeout(resolve, 100));
    }
  }
  assert.equal(ready, true, "server should start and reject anonymous Knowledge access");

  const cases = [
    ["GET", "/api/knowledge/search?q=voltage"],
    ["GET", "/api/knowledge/manage"],
    ["GET", "/api/knowledge/compare"],
    ["GET", "/api/knowledge/quality"],
    ["GET", "/api/knowledge/review"],
    ["POST", "/api/knowledge/review"],
    ["POST", "/api/knowledge/learn"]
  ];

  for (const [method, path] of cases) {
    const response = await fetch(base + path, {
      method,
      headers: {
        "Content-Type": "application/json",
        "Origin": "http://localhost:5173"
      },
      body: method === "POST"
        ? JSON.stringify({ ownerId: "attacker-selected-owner", knowledgeId: "00000000-0000-4000-8000-000000000000", verificationStatus: "verified" })
        : undefined
    });
    assert.equal(response.status, 401, `${method} ${path} must reject an anonymous caller`);
  }

  const forgedCookie = await fetch(`${base}/api/knowledge/search?q=voltage&ownerId=attacker-selected-owner`, {
    headers: { Cookie: "veer_session=attacker-selected-token" }
  });
  assert.equal(forgedCookie.status, 401, "a client-supplied owner ID or invalid session token must not grant access");
});
