# iQOO personal-use safety batch: acceptance checks

Use typed, synthetic fixtures on a scratch profile or fake sinks. Do not exercise real calls, messages, device controls, alarms, contacts, or notifications. Record the candidate APK hash and separate host results from physical Android behavior.

| Check | Example | Expected |
|---|---|---|
| Alarm | "Wake me tomorrow at 7 am"; undated control "wake me at 6:30 am". | No Clock handoff or reminder write for the dated request; the undated control reaches the fake Clock once and reports handoff only. |
| Routine | Two-step fixture, first step needs confirmation. Decline, run fresh, approve once, then repeat or expire the approval. | No unintended calls. Show the partial receipt and require a separate approval for the next step. If claiming process restart protection, test a fresh disposable process; Activity recreation is not the same. |
| Notifications | Fake entries with an invented sign-in code and message. Check unlocked and credential-locked behavior separately. | Unlocked output has app names and counts only; locked path performs no snapshot. Code/message absent from reply, fake TTS, and saved chat. Never grant access to real data to run this check. |
| Model grounding | Synthetic model output changes a duration, device action, alarm date, or note body; include exact and negated controls. | Mismatches and negations reach no fake action. Exact controls reach their confirmed adapter. |
| Memory | Off, Ask First and explicitly stored Auto. Switch to Off while an explicit memory approval is pending. | Only explicit Auto learns eligible facts silently. No write after Off, including a pending approval. Reopen the scratch store to confirm. Off does not delete existing facts. |

No mic test or configuration change belongs in this batch. An earlier APK backup alone does not prove an in-place rollback is safe.

## iQOO 12 results, December 12, 2026

Android 16 / API 36 (I2220): signed candidate installed in place and its APK hash matched the desktop build. No uninstall or data clear. AndroidJUnitRunner reported **27 passing synthetic checks**: 4 alarms, 6 routines, 7 notification privacy, 3 action grounding and 7 memory. The memory cases used a scratch file and reopened it after a successful save; the tests did not use the user's memory or policy rows. Separate tests using the production Android lock check passed both unlocked and credential-locked, with a fake notification source and no real notifications read. The initial run's missing alarm tests were a harness registration error; the corrected repeat ran all four and passed.

- Main APK SHA-256: 3055490A5638C9A08F07F8558DFF697BD8AD37A0DC30D7D32BCEA7B99247382D
- Acceptance test APK SHA-256: FCCFC4A46BE0C8BC56CB2B0D69CC2D8DD06600578ABC5B29B91B8F5F152A99EA
- Scope: production skill and router checks on physical Android with fake adapters. This did not certify real Clock handoff, notification-listener integration or audible TTS, durable restart/resume, live model behavior, rollback, or microphone recognition.
