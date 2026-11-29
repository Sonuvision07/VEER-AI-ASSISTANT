import test from "node:test";
import assert from "node:assert/strict";
import { createLoginOAuthTransaction, consumeLoginOAuthTransaction } from "./loginOAuthTransactionStore.js";

function fakeSql(){
  const rows=new Map();
  const sql=async(parts,...values)=>{
    const q=parts.join(" ").replace(/\s+/g," ").trim().toUpperCase();
    if(q.startsWith("INSERT INTO VEER_LOGIN_OAUTH_TRANSACTIONS")){
      const [hash,provider,redirect,nonceHash,ciphertext,iv,tag,expires]=values;
      rows.set(hash,{provider,redirect,nonceHash,verifier_ciphertext:ciphertext,verifier_iv:iv,verifier_tag:tag,expires,consumed:null});
      return [];
    }
    if(q.startsWith("UPDATE VEER_LOGIN_OAUTH_TRANSACTIONS")){
      const [consumedAt,hash,provider,redirect,nonceHash,now]=values;
      const row=rows.get(hash);
      if(!row||row.provider!==provider||row.redirect!==redirect||row.nonceHash!==nonceHash||row.consumed!==null||
        !(new Date(row.expires).getTime()>new Date(now).getTime()))return [];
      row.consumed=consumedAt;
      return [{verifier_ciphertext:row.verifier_ciphertext,verifier_iv:row.verifier_iv,verifier_tag:row.verifier_tag}];
    }
    return [];
  };
  sql.rows=rows;return sql;
}
const base={provider:"google",redirectUri:"https://veer.example/api/auth/google/callback",
 stateSecret:"test-oauth-state-secret-long-enough-for-hmac-32bytes",
 encryptionSecret:"test-oauth-encryption-secret-long-enough-32-bytes",now:1_800_000_000_000};

test("login transaction stores only a hash of browser nonce and encrypted PKCE verifier",async()=>{
 const sql=fakeSql(),tx=await createLoginOAuthTransaction({sql,...base});
 assert.match(tx.browserNonce,/^[A-Za-z0-9_-]{40,128}$/);
 assert.match(tx.codeChallenge,/^[A-Za-z0-9_-]{43}$/);
 const row=[...sql.rows.values()][0];
 assert.notEqual(row.nonceHash,tx.browserNonce);
 assert.ok(row.verifier_ciphertext&&row.verifier_iv&&row.verifier_tag);
 assert.equal(JSON.stringify(row).includes(tx.browserNonce),false);
 const consumed=await consumeLoginOAuthTransaction({sql,state:tx.state,provider:base.provider,redirectUri:base.redirectUri,
  browserNonce:tx.browserNonce,stateSecret:base.stateSecret,encryptionSecret:base.encryptionSecret,now:base.now+1});
 assert.equal(consumed.ok,true);
 assert.match(consumed.codeVerifier,/^[A-Za-z0-9_-]{43}$/);
});

test("login transaction rejects wrong browser, replay, and expiry",async()=>{
 const sql=fakeSql(),tx=await createLoginOAuthTransaction({sql,...base});
 const wrong=await consumeLoginOAuthTransaction({sql,state:tx.state,provider:base.provider,redirectUri:base.redirectUri,
  browserNonce:"A".repeat(43),stateSecret:base.stateSecret,encryptionSecret:base.encryptionSecret,now:base.now+1});
 assert.equal(wrong.ok,false);
 const args={sql,state:tx.state,provider:base.provider,redirectUri:base.redirectUri,browserNonce:tx.browserNonce,
  stateSecret:base.stateSecret,encryptionSecret:base.encryptionSecret};
 assert.equal((await consumeLoginOAuthTransaction({...args,now:base.now+2})).ok,true);
 assert.equal((await consumeLoginOAuthTransaction({...args,now:base.now+3})).ok,false);
 const tx2=await createLoginOAuthTransaction({sql,...base,now:base.now+10});
 assert.equal((await consumeLoginOAuthTransaction({...args,state:tx2.state,browserNonce:tx2.browserNonce,now:base.now+600_011})).ok,false);
});

test("unsupported providers and weak encryption secrets are rejected",async()=>{
 const sql=fakeSql();
 await assert.rejects(createLoginOAuthTransaction({sql,...base,provider:"claude"}),/Unsupported/);
 await assert.rejects(createLoginOAuthTransaction({sql,...base,encryptionSecret:"short"}),/at least 32 bytes/);
});
