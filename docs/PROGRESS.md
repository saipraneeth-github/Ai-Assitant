# PROGRESS (handoff log: newest entry on top)

## 2026-12-18 - SA-21

- [Device checks and follow-up fixes](SA-21.md) cover real microphone errors, Indian number scales, translation interruption, CPU/GPU switching and dated match follow-ups.
- Installed 838F5CFF on I2220. 62 device checks passed. Talk and Live Voice returned correct scale conversions with speaker-generated audio. Dated match follow-up kept the fixture but could not verify the award.

## 2026-12-18 - SA-20

- [Answer tuning and Indian English](SA-20.md) verified on I2220. Installed A005D47A with English (India). Two synthetic runs each recovered 8/8 key terms compared with 7/8 raw. Gemma, web and foreground translation checks passed. Background translation and real voice remain open. Model weights are unchanged.

## 2026-12-18 - SA-19

- Preview 5EF26AD7 installed on I2220. [SA-19](SA-19.md) covers three synthetic audio inputs and a separate two-turn production lookup test. Live search took much longer when backgrounded. No voice recording or model training.

## 2026-12-18 - SA-18

- Installed Preview C493FEE7. The [live lookup check](SA-18.md) corrected the simulated ODA transcript, returned three sources and four distinct sentences without spoken ordinal labels. Actual microphone and playback checks remain open.

## 2026-12-18 - SA-17

- [Live answers and long turns](SA-17.md) installed on I2220 as Preview A1189986. Automatic web lookup returned three sources and four spoken points. Multi-part Telugu to Odia passed twice on the final build. Recorded Telugu recognition passed separately. Check acoustic playback and meaning next.

## 2026-12-18 - SA-16

- Jarvis Preview is now the active assistant. [Phone checks](SA-15-PHONE.md) cover Talk, Power, headset taps and live Interpreter. Long headset press remains unresolved. Added -Preview to both Indic installers. Three language tests passed.

## 2026-12-18 - SA-15

- APK assembly passed. The first desktop run had one obsolete assertion in 987 tests. After correcting that test, the targeted IR suite passed 18/18. Android lint had zero errors, six warnings and five hints.

- [Phone verification](SA-15-PHONE.md) covers the installed candidate 72C113CA. Gemma was recovered from a checksum-matched local copy. Two 78-test runs, four model tests and CPU/GPU generation passed on I2220. The temporary Moonshine comparison and acoustic test exposed recognition limitations.
- Addressed R001–R009 in code. Updated the [Excel checklist](outputs/sa08-release/Jarvis-Phone-Tests.xlsx) with independent candidate results. Release remains on hold for manual coverage.

## 2026-12-18 - SA-14

- [Architecture findings](SA-14-ARCHITECTURE.md) include direct IR targeting, macro storage, clipboard retention and native release failure handling. This review changed documentation and the test workbook only.
- [Phone workbook](outputs/sa08-release/Jarvis-Phone-Tests.xlsx) retains historical Cases and Readings. AA031567 has 181 original cases and 42 additional checks, all Not run. Begin with covered-emitter or fake hardware tests. Use disposable data. Desktop Excel opened all four tabs read-only. In-memory tests verified results and missing evidence. Native phone verification remains open.

## 2026-12-18 - SA-11 / SA-12 / SA-13

- See [review and test evidence](SA-12-REVIEW.md). Fixed four reported paths and the IR row. Added per-button Flipper preview, bounded signal and web input, collision-safe imports, deterministic macros, alarm restore isolation and on-demand Gemma integrity checking.
- Preview AA031567 and test FEFFAF6B match the previous signing identity. 40 focused tests and 976 full-suite tests passed. Lint reported 0 errors, 7 warnings, 5 hints. A follow-up run passed 183/184. Corrected the obsolete null-checksum assertion, then all 4 tests in that class passed.
- Pending handset update and post-fix phone checks. On the original 2DC92286 build, Back exited from Memory and Tools and the IR label was absent. No user clipboard or shopping data was used. Do not assume the current Gemma file matches the tested copy based on size alone.

## 2026-12-18 - DEV-01

- Installed astra-verify-done for Codex in this repository. Use existing batch verification rules. Checked YAML metadata and source files against e5148a18. No Android runtime change.

## 2026-12-16 - SA-10 Voice fixes

- Fixed hand positioning relative to the torso. Added Android greeting hints and microphone-only handling of isolated HRV. Kept explicit acronym questions and typed input unchanged.
- Increased local pause tolerance to 2080 ms. Platform recognizers can ignore silence hints. Commands with pauses can use Dictation when available. Shared readout speaks up to three separate web excerpts without an installed local model.
- 157 focused JVM tests passed. Updated Preview in place on iQOO, verified APK hash 2DC92286 and launch. Real voice and web audio pending. In both modes say Hey Jarvis, then Check the latest news, pause one second and add in Hyderabad. Check one combined search and audible excerpts. Confirm hands stay still relative to the torso.

## 2026-12-16 - SA-09 Voice mascot redesign

- Replaced the orange figure with a floating pearl robot using cached vector artwork and one motion clock. Removed an unused banner loop and increased the live figure size.
- Preview F91A88DA installed in place on iQOO. Installed SHA-256 matched the build. Two MascotCue tests passed. Synthetic motion comparison passed and six rendered expressions were inspected. Verified visible controls at 320x520, 412x860 and 1024x720 after switching the layout test to direct traversal of Compose accessibility nodes. Removed the instrumentation package.
- Manual check: open Live Voice, speak softly then normally, interrupt the reply and tap End Live. Physical mic response, sustained battery and frame performance were outside this visual check.

## 2026-12-16 - SA-08 Ordered upgrades

- [Device acceptance checklist](SA-08-device-checks.md). Phone disconnected. Do not treat on-device behavior or speed as verified.
- Review email from Chat > More > Watch email > Review. Read once, unlocked, on automatic notification policy only. Local extractive summaries and template drafts. The approved draft opens an external composer with a blank recipient. Mail clients vary in URI support.
- Model load planning considers heat and low-RAM status. Compare actual backends in Models with a fixed prompt and manually release between selections. GPU startup recovery remains under the existing guard.
- Older context excerpts rank decision sentences, names, dates and topic matches. The daily digest now shows priority reminder time and optional next busy calendar time without message text. Enable calendar times separately.
- Voice cues cover thanks, unclear speech, navigation, documents and low battery. Extracted MailWatch, MailReviewDialog, MascotCue, BenchmarkCoordinator, BackendTrial and MorningAgenda from screen or runtime responsibilities.
- Preview debug and Android test APKs assembled. 967 JVM tests across 126 suites passed with zero skipped. Full lint completed with zero errors, ten warnings and five hints, matching the previous counts. Preview package com.example.myassistant.englishqa, debug signature verified, archived copy Jarvis-Preview-SA08-B4384E97.apk matched SHA-256.

## 2026-12-16 - SA-07 Email alerts and mascot cues

- Ask "check my email" for a one-time count. With notification access and automatic notification reading enabled, open Chat > More > Watch email. The indicator counts active Android email-category alerts only. No message content, polling or new service. Stop or leave Chat to end the watch.
- The voice banner and Live Voice draw task hints from a bounded portion of the current request. These decorations use the existing animation phase. A live capture error gets a separate retry indicator.
- Preview debug APK built. All 43 tests across six affected suites passed, zero skipped. No new dependency or manifest change.
- Device checks pending. Compare app memory and frame timing with the same model loaded and identical prompts before and after. Check email delivery, dismissal, group summary exclusion, denied access, phone lock and stopping the watch. Check Live Voice at compact and large sizes.

## 2026-12-16 - SA-06 Submission review

- Resume from [the seven-step plan](SUBMISSION.md). See [the report](SUBMISSION-REPORT.md) and [the original pending inventory](SUBMISSION-CHECKLIST.md).
- Updated Live Voice, scoped follow-ups and project labels, introduced explicit topic resets and the seven-day reminder view. Reviewed permission boundaries, duplicate facts, scoped search, action item extraction and timed calendar conflicts.
- First Preview build and Android test APK assembled. All 949 JVM cases passed. Full Android lint ran once with 0 errors, 10 warnings and 5 hints. The owner took the handset away before these builds were ready. No install or physical acceptance is claimed.
- Final batch fixed calendar type inference and passed both APK builds and all 957 tests in 121 suites. No failures, errors or skips. Preview signature verified. Full lint applies to the earlier batch.
- Keep the daily app and its data intact. Use the Preview variant for the remaining hardware checks. Do not close the Odia fidelity issue without device evidence.

## 2026-12-15 - SA-05 Development and local text skills

- Installed repository-scoped LiteRT-LM and Android Material 3 design skills in `.agents/skills`. The lockfile records the upstream revisions. The skill files and their licenses remain in the development checkout.
- Added explicit local text summary and key point requests to the writing tool. Source text preserves punctuation and case. Both commands use the existing writing permission and local model, including when source text quotes a device command.
- Verified both commands on iQOO in Preview. The longer schedule passage condensed to the closure, reopening time, and appointment change. Key point extraction preserved the number of forms, check-in time, and door closure. Removed the temporary conversation.
- The Preview APK and all 11 focused writing-tool tests passed. Stopped the remaining full lint run after recording the owner's rule to reserve it for major builds or substantial changes.

## 2026-12-14 - SA-04 Preview headset and model switching

- Final private Preview APK installed. The model test opened MainActivity before starting inference and completed one CPU turn and two GPU turns without intervention. CPU release took about 120 ms. GPU load took 4.17 s, followed by 23.78 and 31.94 tokens/s. A JVM test covered background CPU selection without overwriting the saved backend. Real background fallback remains unverified.
- Kept raw frames for a uniform decode gain, used a separate Silero detection copy, and extended tap pre-roll to 768 ms. The two normal Talk probe questions and the 80% longer phrase matched exactly. The 50% short phrase timed out and a no-playback control returned no text. Through the actual Bluetooth route, the 80% arithmetic and 50% time questions both succeeded on the updated APK. Removed only the synthetic test chat.
- The unsplit Telugu-only recognizer still missed the English tail. The optional test with mixedFixture=1 and compareSplit=1 found the pause and preserved key phrases from both halves via two local decoders with known language order. This is diagnostic only. Scratch files removed. No model weights or audio added to Git.
- Final build and lint passed with 0 lint errors. Of 55 focused JVM checks, one initially expected an exact amplitude ratio after truncating samples to integers. Corrected the test to allow the mathematically bounded rounding difference and reran all 3 QuietTapGainTest cases successfully. No repeat full suite.

- On the iQOO, granted Preview Bluetooth Connect after the owner connected the headset. The active Android recording stream reported AUDIO_DEVICE_IN_BLUETOOTH_SCO_HEADSET. Through the actual Talk UI, synthetic time and arithmetic requests produced correct local answers. The arithmetic request used 80% synthesis level. The communication route was released between turns. A continuous voice follow-up opened separately and timed out. No calls or external messages.
- The first conditioning build passed 853 JVM tests, build and lint. Full-level synthetic questions matched. At 50% the short command produced NO_MATCH, and the 80% longer one lost the opening or failed recognition. A no-playback control timed out. Adjusted detection and decoding separately for the next comparison.
- CPU teardown completed in under 400 ms. Two background GPU startups completed shortly after opening MainActivity, after total load times of 42.6 and 10.3 seconds. Both completed two GPU turns and native release. The connection stayed up on both retests. Preview now gates new GPU startup on a resumed activity. Existing loaded sessions are not migrated.
- The separate staged Telugu control passed. A Telugu clip followed by a short English settings phrase retained the Telugu checkpoints but lost the English phrase when decoded as Telugu alone. The opt-in phone comparison uses scratch files and keyphrase flags only. It never dispatches an action or changes the installed language preference.

## 2026-12-14 - SA-03 Preview chat and physical microphone checks

- Observed repeated permission cards after a grant, tall text action rows and a local response echoing the prompt field. Filtered obsolete cards in the UI only, observed permission on resume, added an inline three-dot menu, and changed the Preview default name without overwriting saved names. Exact current-field echoes now ask for clarification locally. Existing saved replies are unchanged.
- Used Windows Zira speech through the iQOO microphone with InAppTalkSpeechPhoneTest. The probe does not dispatch actions. Two distinct English questions matched exactly at full synthesis level. At 50% and 80% synthesis level the probes reported TIMEOUT, despite successful test harness exits. The same longer question matched at 100%. These are playback levels, not calibrated sound measurements. No system volume change.
- Installed only the private Preview update. All three CommandRoutingPhoneTest cases passed using synthetic routing, intercepted sharing and a temporary correction.
- The Preview build, 850 JVM tests and lint passed (0 errors, 8 warnings, 5 hints). Another 46 phone tests passed across database operations, migration, alarm and approval handling, privacy, navigation, contact lookup, calls, messaging, price follow-ups, undo and settings navigation. External actions were simulated.
- Verified the new menu and Edit as new draft, cleared warnings, and default title. Through the real Talk button, time worked and arithmetic returned 20 on a second attempt. In a scratch chat, Project A returned no match with only Project B saved. Project B returned its fact. Removed the fact, located the scratch chat by message text, deleted only that chat and reopened the previous chat. The old saved reply remained unchanged.

## 2026-12-14 - SA-02 iQOO Preview phone checks

- Updated only the private English Preview and its test package. Five VoiceTurnAndroidAcceptanceTest cases and two ConversationStoragePhoneTest cases passed. The synthetic VoicePreviewOfflineFixturePhoneTest passed after staging and verifying the missing PCM fixture. Removed the fixture. No live audio recorded.
- Declining the microphone rationale showed the recovery card. App settings opened and returned with permission still denied. Memory opened on Chats with Saved facts last. In Settings > Manage saved memory, editing Project B into Project A showed the duplicate message and preserved both. Removed both test facts. Direct edit is missing in the Saved facts tab.
- Engine displayed CPU and GPU correctly and stayed readable at 130% font size. Restored 100%, CPU selected, Remember off. With the same short color prompt, first and warm native speeds were 18.6 and 19.1 tokens/s on CPU, 22.3 and 35.8 on GPU. Manual GPU to CPU to GPU switching after releasing the model succeeded. These are single samples with different context limits.
- The separate PreviewTextBackendPhoneTest logged CPU only. USB dropped and reconnected. Stopped the stalled Preview test process after three minutes without a GPU result. The cause is unknown. Live voice and Project B-only retrieval on the handset remain open.

## 2026-12-14 - SA-02 Round two Preview integration

- Integrated voice v2, memory v3 and the UI-only dashboard. Automatic provider fallback requires evidence of a setup failure before capture. Explicit repeat prompts remain available. Recall keeps adjacent labels such as Project A distinct. Duplicate edits preserve both records and explain the conflict.
- The dashboard separates streamed text chunks from measured native token throughput. No engine timing changes. The combined Debug build and all 848 JVM tests passed. Lint flagged a direct StateFlow read in AssistantModelTab. Observing the flow and deriving the running flag fixed it. The lint recheck passed with 0 errors, 8 warnings and 5 hints. Tests ran once before this UI-only correction.
- Phone checks remain open under SA-02 and T-088e. Verify quiet and mixed speech, denied mic access, repeat prompts, label recall, duplicate edits and the dashboard at large font sizes. No installation in this batch.

## 2026-12-13 - SA-01 Preview backend preference

- Settings > AI Model and Engine share an optional remembered CPU/GPU/Auto selection. The toggle defaults off. The active backend is reported separately and CPU fallback does not rewrite the preference.
- A failed or interrupted GPU initialization blocks more automatic GPU attempts until explicit Retry GPU. The Preview debug build, lint and all 825 JVM tests passed, including 13 new preference and startup-guard cases. Updated Preview in place on the iQOO. With Remember enabled, the first local reply after a verified new Preview process used GPU; disabled, the next restart selected CPU. Restored Remember off. Daily Jarvis and Preview's installed Gemma digest were unchanged. GPU failure was simulated on Windows, not forced on the device.

## 2026-12-13 - T-088e Integration preparation

- [Preview and repository checks](android-production-verification.md) verified the installed debug APK and found no separate agent branches. The existing release APK is unsigned. Permission denial, live mixed speech and signed upgrades remain open. No rebuild or repeat unit suite.

## 2026-12-13 - T-088e Voice recovery and T-061 timing baseline

- [Mic permission retries, interruption cleanup and Live Voice noise handling](voice-recovery.md) passed 773 JVM tests and eight synthetic Android checks. Lint reported 0 errors, 8 warnings and 5 hints. Updated only Jarvis Preview and verified the APK hash and model directories. No dependency or manifest changes.
- [Gemma measurements](benchmarks.md) favor warm GPU throughput. CPU remains active. The background test resumed after an OS freeze. Next check live permission dialogs and headset recovery. Sustained battery and thermal testing remains open.
- Owner requested verification once per 2–3 features. See AGENTS.md.

## 2026-12-13 - T-091 TensorFold architecture notes

- Saved [design references and an iQOO experiment](tensorfold-architecture-notes.md). The review covers conversation summaries, reuse of previous computation, memory budgets, recovery and measurement. No runtime changes or dependencies.
- Continue T-088e reliability checks. Use T-061 for the performance baseline before deciding on an optimization.

## 2026-12-13 - T-088e Private English setup and on-device Gemma

- The owner confirmed live Talk on Jarvis Preview. Copied only the verified Gemma model into Preview. Three local intent tests passed together in the foreground after a background freeze. The personal installation was untouched.
- The [private English debug option](private-english-setup.md) bundles Whisper Base for a separate package, validates staged files and protects saved choices. Engine shows its status. The normal debug APK was checked for zero Whisper Base assets.
- Fresh iQOO test installation passed synthetic speech on startup and restart, forced Tiny recovery for two new clips and the pending-approval editor test. Removed the temporary packages. Both builds passed, 770 JVM tests passed with zero skips, lint reported 0 errors, 8 warnings and 5 hints. No new dependencies or manifest changes.
- T-088e remains open for the historical Tiny case, live mixed-language tests, background recovery, permission and peripheral checks and signed upgrade testing.

## 2026-12-12 - T-090 Voice readiness, contextual reminders and Today

- Talk and Live Voice distinguish preparation, listening and processing. The Telugu command decoder checks for missing initial speech using the same recording.
- New chats show a local Today card. Reminder, weather, media and routine answers offer actions. Follow-up reminder changes require approval and recheck the stored row. Chat saves reuse the committed snapshot.
- Debug and AndroidTest builds passed. All 766 JVM tests passed with zero skips. Lint reported 0 errors, 8 warnings and 5 hints. The [12 isolated iQOO tests](android-today-and-followups.md) passed twice after fixing stale accessibility reads in the transcript test. No new dependencies or manifest changes.
- Next T-088e. Check live speech, permission recovery and real device integrations before replacing the personal installation. Keep Jarvis Preview separate.

## 2026-12-12 - T-089 Reminder safeguards and Assistant navigation

- Memory opens with Chats, Reminders, Activity, Saved facts. Assistant has compact shortcuts, larger controls and recovery actions for local voice failures. Tools groups voice, Lens, translation, commute, IR Lab and Engine.
- Reminder deletion checks approved rows against stored values. Room v3 records trigger time and notification request status. An immediate time question after a single result rechecks that reminder. Routine and IR names survive ID collisions. IR macros count steps with successful transmissions.
- Debug and AndroidTest builds passed, 760 JVM tests passed with zero skips, lint reported 0 errors, 8 warnings and 5 hints. All seven [isolated iQOO checks](android-reminder-ui-checks.md) passed including the migration and Chats default. The separate Jarvis Preview installation leaves the personal APK and data intact. No new dependencies or manifest changes.
- Next T-088e. Verify live recognition and permission recovery separately before replacing the tested personal build. Actual notification visibility, spoken playback and appliance response were not exercised.

## 2026-12-12 - T-021 / T-074 / T-081 / T-083: personal safety batch and GitHub preflight

- Clock requests that name a specific day/date, frequency or unsupported schedule do not hand off an undated alarm. Untimed date information is not silently dropped, and an ordinary handoff is reported as a request, not verification that Android scheduled it.
- Custom routines preserve child approvals and permission continuations. After a terminal step they report its real result and ask before moving on; negative, stale or repeated replies do not automatically advance the routine. This is in-session behavior, not durable background automation.
- Model-suggested alarm, timer, device, note, notification, media and IR actions must match the original user request before delegation. Notification replies use app labels and counts only and block access on locked devices. Passive memory requires explicitly saved Auto, and its policy is rechecked before storage; Off does not delete facts.
- The combined Debug and AndroidTest APKs built, and all 726 JVM tests passed with synthetic/fake sinks. Main APK digest: 3055490A5638C9A08F07F8558DFF697BD8AD37A0DC30D7D32BCEA7B99247382D. Test APK digest: 8661FEE6F16BB4B99E7FE827C6250B4FD55FFB032CD9F9F57E7E866A80FDA7C4. Lint finished with 0 errors, 8 warnings and 5 hints. Both APKs verified with the project signer and are preserved on D: in the ignored QA directory personal-safety-batch-3055490a. No phone install, microphone change or Git push. See the combined acceptance checklist.
- Added the GitHub build-and-tuning guide and read-only repository preflight. Clean and intentionally blocked synthetic scanner cases passed. Index and working-tree checks require review for the tracked weather PCM fixture and lack of a root project license. No clean-clone build of the intended publication commit and no history audit yet.


## 2026-12-11 - T-088e Repair reproduced voice/chat failures

- Background replies now save in the app-owned timeline, not the departing screen. Regressions cover saving exactly once and discarding an interrupted answer after a deliberate chat switch.
- Offline QA favored the existing English specialist on the reproduced wrong-phrase case and separate controls. Tiny short English uses original audio first. Telugu preview safely recovers a dropped beginning in the reproduced local clip rather than accepting a partial or guessing the subject.
- Built both APKs, passed 682 JVM tests, and installed Debug in place. The iQOO background reply and both forced Tiny tests passed; mixed-language names and spoken music search still failed in held-out trials. No release or Git push.

## 2026-12-11 - T-088e Assistant layout preference

- The Assistant shortcut strip can be hidden in Settings > General > Show Quick actions. The default preserves the old layout; the setting persists per installation.
- The toggle affects only the shortcut header and strip. It does not disable the microphone, keyboard, camera, bottom navigation, or the underlying features.
- Installed in place on the iQOO. Verified the strip disappears, the off state survives reopening Settings, and Talk and the keyboard composer remain available; restored the original on state and confirmed the strip returned.

## 2026-12-11 - T-088e Real microphone trial and dialogue recovery

- Fresh English speaker-to-phone questions transcribed exactly, but the on-device model repeated its previous answer instead of addressing a new condition.
- Telugu preview used IndicConformer after saving the settings. It lost or replaced the English-derived subject in a fresh question, including a loss in direct-file decoding. Restored the original phone preferences.
- The combined Stop-to-Talk, conditional routing, prompt, and Quick actions build passed 673 JVM tests, Debug and AndroidTest assembly, and lint (zero errors). Fresh conversation retesting isolated a recognition failure despite a relevant answer to corrected foreground text.
- See [microphone architecture and acoustic results](android-microphone-chat-architecture.md). Nothing released or pushed.

## 2026-12-10 - T-088e Release-candidate checks

- Fixed public-price follow-ups with approved scoped context, permission-checked contact phrases, distinct web-mode settings, weather/date and consent regressions, fail-closed encrypted writes, and reauthorization of wrapped actions after policy changes.
- Debug APK and matching runner updated in place on I2220. **659 JVM tests passed.** Android JUnit: 40/44; direct rechecks confirmed the main sub-tabs and all four actual lookup selections, and a synthetic shared-text summary preserved its facts. The prior Tiny-only, short-utterance failure and final editor accessibility assertion are still open.
- See [Android production verification](android-production-verification.md) for evidence, build identities, release restrictions, and the remaining physical and signed-artifact gates. Nothing was published or pushed.

## 2026-12-09 · T-088d App-wide Android UI refresh

- The main screens use a shared header, bottom navigation, and light and dark palettes.
  Assistant shortcuts fold away once a conversation starts.
- Memory keeps its section tabs in view. Settings separates General, Voice & AI, and Privacy.
  Engine separates Models, Speech, Device, and the debug test tools.
- IR Lab adds a searchable remote picker, pinned sweep actions, a simpler file import, and
  on-demand menus for saved remotes and macros.
- Voice, Saved Memory, Diagnostics, and Translate use the same header. Commute, shared
  content, and reminder replies use the refreshed typography and controls.
- Gradle packaged the debug APK, all 538 JVM tests passed, and lint reported zero errors.
  Installed on the I2220 and checked all four main tabs, the Settings sections, the Assistant
  composer, and all four IR Lab sections. Verified Back from Translate, Voice & language,
  Saved memory, and Diagnostics. Larger font sizes and controls during an active sweep
  remain follow-up device checks.

## 2026-12-09 · T-088c Flipper Jr IR device discovery

- IR Lab → Sweep tries Power or Volume Up from built-in, imported, and packaged profiles.
  The app displays the transmitted protocol, carrier, pulse count, and duration for each candidate.
- The offline catalog includes 18 model profiles across TVs, fans, air conditioners, AV receivers,
  projectors, and set-top boxes. NOTICE records the two pinned sources and their licenses.
- Optional camera auto-stop watches for a sustained brightness change inside the aiming box.
  Camera permission is requested on demand. Frames stay in memory, and the preview closes when
  the app leaves the foreground. Device responded supports manual confirmation.
- The sweep holds the exact successful transmission and offers another button when available.
  Approval opens the naming step. An alternate power code saves as a one-button remote when
  the catalog has no matching full profile.
- The debug APK built and installed on the I2220, which reports camera and consumer IR support.
  All 538 JVM tests passed, and lint reported zero errors. T-088c tracks the camera and IR
  checks against real appliances.

## 2026-12-09 · T-088b Confirmation, speech privacy, and Maps alerts

- Confirmations require a complete approval phrase. A different call or SMS request keeps
  the pending action unapproved. Carrier SMS reads the recipient, number ending, and message.
- Assistant, AI Chat, and the emergency recognizer use Android's on-device service when they
  need Android recognition. Offline capture logs the outcome.
- Active Google Maps delays can generate a private Android notification. A destination check
  opens directions for the requested place. The Engine tab checks Android's on-device
  service and the installed Moonshine pack independently.
- Debug APK built, all 532 JVM tests passed, and lint reported zero errors. ADB reported no
  connected phone. The handset checks for SMS readback, traffic notifications, and the
  Engine status are in T-088b.

## 2026-12-09 · Phases 1–9, M3 4-tab UI redesign, repo cleanup & doc sync

- Completed Phases 1–9 and Material 3 redesign across the 4-tab navigation layout
  (`Assistant`, `Memory`, `IR Lab`, `Engine`, plus top-bar `Translate` and `Settings` overlays,
  `CommuteModeScreen`, and `DiagnosticsScreen`).
- Key capabilities now in tree (`AppContainer.kt`):
  - **Voice, BT & Assistant integration:** `AssistantVoiceInteractionService`,
    `AssistantVoiceInteractionSessionService`, `VoiceForegroundService` (opt-in `OnnxWakeWord`,
    OFF by default), `BluetoothCommuteMonitor`, `MediaButtonReceiver`, `ACTION_VOICE_COMMAND`,
    `SEARCH_LONG_PRESS`, and 5s short-confirmation capture in `SpeechSession`.
  - **IR Lab & Macros:** `IrTransmitter`, `FlipperIrFormat`, `IrRemoteStore`, `IrMacroStore`,
    SAF import/export, `IrSkill`, and interactive `IrRemoteScreen`.
  - **Second Brain, Routines & Digest:** `PersonalKnowledgeIndex`, `LocalDocumentReader`,
    `CustomRoutineStore`, `DailyDigestScheduler` / `DailyDigestReceiver`, `AppShortcuts`,
    `GreetingSkill` (`< 1 ms` offline greetings), and live Google Maps traffic monitoring via
    `NotificationAccessService` + `NavigationSkill`.
  - **At-rest encryption:** `LocalFileCrypto` (`AndroidKeyStore` AES-256-GCM `MYA1` format with
    legacy UTF-8 auto-migration) for `PersonalMemoryStore`, `ChatHistoryStore`, and
    `CustomRoutineStore`.
- **Repository cleanup & doc update:** removed JVM crash/replay logs (`hs_err_pid*.log`,
  `replay_pid*.log`), `.playwright-mcp/`, 31 already-applied patch/zip archives, dropped stale
  tracked `artifacts/app-debug.apk` from git index, removed obsolete root snapshot/prompt/prototype
  files (`bugs.md`, `master_prompt_pending_tasks.md`,
  `myassistant_material_3_android_ui_design_prototype.html`), hardened `.gitignore`, cleaned the
  UTF-8 BOM from `SpeechSession.kt`, and refreshed `README.md`, `AGENTS.md`,
  `docs/ARCHITECTURE.md`, `docs/SPEC_INTENTS.md`, `docs/STORAGE_SECURITY.md`,
  `docs/CAR_AND_HANDSFREE.md`, `docs/DAILY_COMMANDS.md`, `docs/RELIABILITY.md`, and
  `docs/FUNCTIONALITY_MATRIX.md`.
- **Verification:** `:app:testDebugUnitTest :app:assembleDebug` exited `0` (`532` JVM tests across
  `71` suites, `0` failures, `0` errors, `0` skipped). Physical-car steering-wheel / lock-screen
  triggers and long-duration wake-word battery impact remain **UNVERIFIED**.

## 2026-12-06 · T-088a Speech capture and offline recovery audit

- Notification Stop cancels the turn holding the shared microphone lock. Android's
  on-device fallback remains available on connected devices, and the speech state returns to
  idle when unified recognition releases the microphone. The interpreter stops its own turn.
- When the English command model returns empty text or fails to decode, another
  installed local model can retry the captured audio. Regional retries clear stale partials.
  Reminder replies use the English grammar, and system partials require a caller request.
- Chat assigns a session ID before saving the first transcript entry. Saves, deletes,
  and clears are serialized so a fast response stays with its original session.
- Changes are in `AppContainer.kt`, `service/{AssistantRecognitionService,VoiceForegroundService}.kt`,
  `voice/{AndroidSttEngine,AndroidTtsEngine,EmergencyAndroidSttFallback,EnglishCommandSpeechRecognizer,OfflineAsrEngine,SherpaQwenAsr,UnifiedSpeechEngine}.kt`,
  `ui/{AssistantViewModel,InterpreterViewModel}.kt`, `UnifiedSpeechCoreTest.kt`, build configuration
  and speech docs.
- The restored English capture profile and primary decoder are used first. This patch removed
  production cloud speech wiring and its build-time key under the project's on-device rule.
  Playback chooses only voices that Android reports as installed and offline.
- The debug and instrumentation APKs built. All 482 JVM tests passed, and lint reported
  zero errors, eight warnings, and three hints. The new tests cover microphone cancellation,
  connected-device fallback, and same-buffer recovery with incomplete model packs.
- Installed and opened the debug APK on the I2220. All five selected phone tests passed,
  covering real microphone capture and release, synthetic call and weather phrases,
  audio segmentation, and recovery after an empty decode.
- For the manual phone test, tap the Assistant mic, stop from the notification, and tap the
  mic again. Repeat in AI Chat, then turn on airplane mode and say “Set a timer for two
  minutes.” In a fresh chat, send “2+2” and reopen History to check that the question and
  answer are in one saved session.
- Live checks remain for English, Telugu and Odia microphone accuracy, headset capture,
  system recognition callbacks and offline playback on the handset. Finish the live T-088
  reliability checks after the T-088a phone checks.

## 2026-12-06 - Restore pre-upgrade Assistant and Chat recognition

The user reported continued speech regressions after the unified capture and model changes. Assistant and AI Chat now use the AndroidSttEngine routing and English Moonshine decoder from commit 7578278, with the earlier English Command and Dictation setting behavior. Command capture still shares the foreground service and recorder. Interpreter and other unified callers retain their existing engine. The rollback was installed on the I2220 and passed five phone tests including the synthetic call fixture through the restored English decoder. Live user speech remains unverified.


## 2026-12-06 - Restore offline English command capture

The old command path used Android's speech-recognition microphone source and an RMS endpoint tuned for quiet speech. Phase 1 replaced those with the voice-communication source and Silero endpoint. Offline English Assistant and Chat turns now reuse the earlier capture profile inside the shared foreground-service microphone lock. Moonshine again retries an empty decode with the earlier padding and rejects a partial result when it emits a special token.

Debug build, 479 JVM tests, lint and four I2220 instrumentation tests passed. The tests cover the synthetic call and weather phrases, recorder acquisition and release, and same-buffer decoder fallback. The live contact phrase still requires owner verification.


## 2026-12-06 - Larger offline speech model

The latest reported turns reached Whisper Tiny and produced text. The Orchestrator displays the speech decoder result before handing it to the intent router. Added support for the larger multilingual Whisper Base pack in files/asr/sherpa-onnx-whisper-base and installed it on the I2220. General utterances prefer Base over Tiny. Short call, device, media and confirmation behavior keeps its existing path.

Debug build, 479 unit tests, lint and four phone tests passed. Phone diagnostics confirmed Base produced text on the synthetic weather test. The exact transcript from the owner's live retest still needs confirmation.


## 2026-12-06 - Offline weather question regression

The phone accepted nonempty English command-model transcripts and skipped Whisper even for open-ended questions. The offline engine now checks those questions with the installed Whisper pack. The weather parser accepts "how is the weather" and its contraction. An initial Whisper-first change broke the synthetic call fixture and was replaced before the final install.

Final checks on the I2220 passed for synthetic spoken "How is the weather today?" through Silero, offline ASR and the weather parser, the synthetic call fixture, real microphone acquisition/release and empty-decoder recovery. Debug build, 479 JVM tests and lint passed. The original user recording was unavailable for replay.


## 2026-12-06 - Phase 1 offline no-match recovery

Two live turns delivered 22,528 and 20,480 PCM samples to Moonshine and returned no text. The offline engine previously tried only the first eligible decoder. It now retries the same utterance using the next installed backend, including the quantized multilingual Whisper Tiny pack installed on the I2220. No model weights were added to Git.

Debug build and all 478 unit tests passed. Lint reported zero errors. Three tests passed on the phone, including an intentionally empty first decode followed by Whisper recognizing the synthetic settings command. The other two exercised microphone capture/release and the existing Silero-to-Moonshine path. The original spoken audio was not retained and could not be replayed.


## 2026-12-06 ? Phase 1 shared speech recognition (verification open)

- Assistant/chat, interpreter and system recognition use UnifiedSpeechEngine. Wake and command capture share the AudioCaptureManager recorder. Foreground promotion precedes command capture.
- Sarvam realtime uses automatic language ID and retains PCM for offline decoding. Partial text is display-only. Installed local models precede Android on-device recognition.
- The APK includes checksum-verified Silero VAD. The statically linked Sherpa 2.0.3 Android library avoids a native runtime version conflict on ARM and x86_64. On 32-bit x86 the existing local decoders and energy detector remain available. An optional Qwen pack is discovered in files/asr/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.
- Gradle debug, instrumentation APK, unit tests (478 passed), and lint passed. On an I2220 running API 36, two instrumentation tests passed. The bundled Sherpa VAD segmented the synthetic call fixture and Moonshine decoded it correctly. A separate foreground microphone test captured and released real 16 kHz frames with AEC and NS attached.
- Open checks include authenticated Sarvam streaming and latency, mid-turn socket loss, Telugu/Tenglish accuracy, the optional Qwen pack, emergency system recognition and other Android versions. SARVAM_API_KEY was absent from the local build. Phase 2 remains pending.

## 2026-12-05 · T-088 AI Chat speech trace and decoder limit

- AI Chat's Talk control calls the ViewModel and then the Orchestrator. The
  Orchestrator prepares the audio route and uses AndroidSttEngine. In English
  Command mode, that engine uses the installed Moonshine command pack.
  CommandAudioCapture collects 16 kHz PCM and stops after silence. The
  English decoder returned a nonempty result for the live mismatch, so the
  Orchestrator published it as heard and handed it to the same router used
  by typed input. CallSkill checks the command and gates a resolved contact
  behind confirmation before an Android call.
- In Dictation the app uses Android offline recognition. The observed
  language-unavailable, no-match and timeout events came from that path.
  Interpreter, reminder replies and system recognition enter UnifiedSpeechEngine
  separately. Its Moonshine fallback shared the fixed-length decoding defect.
- Both Moonshine decoders now cap generated tokens by input duration and reject
  output if the budget is exhausted. The minimum budget allows short commands
  to include multiple tokens. This follows the Moonshine model card's guidance
  to limit hallucination loops. It cannot validate every short transcript.
- Desktop probes with Moonshine Base INT8 and full precision each matched two
  of four synthetic call controls exactly with the production decoder. The
  missed controls still changed the name. Both weight sets stayed in ignored
  evaluation storage.
- Debug and test APKs built, 478 JVM tests passed, and lint passed. The updated
  debug APK installed on the iQOO 12 and passed the existing synthetic command
  checks and the clean call control. A live Command attempt still failed:
  1,540 ms captured, 840 ms above the speech threshold, and no usable
  transcript. A longer attempt returned text, but exact wording was not logged.
- The iQOO lists Gboard as the default keyboard and Google's speech component
  as the default recognition service. The app's on-device recognizer request
  still returned no match or timed out in live Dictation checks.

## 2026-12-05 · T-088 AI Chat microphone follow-up

- AI Chat uses the on-device speech path with the saved language and capture mode,
  including the installed Indic packs and Android offline recognition.
- Recognition failures appear in the chat and are read aloud.
- The debug APK built, all 477 unit tests passed, and Android lint passed.
- Installed the debug APK on the iQOO 12 after the prior build rejected two language
  requests and ended the capture without a transcript. Two live turns on the updated
  build returned usable local recognition results in about 2.6 and 4.5 seconds from
  the mic tap. Both reached response playback, but the owner reported wrong or
  missing words. A later Command turn returned an empty result. In Dictation,
  two turns fell back to English (US) after Android reported language unavailable
  and timed out without a partial or final transcript. Selecting English (US)
  directly reached ready in under half a second. One turn detected speech and
  returned Android's no-match error, and another timed out without text.
- After switching back to Command mode, the owner reported that a spoken call
  request appeared as an unrelated sentence. The corresponding capture used
  the local English model. The log records that the result was nonempty and
  contains no speech text or contact details.
- Diagnostic build logged a silence stop after 1,700 ms of captured audio
  with 820 ms above the voice threshold. The owner again observed unrelated text.
- Direct on-device decoding of a synthetic call phrase bypassed microphone capture
  and command routing. The local English model recognized one of four voices
  exactly. Adding 100 ms of leading silence and 220 ms of trailing silence to the
  three failing controls did not make any pass. This reproduces recognition errors
  in the local model and decoder path independently of the recorder. The debug
  and test APKs built, the JVM suite passed, and lint passed.

## 2026-12-04 · T-088 reliability overhaul

- Reproduced the screenshot paths in fixtures. Typed and dictated WhatsApp search now reaches
  WhatsApp, group drafts use its recipient picker, and polite notification requests reach the
  Android notification listener path. Inferred app names require confirmation.
- Added exact phrase corrections in DataStore, read-only time-of-day patterns for notes and
  reminders, and payload-free router failure categories. Ambiguous rule matches ask for
  rephrasing. Local conversation history stays out of the outbound lookup query.
- Android command capture returns the first usable final transcript. Dictation can still stitch
  across pauses. Bluetooth communication routing waits for activation and releases before TTS.
- Built debug and instrumentation APKs with the workspace Android SDK and full JDK 17.
  The JVM XML reports show 464 tests, zero failures, zero skips. Lint completed with zero
  errors. The Android 16 iQOO 12
  instrumentation runner returned `OK (18 tests)`. Both APKs installed in place.
  WhatsApp's installed `ExternalShareContactPicker` opened in a separate dry run.
- Live Gemma regression run reported two failures in four tests. Shopping-list inference and
  the translation fixture passed. Model-only timer revision and reminder follow-up failed.
  Synthetic voice assist did not foreground the app. Android denied shell session invocation
  because it requires `ACCESS_VOICE_INTERACTION_SERVICE`.
- Telugu and Odia on-device speech-pack fixtures returned `OK (2 tests)` in 5.497 s.
  This establishes the reference phrase assertions for those recordings.
- [Audit and target design](RELIABILITY.md) · [Functionality matrix and headset procedure](FUNCTIONALITY_MATRIX.md).
  Live microphone accuracy, Bluetooth headset button behavior and VAD model comparisons remain open.

## Current state
- Latest desktop verification: debug app and instrumented-test APKs built, all 441 JVM
  tests passed with none skipped, and lint finished with zero errors, four warnings and two hints.
  ShareActivity uses the same narrowly scoped AndroidX activity lint exception as MainActivity.
- System assistant invocations now greet Sai before starting microphone capture. Android
  chooses the assistant and the handset controls the power-button assignment. The app's
  Settings screen opens the default-apps picker. On iQOO 12 the power-key long-press
  test opened MyAssistant, and Sai confirmed the greeting was audible. The firmware
  required a declared recognition service before it would bind the assistant.
- T-076 now offers all 26 production skills to on-device Gemma on a rule miss, including
  indirect personal-data questions. The home screen accepts voice or text without canned
  commands. Inferred actions are parsed by the selected skill, previewed where needed, and
  run through its existing permissions and policies. A missing detail can prompt one follow-up.
- The assistant can read the day's local reminder agenda and keep a running shopping
  checklist. Device tests cover Android intent handoffs and undo with an in-memory Room
  database. The free-form supermarket smoke test passed on iQOO 12 with the real Gemma
  model and a synthetic list reader. The router handles the alternate skill field name
  observed on this handset and retains normal argument and policy validation.
- T-080 call selection now prompts for tied exact names or aliases. The caller can select a
  numbered option, and an ambiguous name cancels. Duplicate display names include the last
  four digits in the choices. Contact-matching regressions passed in the full suite.
  Handset verification is pending.
- T-086 now supports follow-up conversation with the installed local Gemma model. T-076 accepts
  more polite timer and reminder phrasing through the validated proposal path.
- T-087 adds direct WhatsApp chat and draft handoffs, a separate notification-reading opt-in,
  and in-chat Wikipedia results and public-page highlights. See the latest handoff for phone checks.
- T-082 is in progress. Speech reliability, approval controls, live transcript, playback
  interruption, and the voice settings are implemented. The owner asked to defer handset testing
  until implementation is complete.
- Debug APK builds on Windows with a full JDK 17 and Android SDK Platform 37.1. The latest run passed
  all 338 JVM unit tests and lint reported 0 errors. Gate L and T-052 passed
  on iQOO 12.
- T-075 implementation is in place for explicit local memory. T-076 timers and reminders passed
  an automated real-Gemma test on iQOO 12. The live voice and scheduling check is pending.
- Owner priority: Gemma-4-E2B-it for local personal workflows. T-070 media controls were started out
  of order at the owner's request. T-072 capture and follow-up comes after T-052.
- Phase: P0–P4 complete; P5 in progress (T-050 provisional; T-052b, T-051, T-053, T-054 done)
- Last completed task: T-054 TextRank (Session 10), then T-057's non-LLM scope (Session 11): private
  search providers + mode toggle. All non-LLM pipeline pieces are now ready for T-055.
- T-057 search provider clients, parsers, and keys are wired. Automatic provider choice and
  per-query approval replace the earlier mode selector. Local synthesis remains with T-055.
- Next foundation task: T-081 action history, undo, per-tool settings, and everyday tools.
  T-055 PrivatePipeline remains on the roadmap.
  [HUMAN] also: create a Programmable Search key
  (key + cx) or a Brave token; capture real search fixtures (resources/web/README.md).
- Known issues: remaining media and memory phone acceptance checks are pending. The two lint warnings are
  the intentionally pinned LiteRT-LM version and the redundant launcher resource API qualifier.
- Open UNVERIFIED items: see the list in the latest handoff entry

> **Earlier Arena build note:** the original implementation ran in the Arena sandbox, which had **no Android
> SDK / Gradle / Maven access**. `./gradlew :app:assembleDebug`, `:app:testDebugUnitTest`, and
> `:app:lintDebug` could NOT be run here. Instead, the pure logic was compiled with a standalone
> **Kotlin 2.4.21** compiler and **55/55** unit/smoke tests passed (see "Measured" below). The voice
> engines, AppContainer, and Secrets were also compile-checked against stubs that mirror the real
> Android API signatures. The Compose UI was hand-reviewed (Compose/AndroidX jars unavailable here).
> The later Windows run passed the Gradle build, unit tests, and lint. Phone acceptance remains pending.

## Verified facts (checked against official sources, 2026-11-28)
- **AGP 9.5.3** is the latest stable (dl.google.com maven-metadata). AGP 9 uses **built-in Kotlin**:
  do NOT apply `org.jetbrains.kotlin.android`. Applying `org.jetbrains.kotlin.plugin.compose`
  (>= 2.2.10) aligns the Kotlin Gradle plugin automatically. Source: developer.android.com/build/migrate-to-built-in-kotlin.
- **AGP 9 new SDK DSL**: `compileSdk { version = release(37) }`, `minSdk { version = release(31) }`,
  `targetSdk { version = release(37) }`. Source: android/gradle-recipes `addCustomBuildConfigFields` (agp-9.0 branch).
- **AGP 9 BuildConfig fields** use the variant API: `androidComponents.onVariants { it.buildConfigFields?.put(name, BuildConfigField(type, value, comment)) }`.
  String values must include escaped quotes. Source: same recipe.
- **Kotlin 2.4.21** (github.com/JetBrains/kotlin releases), **KSP 2.3.14** (KSP2; AGP 9 needs >= 2.3.6),
  **coroutines 1.11.0**, **Compose BOM 2026.11.01** (compose 1.13.0 / material3 1.5.0),
  **Room 2.8.5**, **core-ktx 1.19.1**, **lifecycle 2.11.1**, **activity 1.13.0**, **datastore 1.3.0**,
  **browser 1.10.0**, **work 2.12.0**, **OkHttp 5.5.1**, **Jsoup 1.24.1**, **Readability4J 1.0.8**, **JUnit 4.13.2**.
- **Gradle 9.6.0** wrapper (AGP 9.5 minimum/default). Latest Gradle is 9.9.3 if the owner wants to bump.
- **compileSdk/targetSdk 37** (Android 17, stable since 2026-06-16). minSdk 31.
- **SpeechRecognizer.createOnDeviceSpeechRecognizer / isOnDeviceRecognitionAvailable are API 31, NOT 33**
  (the kit assumed 33). With minSdk 31 no SDK_INT guard is needed — only the availability check.
  Source: developer.android.com/reference/android/speech/SpeechRecognizer.
- **TextToSpeech.setLanguage(Locale) returns Int**, so Kotlin has NO synthetic `language` property —
  call `setLanguage(...)` explicitly. `speak(CharSequence, Int, Bundle?, String)` is API 21.
  Source: developer.android.com/reference/android/speech/tts/TextToSpeech.

## Handoff entry format (append after every task)
### YYYY-MM-DD: T-0XX <title>
- Done: <what works, one or two lines>
- Files: <paths>
- Manual test result on phone: <pass/fail + notes>
- Measured: <latency / tokens/sec / RAM if relevant>
- Decisions made: <short>
- UNVERIFIED / owner must check: <list>
- Next: T-0YY

### 2026-12-04: T-085a Harness²-style local refinement

- Nova uses the task-level pattern from Google Research's Harness² in its Kotlin tool fallback.
  Gemma proposes an action, Nova validates it, and a rejected proposal gets one revision with
  format or validation feedback. A failed probe runs no app or phone action.
- The existing LiteRT-LM engine runs both generations. A valid first proposal or a decision to
  decline ends the loop. Existing confirmation and per-tool settings still apply to revised proposals.
- The app implements per-request refinement in Kotlin. Google's upstream Python package is
  a desktop research framework. Nova discards the revision instructions after the turn.
- Phone check with the existing model installed and Offline selected: “Give me five minutes to
  stretch.” A synthetic instrumentation test can force a rejected first proposal and verify that
  real Gemma produces the five-minute timer accepted by the validator.
- The debug APK built. All seven `ToolGoldenTest` tests passed, including the 20-command
  fixture. The full suite ran 457 tests with the same three existing `OfflineAnswerTest`
  failures. Android lint reported zero errors, five warnings, and three hints.
- Installed the app and instrumentation APKs on iQOO 12. The real-model revision test
  completed in about 5.3 seconds on its second run. Gemma revised the synthetic one-hour
  proposal to the requested five minutes. Only the five-minute proposal reached the
  recording test handler, which creates no real timer.

### 2026-12-04: T-025a missed 10:30 reminder and chat routing

- The iQOO database contained the 10:30 AM reminder time with only `to` as its task and
  its delivery flag unset. The original alarm delivery failure could not be reconstructed.
- Nova asks for a task before saving a time-only reminder. On reboot, APK replacement, or
  exact-alarm permission grant, it rearms valid pending reminders and skips incomplete rows.
- Reminder history and alarm follow-up questions read saved reminders without scheduling
  anything. Calendar agenda questions read Android's Calendar Provider after permission.
- Installed the debug APK. On-phone checks verified the history question, the missing-task
  status on the old entry, the task prompt for a new time-only reminder, and Calendar routing.
  A test reminder delivered, accepted a new time, delivered again, and closed in the foreground.
- The APK built. Android lint reported zero errors, five warnings, and three hints.
  The full JVM suite ran 454 tests, with three existing failures in `OfflineAnswerTest`.

### 2026-12-04: T-025a and T-080 reminder and contact follow-up

- Reminder commands accept “set a reminder for” and spoken durations, and ask for missing times.
  A due reminder is claimed once from Room, is read aloud, and offers a brief reply turn.
  Postpone updates the same occurrence; Close stops it. Android can fall back to the notification's
  Speak reply action if the device restricts the background microphone.
- Contacts are grouped by saved name and canonical phone number before choices are shown.
  Nova presents distinct options and confirms before dialing. On-device Gemma can reorder
  fuzzy call suggestions using saved names with numbered indices. Deterministic matching is
  used when the model is unavailable or returns an invalid ranking.
- Installed the debug APK on iQOO 12. A typed natural-language test delivered its reminder
  while Nova was visible, the Postpone flow scheduled the same occurrence again, and Close
  dismissed it. With the screen asleep, Android started Nova's foreground service with
  both playback and microphone types enabled. Live spoken reply recognition and audible
  playback with the screen locked remain handset checks.
- The build succeeded. The full JVM suite ran 450 tests with the same three pre-existing
  `OfflineAnswerTest` failures. All 28 focused reminder-parser and contact-matching tests passed.

### 2026-12-04: App handoffs, calendar, and Indian-language recognition

- Media and navigation parse “open [app] and play [song]” and “open [app] and navigate
  to [destination]” as single handoffs. OpenTune requires an intent with a URI and can
  also advertise play-from-search through its media session. The client does not infer
  successful playback from Android accepting a request.
- Natural calendar requests ask for missing details and confirm the time, duration, and
  target calendar before writing an event to the Android Calendar Provider. They use a
  one-hour default duration and can accept phrases such as “for 30 minutes.” Confirmed
  calendar writes request Android read and write permissions only when needed.
- AI Chat and Interpreter share the same offline recognizer routing. Telugu and Odia
  use the existing Nova packs when installed. Voice settings also offer Hindi and
  English (India), using the handset’s Android offline languages where available.
  Reminder replies use goal-specific speech hints and a bounded retry after a miss.
- Research candidates for accent and mixed-language benchmarking include Whisper,
  Bodhan AI’s Indic-Transcribe, and the AI4Bharat Svarah evaluation set. IndicTrans2 is
  a translation option after transcription. No additional weights were installed.
- Installed the debug APK on iQOO 12. The combined Maps command opened Google Maps,
  and the requested OpenTune song reached its media session. OpenTune reported STOPPED
  on this title. The calendar smoke check stopped before writing to a real account.
  The full JVM suite ran 452 tests with three pre-existing `OfflineAnswerTest` failures.

### 2026-12-04: T-070, T-071, T-079, T-082 and T-032a follow-up

- Assistant speech uses offline recognition and can retry with an installed variant of the same
  language. Ordinary commands stitch finalized segments across a brief pause. A timeout discards
  unfinished speech. Interpreter mode returns a single final transcript. Voice settings show the
  requested locale, and a failed contact lookup repeats the name the assistant heard.
- Added a storage breakdown in Model, with Android totals, private and external model files,
  recognition and playback packs, runtime and code caches, and other app data. Files are measured
  on demand. The optional `-Parm64Only=true` build flag packages ARM64 libraries for the iQOO 12.
  The final ARM64 APK was 94,003,668 bytes, down from 201,413,449 bytes for the earlier universal APK.
  ZIP inspection confirmed ARM64 native libraries and no bundled model files.
  Verified the cached playback pack checksums and found seven copies of the same 54.15 MB
  vocoder. The debug installer shares that file when reinstalling the packs together, which can
  recover approximately 325 MB. The cached Odia and Telugu recognition graphs are about 138 MB
  each. The standard Gemma download is 2.59 GB according to its publisher.
- Explicit SMS commands confirm recipient and message before using the default SMS SIM. Carrier
  submission requires Android's SMS permission. New WhatsApp messages open in the compose field.
  An active WhatsApp notification with a Reply action supports a confirmed reply from Nova.
- Android's voice interaction session now requests an assistant activity directly. Settings point
  to the MyAssistant Quick Settings tile or widget so the phone's power button can show Power menu.
  Generic requests such as “Could you play some music?” can resume a player or ask a compatible
  app to select music. The everyday-command reference covers language and command examples,
  prerequisites, and the handset checks.
- Measured on iQOO 12 over USB. The private active Gemma and `.previous` backup were 2.588 GB
  each. The external 2.588 GB copy matched `.previous` byte for byte. Before cleanup, the app
  cache occupied about 1.83 GB, including about 802 MB of CPU and GPU benchmark caches.
  Recognition packs used 276 MB and the seven playback packs used 638 MB. The universal APK
  was 201 MB. The private measurements account for approximately 8.13 GB before cleanup.
- Installed the smaller APK and removed the redundant private backup and benchmark caches
  after verifying the active model and the external backup. Verified the storage screen on
  the handset and measured the requested speech locale as `en-US`. All seven playback packs
  now use one verified shared vocoder. The packs fell from 638 MB to 313 MB, and both handset
  playback tests passed, exercising all seven voices. The English and Odia round-trip and
  English-to-Bengali text translation assertions also passed on the final build. The app's
  storage screen reported 4.31 GB.
- Restored long-press Power to the Android power menu and added the MyAssistant Quick Settings
  tile on iQOO 12. Android policy confirmed both the restored power menu and the retained
  digital-assistant role. An injected voice-assist key and the owner's physical headset button
  did not launch Nova. Android accepted the app's explicit voice-command activity intent.
  The new tile was registered in Quick Settings; the tile's tap and voice capture are
  still unverified.
- The final debug build succeeded. The JVM suite ran 448 tests with three pre-existing
  `OfflineAnswerTest` failures. All 32 focused tests passed. Android lint reported zero
  errors, five warnings, and three hints on the build before the final retry wording update.
  One warning is expected for the optional ARM64 build, which excludes ChromeOS x86 libraries.
- UNVERIFIED on phone: live recognizer and Interpreter quality, physical headset dispatch and
  microphone route, SMS delivery, and actual music playback. “Hey Nova” background activation
  remains open under T-078.

### 2026-12-03: T-079 Odia offline microphone

- Added the AI4Bharat Odia recognition model to the existing on-device speech path and installed
  the updated debug APK and Odia pack on the iQOO 12. The Interpreter now opens the local Odia
  microphone when the pack is present. With no active network, Speak Odia entered Listening,
  the local model recognized reference words from a Common Voice Odia recording, and playback
  completed. Gemma passed the Odia-to-English and English-to-Odia assertions. The separate
  Bengali script assertion passed in the translation-only run and failed in the combined run.
- Build succeeded. Lint found zero errors, four warnings and two hints. The full JVM suite ran
  446 tests with nine existing failures. The speech-decoding regression test passed.
- Manual check: with airplane mode on and Wi-Fi off, select Odia and English in Interpreter and
  take turns tapping the two microphones. Verify that each translation appears and plays aloud.

### 2026-12-03: T-079 Telugu offline microphone

- Android on the iQOO 12 reported no downloadable Telugu recognition pack. Interpreter now
  supports an app-private AI4Bharat Telugu model that runs through the existing ONNX Runtime.
  The installer verifies and stages the 138 MB pack outside the APK and repository. Recordings are
  held in memory for a single turn and the microphone is released before decoding.
- Installed the debug APK and pack on the iQOO 12. The phone test transcribed Google FLEURS
  `te_in` validation row 19 through the app's model and checked two reference phrases. The Telugu
  button entered Listening with no active network. Debug and phone-test APKs built. The new CTC
  unit test passed, and the full JVM run counted 446 tests with the same nine pre-existing failures.
- Manual check: in airplane mode with Wi-Fi off, open Interpreter, select Telugu and English,
  tap Speak Telugu, and say “రైల్వే స్టేషన్ ఎక్కడ ఉంది?” Check the Telugu transcript and English translation.

### 2026-12-03: T-079 English offline microphone recovery

- The iQOO 12 reported installed recognition packs for `en-US` and `hi-IN`. An Interpreter request
  for `en-IN` displayed the unavailable message. The Interpreter now retries with an installed variant
  of the same language if Android rejects the requested locale. The retry uses the on-device recognizer.
- Rebuilt and installed the app. With no active network, tapping Speak English displayed Listening
  on the handset. The owner then confirmed that the microphone worked.
- The JVM suite ran 445 tests with the same nine pre-existing failures. Both locale-selection tests passed.

### 2026-12-03: T-079 Standalone offline playback

- Added local ONNX playback for Odia, Bengali, Hindi, Telugu, Tamil, Kannada, and Indian English
  using Indic Tiny TTS. The voice installer pins publisher revisions, verifies model checksums, and
  stages the packs in MyAssistant's private storage. Model weights are kept out of the repository.
- Installed the debug build and all seven packs on the iQOO 12. Android reported no active network
  during the playback checks, and all seven voices synthesized and played their test phrase
  before and after removing Hear2Read. The JVM suite ran 443 tests with the same nine pre-existing
  speech-session and offline-answer failures. The new waveform reconstruction test passed.
  Lint reported zero errors, four warnings, and two hints.
- Manual check: open Interpreter, select English and Odia, and type “The ticket to Puri costs
  250 rupees.” Verify that the Odia text appears and is read aloud.
- The standalone packs provide playback. Language recognition still uses Android's available
  offline microphone packs. Keep T-079 in progress pending the live five-turn conversation check.

### 2026-12-03: T-079 Odia and Bengali Interpreter

- Added Odia and Bengali to the language picker. Interpreter text uses the installed Gemma model.
  Capture uses Android's on-device recognizer for the selected language, and playback selects
  an installed offline voice for the translation language. Missing speech support leaves the
  keyboard and on-screen translation available.
- The iQOO 12 translated a Puri ticket-price example in both directions between English and Odia,
  and produced Bengali script for a station question. The Android recognizer did not offer offline
  Odia, Bengali, or Telugu capture. It reported English capture installed. The Hindi pack
  download timed out in the requesting app, then Android reported it installed on the next check.
  The phone had offline English, Hindi, and Telugu playback voices, with none installed for Odia
  or Bengali. Malayalam did not pass the handset check and was left out of the picker.
- Built and installed the app and matching test APK. Both handset checks passed on the final
  build. The English–Odia round trip and Bengali text check also passed while Android reported no
  active network. The Interpreter screen displayed the Odia translation with the price preserved.
  The JVM suite ran 442 tests with the same nine speech-session and offline-answer failures as
  before this update.
- Manual check: in airplane mode choose English and Odia, then type “The ticket to Puri costs
  250 rupees.” Verify the Odia text preserves Puri and the price.
- UNVERIFIED: live on-device speech and audible playback for the supported languages. Keep T-079
  in progress pending the five-turn conversation check.

### 2026-12-02: Full Updates package handset verification

- All 26 files in `artifacts/drive-upload/MyAssistant_Full_Updates.zip` already matched the
  working tree. Built the debug APK and installed it on the iQOO 12 over USB.
- Phone checks passed for an initial offline Gemma answer, starting a new chat and reopening the
  saved chat from History, typed calculation, and opening the Interpreter type dialog.
  Gemma did not recall the synthetic name in two follow-ups after reopening the chat. The
  first follow-up repeated the initial one-word answer.
- Updated tests for the new callback signatures, six-turn limit, Auto lookup default, and
  contact matching scores. Focused verification ran 80 tests with 74 passing and six failures
  in speech and translation assertions. The speech timeout test returned an unfinished
  transcript where it expected a timeout. The full suite remains blocked by the four
  existing Android and Room test compilation errors.
- Next: restore timeout behavior and retest context recall and actual translation on the phone.

### 2026-12-01: T-086 and T-076 on-device conversation

- Done: ordinary questions, brainstorming, and writing can build on up to three recent local
  exchanges. “Clear conversation context” clears the chat and intent histories. Polite timer
  and reminder requests use the existing Gemma tool and Android validation path.
- Files: `AppContainer.kt`, `skills/OfflineAnswer.kt`, `skills/LocalIntentFallback.kt`,
  `ui/AssistantScreen.kt`, and the matching unit tests. Updated README, TASKS, and ARCHITECTURE.
- Fixed two build blockers from the merge. `AndroidSttEngine.kt` now passes the partial-transcript
  callback by name. `AssistantViewModel.kt` keeps tool-policy settings internal to the app module.
- Decisions made: keep recent exchanges in RAM and carry only the current request into web lookup
  approval. Keep action proposals independent of conversational replies. Phrases such as
  “Give me an analogy” go directly to conversation when there is no timer or duration.
- Measured: debug APK built and all 18 focused conversation, intent, and golden-fixture tests
  passed. The focused run temporarily excluded four existing test files that fail compilation
  (`ClipboardSummarizeSkillTest`, `NavigationSkillTest`, `UndoSkillTest`, and `WhatsAppNumberTest`).
  Lint reported an existing `Instantiatable` error for `ShareActivity` in the manifest.
- Phone test passed on iQOO 12. Installed the debug APK over USB, entered a synthetic fact through
  the Assistant screen, and Gemma recalled it in a second typed turn. The reset command worked in
  the same screen. The microphone and actual Android timer and reminder actions are pending.
- Next: test voice follow-ups and time the first answer and subsequent replies on the phone.

### 2026-11-28: Wave 4 — Agent G (T-083/T-084/T-062) profile/memory, Gate L, release polish

- Goal: Wave 4 / Agent G of `master_prompt_pending_tasks.md`, the final solo wave, stacked on Wave 3 (`3364db2`).
- **T-083 (memory manager):** `PersonalMemoryStore` gains `all()` (file order), `replaceAt(index,text)`,
  `deleteAt(index)` — all atomic temp-file moves, index-stable, newline-sanitized. New `ui/MemoryScreen.kt`
  (view/add/edit/individual delete/confirmed clear-all), opened from Settings → "Manage saved memory";
  ViewModel exposes `memoryEntries`/`memoryMessage` + add/edit/delete/clear/refresh. `personalMemoryStore`
  made public in AppContainer. Encrypted-at-rest evaluation in `docs/STORAGE_SECURITY.md`:
  EncryptedSharedPreferences deprecated → Keystore AES-GCM (file) or DataStore + Tink (structured);
  no migration ships in v1 (app-private + allowBackup=false already). 7 unit tests.
- **T-084 (Gate L + smart-home gate):** debug-only `llm/MultimodalGate.kt` probes image input via the
  verified LiteRT-LM multimodal API (`Content.ImageFile` + `Contents.of`, `visionBackend`), builds a valid
  test PNG with Android-safe Deflater+CRC32, classifies into `GateLOutcome`; pure `llm/GateL.kt` maps
  outcome→verdict (only ACCEPTED enables vision). Model-tab "Run Gate L" button (debug only).
  `data/SmartHomeGate.kt` validates a Home Assistant URL + long-lived token (local-host classification,
  rejects non-local plain HTTP / short tokens), no AccessibilityService. Feasibility + verified HA REST API
  in `docs/GATE_L_MULTIMODAL.md`. 11 unit tests. No vision or smart-home feature ships.
- **T-062 (release polish):** README refreshed (Waves 1-3 features, keys incl. SEARCH_ENGINE_ID/BRAVE_API_KEY,
  adb-push model, build/test/lint, privacy incl. RAM-only interpreter + memory manager). NOTICE audited to
  map 100% of `libs.versions.toml` with a coverage checklist; added test-only androidx.test/ext+runner,
  org.json (Public Domain), coroutines-test; build-time AGP/Kotlin/Room-compiler; side-loaded Gemma model
  (Gemma Terms of Use, not redistributed). Fonts OFL already bundled.
- Measured: **384/384 harness tests pass, run twice** (48 classes, 131 compiled files; +18 vs Wave 3).
  Core boundary clean. Harness stubs extended (BuildConfig, LiteRT-LM Content/Contents/visionBackend/
  sendMessage) and recompiled.
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest / assembleDebug / lintDebug (no Android SDK
  here); MemoryScreen/AssistantScreen/AssistantViewModel/AppContainer/MultimodalGate not harness-compiled
  (Compose/Android-bound) — inspection-only. On phone: memory add/edit/delete/clear persists across restart;
  Gate L image-input result on the E2B bundle (record in docs/benchmarks.md); NOTICE vs actual dependency
  tree. Encrypted storage + smart-home integration are owner-approved future slices, not enabled.
- Next: owner phone acceptance + benchmarks sweep; v2 candidates only after sign-off (vision via Gate L,
  calendar, encrypted storage, smart-home, wake-word spike).

### 2026-11-28: Wave 3 — Agents D (be7aa0d), E (eac4b57), F (0cfe45d)

- Goal: Wave 3 of `master_prompt_pending_tasks.md`, stacked on Agent C (`91f8474`). D ∥ E ∥ F.
- **Agent D (T-072/073/077):** `CaptureSkill` (multi-clause note+reminder; deterministic Kotlin split
  first, Gemma JSON accepted only if verbatim + locally re-parsed, one A.M./P.M. question,
  preview+Confirm gate), `PersonalSearchSkill` (local Room keyword recall top-5 with source+date,
  Gemma answer over ≤1500-char excerpts, deterministic fallback), `WriteAssistSkill` (rewrite/draft/
  cleanup-last-note; cleanup saves a NEW note after Confirm, drafts never sent). SkillRouter isCapture
  bypass; ToolPolicyStore +3 rows (31). BriefingSkill left unchanged — existing weather approval gate
  covers the briefing acceptance. 24 unit tests.
- **Agent E (T-079):** `LocalTranslator` (translation-only prompt preserving names/prices/dates/negation,
  sanitizes labels/fences/quotes, 25s timeout, ModelMissing before engine load), `InterpreterSession`
  (strict capture→translate→speak serialization; mic never listens while speaking; Stop cancels
  STT/LLM/TTS; Retry; Type-instead; missing-offline-voice banner still shows the translation; RAM-only
  turns discarded on Clear/dispose), Interpreter screen (two 96dp speaker buttons, pair selector,
  transcript, banners) + top-bar entry; `AndroidSttEngine.listenIn(locale)` / `AndroidTtsEngine.speakIn`.
  SpeechPreferences deliberately unchanged (InterpreterLanguage carries en-IN/te-IN tags). 16 unit tests.
- **Agent F (T-074/071/078):** `PlacesStore` (DataStore) + pure `PlacesCodec` (home/work/custom labels,
  casing preserved); NavigationSkill resolves saved labels ("take me home"), guides save when missing;
  commute routine with per-step keyPoints (navigation to work + preferred music + ETA draft offer);
  ETA draft only prepared after the user names a contact, never auto-sent; `SettingsStore.preferredMusicApp`
  + Settings field, MediaSkill uses it when no player named; shared `TimeFormat`. Feasibility doc
  `docs/CAR_AND_HANDSFREE.md`: steering-wheel/Bluetooth VOICE_COMMAND routing, ROLE_ASSISTANT
  (VoiceInteractionService) feasibility, Android 14-16 microphone FGS rules, battery estimate,
  sherpa-onnx (Apache-2.0, 5.4 MB int8) vs openWakeWord (code Apache-2.0, models CC BY-NC-SA —
  non-commercial blocker) comparison. Wake word stays opt-in OFF; no native binary added. 17 unit tests.
- Measured: **366/366 harness tests pass, run twice** (45 classes, 125 compiled files). Core boundary
  clean (no outward imports). Commits: D `be7aa0d`, E `eac4b57`, F `0cfe45d` (+ this docs commit).
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest / assembleDebug / lintDebug (no Android
  SDK here); AppContainer/WebSkill/MainActivity/ShareActivity/PrivatePageFetcher/ReadabilityExtractor/
  InterpreterScreen/InterpreterViewModel not harness-compiled (okhttp/Compose deps); Agent E voice-engine
  + AppContainer edits inspection-only. On phone: five-turn offline interpreter (names/prices/dates/
  negation, Stop/Retry/Clear), capture preview+confirm, personal recall, commute partial-failure
  reporting, ETA draft review, preferred music launch, car steering-wheel routing. Room 2.json hash
  still UNVERIFIED vs KSP (no schema change in Wave 3). Private-search key choice [HUMAN] still open.
- Next: owner phone acceptance + benchmarks; then v2 candidates (vision Gate L, calendar, wake-word spike
  only after owner sign-off).

### 2026-11-28: Agent B (Wave 2) — T-081 Room v2 action log, transactional undo, persisted tool policies

- Goal: Wave 2 / Agent B of `master_prompt_pending_tasks.md`, stacked on Agent A (`733302a`).
- Done: `AppDatabase` v2 with explicit `MIGRATION_1_2` (no destructive fallback) adding
  `action_log(id, opType, timestampMs, outcome, targetTable, targetRowId, undone)` — strictly
  PII-free (op/outcome/table names + row ids only) — and `tool_policies(toolName, policy)`.
  Note/reminder creation runs in `database.withTransaction`, logging the stable `targetRowId`;
  reminder scheduling failure rolls the row back. `UndoSkill` ("undo", "undo that",
  "undo (my) last action") deletes the latest non-undone assistant-owned note/reminder by row id,
  cancels the reminder's AlarmManager PendingIntent, and marks the log row undone.
  `ToolPolicyStore` persists AUTO_RUN/ASK_FIRST/DISABLED overrides with an immutable safety floor
  (`call`, `send_sms_draft`, `create_calendar_event`, `whatsapp`, `whatsapp_reply`, `clear_list`,
  `clear_memory` — AUTO_RUN clamps to ASK_FIRST). Every skill is wrapped in `PolicyEnforcedSkill`;
  `LocalToolRegistry`/`LocalIntentFallback`/`CalculatorSkill` consult the same store. History and
  Tool Policies UI sections now read real Room DAOs (Flow-backed), with Auto disabled on
  safety-floor rows. `UnitConvertSkill` answers 16 tested phrases offline
  ("Convert 10 km to miles" → "10 kilometers is 6.21 miles.").
- Files: `data/{ActionLogEntity,ToolPolicyEntity,AppDatabase}.kt`,
  `skills/{ToolPolicyStore,PolicyEnforcedSkill,UndoSkill,NotesSkill,ReminderSkill,LocalToolRegistry,LocalIntentFallback,CalculatorSkill}.kt`,
  `AppContainer.kt`, `ui/{AssistantViewModel,AssistantScreen}.kt`,
  `app/schemas/com.example.myassistant.data.AppDatabase/2.json`,
  `app/src/androidTest/.../data/MigrationTest.kt` (raw-SQL v1→v2; no room-testing dependency),
  tests `data/ActionLogSchemaTest.kt`, `skills/{ToolPolicyStoreTest,UndoSkillTest,UnitConvertSkillTest}.kt`.
- Gradle/manifest/schema: Room schema v1→v2 (additive CREATE TABLEs only; notes/list_items/reminders
  untouched); no new dependencies; no manifest change.
- Measured: harness **295/295 JVM tests pass, twice** (35 classes) at commit `c8c3f36`.
  v2 schema identityHash computed with the exact Room algorithm (recovered from androidx room3
  sources; v1 hash reproduced bit-for-bit as a cross-check): `9a4b1c5b1b2294751a8f2834a45235e3`.
- Decisions: instrumented migration test uses `openOrCreateDatabase` + `PRAGMA user_version = 1`
  + v1 identity-hash insert instead of adding `androidx.room:room-testing` (owner approval rule).
- UNVERIFIED / owner must check: Gradle build/unit/lint; KSP's own `2.json` hash vs the computed
  one; on-phone v1→v2 migration preserving data; "Note buy coffee" → "Undo my last action" →
  "Read my notes"; reminder undo cancelling a live alarm; policy chips persisting across restart.
- Next: Agent C (T-055/056/057), then Wave 3 (D ∥ E  F).

### 2026-11-28: Agent C (Wave 2) — T-055/056/057 PrivatePipeline, Share target, clipboard summarize

- Goal: Wave 2 / Agent C of `master_prompt_pending_tasks.md`, stacked on Agent B (`c8c3f36`).
- Done: `web/PrivatePipeline.kt` — `summarizeUrl(url, onStreamTts)`, `summarizeText`,
  `answer(query)` / `answer(query, hits)`. `preload()` fires immediately on intent match (before
  fetch); a 3,000 ms watchdog speaks "Working on it." via TtsEngine and is cancelled on first
  token/error/completion; fetch has an 8 s timeout (`PrivatePageFetcher`: Proxy.NO_PROXY +
  public-DNS filter, no redirects, ReadabilityExtractor); TextRank ranks sentences within
  `maxPromptTokens` (default 800, ~4 chars/token estimate) in original order; PROMPTS §2 prompt →
  `ModelManager.llm.generateStream` → `speakStream` + `SummaryStreamParser`; returns
  `AssistantResponse(spoken="", display=summary, keyPoints, sources)`. Empty summary → one format
  retry → speak/display top-2 TextRank sentences; engine exceptions take the same fallback;
  missing model → install hint (direct summarize) or snippet cards (web answer). Zero
  GeminiGroundedSearch references (structural: the pipeline only receives the private search
  chain + page fetcher). `WebSkill` gains `privateSynthesis`: after the user approves a private
  provider query, hits + installed model → local synthesis with sources; otherwise the existing
  snippet cards; Wikipedia/Gemini paths untouched. `ui/ShareActivity.kt` + manifest
  `ACTION_SEND`/`text/plain` filter summarizes shared URLs/text with streaming speech and a
  scrollable result card. `ClipboardSummarizeSkill` ("summarize (the) clipboard" /
  "summarize what I copied", both spellings) reads ClipboardManager only while MainActivity has
  window focus (`onWindowFocusChanged`/`onPause` → `AppContainer.setClipboardFocused`), rejects
  indirect utterances, and handles an empty clipboard.
- Files: `web/{PrivatePipeline,PrivatePageFetcher,Article}.kt` (Article moved out of
  `ReadabilityExtractor.kt`), `skills/{ClipboardSummarizeSkill,WebSkill}.kt`, `ui/ShareActivity.kt`,
  `ui/MainActivity.kt`, `AppContainer.kt`, `AndroidManifest.xml`,
  tests `web/PrivatePipelineTest.kt` (8) + `skills/ClipboardSummarizeSkillTest.kt` (6).
- Gradle/manifest/schema: one new exported `<activity>` with the SEND filter; no new dependencies;
  no Room change; no SpeechSession/WhatsAppSkill change.
- Measured: harness **309/309 JVM tests pass, twice** (37 classes, 107 files). New FakeLlmEngine
  tests cover preload-before-fetch ordering, watchdog fires at 3 s on a slow fetch and stays
  silent on a fast first token, retry-then-success, retry-then-TextRank fallback, engine-throw
  fallback, model-missing paths, and single-search synthesis (no second provider call).
- Decisions: retry uses a stricter format reminder (LlmEngine has no temperature knob);
  `privateSynthesis` runs inside WebSkill's existing approval block so consent still gates the
  network; clipboard reads are foreground-focus-gated per Android 12+ restrictions.
- UNVERIFIED / owner must check: Gradle build/unit/lint (ShareActivity/AppContainer/MainActivity
  are Compose/okhttp-bound, outside the JVM harness); Share Sheet from Chrome on the iQOO 12 —
  first spoken sentence before generation completes (<20 s target); clipboard summarize with
  focus/empty cases; private-provider synthesis with a real key; watchdog audibility vs TTS queue.
- Next: Wave 3 — Agent D (T-072/073/077) ∥ Agent E (T-079) ∥ Agent F (T-074/071/078).

### 2026-11-28: Agent A — voice/WhatsApp reliability + architecture hygiene (Arena sandbox)

- Goal: finish Wave 1 / Agent A of `master_prompt_pending_tasks.md` on top of `origin/main`
  (`073b607`). Synced the branch to main first (`git reset --hard origin/main`); the earlier
  uncommitted review-handoff note was discarded by that sync.
- Done (hygiene): removed the `core → nlu` boundary violation. `core/SkillRouter.kt` no longer
  imports `nlu.WhatsAppParser`; it takes an injected `isCombinedSearch: (String) -> Boolean`
  (default `{ false }`), wired in `AppContainer.kt` as `WhatsAppParser::isCombinedSearch`.
  Merged the duplicate `NotificationListenerService`: deleted `service/MediaAccessService.kt`,
  repointed `skills/MediaSkill.kt` to `NotificationAccessService`, and removed the second manifest
  `<service>` block. Android Settings now shows a single Notification Access entry.
- Done (WhatsApp reliability): added `localNumberToE164(raw, countryIso)` fallback used when
  `PhoneNumberUtils.formatNumberToE164` returns null — handles a leading `+`, the `00` prefix, a
  single trunk `0`, spaces/dashes/parentheses, and a 40-country calling-code map (e.g. `+91` for a
  bare 10-digit Indian number). `openWhatsApp` now tries `whatsapp://send?phone=…&text=…`, then
  `https://api.whatsapp.com/send?…`, then `https://wa.me/…`, each across `com.whatsapp` and
  `com.whatsapp.w4b`, returning on the first that launches. `<queries>` already declared both
  packages upstream.
- Verified, not rewritten (already shipped via T-087x): speech silence constants (3500/2500 ms),
  inter-segment joining wait (3000 ms), 60 s normal-turn cap, `SttEngine.finishListening()` →
  `SpeechSession.finishNow()` → Send button, and the TTS `setLanguage` offline-voice fallback.
  Note: upstream `SpeechSessionTest` deliberately treats a partial-only outer timeout as
  `TIMEOUT` (no auto-submit of unfinished speech); the captured transcript is submitted via the
  explicit Send/`finishNow()` control instead. Kept that merged behavior to preserve those tests.
- Files: `core/SkillRouter.kt`, `AppContainer.kt`, `service/MediaAccessService.kt` (deleted),
  `service/NotificationAccessService.kt`, `skills/MediaSkill.kt`, `skills/WhatsAppSkill.kt`,
  `AndroidManifest.xml`, `skills/PersonalCommandsTest.kt`, and new `skills/WhatsAppNumberTest.kt`.
- Gradle/manifest/schema: no new dependencies; no Room schema change (`AppDatabase` stays v1);
  manifest lost one duplicate listener `<service>` (no permission changes).
- Measured: standalone Kotlin 2.4.21 harness — **287/287 JVM tests pass, twice** (31 classes),
  including the new `WhatsAppNumberTest` (E.164 fallback + launch-chain order/failure) and the
  existing `SpeechSessionTest`, `OrchestratorTest`, `PersonalCommandsTest`, `WhatsAppReplyTest`.
  `core` boundary grep clean; exactly one `NotificationListenerService` in the manifest.
- Decisions: respected the owner's merged speech-timeout semantics rather than the older plan
  prose; scoped strictly to Agent A owned files (no Room, no PrivatePipeline, no new tabs).
- UNVERIFIED / owner must check: real `:app:assembleDebug` / `:app:testDebugUnitTest` /
  `:app:lintDebug` (no Android SDK/Gradle in this sandbox); 2.5 s mid-sentence pause without
  cut-off; tap Send mid-dictation; a WhatsApp draft to an Indian 10-digit contact via each launch
  scheme on FuntouchOS; single Notification Access grant covering media + notification reading.
- Next: Wave 2 — Agent B (`T-081` Room v2 + undo + policies) ∥ Agent C (`T-055/056/057`
  PrivatePipeline + Share + clipboard).

### 2026-12-01: T-087b Voice, WhatsApp, and features patch review

- Integrated the local `myassistant-voice-whatsapp-and-features.patch`. Speech stitches through a
  longer pause and has an explicit Use transcript control. Timeout drops incomplete speech and
  the TTS language fallback verifies an installed offline voice before speaking.
- WhatsApp accepts more natural phrases and asks which contact number to use. It validates the
  international number with Android and uses the documented app-specific chat handoff.
- Daily briefing reads local data. Requesting weather uses the same city disclosure and approval
  as the weather skill. Focus and bedtime routines use the existing timer and device parsers and
  show the outcome of each step. Unit conversions run locally and reject ambiguous decimal input.
- Files: `SpeechSession.kt`, the speech engines, `WhatsAppSkill.kt`, `WhatsAppParser.kt`,
  `BriefingSkill.kt`, `RoutineSkill.kt`, `UnitConvertSkill.kt`, `WeatherSkill.kt`, and the app wiring.
- Debug APK built, all 338 JVM tests passed, and lint reported 0 errors. After the iQOO 12
  reconnected, the updated APK installed and passed chat checks for conversion, local briefing,
  invalid focus duration, and review and cancellation of a synthetic WhatsApp draft.
- UNVERIFIED: spoken microphone capture and Use transcript on the handset, and live WhatsApp delivery.

### 2026-12-01: T-087a WhatsApp reply confirmation and accelerator verification

- WhatsApp replies use the existing notification-reading opt-in and Android's direct reply
  action. A named, one-to-one conversation must have an active notification with a supported Reply
  action. `Yes` submits the reviewed text only after checking that the same notification is still
  available. The new-message path uses WhatsApp's draft link and requires Send in WhatsApp.
- Files: `skills/WhatsAppReplySkill.kt`, `service/NotificationAccessService.kt`, `AppContainer.kt`,
  `WhatsAppReplyTest.kt`, and `BackendBenchmarkTest.kt`. The debug manifest declares optional
  GPU driver libraries. There are no new Gradle dependencies.
- The debug APK was installed on I2220. All 332 JVM tests passed, including reply approval,
  rejection of external approval, and cancellation when the notification changes.
  On the phone, the command declined to send for a synthetic contact with no matching notification.
- The app and benchmark APKs built and lint reported 0 errors. Both CPU and Adreno completed
  the same three-run benchmark. Median first-token times were 4.08 s and 0.51 s. Median decode
  rates were 18.8 and 32.4 tokens/s. The first GPU run took 43.86 s to begin after engine load.
  A fresh process with the GPU cache produced a fast first turn, then its second turn hit the
  90-second limit. The regular app still uses CPU pending reliable GPU recovery.
- Qualcomm's sample documents newer pretrained Gemma 4 E2B targets. A published community build
  targets SM8650 and a separate SM8650 deployment was reported. See `docs/benchmarks.md` for sources.
- UNVERIFIED: live WhatsApp delivery on the owner's account and NPU execution on this iQOO.

### 2026-12-01: T-087 Personal commands and in-chat web reading

- Done: direct WhatsApp chat lookup by saved contact or phone number, exact-text draft review,
  and a handoff to WhatsApp for sending. App launch prefers an exact launcher label and reports
  ambiguous partial matches. Notification previews are requested on demand from a separately
  authorized listener. The user can filter by app and choose to read or show them.
- Done: Wikipedia works without a search API key. The article reader uses OkHttp, Readability4J,
  and TextRank to produce highlights from one approved public HTTPS URL. It does not follow
  redirects. Both results include source links. Configured providers still handle broad search.
- Files: `nlu/WhatsAppParser.kt`, `skills/{WhatsAppSkill,DeviceSkill,NotificationSkill,WebSkill}.kt`,
  `service/NotificationAccessService.kt`, `web/{PublicPageReader,WikipediaSearch,ReadabilityExtractor}.kt`,
  `AppContainer.kt`, and `AndroidManifest.xml`.
- Phone: verified live Wikipedia results, public article extraction, the notification permission
  prompt, and review/cancel of a synthetic WhatsApp draft. On the final build, `Launch Whats App`
  opened the installed app and confirming a synthetic draft handed control to WhatsApp. The
  notification approval opened Android settings and showed the separate reading-access entry.
  The original Offline setting was restored after the smoke check.
- Build: debug APK assembled, all 330 JVM tests passed, and the final APK was installed on the iQOO 12.
- Hardware: ADB reported I2220 and SM8650. iQOO lists Q1 for iQOO 12 and Q2 for iQOO 13.
  LiteRT lists SM8650 support for Qualcomm NPU execution. Qualcomm's published LiteRT-LM Gemma 4 E2B-it
  packages target SM8750 and SM8850. Running on the SM8650 NPU needs a verified compatible model
  bundle and vendor runtime. MyAssistant still uses its verified CPU backend.
- UNVERIFIED: reading real notifications after the owner grants access and completing a WhatsApp
  message send. No contact or private notification content was used for verification.
- Next: complete the opt-in phone checks and benchmark a compatible on-device accelerator backend.

### 2026-12-01: T-060 prototype alignment and T-086b browser handoff repair

- The no-key lookup path opens the approved Google query from the application context with
  Android's new-task flag. Offline blocks requests. Private and Online both ask for consent,
  and changing from Online to Private revokes an outstanding Gemini approval.
- The native UI follows the prototype's four destinations, slate and blue palette, bundled
  Inter and JetBrains Mono fonts, compact command dock, source badges, and live confirmation
  countdown. Settings includes speech speed and idle unload options. Model shows real memory
  and streaming data. History shows session metadata, with no transcript text stored there.
- Decisions: the handset uses the real Android status bar and current app data. Persistent
  history, Undo, editable tool policies, and the prototype's GPU simulation remain T-081 or
  runtime follow-up work.
- Files: web/GoogleHandoff.kt, core/InternetLookups.kt, core/Orchestrator.kt, core/Models.kt,
  AppContainer.kt, the lookup skills, ui/AssistantScreen.kt, ui/AssistantTheme.kt,
  ui/AssistantGlyph.kt, ui/AssistantViewModel.kt, ui/InternetLookupsSetting.kt, and font assets.
- Measured: debug build and all 323 JVM tests passed. Lint reported 0 errors, 2 existing
  warnings, and a Compose state allocation hint.
- Phone smoke check on iQOO 12: installed the rebuilt APK, verified the four destinations and
  the countdown card, and entered 24 × 15 × 16 through the redesigned dock. The phone started
  in Offline. Temporarily selected Online, confirmed the public electric car news query,
  verified live Google results, and restored Offline.
- UNVERIFIED: in-app search provider responses with credentials and a broader accessibility pass.

### 2026-12-01: T-060 UI and runtime patch integration

- Merged myassistant-fixes-and-ui.patch and the runtime changes shared by
  myassistant-runtime-hygiene-fixes.patch. The app has Assistant, Settings, and Model tabs
  with Material 3 theming. Settings adds home city and model idle-unload controls.
- Native load and close now share a lock across LiteRT-LM instances. Cleanup runs on the app's
  process-owned scope with an IO dispatcher. Reminder receiver work closes its scope when done.
  The echo skill is debug-only.
- Decisions: preserve current prompt IDs, live speech, Internet lookups, and voice settings
  when merging older UI hunks. Accept polite lead-ins for structured tools while continuing
  to validate complete field roles and literal note content. Web lookup stays deterministic.
- Measured: assembleDebug, all 321 JVM unit tests, and lintDebug passed. Lint reported 0 errors
  and 2 existing warnings.
- Phone smoke check on iQOO 12: installed and cold-launched the merged APK. Verified Assistant,
  Settings, and Model navigation, home-city and idle-timeout controls, typed arithmetic
  (24 × 15 × 16 = 5,760), exact-query approval display, and cancellation.
- UNVERIFIED: spoken and accessibility checks, settings after restart, live provider results,
  and native lifecycle behavior. Use the T-060 and T-082 phone protocols in TASKS.md.
- Next: model runtime instrumentation, watchdog, and process isolation.

### 2026-12-01: T-086b automatic web routing and destination approval

- Internet lookups is now Ask first or Off. Legacy Offline retains Off. Explicit searches use
  the deterministic router. Clearly live questions skip Gemma, and a moderately time-sensitive
  or hedged local answer can show a Check online button.
- Each approval previews the exact outgoing query and names one destination. Search providers
  take priority over Gemini, and a browser handoff requires separate approval. Off is checked
  again at approval time. Weather names Open-Meteo and shows the city. Local spoken answers
  are capped at three sentences unless the user requests detail.
- Files: core/InternetLookups.kt, SkillRouter.kt, Models.kt, data/SettingsStore.kt,
  nlu/WebQueryParser.kt, skills/WebSkill.kt, WeatherSkill.kt, OfflineAnswer.kt, AssistantTools.kt,
  AppContainer.kt, AssistantScreen.kt, AssistantViewModel.kt, InternetLookupsSetting.kt and tests.
- Decisions: prefer the existing Google Programmable Search, then Brave, then Gemini ordering.
  One approval never authorizes a second provider. Cached responses can still be read while Off.
- Measured: assembleDebug and all 320 JVM unit tests passed. lintDebug reported 0 errors and
  2 existing warnings. Intercepted requests verified the destination and query, and the 30
  scripted evergreen questions stayed local.
- UNVERIFIED: live configured service access, Android browser handoff, and the device approval
  flow. Handset testing remains deferred at the owner's request.
- Next implementation: model runtime instrumentation, watchdog, and process isolation.

### 2026-12-01: T-082 voice and language settings

- Voice settings persist the device language or a selected English region, an installed offline
  TTS voice or Automatic, and speech speed from 60% to 150%. Both speech engines use the saved
  locale. A missing saved voice can fall back to another installed voice in the same language.
- Files: core/SpeechPreferences.kt, data/SettingsStore.kt, AppContainer.kt, AndroidSttEngine.kt,
  AndroidTtsEngine.kt, AssistantViewModel.kt, AssistantScreen.kt, and VoiceSettingsScreen.kt.
- Measured: assembleDebug and all 312 JVM unit tests passed. lintDebug reported 0 errors and
  2 existing warnings.
- Decisions: reuse the existing TTS voice and speech-rate preferences. Preserve the system locale
  and normal speed by default. Use an English regional picker because the command grammar is English.
- UNVERIFIED: the iQOO 12 voice catalog, selected playback speed, settings after restart, and
  the previous speech and accessibility checks. Handset testing was deferred at the owner's request.
- Next implementation: automatic web decision policy and per-query provider disclosure.

### 2026-12-01: T-082 approval controls and live transcript

- A pending confirmation shows its preview and Approve/Cancel buttons. Voice, typed replies,
  and taps reach the same pending action. Only the current prompt ID can be claimed, once,
  within the 45-second window.
- The conversation shows partial speech from the active command, including stitched segments.
  Partials clear when listening ends and never reach action routing. Talk interrupts playback
  and resumes listening without losing a pending confirmation.
- Files: core/Orchestrator.kt, core/Voice.kt, voice/AndroidSttEngine.kt, voice/SpeechSession.kt,
  ui/AssistantViewModel.kt, ui/AssistantScreen.kt, and the associated unit tests and task notes.
- Measured: assembleDebug, all 312 JVM unit tests, and lintDebug passed with 0 errors and 2 existing
  warnings. The tests cover repeated taps,
  stale and expired cards, keyboard replies during playback, and display-only partial results.
- Decisions: model status and debug generation share the Models screen to free transcript space.
  The approval check uses an explicit search in Offline mode, which avoids real network traffic
  and exercises the same confirmation path as other Confirm actions.
- UNVERIFIED: ADB reported zero connected devices. Run the approval UI and 30-turn voice checks
  in TASKS.md, including TalkBack and large text.
- Next: T-082 voice/language settings and target-phone checks.

### 2026-11-30: T-082 speech-session reliability

- The push-to-talk listener restores a turn across a pause by joining finalized speech segments.
  Each segment has its own Android recognizer and callback scope. Startup failures retry at most
  twice. Confirmation uses a seven-second final-result listener. An expired reply cannot fall
  through to a new command. TTS uses an installed offline voice and bounds both setup and playback.
- Files: voice/SpeechSession.kt, voice/AndroidSttEngine.kt, voice/AndroidTtsEngine.kt,
  core/Voice.kt, core/Orchestrator.kt, SpeechSessionTest.kt, OrchestratorTest.kt, and the handoff docs.
- Phone: installed the new debug APK on the iQOO 12. MainActivity launched successfully.
- Measured: assembleDebug, all 307 JVM unit tests, and lintDebug passed. Lint reported 0 errors and
  2 existing warnings. Tests cover pause stitching, stale
  callbacks, retry limits, cancellation, missing recognizer callbacks, denied permission, expired
  approvals, and waiting for TTS before re-arming.
- Decisions: only finalized speech reaches routing. Partial results and speech-start callbacks
  keep the stitch window open while the user is speaking. The pause window begins once the
  replacement recognizer is ready. TTS and STT logs contain event timings and error codes.
- UNVERIFIED: live voice on the iQOO 12. Run the 30-turn airplane-mode protocol in TASKS.md and
  record pause capture, confirmation accuracy, and the 95th-percentile TTS-to-mic re-arm time.
- Next: finish T-082 phone acceptance and visible approval controls.

### 2026-11-30: T-086a calculator routing regression

- Extended the existing calculator for multiplication chains, spoken aliases, percentages,
  and integer powers. Plain expressions use Kotlin directly. A detected word problem can request
  one calculate expression from Gemma. Kotlin validates and evaluates it, then reads back what
  it interpreted. Model prose and bare numeric tool replies produce a local error.
- Files: CalculatorSkill.kt, AppContainer.kt, OfflineAnswerTest.kt, LocalIntentPhoneTest.kt,
  docs/ARCHITECTURE.md, docs/TASKS.md, and this handoff.
- Measured: assembleDebug, testDebugUnitTest, and lintDebug passed. All 298 JVM tests passed.
  Lint reported 0 errors and the 2 existing warnings.
- Decisions: use bounded BigDecimal arithmetic. Terminating division stays exact, and repeating
  division uses DECIMAL128. The calculate tool uses the app's existing flat JSON schema.
- UNVERIFIED: ADB showed no device. On the iQOO 12 in airplane mode, speak “multiply 24 into 15
  into 16” and type “24x15x16.” Both should show 5,760. Try one word problem with Gemma installed
  and check that the read-back reflects the words you used.
- Next: T-082 speech endpointing, confirmation, and re-arm reliability.

### 2026-11-30: T-086 offline answers and calculator

- Broad question prefixes previously selected the web catch-all. Arithmetic now uses a bounded
  Kotlin calculator. Gemma answers general questions, explanations and writing requests locally
  through a separate plain-text channel. Explicitly fresh information and Gemma's `NEED_WEB` reply
  can start a consent-gated lookup. Configured Private search shows source links and snippets.
- The diagnostic device run returned from all three synthetic tool inferences, then stalled during
  native model release. Release is now dispatched off the caller thread. The UI reports that a
  release was requested while the runtime still owns the model.
- Try “What is 1+1?”, “Why does the sky look blue?”, and “What is the current exchange rate?”
  with Offline selected, then approve a live lookup in an enabled web mode.
- Build and 296 JVM unit tests passed, including all 20 golden cases. After reconnecting the iQOO 12,
  installed the APK and verified through the app that “What is 1+1?” returned 2, the sky question
  received Gemma's offline Rayleigh scattering explanation, and the current exchange-rate question
  respected Offline mode. The separate direct-call request test passed without placing a call.
  The combined tool smoke test reached the note stage and stalled. Mic input and a live lookup
  remain manual verification.

### 2026-11-30: T-085 tool contracts, prompt, and golden fixture

- Kept a single `:app` module and `AppContainer` wiring. Voice and keyboard share the rule-first
  router, and external data cannot dispatch tools or confirm a pending action.
- Registered `set_timer`, `create_calendar_event`, `send_sms_draft`, `add_note`, `web_search`, and
  `reminder`. Tools declare typed decoding, strict schemas, and immutable default policy.
  Calendar and SMS are native drafts. New installs start Offline and network requests ask first.
- The small Gemma prompt uses keyword-selected tools and two topical examples. The parser can
  remove a code fence or BOM, and it allows one retry within the deadline. Native cancellation
  runs separately so an absent completion callback cannot hold the assistant turn.
- `app/src/test/resources/tool-golden.json` is a 20-command regression fixture. It checks expected
  routing and policy with scripted replies. A device corpus is still required to measure the 95%
  real-model JSON validity target.
- Try “Jot down Buy batteries” then “Read my notes.” Try an exact calendar event with start and
  end timestamps, and answer “no” to verify that Android stays in the assistant.
- Next: T-081 persistent action history, undo for assistant-owned records, and editable policies.

### 2026-11-30: T-031 direct-call permission follow-up

- The connected iQOO 12 reported that MyAssistant had not been granted Phone permission.
  The old call skill silently used `ACTION_DIAL`, which required a tap to place the call.
- After voice approval the app now requests Phone permission when needed. A grant resumes the
  approved `ACTION_CALL` once for up to 45 seconds. Denial cancels the call. Future calls need
  only the voice confirmation while permission stays granted. No manifest change was needed.
- Files: `CallSkill.kt`, `Models.kt`, `Orchestrator.kt`, `AssistantViewModel.kt`, and regression tests.
- Installed and opened the debug APK on iQOO 12. A phone test captured `ACTION_CALL` with the
  correct synthetic recipient for both the existing-grant and new-grant paths. No live call was
  placed by the test. Build passed, 290 JVM tests passed, and lint reported 0 errors and 2 existing warnings.
- Phone check: say “Call Amma,” confirm “yes,” and grant Phone permission if prompted. Verify
  the call starts without tapping Dial. Ask again after permission is granted to check the voice-only flow.

### 2026-11-30: T-080 reliable confirmation and typed tools

- A missed recognition previously discarded the pending confirmation. The next “yes” could reach
  the ordinary web fallback. The assistant now retries transient microphone failures and offers a
  Talk retry after repeated misses. A confirmation expires 45 seconds after creation, and an
  unprompted confirmation reply gets a local response. An unclear answer is asked for once.
- The Kotlin registry declares a name, purpose, argument schema, typed decoder, and handler per
  model tool. Existing deterministic commands take priority. Timers and reminders keep their
  existing Kotlin slot checks and scheduling code. Calls stay on their deterministic path.
- Tried native `ResponseFormat.json` with speculative decoding disabled. With this configuration,
  the iQOO 12 test resolved the timer but returned no usable result for the reminder. The build
  uses the strict JSON prompt and Kotlin validation. See the [pinned response-format source](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.18.0/kotlin/java/com/google/ai/edge/litertlm/ResponseFormat.kt).
- Files: `core/Confirm.kt`, `core/Orchestrator.kt`, `core/SkillRouter.kt`, `nlu/IntentProposal.kt`,
  `skills/LocalIntentFallback.kt`, `skills/LocalToolRegistry.kt`, and their regression tests.
- Installed and launched the final build on iQOO 12. The real-Gemma timer and reminder test
  passed in 5.024 seconds using synthetic utterances and recording handlers. All 288 JVM tests
  passed, including confirmation retries, expiry, duplicate replies, and schema checks.
- Manual phone check: “Call Amma,” wait for the prompt, let the first reply window pass, and say
  “yes” after the retry. Repeat with “no”. Actual microphone recognition and a live call need this
  check. No live calls are placed by automated tests.
- Next: T-081. The remaining roadmap is grouped in T-081 through T-084 alongside the existing
  interpreter, media, writing, and memory tasks.

### 2026-11-30: T-076 automated iQOO verification

- Installed and launched the updated debug APK on iQOO 12. Confirmed the app could still read
  the SHA-256-verified Gemma bundle after the upgrade.
- The first instrumented run caught an Android regex compilation error missed by JVM tests.
  Escaped the closing brace in `IntentProposal.kt` and re-ran `LocalIntentPhoneTest`.
- Real Gemma routed a synthetic request to a 300-second timer and filled the reminder hour after
  a P.M. follow-up. The test used recording skills in place of starting a timer or scheduling a
  notification. One instrumented test passed in 5.26 s.
- Manual phone test remains mic input and actual Android scheduling, using the T-076 examples.

### 2026-11-30: T-076 local intent fallback for timers and reminders

- Rule matches still run first. For an unmatched request, Gemma proposes a timer or reminder
  using flat JSON. Kotlin validates the structure and spoken slots, computes the duration or
  schedule, and calls the existing skill. A bare reminder hour asks for A.M. or P.M.
- Retains the last three accepted fallback requests in RAM. “Clear conversation context” clears them.
- Files: `SkillRouter.kt`, `AppContainer.kt`, `LocalIntentFallback.kt`, `IntentProposal.kt`,
  `ReminderClock.kt`, `TimerSkill.kt`, `ReminderSkill.kt`, and `LocalIntentFallbackTest.kt`.
- Gradle verification: signed debug APK built, all 283 JVM tests passed, and lint reported
  zero errors and two existing warnings.
- The later iQOO instrumented run passed. For the live check, say “Give me five minutes to stretch,”
  then “Nudge me to bring my charger at seven” and answer “P.M.”. Check the timer and reminder.
- Next: run the T-076 phone acceptance test, then the two-person interpreter (T-079).

### 2026-11-30: Gate L and T-052 verified on iQOO 12

- Installed the rebuilt debug APK over MyAssistant. The Downloads copy failed to load and its
  SHA-256 differed from the published file. Gallery had the correct 2,588,147,712-byte
  [Gemma-4-E2B-it bundle](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm).
  Verified its Apache-2.0 listing and SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`.
- MyAssistant now prefers a readable private model copy and continues supporting external side-loading.
  Confirmed the private copy matches the published hash. The original download was preserved.
- Manual test: LiteRT-LM Android 0.18.0 streamed a correct summary on CPU. Cancelling a longer
  generation returned to idle, a fresh prompt generated immediately afterward, and Release model
  reduced app PSS by about 1.21 GiB. See benchmarks for timing and memory.
- Verification: Gradle build passed, all 279 unit tests passed including oversized prompt rejection
  and private model selection, and lint reported 0 errors and 2 warnings.
- Next: T-076 validated JSON fallback with short conversation context.

### 2026-11-30: Android debug build and verification

- Built and verified the debug-signed APK at `app/build/outputs/apk/debug/app-debug.apk`.
- Raised compile SDK to 37.1 for the pinned Compose libraries and corrected the flashlight
  camera characteristic. The minimum SDK stays at 31. Scoped an Instantiatable lint suppression to
  the launcher after verifying its compiled superclass chain reaches `android.app.Activity`.
  Added data extraction rules to exclude local assistant data from cloud backup and device transfer.
- Gradle passed `assembleDebug`, `testDebugUnitTest` (278 passed), and `lintDebug` (0 errors,
  2 warnings). Used a full JDK 17 with two Gradle workers on this Windows machine.
- Manual test on phone: no device was connected. Launch and try “set a timer for one minute,”
  then use Test local model for Gate L after side-loading the Gemma bundle.

### 2026-11-30: T-052 LiteRT-LM text generation

- Added the pinned LiteRT-LM Android runtime, a CPU-backed 4096-token engine, bounded output,
  cancellation with native completion, and an in-app Model Test screen with timing.
- Files: `LiteRtLlmEngine.kt`, `AppContainer.kt`, `ModelManager.kt`, `ModelInfo.kt`,
  `AssistantScreen.kt`, `AssistantViewModel.kt`, Gradle catalog/build script, and NOTICE.
- Uses a new one-shot native conversation per generation and passes no executable tools. No prompts
  or generated text are logged. The runtime and model use Apache-2.0.
- Verification: compiled the adapter against the published 0.18.0 Android AAR. A standalone harness
  exercised missing-model handling, cold collection, prompt rejection, and idle unload. A second
  harness checked that ModelManager blocks model switching during load and unloads on idle trim.
  The subsequent Windows verification passed `assembleDebug`, all 278 JVM unit tests, and
  `lintDebug` with 0 errors and 2 warnings. See the Android debug build and verification entry above.
- Manual test on phone: pending. Side-load [gemma-4-E2B-it.litertlm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/main/gemma-4-E2B-it.litertlm)
  (2.59 GB) at the path shown in the app. Open Test local model and stream a short summary.
  Cancel a long output, then immediately run another prompt. No device was connected over adb.
- Next: Gate L phone verification and T-076 validated JSON fallback. T-079 starts with Telugu ↔ English.

### 2026-11-30: T-075 Explicit local memory

- Added an app-private `files/memory.md` store with atomic writes, voice save, keyword recall, and confirmed deletion. Recent conversation context is tracked separately in T-076. Notes and reminders stay in their existing stores.
- Files: `data/PersonalMemoryStore.kt`, `skills/PersonalMemorySkill.kt`, `AppContainer.kt`, `PersonalMemoryStoreTest.kt`, and task/intent docs.
- Phone acceptance pending. Save a fact, restart, recall it, clear memory and confirm recall is empty after restarting.
- Verification: both store tests passed in the initial Kotlin harness and the subsequent Windows Gradle run.
- Next: T-050b/T-052, then T-076 validated intent fallback.

### 2026-11-30: T-070 Voice media controls and song search

- Added: deterministic play/pause/resume/skip/previous and named-song handoff, with parser tests.
- Files: `nlu/MediaParser.kt`, `skills/MediaSkill.kt`, `service/MediaAccessService.kt`, `AppContainer.kt`,
  `AndroidManifest.xml`, `MediaParserTest.kt`, and the intent specs and roadmap.
- Decisions: playback controls target the active Android media session and require opt-in Android
  notification access. The listener has no notification-reading callbacks. Song search uses Android's
  standard music intent and depends on the receiving app, account, and connection. Successful handoffs
  are quiet so speech does not play over the track.
- Model setup: the LiteRT community listing publishes
  [gemma-4-E2B-it.litertlm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/main/gemma-4-E2B-it.litertlm)
  (2.59 GB, Apache-2.0). Candidate runtime is
  [LiteRT-LM Android 0.18.0](https://github.com/android/skills/blob/main/skills/device-ai/litert/litert-lm/SKILL.md).
- Manual test on phone: pending. See T-070 for the parked Bluetooth test.
- Verification: all five media parser tests passed in the initial Kotlin harness and the subsequent
  Windows Gradle run.
- UNVERIFIED on the phone: app-specific autoplay, audio routing, locked-phone activation, and the
  Gemma model smoke test.
- Next: T-070 phone verification, then T-050b/T-052 and T-072.

---

### 2026-11-28: Session 1 — bootstrap + P0 + P1 + T-020/T-021
- Done: Added the full handoff kit (AGENTS/CLAUDE/plan/docs/prompts). Built the AGP 9 project skeleton,
  core contracts, TimerSkill, secrets + permission helper, AndroidSttEngine, AndroidTtsEngine,
  AppContainer, Compose UI (Talk button, transcript, key points/sources), permission events, and
  AlarmSkill + TimeParser. Registered Timer/Alarm/Echo skills.
- Files:
  - Root: AGENTS.md, CLAUDE.md, plan.md, .gitignore, settings.gradle.kts, build.gradle.kts,
    gradle.properties, gradlew(.bat), gradle/wrapper/*, gradle/libs.versions.toml, local.properties.example, README.md, NOTICE
  - docs/: ARCHITECTURE, TASKS, SPEC_INTENTS, PROMPTS, CONVENTIONS, REFERENCES, PROGRESS, benchmarks, MASTER_PROMPT
  - prompts/: session-start, do-task, verify-api, debug, handoff, review
  - app/build.gradle.kts, app/proguard-rules.pro, app/src/main/AndroidManifest.xml, res/*
  - core/: Models, Skill, Voice, Spoken, Confirm, SkillRouter, Orchestrator
  - skills/: TimerSkill, AlarmSkill, EchoSkill · nlu/: TimeParser · voice/: AndroidSttEngine, AndroidTtsEngine
  - data/: Secrets · ui/: MainActivity, AssistantScreen, AssistantViewModel, PermissionGate · AppContainer.kt, MyAssistantApp.kt
  - tests: core/OrchestratorTest, skills/{TimerSkillTest, DurationParserTest, AlarmSkillTest}, nlu/TimeParserTest
- Manual test result on phone: NOT RUN (no device in sandbox). Owner to run, per task:
  - T-001: install, launch → blank-ish Compose screen, no crash.
  - T-010/011/012: tap Talk, say "echo hello" → hears "hello"; button cancels mid-listen/speech.
  - T-013: revoke mic permission, tap Talk → rationale + system prompt; grant → retries.
  - T-020: "set a timer for 5 minutes" → system timer + spoken confirmation.
  - T-021: "wake me at 6:30 am" → system alarm.
- Measured: 55/55 pure unit/smoke tests pass under Kotlin 2.4.21 (TimerSkill 12, DurationParser 11,
  TimeParser 20, AlarmSkill 7, Orchestrator smoke 5). Voice/AppContainer/Secrets compile-checked vs API stubs.
- Decisions made:
  - Used AGP 9.5.3 built-in Kotlin (no kotlin-android plugin) + new SDK DSL + variant BuildConfig API.
  - Replaced the kit's `Theme.AppCompat` with a platform `Theme.MyAssistant` (no AppCompat dependency).
  - Used `compileOptions` (bytecode 17) instead of a Java 17 toolchain to avoid forcing a JDK download.
  - Fixed the kit's deliberate `DurationParser` typo (`else_` → proper `when`).
  - Added `testOptions.unitTests.isReturnDefaultValues = true` so `android.util.Log` works in JVM tests.
  - On-device STT: no SDK_INT guard needed (API 31); availability check only. Cloud fallback flags `usingCloudRecognizer`.
  - AlarmSkill: AlarmClock intents fire at the next occurrence of hour:minute; they cannot target a
    calendar date, so "tomorrow" is best-effort (exact-date scheduling belongs to ReminderSkill/T-025).
- UNVERIFIED / owner must check:
  - The full Gradle build (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) on a machine with the Android SDK.
  - Compose UI compilation/runtime (could not compile Compose in the sandbox).
  - Real microphone/TTS behavior and Bluetooth routing on the phone.
  - That KSP 2.3.14 + Room 2.8.5 + Kotlin 2.4.21 resolve together in the owner's Gradle (versions are
    individually verified as latest stable; the combination is expected to work but was not resolved here).
- Next: T-022 (Room setup)

### 2026-11-28: Session 2 — P2 daily utilities (T-022 … T-029)
- Done: Implemented the whole P2 phase in task order.
  - T-022 Room: NoteEntity/ListItemEntity/ReminderEntity + DAOs, AppDatabase v1 (exportSchema=true,
    singleton get(context), file myassistant.db). Instrumented in-memory DaoTest (3 tests).
  - T-023 NotesSkill + NoteParser (add/read last 5/delete last; empty → "You have no notes.").
  - T-024 ListsSkill + ListParser (add/remove/read/clear; default list "shopping"; clear asks Confirm).
  - T-025 ReminderSkill + ReminderParser + service/{ReminderScheduler,ReminderReceiver,BootReceiver}.
    Room-backed; AlarmManager exact when canScheduleExactAlarms(), else inexact setAndAllowWhileIdle
    with a spoken note; notification channel "reminders"; POST_NOTIFICATIONS requested via PermissionNeeded;
    re-scheduled on BOOT_COMPLETED. Manifest receivers registered.
  - T-026 WeatherSkill + WeatherParser + web/OpenMeteoClient (OkHttp + org.json, no new deps).
    Geocoding + forecast endpoints verified against open-meteo.com/en/docs; WMO code table mapped;
    home-city fallback from SettingsStore; 30-min forecast cache + lifetime geocode cache;
    offline → "I can't reach the weather service right now."
  - T-027 NavigationSkill + NavigationParser (google.navigation:q= → geo:0,0?q= fallback).
  - T-028 DeviceSkill + DeviceParser (CameraManager torch, AudioManager volume up/down/max/mute,
    PackageManager "open <app>" with exact-then-contains label match; unknown app message).
  - T-029 SettingsStore (DataStore: mode/homeCity/ttsVoice/speechRate/geminiEnabled) + core/AssistantMode.
- Files added:
  - data/: NoteEntity, ListItemEntity, ReminderEntity, AppDatabase, SettingsStore
  - nlu/: NoteParser, ListParser, ReminderParser, WeatherParser, NavigationParser, DeviceParser
  - skills/: NotesSkill, ListsSkill, ReminderSkill, WeatherSkill, NavigationSkill, DeviceSkill
  - service/: ReminderScheduler, ReminderReceiver, BootReceiver · web/: OpenMeteoClient · core/: AssistantMode
  - tests: nlu/{NoteParserTest, ListParserTest, ReminderParserTest, WeatherParserTest, NavigationParserTest, DeviceParserTest}
  - androidTest: data/DaoTest
- Files modified: AppContainer (registered Reminder/Notes/Lists/Weather/Navigation/Device + OkHttpClient +
  SettingsStore), AndroidManifest (receivers + TTS_SERVICE query), SkillRouter (POST_NOTIFICATIONS description),
  app/build.gradle.kts (instrumentation runner, room.schemaLocation KSP arg, androidTest deps),
  gradle/libs.versions.toml (androidx.test.ext:junit 1.3.0, androidx.test:runner 1.7.0 — test-only, Apache-2.0).
- Measured: 129/129 pure unit/smoke tests pass under Kotlin 2.4.21. Breakdown: TimerSkill 12,
  DurationParser 11, TimeParser 20, AlarmSkill 7, Orchestrator smoke 2 (= 52 existing) + NoteParser 13,
  ListParser 13, ReminderParser 12, WeatherParser 14, NavigationParser 8, DeviceParser 17 (= 77 new).
  (The 3 coroutines-test OrchestratorTest methods and the 3 instrumented DaoTest methods are not run by
  the sandbox harness.) The full Android-dependent layer (core/nlu/data/web/service/skills)
  compile-checked against accurate API stubs (Room, DataStore, OkHttp, org.json, CameraManager,
  AudioManager, PackageManager, AlarmManager, NotificationCompat) — EXIT 0.
- Decisions made:
  - Reminder exact-alarm policy: SCHEDULE_EXACT_ALARM (not USE_EXACT_ALARM, which Play restricts to
    alarm/calendar apps). Falls back to inexact + tells the user when exact is denied (Android 14+ default).
  - ReminderParser computes the trigger at match time; "at 5" with no am/pm parses literally as 5:00
    (next occurrence), matching TimeParser. A time is required in v1.
  - Weather: no location permission; home-city setting + spoken city. Forecast cached 30 min per coords.
  - NavigationSkill id is "navigate" (matches SPEC_INTENTS); slot "destination".
  - DeviceSkill needs no runtime permission (torch mode ≠ camera capture); relies on manifest <queries>.
  - Verified: androidx.test.ext:junit:1.3.0 POM depends on androidx.test:core:1.7.0 (compile), so
    ApplicationProvider in DaoTest resolves transitively — no separate androidx.test:core dependency added.
- UNVERIFIED / owner must check:
  - Full Gradle build (assembleDebug, testDebugUnitTest, lintDebug) and connectedDebugAndroidTest (DaoTest)
    on a machine with the Android SDK. KSP 2.3.14 + Room 2.8.5 schema export not run here.
  - Reminder notification firing with the app closed, and re-schedule after a real reboot.
  - POST_NOTIFICATIONS runtime prompt flow on Android 13+; exact-alarm settings screen on Android 14+.
  - Live Open-Meteo responses (endpoints/params verified from docs, not called from the sandbox).
  - Flashlight/volume/app-launch on real hardware; "open <app>" label matching across launchers.
  - DataStore persistence across restart (SettingsStore) on device.
- Next: T-030 (ContactResolver) — start of P3 (calls/SMS/Bluetooth/triggers).

### 2026-11-28: Session 3 — P3 calls, SMS, Bluetooth, triggers (T-030 … T-035)
- Done: Implemented the whole P3 phase in task order.
  - T-030 ContactResolver: pure ContactMatcher (normalize; exact 1.0 / contains 0.7 / Levenshtein ≤2
    0.5/0.4; top 3; mobile-preferred number) + Android ContactResolver querying
    ContactsContract.CommonDataKinds.Phone. Missing READ_CONTACTS throws PermissionNeeded.
  - T-031 CallSkill + CallParser: resolve → Confirm("Call Mom on mobile?") → ACTION_CALL; ambiguity →
    "Did you mean X or Y?"; bare "call" → "Who should I call?"; CALL_PHONE denied → ACTION_DIAL fallback.
  - T-032 SmsSkill + SmsParser: "text NAME saying MSG" opens a draft; "text NAME" → dictation →
    read-back "Send it or edit?" → ACTION_SENDTO smsto: draft. v1 never sends silently (no SEND_SMS).
  - T-033 AudioSessionManager (voice/) + core/AudioSession interface: API 31 setCommunicationDevice
    picks TYPE_BLUETOOTH_SCO / TYPE_BLE_HEADSET; MODE_IN_COMMUNICATION during the turn, restored after;
    BLUETOOTH_CONNECT requested lazily only when a headset is present. Orchestrator prepare()/release()
    hooked around the turn (new optional ctor param, default null → existing tests unaffected).
  - T-034 Triggers: service/AssistantTileService (Quick Settings) + ui/AssistantWidget (RemoteViews, no
    Glance dep). Both launch MainActivity with ACTION_ASSIST_TRIGGER; MainActivity defers onTalk() to
    onResume (mic needs a visible activity), launchMode=singleTop + onNewIntent. Tile uses the
    PendingIntent startActivityAndCollapse overload on API 34+ (Intent overload throws there).
  - T-035 HeadsetTrigger (voice/): framework MediaSession play/pause/hook → onTrigger(); active only
    while foreground (onResume/onPause). Background media-button routing is out of scope for v1.
- Files added:
  - skills/: ContactResolver (ContactMatcher + ContactResolver), CallSkill, SmsSkill
  - nlu/: CallParser, SmsParser · voice/: AudioSessionManager, HeadsetTrigger
  - service/: AssistantTileService · ui/: AssistantWidget
  - res/layout/widget_assistant.xml, res/xml/widget_assistant_info.xml
  - tests: skills/ContactMatcherTest, nlu/{CallParserTest, SmsParserTest}
- Files modified: core/Voice.kt (+AudioSession), core/Orchestrator.kt (audio prepare/release + catch),
  AppContainer (ContactResolver, CallSkill, SmsSkill, AudioSessionManager wired), ui/MainActivity
  (trigger + headset lifecycle), AndroidManifest (tile service, widget receiver, singleTop),
  res/values/strings.xml (widget/tile labels).
- Measured: 158/158 pure unit/smoke tests pass (129 prior + ContactMatcher 12, CallParser 9, SmsParser 8).
  Android layer (core/nlu/data/web/reminder-services/skills + AudioSessionManager) and voice
  (AudioSessionManager + HeadsetTrigger) compile-checked vs API stubs — EXIT 0. Tile/widget/MainActivity
  hand-reviewed against verified framework APIs (Compose/framework not stubbable in the sandbox).
- Decisions made:
  - Contact ambiguity rule: an exact name match (score 1.0) resolves directly; otherwise >1 candidate →
    ask "Did you mean X or Y?". Levenshtein is whole-name edit distance.
  - CallSkill falls back to ACTION_DIAL (no permission needed) rather than requesting CALL_PHONE, per card.
  - SmsSkill one-shot (body given) opens the draft directly; multi-turn dictation reads back first.
  - Widget uses RemoteViews to avoid adding a Glance dependency (rule 8). Tile icon reuses the launcher foreground.
  - AudioSessionManager only requests BLUETOOTH_CONNECT when a BT communication device is actually present;
    no headset → no-op. SecurityException during routing degrades to the phone route.
  - Headset MediaSession is foreground-only; documented limitation (no background MediaButtonReceiver).
- UNVERIFIED / owner must check:
  - Full Gradle build + lint + instrumented tests on a machine with the Android SDK.
  - [HUMAN] T-033: with a BT headset, mic + replies route through it; without one, nothing breaks.
  - [HUMAN] T-034: tap the tile / widget → app opens and listens (mic permission prompt on first use).
  - [HUMAN] T-035: headset play/pause starts a turn while the app is foreground; background behavior limited.
  - Real contact resolution + call/SMS draft flows on device; READ_CONTACTS / CALL_PHONE prompts.
  - Tile PendingIntent path on Android 14+; widget rendering across launchers.
- Next: T-040 GeminiGroundedSearch (start of P4 — Web Q&A online). Note: T-040 has a [HUMAN] step —
  the owner must run one grounded Gemini curl request (docs/PROMPTS.md §1) and save the response JSON
  as the test fixture, and provide GEMINI_API_KEY in local.properties.

### 2026-11-28: Session 4 — P4 web Q&A online (T-040 … T-042)
- Done: Implemented the whole P4 phase in task order.
  - T-040 GeminiGroundedSearch: web/SearchProvider (interface + SearchResult) + web/GeminiGroundedSearch
    (OkHttp POST to generateContent with the google_search tool; x-goog-api-key header; key from
    BuildConfig.GEMINI_API_KEY; blank key → null; HTTP error/timeout/parse failure → null; never throws,
    rethrows CancellationException). GeminiResponseParser: pure SUMMARY/KEY POINTS text parser
    (tolerates missing label, -/*/•/numbered bullets) + org.json envelope navigation
    (candidates[0].content.parts[*].text; groundingMetadata.groundingChunks[*].web.{uri,title}).
  - T-041 WebSkill + nlu/WebQueryParser (search for/look up/latest news on → 0.7; who is/what is/tell me
    about → 0.3) + ui/ResultsPanel (summary, numbered key points, sources open in a Custom Tab).
    AssistantScreen now uses ResultsPanel for answers and always shows the current mode (ARCHITECTURE §9).
  - T-042 web/ConnectivityChecker (default-network callback + synchronous seed), web/SearchCache
    (in-memory LRU, session-only), web/GoogleHandoff.openInGoogle (Custom Tab; AI Mode udm=50, verified).
    WebSkill follows the mode order: OFFLINE/no-connectivity → cached summary or offline message;
    ONLINE → Gemini, on failure offer "Open in Google?" via Confirm; PRIVATE → offer hand-off (local
    PrivatePipeline arrives in P5).
- Files added:
  - web/: SearchProvider, GeminiGroundedSearch (+GeminiResponseParser), ConnectivityChecker, SearchCache, GoogleHandoff
  - skills/: WebSkill · nlu/: WebQueryParser · ui/: ResultsPanel
  - test resources: web/gemini_grounded_sample.json (SYNTHETIC placeholder) + web/README.md ([HUMAN] instructions)
  - tests: web/GeminiTextParserTest (pure), web/GeminiResponseParserTest (fixture, Gradle-only), nlu/WebQueryParserTest
- Files modified: AppContainer (WebSkill + GeminiGroundedSearch + ConnectivityChecker + SearchCache wired),
  core/Spoken (+OFFLINE), ui/AssistantScreen (ResultsPanel + mode label), ui/AssistantViewModel (+mode StateFlow),
  gradle/libs.versions.toml + app/build.gradle.kts (org.json:json test-only dependency).
- Dependency added (rule 8): org.json:json 20260814, Public Domain, TEST-ONLY. Why: Android's org.json is
  stubbed in JVM unit tests, so the real artifact is needed to run GeminiResponseParserTest against the
  fixture. Alternative: Robolectric. Not shipped in the app.
- Measured: 178/178 pure unit/smoke tests pass (158 prior + GeminiTextParser 9, WebQueryParser 11).
  The full Android layer incl. web (Gemini client, connectivity, cache, hand-off) + WebSkill compile-checked
  vs API stubs — EXIT 0. ResultsPanel/AssistantScreen/AssistantViewModel hand-reviewed (Compose not stubbable).
  GeminiResponseParserTest (fixture + blank-key) runs under Gradle with real org.json — NOT run in the sandbox.
- Decisions made:
  - Model defaults to gemini-2.5-flash (verified Search-grounding capable; matches the kit's [HUMAN] curl).
    Newer Flash-class models also work; change GeminiGroundedSearch.MODEL to swap.
  - Fixture assertions are structural so they survive replacement with a real capture.
  - PRIVATE mode offers the Google hand-off (user-confirmed) until the local PrivatePipeline lands in P5;
    the query is sent to Gemini only in ONLINE mode.
  - SearchCache is session-only (in-memory); a persisted cache could be added later.
- UNVERIFIED / owner must check:
  - [HUMAN] T-040: run the grounded curl (docs/PROMPTS.md §1) with GEMINI_API_KEY and save the real response
    to app/src/test/resources/web/gemini_grounded_sample.json (replaces the synthetic placeholder).
  - Full Gradle build + lint + testDebugUnitTest (incl. GeminiResponseParserTest with real org.json).
  - Live Gemini grounded responses; Custom Tab rendering; AI Mode (udm=50) hand-off on device.
  - Connectivity callback behavior in airplane mode; cached-summary offline path.
- Next: T-050 [HUMAN] benchmark official on-device LLM samples (P5). This requires the owner's device to
  record load time / tokens-per-sec / RAM / thermals and pick the runtime + model (plan.md §3 D10).

### 2026-11-28: Session 5 — T-050 provisional benchmark results recorded (owner)
- Owner ran Google AI Edge Gallery **1.0.23** unchanged on **vivo I2220 (Android 16, GPU)**,
  800 prefill / 200 decode tokens, **5 runs**. Benchmark date not supplied (`<date>` placeholder kept).
- Filled `docs/benchmarks.md` LLM table and wrote **PROVISIONAL D10** in `plan.md §3`:
  - Fast: **Gemma3-1B-IT int4** — 1323 prefill / 37.3 decode tok/s, 6.0 s warm load,
    ~1.6–1.9 GB footprint, +1.4 °C, ~6.0 s per summary.
  - Quality: **Gemma-4-E4B-it** — 621 / 16.4 tok/s, 18.9 s warm load (31.5 s cold),
    ~2.2–3.6 GB footprint (free RAM fell to ~1.3 GB), +3.7 °C, ~13.5 s per summary.
  - **Dev default until resolved: Gemma3-1B-IT.** Final default PENDING (candidate Gemma-4-E2B-it, untested).
- Verified the LiteRT-LM Kotlin API in the official docs (`Engine` / `EngineConfig` / `Backend.GPU()`,
  `.litertlm`; Gradle `com.google.ai.edge.litertlm:litertlm-android`; GPU needs `uses-native-library`
  `libvndksupport.so` / `libOpenCL.so`). Its Kotlin metadata 2.4.0 needs Kotlin ≥ 2.3 (project is 2.4.21).
  Loading Gemma-4 inside MyAssistant is still untested (T-052).
- UNVERIFIED / pending: quality scores; runtime loadability of Gemma-4 in MyAssistant; license check
  (Gemma 4 not verified); exact benchmark date; E4B quantization; device SoC/RAM confirmation.
  E4B (~4B effective) was used in place of an exact 3B model.
- T-050 left open until the final default + pending checks are resolved. Next: T-051 ModelManager can
  proceed against the dev default (Gemma3-1B-IT) if T-050 is accepted provisionally.

### 2026-11-28: Session 6 — T-051 ModelManager + owner-approved LlmEngine contract (P5)
- Owner handed the approved `LlmEngine` contract (adds `generateStream(prompt, maxTokens): Flow<String>`)
  and `ModelManager` additions: per-model `keepAliveMinutes`, `preload()`, `onTrimMemory() -> unload()`.
  Treated as the go-ahead for P5; T-050 ticked **provisionally** (final default still pending, D10).
- Files added (llm/):
  - LlmEngine.kt — the owner-approved interface (isLoaded / load / generate / generateStream / unload).
  - ModelCatalog.kt — ModelSpec + 3 models (dev default gemma3-1b-it; quality gemma-4-e4b-it;
    candidate gemma-4-e2b-it). Metadata from the Gallery 1.0.23 allowlist; HF URLs UNVERIFIED.
  - ModelManagerLogic.kt — pure helpers (SHA-256 file/bytes, resume Range header, keep-alive expiry,
    free-space headroom, integrity check) so they are JVM-testable without a device.
  - ModelManager.kt — download to filesDir/models/ (resume via Range, append on 206), progress as a hot
    StateFlow, SHA-256 verify when published else size check, delete, free space (File.usableSpace),
    preload / onTrimMemory / unloadIfIdle. Injectable LlmEngine (null until T-052).
- Files modified: AppContainer (modelManager wired into the app scope), MyAssistantApp (onTrimMemory
  forwards to modelManager), docs/ARCHITECTURE.md §4 (new contract + ModelManager note).
- Design notes: downloads run in the application-owned scope + hot StateFlow → survive rotation.
  keepAliveMinutes < 0 = never auto-unload, 0 = unload when idle, default 2 (matches T-052).
- Measured: **27/27** pure tests pass (ModelCatalogTest 8, ModelManagerLogicTest 19); the whole llm/
  layer (incl. ModelManager + LlmEngine) compiles against faithful API stubs — EXIT 0. The .harness/
  was rebuilt focused on llm/ this session (it had been wiped); toolchain reinstalled (JRE 21 + Kotlin 2.4.21).
- Dependency needed next (rule 8, asked owner): `com.google.ai.edge.litertlm:litertlm-android`
  (Apache-2.0) for T-052. Alternative: llama.cpp (GGUF) or MediaPipe LLM. Not added yet.
- UNVERIFIED / owner must check:
  - On-device download: survives rotation; a corrupted file is detected (T-051 accept).
  - Hugging Face download URLs + gated status (HF unreachable from the sandbox); these models do not
    publish a file SHA-256 in the allowlist, so integrity falls back to a size check until one is published.
  - Full Gradle build + lint + testDebugUnitTest; engine load/RAM (T-052).
- Next: T-052 LlmEngine implementation once the litertlm-android dependency is approved.

### 2026-11-28: Session 7 — Owner revision (D10/D11/D12) applied + T-052b streaming speech core
- Owner handed a revision: benchmarks now include Gemma-4-E2B (GPU, 800/200/5). **D10** provisional default
  switched to **Gemma-4-E2B-it** (fallback Gemma3-1B; E4B out of v1). **D11** LlmEngine moves to core/ and gains
  generateStream (generate() is now a default method over it); ModelManager = one model, one global idle timeout
  (10 min), unload on memory pressure, preload on web/summarize intent. **D12** speak SUMMARY from the first
  complete sentence; KEY POINTS are display-only. plan.md §3 + §6, ARCHITECTURE §4/§5, and TASKS updated accordingly.
- **T-052b done** (files as provided by the owner, compile-errors-only):
  - core/LlmEngine.kt (File A, incl. LlmException), core/SentenceChunker.kt (B), core/SummaryStreamParser.kt (C),
    core/StreamingSpeech.kt (speakStream, D); test core/FakeLlmEngine.kt (E); SentenceChunkerTest,
    SummaryStreamParserTest, StreamingSpeechTest (F); Orchestrator skips blank spoken + OrchestratorTest
    blank_spoken_is_not_spoken (SilentSkill).
- **Reconciliation:** the previous download-based T-051 draft (llm/LlmEngine, ModelCatalog, ModelManagerLogic,
  ModelManager + tests, AppContainer.modelManager, MyAssistantApp.onTrimMemory) was REMOVED because D11 replaces it
  with side-loading + a decorator. The revised T-051 (next task) rebuilds ModelManager/ModelInfo per ARCHITECTURE §4.2.
- Measured: **15/15** pure tests pass (SentenceChunkerTest 8, SummaryStreamParserTest 7). The whole coroutine layer
  (Orchestrator + streaming + OrchestratorTest + StreamingSpeechTest) compiles against faithful API stubs — EXIT 0.
  StreamingSpeechTest + OrchestratorTest use kotlinx-coroutines-test virtual time → run under Gradle
  :app:testDebugUnitTest (NOT run in this sandbox; no coroutines-test jar). No test failures observed.
- Note: the handoff's "T-001..T-003 / T-010..T-012 still unchecked" line is stale — those are already [x].
- UNVERIFIED / owner must check:
  - Gradle :app:testDebugUnitTest (esp. StreamingSpeechTest "speaks first sentence before stream ends" and the
    Orchestrator blank-spoken test) + :app:assembleDebug + lintDebug.
  - Gemma-4 E2B file name, format (.task/.litertlm), licence and gating; runtime library + version and its
    streaming/cancel API (Gate L, T-050b); onTrimMemory constants; the adb push path on Android 16.
- Still pending for D10 FINAL: valid news + messy article quality scores, repeat-run format stability (3 runs),
  2,000-token benchmark, Gate L (T-050b).
- Next: T-051 ModelManager (REVISED, D11), then T-052 once Gate L names the runtime. T-052b needed no model.

### 2026-11-29: Session 8 — T-051 ModelManager (REVISED, D11)
- **T-051 done.** New `llm/ModelInfo.kt` (ModelInfo + ModelCatalog: E2B default, Gemma3-1B fallback; file names
  mirror the Gallery 1.0.23 allowlist; sha256 = null until Gate L publishes one) and `llm/ModelManager.kt`
  (decorator per ARCHITECTURE §4.2). Constructor takes `engineFactory, scope, modelsDir, idleTimeout: Flow<Long>`
  instead of Context/SettingsStore so unit tests need no Android; AppContainer passes
  `ModelManager.modelsDirFor(context)` + `settings.idleTimeoutMs`. ARCHITECTURE §4.2 updated to match.
- Decorator rules implemented: lazy load inside the busy window (first generate loads once); busy counter
  (AtomicInteger) — neither the idle timer nor onTrimMemory nor switchTo can unload mid-generation
  (switchTo throws IllegalStateException while busy); idle timer via delay() in the injected scope, restarts
  after every generation AND after preload; global timeout default 10 min from SettingsStore
  (`llm_idle_timeout_ms`, new key + setter). verify() = SHA-256 when published, else exists && size > 0.
  modelsDir = getExternalFilesDir("models") ?: filesDir/models. No download code, no HF tokens.
- **onTrimMemory constants VERIFIED against AOSP ComponentCallbacks2** (was an owner ⚠ item):
  RUNNING_CRITICAL=15, BACKGROUND=40, MODERATE=60, COMPLETE=80, UI_HIDDEN=20, RUNNING_LOW=10, RUNNING_MODERATE=5.
  Unload when idle && (level == 15 || level >= 40). MyAssistantApp.onTrimMemory forwards to the manager.
- Wiring: AppContainer.modelManager added with a `PendingLlmEngine` factory (llm/PendingLlmEngine.kt) — load/
  generate throw a clean LlmException("runtime not wired yet (T-052)") instead of crashing; T-052 swaps the
  factory. Debug UI: AssistantScreen shows "Model installed: yes/no" per model + the adb-push directory +
  Refresh button (AssistantViewModel.refreshModelStatus on Dispatchers.IO).
- Measured: **35/35 tests pass, run twice** (standalone Kotlin 2.4.21 + a real-thread coroutine harness):
  SentenceChunkerTest 8, SummaryStreamParserTest 7 (regression), ModelCatalogTest 4, **ModelManagerTest 16**
  covering acceptance (a)–(f): first-generate-loads-once, idle unload, timer restart, no unload mid-generation
  (gated fake + trim while busy), trim 15/40 unload vs 10/20 keep, switchTo unloads previous + busy guard,
  verify missing/empty/non-empty/SHA-256 match+mismatch, preload (+failure swallowed), settings-flow timeout.
  Tests use runTest/backgroundScope/advanceTimeBy — the SAME code runs under real kotlinx-coroutines-test
  (already pinned, testImplementation) on Gradle; the sandbox harness emulates advanceTimeBy with real time.
- Test-vs-code note (owner rule): one initial failure was the TEST's 1-ms timing boundary vs the real-time
  harness (runCurrent() sleeps there, unlike virtual time) — NOT a product bug. Widened the margin to 100 ms;
  the assertion still proves "loaded before timeout, unloaded after" under both virtual and real time.
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest (virtual-time run of ModelManagerTest),
  :app:assembleDebug + lintDebug (SettingsStore/AppContainer/ViewModel/Compose edits compile only under Gradle);
  on-phone: adb push a model file to the shown directory → Refresh flips to "yes"; Gate L items unchanged
  (E2B file name/format/licence/gating, runtime streaming/cancel API, Android 16 adb path).
- Next: T-050b Gate L [HUMAN], then T-052 (real engine + streamed debug screen). T-053/T-054 can start in
  parallel (no LLM needed).

### 2026-11-29: Session 9 — T-053 ReadabilityExtractor
- **T-053 done.** New `web/ReadabilityExtractor.kt`: `Article(url, title, text)` + extractor.
  Fetch: OkHttp `newBuilder()` with 8 s connect/read, followRedirects + followSslRedirects, desktop-browser
  UA, Accept header, 2 MB streamed cap (truncate, article text fits well inside), content-type guard
  (html/xml/text only). Parse: `Readability4J(url, document).parse()` → title + textContent; on empty/throw,
  fallback `document.body()?.text()` with `document.title()`. Null on fetch/HTTP failure, non-HTML, or no
  text; IOException never escapes; CancellationException propagates (ARCH §6). Charset auto-detected by
  Jsoup from meta tags. `parse(html, url)` is public so fixture tests need no network.
- **⚠ Coordinates VERIFIED** from dankito/Readability4J v1.0.8 build.gradle:
  `net.dankito.readability4j:readability4j:1.0.8` (already pinned in the catalog — no Gradle change).
  OkHttp 5.5.1 `Response.body` verified NON-null from square/okhttp parent-5.5.1 source (used directly, no `?.`).
  Readability4J was built against jsoup 1.11.2; app pins jsoup 1.24.1 — the Jsoup APIs it calls are unchanged.
- Fixtures: `app/src/test/resources/fixtures/{news_article,blog_post}.html` — original prose with heavy
  boilerplate (nav, sidebar "Most read"/"Recent posts", newsletter, ads, share buttons, author box,
  comments, footer). Tests assert first/middle/last paragraphs survive and 7–8 boilerplate markers are gone.
- Measured: **41/41 tests pass, run twice** — the 6 new ReadabilityExtractorTest tests ran against the REAL
  Readability4J 1.0.8 (compiled from the v1.0.8 tag source with kotlinc 2.4.21) + REAL jsoup 1.18.1 jar.
  Regression: SentenceChunker 8, SummaryStreamParser 7, ModelCatalog 4, ModelManager 16 all still pass.
  Harness notes (sandbox-only, Gradle unaffected): jsoup jar fetched from a public .m2 mirror repo on GitHub
  (Maven Central unreachable); Readability4J source needed `.toLowerCase()→.lowercase()` (2 files) and
  `-Xjspecify-annotations=ignore` + jspecify/slf4j classpath stubs to compile under Kotlin 2.4 against
  annotated jsoup 1.18; Gradle uses the published readability4j artifact, unmodified. OkHttp layer is
  compile-checked against a stub matching verified 5.5.1 signatures (no network in unit tests).
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest with the pinned jsoup 1.24.1 + published
  readability4j 1.0.8 artifacts; :app:assembleDebug + lintDebug; live fetch on the phone (T-055 will wire
  the pipeline; extractor is not container-wired yet, by design — T-055's file list owns that).
- Next: T-054 TextRank (SentenceSplitter + TextRank, pure Kotlin, no LLM). Then Gate L + T-052.

### 2026-11-29: Session 10 — T-054 TextRank + owner capability questions
- **T-054 done.** New `web/SentenceSplitter.kt` + `web/TextRank.kt` (pure Kotlin, no deps, no LLM).
  - SentenceSplitter: '.' splits only at whitespace/end + sentence-start lookahead (uppercase/digit/quote);
    guards for abbreviations (Dr., Mr., Rs., etc. — ~45 entries), dotted acronyms (U.S., e.g., i.e.),
    single-letter initials before a capital (J. R. R.), decimals (dot between digits never splits);
    '!'/'?' are strong terminators; terminator runs (...) and closing quotes stay with the sentence.
  - TextRank: TF-IDF vectors (LinkedHashMap insertion order → deterministic dot products) → cosine
    similarity graph → PageRank (damping 0.85, ≤30 iterations, stop at max delta < 1e-6, dangling mass
    redistributed uniformly) → small multiplicative boosts: position ×1.20/1.10/1.05 (first three),
    digits ×1.05, capitalized entities ×(1+0.02·min(count,3)). `topSentences(text|sentences, topN)` returns
    winners in original order (stable sort); `score()` exposes index-aligned ScoredSentence list.
    Empty → [], 1 sentence → itself, topN ≤ 0 → [], no shared words → position order.
- Measured: **62/62 tests pass, run twice** (standalone Kotlin 2.4.21 harness): SentenceSplitterTest 11,
  TextRankTest 10 (deterministic fixture: hub sentence wins, coffee outlier loses, document order,
  cross-run equality, index-aligned finite scores, empty/1-sentence/topN edges, splitter integration),
  plus regression 41 (chunker 8, parser 7, catalog 4, ModelManager 16, ReadabilityExtractor 6 on real
  Readability4J 1.0.8 + jsoup 1.18.1). Harness now self-heals libs via .harness/setup_libs.sh.
- Two implementation bugs caught by review before running: substringAfterLast('.', "") returns "" for
  dot-less tokens (broke the abbreviation guard); return@repeat continues instead of breaking (switched
  to a for-loop with break). No test failures were observed at any point — 62/62 on the first run.
- **Owner capability questions answered** (recorded under TASKS BACKLOG, v2 candidates, not v1 scope):
  (1) Music: "open Spotify" works today (T-028); search-and-play is a v2 MediaSkill via
  MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH — constant + "music search and play" javadoc VERIFIED
  in AOSP MediaStore.java (apex/framework) — or app deep links; pause/skip needs MediaSessionManager +
  notification access. (2) Two-speaker translation: v2 via ML Kit Translate (official Android sample
  googlesamples/mlkit/android/translate verified) + existing Stt/Tts with per-turn language switching;
  automatic speaker-language detection and offline STT language coverage are the hard parts.
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest / assembleDebug / lintDebug (no Android SDK
  here); TextRank quality on real articles (tune boosts/topN after T-055 runs end-to-end); per-app media
  intent behavior + ML Kit language pairs when those v2 cards are created.
- Next: T-057 private search provider + mode toggle (no LLM), or T-050b Gate L [HUMAN] → T-052 → T-055.

### 2026-11-29: Session 11 — T-057 private search providers + mode toggle (non-LLM scope)
- **T-057 code complete; card left unticked** (end-to-end acceptance needs T-055 + T-052 → Gate L).
- New `web/PrivateSearch.kt` (WebHit + PrivateSearchProvider + PrivateSearchChain: first non-empty wins,
  never throws, CancellationException propagates), `web/ProgrammableSearch.kt`, `web/BraveSearch.kt`.
  Both providers implemented because the [HUMAN] key check is still open; chain order Programmable → Brave;
  unconfigured providers return empty instantly. 6 results each; no query/key logging.
- **APIs VERIFIED (not guessed):** Programmable Search from Google's own discovery document
  (googleapis/google-api-go-client customsearch/v1/customsearch-api.json): GET customsearch/v1, global
  `key` param, `cx`/`q`/`num`, items[].{title,link,snippet}. Brave from the OFFICIAL brave/brave-search-skills
  docs: GET api.search.brave.com/res/v1/web/search, Accept + X-Subscription-Token headers, count 1–20,
  web.results[].{title,url,description?}.
- Keys: SEARCH_API_KEY (existing) + new SEARCH_ENGINE_ID + BRAVE_API_KEY via the same AGP-9 BuildConfig
  variant API; Secrets gains searchEngineId/braveApiKey/hasProgrammableSearch/hasBraveKey;
  local.properties.example documents where to get each key. No new dependencies.
- UI: `ui/ModeToggle.kt` (FilterChip row ONLINE/PRIVATE/OFFLINE, selected chip = active mode, ARCH §9);
  AssistantViewModel.setMode persists via SettingsStore; AssistantScreen shows the chips instead of the
  read-only "Mode:" text. AppContainer.privateSearch ready for T-055. WebSkill already routes PRIVATE
  away from Gemini (structural guarantee, unchanged).
- Tests: 18 new (ProgrammableSearchParserTest 6, BraveSearchParserTest 7, PrivateSearchChainTest 5) with
  synthetic fixtures shaped like the verified responses (resources/web/README.md has [HUMAN] capture
  curls). **Bonus: the 15 Gemini parser tests (T-040, previously Gradle-only) now run locally too** —
  fetched a real org.json jar (internetarchive/waimea lib/json.jar, valid zip) for the harness.
- Measured: **95/95 tests pass, run twice** (62 prior + 18 new + 15 Gemini). Harness OkHttp stub extended
  (HttpUrl/RequestBody/MediaType/post — compile-only; network paths never executed in tests) + runBlocking
  + BuildConfig stubs. Compose UI (ModeToggle/Screen/ViewModel), AppContainer, and the AGP BuildConfig
  fields compile only under Gradle — UNVERIFIED here.
- UNVERIFIED / owner must check: Gradle :app:testDebugUnitTest / assembleDebug / lintDebug; on phone:
  mode chips switch + persist across restart; PRIVATE web question still offers Google hand-off (until
  T-055); [HUMAN] create Programmable Search key+cx OR Brave token, put in local.properties, capture real
  fixtures; Gate L unchanged.
- Next: T-050b Gate L [HUMAN] → T-052 → T-055 (all Kotlin pieces it needs are now in place).

### 2026-12-12 iQOO acceptance: non-mic safety batch

- Updated Jarvis in place and verified the installed APK digest. AndroidJUnitRunner passed all 27 fake-action checks; separate real locked and unlocked notification-gate probes also passed with a fake snapshot. See [the scope, results, and APK digests](android-personal-safety-batch.md). No real alarm, notification content, mic test, or Git push.

### 2026-12-12 T-083a/T-083b/T-084a: routine preview, resume, and Research

- Desktop candidate verified: 743/743 unit tests, 0 lint errors, signed Debug and AndroidTest APKs. Custom routines preview exact commands and use a single encrypted checkpoint; unclear in-flight actions are never resumed. Research shows the named provider and exact query before one approved send, then returns vetted indexed links only.
- [Manual iQOO smoke and exact artifact digests](android-preview-resume-research.md). No install, live provider call, microphone change, or Git push. Handset acceptance remains open.
