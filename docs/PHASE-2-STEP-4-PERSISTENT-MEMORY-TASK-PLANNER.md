# Phase 2 — Step 4: Persistent Memory and Task Continuity

## Existing foundation

- User-requested notes and routines already live in the app's private on-device memory preferences.
- MemoryRules refuses password/PIN/OTP/card-like secrets, bounds storage, and provides keyword recall.
- TurnTrust prevents screen or notification text from planting or changing memories without the user's approval.
- TaskTracker already models actual tool steps and approval / waiting / completion outcomes.

## Step 4 change

- Persist a bounded task snapshot and the latest 30 task records in private app preferences.
- Restore an interrupted task as **WaitingForYou** after process restart.
- Never replay a tool call or external side effect during restoration.
- Store only task titles, capability risk/state, step labels/outcomes and timestamps.
- Deliberately exclude free-form task detail/result text because it may contain message contents or other private data.
- Keep existing memory commands, voice flow, approval gates, and task UI compatible.

## Validation

- Unit tests cover task snapshot round-trip, omission of private detail text, corrupt-state recovery, and bounded history.
- Android CI must pass before the change is considered validated.
- Physical device testing is still required to verify process-death restoration on a real phone.
