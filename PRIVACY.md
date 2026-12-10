# Privacy

Last updated: 28 November 2026 (version 0.2.0, ads in both editions). This policy covers both editions of JARVIS:
the **GitHub APK** and the **Google Play** build. Where they differ, it says so.

## In short

- Hands-free listening, the wake word, voice navigation (back, home, scroll, numbers) and simple
  phone commands run **on your phone**. Nothing is sent for them.
- When you ask something the phone can't handle, it goes to **Google Gemini with your own API
  key**. JARVIS works without a key; then nothing goes to Gemini at all.
- **Usage statistics are off** until you turn them on. When on, they are a few counts sent to
  Google Analytics for Firebase, never what you say or what is on your screen.
- Both editions show ads from Google AdMob: a small banner now and then on JARVIS's own Activity
  page and, at most twice a day, a full-screen ad after a conversation ends on JARVIS's screen.
  Never in hands-free mode. The ad-free pass (Play build only) removes them.

## What stays on your phone

- Your Gemini API key (encrypted with an Android Keystore key; never in logs or statistics).
- Wake-word audio: the phrase is detected by an offline model on the phone; audio isn't recorded,
  kept or sent.
- What the screen shows, when you say "show numbers": the list of buttons is read on the phone to
  place the numbers and is never stored or sent.
- Notes you ask it to remember, routines, settings and learned habits (app-private storage, no
  cloud backup).
- Notifications it reads for "what did I miss?" and "watch my messages": in memory only, at most
  12 hours, gone when the app stops.
- A diagnostic log with timings and states, **never your words**, screen text or keys.

## Speech recognition after "Hey Jarvis"

Your command is heard by the phone's own speech recogniser (Android's on-device service) or by
JARVIS's offline model. Only if you turn on **"Use the phone's speech service"** in Settings may
the phone's speech service (usually Google) receive the command audio over the internet, under
that service's own privacy terms.

## What goes to Google Gemini, and when

Only during a Gemini conversation, with **your own key**:

- What you say or type, and JARVIS's answers.
- Results of the tools it uses for your request, e.g. a summary of your notifications (codes
  hidden), your calendar for the day you asked about, or a note you asked it to recall.
- **GitHub APK only:** the text of the screen when you ask it to use an app, and a screenshot for
  "tap by sight". The **Play build never sends your screen to Gemini** and Gemini never operates
  your phone there.

Google handles that data under the Gemini API terms for your key (on the free tier Google may use
it to improve its products; with billing on, it says it doesn't).

## Usage statistics (optional, both editions)

Off until you turn on "Share anonymous usage counts" in Settings. When on, Google Analytics for
Firebase receives:

- Which kind of command finished (from a fixed list such as "Back" or "Show numbers"), whether it
  worked, and roughly how long it took (e.g. "2-5 s").
- App opens and time JARVIS was on screen (Firebase's standard engagement measure), hands-free
  turned on or off, and that an ad-free pass was verified.
- Firebase's app-instance ID and basic device information (model, Android version, country from
  the network).

It never receives audio, words, transcripts, contacts, messages, screen contents, button labels,
app names you open, API keys, purchase tokens or the advertising ID. Turning it off stops
collection and resets the Analytics data on the phone.

## Ads (both editions) and the ad-free pass (Play build only)

- **AdMob** shows banner ads on JARVIS's Activity page and, at most twice a day and 30 minutes
  apart, a full-screen ad right after a conversation ends while JARVIS's own screen is open.
  Never during listening, commands, confirmations, number navigation, on the lock screen, over
  other apps, or while hands-free mode is on. To serve and measure ads, Google may
  use the advertising ID, IP address and device information under Google's own policies. Where
  the law requires consent (e.g. EEA/UK), Google's consent form is offered in Settings → Ad
  privacy choices, and no ads load until you answer.
- **Ad-free pass (₹99, 12 months, no automatic renewal), Play build only:** bought through Google Play. To
  confirm it, the purchase token is sent to the developer's verification server, which checks it
  with Google Play and returns a signed receipt. The server keeps no record of the token.

## Other services

- **Open-Meteo** gets the city name when you ask about the weather.
- **Photos (Photos permission):** only when you ask about a photo ("what is this?"), JARVIS reads your newest picture and sends a shrunken copy to Gemini with your key for that one question. Nothing is kept.
- **Photo search:** when you ask Jarvis to find a photo, it searches your photo library on the phone by date, album or file name. Only if you describe what is in the picture, shrunken copies of up to 10 matching photos go to Gemini with your key, one by one, to check them. Nothing is kept or uploaded otherwise.
- **Yahoo Finance:** when you ask for a market report (or have the morning report on), the share names on your list are sent to Yahoo Finance, which sees the usual connection details such as your IP address.
- **Web pages:** when you give a link to summarise, the page is fetched from your phone (the site sees your IP address); its text then goes to Gemini with your question. Lists are kept only on your phone.
- **Past chats (on by default, Settings → Remember our chats):** the words of your chats are kept in a private file on your phone (at most 80 short lines) and, when a new chat starts, the recent ones go to Gemini with your key so it remembers. Not used while the phone is locked. Turn it off or press Forget chats to stop and delete.
- **What it knows about you:** lasting facts you tell it (name, family, likes) are kept on your phone (at most 40 short lines) and sent to Gemini with your key at the start of each chat. Not used while the phone is locked. See and delete them in Settings → Privacy.
- **Payment mode:** a local switch only. It turns off the floating orb and screen control and clears the in-memory notification list; nothing is sent anywhere.
- **Self-check and backup:** self_check reads only the app's own state (whether keys exist, permissions, recent log warnings) and sends a tiny test word to Gemini. A backup is an encrypted file (your passphrase) in Downloads/VEER holding your notes, knowledge, profile, money, lists and reminders; API keys and tokens are never in it.
- **Camera look:** when you ask Jarvis to look at something, it opens your camera app; the one photo you take is saved in Pictures/VEER and sent to Gemini with your key to answer your question.
- **My PC:** if you link your PC (Settings → My PC), the address and token are kept encrypted on your phone, and the commands you give Jarvis for the PC are sent to your own PC over your own Tailscale network. Screenshots and files the PC sends back are saved on your phone (Pictures/VEER or Downloads/VEER).
- **Missions:** a mission you start is planned and worked on in the background by Gemini (with Google Search for research steps), using your Gemini key. Your goal text and the step results are sent to Gemini and kept on your phone; the final summary is saved to the knowledge base. Missions never send, pay or log in.
- **Memory search and learning:** notes and saved knowledge are found by meaning: the text is sent to Gemini (embeddings, with your key) so it can be compared with your question; the resulting numbers are kept with the note on your phone. If you turn on "Learn facts from my chats", the lines you said in a finished chat are sent to Gemini once to pick lasting facts for your profile. Off by default; forget anything in Settings.
- **Web search and backup AI:** the web_search tool sends your question to Gemini with Google Search, using your Gemini key. If you add a backup provider (Groq, OpenRouter or OpenAI) with your own key, the text of writing requests (posts, scripts, replies) goes to it only when Gemini fails. Keys stay encrypted on your phone and can be removed in Settings.
- **ElevenLabs voice (optional):** if you add your own ElevenLabs key (Settings → Real voice), it is kept encrypted on your phone. When that voice is on, the text of Jarvis's replies is sent to ElevenLabs with your key to be spoken. Your microphone audio is never sent to ElevenLabs. Remove the key any time.
- **My voice only:** if you record your voice (Settings → My voice, 12 seconds), the app keeps only a short list of numbers describing it, on your phone. The recording itself is not saved or sent. With "Sirf meri voice" on, other voices are not passed to Gemini. Delete it any time. It reduces other people triggering Jarvis; it is not a security lock.
- **GitHub (GitHub APK only):** when the app is opened it asks GitHub whether a newer build
  exists, and downloads it only when you tap Update. GitHub sees the usual connection details,
  such as your IP address; nothing you said or saved is sent.
- Apps JARVIS opens for you (YouTube, WhatsApp, Calendar…) follow their own privacy policies.

## Learn my routines (optional, off by default)

If you turn on Settings → Personalization → Learn my routines, JARVIS remembers on this phone
which of your own successful commands follow one another (for example "open YouTube", then "show
numbers"), as command types, app names and session numbers only, to offer a shortcut. It never
records screen contents, notifications, messages, contacts, typed or dictated text, audio or
transcripts. A phrase of your own ("number dikhao") is saved only after you confirm it. Say
"stop learning", "forget my YouTube routine" or "forget everything you learned", or use the
Forget button.

## Notification briefing (optional, off by default)

With Settings → Notification briefing on, notification access allowed, and apps you chose, JARVIS
reads aloud, on the phone, the sender, time and visible preview of new notifications from those
apps. Codes, bank and payment alerts are named but never read; on a locked phone it gives counts
only; unplugging headphones stops it. It keeps one-way fingerprints of what it already read (never
the text) so it can say only what's new. Notifications are never sent to Gemini by the briefing,
never used for learning, and never logged.

## On the lock screen

If "Use JARVIS on the lock screen" is on (Settings → Lock screen), anyone near the locked phone can
ask the time, weather, battery, flashlight, volume, music, alarms and timers, ask general
questions, and call your contacts after answering yes to "Call …?". On a locked phone JARVIS
reads nothing personal (messages, notifications, calendar, notes, the screen), sends nothing,
opens no apps, and doesn't tell Gemini your usage habits. The phone stays locked.

## Permissions

Each permission is asked when a feature first needs it and can be refused: microphone (talking,
hands-free), contacts, calendar, notification access, display over other apps (floating orb),
Accessibility (voice navigation and phone control), and phone calls (only to start a call you
confirmed by voice on a locked phone; Settings → Lock screen), and, in the GitHub APK, "Install unknown
apps" (only to install an update you tapped). You can turn any off in Android Settings at
any time. Uninstalling JARVIS deletes everything it kept on the phone.

## Contact

Questions or deletion requests: open an issue at github.com/h4harshill/jarvis-android, or write
to the contact address on the Play Store listing.

## Meeting heads-up
If you turn it on, the calendar is read on this phone to show a notification 10 minutes before an event. Event details are not sent anywhere for this.

## Morning briefing
If you turn it on, today's calendar, your reminders and your to-do list are read on this phone to show a notification. When you ask for a briefing by voice, that summary goes to Gemini like any other answer.

## Telegram
If you add your own bot token, it is stored encrypted on this phone. The phone talks to Telegram directly to post what you queued and to copy posts from the chats you chose. Nothing goes through our servers. Videos are sent from your phone to Telegram only when posted.

When the Telegram helper writes posts or answers group questions, the topic, your FAQ text and the question go to Gemini with your own key. Group messages are read only from groups your bot was added to.

"Find my phone" (off until you turn it on): the phone looks at private messages sent to your bot about every 3 minutes. Only the chat that paired with your one-time code can make the phone ring (/ring, /stopring); the bot then replies with the battery level. Nothing about the phone's location is read or sent.

Updates: with "update by itself" on, the phone asks GitHub for a new build about every 6 hours, also when the app is closed. Only the app version is compared; nothing about you is sent.

## Income and clients
What you earn or spend and your client list are saved only on this phone. They go to Gemini only when you ask by voice (for example "how much did I earn"), as part of that answer.

## Coding (apps)
If you add a GitHub token (stored encrypted on this phone) and repository, your app idea and the app's code go to Gemini with your own key, and the code is saved to your own GitHub repository, where GitHub builds it. Nothing goes through our servers.

## Shorts
When you ask for a video, your idea, the script text, picture descriptions and the narration go to Gemini with your own key. The video is made on this phone and saved in Movies/VEER.

## Video editor
Editing happens on this phone. If you turn on auto captions, only the sound of the clip is sent to Gemini with your own key; the picture is never sent. Results are saved in Movies/VEER.

## Safety check-up
The scam check and the phone check-up run on this phone. When you read out a message for the scam check, the message goes to Gemini like any other thing you say. The check-up lists only apps that have an icon and never sends that list anywhere except in the answer you ask for.

## Morning briefing (spoken)
The briefing is put together on this phone from your calendar (if allowed), reminders, to-do list, finished missions and the weather of your home city (the city name goes to Open-Meteo). If you added a Gemini key, the facts are sent to Gemini with your key once, to be said in friendly Hinglish; nothing else is sent and nothing is kept there. The Sunao button reads the text aloud with the phone's own voice.


## Live camera
Only while the Live camera screen is open (it closes itself after 5 minutes or when you leave it), a small picture from the camera goes to Gemini with your key about once a second, over the same connection as your voice. Jarvis is told to answer only when you ask. Pictures are not saved on the phone or by us. Needs the Camera permission.

## Crash report (off by default)
If the app crashes, a short report is kept on the phone. Only if you turn on "Crash report Telegram pe" and have paired your bot (the same private chat as "Find my phone"), the next start sends it to that chat: the places in the code where it broke (no message text), the build number, Android version, phone model and the last few diagnostic lines (states and timings only, keys blanked). Nothing goes to us.

With "Khud bolo" or ElevenLabs on, the briefing text is read aloud by the phone, or, if you turned on ElevenLabs, sent to ElevenLabs with your own key to be turned into speech (see the ElevenLabs section).

## Fact check, thinking and deep research
verify_fact, think_hard and deep_research send your question or claim to Gemini with your own key (fact check and research also use Google Search through Gemini). If one Gemini model is busy or out of quota, the next Gemini model is tried, and only then your backup AI provider if you set one up (without live web). Research reports are kept on your phone in the knowledge base.

## Share to Jarvis
When you share a PDF, audio, video, picture, text or code file to "Jarvis se samjho", the file (up to 14 MB) is sent to Gemini with your own key to be explained, and again for each follow-up question. It is not saved on the phone or by us. Needs a Gemini key.

## Memory
Notes, knowledge, your profile and (if chat memory is on) the last 400 chat lines stay on this phone only. Things are saved only when you said them; guesses are not saved, and facts picked out of chats must really appear in your words. A newer note about the same thing replaces the older one. You can keep separate memories per project, search old chats, and save a file's explanation to the knowledge base with "Ise yaad rakho". Notes reach Gemini only when they are recalled.

## YouTube creator tools
Trend, competitor and strategy questions, scripts, title ideas, upload packs and channel reviews are sent to Gemini with your own key (research also uses Google Search). Nothing is published or uploaded by this app: "share_to_youtube" only opens the YouTube app with your video and copies the title and description to the clipboard, and you tap Publish yourself. The numbers you give for a channel review are kept on your phone in the knowledge base.

## Documents and PC files
"make_document" saves documents you ask for in Documents/VEER on your phone; the text you ask for is written by Gemini with your own key. "read_document" reads only files this app made there. On the PC, "/organize" only moves files inside the VEER inbox folder after you confirm and never deletes; "/code" asks Gemini to write a script and sends it to you without running it.

## Self-check of mistakes
The app counts, on your phone only, how often each tool worked or failed and the failure code (for example "timeout"). No chat text, names or messages are stored in it. "improvement_ideas" sends those counts and warning class names to Gemini with your own key to write proposals; it never changes the app itself. "check_new_models" only asks Google which models your key can use.

## PC web tools
"/page" fetches the link you give from your PC (not from this app) and sends its text to Gemini with your own key to summarise. "/fillform" sends the form's plain field names and your words to Gemini, shows you the result and types it only after you confirm; it never submits, and never fills passwords, cards or OTPs. "/note" stores text in the VEER folder on your PC.

## Business, portfolio and invoices
Your holdings (share, quantity, buy price), competitor names and invoice counter stay on your phone. "portfolio view" asks Yahoo Finance for the prices of the shares you hold, the same way the market report does. Business ideas, competitor checks, investment research and income ideas send your question (and competitor names or skills you mention) to Gemini with your own key and Google Search. "trade_risk" is a calculation on the phone. Invoices and the money spreadsheet are saved in Documents/VEER on your phone; nothing is sent to a client or recorded as income for you. Nothing here is investment advice.

## Security
Your notes, knowledge base, profile, money, clients, portfolio and past chat lines are stored encrypted with a key in the Android Keystore that never leaves the phone (older plain data is encrypted on the next start). The backup holds the plain text and is encrypted with your passphrase, so it can be restored on another phone. "App lock" uses Android's own fingerprint/face/PIN prompt; the app never sees your fingerprint. The audit log (audit.log, only on your phone) lists the time, tool name, risk level and result of actions, never message text, names or screen content. The emergency stop and the pause after unusual activity run only on your phone.

## Skill Builder
Skills you ask for are designed by Gemini with your own key (your request and answers are sent). A skill is stored encrypted on your phone and is only a formula or a text instruction: it has no access to your phone, files or the internet, and nothing is enabled without your yes. Using a text skill sends its inputs to Gemini; formula skills run fully offline on the phone. Skills are included in the encrypted backup.

## Decisions
The "decide" tool works out, on your phone with fixed rules, how to do a request (which way, model strength, order, effort, when to ask you, when to stop). It sends nothing anywhere. After 3 failures in a row of the same tool the assistant stops using it until you speak again.

## Independent brain (your own server)
If you set a server in Settings, AI Brain (Ollama on your home network or your own HTTPS server), questions, missions, memory and knowledge lookups are sent to YOUR server instead of an external AI. Offline and Own-cloud modes never use an external AI (no Gemini, no backup AI, no live voice, no web search); Hybrid uses the external AI only when your server can't answer. The server address, token and model names are stored encrypted on your phone. Your server's data stays on your own hardware; this app adds no analytics to it.

## Brain router
Before any AI runs, the phone sorts a request by kind on the device. Plain sums and "remind me in N minutes" are answered on the phone with no AI at all. Code questions go to your own coding model when your server is set up. Nothing about the routing is stored or sent.

## Memory layers
Memory is kept in separate layers on your phone: working (this chat), episodic (old chats), semantic (learned facts), procedural (routines and skills), personal (likes and instructions) and project. Each saved memory also gets a small record: where it came from (you, a file, a chat, the web, a guess), when it was saved and changed, what it said before, how sure the app is, and whether you confirmed it. These records are encrypted on the phone like the memories, are not sent anywhere, and are deleted when you forget the memory. The kept chat history now holds up to 2000 lines (it was 400).

## Module Builder (PC)
When you ask the PC bot for a new module, your request text is sent to Gemini (your own key on the PC) to write the code and tests. The code is built and run only on your PC, in a separate restricted process with no network, and stays off until you confirm. Nothing is uploaded other than the request and the code Gemini is asked to fix.

## Agent team
VEER has ten specialist agents led by a Mission Controller. When you start a team mission, its goal and each agent's step text go to Gemini (or your own server) like other missions. Each agent's task history (which goal, whether it met its check, how many tries) is kept encrypted on your phone only. Background agents only think, research and write; they never send, pay, log in or change the phone. "Work as one agent" limits the live assistant to that agent's tools for 15 minutes and is kept in memory only.

## Sync (optional)
If you set up your own sync server, your notes, knowledge, profile facts and routines (and the PC's notes file) are encrypted on the device with a key made from your passphrase before they leave it. The server you run sees only ids, kinds, times, device names and ciphertext. Tasks sent to the PC and their results are encrypted the same way. Cloud backups are the same encrypted backup file as the local one. Money, health, chats, API keys and tokens are never synced. With no server set up, nothing is sent anywhere.

## Library (saved knowledge)
Pages, search answers and documents you save to VEER's library are stored encrypted on the phone only. They are not synced and not part of the backup. Saving from a link or a search contacts that site or your search provider; searching, comparing and checking the library do not use the internet.
