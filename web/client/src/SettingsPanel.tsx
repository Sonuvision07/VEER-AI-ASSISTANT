import{useEffect,useRef,useState}from"react";
type Props={knowledgeToken:string;useKnowledgeBrain:boolean;onKnowledgeTokenChange:(value:string)=>void;onUseKnowledgeBrainChange:(value:boolean)=>void;language:string;rate:number;voiceName:string;responseStyle:string;responseLength:string;responseLanguage:string;beginnerMode:boolean;onResponseStyleChange:(value:string)=>void;onResponseLengthChange:(value:string)=>void;onResponseLanguageChange:(value:string)=>void;onBeginnerModeChange:(value:boolean)=>void;onVoiceNameChange:(value:string)=>void;onLanguageChange:(value:string)=>void;onRateChange:(value:number)=>void};

type KnowledgeItem={id:string;topic:string;summary:string;sources?:Array<{title:string;url:string;snippet?:string}>;review_status?:string;last_verified_at?:string|null;review_after?:string;stale:boolean};
function isSafeKnowledgeSourceUrl(value:unknown):value is string{if(typeof value!=="string")return false;try{const url=new URL(value);return (url.protocol==="https:"||url.protocol==="http:")&&Boolean(url.hostname)&&!url.username&&!url.password}catch{return false}}
export default function SettingsPanel({knowledgeToken,useKnowledgeBrain,onKnowledgeTokenChange,onUseKnowledgeBrainChange,language,rate,voiceName,responseStyle,responseLength,responseLanguage,beginnerMode,onResponseStyleChange,onResponseLengthChange,onResponseLanguageChange,onBeginnerModeChange,onVoiceNameChange,onLanguageChange,onRateChange}:Props){
 const[open,setOpen]=useState(false),[voices,setVoices]=useState<SpeechSynthesisVoice[]>([]),[knowledge,setKnowledge]=useState<KnowledgeItem[]>([]),[knowledgeBusy,setKnowledgeBusy]=useState(false),[knowledgeError,setKnowledgeError]=useState(""),[knowledgeLoaded,setKnowledgeLoaded]=useState(false);
 const knowledgeRequestId=useRef(0);
 useEffect(()=>{const synth=window.speechSynthesis;if(!synth)return;const refresh=()=>setVoices(synth.getVoices());refresh();synth.addEventListener("voiceschanged",refresh);return()=>synth.removeEventListener("voiceschanged",refresh)},[]);
 const matching=voices.filter(v=>v.lang.toLowerCase().startsWith(language.toLowerCase().split("-")[0]));
 useEffect(()=>{knowledgeRequestId.current+=1;setKnowledge([]);setKnowledgeLoaded(false);setKnowledgeError("");setKnowledgeBusy(false);},[knowledgeToken,useKnowledgeBrain]);


 async function loadKnowledge(){
  if(!useKnowledgeBrain){setKnowledgeError("Enable VEER Knowledge Brain first.");return}
  if(!knowledgeToken.trim()){setKnowledgeError("Enter the cloud token above first.");return}
  const requestId=++knowledgeRequestId.current;setKnowledgeBusy(true);setKnowledgeError("");
  try{const response=await fetch("/api/knowledge/list",{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+knowledgeToken},body:"{}"});
   const data=await response.json();if(!response.ok||!data.ok)throw new Error(data.error||"Could not load knowledge");
   if(requestId!==knowledgeRequestId.current)return;
   setKnowledge(Array.isArray(data.knowledge)?data.knowledge:[]);setKnowledgeLoaded(true);
  }catch(error){if(requestId===knowledgeRequestId.current)setKnowledgeError(error instanceof Error?error.message:"Knowledge library unavailable")}
  finally{if(requestId===knowledgeRequestId.current)setKnowledgeBusy(false)}
 }
 async function reviewKnowledge(item:KnowledgeItem,status:"verified"|"needs_review"){
  if(!useKnowledgeBrain){setKnowledgeError("Enable VEER Knowledge Brain first.");return}
  if(!knowledgeToken.trim()){setKnowledgeError("Enter the cloud token above first.");return}
  const requestId=++knowledgeRequestId.current;setKnowledgeBusy(true);setKnowledgeError("");
  try{const response=await fetch("/api/knowledge/review",{method:"POST",headers:{"Content-Type":"application/json",Authorization:"Bearer "+knowledgeToken},body:JSON.stringify({knowledge_id:item.id,review_status:status})});
   const data=await response.json();if(!response.ok||!data.ok)throw new Error(data.error||"Could not update review status");
   if(requestId!==knowledgeRequestId.current)return;
   setKnowledge(old=>old.map(row=>row.id===item.id?{...row,review_status:status,last_verified_at:data.knowledge.last_verified_at,review_after:data.knowledge.review_after,stale:status==="verified"?false:row.stale}:row));
  }catch(error){if(requestId===knowledgeRequestId.current)setKnowledgeError(error instanceof Error?error.message:"Review update failed")}
  finally{if(requestId===knowledgeRequestId.current)setKnowledgeBusy(false)}
 }
 function preview(){const synth=window.speechSynthesis;if(!synth)return;synth.cancel();const u=new SpeechSynthesisUtterance(language.startsWith("hi")?"Namaste! Main VEER hoon.":"Hello! I am VEER.");u.lang=language;u.rate=rate;const v=matching.find(x=>x.name===voiceName);if(v)u.voice=v;synth.speak(u)}
 return <section className="settings-panel">
  <button className="settings-toggle" onClick={()=>setOpen(v=>!v)} aria-expanded={open}>⚙ VEER SETTINGS <span>{open?"Hide":"Customize voice"}　⌄</span></button>
  {open&&<div className="settings-content">
   <div className="setting-field"><span><input type="checkbox" checked={useKnowledgeBrain} onChange={e=>onUseKnowledgeBrainChange(e.target.checked)}/> Use VEER Knowledge Brain</span><small>Uses private saved knowledge + live web sources instead of the normal chat provider. Text questions only.</small><label className="setting-field"><span>Cloud access token</span><input type="password" autoComplete="off" spellCheck={false} value={knowledgeToken} onChange={e=>onKnowledgeTokenChange(e.target.value)} placeholder="Paste server token (not saved)"/><small>Session only: kept in page memory and cleared on reload. Sent to your VEER server over HTTPS. Configure the same token as VEER_CLOUD_API_TOKEN in server environment settings. Never share it.</small></label></div>

   <section className="setting-field knowledge-review-panel">
    <span>Knowledge review</span>
    <small>Load your saved knowledge, check its sources, then explicitly approve reliable entries. Approval records the review time.</small>
    {!useKnowledgeBrain&&<small>Enable VEER Knowledge Brain above to load or review saved entries.</small>}
    <button type="button" onClick={()=>void loadKnowledge()} disabled={knowledgeBusy||!useKnowledgeBrain||!knowledgeToken.trim()}>{knowledgeBusy?"Working…":"Load saved knowledge"}</button>
    {knowledgeError&&<small role="alert">{knowledgeError}</small>}
    {knowledge.map(item=><article className="knowledge-review-item" key={item.id}>
      <strong>{item.topic}</strong>
      <small>{item.review_status==="verified"?"Verified":"Needs review"}{item.stale?" · Review due":""}</small>
      <p>{item.summary}</p>
      {item.sources?.length? <ul className="knowledge-review-sources">{item.sources.map((source,index)=><li key={`${item.id}-source-${index}`}>{isSafeKnowledgeSourceUrl(source.url)?<a href={source.url} target="_blank" rel="noopener noreferrer">{source.title||source.url}</a>:<span>{source.title||"Untrusted source URL"}</span>}{source.snippet&&<p>{source.snippet}</p>}</li>)}</ul>:<small>No source details were saved for this item.</small>}
      {(!item.sources?.length||!item.sources.every(source=>isSafeKnowledgeSourceUrl(source.url)))&&<small>Approval is disabled until this entry has at least one safe HTTP(S) source. Check the source links before approving.</small>}
      <div><button type="button" disabled={knowledgeBusy||!useKnowledgeBrain||item.review_status==="verified"||!item.sources?.length||!item.sources.every(source=>typeof source.url==="string"&&/^https?:\/\//i.test(source.url))} onClick={()=>void reviewKnowledge(item,"verified")}>Approve</button><button type="button" disabled={knowledgeBusy||!useKnowledgeBrain||item.review_status!=="verified"} onClick={()=>void reviewKnowledge(item,"needs_review")}>Needs review</button></div>
    </article>)}
    {knowledgeLoaded&&knowledge.length===0&&!knowledgeBusy&&<small>No saved knowledge found.</small>}{!knowledgeLoaded&&<small>Load the library to see entries awaiting review.</small>}
   </section>
   <label className="setting-field"><span>Response style</span><select value={responseStyle} onChange={e=>onResponseStyleChange(e.target.value)}><option value="normal">Normal</option><option value="friendly">Friendly</option><option value="professional">Professional</option></select></label>
   <label className="setting-field"><span>Response length</span><select value={responseLength} onChange={e=>onResponseLengthChange(e.target.value)}><option value="balanced">Balanced</option><option value="short">Short</option><option value="detailed">Detailed</option></select></label>
   <label className="setting-field"><span>Reply language</span><select value={responseLanguage} onChange={e=>onResponseLanguageChange(e.target.value)}><option value="auto">Automatic</option><option value="hindi">Hindi</option><option value="hinglish">Hinglish</option><option value="english">English</option></select></label>
   <label className="setting-field"><span><input type="checkbox" checked={beginnerMode} onChange={e=>onBeginnerModeChange(e.target.checked)}/> Beginner-friendly explanations</span><small>Uses simpler words and step-by-step explanations.</small></label>
   <label className="setting-field"><span>Voice language</span><select value={language} onChange={e=>onLanguageChange(e.target.value)}><option value="hi-IN">Hindi (India)</option><option value="en-IN">English (India)</option><option value="en-US">English (US)</option></select></label>
   <label className="setting-field"><span>Installed voice</span><select value={voiceName} onChange={e=>onVoiceNameChange(e.target.value)}><option value="">Automatic ({language})</option>{matching.map(v=><option key={v.name} value={v.name}>{v.name} · {v.lang}</option>)}</select><button type="button" className="voice-preview" onClick={preview}>▶ Preview voice</button><small>Voice options depend on voices installed in this browser/device.</small></label>
   <label className="setting-field"><span>Speaking speed <b>{rate.toFixed(1)}×</b></span><input type="range" min="0.7" max="1.3" step="0.1" value={rate} onChange={e=>onRateChange(Number(e.target.value))}/><small>Applies to VEER voice replies.</small></label>
  </div>}
 </section>
}