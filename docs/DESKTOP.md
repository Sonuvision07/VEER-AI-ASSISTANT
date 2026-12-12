# VEER Desktop (VEER on the PC)

The VEER assistant on your Windows PC, with the same memory as the phone.

## Start
1. Python 3.10+ and `pip install cryptography` (only for sync).
2. In `windows/`: `python veer_desktop.py`. First run makes `%USERPROFILE%\VEER\desktop.json` with a private token.
3. Add an AI to `desktop.json`: `"ollama_url": "http://127.0.0.1:11434", "model": "llama3.1"` for your own server, and/or `"gemini_key": "..."`. If `telegram.json` is already there, its `gemini_key` and `cloud` section are used automatically.
4. Open the link the program prints (`http://127.0.0.1:8770/?t=...`) in Chrome or Edge. Buttons: mic (speak), speaker (read replies aloud). Voice uses the browser's own speech; nothing extra to install.

## What it does
Chat in Hinglish or any language; remember and recall notes; keep lasting facts ("name: Sonu"); forget; web search (Gemini's Google search while its free limit lasts, then DuckDuckGo with no key); read a public https page; sync now.

## Same memory as the phone
Notes, knowledge, facts and routines use the phone's item ids and the same end-to-end encrypted sync server (`docs/SYNC.md`, `"cloud"` section, same account and passphrase). The PC syncs every minute and also a couple of seconds after it saves or forgets something; the page header shows how the last sync went. Notes added on the PC show up on the phone after its next sync and the other way round.

## Safety (same rules as the phone)
- Only a fixed list of tools (`TOOLS` in `veer_desktop.py`). No shell, no files, no settings, no way to change a rule. A test checks no tool name suggests running programs or changing files.
- After a web search or page was read, saving or deleting memory in that same turn is refused (web text can't steer it), like the phone's rule.
- The page opens only on this PC: bound to 127.0.0.1, private token in the link, other host names (DNS rebinding) and other websites are refused. Requests are never logged.
- The sync key is made from your passphrase on this PC; the server sees only ciphertext.

## Honest limits
- It is a chat assistant, not the whole phone app. Not on the PC: phone control, camera, notifications, Short videos, the library/knowledge tools, workforce agents, health check. Those stay on the phone (and the Telegram PC agent keeps doing PC tasks).
- Tools are called through a plain text line, so a small local model may sometimes answer without using a tool. Gemini or a bigger model does this better.
- Voice needs Chrome or Edge and an internet connection for recognition (the browser sends speech to its own service). Hindi is set; change `r.lang` in the page for another language.
- Only notes, knowledge, facts and routines sync. Money, health, chat history, keys are never synced.
- Windows only tested by unit tests (and a real local server in the tests), not on your PC.

## Gaali mode (optional, off by default)
Say "gaali mode on" and VEER saves the fact `style: gaali mode on`; from then on it talks like a close friend in casual Hinglish banter with everyday swear words, as light roasting. "Gaali mode off" removes it. Because it is a normal profile fact it syncs, so phone and PC both switch together. Limits written into the instructions: no slurs about caste, religion, gender, disability, race or any community; no abusing any other person by name; it stops when you sound sad, worried or unwell, for money and safety steps, and in anything written for other people (emails, messages, posts, captions, videos). A web page can't turn it on (same rule as all memory writes).

## Hands-free and fast answers
- **🎧 Hands-free:** tap it and just talk. VEER sends what you said by itself when you stop, answers aloud, then listens again. Say "ruko" or "stop" to cut it off. Tap 🎧 again to end. (🎤 is a single spoken message, 🔈 reads typed answers aloud.)
- **Fast:** answers appear as they are written (with your Ollama server) and are spoken sentence by sentence, so you hear the start while the rest is still coming.
- **Instant, no AI:** time ("time kya hua"), date, arithmetic ("12 x 3", "2^10") and timers ("5 minute ka timer") answer at once. Timers ring in the page (keep it open). Maths is plain arithmetic only.
- Limits: voice needs Chrome or Edge (speech goes to the browser's own service); in hands-free mode a noisy room or loud speakers can make it hear itself, headphones help. A timer is lost if the page is closed. Gemini answers arrive whole (no piece by piece).

## Several things at once (background tasks)
Say `bg: <task>` (or "peeche: ...") or just ask for a long job ("do phones ka comparison karke batao"); VEER starts it on its own and you keep chatting. When it finishes, the result appears in the chat (and is read aloud in hands-free mode). `jobs` lists them, `cancel 2` stops one. Up to 4 at a time, each stops waiting after 3 minutes. Timers also run alongside.
Safety: a background task is read-only. It can search, read public pages and recall, but cannot save, forget, sync or start more tasks. Web text can't start a task either (same rule as memory writes).
Limits: tasks live only while the program runs (closing it loses them); a task that is "cancelled" or "timed out" stops being waited for, the AI call itself may finish quietly in the background; several tasks at once use more of your Gemini limit or your PC's GPU, so a small PC will answer slower.
