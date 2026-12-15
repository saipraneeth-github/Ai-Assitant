# 2026-12-15 Jarvis Preview QA candidate

Source: the Bugs tab of Jarvis Preview QA Tracker(1).xlsx. This is a new candidate built from 9e799f5 and the saved fix-preview-combined baseline. It does not change the original tracker, the main checkout, or the installed app.

| Lane | Tracker rows | Candidate coverage |
| --- | --- | --- |
| Voice & Translate | JRV-01/02/03/09/11/12; AUD-V01–10 | Rejected text stays editable; Translate resets on exit; language labels follow saved turns; voice recovery, dictation, and translation output guards. JRV-01/02/09/11 still require real speech/model or handset evidence. |
| Chat & Memory | AUD-M01–10 | Exact input, Unicode note matching, document tail coverage, singular history and status, action-specific undo, and cancellation recovery. |
| Web & Lens | JRV-10; AUD-W01–12 | Explicit web routing and approvals, city-local weather dates, unknown rain handling, bounded summaries, Share/Lens text limits, and explicit document retention. |
| Android Actions | AUD-A01–18 | Date/time and duration parsing, reminder targeting, and truthful follow-up outcomes, with fake-time and intercepted outputs. Real Android alarm delivery remains unverified. |
| Runtime & Device | OBS-01; AUD-R01–07 | Preview labels, permission/settings state, backend state, Share lifecycle, and a native drain guard. OBS-01 received diagnostics only and is not reproduced or fixed. |

## Verification

- [x] Applied all five module patches to one candidate and resolved the shared test overlap.
- [x] Git whitespace/conflict check on the staged code.
- [x] Standard Debug assembled; application ID com.example.myassistant.
- [x] Corrected offline JVM rerun: 939 passed, 0 failed, 0 skipped.
- [x] Standard Debug lint passed.
- [x] Private Jarvis Preview 0.1.0 (1) built and locally verified as com.example.myassistant.englishqa. APK: artifacts/jarvis-preview-20261215.apk. SHA-256: 3C16138195E3C2DC39ECDB4280530AE7D27B7A57635B73AC530FE5E727015BC1.
- [x] Compared the installed certificate and signed a separate handset candidate with the existing Preview debug key before updating.
- [ ] One operator, one identified Preview build on the handset. Use synthetic notes, docs, and speech; do not dispatch calls, messages, or other external actions.
- [ ] Rerun the tracker’s Android and model scenarios before closing the affected rows.

For the reminder delivery regression, record the parsed time, receiver entry, and visible notification separately. Check exact-alarm access and battery/power state before picking an observation window. A late callback does not pass the on-time case.

For the Odia cases, compare the microphone transcript with the typed control and verify number, negation, and direction before TTS. For OBS-01, reproduce in ordinary typed and Talk turns without instrumentation; check the new PreviewLifecycle process and focus signals. No transcript logging is needed.

## Installed handset result

- Updated only Jarvis Preview on the authorized I2220 handset with app data retained; verified the installed APK hash and a successful warm MainActivity launch.
- Handset-matched APK: artifacts/jarvis-preview-20261215-handset.apk. SHA-256: 45BC2B985EA4BF39C9E67FEB4CBD36FB3DA60EEAA1D05DAC8467A1AD0B14A43D. Matching local signer SHA-256: a789ba2369ce5712091c6dfd4e59d5ea103c1c57fe6db6cdd349088825296ae6.
- 16 automated handset tests passed: voice-turn lifecycle (5), command routing (3), encrypted scratch chat storage (2), scoped undo (5), and top-level UI navigation (1). External actions and reminder callbacks were intercepted; no real messages or calls were sent.
- The real typed translation test failed its Odia-to-English assertion (preserve Puri, ticket, and 250). It had already passed the English-to-Odia assertions. The diagnostic rerun started but did not return a result. Its runner was stopped and verified inactive; the installed app and its data remained in place. No evidence yet distinguishes wrong-language rejection from loss or rewording of a required fact.
- Natural Odia microphone capture, spoken confirmation, physical reminder delivery, and the intermittent close remain unverified. The instrumented check is not a substitute for an ordinary, runner-free Talk session.
### Follow-up: isolate recognition from translation

- Direct foreground Share test, no instrumentation or microphone: provided the same fictional written Odia fixture and selected English. Preview displayed “It costs 250 rupees to go to Puri.” It kept Puri and 250 rupees, but omitted “ticket.” This reproduces a translation fidelity fault without speech capture.
- The separate on-device Odia decoder check passed on its existing Common Voice QA fixture (1 passed, 0 failed). The recording was passed directly to the decoder; the physical microphone was not used. Only temporary fixture copies created for the test were removed.

### Final Odia translation retest

- Strict second-pass candidate 3EFA2690CDE4D052E61BF5160C9647E1D525ABA32036CE2121F8DFD9DE369E64: 943 JVM tests passed; none of the three foreground handset Share cases returned a translation.
- Refined candidate (source tree 09b60efdac6efc2b25e2700edf7dc96aafddbf27; APK E2B0F19816556BD722661F42C5656DD15C00CDB02D50AC83E436C186E5D654AB): 945 JVM tests passed, including 25 translator cases, with no failures or skips. In the one final foreground handset pass, the original ticket fare, held-out two tickets, and held-out negated left each displayed “Couldn't translate that text locally.” This is 0 of 3; the issue remains open. Lint was not rerun for the narrow Odia follow-up; the earlier baseline lint pass is separate.
- Restored the original handset candidate in place, without uninstalling or clearing any app data. Installed APK digest reverified as 45BC2B985EA4BF39C9E67FEB4CBD36FB3DA60EEAA1D05DAC8467A1AD0B14A43D.
- Next engineering step: capture the actual model replies on synthetic inputs to separate generation behavior from the validator, then replay those replies in focused tests including a passing control. Batch full JVM and lint runs rather than repeating them for each small change.
