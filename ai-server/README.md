# VEER AI Server (apna dimaag)

Ye folder VEER ka apna AI server banata hai: **Ollama + Open WebUI + NVIDIA GPU**, Docker me. Phone ka AI Brain isi se baat karta hai. External AI (Gemini) optional hai.

## Architecture
```
Phone (VEER) --HTTP--> GPU Server 192.168.1.20 : Ollama 11434  (private LAN)
                       Open WebUI 8080 (browser se chat/admin)
                       /storage/ai-data  <-- NFS share (Storage Server 192.168.1.25)
Own cloud mode: Phone --HTTPS + token--> Caddy:443 --> Ollama
```

## Setup
1. NVIDIA driver + Docker + nvidia-container-toolkit install karo.
2. `export LAN_IP=192.168.1.20` (apne server ka IP), `docker compose up -d`
3. `./pull-models.sh`
4. VEER > Settings > AI Brain: Home server `http://192.168.1.20:11434`, mode chuno, **Save aur check**.

## RTX 3060 12GB models
| Layer | Model | Kaam |
|---|---|---|
| Fast Brain | qwen2.5:3b | chhote sawal, commands |
| Reasoning / Planning | qwen2.5:14b (Q4, ~9 GB) | mushkil sawal, plans |
| Coding | qwen2.5-coder:7b | code, script, bug |
| Memory / Knowledge | nomic-embed-text | embeddings, search rerank |

Ek saath 3b + 14b ~12 GB me tight hota hai; Ollama zarurat par swap karta hai (pehla jawab slow).

## Modes
- **Offline**: sirf apna server; koi external AI nahi (Gemini, backup AI, live voice, web search sab band).
- **Hybrid**: pehle apna server; server fail ho ya picture/file ho to Gemini.
- **Own cloud**: apna server `https://` par + token; koi external AI nahi. `docker compose --profile cloud up -d` with `DOMAIN` aur `VEER_TOKEN`.

## Security
- Port 11434 router par **port-forward mat karo**. Bahar se access ho to sirf Caddy (HTTPS + token) ya VPN (Tailscale/WireGuard).
- `ENABLE_SIGNUP=false`; Open WebUI me pehla admin khud banao.
- Firewall: 11434/8080 sirf LAN se.

## Honest limits
- Local brain sirf text jawab deta hai; phone ke tools (call, SMS, app) ye khud nahi chalata.
- Live voice Gemini hai; Offline/Own cloud me voice = phone ka speech recognition -> local brain -> TTS.
- Phone par seedha llama.cpp/ONNX model nahi chalta; phone server se baat karta hai.
- Knowledge Graph abhi nahi bana. Purani memory ke embeddings purane provider par hain.
- Jawab ki quality model size par hai; 14b model Gemini jaisa tez/smart nahi.
