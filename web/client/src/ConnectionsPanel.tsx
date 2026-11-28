import {useEffect,useState} from "react";

type Props = {
  puterSignedIn: boolean;
  onConnectPuter: () => void;
  onDisconnectPuter: () => void;
};

type Health = { ok?: boolean; aiConfigured?: boolean; model?: string };

const providers = [
  { id: "openai", name: "OpenAI / ChatGPT API", detail: "Connect with an OpenAI API key. A ChatGPT subscription alone does not include API credits.", docs: "https://platform.openai.com/api-keys", kind: "api" },
  { id: "claude", name: "Anthropic Claude", detail: "Connect with an Anthropic API key.", docs: "https://console.anthropic.com/settings/keys", kind: "api" },
  { id: "grok", name: "xAI Grok", detail: "Connect with an xAI API key.", docs: "https://console.x.ai/", kind: "api" },
  { id: "openrouter", name: "OpenRouter", detail: "One API key can provide access to multiple supported models.", docs: "https://openrouter.ai/keys", kind: "api" },
];

export default function ConnectionsPanel({puterSignedIn,onConnectPuter,onDisconnectPuter}:Props) {
  const [open,setOpen] = useState(false);
  const [health,setHealth] = useState<Health|null>(null);
  const [healthError,setHealthError] = useState("");
  useEffect(() => {
    let live = true;
    fetch("/api/health").then(async response => {
      if (!response.ok) throw new Error("Connection status is unavailable.");
      return await response.json() as Health;
    }).then(data => { if(live) setHealth(data); })
      .catch(() => { if(live) setHealthError("Could not check server-side provider status."); });
    return () => { live = false; };
  }, []);
  const geminiReady = health?.aiConfigured === true;
  return <section className="connections-panel">
    <button className="connections-toggle" onClick={()=>setOpen(v=>!v)} aria-expanded={open}>
      <span>⧉ VEER CONNECTIONS & PLUGINS</span>
      <small>{open ? "Hide connections" : "Manage AI providers and apps"}　⌄</small>
    </button>
    {open && <div className="connections-content">
      <p className="connections-intro">Connect AI providers and external apps. VEER only shows a provider as connected when its supported sign-in or credential check succeeds.</p>
      <div className="connection-group-title">AI PROVIDERS</div>
      <article className="connection-card">
        <div className="connection-card-main"><b>Puter · Claude models</b><span>Account sign-in through Puter. Model access depends on your Puter account.</span></div>
        <div className="connection-card-action"><em className={puterSignedIn?"connected":"not-connected"}>{puterSignedIn?"Connected":"Not connected"}</em>{puterSignedIn?<button onClick={onDisconnectPuter}>Disconnect</button>:<button onClick={onConnectPuter}>Connect account</button>}</div>
      </article>
      <article className="connection-card">
        <div className="connection-card-main"><b>Google Gemini</b><span>{health?.model ? "Server model: "+health.model : "Server-side API connection"}</span></div>
        <div className="connection-card-action"><em className={geminiReady?"connected":"not-connected"}>{healthError?"Status unknown":geminiReady?"Configured":"Needs setup"}</em><a href="https://aistudio.google.com/app/apikey" target="_blank" rel="noreferrer">Get API key ↗</a></div>
        <small className="connection-note">For the web app, add GEMINI_API_KEY to the server environment. Never paste keys into chat or browser storage.</small>
      </article>
      {providers.map(provider=><article className="connection-card" key={provider.id}>
        <div className="connection-card-main"><b>{provider.name}</b><span>{provider.detail}</span></div>
        <div className="connection-card-action"><em className="not-connected">Not connected on web</em><a href={provider.docs} target="_blank" rel="noreferrer">API setup ↗</a></div>
        <small className="connection-note">Web integration and secure credential validation are not implemented yet.</small>
      </article>)}
      <div className="connection-group-title">APP CONNECTORS</div>
      <div className="connection-apps">
        {["GitHub","Google Drive","Gmail","Google Calendar"].map(name=><div className="connection-app" key={name}><b>{name}</b><span>Web connector · coming next</span></div>)}
      </div>
      <p className="connections-footnote">API access may be billed separately by each provider. OAuth/account sign-in and API-key access are different connection methods.</p>
    </div>}
  </section>;
}
