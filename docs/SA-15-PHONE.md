# SA-15 · Jarvis Preview phone verification

18 December 2026 · iQOO I2220 · Android 16 · com.example.myassistant.englishqa

## SA-16 follow-up on the same APK

The standard Talk button accepted a computer-spoken calculation through the phone microphone and displayed 2 + 2 = 4. Android had assigned the assistant role to Google. With approval, switched user 0 to Jarvis Preview and verified the role holder and active voice interaction service. An injected 800 ms Power event from Home opened Preview and produced 5 + 3 = 8.

An injected headset-hook tap in Preview produced 3 + 4 = 7. From Home a short hook press started capture and routed the request to Calculator. A long hook press and the dedicated Voice Assist event did not produce a new Jarvis capture. The only saved Google preferred activity was VOICE_COMMAND. After clearing it, launching that implicit intent automatically selected Google again. Left the mapping cleared and verified Jarvis still holds the assistant role. J043 remains open for the physical headset, especially long press. J045 has evidence for the unlocked Power path only.

The interpreter microphone recognized “Where is the railway station?” and showed “రైలు స్టేషన్ ఎక్కడ ఉంది?” in Telugu. Swap reversed both panels. English to Bengali quick translation, audio track start/stop, Replay and two log entries were observed. Restored Telugu and English. The Odia and Telugu recorded recognition tests and Odia playback test passed. Native speaker review, physical Bluetooth and locked-screen operation remain open.

The installers now accept -Preview while keeping the original package as the default. Installed cached recognition packs for Telugu and Odia and speech output for Odia and Bengali (about 385 MiB total). Verified file hashes and parsed both scripts. No APK changes. For a new Preview install use the following commands from the repository root with the same caches.

```powershell
./scripts/install-indic-recognition.ps1 -Preview -Cached
./scripts/install-indic-voices.ps1 -Preview -Language or,bn -Cached
```

## Release decision

Hold. Each build has its own [phone checklist](outputs/sa08-release/Jarvis-Phone-Tests.xlsx). A successful test runner exit does not certify a voice match or an entire checklist row. Retest means partial evidence. Only mark Pass after checking the full row.

## Installed candidate 72C113CA

- Updated Preview in place. On-device package SHA-256 matched the local app 72c113ca235368c86d6f7e25d4ef7e3142d3c0eec2a6755e71dfd1d7cb620b71 and instrumentation package 9799b3db1dcd408ca82968e7cfb431d5e02ebf561ebb9705b7f308fde3f7b759. The test package is a runner with no second assistant launcher.
- Two independent runs each produced 78 successful Android test statuses, no skipped tests. Four more local-model checks passed. A separate CPU/GPU check passed after running it alone. Total 83 distinct passing phone tests. The initial benchmark attempt timed out because a second launch overlapped the test's own activity launch. The calculation benchmark does not establish complete background stability.
- The CPU produced 19.0 tokens/s with 8192 context tokens, a 308 ms load and first output in 964 ms. GPU produced 25.1 and 33.6 tokens/s with 4096 context tokens, a 4055 ms load and first output in 605 and 187 ms. Both released. Previous runs may have warmed caches. No preference change.
- Three cold starts reached Talk. Android reported 741, 693 and 435 ms for activity launch. A fresh chat displayed offline help and one answer of 153 for 17 times 9. The 22-phrase command check compared production handlers without dispatching real actions. A separate Room fixture exercised add, remove, decline clear and approve clear. An injected clipboard provider exercised empty and background replies without reading personal clipboard data.
- UI tests covered Back, IR emitter labeling, settings persistence, transcript correction, mascot frames and simulated ready, listening, thinking, speaking and paused states at 320 × 520, 412 × 860 and 1024 × 720. A real short microphone test acquired frames and released the recorder. Reference audio tested Settings, music, synthetic contact, weather and arithmetic commands. The temporary English command pack and audio fixtures were removed after the run. The verified Gemma file remains available in Preview. The optional command pack must be staged again to repeat its dedicated tests.
- No Preview process crash appeared in the inspected Android crash buffer. The activity launch timeout and the low-level acoustic mismatch above remain test observations. The checklist does not infer that a simulated action succeeded on an external system.
- The workbook's 72C113CA tab has 223 manual scenarios. Ten met their acceptance criteria, 37 have partial evidence, eight are blocked and 168 were not run as complete scenarios. Excel recalculated those totals and showed Hold. There are 119 open P0 checks. The earlier Cases, Readings and AA031567 results were preserved.

### Next manual run

Start with quiet speech and live news readout, then test headset routing, an identified IR appliance, lock-screen reminder delivery, accessibility, low-memory and thermal behavior and the uninterrupted one-hour session. Use only test contacts, test notifications and test accounts for send or approval paths. Record the actual response, issue reference and attempt counts on the 72C113CA sheet. The hands-on checks remain open even when the corresponding rule or mocked service passed.

### Regression evidence

The debug and instrumentation APKs built. The first desktop run returned 986 passes, one failure and no skips. IrSuiteTest still expected an unconfigured fan to transmit. The revised regression test checks that no transmission occurs before setup and the exact Speed+ signal is sent once after saving a fan.

All 18 IR tests then passed with zero skips or errors. Only the test changed after installation. The full suite was not repeated. Android lint completed with zero errors, six warnings and five hints. Warnings concern an empty superclass call, redundant resource or manifest declarations and three version-catalog suggestions.

## Findings and changes

Paths below start at app/src/main/java/com/example/myassistant. Original findings and prior line references are in [SA-14](SA-14-ARCHITECTURE.md).

| IDs | Severity | Cause and change | Regression check |
|---|---|---|---|
| R001–R003 | Critical | skills/IrSkill.kt, transmitCommand and executeMacro. Category fallback could send to unrelated devices. Require a single target and an exact button or known alias. | IrSuiteTest and CommandRoutingPhoneTest use recording hardware. Check unknown room, zero and two TVs, then a named target. |
| R004 | Critical | ir/IrMacroStore.kt, save. Truncation could evict an older record. Reject creation at 32, allow updates and show the limit in ui/IrRemoteController.kt. | Fill a temporary store, attempt 33, reopen and compare all names. |
| R005 | Critical | ir/IrMacroStore.kt, readAllLocked. An unreadable file looked empty. Treat only an absent file as new. Reject malformed arrays and missing steps before replacement. | Corrupt a disposable file, verify error and unchanged content. |
| R006 | Major | skills/QuickUtilitySkill.kt and ClipboardSummarizeSkill.kt returned normal replies. core/Models.kt and ui/AssistantViewModel.kt now carry a session-only flag. ui/ChatTimeline.kt filters every saved snapshot, including later appends. | ChatTimelineTest checks saved content after a subsequent message. Visible text remains in the active conversation. This does not erase earlier history or cover a separately approved web request. |
| R007 | Major | llm/LiteRtLlmEngine.kt, unloadCurrent. Native close exceptions returned success. A failed close now blocks subsequent text and vision initialization until process restart. | NativeReleaseGateTest injects a close failure. No deliberate native crash on the phone. |
| R008 | Major | skills/PolicyEnforcedSkill.kt, permission. Disabling a parent could leave clear actions enabled. Check the parent before running or continuing a destructive request. | ToolPolicyStoreTest covers disabled Lists and Memory, including a pending approval. |
| R009 | Minor | nlu/ListParser.kt, additions and parseItem. Commas and conjunctions split quoted items and numbers. Preserve numeric punctuation and split shopping items outside double quotes. | ListParserTest and in-memory Room checks in CommandRoutingPhoneTest. |

No dependency, manifest or production configuration changes in this batch. The signed debug candidate uses the existing private English configuration.

## Initial installation and recovery on AA031567

Installed over Preview without clearing data. The Downloads copy of Gemma had a different digest. A local copy already on the phone matched the [published Gemma file](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm). Copied it into Preview and rechecked SHA-256 181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c. Left the original files alone. The earlier runtime mismatch message did not prove a library incompatibility.

| Backend | Context | Load | First output | Decode |
|---|---:|---:|---:|---:|
| CPU | 8192 | 3998 ms | 1276 ms | 17.0 tokens/s |
| GPU first | 4096 | 10616 ms | 580 ms | 24.6 tokens/s |
| GPU second | 4096 | warm | 198 ms | 32.3 tokens/s |

One short trial with different context limits. Both engines released. A long background instrumentation session stalled and returned two failures. With Preview brought forward, all four model checks passed in 31.4 seconds, including synthetic timer correction, reminder follow-up, indirect list recall and travel translation. Background reliability remains unproven.

## Speech findings on AA031567

The optional [Moonshine command pack](https://huggingface.co/onnx-community/moonshine-tiny-ONNX) was absent. Verified the three cached files against scripts/install-wake-word.ps1 and staged only those files for comparison. All six reference tests passed including the 12% calculator sample and physical microphone acquisition and release. A different synthetic voice failed on music, name and quiet arithmetic. Adding silence improved music but degraded arithmetic, so no padding change was applied.

Five Microsoft David fixtures, two passes per condition, noise at 12 dB signal-to-noise ratio. Times include model setup. These short synthetic tests do not predict accuracy for a particular speaker.

| Decoder | Clean exact | Noisy exact | Clean / noisy median | Clean / noisy word error |
|---|---:|---:|---:|---:|
| Whisper base int8 | 8/10 | 8/10 | 1363 / 1398 ms | 3.7% / 3.7% |
| Moonshine command int8 | 6/10 | 4/10 | 846 / 755 ms | 7.4% / 25.9% |

Whisper confused the synthetic contact Amma with Emma. Never silently substitute contact names. In an isolated Talk probe, the first audio level arrived in 208 ms, the peak was 6%, and neither expected word matched. The speaker-to-phone acoustic path was uncontrolled. No calls or messages were sent. Repeat with a person at normal distance, then quietly, and check the transcript before confirming any action.
