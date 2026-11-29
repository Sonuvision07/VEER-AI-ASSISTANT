import {useEffect,useState} from "react";
import {isValidKnowledgeBackupChecksum, matchesKnowledgeBackupChecksum} from "../lib/backupChecksum.js";
import {collectKnowledgeBackupLinks} from "../lib/backupRestore.js";

type Props = {
  puterSignedIn: boolean;
  onConnectPuter: () => void;
  onDisconnectPuter: () => void;
};
type Health = { ok?: boolean; aiConfigured?: boolean; model?: string; activeProvider?: string | null; configuredProviders?: string[] };
type ProviderId = "gemini" | "groq" | "openrouter" | "openai" | "xai";
type Credential = { provider: ProviderId; updatedAt: string };
type KnowledgeItem = { id:string; title:string; content:string; source_url:string; source_name:string; verification_status:string; created_at:string };
type QualityConflict = { first_id:string; first_title:string; first_content:string; first_source_url:string; first_source_name:string; first_status:string; second_id:string; second_title:string; second_content:string; second_source_url:string; second_source_name:string; second_status:string };
type PotentialContradiction = QualityConflict & { flagged:boolean; reasons:string[] };
type DuplicateCandidate = { first:KnowledgeItem; second:KnowledgeItem; similarity:number; exact:boolean };
type DuplicateLink = { id:string; title:string; source_url:string; verification_status:string; duplicate_of:string; canonical_title:string; canonical_source_url:string };
type KnowledgeUpdate = { candidate_id:string; candidate_title:string; candidate_content:string; candidate_source_url:string; candidate_source_name:string; candidate_status:string; candidate_created_at:string; previous_id:string; previous_title:string; previous_source_url:string; previous_source_name:string; previous_status:string; previous_created_at:string };
type QualitySource = { id:string; title:string; source_url:string; source_name:string; verification_status:string; created_at:string };
type SourceComparison = { normalized_title:string; display_title:string; record_count:number; distinct_source_count:number; distinct_content_count:number; sources:QualitySource[] };
type ReviewQueueItem = KnowledgeItem & { review_priority:"high"|"normal"|"low"; distinct_source_count?:number };
type StaleKnowledgeItem = KnowledgeItem & { last_checked_at?:string|null; next_check_at?:string|null; refresh_attempts?:number };
type ReliabilityItem = { id:string; title:string; source_url:string; source_name:string; verification_status:string; created_at:string; score:number; label:string; factors:string[] };
type QualityReport = { possibleConflicts:QualityConflict[]; staleItems:StaleKnowledgeItem[]; sourceComparisons:SourceComparison[]; reviewQueue:ReviewQueueItem[]; reliabilityItems:ReliabilityItem[]; policy:string };
const providers: {id:ProviderId;name:string;detail:string;docs:string}[] = [
  { id:"gemini", name:"Google Gemini", detail:"Google AI models and multimodal APIs.", docs:"https://aistudio.google.com/app/apikey" },
  { id:"groq", name:"Groq", detail:"Fast inference for supported open models.", docs:"https://console.groq.com/keys" },
  { id:"openrouter", name:"OpenRouter", detail:"One API key for multiple model providers.", docs:"https://openrouter.ai/keys" },
  { id:"openai", name:"OpenAI API", detail:"OpenAI models; API billing is separate from ChatGPT subscriptions.", docs:"https://platform.openai.com/api-keys" },
  { id:"xai", name:"xAI Grok", detail:"Grok models through the xAI API.", docs:"https://console.x.ai/" },
];

export default function ConnectionsPanel({puterSignedIn,onConnectPuter,onDisconnectPuter}:Props) {
  const [open,setOpen] = useState(false);
  const [health,setHealth] = useState<Health|null>(null);
  const [healthError,setHealthError] = useState("");
  const [adminToken,setAdminToken] = useState("");
  const [provider,setProvider] = useState<ProviderId>("gemini");
  const [apiKey,setApiKey] = useState("");
  const [credentials,setCredentials] = useState<Credential[]>([]);
  const [vaultMessage,setVaultMessage] = useState("");
  const [vaultBusy,setVaultBusy] = useState(false);
  const [vaultReady,setVaultReady] = useState(false);
  const [knowledgeItems,setKnowledgeItems] = useState<KnowledgeItem[]>([]);
  const [knowledgeBusy,setKnowledgeBusy] = useState(false);
  const [knowledgeMessage,setKnowledgeMessage] = useState("");
  const [knowledgeFilter,setKnowledgeFilter] = useState<"all"|"unverified"|"verified"|"rejected">("unverified");
  const [knowledgeQuery,setKnowledgeQuery] = useState("");
  const [qualityReport,setQualityReport] = useState<QualityReport | null>(null);
  const [contradictions,setContradictions] = useState<PotentialContradiction[]>([]);
  const [contradictionPolicy,setContradictionPolicy] = useState("");
  const [knowledgeUpdates,setKnowledgeUpdates] = useState<KnowledgeUpdate[]>([]);
  const [updatePolicy,setUpdatePolicy] = useState("");
  const [duplicateCandidates,setDuplicateCandidates] = useState<DuplicateCandidate[]>([]);
  const [duplicatePolicy,setDuplicatePolicy] = useState("");
  const [duplicateLinks,setDuplicateLinks] = useState<DuplicateLink[]>([]);
  const [restoreItems,setRestoreItems] = useState<unknown[] | null>(null);
  const [restoreChecksum,setRestoreChecksum] = useState<string>("");
  const [restoreAudits,setRestoreAudits] = useState<any[]>([]);
  const [restorePreview,setRestorePreview] = useState<{valid:number;invalid:number;statuses:{unverified:number;verified:number;rejected:number};linksValid:number;linksInvalid:number;linksMissingTarget:number} | null>(null);
  const [restoreProgress,setRestoreProgress] = useState("");

  useEffect(() => {
    let live = true;
    fetch("/api/health").then(async response => await response.json() as Health)
      .then(data => { if(live) setHealth(data); })
      .catch(() => { if(live) setHealthError("Could not check server-side provider status."); });
    return () => { live = false; };
  }, []);

  async function vaultRequest(method:"GET"|"POST"|"DELETE", body?:Record<string,string>) {
    if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
    const response = await fetch("/api/providers/keys", {
      method,
      headers: { "Authorization": "Bearer " + adminToken.trim(), ...(body ? {"Content-Type":"application/json"} : {}) },
      ...(body ? {body:JSON.stringify(body)} : {}),
      cache:"no-store",
    });
    const data = await response.json().catch(()=>({}));
    if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Vault request failed ("+response.status+").");
    return data;
  }
  async function refreshVault() {
    setVaultBusy(true); setVaultMessage("");
    try {
      const data = await vaultRequest("GET") as {credentials?:Credential[]};
      setCredentials(Array.isArray(data.credentials)?data.credentials:[]);
      setVaultReady(true); setVaultMessage("Encrypted vault connected.");
    } catch(error) { setVaultReady(false); setVaultMessage(error instanceof Error?error.message:"Could not connect to vault."); }
    finally { setVaultBusy(false); }
  }
  async function refreshKnowledge() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const params = new URLSearchParams({status:knowledgeFilter});
      if (knowledgeQuery.trim()) params.set("q", knowledgeQuery.trim());
      const response = await fetch("/api/knowledge/manage?" + params.toString(), {
        headers: { "Authorization": "Bearer " + adminToken.trim() }, cache:"no-store"
      });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Knowledge review request failed ("+response.status+").");
      setKnowledgeItems(Array.isArray(data.items) ? data.items : []);
      setKnowledgeMessage("Pending knowledge loaded.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not load pending knowledge."); }
    finally { setKnowledgeBusy(false); }
  }
  async function refreshQuality() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/quality", {
        headers: { "Authorization": "Bearer " + adminToken.trim() }, cache:"no-store"
      });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Quality report failed ("+response.status+").");
      setQualityReport(data as QualityReport);
      setKnowledgeMessage("Knowledge quality report refreshed.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not load quality report."); }
    finally { setKnowledgeBusy(false); }
  }
  async function refreshKnowledgeItem(knowledgeId:string) {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      const response = await fetch("/api/knowledge/refresh", {
        method:"POST",
        headers:{ "Authorization":"Bearer "+adminToken.trim(), "Content-Type":"application/json" },
        body:JSON.stringify({knowledgeId}), cache:"no-store"
      });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Knowledge refresh failed ("+response.status+").");
      await refreshQuality();
      setKnowledgeMessage("Refresh complete: "+(data.discovered ?? 0)+" new source record(s) saved as unverified. Original record remains unchanged.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not refresh knowledge."); }
    finally { setKnowledgeBusy(false); }
  }
  async function runKnowledgeMonitor() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/monitor", {
        method:"POST", headers:{ "Authorization":"Bearer "+adminToken.trim() }, cache:"no-store"
      });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Source monitor failed ("+response.status+").");
      const count = typeof data.checked === "number" ? data.checked : 0;
      const discovered = Array.isArray(data.results) ? data.results.reduce((sum:number,item:any)=>sum+(typeof item.discovered==="number"?item.discovered:0),0) : 0;
      setKnowledgeMessage("Source monitor checked "+count+" due records and found "+discovered+" new candidates. New records remain unverified.");
      await refreshQuality();
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not run source monitor."); }
    finally { setKnowledgeBusy(false); }
  }
  async function scanKnowledgeUpdates() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/updates", { headers: { "Authorization":"Bearer " + adminToken.trim() }, cache:"no-store" });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Knowledge update scan failed ("+response.status+").");
      setKnowledgeUpdates(Array.isArray(data.updates)?data.updates:[]);
      setUpdatePolicy(typeof data.policy === "string" ? data.policy : "");
      setKnowledgeMessage("Knowledge update candidates refreshed. Previous records were not changed.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not scan knowledge updates."); }
    finally { setKnowledgeBusy(false); }
  }
  async function scanDuplicates() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/duplicates", { headers: { "Authorization":"Bearer " + adminToken.trim() }, cache:"no-store" });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Duplicate scan failed ("+response.status+").");
      setDuplicateCandidates(Array.isArray(data.duplicates)?data.duplicates:[]);
      setDuplicatePolicy(typeof data.policy === "string" ? data.policy : "");
      setKnowledgeMessage("Duplicate scan complete. No records were changed.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not scan duplicates."); }
    finally { setKnowledgeBusy(false); }
  }
  async function markDuplicate(duplicateId:string,canonicalId:string) {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/duplicates/mark", { method:"POST", headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"}, body:JSON.stringify({duplicateId,canonicalId}) });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Could not mark duplicate ("+response.status+").");
      setDuplicateCandidates(items=>items.filter(pair=>pair.first.id!==duplicateId&&pair.second.id!==duplicateId));
      const linked = await fetch("/api/knowledge/duplicates/linked", {headers:{"Authorization":"Bearer "+adminToken.trim()},cache:"no-store"});
      const linkedData = await linked.json().catch(()=>({}));
      if (linked.ok) setDuplicateLinks(Array.isArray(linkedData.links)?linkedData.links:[]);
      setKnowledgeMessage("Duplicate relationship saved. Both source records remain stored; the marked duplicate is excluded from chat knowledge retrieval.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not mark duplicate."); }
    finally { setKnowledgeBusy(false); }
  }
  async function loadDuplicateLinks() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/duplicates/linked",{headers:{"Authorization":"Bearer "+adminToken.trim()},cache:"no-store"});
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error==="string"?data.error:"Could not load linked duplicates.");
      setDuplicateLinks(Array.isArray(data.links)?data.links:[]);
      setKnowledgeMessage("Loaded saved duplicate relationships.");
    } catch(error) { setKnowledgeMessage(error instanceof Error?error.message:"Could not load duplicate relationships."); }
    finally { setKnowledgeBusy(false); }
  }
  async function unlinkDuplicate(duplicateId:string,canonicalId:string) {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/duplicates/unlink", {method:"POST",headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},body:JSON.stringify({duplicateId,canonicalId})});
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error==="string"?data.error:"Could not unlink duplicate ("+response.status+").");
      const linked = await fetch("/api/knowledge/duplicates/linked",{headers:{"Authorization":"Bearer "+adminToken.trim()},cache:"no-store"});
      const linkedData = await linked.json().catch(()=>({}));
      if (linked.ok) setDuplicateLinks(Array.isArray(linkedData.links)?linkedData.links:[]);
      setKnowledgeMessage("Duplicate relationship removed. The record itself was kept and can be retrieved again.");
    } catch(error) { setKnowledgeMessage(error instanceof Error?error.message:"Could not unlink duplicate."); }
    finally { setKnowledgeBusy(false); }
  }
  async function downloadKnowledgeBackup() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const firstResponse = await fetch("/api/knowledge/backup?offset=0&limit=500", { headers:{"Authorization":"Bearer "+adminToken.trim()}, cache:"no-store" });
      const first = await firstResponse.json().catch(()=>({}));
      if (!firstResponse.ok) throw new Error(typeof first.error === "string" ? first.error : "Backup failed ("+firstResponse.status+").");
      if (first.format !== "veer-knowledge-backup" || first.version !== 2 || first.offset !== 0 || !Array.isArray(first.items)
        || !Number.isSafeInteger(first.total) || first.total < 0 || first.items.length > 500) {
        throw new Error("The first backup page has invalid metadata; no file was created.");
      }
      const items = [...first.items];
      const total = first.total;
      for (let offset=items.length; offset<total; offset+=500) {
        const response = await fetch("/api/knowledge/backup?offset="+offset+"&limit=500", { headers:{"Authorization":"Bearer "+adminToken.trim()}, cache:"no-store" });
        const page = await response.json().catch(()=>({}));
        if (!response.ok) throw new Error(typeof page.error === "string" ? page.error : "Backup page failed ("+response.status+").");
        if (page.format !== first.format || page.version !== first.version || page.offset !== offset || page.total !== total
          || !Array.isArray(page.items) || !page.items.length || page.items.length > 500
          || page.hasMore !== (offset + page.items.length < total)) {
          throw new Error("Backup page metadata is inconsistent or incomplete; no file was created.");
        }
        items.push(...page.items);
      }
      if (items.length !== total || first.hasMore !== (items.length < total)) {
        throw new Error("Backup export is incomplete or changed during pagination; no file was created. Retry the export.");
      }
      const exportedIds = new Set<string>();
      for (const item of items as any[]) {
        if (!item || typeof item.id !== "string" || !/^[a-f0-9]{32,64}$/i.test(item.id) || exportedIds.has(item.id.toLowerCase())) {
          throw new Error("Backup contains a missing or repeated record ID; no file was created.");
        }
        exportedIds.add(item.id.toLowerCase());
      }
      const checksumBytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(items)));
      const checksum = Array.from(new Uint8Array(checksumBytes)).map(byte=>byte.toString(16).padStart(2,"0")).join("");
      const duplicateLinkCount = items.filter((item:any)=>item && typeof item==="object" && item.duplicate_of != null).length;
      const backup = {
        format:"veer-knowledge-backup", version:2, exportedAt:new Date().toISOString(), total:items.length,
        manifest:{item_count:items.length,duplicate_link_count:duplicateLinkCount,checksum_algorithm:"SHA-256"},
        checksum:{algorithm:"SHA-256", value:checksum}, items
      };
      const blob = new Blob([JSON.stringify(backup,null,2)], {type:"application/json"});
      const objectUrl = URL.createObjectURL(blob);
      const link = document.createElement("a"); link.href=objectUrl; link.download="veer-knowledge-backup-"+new Date().toISOString().slice(0,10)+".json";
      document.body.appendChild(link); link.click(); link.remove(); URL.revokeObjectURL(objectUrl);
      setKnowledgeMessage("Backup file prepared with "+items.length+" knowledge record(s).");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not create backup."); }
    finally { setKnowledgeBusy(false); }
  }
  async function restoreKnowledgeBackupFile(file:File) {
    setKnowledgeBusy(true); setKnowledgeMessage(""); setRestoreItems(null); setRestorePreview(null);
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      if (file.size > 10*1024*1024) throw new Error("Backup file is larger than 10 MB.");
      const backup = JSON.parse(await file.text());
      if (backup?.format !== "veer-knowledge-backup" || ![1,2].includes(backup?.version) || !Array.isArray(backup.items)) throw new Error("This is not a supported VEER knowledge backup.");
      if (backup.items.length > 10000) throw new Error("This file contains over 10,000 records. Split it into smaller backups before restoring.");
      if (backup.checksum && !isValidKnowledgeBackupChecksum(backup.checksum)) throw new Error("Unsupported backup checksum format.");
      if (backup.checksum) {
        const checksumBytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(backup.items)));
        const actual = Array.from(new Uint8Array(checksumBytes)).map(byte=>byte.toString(16).padStart(2,"0")).join("");
        if (!matchesKnowledgeBackupChecksum(actual, backup.checksum)) throw new Error("Backup checksum mismatch. File may be corrupted or altered; restore cancelled.");
      }
      if (!backup.checksum) throw new Error("This legacy backup has no checksum. Create a fresh backup before restoring so its integrity can be verified.");
      const integrityResponse = await fetch("/api/knowledge/backup/verify", {
        method:"POST",
        headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},
        body:JSON.stringify({format:backup.format,version:backup.version,items:backup.items,checksum:backup.checksum,manifest:backup.manifest}),
        cache:"no-store"
      });
      const integrity = await integrityResponse.json().catch(()=>({}));
      if (!integrityResponse.ok || integrity.verified !== true) {
        throw new Error(typeof integrity.error === "string" ? integrity.error : "Server-side backup integrity verification failed.");
      }
      let valid=0, invalid=0;
      const statuses={unverified:0,verified:0,rejected:0};
      for (let offset=0; offset<backup.items.length; offset+=500) {
        const response = await fetch("/api/knowledge/restore/preview", { method:"POST", headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"}, body:JSON.stringify({format:backup.format,version:backup.version,items:backup.items.slice(offset,offset+500)}), cache:"no-store" });
        const result = await response.json().catch(()=>({}));
        if (!response.ok) throw new Error(typeof result.error === "string" ? result.error : "Preview failed ("+response.status+").");
        valid += Number(result.valid||0); invalid += Number(result.invalid||0);
        statuses.unverified += Number(result.statuses?.unverified||0);
        statuses.verified += Number(result.statuses?.verified||0);
        statuses.rejected += Number(result.statuses?.rejected||0);
      }
      const backupIds = new Set(backup.items.filter((item:any)=>item && typeof item==="object" && typeof item.id==="string" && /^[a-f0-9]{32,64}$/i.test(item.id)).map((item:any)=>item.id.toLowerCase()));
      let linksValid=0, linksInvalid=0, linksMissingTarget=0;
      for (const item of backup.items as any[]) {
        if (!item || typeof item!=="object" || item.duplicate_of == null) continue;
        if (typeof item.id!=="string" || !/^[a-f0-9]{32,64}$/i.test(item.id) || typeof item.duplicate_of!=="string" || !/^[a-f0-9]{32,64}$/i.test(item.duplicate_of) || item.id.toLowerCase()===item.duplicate_of.toLowerCase()) { linksInvalid++; continue; }
        if (!backupIds.has(item.duplicate_of.toLowerCase())) { linksMissingTarget++; continue; }
        linksValid++;
      }
      setRestoreItems(backup.items);
      setRestorePreview({valid,invalid,statuses,linksValid,linksInvalid,linksMissingTarget});
      setRestoreChecksum(backup.checksum.value.toLowerCase());
      setKnowledgeMessage("Restore preview ready. Nothing has been imported yet.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not preview backup."); }
    finally { setKnowledgeBusy(false); }
  }
  async function applyKnowledgeRestore() {
    if (!restoreItems) return;
    setKnowledgeBusy(true); setKnowledgeMessage(""); setRestoreProgress("Starting restore…");
    try {
      const expectedItemBatches=Math.ceil(restoreItems.length/500);
      const expectedLinkBatches=Math.ceil(collectKnowledgeBackupLinks(restoreItems).length/500);
      const checkpointResponse = await fetch("/api/knowledge/restore/progress?checksum="+encodeURIComponent(restoreChecksum)+"&item_batches="+expectedItemBatches+"&link_batches="+expectedLinkBatches, {headers:{"Authorization":"Bearer "+adminToken.trim()},cache:"no-store"});
      const checkpointData = await checkpointResponse.json().catch(()=>({}));
      if (!checkpointResponse.ok) throw new Error(typeof checkpointData.error==="string"?checkpointData.error:"Could not load saved restore checkpoints.");
      const savedCheckpoints = Array.isArray(checkpointData.checkpoints)?checkpointData.checkpoints:[];
      const checkpointMap = new Map(savedCheckpoints.map((item:any)=>[item.batch_kind+":"+item.batch_index,item]));
      const resume=checkpointData.progress;
      if (resume) setRestoreProgress("Resume found: records "+resume.completedItemBatches+"/"+resume.totalItemBatches+" batches, links "+resume.completedLinkBatches+"/"+resume.totalLinkBatches+" batches already checkpointed. Remaining: "+(resume.remainingItemBatches+resume.remainingLinkBatches)+".");
      let inserted=0, skipped=0, invalid=0;
      const itemBatches=Math.ceil(restoreItems.length/500);
      for (let batchIndex=0; batchIndex<itemBatches; batchIndex++) {
        const offset=batchIndex*500, batch=restoreItems.slice(offset,offset+500), key="items:"+batchIndex;
        const batchDigest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(batch)));
        const batchChecksum = Array.from(new Uint8Array(batchDigest)).map(byte=>byte.toString(16).padStart(2,"0")).join("");
        const saved:any=checkpointMap.get(key);
        if (saved && String(saved.batch_checksum||"").toLowerCase()===batchChecksum) {
          inserted += Number(saved.inserted||0); skipped += Number(saved.skipped||0); invalid += Number(saved.invalid||0);
        } else {
          const response = await fetch("/api/knowledge/restore", { method:"POST", headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"}, body:JSON.stringify({format:"veer-knowledge-backup",version:2,items:batch,batch_checksum:{algorithm:"SHA-256",value:batchChecksum}}), cache:"no-store" });
          const result = await response.json().catch(()=>({}));
          if (!response.ok) throw new Error(typeof result.error === "string" ? result.error : "Restore failed ("+response.status+").");
          const counts={inserted:Number(result.inserted||0),skipped:Number(result.skipped||0),invalid:Number(result.invalid||0)};
          const savedResponse=await fetch("/api/knowledge/restore/checkpoint",{method:"POST",headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},body:JSON.stringify({checksum:restoreChecksum,batchChecksum,kind:"items",batchIndex,...counts}),cache:"no-store"});
          const savedResult=await savedResponse.json().catch(()=>({}));
          if(!savedResponse.ok) throw new Error(typeof savedResult.error==="string"?savedResult.error:"Batch was imported but its checkpoint could not be saved; retry is safe.");
          inserted+=counts.inserted; skipped+=counts.skipped; invalid+=counts.invalid;
        }
        setRestoreProgress("Knowledge records: batch "+(batchIndex+1)+"/"+itemBatches+" complete · "+Math.min(offset+batch.length,restoreItems.length)+"/"+restoreItems.length+" processed (saved batches are skipped)");
      }
      const backupLinks = collectKnowledgeBackupLinks(restoreItems);
      let linked=0, linkSkipped=0, linkInvalid=0;
      const linkBatches=Math.ceil(backupLinks.length/500);
      for (let batchIndex=0; batchIndex<linkBatches; batchIndex++) {
        const offset=batchIndex*500, batch=backupLinks.slice(offset,offset+500), key="links:"+batchIndex;
        const linkDigest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(batch)));
        const linkChecksum = Array.from(new Uint8Array(linkDigest)).map(byte=>byte.toString(16).padStart(2,"0")).join("");
        const saved:any=checkpointMap.get(key);
        if (saved && String(saved.batch_checksum||"").toLowerCase()===linkChecksum) { linked+=Number(saved.linked||0); linkSkipped+=Number(saved.skipped||0); }
        else {
          setRestoreProgress("Restoring duplicate links: batch "+(batchIndex+1)+"/"+linkBatches+"…");
          const response = await fetch("/api/knowledge/restore/links", {method:"POST",headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},body:JSON.stringify({format:"veer-knowledge-backup",version:2,links:batch,batch_checksum:{algorithm:"SHA-256",value:linkChecksum}}),cache:"no-store"});
          const result = await response.json().catch(()=>({}));
          if (!response.ok) throw new Error(typeof result.error==="string"?result.error:"Duplicate link restore failed ("+response.status+").");
          const counts={linked:Number(result.linked||0),skipped:Number(result.skipped||0)};
          const savedResponse=await fetch("/api/knowledge/restore/checkpoint",{method:"POST",headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},body:JSON.stringify({checksum:restoreChecksum,batchChecksum:linkChecksum,kind:"links",batchIndex,...counts}),cache:"no-store"});
          const savedResult=await savedResponse.json().catch(()=>({}));
          if(!savedResponse.ok) throw new Error(typeof savedResult.error==="string"?savedResult.error:"Duplicate links were applied but their checkpoint could not be saved; retry is safe.");
          linked+=counts.linked; linkSkipped+=counts.skipped;
        }
      }
      let auditMessage = "Audit not saved.";
      try {
        const auditResponse = await fetch("/api/knowledge/restore/audit", {method:"POST",headers:{"Authorization":"Bearer "+adminToken.trim(),"Content-Type":"application/json"},body:JSON.stringify({
          checksum:restoreChecksum,itemCount:restoreItems.length,inserted,skipped,invalid,
          linksRestored:linked,linksSkipped:linkSkipped,linksInvalid:linkInvalid,
          itemBatchCount:itemBatches,linkBatchCount:linkBatches
        }),cache:"no-store"});
        const auditResult = await auditResponse.json().catch(()=>({}));
        if (!auditResponse.ok) throw new Error(typeof auditResult.error==="string"?auditResult.error:"Audit save failed.");
        auditMessage = "Audit saved · "+auditResult.audit.id;
      } catch(error) { auditMessage = "WARNING: restore completed, but audit could not be saved: "+(error instanceof Error?error.message:"unknown error"); }
      setKnowledgeMessage("Restore complete: "+inserted+" added, "+skipped+" already present, "+invalid+" invalid. Duplicate links restored: "+linked+"; skipped: "+linkSkipped+"; invalid: "+linkInvalid+". "+auditMessage+". Existing records were not overwritten or deleted.");
      setRestoreItems(null); setRestorePreview(null); setRestoreChecksum(""); setRestoreProgress("");
      await refreshKnowledge();
      await loadRestoreAudits();
    } catch(error) {
      setKnowledgeMessage((error instanceof Error ? error.message : "Could not restore backup.")+" Partial batches may already be saved. Your preview is retained; press Confirm restore again to safely resume. Deterministic record IDs make already-imported records skip rather than duplicate.");
      setRestoreProgress("Restore interrupted · preview retained for safe retry");
    }
    finally { setKnowledgeBusy(false); }
  }
  async function loadRestoreAudits() {
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/restore/audits?limit=10", {headers:{"Authorization":"Bearer "+adminToken.trim()},cache:"no-store"});
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error==="string"?data.error:"Could not load restore history.");
      setRestoreAudits(Array.isArray(data.audits)?data.audits:[]);
    } catch(error) { setKnowledgeMessage(error instanceof Error?error.message:"Could not load restore history."); }
  }
  async function scanContradictions() {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      if (!adminToken.trim()) throw new Error("Enter the VEER cloud access token first.");
      const response = await fetch("/api/knowledge/contradictions", { headers: { "Authorization":"Bearer " + adminToken.trim() }, cache:"no-store" });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Contradiction scan failed ("+response.status+").");
      setContradictions(Array.isArray(data.contradictions)?data.contradictions:[]);
      setContradictionPolicy(typeof data.policy === "string" ? data.policy : "");
      setKnowledgeMessage("Potential contradiction scan complete. Compare original sources before deciding.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not scan for contradictions."); }
    finally { setKnowledgeBusy(false); }
  }
  async function reviewKnowledge(knowledgeId:string, verificationStatus:"verified"|"rejected") {
    setKnowledgeBusy(true); setKnowledgeMessage("");
    try {
      const response = await fetch("/api/knowledge/review", {
        method:"POST",
        headers: { "Authorization":"Bearer " + adminToken.trim(), "Content-Type":"application/json" },
        body:JSON.stringify({knowledgeId,verificationStatus}), cache:"no-store"
      });
      const data = await response.json().catch(()=>({}));
      if (!response.ok) throw new Error(typeof data.error === "string" ? data.error : "Could not update knowledge ("+response.status+").");
      setKnowledgeItems(items=>items.filter(item=>item.id!==knowledgeId));
      setKnowledgeMessage(verificationStatus === "verified" ? "Knowledge marked human-reviewed." : "Knowledge rejected.");
    } catch(error) { setKnowledgeMessage(error instanceof Error ? error.message : "Could not update knowledge."); }
    finally { setKnowledgeBusy(false); }
  }
  async function saveKey() {
    setVaultBusy(true); setVaultMessage("");
    try {
      await vaultRequest("POST",{provider,apiKey});
      setApiKey("");
      const data = await vaultRequest("GET") as {credentials?:Credential[]};
      setCredentials(Array.isArray(data.credentials)?data.credentials:[]);
      setVaultReady(true); setVaultMessage(providers.find(p=>p.id===provider)?.name+" key encrypted and saved.");
    } catch(error) { setVaultMessage(error instanceof Error?error.message:"Could not save provider key."); }
    finally { setVaultBusy(false); }
  }
  async function testKey() {
    setVaultBusy(true); setVaultMessage("");
    try {
      const data = await vaultRequest("POST",{provider,action:"test"}) as {test?:{ok?:boolean;message?:string;status?:number}};
      setVaultMessage(data.test?.message || "Provider test completed.");
    } catch(error) { setVaultMessage(error instanceof Error?error.message:"Provider test failed."); }
    finally { setVaultBusy(false); }
  }
  async function deleteKey() {
    if (!window.confirm("Delete the saved "+provider+" API key from VEER's encrypted vault?")) return;
    setVaultBusy(true); setVaultMessage("");
    try {
      await vaultRequest("DELETE",{provider});
      const data = await vaultRequest("GET") as {credentials?:Credential[]};
      setCredentials(Array.isArray(data.credentials)?data.credentials:[]);
      setVaultMessage("Saved key deleted.");
    } catch(error) { setVaultMessage(error instanceof Error?error.message:"Could not delete provider key."); }
    finally { setVaultBusy(false); }
  }
  const geminiReady = health?.configuredProviders?.includes("gemini") === true;
  const isConfigured = (id:string) => health?.configuredProviders?.includes(id) === true;
  const selectedSaved = credentials.some(item=>item.provider===provider);
  return <section className="connections-panel">
    <button className="connections-toggle" onClick={()=>{if(open){setAdminToken("");setApiKey("");setCredentials([]);setVaultReady(false);setKnowledgeItems([]);setKnowledgeMessage("");setVaultMessage("Vault locked. Token cleared from page memory.");}setOpen(v=>!v);}} aria-expanded={open}>
      <span>⧉ VEER CONNECTIONS & PLUGINS</span>
      <small>{open ? "Hide connections" : "Manage AI providers and apps"}　⌄</small>
    </button>
    {open && <div className="connections-content">
      <p className="connections-intro">Connect AI providers and external apps. API keys are encrypted on the server and are never returned to this page.</p>
      <div className="connection-group-title">AI PROVIDERS</div>
      <article className="connection-card">
        <div className="connection-card-main"><b>Puter · Claude models</b><span>Account sign-in through Puter. Model access depends on your Puter account.</span></div>
        <div className="connection-card-action"><em className={puterSignedIn?"connected":"not-connected"}>{puterSignedIn?"Connected":"Not connected"}</em>{puterSignedIn?<button onClick={onDisconnectPuter}>Disconnect</button>:<button onClick={onConnectPuter}>Connect account</button>}</div>
      </article>
      <article className="connection-card">
        <div className="connection-card-main"><b>Google Gemini · Server environment</b><span>{health?.model ? "Server model: "+health.model : "Environment-based API connection"}</span></div>
        <div className="connection-card-action"><em className={geminiReady?"connected":"not-connected"}>{healthError?"Status unknown":geminiReady?"Configured":"Not configured"}</em><a href="https://aistudio.google.com/app/apikey" target="_blank" rel="noreferrer">Get API key ↗</a></div>
      </article>
      {providers.filter(p=>p.id!=="gemini").map(item=><article className="connection-card" key={item.id}>
        <div className="connection-card-main"><b>{item.name}</b><span>{item.detail}</span></div>
        <div className="connection-card-action"><em className={isConfigured(item.id)?"connected":"not-connected"}>{isConfigured(item.id)?"Configured on server":"No environment key"}</em><a href={item.docs} target="_blank" rel="noreferrer">API setup ↗</a></div>
      </article>)}

      <div className="connection-group-title">ENCRYPTED API KEY VAULT</div>
      <p className="connection-note">Use the VEER cloud bearer token configured by the server owner. It stays in memory only and is cleared when this panel is closed or the page is refreshed. Never share this token.</p>
      <label className="connection-note" htmlFor="veer-vault-token">Cloud access token</label>
      <input id="veer-vault-token" type="password" autoComplete="off" value={adminToken} onChange={event=>{setAdminToken(event.target.value);setVaultReady(false);}} placeholder="Enter VEER_CLOUD_API_TOKEN" />
      <div className="connection-card-action"><button disabled={vaultBusy||!adminToken.trim()} onClick={()=>void refreshVault()}>{vaultBusy?"Please wait…":"Unlock encrypted vault"}</button><em className={vaultReady?"connected":"not-connected"}>{vaultReady?"Unlocked":"Locked"}</em></div>
      {vaultReady && <>
        <label className="connection-note" htmlFor="veer-provider-select">AI provider</label>
        <select id="veer-provider-select" value={provider} onChange={event=>setProvider(event.target.value as ProviderId)}>
          {providers.map(item=><option value={item.id} key={item.id}>{item.name}</option>)}
        </select>
        <label className="connection-note" htmlFor="veer-provider-key">API key (input clears after saving)</label>
        <input id="veer-provider-key" type="password" autoComplete="new-password" value={apiKey} onChange={event=>setApiKey(event.target.value)} placeholder="Paste provider API key" />
        <div className="connection-card-action">
          <button disabled={vaultBusy||apiKey.trim().length<8} onClick={()=>void saveKey()}>Encrypt & save</button>
          <button disabled={vaultBusy||!selectedSaved} onClick={()=>void testKey()}>Test saved key</button>
          <button disabled={vaultBusy||!selectedSaved} onClick={()=>void deleteKey()}>Delete key</button>
        </div>
        <p className="connection-note">{selectedSaved?"A saved encrypted key exists for this provider.":"No saved key for this provider."}</p>
        <ul>{credentials.map(item=><li key={item.provider}>{providers.find(p=>p.id===item.provider)?.name || item.provider} · saved {new Date(item.updatedAt).toLocaleString()}</li>)}</ul>
        <button onClick={()=>{setAdminToken("");setApiKey("");setCredentials([]);setVaultReady(false);setVaultMessage("Vault locked. Token cleared from page memory.");}}>Lock vault</button>
      </>}
      {adminToken.trim() && <>
        <div className="connection-group-title">KNOWLEDGE MANAGER</div>
        <p className="connection-note">Review source-backed notes before VEER treats them as human-reviewed. Approval is not a guarantee that a claim is true.</p>
        <div className="knowledge-toolbar">
          <button disabled={knowledgeBusy} onClick={()=>void refreshQuality()}>{knowledgeBusy?"Checking…":"Check knowledge quality"}</button>
          {qualityReport && <span>{qualityReport.possibleConflicts.length} possible conflicts · {qualityReport.staleItems.length} old records</span>}
        </div>
        {qualityReport && <div className="knowledge-quality-report" role="status">
          <p>{qualityReport.policy}</p>
          <div className="knowledge-toolbar">
            <button disabled={knowledgeBusy} onClick={()=>void runKnowledgeMonitor()}>{knowledgeBusy?"Monitoring…":"Run due source checks"}</button>
            <span>Checks up to 5 due records per run</span>
          </div>
          <div className="knowledge-toolbar">
            <button disabled={knowledgeBusy} onClick={()=>void scanKnowledgeUpdates()}>{knowledgeBusy?"Scanning…":"Check for newer knowledge"}</button>
            {knowledgeUpdates.length>0 && <span>{knowledgeUpdates.length} update candidates</span>}
          </div>
          {updatePolicy && <p>{updatePolicy}</p>}
          {knowledgeUpdates.length>0 ? knowledgeUpdates.map(item=><article className="knowledge-item" key={item.candidate_id+item.previous_id}>
            <b>{item.candidate_title}</b>
            <small>New candidate · {item.candidate_source_name} · {new Date(item.candidate_created_at).toLocaleString()}</small>
            <p>{item.candidate_content.slice(0,240)}</p>
            <small>Previous record: {item.previous_source_name} · {new Date(item.previous_created_at).toLocaleString()} · {item.previous_status}</small>
            <p><a href={item.candidate_source_url} target="_blank" rel="noopener noreferrer">Open newer source ↗</a> · <a href={item.previous_source_url} target="_blank" rel="noopener noreferrer">Open previous source ↗</a></p>
          </article>) : <p>No update candidates loaded. Run a scan to check.</p>}
          <div className="knowledge-toolbar">
            <button disabled={knowledgeBusy} onClick={()=>void scanContradictions()}>{knowledgeBusy?"Scanning…":"Scan potential contradictions"}</button>
            {contradictions.length>0 && <span>{contradictions.length} potential flags</span>}
          </div>
          {contradictionPolicy && <p>{contradictionPolicy}</p>}
          {contradictions.length>0 ? contradictions.map(item=><article className="knowledge-item" key={item.first_id+item.second_id}>
            <b>{item.first_title}</b>
            <p>{item.first_source_name}: {item.first_content.slice(0,220)}</p>
            <p>{item.second_source_name}: {item.second_content.slice(0,220)}</p>
            <small>{item.reasons.join(" ")}</small>
            <p><a href={item.first_source_url} target="_blank" rel="noopener noreferrer">Compare first source ↗</a> · <a href={item.second_source_url} target="_blank" rel="noopener noreferrer">Compare second source ↗</a></p>
          </article>) : <p>No potential contradictions flagged yet. Run a scan to check.</p>}
          <div className="knowledge-toolbar">
             <button disabled={knowledgeBusy} onClick={()=>void scanDuplicates()}>{knowledgeBusy?"Scanning…":"Find possible duplicate records"}</button>
             {duplicateCandidates.length>0 && <span>{duplicateCandidates.length} candidates</span>}
           </div>
           {duplicatePolicy && <p>{duplicatePolicy}</p>}
           {duplicateCandidates.length>0 ? duplicateCandidates.map(pair=><article className="knowledge-item" key={pair.first.id+pair.second.id}>
             <b>{pair.similarity*100}% text similarity {pair.exact?"· exact normalized match":"· possible near-duplicate"}</b>
             <p>{pair.first.title} · {pair.first.source_name} · {pair.first.verification_status}</p>
             <p>{pair.second.title} · {pair.second.source_name} · {pair.second.verification_status}</p>
             <p><a href={pair.first.source_url} target="_blank" rel="noopener noreferrer">Open first source ↗</a> · <a href={pair.second.source_url} target="_blank" rel="noopener noreferrer">Open second source ↗</a></p>
             <div className="knowledge-actions"><button disabled={knowledgeBusy} onClick={()=>void markDuplicate(pair.second.id,pair.first.id)}>Mark second as duplicate of first</button><button disabled={knowledgeBusy} onClick={()=>void markDuplicate(pair.first.id,pair.second.id)}>Mark first as duplicate of second</button></div>
           </article>) : <p>No duplicate candidates loaded. Run a scan to check.</p>}
           {duplicateLinks.length>0 && <><b>Explicitly linked duplicate records</b>{duplicateLinks.map(link=><article className="knowledge-item" key={link.id}><p><b>{link.title}</b> is marked as a duplicate of <b>{link.canonical_title}</b></p><p><a href={link.source_url} target="_blank" rel="noopener noreferrer">Duplicate source ↗</a> · <a href={link.canonical_source_url} target="_blank" rel="noopener noreferrer">Canonical source ↗</a></p><button disabled={knowledgeBusy} onClick={()=>void unlinkDuplicate(link.id,link.duplicate_of)}>Unlink relationship</button></article>)}</>}
           <b>Possible same-title conflicts</b>
          {qualityReport.possibleConflicts.length ? qualityReport.possibleConflicts.map((item,i)=><article className="knowledge-item" key={item.first_id+item.second_id}>
            <b>{item.first_title}</b>
            <p>{item.first_source_name}: {item.first_content.slice(0,220)}</p>
            <p>{item.second_source_name}: {item.second_content.slice(0,220)}</p>
            <small>Different source records · compare original sources before deciding</small>
          </article>) : <p>No matching-title differences found in the report.</p>}
          <b>Cross-source comparison</b>
          {qualityReport.sourceComparisons?.length ? qualityReport.sourceComparisons.map(group=><article className="knowledge-item" key={group.normalized_title}>
            <b>{group.display_title}</b>
            <small>{group.distinct_source_count} distinct domains · {group.distinct_content_count} content versions</small>
            {group.sources.map(source=><p key={source.id}>{source.source_name} · {source.verification_status} · <a href={source.source_url} target="_blank" rel="noopener noreferrer">Open source ↗</a></p>)}
          </article>) : <p>No titles with multiple source URLs found.</p>}
          <b>Knowledge reliability signals (not a truth score)</b>
          {qualityReport.reliabilityItems?.length ? qualityReport.reliabilityItems.map(item=><article className="knowledge-item" key={item.id}>
            <div className="knowledge-item-head"><b>{item.title}</b><span>{item.score}/100 · {item.label}</span></div>
            <small>{item.source_name} · {item.verification_status}</small>
            <p>{item.factors.join(" · ")}</p>
            <small>Heuristic metadata only; does not validate factual accuracy or source independence.</small>
          </article>) : <p>No reliability data available.</p>}
          <b>Prioritized review queue</b>
          {qualityReport.reviewQueue?.length ? qualityReport.reviewQueue.map(item=><p key={item.id}><span className={"knowledge-status status-"+item.review_priority}>{item.review_priority.toUpperCase()} priority</span> {item.title} · {item.source_name} · {item.distinct_source_count ?? 1} source domain(s)</p>) : <p>No items currently need review.</p>}
          <b>Records older than 180 days</b>
          {qualityReport.staleItems.length ? qualityReport.staleItems.map(item=><p key={item.id}>{item.title} · {item.source_name} · saved {new Date(item.created_at).toLocaleDateString()} · last checked {item.last_checked_at ? new Date(item.last_checked_at).toLocaleDateString() : "never"} · next check {item.next_check_at ? new Date(item.next_check_at).toLocaleDateString() : "not scheduled"} <button disabled={knowledgeBusy} onClick={()=>void refreshKnowledgeItem(item.id)}>Recheck sources</button></p>) : <p>No records older than 180 days found.</p>}
        </div>}
        <div className="knowledge-toolbar">
          <button disabled={knowledgeBusy} onClick={()=>void loadRestoreAudits()}>Load restore audit history</button>
          {restoreAudits.length>0 && <span>{restoreAudits.length} recent restore(s)</span>}
          <button disabled={knowledgeBusy} onClick={()=>void downloadKnowledgeBackup()}>{knowledgeBusy?"Working…":"Download full knowledge backup"}</button>
          <label className="connection-note">Restore from JSON backup <input type="file" accept="application/json,.json" disabled={knowledgeBusy} onChange={event=>{const file=event.target.files?.[0]; if(file) void restoreKnowledgeBackupFile(file); event.currentTarget.value="";}} /></label>
        </div>
        <p className="connection-note">Version 2 backup is paginated and preserves duplicate relationships as well as review statuses; version 1 backups remain supported. Restore is additive: duplicate records are skipped and existing records are never overwritten or deleted. Keep the downloaded JSON file private.</p>
        {restoreAudits.map((audit:any)=><article className="knowledge-item" key={audit.id}>
          <b>Restore audit · {new Date(audit.created_at).toLocaleString()}</b>
          <p>{audit.inserted} inserted · {audit.skipped} duplicate skips · {audit.invalid} invalid · {audit.item_count} total</p>
          <p>Duplicate links: {audit.links_restored} restored · {audit.links_skipped} skipped · {audit.links_invalid} invalid</p>
          <small>Audit ID: {audit.id} · SHA-256: {audit.checksum}</small>
        </article>)}
        {restorePreview && <article className="knowledge-item">
          {restoreProgress && <p role="status">{restoreProgress}</p>}
          <b>Restore preview — no changes made yet</b>
          <p>{restorePreview.valid} valid record(s) · {restorePreview.invalid} invalid record(s)</p>
          <p>Pending: {restorePreview.statuses.unverified} · Human-reviewed: {restorePreview.statuses.verified} · Rejected: {restorePreview.statuses.rejected}</p>
          <p>Duplicate links in file: {restorePreview.linksValid} structurally valid · {restorePreview.linksMissingTarget} missing target · {restorePreview.linksInvalid} invalid/self-link</p>
          <small>Link counts validate the backup file only. The server may skip links if records already exist, are already linked, or the target is not canonical. Preview cannot confirm factual accuracy.</small>
          <div className="knowledge-actions"><button disabled={knowledgeBusy||restorePreview.valid===0} onClick={()=>void applyKnowledgeRestore()}>Confirm restore ({restorePreview.valid} valid)</button><button disabled={knowledgeBusy} onClick={()=>{setRestoreItems(null);setRestorePreview(null);setRestoreChecksum("");setKnowledgeMessage("Restore preview cancelled.");}}>Cancel</button></div>
        </article>}

        <div className="knowledge-controls">
          <input aria-label="Search saved knowledge" value={knowledgeQuery} onChange={event=>setKnowledgeQuery(event.target.value)} onKeyDown={event=>{if(event.key==="Enter")void refreshKnowledge();}} placeholder="Search title, content or source…" />
          <select aria-label="Knowledge status filter" value={knowledgeFilter} onChange={event=>setKnowledgeFilter(event.target.value as "all"|"unverified"|"verified"|"rejected")}>
            <option value="unverified">Pending review</option><option value="verified">Approved / reviewed</option><option value="rejected">Rejected</option><option value="all">All knowledge</option>
          </select>
        </div>
        <div className="knowledge-toolbar">
          <button disabled={knowledgeBusy} onClick={()=>void refreshKnowledge()}>{knowledgeBusy?"Loading…":"Search / refresh"}</button>
          <span>{knowledgeItems.length} shown · max 40</span>
        </div>
        {knowledgeItems.map(item=>{
          let safeUrl = "";
          try { const parsed = new URL(item.source_url); if (parsed.protocol === "https:" || parsed.protocol === "http:") safeUrl = parsed.toString(); } catch {}
          return <article className="knowledge-item" key={item.id}>
            <div className="knowledge-item-head"><b>{item.title}</b><small>{item.source_name} · {item.created_at ? new Date(item.created_at).toLocaleString() : "Date unavailable"}</small></div>
            <span className={"knowledge-status status-"+item.verification_status}>{item.verification_status==="verified"?"Human-reviewed":item.verification_status==="rejected"?"Rejected":"Pending review"}</span>
            <p>{item.content.length > 420 ? item.content.slice(0,420)+"…" : item.content}</p>
            {safeUrl && <a href={safeUrl} target="_blank" rel="noopener noreferrer">Open source ↗</a>}
            {item.verification_status==="unverified" && <div className="knowledge-actions">
              <button disabled={knowledgeBusy} onClick={()=>void reviewKnowledge(item.id,"verified")}>Approve as reviewed</button>
              <button className="knowledge-reject" disabled={knowledgeBusy} onClick={()=>void reviewKnowledge(item.id,"rejected")}>Reject</button>
            </div>}
          </article>;
        })}
        {!knowledgeItems.length && <p className="connection-note">No matching items loaded. Search or change the status filter, then refresh.</p>}
        {knowledgeMessage && <p className="connection-note" role="status">{knowledgeMessage}</p>}
      </>}
      {vaultMessage && <p className="connection-note" role="status">{vaultMessage}</p>}
      <p className="connections-footnote">Vault requires DATABASE_URL (or POSTGRES_URL), VEER_CLOUD_API_TOKEN (at least 32 characters), VEER_CREDENTIAL_ENCRYPTION_KEY (64 hex characters), and HTTPS. API access may be billed separately. Saved vault keys are not yet wired into chat inference.</p>
      <div className="connection-group-title">APP CONNECTORS</div>
      <div className="connection-apps">
        {["GitHub","Google Drive","Gmail","Google Calendar"].map(name=><div className="connection-app" key={name}><b>{name}</b><span>Web connector · coming next</span></div>)}
      </div>
      <p className="connections-footnote">OAuth/account sign-in and API-key access are different connection methods.</p>
    </div>}
  </section>;
}
