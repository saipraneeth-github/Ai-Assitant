# Functionality matrix

> Note: The table below captures the detailed 2026-12-04 audit baseline (464 JVM tests, 18 instrumentation tests). For subsequent Phase 1–9 features (`IR Lab`, `Commute Mode`, `Diagnostics`, `Daily Digest`, `GreetingSkill`, `LocalFileCrypto` AES-256-GCM encryption, `4-tab M3 Expressive UI`, and updated JVM test counts), see [`docs/PROGRESS.md`](PROGRESS.md).

Statuses apply to the named scope. A JVM pass establishes behavior under test doubles and fixtures. A phone pass establishes only the Android boundary exercised by that test.

## Verification recorded on 2026-12-04

- JVM reports total 464 tests with zero failures, errors or skips.
- Android lint completed with zero errors.
- Both APKs built and updated in place on the iQOO 12, Android 16 (API 36).
- Android instrumentation returned `OK (18 tests)`. It covered all six screenshot requests
  in the production skill list, the WhatsApp action and package, correction persistence,
  call and navigation intents, undo, DAO behavior and Room migration.
- Two on-device recognition fixtures returned `OK (2 tests)` in 5.497 s on the installed
  Telugu and Odia packs. Assertions checked reference phrases in the transcripts.
- A separate Android intent dry run returned `Status: ok` for
  `com.whatsapp/.contact.ui.picker.ExternalShareContactPicker` and exited before choosing a chat.
- The live Gemma run completed four tests with two failures. The shopping-list query and
  English/Odia/Bengali translation assertion passed. The forced timer revision returned no
  accepted 300-second proposal, and the reminder follow-up reached the generic no-match response.
- API 36 reported MyAssistant as the selected assistant. An injected voice-assist key from Home
  did not foreground the app. `cmd voiceinteraction show` was rejected because ADB shell lacks
  `ACCESS_VOICE_INTERACTION_SERVICE`. An explicit assist activity intent returned `Status: ok`
  without a recognizer-ready event. Physical button and microphone tests are still pending.

| Feature | Status and scope | Failure mechanism or implementation | Verification |
|---|---|---|---|
| Typed turns, state, cancel, confirmation and permissions | Covered | Direct-user origin and expiring approval controls | OrchestratorTest, ToolGoldenTest |
| Rule routing | Covered | Equal highest scores now ask for clarification and record an ambiguity | CommandReliabilityTest, ToolGoldenTest |
| Gemma proposal routing | Flaky on phone | Existing flat JSON schema, allowlist, slot validation, one revision and policy. Runtime failed two model-only fixtures | LocalIntentFallbackTest, ToolGoldenTest. Live LocalIntentPhoneTest passed shopping and failed timer revision and reminder |
| Tool policies and action log | Covered by tests | Disabled tools are gated, policy clamps sensitive actions, router exceptions and ambiguity produce payload-free failure rows | ToolPolicyStoreTest, ActionLogSchemaTest, UndoSkillTest |
| Chat, local context and contextual web requests | Broken in prior baseline | Sentinels obey the lookup toggle. Queries use the current utterance. Six most recent turns in local prompt | OfflineAnswerTest, CommandReliabilityTest |
| Saved chat and history UI | Unverified on current build | Session persistence and rehydration | Create chat, reopen from History after relaunch, delete test chat |
| Explicit command corrections | Added | App-private DataStore, exact phrase, approval, regular routing, replace and forget | CommandReliabilityTest, CommandRoutingPhoneTest |
| Personal memory and preferences | Covered by tests | Explicit recall and editing, background preference extraction, saved app and places | PersonalMemoryStoreTest, PersonalMemoryManagerTest, RoutineSkillTest, PlacesCodecTest |
| Time-based activity patterns | Added | Repeated note/reminder activity on three distinct days, read-only | CommandReliabilityTest |
| In-app microphone, RMS and Use transcript | Covered by mocks | First final phrase by default. Dictation stitching remains selectable. Explicit finish, timeout and cleanup | SpeechSessionTest, OrchestratorTest, OfflineSpeechLocaleTest. Live capture pending |
| Telugu/Odia recognizer packs | Pass on two phrase assertions, accuracy unverified | Historical sample discrepancies noted in Dec-03 baseline | IndicSpeechRecognizerTest and on-device InterpreterLanguagePhoneTest `OK (2 tests)`. Broader accuracy sampling pending |
| Offline TTS and Indic voices | Covered by mocks | Installed voices, locale selection, streaming, voice audio decoding | StreamingSpeechTest, OfflineSpeechLocaleTest, IndicVoiceAudioTest. Live playback pending |
| Interpreter and translation | Flaky in historical Bengali run | Serialized turns and verification of expected output script | InterpreterSessionTest, LocalTranslatorTest, InterpreterLanguagePhoneTest |
| Default assistant and headset voice shortcut | OS selection verified | VoiceInteractionService routes compatible headset assist gestures | iQOO 12 API 36 settings query. Physical press under Home/lock pending |
| Foreground and legacy media button | Covered by inspection | Shared key acceptance and debounce. OS delivers according to active playback ownership | scripts/check-headset.ps1. Physical delivery with competing playback pending |
| Bluetooth microphone routing | Covered by inspection | Route activation wait with fallback and release before TTS | scripts/check-headset.ps1. Live route and interruption tests pending |
| Widget and Quick Settings tile | Unverified on current build | User-initiated launch | Add widget/tile, tap from Home and verify one listening session |
| Timer | Covered by tests | Parsed bounds and Android clock handoff | DurationParserTest, TimerSkillTest, ToolGoldenTest |
| Alarm | Covered by tests | Time validation and clock handoff | TimeParserTest, AlarmSkillTest. Live clock UI pending |
| Reminders, agenda and status | Covered by tests | Time/task parsing, persistence, exact/inexact delivery and schedule queries | ReminderParserTest, ReminderAgendaTest, DaoTest |
| Reminder reboot, notification, spoken reply and postpone | Unverified on current build | Alarm receiver, boot reschedule, reply activity | Schedule scratch reminder, test denied posting, notification, spoken response, snooze and reboot separately |
| Calendar draft | Unverified on current build | OS calendar insert handoff, confirmation | Ask for a scratch event, review title/time in calendar, back out |
| Notes and undo | Covered by tests | Persist and undo action log row by ID | NoteParserTest, UndoSkillTest, DaoTest |
| Lists and shopping | Covered by tests | Add, remove, clear, remaining and shopping read | ListParserTest, ShoppingTripTest, LocalIntentPhoneTest |
| Personal search | Covered by tests | Local notes, reminders and saved memory | PersonalSearchSkillTest |
| Capture note plus reminder | Covered by tests | Validated extraction and tool dispatch | CaptureSkillTest |
| Write, rewrite and clean up last note | Covered by tests | On-device model and explicit saves | WriteAssistSkillTest |
| Calling and contact lookup | Covered by tests | Resolved contact, number selection and call confirmation | CallParserTest, ContactMatcherTest, DirectCallPhoneTest |
| SMS drafts and confirmed carrier SMS | Covered by tests | Separate review and permission paths | SmsParserTest, ToolGoldenTest. Test recipient needed for carrier delivery |
| WhatsApp contact draft and chat search | Broken in screenshot | Explicit search and dictation punctuation, contact resolution and confirmation | PersonalCommandsTest, CommandReliabilityTest, CommandRoutingPhoneTest, WhatsAppLaunchTest |
| WhatsApp group handoff | Broken in screenshot | Group commands avoid phone contacts, package-scoped share after review | CommandReliabilityTest, CommandRoutingPhoneTest. Check recipient picker on installed WhatsApp |
| WhatsApp replies | Covered by tests | Approved notification reply targeting | WhatsAppReplyTest. Live recipient check pending |
| Active notifications | Broken in screenshot | Polite request reaches NotificationSkill and uses OS access state | CommandReliabilityTest, CommandRoutingPhoneTest. Grant and revoke live access on a test device |
| App launch | Broken in screenshot | Exact identity launches. Inferred app needs approval | CommandRoutingPhoneTest and handoff checks |
| Flashlight and volume | Covered by parser/mock tests | Camera/audio adapters and permission errors | DeviceParserTest, BriefingAndRoutinesTest. Actual torch and volume pending |
| Navigation, saved places and app handoff | Covered by tests | Target resolution and Android mapping intent | NavigationParserTest, PlacesCodecTest, NavigationSkillTest |
| Media playback and search | Covered by parser/mock tests | Player intent and active media controls | MediaParserTest, RoutineSkillTest. Installed player compatibility pending |
| Routines and daily briefing | Covered by tests | Step-level responses and optional weather approval | RoutineSkillTest, BriefingAndRoutinesTest |
| Calculator and conversion | Covered by tests | Local arithmetic, bounded model extraction and deterministic conversion | OfflineAnswerTest, UnitConvertSkillTest |
| Weather | Covered by parser/mock tests | Mode, credentials and weather gating | WeatherParserTest, BriefingAndRoutinesTest. Live endpoint pending |
| In-chat search, providers, offline setting and browser handoff | Covered by fixture/mock tests | Approval, provider fallback and no outbound query when disabled | WebApprovalTest, InChatWebTest, GeminiResponseParserTest, BraveSearchParserTest, ProgrammableSearchParserTest, PrivateSearchChainTest |
| Article, Wikipedia, share target and clipboard summary | Covered by fixture/mock tests | Source extraction, local summary and foreground clipboard gating | ReadabilityExtractorTest, TextRankTest, PrivatePipelineTest, ClipboardSummarizeSkillTest, InChatWebTest. Live share activity pending |
| Model catalog, import, verification, unload and benchmark | Covered by tests | Model state machine and bounded runtime | ModelCatalogTest, ModelManagerTest, LiteRtLlmEngineTest, GateLTest. BackendBenchmarkTest on phone |
| Settings, language and storage display | Partially covered | DataStore, settings restoration and storage capabilities | CommandRoutingPhoneTest, OfflineSpeechLocaleTest. UI persistence and storage display pending |
| Database/schema migration | Covered by tests | Room schema and migration | ActionLogSchemaTest, MigrationTest, DaoTest |
| Smart-home opt-in and debug echo | Covered for the gate only | Smart-home eligibility gate and debug build registration | SmartHomeGateTest. External device integration pending |

## Headset and live microphone procedure

1. Connect the phone over USB. Pair the headset in Android settings and select MyAssistant as the digital assistant. In Voice & language, select command capture and an installed Android recognition language.
2. Run `.\scripts\check-headset.ps1 -Adb 'C:\Program Files\platform-tools\adb.exe' -Mode State`. Confirm device state and the assistant component.
3. Leave the phone on Home and run the same command with `-Mode Physical -Seconds 18`. Press the headset's assistant gesture once. After listening starts, say “What is one plus one?” Check one system assist session, recognizer ready, final transcript, spoken answer and route release. Inspect the route sampled during capture.
4. Repeat on lock screen and while music is playing. Check music controls in the player and that playback returns to its usual route after the turn. Repeat while disconnecting Bluetooth during capture and while cancelling from the UI. Repeat with the Bluetooth permission denied and with only the phone microphone. Device-side microphone selection additionally needs a proximity test with the phone and headset separated.
5. Run `-Mode Injected` for a synthetic Android voice-assist key and `-Mode System` to request a
   session from Android's active assistant service. Use the physical result to establish headset
   event delivery.

The script emits counts and route categories. It omits notification content, transcripts, Bluetooth addresses and raw system dumps.

## Repeat the automated checks

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
adb -d install -r app/build/outputs/apk/debug/app-debug.apk
adb -d install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -d shell am instrument -w -e class com.example.myassistant.skills.CommandRoutingPhoneTest com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner
```

JVM reports are under `app/build/test-results/testDebugUnitTest` and lint writes
`app/build/reports/lint-results-debug.txt`. The phone test checks the production skill list
with synthetic commands, intercepts the WhatsApp share intent and exercises real DataStore.
