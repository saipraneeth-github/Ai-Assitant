# TASKS

### SA-21 Device checks and corrections

- [x] Exercise Talk, Live Voice and CPU/GPU switching on I2220. Record the failures in [SA-21](SA-21.md).
- [x] Check corrected scale answers, retained match date, safe award fallback and resumable translation on 838F5CFF.
- [ ] Repeat owner microphone and speaker checks on the corrected APK. Verify automatic mixed-language switching separately.

### SA-20 Indian English and answer quality

- [x] Build Preview BEBBE123 and check per-request sampling and Indian English correction rules with unit tests.
- [x] Verify BEBBE123 and the currency correction in A005D47A on I2220. See [phone checks](SA-20.md).
- [ ] Verify the owner's live microphone and speaker, and investigate background translation timeouts.
- [ ] Evaluate trained weights separately on held-out Indian English speakers and assistant questions.

### SA-19 Spoken cricket questions across turns

- [x] Repair common cricket transcription errors, guard team and award context, and exercise synthetic audio on the phone. See [SA-19](SA-19.md).
- [ ] Check the owner's microphone, accent and speaker playback, and compare facts with a dated scorecard.

### SA-18 Cricket speech and search relevance

- [x] Check ODI transcript repair, fixture filtering and natural speech text without ordinal labels. See [SA-18](SA-18.md).
- [ ] Verify microphone capture and audible playback of the owner's cricket questions.

### SA-17 Live answers and long turns

- [x] Verify match updates, context separation, and spoken web points in automated checks.
- [x] Verify multi-part Telugu to Odia, number preservation and recovery after a failed part.
- [ ] Listen to live playback and review meaning with native speakers. See [SA-17](SA-17.md).

### SA-16 Shortcut and translator follow-up

- [x] Select Preview as default with owner approval. Check Talk, Power, simulated headset events and interpreter. Support Preview in both Indic pack installers.
- [ ] Verify the physical headset and resolve the separate hands-free long-press route on iQOO. See SA-15-PHONE.md.

### SA-15 Candidate 72C113CA

- [x] Install in place, verify hashes and run isolated phone regression tests. Record the evidence in SA-15-PHONE.md and the release workbook.
- [ ] Recheck quiet voice, contact names, news playback, physical devices, live approvals, locked delivery, accessibility and endurance. Complete outstanding workbook rows before release.

### SA-14 Architecture review and phone verification

- [x] Trace cross-package behavior and document the release risks in SA-14-ARCHITECTURE.md. Preserve historical phone results and add a separate AA031567 run with 223 checks.
- [x] Resolve ambiguous direct IR targeting and prevent silent macro loss. Test R001–R005 with disposable fixtures.
- [x] Review transient clipboard handling, failed model release, parent tool permissions and compound list parsing under R006–R009.

### SA-12 / SA-13 Review and IR

- [x] Review all ten packages twice by risk area, run the full JVM suite and lint, and record the follow-up reruns in SA-12-REVIEW.md.
- [x] Add Flipper capture preview, individual test selection, safe import, shared macro targeting, provider size limits, reference model verification and isolated reminder recovery.
- [ ] Install AA031567 in place and complete SA-12-REVIEW.md device checks including appliance confirmation and the selected Gemma file checksum.

### SA-11 Phone regressions from Preview 2DC92286

- [x] Implement fixes for J008, J164, J106, J133 and the J084 label. Assemble Preview and pass the focused JVM checks.
- [ ] J008, J164, J084. Verify Back from Memory and Tools, offline help, and the IR emitter label on the updated I2220 build.
- [ ] J106. With an empty test shopping list, add milk and rice together, remove milk and read back rice alone.
- [ ] J133. With a known empty clipboard, ask to summarize it while focused. Repeat with synthetic text and check background refusal.

- [x] DEV-01 Install project-local Astra completion checks and verify the pinned source.

Legend: [ ] todo · [~] doing · [x] done · [HUMAN] owner-only · ⚠ verify first
Rule: do tasks in ID order within a phase. A task needs its `Deps` done.

> **Build-verification note (2026-11-28):** the Arena sandbox has no Android SDK and cannot reach
> Google/Maven Central, so `assembleDebug`/`testDebugUnitTest` could not be run here. Tasks marked
> `[x]` below had their pure logic compiled and unit-tested with a standalone Kotlin 2.4.21 compiler
> (see docs/PROGRESS.md). The owner must still run the Gradle commands in AGENTS.md on their machine
> and the one-line manual phone test before treating a task as fully Done.

## Reliability overhaul

### SA-10 Voice routing, readout and motion

- [x] Anchor hands, route isolated mic HRV locally, allow longer pauses and speak search excerpts.
- [ ] Confirm real recognition and audible news playback in both modes on the iQOO.

### SA-09 Voice mascot redesign

- [x] Redraw the full and compact mascot. Check motion on the iQOO and all five overlay states at three sizes.

### SA-08 Ordered assistant upgrades

- [x] 1. Private email review, priority, local summaries and approved drafts.
- [x] 2. Resource-aware model settings.
- [x] 3. CPU and GPU comparison and recovery.
- [x] 4. Compact older conversation details.
- [x] 5. Optional upcoming meeting and reminder briefing.
- [x] 6. Five additional mascot reactions.
- [x] 7. Separate presentation and coordination responsibilities.
- [ ] Verify on hardware before release.

### SA-07 Chat email alerts and mascot cues

- [x] Add a count-only email command and an opt-in Chat watch using Android notification events.
- [x] Add lightweight mail, search, music, clock and retry cues in the existing mascot.
- [ ] Verify real app notification categories, pause/lock, visual clarity, frame timing and RAM on the iQOO.

### SA-05 Development and local text skills

- [x] Install LiteRT-LM and Android design guidance for repository agents.
- [x] Add explicit local text summary and key point commands to the existing writing tool.
- [x] Verify both commands in Preview with the local model installed.

### SA-04 Preview microphone, model switching and headset checks

- [x] Confirm Bluetooth input on the iQOO from the active recording device and verify route release after a turn.
- [x] Add separate load, generation and release signals to the Preview-only CPU/GPU check. Identify which operation stalls.
- [x] Check background CPU selection and preference retention in JVM tests and repeat a foreground CPU-to-GPU switch on the iQOO.
- [x] Compare the same normal and reduced-volume English phrases with an unprompted silence control after conditioning.
- [x] Compare unsplit local Telugu recognition with a pause-separated, known-order Telugu/English test. Keep the experimental result out of the action router.
- [ ] Verify background CPU selection on real hardware, test very quiet speech across more distances, and evaluate natural mixed turns with unseen names, negation and numbers before considering automatic switching.

### SA-03 Preview chat and real microphone checks

- [x] Compact message controls, retire stale voice recovery cards from the visible timeline, use the Preview default name and handle exact current-field echoes locally.
- [x] Test normal and quieter synthetic speech through the physical microphone with dispatch disabled. Normal speech matched twice. Reduced levels timed out twice.
- [x] Verify compact chat controls, draft editing and removal of resolved microphone warnings on the iQOO. Check search, deletion of a scratch chat, and Project B-only retrieval.
- [ ] Investigate low-level speech onset without automatically recording a second turn or accepting background noise.

### SA-02 Round two Preview integration

- [x] Apply voice v2, memory v3 and the UI-only dashboard together. Keep the optional engine telemetry patch out of this batch.
- [x] Verify the combined Debug build, JVM regression suite and lint. All 848 tests passed. Lint passed after fixing the dashboard state read.
- [x] On the iQOO Preview, verify synthetic speech, encrypted scratch storage, denied mic recovery, duplicate feedback, Chats first and Saved facts last, and Engine at 130% font size.
- [ ] Check mixed-language speech and no silent rerecord after real capture. Investigate the interrupted automated CPU-to-GPU run. See SA-03 for quiet speech and Project B-only retrieval.

### SA-01 follow-up: Preview backend preference

- [x] Add Preview-only opt-in persistence, separate selected/active status, and a startup failure guard. Windows Preview build, lint and JVM coverage passed.
- [x] On the iQOO, verify actual GPU after an opted-in Preview restart and CPU selection after an opted-out restart. Restored Remember off.


### [x] T-091 Record TensorFold architecture lessons

- [x] Map the upstream and Android branch findings to Jarvis, with [sources, checks and a proposed iQOO experiment](tensorfold-architecture-notes.md).

### [x] T-090 Voice readiness, contextual reminders and Today

- [x] Show capture readiness on Talk and Live Voice, and check Telugu command onsets before accepting a result.
- [x] Confirm ordinal reminder edits against the original occurrence and current tool setting.
- [x] Add a local Today summary and typed result cards, and reuse the committed encrypted chat snapshot.
- [x] Verify the main project and isolated preview. See [checks and limitations](android-today-and-followups.md).

### [x] T-089 Reminder safeguards and Assistant navigation

Owner-requested follow-up to the app review. Keep T-088e open for speech and release work.

- [x] Scope bulk deletion by day or status, protect changed rows and confirm Memory deletions.
- [x] Record trigger time and notification requests, migrate existing data and answer immediate time questions.
- [x] Preserve multilingual routines and macros, reject ambiguous macro matches and count commands sent.
- [x] Simplify Assistant controls, add Tools, open Memory on Chats with Saved facts last and provide recovery actions for speech errors.
- [x] Verify the isolated phone build, debug tests and lint. See [phone checks](android-reminder-ui-checks.md).

### [~] T-088e Reported routing fixes and production verification

- [x] Reproduce and repair historical-price follow-ups, contact lookup, settings status, weather, and scoped privacy/authorization failures with synthetic fixtures.
- [x] Build and update Debug in place. Record per-suite handset results and direct Settings, navigation, microphone, and share checks.
- [x] Verify the saved Show Quick actions toggle on the phone (off, on, Talk still available).
- [x] Verify a reply appears once after closing and reopening Assistant during generation on iQOO; unit-test cancellation on a deliberate chat switch.
- [x] Reproduce the working English setup in a [private debug install](private-english-setup.md). Verify startup, restart, saved pipeline and synthetic English routing. Owner confirmed live Talk on Jarvis Preview.
- [x] Recheck pending-approval transcript editing and the forced Whisper Tiny fallback on two fresh synthetic commands. Verify three local Gemma routing cases in the foreground.
- [x] Bound [voice retries](voice-recovery.md), clear decoded interruption audio and test simulated permission recovery. Record CPU, GPU and background timing in [benchmarks](benchmarks.md).
- [x] Check installed Preview identity, signature and source handoff readiness. Record [release blockers](android-production-verification.md).
- [ ] Compare the historical Tiny miss with live short, quiet and mixed-language speech. Finish representative peripheral and permission recovery checks.
- [ ] Verify a signed production-equivalent clean install and supported upgrade on a disposable profile; verify the actual delivery track and SMS policy if Google Play is chosen.

### [x] T-088d App-wide Android UI refresh

- [x] Unify main navigation, page headers, and the light and dark palettes.
- [x] Group Memory, Settings, and Engine controls. Simplify IR Lab and keep sweep actions visible.
- [x] Build the APK, pass JVM tests and lint, and install on the I2220.
- [x] On the phone, open all main tabs, all Settings sections, Translate, and all IR Lab sections.
  Focus the Assistant composer, check Back from Translate, and verify Start sweep is visible.
- [ ] Follow-up device coverage: repeat at a larger font scale and verify Stop and Device
  responded stay visible while a live sweep scrolls. Coordinate the appliance check with T-088c.

### [~] T-088c Flipper Jr IR device discovery

- [x] Package supported profiles with their licenses and include saved and imported remotes
  in Power and Volume Up sweeps.
- [x] Track the exact waveform and stop on a sustained camera response or a manual mark.
  Offer a second command where available and add the named device only after approval.
- [x] Build and install the debug APK on the I2220. Run lint and the JVM discovery checks
  for each catalog category and for cancellation after an optical match.
- [ ] On an IR-capable phone, aim at a TV and frame its status lamp or picture in Sweep.
  Enable Camera auto-stop, start Power sweep, verify the candidate holds when the TV responds,
  then test another button and save a name. Repeat with camera permission denied using
  Device responded. Repeat on a non-TV appliance with a known compatible IR remote.

### [~] T-088b Confirmation, speech privacy, and Maps alerts

- [x] Restrict approvals to complete phrases, restore SMS readback, keep Android speech
  on-device, and remove transcript logging.
- [x] Deliver Maps delays through a private notification channel, handle failed directions
  handoffs, and check actual English speech availability in the Engine tab.
- [x] Build the debug APK, run the JVM suite including changed-command approvals, and run lint.
- [ ] On a phone with a test recipient, request a carrier SMS by voice. Verify that the assistant
  reads the exact message and last four digits. Reply with a different request, then say “no.”
  The original action should stay unapproved and then cancel.
- [ ] Check that the Engine tab distinguishes Android on-device recognition from the Moonshine
  command pack. Check “traffic ahead” during Maps navigation with notification access granted,
  then try a destination with Maps disabled and without a browser. Check that the app reports
  the handoff failure.

### [~] Phase 1 · Shared speech recognition
Verify the bundled Silero detector, foreground capture and local decoding on the phone.
The app runs speech recognition on-device. Live microphone verification still covers
multilingual accuracy, model availability, interruption, and recovery.

### [~] T-088a Speech capture and offline recovery audit
Accept: notification Stop releases the active microphone, English command recovery reuses the
recording, and Android on-device recognition remains available with Wi-Fi enabled.

- [x] Run JVM regression tests and the I2220 microphone and speech fixture checks.
- [ ] Tap the Assistant mic, stop capture from its notification, and tap the mic again.
  Repeat in AI Chat and verify a spoken command in airplane mode.

### [~] T-088 Command execution, correction memory and voice reliability
Accept: the six reported WhatsApp and notification phrases route correctly through production
skills. Group drafts use the recipient picker after approval. Exact phrase corrections replay
through normal policies. Capture modes, route cleanup and failure reporting pass automated tests.
The full feature inventory and live headset verification are tracked in
[FUNCTIONALITY_MATRIX.md](FUNCTIONALITY_MATRIX.md).
AI Chat follow-up phone check: in English (India) and Dictation mode, tap the mic and
say a sentence in two parts with a short pause. Both parts should appear in one chat message.
On a missed capture, the chat should show the same retry message that the app speaks.

## PHASE P0: Skeleton

### [x] T-001 Project skeleton
Deps: none · Files: gradle/libs.versions.toml, app/build.gradle.kts, AndroidManifest.xml, MyAssistantApp.kt, ui/MainActivity.kt
Do: Compose app, minSdk 31, package layout from plan.md §5.3, manifest from File 13, version catalog from File 12 (bump to latest stable after verifying).
Accept: `assembleDebug` passes; the app opens a blank Compose screen on the phone.
Test: install, launch, no crash.

### [x] T-002 Core contracts + starter code
Deps: T-001 · Files: core/*.kt (copy from File 14), skills/TimerSkill.kt, tests from File 15
Do: add the files as provided; fix compile errors only; do not redesign.
Accept: `testDebugUnitTest` passes (DurationParserTest, TimerSkillTest, OrchestratorTest).

### [x] T-003 Secrets + permissions helper
Deps: T-001 · Files: app/build.gradle.kts (buildConfigField), data/Secrets.kt, ui/PermissionGate.kt
Do: read `GEMINI_API_KEY` and `SEARCH_API_KEY` from local.properties into BuildConfig (empty default). Compose helper `rememberPermissionRequester(permission, rationale)`.
Accept: build works with no keys present; permission rationale dialog appears, and denial doesn't crash.

## PHASE P1: Voice I/O

### [x] T-010 AndroidSttEngine
Deps: T-002, T-003 · Files: voice/AndroidSttEngine.kt
Do: implement `SttEngine`. If API ≥ 33 and `SpeechRecognizer.isOnDeviceRecognitionAvailable()`, use `createOnDeviceSpeechRecognizer`; else use `createSpeechRecognizer` and expose `usingCloudRecognizer=true` so the UI can warn. Map error codes to `SttFailure`. Suspend via `suspendCancellableCoroutine`; destroy the recognizer on cancel. ⚠ verify the on-device APIs and the error constants.
Accept: returns text for clear speech; returns NO_MATCH for silence; NO_PERMISSION when RECORD_AUDIO is denied; cancel() stops cleanly.
Test: tap Talk, say "hello world" → text shows on screen.

### [x] T-011 AndroidTtsEngine
Deps: T-002 · Files: voice/AndroidTtsEngine.kt
Do: implement `TtsEngine`. Init lazily and await readiness. `speak()` suspends until the utterance finishes (UtteranceProgressListener). `stop()` flushes. Chunk text > 3500 chars by sentence (the engine has a length limit).
Accept: speaks short and long text; stop() interrupts; if TTS is unavailable it returns without crashing.

### [x] T-012 Orchestrator wired to UI
Deps: T-010, T-011 · Files: AppContainer.kt, ui/AssistantScreen.kt, ui/AssistantViewModel.kt
Do: AppContainer builds stt/tts/router/orchestrator. UI: big Talk button (acts as a cancel toggle), state label, transcript list (Heard/Responded events), key-points and sources area. Temporary `EchoSkill` ("echo …") for testing.
Accept: say "echo hello" → hears "hello" back; the button cancels mid-listen or mid-speech.

### [x] T-013 Permission events
Deps: T-012 · Files: ui/AssistantViewModel.kt
Do: on `Event.PermissionNeeded` show the permission prompt, then offer "try again".
Accept: with the mic permission revoked, Talk triggers the prompt and works after granting.

## PHASE P2: Daily utilities
For every skill: first add rows to docs/SPEC_INTENTS.md, then a pure parser with tests, then the Skill.

### [x] T-020 Register TimerSkill
Deps: T-012 · Files: AppContainer.kt
Accept: "set a timer for 5 minutes" and "timer for 1 hour 30 minutes" start the system timer; the spoken reply confirms the duration.

### [x] T-021 AlarmSkill
Deps: T-020 · Files: nlu/TimeParser.kt, skills/AlarmSkill.kt
Do: parse "6:30", "6 30 pm", "7 am", "half past six", "tomorrow at 7". Use `AlarmClock.ACTION_SET_ALARM` with EXTRA_HOUR/MINUTES/MESSAGE/SKIP_UI.
Accept: unit tests for 12 time phrases; "wake me at 6:30 am" creates an alarm.

### [x] T-021a Alarm day-scope guard

PC build and fake-Clock routing tests passed. Dated or repeating commands do not hand off an undated alarm; report no alarm and suggest requesting a dated reminder separately. Protect the day from model rewrites. All four guarded alarm cases passed on the iQOO with a fake Clock adapter; no real alarms were set.

### [x] T-022 Room setup
Deps: T-001 · Files: data/AppDatabase.kt, data/{NoteEntity,ListItemEntity,ReminderEntity}.kt, DAOs
Do: entities: Note(id,text,createdAt), ListItem(id,listName,text,done), Reminder(id,text,triggerAt,fired). Export schema. ⚠ verify the Room + KSP versions.
Accept: DAO instrumented or in-memory unit test inserts and reads.

### [x] T-023 NotesSkill
Deps: T-022, T-012 · Accept: "note buy milk" saves; "read my notes" speaks the last 5; "delete my last note" removes it; the empty case says "You have no notes."

### [x] T-024 ListsSkill
Deps: T-022 · Accept: "add eggs to my shopping list", "what's on my shopping list", "remove eggs from my shopping list", "clear my shopping list" (confirm with PendingAction).

### [x] T-025 ReminderSkill
Deps: T-021, T-022 · Files: skills/ReminderSkill.kt, service/ReminderReceiver.kt, service/BootReceiver.kt
Do: parse "remind me to X at 6 pm / in 20 minutes / tomorrow at 9". Store in Room; schedule with AlarmManager; notification channel "reminders"; re-schedule on boot. Check `canScheduleExactAlarms()`; if false, fall back to an inexact alarm and tell the user. ⚠ verify the exact-alarm rules on Android 14/15.

### [~] T-025a Spoken reminders and replies

Accept “set a reminder for [task] in five minutes” and ask for a time when omitted.
At delivery, speak the task and offer Postpone or Close. On Android builds that allow
the active assistant to capture a brief background reply, accept voice after the announcement.
The notification's Speak reply opens the reply screen, where the user can speak or type a
new time. Check locked and unlocked delivery, rescheduling, and permission denial on the handset.
Ask for the task before saving a time-only reminder. Handle reminder history questions without
creating an alarm, reminder, or note. Rearm valid pending reminders after package replacement.
Accept: "remind me in 2 minutes to stretch" fires a notification with the text, even after the app is closed.

### [x] T-026 WeatherSkill
Deps: T-012 · Files: web/OpenMeteoClient.kt, skills/WeatherSkill.kt
Do: no location permission in v1. Use a "home city" setting (DataStore). Resolve the city via the Open-Meteo geocoding API, then the forecast API; speak the current temperature, conditions (map WMO weather codes), and today's high/low and rain chance. ⚠ verify the endpoints and parameters. Cache the last result for 30 minutes.
Accept: "what's the weather" and "will it rain tomorrow" work; offline → "I can't reach the weather service right now."

### [x] T-027 NavigationSkill
Deps: T-012 · Do: "navigate to X" → `google.navigation:q=X` intent, falling back to a `geo:0,0?q=X` intent. Accept: opens Google Maps navigation.

### [x] T-028 DeviceSkill
Deps: T-012 · Files: skills/DeviceSkill.kt
Do: flashlight (CameraManager.setTorchMode), volume up/down/max/mute (AudioManager), "open <app>" (match against launchable apps via PackageManager; requires the `<queries>` block in the manifest).
Accept: "turn on the flashlight", "volume up", "open Spotify" (or any installed app) all work; unknown app → "I couldn't find an app called X."

### [x] T-029 Settings store
Deps: T-001 · Files: data/SettingsStore.kt · Do: DataStore for mode, homeCity, ttsVoice, speechRate, geminiEnabled. Accept: values survive an app restart.

## PHASE P3: Calls, SMS, Bluetooth, triggers

### [x] T-030 ContactResolver
Deps: T-003 · Files: skills/ContactResolver.kt
Do: query contacts (name, number, type) via ContentResolver; normalize spoken names; fuzzy match (case-insensitive contains, then Levenshtein ≤ 2); return top 3 with scores; handle several numbers per contact ("mobile" preferred).
Accept: unit-tested scoring; a missing READ_CONTACTS permission throws `PermissionNeeded`.

### [x] T-031 CallSkill
Deps: T-030 · Do: "call NAME" → resolve → confirm → `ACTION_CALL`. If Phone permission is missing, request it after confirmation and resume the approved call once after grant. A denial cancels the call.
Accept: confirm yes → call placed without tapping Dial; no → cancelled; unknown name → helpful message. On the first call, grant Phone permission and verify the approved call resumes.

### [x] T-032 SmsSkill
Deps: T-030 · Do: "text NAME saying MSG" or a multi-turn flow ("text Mom" → "What should I say?" → dictation → read back → "Send it or edit?"). The final step opens an `ACTION_SENDTO smsto:` draft. v1 does not send silently (no SEND_SMS).
Accept: draft opens with the right recipient and body.

### [~] T-032a Confirmed carrier SMS

Say “Send an SMS to [contact] saying [message].” Show and read the exact message and
recipient, including the last four digits. Confirm before requesting SMS permission or
submitting to Android's default SMS SIM. “Text [contact] saying [message]” opens a draft.
Phone acceptance covers confirmation, denial, a device without a default SMS SIM, and delivery
to a test recipient. WhatsApp notification replies are covered by T-087a.

### [x] T-033 AudioSessionManager (Bluetooth)
Deps: T-012 · Files: voice/AudioSessionManager.kt
Do: `prepare()` picks a Bluetooth SCO/BLE communication device if present and calls `setCommunicationDevice`; `release()` clears it. Request BLUETOOTH_CONNECT lazily. Hook into the Orchestrator turn (prepare before LISTENING, release after IDLE). ⚠ verify the API and the device types.
Accept: [HUMAN] with a BT headset: the mic and spoken replies go through the headset; without one, nothing breaks.

### [x] T-034 Triggers: widget and Quick Settings tile
Deps: T-012 · Files: ui/AssistantWidget.kt (Glance or RemoteViews ⚠), service/AssistantTileService.kt
Do: both start `MainActivity` with an `ACTION_ASSIST_TRIGGER` extra that calls `onTrigger()`. Android restricts starting the mic from the background, so the activity must be visible.
Accept: tap the tile or widget → the app opens and listens.

### [x] T-035 Headset button trigger
Deps: T-033 · Do: MediaSession whose play/pause (or hook) callback triggers `onTrigger()` while the app is in the foreground. ⚠ Background behavior is limited; document the result in PROGRESS.md.

## PHASE P4: Web Q&A (online)

### [x] T-040 GeminiGroundedSearch
Deps: T-003 · Files: web/SearchProvider.kt, web/GeminiGroundedSearch.kt, test resource web/gemini_grounded_sample.json
[HUMAN]: run one grounded curl request per docs/PROMPTS.md §1 and save the response JSON as the test fixture.
Do: OkHttp POST to the `generateContent` endpoint with the `google_search` tool; parse SUMMARY and KEY POINTS from the text, plus groundingMetadata sources. Return null on HTTP 429, 5xx, or a timeout; never throw. ⚠ verify the endpoint, model name, tool field name, and response shape.
Accept: parser unit test passes against the fixture; the API key is read from BuildConfig; a blank key returns null.

### T-040 AMENDMENT (Gemini online)
- Parse Gemini's text with `SummaryStreamParser` (`feed(fullText)`, then `finish()`) instead of writing a second parser.

### [x] T-041 WebSkill + results UI
Deps: T-040, T-012 · Files: skills/WebSkill.kt, ui/ResultsPanel.kt
Do: match "search for / look up / tell me about / who is / what is / latest news on …" (score 0.3 to 0.7); follow the mode-switch order; the UI shows the summary, ranked key points (numbered), and tappable sources (Custom Tab).
Accept: "search for latest news on electric cars" → 2–3 spoken sentences, 3–5 on-screen key points, links open.

### [x] T-042 Google hand-off + connectivity
Deps: T-041 · Do: `openInGoogle(query, aiMode)` using a Custom Tab (⚠ verify the AI Mode URL parameter; fall back to plain search); a `ConnectivityChecker` (ConnectivityManager callback). Offline → friendly message plus a cached-summary lookup.
Accept: airplane mode → "I'm offline…"; Gemini failure → offers "Open in Google?" through a Confirm.

## PHASE P5: Local LLM + private pipeline

### [x] T-050 [HUMAN] Benchmark official samples (provisional — final default still pending, see D10)
Do: run Google AI Edge Gallery and/or the MediaPipe or llama.cpp Android sample unchanged. Record in docs/benchmarks.md: model, quantization, load time, prefill and generation tokens/sec, peak RAM, temperature after 5 runs, for one 1B and one 3B model.
Accept: the benchmark table is filled in; pick the runtime and model → write the decision in plan.md §3 (D10).

### [x] T-050b [HUMAN] Gate L: can OUR app load the model?
Deps: T-050 · Blocks: T-052 acceptance (not its start)
Do: (1) find the E2B model file on Hugging Face (litert-community or the Gemma org page); note exact file name, format
(.task / .litertlm), size, gated or not, licence. (2) Download it on the PC. (3) Find the current runtime library
(LiteRT-LM or MediaPipe LLM Inference) and its version; confirm in its docs that it supports this model family.
(4) Smoke test in T-052: load + one streamed sentence on the phone. (5) Read the licence and prohibited-use policy once.
Accept: PROGRESS.md records file name, runtime + version, licence, smoke-test result. If it fails, fall back to Gemma3-1B and note it.
Side-load: `adb push <file> /sdcard/Android/data/<package>/files/models/` ⚠ Android 16 may block this path; fallback:
`adb push <file> /data/local/tmp/` then `adb shell run-as <package> cp /data/local/tmp/<file> files/models/` (debug builds only).

### [x] T-051 ModelManager (REVISED, D11)
Deps: T-050 · Files: llm/ModelManager.kt, llm/ModelInfo.kt, MyAssistantApp.kt (onTrimMemory), data/SettingsStore (idleTimeoutMs)
Do: implement the contract in ARCHITECTURE §4.2. Side-loaded model file only; no download code or tokens in v1.
Decorator `llm` provides lazy load, idle unload (default 10 min), busy tracking, `preload()`, and `onTrimMemory()`.
Use a fake engine via `engineFactory` for tests. Idle timer uses `delay()` in the manager's scope; use the injected scope and a test dispatcher in tests.
Accept: unit tests with FakeLlmEngine: (a) first generate triggers load once; (b) unload fires after idle timeout; (c) no unload while generating;
(d) onTrimMemory at RUNNING_CRITICAL unloads when idle; (e) switchTo unloads the previous model; (f) verify() fails on a missing file.
Test: app shows "Model installed: yes/no" for E2B and the 1B model on a debug screen.

### [x] T-052 LlmEngine runtime implementation (REVISED, D11)
Implementation in place with LiteRT-LM Android 0.18.0, CPU text generation, and a model-test screen.
Verified on iQOO 12. Streamed output, cancellation, the next prompt, and memory release passed.

Deps: T-051, T-050b (library choice) · Files: core/LlmEngine.kt (from File A below), llm/<Runtime>LlmEngine.kt, test/.../core/FakeLlmEngine.kt
Do:
1. Add `core/LlmEngine.kt` exactly as in ARCHITECTURE §4.1.
2. Implement it for the runtime chosen in T-050b. Rules in §4.1 apply: Mutex-serialized, auto-load, `generateStream` is cold and cancellable,
   deltas not cumulative, errors wrapped in LlmException, 4k context cap, work on its own dispatcher. Convert the runtime's listener or callback API
   to a Flow with `callbackFlow` or `channelFlow` (⚠ verify the runtime's streaming and cancel APIs; if it cannot cancel mid-generation, discard tokens and hold the mutex).
3. Do not override `generate()`.
4. Add `FakeLlmEngine` to test sources (File E).
5. Add a debug screen: a text box, a "Generate (streamed)" button, live output, and a line showing load time, time to first token, and tok/s (computed as emitted-chunks ÷ time; label it approximate).
Accept: "Summarize in one sentence: <paragraph>" streams visible text within ~2 s of load; cancelling mid-stream stops output and frees the mutex;
unload frees RAM (`MemAvailable` rises); the prompt is rejected cleanly when too long; repeated back-to-back generations don't deadlock.
Test: debug screen, paste an article, watch it stream; record TTFT, tok/s, and footprint in docs/benchmarks.md (compare with the Gallery numbers).

### [x] T-052b SentenceChunker, SummaryStreamParser, streaming speech
Deps: T-011 (TtsEngine), T-002 (core); the real LLM is NOT required (use FakeLlmEngine) · Files: core/{SentenceChunker,SummaryStreamParser,StreamingSpeech}.kt, Orchestrator.kt (skip blank spoken), tests (Files B to F)
Do: add the files as provided, fix compile errors only, and add the blank-spoken tweak to the Orchestrator.
Accept: all tests pass, including "speaks first sentence before the stream ends" and "KEY POINTS never spoken".
Test: temporary debug button feeds FakeLlmEngine's scripted text through `speakStream` into the real TTS; the first sentence is heard before the "generation" finishes.

### [x] T-053 ReadabilityExtractor
Deps: T-001 · Files: web/ReadabilityExtractor.kt · Do: OkHttp fetch (UA string, 8 s timeouts, 2 MB cap, follow redirects) → Readability4J → title + clean text; fallback to Jsoup `body().text()`. ⚠ verify the Readability4J coordinates.
Accept: unit tests with 2 saved HTML fixtures yield the article text without navigation boilerplate.

### [x] T-054 TextRank
Deps: T-001 · Files: web/{SentenceSplitter.kt, TextRank.kt}
Do: split sentences (handle "Dr.", "U.S.", decimals); build a similarity graph from TF-IDF-style word overlap; PageRank iteration (damping 0.85, ≤ 30 iterations); small boosts for position (first 3 sentences), digits, and capitalized entities; return the top N in original order, plus a score list for ranking.
Accept: unit tests: a deterministic output on a fixture; handles empty and 1-sentence input.

### [~] T-055 PrivatePipeline
Deps: T-052, T-053, T-054 · Files: web/PrivatePipeline.kt
Do: `summarizeUrl(url)` and `answer(query)` (needs a search provider): fetch → extract → TextRank top ~10 sentences (≤ 800 tokens) → LLM with prompt PROMPTS §2 → parse SUMMARY and KEY POINTS → `WebAnswer` with the source URL. Every step has a timeout and a graceful failure.
Accept: a news URL → summary plus key points in under ~20 s on the phone; the benchmark is recorded.

Wave 2 / Agent C (2026-11-28, sandbox): code complete per the amendment below — preload-before-fetch,
3 s "Working on it." watchdog, 8 s fetch, TextRank ≤ `maxPromptTokens` (800), `generateStream` +
`speakStream` + `SummaryStreamParser`, one format retry then top-2 TextRank fallback, engine-failure
fallback, model-missing message, zero Gemini references. FakeLlmEngine tests green (309/309 harness).
Remaining for [x]: the <20 s on-phone benchmark (owner defers handset tests until implementation ends).

### T-055 AMENDMENT (private pipeline)
- Use `ModelManager.llm.generateStream` + `speakStream` + `SummaryStreamParser`; return `AssistantResponse(spoken = "", display = summary, keyPoints, sources)`.
- Call `modelManager.preload()` as soon as a summarize or private-web intent is matched, before fetching.
- Say "Working on it." through TTS if load plus fetch has taken more than ~3 s without output.
- TextRank budget is a parameter `maxPromptTokens` (default 800). Tune it after the 2,000-token benchmark (docs/benchmarks.md).
- Format-stability guard: if the parsed result has an empty summary, retry once with temperature lowered; if it is still empty, speak the first 2 TextRank sentences.

### [~] T-056 Share target + "summarize clipboard"
Deps: T-055 · Files: ui/ShareActivity.kt, manifest intent filter (`ACTION_SEND`, text/plain) · Accept: share a link from Chrome → the assistant summarizes it and speaks the result; "summarize clipboard" works for text or a URL.

Wave 2 / Agent C (2026-11-28, sandbox): code complete — `ShareActivity` + manifest `ACTION_SEND`
filter, `ClipboardSummarizeSkill` (window-focus guarded via MainActivity, empty-clipboard message,
URL or plain text). Remaining for [x]: Share Sheet + clipboard checks on the phone.

### [~] T-057 Search link providers and local summaries
Deps: T-055, T-029 · Files: web/{ProgrammableSearch.kt | BraveSearch.kt}
[HUMAN]: check whether you can create a Programmable Search key; otherwise use Brave.
Accept: after approval for a configured search provider, use snippets and links as inputs for a
local summary. Both provider clients, parsers, and key wiring are implemented. T-055 owns article
fetch and local synthesis. Live fixture captures and iQOO validation are pending.

Wave 2 / Agent C (2026-11-28, sandbox): WebSkill now synthesizes approved private-provider hits
through PrivatePipeline when the model is installed (snippet-card fallback otherwise); Wikipedia
and Gemini paths unchanged. Remaining for [x]: [HUMAN] key choice + live fixtures + iQOO validation.

## PHASE P6: v1 polish

### [~] T-060 Settings UI

The Material 3 navigation separates Assistant, Settings, and Model. Settings includes home
city, offline voice controls, and model idle-unload timing. Internet lookups remains accessible
from the app header. Deferred phone check: save a home city and idle timeout, restart, then
verify the saved values and a weather approval for the saved city.
### [ ] T-061 [HUMAN] Benchmarks + 1-hour battery/RAM session · Accept: docs/benchmarks.md complete.

- [ ] Run the [iQOO baseline](tensorfold-architecture-notes.md#first-experiment-on-the-iqoo) for cold and warm Gemma turns, long-chat recall, cancellation and background recovery before changing the runtime.
### [x] T-062 README + NOTICE · Accept: README setup (keys, models, build); NOTICE lists every third-party library and license.

Agent G: README refreshed (Waves 1-3 features, keys, adb-push model, build/test/lint, privacy); NOTICE
now maps 100% of libs.versions.toml (added test-only androidx.test + org.json + coroutines-test, build-time
AGP/Kotlin/Room-compiler, side-loaded Gemma model note) with a coverage checklist. SA-06 checked all 25 current library aliases, added direct Media3 attribution, and completed the first Preview build and lint with zero errors.

## Personal assistant roadmap

### [ ] T-080 Reliable call confirmation and typed local tools

Duplicate-contact phone check: create two test contacts named Alex with different mobile numbers,
say “call Alex”, choose “option two”, verify its number ending in the options, then say “no”.

Accept: Say “call Amma” and wait for the assistant to finish asking. Let it miss the first
reply, then say “yes.” It should place the call once after Phone permission is granted.
Repeat with “no” to verify cancellation. After two misses, Tap Talk can resume
for up to 45 seconds from when the confirmation was created. A standalone “yes” must never
start a web search. Verify rules still bypass Gemma and the JSON tool path works on iQOO 12.

### [~] T-081 Action history, policies, and everyday tools

Add a local action history containing operation type, time, and outcome. Keep contacts and
message bodies out of it. Start undo with assistant-owned notes and reminders. Give each tool
an automatic, ask-first, or disabled policy, with calls and destructive actions requiring review.
Build a golden command set and extend support to calendar, calculator, unit conversion,
share and clipboard, focus sessions, and device controls with Android's standard APIs.
Use tools or sourced data for weather, currency, news, sports, stocks, and Wikipedia. Measure
accuracy before considering LoRA. Add consent-based recording of synthetic or redacted failures.

Wave 2 / Agent B (2026-11-28, sandbox): Room v2 (`action_log` PII-free + `tool_policies`, explicit
`MIGRATION_1_2`, exported `2.json`), transactional note/reminder creation + `UndoSkill` (row-id
delete, alarm cancel, `undone = true`), `ToolPolicyStore` with the immutable safety floor wired
through `PolicyEnforcedSkill` + `LocalToolRegistry`, History/Tool-Policies UI on real DAOs,
`UnitConvertSkill` (16 phrases tested). Share/clipboard landed via Agent C (T-056). Remaining
before [x]: on-phone migration + undo/conversion script; calendar/focus-session/news/sports/stocks
extensions and consent-based failure recording stay open under this card.

### [ ] T-085 Tool contracts, prompt, and golden fixture

Accept: package boundaries documented, model tools have typed schemas and confirmation policy,
rules skip Gemma, external content cannot execute or confirm an action, and the 20-case golden
fixture runs with unit tests. Verify representative prompts with the installed Gemma model.
On the phone, type “Jot down Buy batteries” and check “Read my notes.” Try an exact calendar
draft and choose “no.” Confirm no calendar app opens. For live web, select Private or Online and
approve the exact query. T-081 owns persisted policies, the audit log and undo.

### [x] T-085a Harness²-style refinement for on-device tool proposals

On a rule miss, use the current Gemma model to propose a tool call. Probe JSON, allowed tools
and command arguments without running the tool. On rejection, ask Gemma for one revision
using the reason category. Only an accepted proposal can go through normal dispatch and
confirmation. All model calls run in the app through LiteRT-LM.

Accept: a fabricated duration triggers one revision and only the resulting valid duration
can reach the timer. A revised message still requires confirmation. A valid first response,
including a decision to decline, uses one generation. On the phone, try “Give me five minutes
to stretch” with Offline mode selected and an installed Gemma model.

Verified on iQOO 12 with a synthetic invalid first proposal and the installed Gemma model
generating the valid revision. The test captured the dispatch and created no real timer.

### [~] T-086 Offline answers and calculator

Accept: “What is 1+1?” answers two without the model or web. “Why does the sky look blue?” gets
an offline Gemma explanation. “What is the current exchange rate?” identifies the need for fresh
data. A web lookup requires Private or Online and explicit approval. Plain model answers have
no action channel. Test rule precedence, arithmetic errors, uncertainty, and fresh-data routing.

Conversational follow-ups use up to six recent Gemma exchanges. Try “Help me plan a quiet
Sunday,” start a new chat, reopen the previous one from History, and ask “Make it a rainy-day
plan.” Verify that the installed model uses the restored context.

### [x] T-086a Calculator routing regression

Accept: all seven chain-multiplication variants return 5,760 without Gemma or web lookup.
Arithmetic word problems use only the calculate schema and Kotlin evaluates the expression.
Prose, bare model results and invalid tool replies produce a local error.
Phone check: speak “multiply 24 into 15 into 16” and type “24x15x16” in airplane mode. Both
should show 5,760, with the voice reply reading back the expression.

### [x] T-086b Automatic web routing and destination approval

Accept: clearly live questions bypass Gemma, ordinary questions stay local, and medium or
hedged local answers can show Check online. Every lookup names one destination and the exact
query, and Offline blocks approval of a pending lookup. Test migration, denied requests, and
exact approved queries with a fake HTTP client. Phone check: search with connected Private or
Online, verify the query on the card, and confirm the approved destination. With no configured
provider, a reference search can use Wikipedia and a time-sensitive search can offer the browser
handoff. Weather discloses the city and Open-Meteo.

### [x] T-087 Direct WhatsApp, active notifications, and in-chat web reading

Open an installed app by its launcher name. Resolve a saved WhatsApp contact or international
number, open the chat, and hand off reviewed drafts for the user to send. Use a separate opt-in
for on-demand active notifications and offer a per-app filter. For Web Q&A, support key-free
Wikipedia reference results and locally extracted highlights from one approved public HTTPS page.
Continue to support broader in-chat web search with configured providers. Hardware check: identify
the connected SoC and document model and runtime requirements for NPU acceleration.

### [x] T-087a Voice-confirmed WhatsApp replies and Adreno benchmark

Say `Reply to Asha on WhatsApp saying I will be there at 7` while that conversation has a replyable
notification and notification access is enabled. Read back the recipient and message, then send the
reply through Android only after approval. Reject ambiguous or changed notifications. A new message
uses WhatsApp's documented draft handoff. Benchmark the same installed model on CPU and Adreno
using LiteRT-LM 0.18.0 and synthetic text. Verify the Qualcomm model list independently of the sample.

### [x] T-087b Review and integrate the voice, WhatsApp, and features patch

Support explicit transcript submission, longer pauses, WhatsApp contact and number choices,
local daily briefings, focus and bedtime routines, and offline conversions. Cover permission
and approval boundaries. Phone check: tap Use transcript during dictation and try `convert 5
kilometers to miles`. With a saved city and Private or Online enabled, `daily briefing with
weather` shows the city approval card.

### [~] T-082 Voice controls, performance, and accessibility

Verify built-in offline speech and TTS first, then add barge-in, typed commands, visible
confirmation controls, and voice/language settings. Reuse the existing push-to-talk surfaces
and evaluate wake word, endpoint detection, and default-assistant integration on the phone.
Keep alternative speech engines optional. Measure latency, memory, and battery on the iQOO 12
before selecting a backend, adding a warm service, or filtering larger tool sets by relevance.

Arena Agent A (2026-11-28, sandbox): implementation/hygiene complete on top of `073b607`.
Restored the `core` boundary (`SkillRouter` now takes an injected `isCombinedSearch` predicate;
no `core → nlu` import). Merged `MediaAccessService` into the single `NotificationAccessService`
so Notification Access is granted once (MediaSkill, NotificationSkill, WhatsAppReplySkill all use
it). Added a local-number E.164 fallback (`localNumberToE164`, handles leading `0`/`00`/`+`,
spaces/dashes, SIM/network/locale calling codes such as `+91` for IN) and a WhatsApp launch
fallback chain `whatsapp://send` → `https://api.whatsapp.com/send` → `https://wa.me` across both
editions. Speech cut-off constants, `finishNow()`/Send, and the TTS `setLanguage` fallback were
already shipped upstream and are verified, not rewritten. 287/287 harness JVM tests pass (×2).
Remaining: the phone acceptance sweeps below (owner-only) and a real Gradle build/test/lint.

Speech session phone check: run 30 Talk turns in airplane mode. Say “echo red apple” 10 times,
then say “echo red” followed by a 1.5-second pause and “apple” 10 times. For the last 10 turns,
save a disposable note with “note voice approval test” and say “delete last note.” Confirm the
preview shows the disposable note, then alternate yes and no. Yes should delete the test note
and no should report cancellation. Recreate the note after each deletion. Use
`adb logcat -s AndroidSttEngine AndroidTtsEngine` to compare the preceding TTS
`completedAtMs` against the next STT `readyAtMs` in confirmation turns.
Targets: at least 90% full pause capture, at least 95% confirmation recognition, re-arm p95 at
most 800 ms, and no stuck states.

Approval UI phone check: use the disposable note above. Tap Cancel, repeat the request, and tap
Approve. The first tap should cancel, and the second should delete the test note. Repeat with
a spoken request and tap Talk while the prompt plays. Verify that playback stops and the mic
accepts a reply to the same card. Check the screen with TalkBack and large text.

Voice settings phone check after implementation is complete: select English (India), an installed
offline voice, and 80% speech speed. Save, restart the app, and try “echo red apple” in airplane
mode. Check that the selected settings persist and that the reply plays at the selected speed.
Return to Device language and Automatic voice, then verify that typed commands still work if
the selected language has no offline voice.

### [~] T-083 Personal context, notifications, and proactive routines

Agent G: saved-memory manager delivered — PersonalMemoryStore.all/replaceAt/deleteAt (atomic, index-stable),
MemoryScreen (view/add/edit/individual delete/confirmed clear-all), Settings entry; encrypted-at-rest
evaluation in docs/STORAGE_SECURITY.md (Keystore AES-GCM / DataStore+Tink; EncryptedSharedPreferences deprecated).
7 unit tests. Calendar/notification digests + context triggers remain future slices. Phone acceptance pending owner.

Add an editable profile, memory viewer, and local deletion controls. Evaluate encrypted storage
and keyword retrieval before adding embeddings, local document retrieval, or conversation
summaries. Use opt-in calendar and notification access for summaries, digests, conflicts, and
morning briefings. Treat external content as data. Gate replies behind review. Add routines,
habit reminders, and context triggers with explicit settings for scheduling and location.

### [~] T-083a Custom routine previews

Show exact ordered commands and require approval before starting a saved routine. Preserve the existing checks for individual steps.

### [~] T-083b Resumable custom routines

Store encrypted progress, require fresh approval to resume, and stop on uncertain operations instead of replaying them.

### [~] T-084a Read-only Research

Approve the exact query and provider before any send. Return public, indexed GitHub/Reddit sources without opening them or taking actions. See [acceptance checks](android-preview-resume-research.md). Desktop build, 743 JVM tests and lint passed for the three slices; iQOO (including process restart) and live Research acceptance remain open.

### [~] T-084 Multimodal workflows and optional integrations

Agent G: debug-only Gate L image-input probe (MultimodalGate + pure GateL verdict, Model-tab button) and
SmartHomeGate (local URL + long-lived token validation, no AccessibilityService) delivered; feasibility in
docs/GATE_L_MULTIMODAL.md (verified LiteRT-LM multimodal API + HA REST API). 11 unit tests. Vision features
stay disabled until Gate L passes on-device; no smart-home integration ships. Owner Gate L run pending.

After Gate L checks the actual bundle's image and audio paths, evaluate camera/screenshot Q&A,
sign translation, receipt and document capture, and voice memo action items. Review expense
tracking with user approval before adding transactions. Check supported device interfaces for
Home Assistant or MQTT. Home Assistant has an authenticated API. Confirm an existing compatible
setup before integrating it. Use Android app handoffs as the default. Google Play restricts
autonomous use of the Accessibility API by general-purpose apps. Evaluate cloud fallback with
visible consent and the repo's network constraints. Track parking, cooking, and study as skills.

[Home Assistant REST API](https://contributors.home-assistant.io/core/internals/rest-api/) ·
[Google Play AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en)

### [ ] T-075 Explicit local memory

Implementation in place. “Remember that …” writes an entry to app-private `files/memory.md`. “What do you remember?” reads up to five recent entries; “What do you remember about …?” filters by keyword. “Clear my memory” asks for confirmation and deletes the file. Accept: save a fact, restart the app, recall the fact, clear it, and confirm recall is empty after another restart.

### [ ] T-076 Validated Gemma intent fallback and short context

Phone acceptance for free-form delegation: with Gemma installed, describe a shopping item
you have already picked up in your own words. Check the interpreted item, approve once,
then ask what remains to buy using different wording. Repeat with a navigation request
and decline the preview. Check an ordinary conversational question still gets an answer.

System assistant phone check: select MyAssistant in Android’s digital assistant picker and
assign the power-button long press to the assistant if the device offers it. From the home
screen, hold power and wait for “Hello Sai” to finish, then ask a question. Repeat with
MyAssistant already open and verify one greeting per invocation.

Deps: T-052. First model-powered priority. Preserve rule-based matching for explicit commands. On a miss, give E2B the current request and a small window of recent local turns. Start with a strict JSON prompt, parse and validate action names and slots against an allowlist, and route valid requests through existing skills. Each skill keeps its normal confirmation and permission checks. On invalid, unclear or unavailable output, ask one follow-up or use the current no-match response. Use constrained decoding only if the selected runtime exposes it. Keep recent turns in memory for the session and let the user reset them.

First slice covers timers and reminders. On the phone, try “Give me five minutes to stretch,” then
“Nudge me to bring my charger at seven.” Answer “P.M.” and verify the reminder. “Set a five-minute
timer” still routes directly, and “Clear conversation context” clears recent fallback turns.
Also try “Could you give me five minutes to stretch?” and “Would you nudge me to bring my charger
at seven?” to exercise polite phrasing on the model path.

The iQOO 12 instrumented test passed with real Gemma and synthetic utterances. The microphone
and actual timer/reminder actions remain the manual check above.

### [~] T-077 Write, rewrite, and find personal information

Agent D (be7aa0d): `WriteAssistSkill` (rewrite/draft/cleanup-last-note; cleanup saves a NEW note after
Confirm, drafts never sent) and `PersonalSearchSkill` (local Room keyword recall + Gemma answer over
matched excerpts, deterministic fallback). 14 unit tests. Phone acceptance pending owner.

Deps: T-052 for model-assisted writing. Add draft and rewrite for user-provided messages, editable note cleanup and proposed action items, and Ask Your Notes with local Room keyword search before any summarization. The brief uses dates and reminders computed by Kotlin; E2B can phrase the result with a deterministic fallback. Drafts remain reviewable before any external handoff. Ask Your Notes should be useful with the model unavailable.

### [~] T-078 Optional hands-free and device integrations

Feasibility note delivered (0cfe45d, docs/CAR_AND_HANDSFREE.md): Android 14-16 microphone FGS rules,
battery estimate, sherpa-onnx vs openWakeWord license/size/CPU comparison. Wake word stays opt-in OFF;
no native binary added. Vision/home control remain owner-scoped.

Evaluate an opt-in wake word locally with an explicit listening indicator and battery test. Enable vision only when Gate L verifies the exact bundle and Android runtime accept images on the target phone. Scope home control after identifying the owner's compatible devices and their supported local interfaces.

For “Hey Nova, play music,” validate a licensed local detector and preserve speech spoken
immediately after the wake phrase. Measure misses, false triggers, and battery drain on iQOO 12
with the screen off. Quick Settings and the widget are available while this is in progress.

### [~] T-079 Two-person offline interpreter

Agent E (eac4b57): `LocalTranslator` (translation-only prompt, sanitize, timeout), `InterpreterSession`
(serialized capture→translate→speak, Stop/Retry/Type-instead, missing-voice banner, RAM-only turns),
Interpreter screen + per-locale STT/TTS. 16 unit tests. Five-turn offline phone acceptance pending owner.
Interpreter can use app-private Odia and Telugu speech models installed through
`scripts/install-indic-recognition.ps1` when Android has no matching recognition pack.

Deps: T-052 for the Gemma translation backend. Start with Telugu ↔ English.
The Interpreter also offers Odia (`or-IN`) and Bengali (`bn-IN`).
Compare typed English and Odia in both directions using a Puri ticket price. Note which
languages Android offers for offline microphone capture and playback on the target phone.
Install standalone voice packs with `scripts/install-indic-voices.ps1` and check playback with
networking disabled. The packs cover Odia, Bengali, Hindi, Telugu, Tamil, Kannada, and English.
Use a dedicated conversation screen with two big buttons, one per speaker. Each press starts one
utterance using that speaker's selected language. Show the recognized sentence and translated text.
Read the translation aloud in the other language, then make both buttons available again. Keep capture
and playback separate so the phone does not translate its own voice. If offline speech recognition is
unavailable for a language, offer typed input. If an offline voice is unavailable, show the translation
and explain how to install a voice. Interpreter turns stay in the session. Clear and exit discard them.

Start with Android on-device recognition → Gemma-4-E2B-it text translation → Android offline TTS.
Test a short translation-only prompt on actual phrases. Compare a dedicated local translator if the
selected pair has unacceptable quality or latency. Test Gemma's direct audio input separately using
the exact LiteRT-LM Android bundle before choosing that path.

Accept: with networking disabled, two speakers alternate five turns each, see and hear the correct
translation direction, and can retry a misheard line. Include names, prices, dates, and negation.
Check that stopping cancels capture or playback, and that clearing the session leaves no saved
transcript. Record end-of-speech to translated-audio latency and any unavailable offline voices.

### [ ] T-070 Voice media controls and song search

Implementation in place. Play, pause, next and previous target an active external Android media session. Song search delegates to a compatible Android music app.
Accept: with the car parked, enable MyAssistant under Android notification access, start music through the paired car, open MyAssistant and use Talk or the foreground headset trigger. Try “change the song,” “pause the music,” “resume,” and “play Take On Me on Spotify” (or name another installed compatible player). Record which apps actually begin playback and how the car/headset button is routed. Revoke notification access and verify the spoken fallback. Also test an unsupported app and an offline track.

### [~] T-071 Car voice activation and safe preferences

preferredMusicApp setting + MediaSkill/commute wiring (0cfe45d). Steering-wheel/Bluetooth
VOICE_COMMAND routing and ROLE_ASSISTANT feasibility documented (docs/CAR_AND_HANDSFREE.md);
VOICE_COMMAND alias deferred to owner car test. Locked-phone trigger behavior UNVERIFIED.

Verify the actual car's steering-wheel/voice-button routing, phone-lock behavior, and Bluetooth microphone separately from playback. Investigate the Android default-assistant path if the hardware delegates to it. Add a saved preferred music app after testing compatible players. Accept: an explicitly triggered turn can skip or request a song with the phone locked on the target hardware, or document the device's supported trigger and limitations.

### [~] T-072 Capture and follow up with Gemma

Agent D (be7aa0d): `CaptureSkill` — deterministic Kotlin split first, Gemma JSON accepted only if
verbatim + locally re-parsed, one A.M./P.M. clarifying question, preview+Confirm before note/reminder
writes. 10 unit tests. Phone acceptance pending owner.

Deps: T-052. Ahead of T-055, use Gemma-4-E2B-it to propose a structured note and reminder from natural speech. Validate the draft and relative date locally, ask one question if the time is ambiguous, and use the existing note and reminder components after confirmation. Accept: “The bike service is Friday at ten. Remind me Thursday evening to check the warranty” becomes a reviewed note and scheduled reminder. Explicit timer, navigation and media requests continue through rules.

### [~] T-073 Recall and daily briefing

`BriefingSkill` (Wave 1) reads due/overdue reminders, notes and lists with weather behind the existing
approval gate; `PersonalSearchSkill` (be7aa0d) provides source-attributed recall; commute step added
in 0cfe45d. Phone acceptance pending owner.

Deps: T-072. Retrieve relevant saved notes and reminders locally, show the source, and let the user correct or forget entries. Read due and overdue commitments on demand. Accept: the next day, “What did I say about the bike?” retrieves the original note, and “What needs my attention?” includes the reminder.

### [~] T-074 Personal routines and app handoffs

Agent F (0cfe45d): `PlacesStore`/`PlacesCodec` (home/work/custom), NavigationSkill saved-label
resolution, commute routine with per-step keyPoints and an ETA draft gated on a named contact
(never auto-sent). 17 unit tests. Phone acceptance pending owner.

Start with saved destinations, “take me home,” and a commute routine that launches navigation and requests a saved playlist. Add an ETA message draft, share-to-action for links or pasted text, and opt-in calendar context as separate slices. Give each step its own result and require review for external messages. Accept: a commute request performs the supported steps once and tells the user which step needs help.

## BACKLOG (v1.5/v2)
sherpa-onnx ASR/TTS swap · morning briefing · calendar · media control · notification reading + quick replies ·
car mode (BT connect receiver) · conversation memory · ML Kit translation/OCR · wake word (foreground service, opt-in) ·
ROLE_ASSISTANT · LLM-to-JSON intent fallback (GBNF) · local RAG · function-calling model · routines.

Owner questions (2026-11-29), answered in PROGRESS Session 10 — v2 candidates, NOT v1 scope:
- **Music search + play** is tracked in T-070 and T-071. Provider, account, Bluetooth and lock-screen behavior need phone tests.
- **Two-speaker conversation translation** is tracked in T-079. The selected pair needs separate target
  phone checks for offline recognition, translation quality, and spoken output.

## SA-06 Submission review

- [x] Store the seven steps, review findings, source references and original open-marker inventory in SUBMISSION.md, SUBMISSION-REPORT.md and SUBMISSION-CHECKLIST.md.
- [x] Build the adaptive Live Voice overlay and compile an Android test for compact, phone and large windows. Run the physical workflow under T-082.
- [x] Restrict the rolling chat prompt to related turns and support an explicit reset across saved chat restoration. On-device Gemma acceptance remains under T-076.
- [x] Add a seven-day local reminder agenda and check source permissions for briefings. Actual delivery and voice checks remain under T-073.
- [x] Verify scoped index loading, policy exclusions, calendar overlap, duplicate add, isolated tool prompts and review-only task extraction in the final JVM batch. Android acceptance remains on the original cards.
