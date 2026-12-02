# Phase 2 — Step 5: Secure Action Execution

## Goal

A model instruction is not user permission. Every high-impact tool must have a code-defined consent path before it can execute.

## Changes

- Add an explicit authorization mode to each capability: automatic, external-app confirmation, or spoken confirmation.
- Fail closed in ToolRunner when a High or Financial capability has no valid consent mode.
- External-app handoffs are valid only when the user finishes the action in that app (for example, tapping Send or Call).
- Spoken-consent actions are valid only when the phone performs the action and the tool independently validates the user's fresh words. The notification reply path already uses VoiceConsent and expires after two minutes.
- Preserve the screen ActionGate: outgoing/destructive taps require a one-time exact-control Allow; payment, password and protected-app actions remain refused.
- Add regression tests that audit every registered High/Financial capability and reject mismatched consent modes.

## Boundaries

- No model-generated text can grant permission.
- No automatic payment, purchase or banking action is introduced.
- External handoff does not mean sent/booked/paid; the user completes it in the destination app.
- This change does not broaden Android Accessibility permissions or change the UI.

## Validation required

- Android unit tests and debug APK build must pass on this PR head.
- Review the resulting APK and test on a physical Android phone, including Allow/Cancel, spoken reply consent, and payment/password refusal.
