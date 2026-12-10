# VEER self-health

VEER checks its own systems, repairs what is safe to repair, and can never weaken its own security.

## What it checks (`health_check`, Settings > Health)
| Area | Check |
|---|---|
| Server monitoring | home AI server (reachable, speed, wanted models installed) and the sync server (`deep`); on the PC `/health` (AI server, disk, GPU heat) |
| Model health | the fast and reasoning models must be installed on the server; the check prints the exact `ollama pull` for a missing one |
| Memory diagnostics | notes, knowledge and routines: readable? damaged? empty or duplicate entries? nearly full? A damaged store is reported, because the app would otherwise show it as empty and the next save would overwrite it |
| Crash detection | saved crash report, Android's own exit history for the last 7 days (crashes, freezes, low-memory kills; Android 11+), and crash-loop detection: 3 quick restarts after a crash put the app in **safe mode** (optional background work waits until it has stayed up a minute) |
| Automatic restart | phone: the floating orb and the background timers are brought back (`health_repair`, and at every app start). PC: with `"watchdog": {"enabled": true}` in `telegram.json`, a crashed **local** Ollama is restarted (3 tries per hour, growing waits); a remote server is only watched |
| Error analysis | repeating failures by tool and code, with the cause and the fix; repeated log warnings grouped |
| Regression testing | known-answer cases for the safety rules, memory, sync encryption, library, speed, plus real-phone cases (key vault, encrypted prefs, file save). Run on demand and after every update |
| Safe updates | before an update installs, a snapshot of the personal data is taken (encrypted with the phone's key). On the first start of the new build the regression cases and vital checks run, and the result is recorded (`Last update` in the report and the audit log) |
| Backup restoration | `backup_verify` proves the snapshot and the newest cloud backup can be opened, without restoring |
| Rollback | **data**: Settings > Health > "restore the data from before the update". **App**: Android cannot silently go back to an older APK, so the report says to install the previous build from the releases page. **PC modules**: `/module rollback` (existing) |

## The rule: VEER cannot weaken its own boundaries
1. **A fixed list of repairs.** `health_repair` runs only five things: reload memory, bring back the orb, set the timers again, retry the sync, trim logs. A test checks that none is about keys, locks, permissions, risk, approvals or the emergency stop.
2. **A fingerprint of the boundary.** The risk of every tool, the "needs a tap after outside text" lists and the app-lock setting are saved as a baseline. If anything gets weaker (a lower risk, a removed approval, app lock off) every health check shows **PROBLEM: safety boundary weaker**. Only the user can accept a new baseline, from Settings. There is no tool for it.
3. **CI manifest.** `app/src/test/resources/boundary.manifest` lists the reviewed risk table. A change that lowers a risk or removes an approval fails CI until a person edits the manifest in the same change, where a reviewer sees it.
4. **Protected paths.** The security, task-gate, key-vault, workforce, health and workflow files (see `ProtectedPaths`) are off limits to code VEER writes about itself; the coding tool writes only under `apps/<name>/`.
5. **Restore and accept are user-only.** Restoring data and accepting a baseline are Settings buttons behind a confirm, never a tool, so planted text can't trigger them. `health_repair` and `library_*` need a tap after outside text was read.

## Honest limits
- The boundary fingerprint is a tripwire for changes at run time and in CI. A person who edits the code and the manifest together can still change the rules; that is meant to be visible in review.
- The phone has no always-on watchdog: checks run at app start, on request and by tool. Android restarts the app's services, which runs the start-up repairs. The PC watchdog only runs while the PC agent runs.
- Rolling back the app itself means installing the older APK by hand; the data snapshot only covers personal data (memory, profile, money, skills, lists, reminders, briefing), not the library or keys.
- Crash and freeze history needs Android 11 or newer.
- The regression cases are fast spot checks of key rules, not the full test suite (that runs in CI).
- Nothing here was run on a real phone or PC yet; it is covered by unit tests and a fake-server/clock test of the watchdog.
