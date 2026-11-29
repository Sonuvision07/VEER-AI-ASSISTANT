import test from "node:test";
import assert from "node:assert/strict";
import { connectionDefinitions, listConnections } from "./connectionRegistry.js";

test("registry separates model providers and tool connectors",()=>{
 const models=listConnections("model-provider"), tools=listConnections("tool-connector");
 assert.ok(models.length>=5);
 assert.ok(tools.length>=3);
 assert.ok(models.every(x=>x.kind==="model-provider"));
 assert.ok(tools.every(x=>x.kind==="tool-connector"));
});
test("consumer subscription connections are not represented as supported model OAuth",()=>{
 const claude=connectionDefinitions.find(x=>x.id==="anthropic");
 assert.equal(claude?.auth,"unsupported");
 assert.equal(claude?.status,"unsupported");
});
test("registry copies list records instead of exposing mutation",()=>{
 const a=listConnections(), b=listConnections();
 a[0].status="error";
 assert.notEqual(a[0].status,b[0].status);
});
