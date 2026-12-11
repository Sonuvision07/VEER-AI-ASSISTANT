# VEER Windows PC Agent — Phase 1

Restricted Windows companion foundation. It supports authenticated health checks, listing files only inside its VEER workspace, opening an HTTP(S) URL in the default browser, and creating a new text file in that workspace. It does not run arbitrary shell commands, inspect the entire PC, send email, make payments, or control accounts.

## Requirements

- Windows 10/11
- Python 3.10+
- Tailscale on Windows and Android for secure remote access

## Start

1. Install Python from https://www.python.org/downloads/ and enable Add Python to PATH.
2. Open PowerShell in this folder.
3. Run: python .\veer_pc_agent.py
4. First run creates %USERPROFILE%\VEER\agent.token and %USERPROFILE%\VEER\workspace.
5. Keep the token private. Do not paste it into chat, screenshots, or public repositories.

## Secure remote access

The server is deliberately restricted to 127.0.0.1 and refuses non-loopback binds. Do not open a router port. With Tailscale installed and signed in on the PC, run ~~~powershell
tailscale serve --bg 8765
~~~ in a second PowerShell window. Tailscale provides a private tailnet HTTPS endpoint. Install/sign in to Tailscale on Android too. The future VEER Android connector must send an Authorization: Bearer token header.

The token is created once and reused. On Windows, protect %USERPROFILE%\VEER\agent.token with your Windows account ACL and do not share it. The service never logs request bodies or authorization headers.

## API

- GET /health — authenticated status
- GET /files or GET /files?path=subfolder — list at most 200 entries in the VEER workspace
- POST /open-url with a JSON URL — ask the default browser to open a visible tab
- POST /write-text with a relative path and text — create a new file; existing files are never overwritten

All routes require the bearer token. Absolute paths, drive-qualified paths, and traversal outside the workspace are rejected. Workspace symlinks/junctions are rejected, and child symlinks cannot be used to escape the workspace. URL opening accepts only HTTP(S) URLs without embedded credentials. File creation uses exclusive create to avoid overwriting a file that appears concurrently. Requests have a size limit and socket timeout. This is a controlled starter, not unrestricted computer autonomy.

## Tests

On Windows with Python 3.10+:

~~~powershell
python -m py_compile .\veer_pc_agent.py
python -m unittest discover -s . -p "test_*.py" -v
~~~

GitHub Actions runs the same tests on windows-latest whenever the Windows agent changes.

## Integration status

The Android app now includes a Tailscale HTTPS pairing screen, authenticated health check, and an explicit read-only workspace directory preview. After a successful health check, the user must tap READ-ONLY: LIST VEER WORKSPACE; the app shows names/types/sizes for the workspace root only (up to 200 entries), not file contents. It does not yet open/read files or invoke the PC browser from Android. The cloud worker is not provisioned. Do not claim end-to-end PC or cloud control until those actions are separately approved, implemented, and tested.


## Control the PC from Telegram (veer_telegram_pc.py)

A separate small program for your own PC. It only makes outbound calls to Telegram (no open port, no Tailscale needed), obeys the one chat you pair, and knows only a fixed list of commands. There is no shell and no way to run other programs.

1. In Telegram, ask @BotFather for a NEW bot just for the PC (do not reuse the bot that posts to your groups; two programs reading the same bot's messages disturb each other). Copy its token.
2. On the PC: `python .\veer_telegram_pc.py`. Paste the token once. It prints `/pair 123abc`.
3. Send that exact message to your new bot from your Telegram. Only that chat is accepted from then on.
4. Keep the program running (leave the window open, or add it to Task Scheduler "at log on").

Commands: /status, /screenshot, /open <https link>, /app <notepad|calculator|chrome|edge|explorer|paint>, /volume up|down|mute, /lock, /files, /get <file> (VEER workspace only), /shutdown or /restart followed by /confirm within 60 seconds (or /cancel). Extra apps can be allowed by adding an "apps" map in %USERPROFILE%\VEER\telegram.json. The bot token is stored in that file; keep it private. Anyone who has your Telegram account or the token can control the PC, so use Telegram two-step verification.

### Excel, Word, AI and commands (veer_telegram_pc.py)

One-time on the PC: `pip install openpyxl python-docx`. These work without Microsoft Office installed; the files open in Excel and Word.

Add to `%USERPROFILE%\VEER\telegram.json` (it is created on first run):
- `"gemini_key": "<your Gemini key>"` turns on the AI commands.
- `"allow_run": true` turns on /run. It is OFF by default.

- `/excel monthly budget with totals` or `/word leave application for 2 days`: the AI writes the content, the PC builds a real .xlsx / .docx (formulas, headings, bullets, tables) and sends it to you. Copies stay in the workspace folder `made`.
- `/editexcel sales.xlsx | add a Total row under column B` or `/editword letter.docx | change the date to 15 Dec`: first send the file to the bot (it lands in `inbox`), then give its name (or `latest`). The AI turns your words into a few fixed steps (set a cell, add a row, replace words, add or delete a paragraph, change a table cell) and the PC applies them to a COPY in `made`, which is sent back with a list of what changed. Your original is never touched. Only .xlsx and .docx (up to 10 MB); in Excel files, charts, pictures and macros may be lost in the copy.
- `/ask <question>`: asks the AI.
- `/run <PowerShell command>`: shows you the exact command first; it runs only after `/confirm` (within 60 seconds) and sends the output back. With /run on, whoever controls your Telegram account can run commands on this PC, so use two-step verification and leave it off if you do not need it.
- Send any file to the bot: it is saved in the workspace folder `inbox` (up to 20 MB), so you can then ask /get or work on it on the PC.

### Email from Telegram (veer_mail.py)

Needs nothing extra to install. Add this to `%USERPROFILE%\VEER\telegram.json`:

    "mail": {"address": "you@gmail.com", "app_password": "xxxx xxxx xxxx xxxx"}

For Gmail: turn on 2-step verification, then Google Account -> Security -> App passwords, make one and paste it here. Never use your normal password. Other providers: add `"imap"` and `"smtp"` host names.

- `/mail` shows your 5 latest emails (reading does not mark them read). `/mailread 2` shows one in full.
- `/reply 2 Okay, I will come at 5` replies with exactly your words. `/replyai 2 say yes, ask for the invoice` lets the AI write it from the original mail.
- `/send raj@x.com | Subject | Body` or `/sendai raj@x.com | tell him the meeting moved to Friday`.
- Every mail is shown to you complete first (to, subject, body) and is sent only after `/confirm` within 60 seconds. The app password lives only in telegram.json on your PC.

### Phone link (veer_pc_link.py)

The PC agent also starts a small server on 127.0.0.1:8766 and prints a token. To let the Jarvis app on your phone use it:
1. Install Tailscale on the PC and on the phone, signed in to the same account.
2. On the PC run `tailscale serve --bg 8766`; it shows an address like `https://my-pc.tailXXXX.ts.net`.
3. In Jarvis: Settings -> My PC, paste that address and the token. Then say "PC pe screenshot lo", "PC lock karo", "PC pe Excel banao".

It accepts the same commands as the Telegram bot, needs the token, and dangerous commands still wait for /confirm (Jarvis asks you first). The server is not reachable from the internet; only your own Tailscale devices can reach it.

`/digest` asks the AI to pick the mails that matter among your 10 latest, which need a reply and which can be ignored (needs gemini_key and mail in telegram.json).

## Web, notes, files and code (new)
- `/page https://...` reads a public page (https only; localhost and LAN addresses are refused) and sends a short summary. Pages that need JavaScript or a login give little text.
- `/fillform https://... | name Ravi, city Pune`: the AI reads the page's plain form fields, maps ONLY the values you said, shows them, and after `/confirm` types them in a visible browser and stops. It never presses Submit and never touches password, card, OTP, hidden or file fields. Needs once: `pip install playwright` then `playwright install chromium`.
- `/note text` and `/notes` keep short notes in the VEER workspace so you can carry work from phone to PC and back.
- `/find word` searches file names in the workspace; `/organize` sorts the `inbox` folder into Documents, Sheets, Images, Videos, Audio, Archives, Other after `/confirm` (never deletes); `/code task` sends a Python script and does not run it.

## Module Builder (veer_modules.py)

`/module new <what it should do>` in the PC bot makes VEER write a small **Python module** and take it through the whole pipeline: requirement, architecture, code + tests, sandbox build, automated tests, security scan, performance test. Nothing goes live by itself.

- **Sandbox:** a separate Python process (`-I -B`, empty environment, no network, 15 s limit, output cap; memory/CPU limits on Linux/macOS only, not on Windows). The code may import only a short list of safe standard-library modules (no files, network, processes or reflection tricks); this static scan is defense in depth, not a perfect jail, so only deploy code you have read.
- **Tests:** at least 3 tests must pass. **Performance:** the test suite is run 20 times and must finish in 5 s using under 64 MB.
- **Approval:** `/module deploy <name>` shows what will happen and waits for `/confirm`. Before it goes live the files are checked against the recorded hash and scanned again; after it goes live the tests run on the live copy, and a failure undoes the deploy automatically.
- **Use:** `/module run <name> <function> <json>` runs a live module in the sandbox. It refuses if the live file no longer matches what you approved.
- **Rollback:** `/module rollback <name>` returns to the earlier version (or switches the module off). `/module remove <name>` deletes it (needs `/confirm`).
- Modules are kept in `workspace\modules`. This never edits the PC agent, the phone app or any other program.

## Sync with the phone and cloud (veer_sync.py)
Optional. Add a `cloud` section to `telegram.json`:

```json
"cloud": {"url": "https://your-server", "token": "<device token>", "device": "pc", "account": "me", "passphrase": "<same on every device>"}
```

Then `/sync` syncs the notes file now, and the agent also does it every 60 s and runs small tasks sent from the phone (`note`, `notes`, `find`, `status` only). If the server or the internet is down, the agent keeps working and tries again later. Needs `pip install cryptography`. Details: `docs/SYNC.md`.

## Health and watchdog (veer_watchdog.py)
`/health` shows whether the local AI server answers, free disk space and GPU heat. To let the agent restart a crashed **local** Ollama, add `"watchdog": {"enabled": true}` to `telegram.json` (optional `"ollama_url"`). It tries at most 3 times an hour with growing waits, never touches a remote server, and changes nothing else. See `docs/HEALTH.md`.

## VEER Desktop (veer_desktop.py)
Chat assistant on the PC with voice and phone-synced memory: `python veer_desktop.py`, then open the printed link. See `docs/DESKTOP.md`.
