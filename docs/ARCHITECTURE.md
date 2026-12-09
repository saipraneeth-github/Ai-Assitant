# ARCHITECTURE

## 1. One turn of conversation

```
Trigger (button/widget/tile/headset)
  → Orchestrator.onTrigger()
  → state=LISTENING   SttEngine.listen()  → SttResult
  → state=THINKING    SkillRouter.handle(utterance, pending?)
        ├─ if pending action exists → pending.onReply(utterance)
        └─ else check exact saved correction and collect rule matches
           ├─ unique best match → tool policy → Skill.run()
           ├─ tied best matches → ask user to rephrase
           └─ if unmatched → local Gemma proposal → schema and tool policy or local chat
  → AssistantResponse(spoken, display, keyPoints, sources, pending, needsPermission)
  → state=SPEAKING    TtsEngine.speak(spoken); UI shows display/keyPoints/sources
  → if response.pending != null → listen again (yes/no or dictation), else state=IDLE
```

## 2. State machine

```
IDLE ──trigger──► LISTENING ──text──► THINKING ──response──► SPEAKING ──done──► IDLE
  ▲                  │ failure                                   │ pending != null
  │                  ▼                                           ▼
  └────────────── SPEAKING(error msg)                       LISTENING (follow-up)
Any state ──trigger again or cancel()──► IDLE (stop STT/TTS, drop pending)
```

Within LISTENING, the on-device recognizer owns one Android recognizer per segment. Command
capture returns the first usable final phrase. Optional dictation stitches finalized segments if
speech resumes within a three-second window after the new recognizer is ready. Use transcript
submits the visible text when tapped. A recognition timeout
never submits a partial. A short confirmation session accepts only a final result and never stitches.
Recognizer startup and the whole listening turn have time limits. Playback also has limits for
initialization and missing utterance callbacks. Follow-up listening waits for playback to return.
The Talk button can interrupt playback and listen for the current reply. Normal speech partials
appear in the live transcript and only finalized speech reaches the router.

The orchestrator publishes an approval card for each pending Confirm. The card shows the action
preview, expires after 45 seconds, and carries an ID for that prompt. Taps and typed replies use
the same confirmation path as voice. A tap from an expired or replaced card cannot claim the
current confirmation.

DataStore saves speech language, capture mode, voice ID, and playback speed together. The
recognizer reads the saved locale at the start of a listen, and all stitched segments keep it.
Playback uses an installed offline voice for the selected language. Automatic voice prefers
the selected region. If the saved voice is unavailable, another installed voice for that
language can be used. The app's command grammar remains English.

## 3. Module boundaries (who may import whom)

Keep a single Gradle module, `:app`, and wire the dependencies in `AppContainer`. The boundaries
below can become Gradle modules later if independent build or release needs justify it.

| Package | Ownership |
| --- | --- |
| `ui`, `voice` | Compose 4-tab UI (`Assistant`, `Memory`, `IR Lab`, `Engine`) + Settings/Commute/Diagnostics/Interpreter overlays, unified on-device/Android STT, Android TTS, opt-in wake word, BT commute routing |
| `core` | Turn state, source of input, rule-first router, pending approvals and permission results |
| `nlu` | Pure rule and JSON parsers |
| `skills` | Typed tool catalog, dispatch policy, and deterministic Android or repository adapters |
| `ir` | Consumer IR transmitter, Flipper `.ir` parser/serializer, remote & macro persistence |
| `llm` | LiteRT-LM, model files, cancellation and warm/idle lifecycle |
| `data`, `web` | Room, DataStore, AES-256-GCM at-rest `LocalFileCrypto` stores, and network clients behind explicit approval |
| `service` | Voice interaction & recognition services, microphone FGS, tile, notification access (incl. Maps traffic alerts), reminders & daily digest |

Voice or typed input enters the same router. External data is rejected before it can match a
rule, reach the model, or answer a pending confirmation. On a rule miss, Kotlin selects relevant
tool declarations and asks Gemma for a proposal. Validation precedes approval or execution.
Ordinary conversation goes to a separate offline Gemma answer prompt with no tool dispatch.
The prompt includes up to six recent local question-and-answer pairs. Chat History saves encrypted sessions (`LocalFileCrypto` AES-256-GCM)
in app-private storage and rehydrates recent exchanges when a chat reopens from the **Memory** tab. Conversation history
stays out of web requests and the action prompt. “Clear conversation context” clears the active
model context. Saved sessions can be removed from **Memory → Chats**.
Recognized arithmetic expressions go straight to Kotlin. Detected word problems may use Gemma
to extract a single calculate expression, which Kotlin validates and evaluates. Both paths read
back the expression and result. Explicitly live questions and a model reply
of `NEED_WEB` can offer a lookup in Private or Online. Enablement and per-query approval
gate network requests. A response reaches the transcript and, for voice turns, Android TTS. An SMS
or calendar draft ends at Android's review screen. Use the explicit `EXTERNAL_CONTENT` origin for
future notification, email, webpage, and document adapters. Derive that origin at the adapter.
The current voice entry points are user-triggered. Android 12 and newer restrict foreground-service
starts from the background. Calendar and SMS handoffs assume a foreground interaction and a
compatible app. Calendar drafts use the public insert intent with no Calendar permission.

| Package | May depend on | Must NOT depend on |
|---|---|---|
| `core` | Kotlin stdlib, coroutines, android.content.Context (type only) | any other app package |
| `voice` | `core` | `skills`, `web`, `llm`, `ui` |
| `skills` | `core`, `data`, `web`, `llm` | `ui`, `voice` implementations |
| `web` | `core` | `skills`, `ui` |
| `llm` | `core` | `skills`, `web`, `ui` |
| `data` | `core` | `ui`, `skills` |
| `ui` | everything (composition root only through `AppContainer`) | |

## 4. Contracts live in `core/`
Contracts: `Utterance`, `Match`, `Source`, `AssistantResponse`, `PendingAction`, `Skill`, `SkillContext`,
`SttEngine`, `SttResult`, `TtsEngine`, `Orchestrator`, `SkillRouter`, **`LlmEngine`, `LlmException`**.
Pure helpers also in `core/`: `SentenceChunker`, `SummaryStreamParser`, `speakStream`.
Changing a contract needs owner approval and an update to this file. (LlmEngine change approved: D11.)

### 4.1 LlmEngine (approved, D11)
```kotlin
package com.example.myassistant.core

import kotlinx.coroutines.flow.Flow

class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface LlmEngine {
    val isLoaded: Boolean

    /** Loads the model if not loaded. Safe to call repeatedly. Throws LlmException (missing file, bad format, out of memory). */
    suspend fun load()

    /** Cold flow of text DELTAS (new text only, not cumulative). Collecting starts generation. */
    fun generateStream(prompt: String, maxTokens: Int = 200): Flow<String>

    /** Convenience: collects the whole stream. Implementations normally do not override this. */
    suspend fun generate(prompt: String, maxTokens: Int = 200): String =
        buildString { generateStream(prompt, maxTokens).collect { append(it) } }

    /** Frees model memory. Must be safe when not loaded. Never called mid-generation by ModelManager. */
    fun unload()
}
```
Semantics (every implementation and fake must obey these):
| Rule | Detail |
|---|---|
| Deltas | The concatenation of all emitted strings equals the full output. A delta may end mid-word. |
| Cold + cancellable | Nothing runs until collected. Cancelling the collector stops generation. If the runtime cannot be interrupted, discard further tokens and keep the mutex held until the runtime finishes. |
| Auto-load | `generateStream` calls `load()` first if `!isLoaded`. |
| Serialized | One generation at a time (Mutex inside the engine). Others suspend. |
| Errors | Emit what was produced, then throw `LlmException`. Prompt longer than context → `LlmException("prompt too long")`. Never throw raw runtime exceptions. |
| Threads | Collectable from any dispatcher. The engine uses its own dispatcher (`flowOn`) for native work. |
| Limits | `maxTokens` is a hard cap. The context cap (4k) is engine configuration, not part of the interface. |

### 4.2 ModelManager (in `llm/`, decorator over the runtime engine)
```kotlin
data class ModelInfo(val id: String, val fileName: String, val sha256: String? = null)

// modelsDir + idleTimeout are injected instead of Context/SettingsStore so unit tests need no Android.
// AppContainer passes the external and internal model directories and settings.idleTimeoutMs.
class ModelManager(engineFactory: (File) -> LlmEngine, scope: CoroutineScope, val modelsDir: File, idleTimeout: Flow<Long>, internalModelsDir: File? = null) {
    /** The ONLY LlmEngine the rest of the app uses. Wraps the runtime engine: lazy load, idle timer, busy tracking. */
    val llm: LlmEngine
    val active: ModelInfo
    fun modelFile(info: ModelInfo): java.io.File     // prefers a readable model staged in filesDir/models
    fun isInstalled(info: ModelInfo): Boolean
    suspend fun verify(info: ModelInfo): Boolean     // SHA-256 if given, else file exists and size > 0
    fun switchTo(info: ModelInfo)                    // unloads the current model first; one model in RAM at a time
    fun preload()                                    // fire-and-forget load(); call when a web/summarize intent starts
    fun onTrimMemory(level: Int)                     // unload if idle and (level == RUNNING_CRITICAL || level >= BACKGROUND)
    var idleTimeoutMs: Long                          // global, default 10 min, from SettingsStore
}
```
Rules: never unload while a generation is running (busy counter). The idle timer restarts when a generation finishes.
v1 gets the model file by side-loading (adb push); there is no in-app download or token handling.
`MyAssistantApp.onTrimMemory` forwards to `ModelManager.onTrimMemory`. Constants verified against AOSP
`ComponentCallbacks2` (2026-11-29): RUNNING_CRITICAL=15, BACKGROUND=40, MODERATE=60, COMPLETE=80; unload when idle and
(level == 15 || level >= 40). `switchTo` throws IllegalStateException while a generation is running.

### 4.3 Other contracts (create when their task arrives)
```kotlin
interface SearchProvider { val id: String; suspend fun answer(query: String): WebAnswer? }   // null = failed, try next
data class WebAnswer(val spoken: String, val keyPoints: List<String>, val sources: List<Source>)
enum class InternetLookups { ASK_FIRST, SEARCH_ONLY, OFF }
```

### 4.4 Streaming speech flow (D12)
```
LlmEngine.generateStream ─deltas─► SummaryStreamParser ─sentences─► Channel ─► TtsEngine.speak (one at a time)
                                         └─ finish() → Result(remaining, summary, keyPoints) ─► UI (display + keyPoints)
```
A skill that streams speaks inside `run()` through `speakStream(...)` and returns
`AssistantResponse(spoken = "", display = summary, keyPoints = ..., sources = ...)`.
The Orchestrator does not speak a blank `spoken`. While streaming, the state stays THINKING (acceptable for v1).
The same `SummaryStreamParser` also parses non-streamed text (Gemini online answers): `feed(all)` then `finish()`.

## 5. Threading rules
- Assistant and AI Chat use `AndroidSttEngine`. English Command mode tries the installed Moonshine pack first. If it returns no text or fails to decode, the next installed local decoder can use the same audio. Dictation and confirmation keep their Android on-device recognizer behavior.
- Interpreter, reminder replies and system recognition use `UnifiedSpeechEngine`. When a local model is unavailable, they can use Android's on-device recognizer with or without connectivity. The app container binds only local speech recognition backends. The shared foreground service serializes microphone access, and its Stop action cancels the current microphone owner.
- `SpeechRecognizer` must be created and called on the **main thread**. `EmergencyAndroidSttFallback` enters the main dispatcher after the shared PCM recorder releases the microphone.
- `TextToSpeech` callbacks arrive on arbitrary threads. Bridge with `suspendCancellableCoroutine`.
- Network, Room, file, and LLM work run on `Dispatchers.IO` / `Dispatchers.Default`. LLM calls are serialized with a `Mutex`.
- Never use `GlobalScope`. The Orchestrator scope is owned by `AppContainer` (`SupervisorJob + Dispatchers.Main.immediate`).

- LLM generation runs on the engine's own dispatcher. TTS playback runs in a single consumer coroutine (`speakStream`), so sentences never overlap.
- `speakStream` must stop speech if the collector is cancelled or fails (it calls `tts.stop()`).

## 6. Error contract
- Skills may throw `PermissionNeeded(permission)`; the router converts this into `AssistantResponse(needsPermission=…)` and a spoken explanation. The UI shows the permission prompt, and the user retries.
- Skills should otherwise return friendly failure responses themselves. The router wraps `run()` in a catch-all as a last resort.
- `CancellationException` is always rethrown.

## 7. Scoring convention for `Skill.match`

The local model fallback runs after rule matches and before broad web questions. `LocalToolRegistry`
defines a name, description, JSON schema, typed arguments, validation, permission policy and handler
per tool. Keyword scoring selects up to six enabled tools and limits dispatch to the same set.
The schema is a flat object discriminated by `intent`. Every slot is required, extra slots are
forbidden, and only explicitly nullable slots accept `null`. `{"intent":"none"}` declines a tool.

| Intent | Slots | Built-in policy |
| --- | --- | --- |
| `set_timer` | `duration` (nullable literal) | Auto-run after Kotlin computes the seconds |
| `create_calendar_event` | `title`, `start`, `end` (exact local ISO timestamps) | Ask, then open the Android calendar draft |
| `send_sms_draft` | `recipient`, `body` | Ask, then open the SMS draft |

The rule parser also accepts explicit carrier SMS sends. This path requires confirmation of the
resolved recipient, number ending, and message text. Android permission and the default SMS SIM
are checked before handoff. Model proposals and routine SMS handoffs use drafts.
| `add_note` | `text` | Auto-run after matching the complete requested note |
| `reminder` | `text`, `time` (nullable literal) | Parse in Kotlin and clarify a missing hour period |

The parser can remove a JSON code fence or BOM. On an invalid proposal, Nova uses a Kotlin
adaptation of task-level refinement from [Google Research Harness²](https://github.com/google-research/harness2).
Gemma proposes an action. Kotlin probes it against the existing schema, enabled tools, and
argument validators before dispatch. A rejection gives Gemma fixed format or validation
feedback for one revision within the original deadline. Only an accepted proposal can advance
to the normal dispatcher or confirmation. The app uses LiteRT-LM for both generations.
The scope is one request at a time. Nova discards the revision instructions after the turn.
On a rule miss, the local classifier can also select a registered production skill and
translate an indirect request into that adapter's command form. The selected adapter
must parse the proposal. Agenda and list reads use the regular policy-wrapped skill.
Other delegated operations preview the interpreted command before passing it to the same
handler. The classifier can ask one clarifying question. Broad web-question matches
also try local classification before conversational answering.
It rejects duplicate or extra keys, unsupported types and fabricated draft arguments. Gemma sees
a stable instruction prefix plus selected examples and current input. The adapter creates a new
LiteRT-LM conversation per generation, so prefix KV reuse requires a separate runtime benchmark.
If a native cancellation has no terminal callback, the app returns control to the user and keeps
the native conversation and engine isolated. Further model work can resume after native cleanup.
The deterministic path stays available while the model drains.
Up to six accepted fallback requests are held in RAM, and “Clear conversation context” clears them.
Explicit search goes through a deterministic skill. On fresh installs, Online is selected.
Every lookup still asks first. Approval is limited to the destination and query shown.

Confirmation is handled before any tool or fallback. Unclear replies are asked for once, and a
transient microphone failure gets a retry. After repeated misses, tapping Talk can resume a
confirmation for up to 45 seconds from creation. Stop or an explicit denial cancels the action.
A standalone confirmation reply without a pending action receives a local explanation.

The 20-case JSON fixture in `app/src/test/resources/tool-golden.json` runs with unit tests using
scripted model replies. A real Gemma smoke test separately checks representative proposals. Model
releases should run a larger device corpus and report valid first responses, valid responses after
retry, exact expected slots, policy correctness, and latency independently. The 95% target applies
to measured real model outputs.

Next foundation slice adds a Room action log containing operation type, timestamp, result, and an
opaque record identifier. Keep message text, queries, contact names and note content out of that log.
Use one Room transaction when recording an undoable local write, and undo by stable record ID.
For native app handoffs, log the handoff result. Persisted policy overrides must preserve mandatory
confirmation. Verify encrypted persistent storage independently before expanding memory.

| Score | Meaning |
|---|---|
| 1.0 | Exact command pattern (e.g. "set a timer for 5 minutes") |
| 0.7 | Loose pattern (keyword plus parsed slot) |
| 0.3 | Catch-all (web search for "what is…", "who is…") |
Equal highest scores ask for clarification and record a payload-free ambiguity event.

## 8. How to add a Skill (5 steps)
1. Add the rows to `docs/SPEC_INTENTS.md`: phrases, slots, spoken reply, failure replies.
2. Write a pure parser function (no Android types) plus unit tests from those rows.
3. Implement `Skill` (copy `TimerSkill.kt`). `match()` is pure; `run()` does the Android work.
4. Register it in `AppContainer.skills` (before `WebSkill`).
5. Add a manual test line to `docs/TASKS.md` and tick the box.

## 9. Internet lookups

DataStore stores a lookup preference. The prototype's Offline, Private, and Online controls
disable new lookups, limit in-app lookup to search providers, or also allow Gemini grounding.
Explicit searches and clearly live questions bypass the local model.
Moderately time-sensitive questions get a local answer and can show a Check online button.
Explicit uncertainty in a local answer can also offer that button. Pressing it opens the approval card.

WebSkill selects one configured destination in order: Google Programmable Search, Brave Search,
then Google Gemini with Search grounding. With no configured provider, it can offer Google Search
in the browser. A failed provider requires a separate browser approval. The card previews the exact
query before sending. Offline and loss of connectivity block new requests and allow cached
answers. Changing to Private also revokes a pending Gemini lookup.
Weather names Open-Meteo and shows the city before resolving its coordinates.
T-055 tracks local synthesis over fetched articles.

## 10. Audio routing (P3)
Before each assistant microphone capture, `AudioSessionManager.prepare()` checks
`availableCommunicationDevices` and requests a sole or already-active Bluetooth device.
It waits up to 1.8 seconds for Android to report the requested communication route. Capture
uses the system route when routing times out. Release runs when capture ends, before tool
dispatch or speech playback. Android controls the call route during phone calls.
