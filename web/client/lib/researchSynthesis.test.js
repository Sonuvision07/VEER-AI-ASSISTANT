import test from "node:test";
import assert from "node:assert/strict";
import { synthesizeResearch, validateResearchInput } from "./researchSynthesis.js";
const source={title:"Example",url:"https://example.org",snippet:"A source snippet"};
const body={query:"q",sources:[source]};
const geminiAnswer={candidates:[{content:{parts:[{text:"Fact [S1] and [S9]."}]}}]};
const chatAnswer={choices:[{message:{content:"Fact from source [S1]."}}]};
const response=(payload)=>({ok:true,text:async()=>JSON.stringify(payload)});

test("validates source list and rejects malformed or excessive input",()=>{
 const v=validateResearchInput({query:"question",sources:[source]});
 assert.equal(v.sources[0].id,"S1");
 assert.throws(()=>validateResearchInput({query:"q",sources:[]}),{status:400});
 assert.throws(()=>validateResearchInput({query:"q",sources:[{...source,url:"javascript:bad"}]}),{status:400});
});

test("uses Gemini by default and only maps citations to supplied source IDs",async()=>{
 let sent;
 const result=await synthesizeResearch(body,{
  env:{GEMINI_API_KEY:"gemini-test-secret-123456"},
  fetchImpl:async(url,options)=>{sent={url,options};return response(geminiAnswer);}
 });
 assert.match(sent.url,/generativelanguage\.googleapis\.com/);
 assert.equal(sent.options.redirect,"error");
 assert.equal(sent.options.headers["x-goog-api-key"],"gemini-test-secret-123456");
 assert.equal(result.provider,"gemini");
 assert.equal(result.answer,"Fact [S1] and .");
 assert.deepEqual(result.citations.map(x=>x.id),["S1"]);
});

test("falls back from Gemini to Groq after a provider failure",async()=>{
 const calls=[];
 const result=await synthesizeResearch(body,{
  env:{GEMINI_API_KEY:"gemini-test-secret-123456",GROQ_API_KEY:"groq-test-secret-123456"},
  fetchImpl:async(url,options)=>{
   calls.push({url,options});
   if(url.includes("generativelanguage")) return {ok:false,status:503};
   return response(chatAnswer);
  }
 });
 assert.equal(calls.length,2);
 assert.match(calls[1].url,/api\.groq\.com/);
 assert.equal(calls[1].options.headers.Authorization,"Bearer groq-test-secret-123456");
 assert.equal(result.provider,"groq");
 assert.equal(result.answer,"Fact from source [S1].");
});

test("supports OpenRouter as a configured research provider",async()=>{
 let sent;
 const result=await synthesizeResearch(body,{
  env:{VEER_RESEARCH_PROVIDER:"openrouter",OPENROUTER_API_KEY:"openrouter-test-secret-123456",OPENROUTER_MODEL:"anthropic/claude-test"},
  fetchImpl:async(url,options)=>{sent={url,options};return response(chatAnswer);}
 });
 assert.match(sent.url,/openrouter\.ai/);
 assert.match(sent.options.body,/anthropic\/claude-test/);
 assert.equal(result.provider,"openrouter");
});

test("fails closed if no provider key is configured",async()=>{
 let called=false;
 await assert.rejects(synthesizeResearch(body,{env:{},fetchImpl:async()=>{called=true;}}),{status:503});
 assert.equal(called,false);
});

test("returns a bounded provider error when all configured providers fail",async()=>{
 await assert.rejects(synthesizeResearch(body,{
  env:{GEMINI_API_KEY:"gemini-test-secret-123456",GROQ_API_KEY:"groq-test-secret-123456"},
  fetchImpl:async()=>({ok:false,status:503})
 }),{status:502});
});
