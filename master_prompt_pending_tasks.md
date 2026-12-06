# MyAssistant — Multi-Agent Master Prompt (Pending Tasks)

> **Baseline:** `saipraneeth-github/Ai-Assitant` (commit `72cbdae`, 332 JVM unit tests passing, 0 lint errors).
> **How to use:** Paste **Section 1 (Shared Preamble)** plus **one Agent Track (Agents A–G)** to each coding agent. Follow the **Wave Order** in Section 2 so agents do not collide on `AppDatabase.kt`, `AppContainer.kt`, or `AndroidManifest.xml`.

---

## 1. Shared Preamble (Include for EVERY Agent)

### Role & Context
You are a senior Android/Kotlin engineer working on **MyAssistant**, a privacy-first, on-device Android voice assistant (`minSdk 31`, `compileSdk 37.1`, single `:app` module, Jetpack Compose Material 3, Room, DataStore, OkHttp, Jsoup, Readability4J, LiteRT-LM `0.18.0` running `gemma-4-E2B-it.litertlm`, manual DI via `AppContainer.kt` — no Hilt).

### Mandatory Read Order (Every Session)
1. `AGENTS.md`
2. `docs/PROGRESS.md` (top 2 handoff entries + Current state)
3. `docs/TASKS.md` (your assigned task cards only)
4. `docs/ARCHITECTURE.md` (contracts, threading, package boundaries)

### Non-Negotiable Rules
1. **On-device first & zero hosted backend:** Speech, deterministic NLU, and local Gemma run on the phone. Allowed network calls: Gemini grounded search, Programmable Search, Brave Search, Wikipedia, public pages (user-approved), and Open-Meteo.
2. **Strict package boundaries (`ARCHITECTURE.md §3`):**
   - `core` → Kotlin stdlib, coroutines, `android.content.Context` type only (NEVER import `nlu`, `skills`, `web`, `llm`, `data`, `voice`, `ui`, or `service`).
   - `voice`, `web`, `llm`, `data` → may import `core`; NEVER import `skills` or `ui`.
   - `skills` → may import `core`, `nlu`, `data`, `web`, `llm`, `service`; NEVER import `ui` or `voice` implementations.
   - `ui` → wires through `AssistantViewModel` and `AppContainer`.
3. **Zero PII in logs or action history:** Never log transcripts, contacts, phone numbers, queries, or message bodies. `Log.*` may emit only class names, error codes, or timing counters.
4. **Safety & permission resilience:** Every skill must gracefully handle denied permissions, offline mode, missing local model, and unknown input without crashing. External content (`InputOrigin.EXTERNAL_CONTENT`) may NEVER trigger or confirm an action.
5. **No unapproved dependencies:** Use only libraries already in `gradle/libs.versions.toml`. If a new dependency is genuinely needed, stop and propose: name, version, license, rationale, and alternative.
6. **Verification commands (must pass before finishing):**
   ```bash
   ./gradlew :app:assembleDebug
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:lintDebug
   ```
7. **Complete files only:** No `...` placeholders, no `TODO` stubs in production paths, and never refactor files outside your assigned track.

### Required Handoff Format (End of Every Agent Run)
1. **Task ID(s) & one-line goal**
2. **Files created/modified** (exact paths)
3. **Gradle / Manifest / Schema changes**
4. **Verification results** (`assembleDebug`, `testDebugUnitTest`, `lintDebug` counts)
5. **Manual phone test script** (exact phrases to speak/tap on iQOO 12)
6. **Risks / `UNVERIFIED:` items** (if any external API or device behavior could not be verified)
7. **Checkbox updates** in `docs/TASKS.md` and a new top handoff entry in `docs/PROGRESS.md`

---

## 2. Wave Execution Plan (Conflict-Free Coordination)

| Wave | Agent(s) | Parallel Safe? | Why This Order |
|---|---|---|---|
| **Wave 1** | **Agent A** (Voice, WhatsApp & Hygiene) | Run first (solo) | Fixes live speech cut-off, WhatsApp launch/parsing, duplicate `NotificationListenerService`, and `core/SkillRouter` boundary violation before other tracks build on top. |
| **Wave 2** | **Agent B** (`T-081` Room v2, Undo & Policies) + **Agent C** (`T-055`/`T-056`/`T-057` PrivatePipeline & Share) | **Yes (Parallel)** | Agent B owns `data/` Room v2 + policies; Agent C owns `web/PrivatePipeline.kt` + `ui/ShareActivity.kt`. Minimal overlap (reconcile 2–3 lines in `AppContainer.kt`). |
| **Wave 3** | **Agent D** (`T-072`/`T-073`/`T-077` Personal Gemma Workflows) + **Agent E** (`T-079` Telugu ↔ English Interpreter) + **Agent F** (`T-074`/`T-071`/`T-078` Routines & Car) | **Yes (Parallel)** | All three build independent skills/screens on top of Wave 1 voice reliability and Wave 2 Room v2 / `PrivatePipeline`. |
| **Wave 4** | **Agent G** (`T-083`/`T-084`/`T-062` Profile, Multimodal Gate & v1 Release Polish) | Run last | Finalizes profile/memory UI, Gate L multimodal checks, `README.md`, `NOTICE`, and release readiness. |

---

## 3. Agent Track Prompts (Copy-Paste Ready)

---

### AGENT A — Voice Reliability, WhatsApp Fixes & Architecture Hygiene
**Assigned Tasks:** Bugfix stabilization on top of `72cbdae` + finish `T-082` (voice controls)
**Goal:** Eliminate mid-sentence speech cut-offs, fix WhatsApp message sending on Android 12–16/FuntouchOS, merge the duplicate notification listener services, and restore the `core` package boundary.

**Scope & Requirements:**
1. **Fix Speech Auto-Cut-Off (`Voice.kt`, `SpeechSession.kt`, `AndroidSttEngine.kt`, `Orchestrator.kt`, `AssistantScreen.kt`):**
   - Increase `EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS` to `3500L`, `EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS` to `2500L`, inter-segment `joining` wait in `SpeechSession` to `3000L`, and normal turn cap to `60_000L`.
   - Preserve `lastHeard` text if the outer turn timeout fires during a normal turn (never discard an already-captured transcript on timeout).
   - Add `SttEngine.finishListening()` → `SpeechSession.finishNow()` → `Orchestrator.onFinishSpeaking()` and display a **Send** button next to **Stop** in the live listening banner when `liveTranscript.isNotBlank()`, so users can pause naturally and submit immediately when done.
   - Keep all existing `SpeechSessionTest` assertions passing and add unit tests for `finishNow()` and timeout preservation.
2. **TTS Silent Fallback (`AndroidTtsEngine.kt`):**
   - When `installedVoices()` finds no voice matching the strict offline filter, fall back to `engine.setLanguage(configuration.locale)` before failing playback.
3. **Fix WhatsApp Sending (`WhatsAppParser.kt`, `WhatsAppSkill.kt`, `AndroidManifest.xml`):**
   - Add `<package android:name="com.whatsapp" />` and `<package android:name="com.whatsapp.w4b" />` inside `<queries>` in `AndroidManifest.xml`.
   - Launch WhatsApp via `whatsapp://send?phone=<digits>&text=<encoded>` first, falling back to `https://api.whatsapp.com/send?...` then `https://wa.me/...`.
   - Add a local-number E.164 fallback when `PhoneNumberUtils.formatNumberToE164` returns `null` (handle leading `0`, spaces/dashes, and SIM/network/locale country codes such as `+91` for `IN`).
   - Support multi-number contacts with a spoken selection prompt (last 4 digits / `"first"` / `"second"`) instead of hard-aborting, and allow partial-name or ordinal (`"first"`, `"second"`) replies during contact disambiguation.
   - Expand `WhatsAppParser.kt` to parse `"send whatsapp to <name> saying <msg>"`, `"whatsapp message to <name> saying <msg>"`, and `"whatsapp to <name> saying <msg>"`.
4. **Architecture & Manifest Hygiene:**
   - Merge `MediaAccessService` and `NotificationAccessService` into a single `NotificationListenerService` so users grant Notification Access once (verify `MediaSkill`, `NotificationSkill`, and `WhatsAppReplySkill` all reference the unified service).
   - Remove the `import com.example.myassistant.nlu.WhatsAppParser` violation in `core/SkillRouter.kt` by injecting a `(String) -> Boolean` predicate from `AppContainer.kt`.

**Owned Files:** `core/Voice.kt`, `core/Orchestrator.kt`, `core/SkillRouter.kt`, `voice/SpeechSession.kt`, `voice/AndroidSttEngine.kt`, `voice/AndroidTtsEngine.kt`, `nlu/WhatsAppParser.kt`, `skills/WhatsAppSkill.kt`, `skills/MediaSkill.kt`, `skills/NotificationSkill.kt`, `skills/WhatsAppReplySkill.kt`, `service/NotificationAccessService.kt`, `service/MediaAccessService.kt`, `ui/AssistantScreen.kt`, `ui/AssistantViewModel.kt`, `AndroidManifest.xml`, `AppContainer.kt`.

**Non-Goals:** Do not touch Room schemas (`AppDatabase`), `PrivatePipeline`, or add new tabs.

**Acceptance Criteria:**
- All existing 332+ JVM tests pass plus new tests for `SpeechSession.finishNow()`, WhatsApp natural phrasing, E.164 fallback, and multi-number selection.
- Zero `core -> nlu` import violations; single Notification Access entry in Android Settings.
- Manual phone check: pause 2.5 seconds mid-sentence without cut-off, tap **Send** mid-dictation, and send a WhatsApp draft to an Indian 10-digit contact.

---

### AGENT B — Room v2 Action History, Transactional Undo & Per-Tool Policies (`T-081`)
**Assigned Tasks:** `T-081`
**Goal:** Persist a PII-free action log in Room v2, enable transactional undo for assistant-owned notes and reminders, enforce persisted per-tool policies with immutable safety floors, and add offline unit conversion + focus timer utilities.

**Scope & Requirements:**
1. **Room Database v2 + Migration (`data/AppDatabase.kt`, `data/ActionLogEntity.kt`, `data/ToolPolicyEntity.kt`):**
   - Bump `AppDatabase` to `version = 2`, export schema `2.json`, and implement explicit `Migration(1, 2)` (never `fallbackToDestructiveMigration()`).
   - `ActionLogEntity(id, opType, timestampMs, outcome, targetTable, targetRowId, undone)` — **strictly PII-free** (never store note text, reminder text, contact names, queries, or message bodies).
   - `ToolPolicyEntity(toolName, policy)` storing `AUTO_RUN`, `ASK_FIRST`, or `DISABLED`.
2. **Transactional Undo (`NotesSkill.kt`, `ReminderSkill.kt`, `UndoSkill.kt`):**
   - Wrap note/reminder creation in `database.withTransaction` so each write records an `ActionLogEntity` with its stable `targetRowId`.
   - Implement `UndoSkill` (*"undo my last action"*, *"undo that"*) that deletes the latest non-undone assistant-owned note or reminder by `targetRowId`, cancels its `AlarmManager` `PendingIntent` if it was a reminder, and marks the log row `undone = true`.
3. **Persisted Per-Tool Policies with Safety Floor (`LocalToolRegistry.kt`, `ToolPolicyStore.kt`):**
   - Load persisted overrides for `LocalToolRegistry` and deterministic skills.
   - Enforce an immutable floor: `call`, `send_sms_draft`, `create_calendar_event`, `whatsapp`, `whatsapp_reply`, `clear_list`, and `clear_memory` can ONLY be `ASK_FIRST` or `DISABLED` — any attempt to save `AUTO_RUN` is clamped to `ASK_FIRST`.
4. **Everyday Offline Utilities:**
   - Add `UnitConvertSkill.kt` (temperature, length, mass, volume — `<1 ms` pure Kotlin, zero LLM).
   - Wire the **History** and **Tool Policies** sections in the existing Settings/History UI to the real Room DAOs (replacing in-memory-only history).

**Owned Files:** `data/AppDatabase.kt`, `data/ActionLogEntity.kt`, `data/ToolPolicyEntity.kt`, `skills/UndoSkill.kt`, `skills/UnitConvertSkill.kt`, `skills/NotesSkill.kt`, `skills/ReminderSkill.kt`, `skills/LocalToolRegistry.kt`, `ui/AssistantViewModel.kt`, `ui/AssistantScreen.kt`, `AppContainer.kt`, `app/schemas/.../2.json`, unit + instrumented DAO migration tests.

**Non-Goals:** Do not implement `PrivatePipeline` (`T-055`) or encrypted memory storage (`T-083`).

**Acceptance Criteria:**
- Instrumented/unit migration test verifies v1 → v2 preserves existing notes, lists, and reminders.
- Unit tests verify: PII-free log schema, transactional undo of note + reminder, safety-floor clamping (`call` cannot become `AUTO_RUN`), and 15+ unit-conversion phrases.
- Manual phone test: *"Note buy coffee"* → *"Undo my last action"* → *"Read my notes"* confirms removal; *"Convert 10 km to miles"* answers `"10 kilometers is 6.21 miles."`

---

### AGENT C — PrivatePipeline, Share-to-Summarize & Live Private Search (`T-055`, `T-056`, `T-057`)
**Assigned Tasks:** `T-055`, `T-056`, `T-057`
**Goal:** Complete Phase P5 by wiring local Gemma streaming summarization over fetched public web pages and adding Android Share Sheet + clipboard summarization.

**Scope & Requirements:**
1. **`web/PrivatePipeline.kt` (`T-055` + `T-055 AMENDMENT`):**
   - Implement `summarizeUrl(url: String, onStreamTts: Boolean)` and `answer(query: String)`:
     - Immediately invoke `modelManager.preload()` upon intent match so model load overlaps HTTP fetch.
     - Launch a 3,000 ms watchdog coroutine that speaks `"Working on it."` via `TtsEngine` if load + fetch has not produced the first token yet (cancel watchdog on first token or error).
     - Pipeline: fetch URL(s) (8 s timeout) → `ReadabilityExtractor.extract()` → `TextRank.rank()` top sentences capped by configurable `maxPromptTokens` (default `800`) → `ModelManager.llm.generateStream()` using `docs/PROMPTS.md §2` → `speakStream()` + `SummaryStreamParser`.
     - Return `AssistantResponse(spoken = "", display = summary, keyPoints = keyPoints, sources = sources)` (because `speakStream` already spoke the summary).
     - **Format-stability guard:** If parsed summary is empty, retry once; if still empty, speak and display the top 2 `TextRank` sentences so the turn never returns blank.
     - Strict privacy: `PrivatePipeline` must NEVER call `GeminiGroundedSearch`.
2. **Wire `PrivatePipeline` into `WebSkill.kt` (`T-057`):**
   - When private search providers (`ProgrammableSearch` / `BraveSearch`) return hits and the local model is installed, allow `PrivatePipeline.answer(query)` to synthesize the top fetched article locally with clickable source citations; gracefully fall back to snippet cards if the model is missing or extraction fails.
3. **Share Target & Clipboard Summarize (`T-056`):**
   - Create `ui/ShareActivity.kt` with `ACTION_SEND` (`text/plain`) intent filter in `AndroidManifest.xml`.
   - Accept shared URLs or plain text from Chrome/other apps, route them to `PrivatePipeline.summarizeUrl()` (or direct local text summarization), and display/speak the result inside the app.
   - Add a `"summarize clipboard"` / `"summarize what I copied"` skill trigger (reading `ClipboardManager` only while the foreground activity has window focus, handling empty clipboard gracefully).

**Owned Files:** `web/PrivatePipeline.kt`, `skills/WebSkill.kt`, `skills/ClipboardSummarizeSkill.kt`, `ui/ShareActivity.kt`, `AndroidManifest.xml`, `AppContainer.kt`, `test/.../web/PrivatePipelineTest.kt`.

**Non-Goals:** Do not modify Room tables, `WhatsAppSkill`, or `SpeechSession`.

**Acceptance Criteria:**
- Unit tests with `FakeLlmEngine` verify: `preload()` called before fetch, 3 s `"Working on it."` watchdog triggers on slow fetch and cancels on fast stream, empty-summary retry + TextRank fallback, and zero calls to Gemini.
- Manual phone test: share a news article from Chrome → MyAssistant summarizes and speaks the first sentence before generation completes (target `< 20 s`); copy text and say `"summarize clipboard"`.

---

### AGENT D — Local Gemma Personal Workflows (`T-072`, `T-073`, `T-077`)
**Assigned Tasks:** `T-072`, `T-073`, `T-077`
**Goal:** Make Gemma genuinely useful for everyday personal information: natural multi-clause capture, local note/reminder recall + daily briefing, and message drafting/rewriting.

**Scope & Requirements:**
1. **Multi-Clause Capture & Follow-Up (`T-072`):**
   - Allow natural two-part utterances like *"The bike service is Friday at ten. Remind me Thursday evening to check the warranty"* to bypass the generic multi-command block when routed to a dedicated `CaptureSkill` / Gemma capture prompt.
   - Gemma outputs a strict JSON proposal (`{note, reminder_text, reminder_time}`); Kotlin validates relative dates/times locally, asks at most one clarifying question if a time is ambiguous (e.g. AM/PM), presents a single confirmation preview, and writes via existing `NotesSkill` + `ReminderSkill`.
2. **Recall & Daily Briefing (`T-073`):**
   - Implement `BriefingSkill.kt` (*"Good morning"*, *"Daily briefing"*, *"What needs my attention?"*): combines today's Open-Meteo weather (if lookups enabled + home city set), pending/overdue reminders from Room, shopping list count, recent note count, and active notification count.
   - Implement local keyword recall (*"What did I say about the bike?"*, *"Search my notes for warranty"*) querying Room notes + reminders + `PersonalMemoryStore` directly in Kotlin first (works even when Gemma is unloaded), showing source timestamps and offering correction/deletion.
3. **Write, Rewrite & Ask Your Notes (`T-077`):**
   - Add deterministic triggers (*"Rewrite this politely: ..."*, *"Draft a short reply saying ..."*, *"Clean up my last note"*) using Gemma on a tool-free text channel; drafts always remain reviewable and copyable/shareable rather than auto-sent.
   - *Ask Your Notes*: retrieve top matching local notes via Kotlin keyword scoring first, then optionally pass only matched excerpts to Gemma to answer; fall back to showing matched notes directly if Gemma is unavailable.

**Owned Files:** `skills/BriefingSkill.kt`, `skills/CaptureSkill.kt`, `skills/PersonalSearchSkill.kt`, `skills/WriteAssistSkill.kt`, `AppContainer.kt`, `docs/SPEC_INTENTS.md`, unit tests in `test/.../skills/`.

**Non-Goals:** No embeddings/vector DB yet (keyword retrieval first per `T-077` & `T-083`); no silent sending of drafts.

**Acceptance Criteria:**
- Unit tests cover multi-clause JSON validation, ambiguous-time follow-up, local recall without LLM, briefing assembly, and rewrite/draft flows.
- Manual phone test: speak the bike-service example, verify note + reminder saved after confirmation, then ask *"What did I say about the bike?"* and *"What needs my attention?"*

---

### AGENT E — Two-Person Offline Interpreter (`T-079`)
**Assigned Tasks:** `T-079`
**Goal:** Build a dedicated, completely offline Telugu ↔ English two-speaker conversation interpreter screen.

**Scope & Requirements:**
1. **Dedicated Interpreter Screen (`ui/InterpreterScreen.kt`, `ui/InterpreterViewModel.kt`):**
   - Accessible from a clean top-bar or navigation entry without cluttering the main assistant chat.
   - Two large, clearly labeled speaker buttons (e.g., **Telugu** and **English**, with language pair selector ready for future locales).
   - Strictly serialize capture → translation → TTS playback so the microphone NEVER listens while the phone is speaking (prevents self-translation feedback loops).
   - Display both the recognized source sentence and translated text; include a **Retry** button for misheard lines, a **Type instead** fallback when offline STT is unavailable for a language, and a clear banner with Android voice-install guidance if an offline TTS voice is missing.
   - **Session-only privacy:** Keep turns in RAM only; **Clear** and leaving the screen discard all transcript turns (nothing written to Room or logs).
2. **Translation Engine (`llm/LocalTranslator.kt`):**
   - Use a concise translation-only prompt on `ModelManager.llm` (strictly preserving names, prices, dates, and negation; no commentary or markdown).
   - Guard with cancellation so tapping **Stop** aborts STT, LLM generation, or TTS cleanly and re-enables both speaker buttons.

**Owned Files:** `llm/LocalTranslator.kt`, `ui/InterpreterScreen.kt`, `ui/InterpreterViewModel.kt`, minimal nav hook in `ui/AssistantScreen.kt`, `test/.../llm/LocalTranslatorTest.kt`.

**Non-Goals:** Do not use cloud translation APIs; do not enable Gemma direct audio input until Gate L verifies audio modality on the exact `.litertlm` bundle.

**Acceptance Criteria:**
- Unit tests verify serialization (cannot start speaker B while speaker A is speaking/translating), prompt formatting, cancellation, and zero persistence on clear.
- Manual phone test (Airplane Mode ON): alternate 5 Telugu and 5 English turns including a name, price, date, and negation; confirm correct direction, clean Stop cancellation, and empty history after Clear; record end-of-speech-to-TTS latency in `docs/benchmarks.md`.

---

### AGENT F — Personal Routines, Car Activation & Hands-Free Evaluation (`T-074`, `T-071`, `T-078`)
**Assigned Tasks:** `T-074`, `T-071`, `T-078`
**Goal:** Add composable personal routines (saved places, commute, focus, bedtime) and document/verify safe car and optional hands-free activation paths.

**Scope & Requirements:**
1. **Saved Destinations & Composable Routines (`T-074`):**
   - Store saved places (`home`, `work`, custom labels) in DataStore (`SettingsStore` or `PlacesStore`).
   - Support `"save my home address as <place>"`, `"take me home"`, `"start my commute"` (launches navigation to saved destination + requests preferred music app/playlist + optionally prepares an ETA SMS/WhatsApp draft requiring explicit review), `"focus mode for N minutes"` (mutes media + starts timer), and `"good night"` (mutes media + turns off flashlight + reads next reminder).
   - Return per-step status in `keyPoints` so if one step fails (e.g. no music app), the user sees exactly which step succeeded and which needs help.
2. **Car Mode & Preferred Music App (`T-071`):**
   - Add a `preferredMusicApp` setting in `SettingsStore` used by `MediaSkill` when no player is named.
   - Document verified steering-wheel/Bluetooth voice-button behavior and lock-screen limitations on the target car/phone in `docs/PROGRESS.md` (and evaluate `ROLE_ASSISTANT` / `VoiceInteractionService` feasibility without breaking Play policies).
3. **Hands-Free Wake Word Spike (`T-078`):**
   - Keep wake word strictly opt-in (OFF by default). Produce a short technical feasibility note (battery impact, foreground-service mic indicator requirements on Android 14–16, `sherpa-onnx` vs `openWakeWord` license/size) before adding any native wake-word binary.

**Owned Files:** `data/PlacesStore.kt` (or `SettingsStore.kt` extension), `skills/RoutineSkill.kt`, `skills/NavigationSkill.kt`, `skills/MediaSkill.kt`, `AppContainer.kt`, `test/.../skills/RoutineSkillTest.kt`.

**Non-Goals:** Do not add background always-on microphone recording or ship unapproved native binaries without owner sign-off.

**Acceptance Criteria:**
- Unit tests cover saved place lookup, commute/focus/bedtime step reporting, partial-step failure messaging, and confirmation gating for ETA drafts.
- Manual phone test: save a destination, say *"take me home"*, *"focus mode for 25 minutes"*, and *"good night"*.

---

### AGENT G — Personal Profile, Encrypted Storage, Multimodal Gate & v1 Release Polish (`T-083`, `T-084`, `T-062`)
**Assigned Tasks:** `T-083`, `T-084`, `T-062`
**Goal:** Add a clean local profile & memory manager, evaluate encrypted storage and multimodal Gate L capabilities, and polish `README.md` + `NOTICE` for v1 release.

**Scope & Requirements:**
1. **Editable Profile & Memory Viewer (`T-083`):**
   - Add a local UI screen/section to view, edit, and individually delete entries in `PersonalMemoryStore` (`files/memory.md`) plus a "Clear all local data" control (confirmed).
   - Evaluate and document Android Keystore / encrypted file storage (without deprecated `EncryptedSharedPreferences` pitfalls) before migrating sensitive personal notes.
2. **Multimodal & Smart-Home Feasibility Gate (`T-084`):**
   - Write a debug-only Gate L check verifying whether the installed `gemma-4-E2B-it.litertlm` + `litertlm-android:0.18.0` accepts image input on the iQOO 12 before implementing camera/screenshot Q&A or receipt capture.
   - Keep smart-home integrations (Home Assistant REST API / MQTT) gated behind an explicit user-configured local URL + token check; never use `AccessibilityService`.
3. **v1 Documentation & License Audit (`T-062`):**
   - Update `README.md` with accurate setup instructions (`local.properties` keys, `adb push` model instructions, feature list, privacy guarantees, build/test commands).
   - Audit `gradle/libs.versions.toml` and `app/src/main/assets/licenses/` so `NOTICE` lists every shipped third-party dependency, font, model, and runtime with its exact license.

**Owned Files:** `ui/MemoryScreen.kt`, `data/PersonalMemoryStore.kt`, `README.md`, `NOTICE`, `docs/PROGRESS.md`, `docs/TASKS.md`.

**Non-Goals:** Do not enable AccessibilityService automation or cloud-sync personal memory.

**Acceptance Criteria:**
- Memory viewer supports list, individual delete, and confirmed wipe with persistence across app restart.
- `NOTICE` matches 100% of dependencies in `libs.versions.toml`; `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` all pass with 0 errors.

---

## 4. Owner-Only (`[HUMAN]`) Checklist (Outside Coding Agents)
- **Keys (`T-057` / `T-055`):** Add `BRAVE_API_KEY` or `SEARCH_API_KEY` + `SEARCH_ENGINE_ID` (and optional `GEMINI_API_KEY`) to `local.properties`.
- **Benchmarks (`T-061`):** Run the 1-hour idle battery/RAM session and record end-to-end timings in `docs/benchmarks.md`.
- **Phone Acceptance Sweep:** Run one 10-minute iQOO 12 voice test pass to tick off `T-070`, `T-075`, `T-076`, `T-080`, `T-082`, `T-085`, and `T-086`.
