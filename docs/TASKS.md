# TASKS
Legend: [ ] todo · [~] doing · [x] done · [HUMAN] owner-only · ⚠ verify first
Rule: do tasks in ID order within a phase. A task needs its `Deps` done.

> **Build-verification note (2026-11-28):** the Arena sandbox has no Android SDK and cannot reach
> Google/Maven Central, so `assembleDebug`/`testDebugUnitTest` could not be run here. Tasks marked
> `[x]` below had their pure logic compiled and unit-tested with a standalone Kotlin 2.4.21 compiler
> (see docs/PROGRESS.md). The owner must still run the Gradle commands in AGENTS.md on their machine
> and the one-line manual phone test before treating a task as fully Done.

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
Deps: T-030 · Do: "call NAME" → resolve → Confirm PendingAction ("Call Mom on mobile?") → `ACTION_CALL`. Ambiguity → ask "Mom or Mona?". If CALL_PHONE is denied, fall back to `ACTION_DIAL`.
Accept: confirm yes → call placed; no → cancelled; unknown name → helpful message.

### [x] T-032 SmsSkill
Deps: T-030 · Do: "text NAME saying MSG" or a multi-turn flow ("text Mom" → "What should I say?" → dictation → read back → "Send it or edit?"). The final step opens an `ACTION_SENDTO smsto:` draft. v1 does not send silently (no SEND_SMS).
Accept: draft opens with the right recipient and body.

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

### [x] T-051 ModelManager
Deps: T-050 · Files: llm/ModelManager.kt · Do: download a model file on request to `filesDir/models/` (resumable if easy), verify SHA-256 when published, report progress as a Flow, delete, and report free space. Never bundle a model in the APK.
Accept: a download survives rotation; a corrupted file is detected.

### [ ] T-052 LlmEngine implementation
Deps: T-051 · Files: llm/{LlmEngine.kt, MediaPipeLlmEngine.kt or LlamaCppEngine.kt}
Do: implement the interface from ARCHITECTURE §4 for the runtime chosen in T-050; Mutex-serialize calls; lazy load; auto-unload after 2 minutes idle; 4k context cap; cooperative cancellation. ⚠ the runtime API changes often, so verify against the current docs.
Accept: "Summarize in one sentence: <paragraph>" returns a sensible answer; unload frees RAM (check in the Android Studio Profiler).

### [ ] T-053 ReadabilityExtractor
Deps: T-001 · Files: web/ReadabilityExtractor.kt · Do: OkHttp fetch (UA string, 8 s timeouts, 2 MB cap, follow redirects) → Readability4J → title + clean text; fallback to Jsoup `body().text()`. ⚠ verify the Readability4J coordinates.
Accept: unit tests with 2 saved HTML fixtures yield the article text without navigation boilerplate.

### [ ] T-054 TextRank
Deps: T-001 · Files: web/{SentenceSplitter.kt, TextRank.kt}
Do: split sentences (handle "Dr.", "U.S.", decimals); build a similarity graph from TF-IDF-style word overlap; PageRank iteration (damping 0.85, ≤ 30 iterations); small boosts for position (first 3 sentences), digits, and capitalized entities; return the top N in original order, plus a score list for ranking.
Accept: unit tests: a deterministic output on a fixture; handles empty and 1-sentence input.

### [ ] T-055 PrivatePipeline
Deps: T-052, T-053, T-054 · Files: web/PrivatePipeline.kt
Do: `summarizeUrl(url)` and `answer(query)` (needs a search provider): fetch → extract → TextRank top ~10 sentences (≤ 800 tokens) → LLM with prompt PROMPTS §2 → parse SUMMARY and KEY POINTS → `WebAnswer` with the source URL. Every step has a timeout and a graceful failure.
Accept: a news URL → summary plus key points in under ~20 s on the phone; the benchmark is recorded.

### [ ] T-056 Share target + "summarize clipboard"
Deps: T-055 · Files: ui/ShareActivity.kt, manifest intent filter (`ACTION_SEND`, text/plain) · Accept: share a link from Chrome → the assistant summarizes it and speaks the result; "summarize clipboard" works for text or a URL.

### [ ] T-057 Private search provider + mode toggle
Deps: T-055, T-029 · Files: web/{ProgrammableSearch.kt | BraveSearch.kt}, ui/ModeToggle.kt
[HUMAN]: check whether you can create a Programmable Search key; otherwise use Brave.
Accept: PRIVATE mode answers a web question using search snippets/links → fetch → local LLM; the UI shows the mode and the Gemini path is never called in PRIVATE mode.

## PHASE P6: v1 polish

### [ ] T-060 Settings UI + mode indicator · Accept: change the mode, home city, voice speed; the persistent mode chip shows on the main screen.
### [ ] T-061 [HUMAN] Benchmarks + 1-hour battery/RAM session · Accept: docs/benchmarks.md complete.
### [ ] T-062 README + NOTICE · Accept: README setup (keys, models, build); NOTICE lists every third-party library and license.

## BACKLOG (v1.5/v2): create cards when v1 is done
sherpa-onnx ASR/TTS swap · morning briefing · calendar · media control · notification reading + quick replies ·
car mode (BT connect receiver) · conversation memory · ML Kit translation/OCR · wake word (foreground service, opt-in) ·
ROLE_ASSISTANT · LLM-to-JSON intent fallback (GBNF) · local RAG · function-calling model · routines.
