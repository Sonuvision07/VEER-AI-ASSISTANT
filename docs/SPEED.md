# Speed engineering

Targets (goals for a stated setup, not measured claims). `speed_report` shows what really happened on your phone.

| Operation | Target |
|---|---|
| Simple commands | P95 500 ms |
| Local memory retrieval | P95 500 ms |
| First streamed AI response | P95 2 s |
| Normal local answer | P95 5 s |
| Complex reasoning | P95 15 s |
| Multi-step task | judged by completion |

## The five levels
1. **Small model routing.** `BrainRouter` decides before any model runs: sums and reminders need no model, chat uses the small model, only reasoning/planning wake the big one, code goes to the coding model.
2. **Memory caching.** Notes and knowledge are decoded once and kept until something is written (every write, sync and restore clears it). Meaning-search answers are kept for 60 s and cleared on any write.
3. **Streaming.** The local brain streams from the server. Each finished sentence is spoken while the rest is still being written, and the time to the first words is measured.
4. **Parallel tasks.** When several plain reads are asked together (time, weather, recall, calculate, brain questions) they run side by side; everything that acts, sends, taps or writes still runs alone and in order.
5. **Hardware-aware.** The phone's RAM and cores pick a tier, which limits how much context each call to the local brain carries (a short chat uses a small context, which starts faster). On the PC, `/hw` reads the GPU and suggests the models that fit its memory.

## Measuring
`speed_report report` (P50/P95/max against each target), `measure` (a quick memory and routing test on the phone), `hardware`.
Timings are kept in memory and start again when the app restarts.

## Honest limits
- Nothing here was measured on a real phone or on your RTX 3060 yet. The numbers appear as you use the app; if a P95 is above its target the report says "NOT met".
- Speaking while streaming changes how the voice reply is queued; it is tested as logic, not yet on a device.
- First-token time depends on your server, the model and the network, which VEER cannot change.
- Gemini Live (external voice) has its own speed that is not measured here.
- Parallel runs apply only to the short safe list in `ParallelPlan`.
- The PC's GPU check supports NVIDIA only.
