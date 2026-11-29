import {useEffect,useState} from "react";
import {listConnections} from "./connectionRegistry";

type Props = { puterSignedIn:boolean; onConnectPuter:()=>void; onDisconnectPuter:()=>void };
type Health={ok?:boolean;aiConfigured?:boolean;model?:string;activeProvider?:string|null;configuredProviders?:string[]};
const docs:Record<string,string>={gemini:"https://aistudio.google.com/app/apikey",openai:"https://platform.openai.com/api-keys",xai:"https://console.x.ai/",groq:"https://console.groq.com/keys",openrouter:"https://openrouter.ai/keys"};

export default function ConnectionsPanel({puterSignedIn,onConnectPuter,onDisconnectPuter}:Props){
 const[open,setOpen]=useState(false),[health,setHealth]=useState<Health|null>(null),[healthError,setHealthError]=useState("");
 useEffect(()=>{let live=true;fetch("/api/health").then(async r=>await r.json() as Health).then(d=>{if(live)setHealth(d)}).catch(()=>{if(live)setHealthError("Could not check server provider status.")});return()=>{live=false}},[]);
 const configured=(id:string)=>health?.configuredProviders?.includes(id)===true;
 const models=listConnections("model-provider"),tools=listConnections("tool-connector");
 return <section className="connections-panel">
 <button className="connections-toggle" onClick={()=>setOpen(v=>!v)} aria-expanded={open}><span>⧉ VEER CONNECTIONS & PLUGINS</span><small>{open?"Hide connections":"Manage AI providers and apps"}　⌄</small></button>
 {open&&<div className="connections-content"><p className="connections-intro">Model access and app/tool connections are separate. Web API keys stay server-side, not in browser storage.</p>
 <div className="connection-group-title">AI PROVIDERS (MODEL ACCESS)</div>
 <article className="connection-card"><div className="connection-card-main"><b>Puter · models available through Puter</b><span>Account connection; model availability depends on Puter. This is separate from direct Anthropic account authentication.</span></div><div className="connection-card-action"><em className={puterSignedIn?"connected":"not-connected"}>{puterSignedIn?"Connected":"Not connected"}</em>{puterSignedIn?<button onClick={onDisconnectPuter}>Disconnect</button>:<button onClick={onConnectPuter}>Connect account</button>}</div></article>
 {models.map(p=><article className="connection-card" key={p.id}><div className="connection-card-main"><b>{p.name}</b><span>{p.description}</span></div><div className="connection-card-action"><em className={p.auth==="unsupported"?"not-connected":configured(p.id)?"connected":"not-connected"}>{p.auth==="unsupported"?"Unsupported auth":healthError?"Status unknown":configured(p.id)?"Configured on server":"Needs server key"}</em>{docs[p.id]&&<a href={docs[p.id]} target="_blank" rel="noreferrer">API setup ↗</a>}</div><small className="connection-note">{p.id==="gemini"&&health?.model?"Active server model: "+health.model:"API access may be separately billed. Consumer subscriptions do not automatically grant API access."} {p.id==="anthropic"?"Only documented third-party API/auth methods may be enabled.":""}</small></article>)}
 <div className="connection-group-title">APP / TOOL CONNECTORS</div>{tools.map(p=><article className="connection-card" key={p.id}><div className="connection-card-main"><b>{p.name}</b><span>{p.description}</span></div><div className="connection-card-action"><em className="not-connected">Not connected</em><span>Coming next</span></div></article>)}
 <p className="connections-footnote">Connection status here reflects configured API providers or existing Puter sign-in. OAuth connectors shown as coming next are not yet implemented.</p></div>}</section>;
}
