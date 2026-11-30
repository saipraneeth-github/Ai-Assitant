# ARCHITECTURE

## 1. One turn of conversation

```
Trigger (button/widget/tile/headset)
  → Orchestrator.onTrigger()
  → state=LISTENING   SttEngine.listen()  → SttResult
  → state=THINKING    SkillRouter.handle(utterance, pending?)
        ├─ if pending action exists → pending.onReply(utterance)
        └─ else every Skill.match() → highest score wins → Skill.run()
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

## 3. Module boundaries (who may import whom)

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
// AppContainer passes ModelManager.modelsDirFor(context) and settings.idleTimeoutMs.
class ModelManager(engineFactory: (File) -> LlmEngine, scope: CoroutineScope, val modelsDir: File, idleTimeout: Flow<Long>) {
    /** The ONLY LlmEngine the rest of the app uses. Wraps the runtime engine: lazy load, idle timer, busy tracking. */
    val llm: LlmEngine
    val active: ModelInfo
    fun modelFile(info: ModelInfo): java.io.File     // getExternalFilesDir("models"), fallback filesDir/models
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
enum class AssistantMode { ONLINE, PRIVATE, OFFLINE }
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
- `SpeechRecognizer` must be created and called on the **main thread**. `AndroidSttEngine` wraps this with `withContext(Dispatchers.Main)`.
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
| Score | Meaning |
|---|---|
| 1.0 | Exact command pattern (e.g. "set a timer for 5 minutes") |
| 0.7 | Loose pattern (keyword plus parsed slot) |
| 0.3 | Catch-all (web search for "what is…", "who is…") |
Ties: the first skill in the registered list wins. Register specific skills before the web skill.

## 8. How to add a Skill (5 steps)
1. Add the rows to `docs/SPEC_INTENTS.md`: phrases, slots, spoken reply, failure replies.
2. Write a pure parser function (no Android types) plus unit tests from those rows.
3. Implement `Skill` (copy `TimerSkill.kt`). `match()` is pure; `run()` does the Android work.
4. Register it in `AppContainer.skills` (before `WebSkill`).
5. Add a manual test line to `docs/TASKS.md` and tick the box.

## 9. Mode switch (web)
`AssistantMode` is stored in DataStore. WebSkill chooses providers in order:
- ONLINE:  GeminiGroundedSearch → PrivatePipeline (if a search key exists) → openInGoogle
- PRIVATE: PrivatePipeline → openInGoogle
- OFFLINE: say "I'm offline", and offer cached summaries if available.
The UI always shows the current mode.

## 10. Audio routing (P3)
`AudioSessionManager.prepare()` → if a Bluetooth headset is connected, `AudioManager.setCommunicationDevice(btDevice)` (API 31+).
After the turn, `clearCommunicationDevice()`. Fall back to the phone mic or speaker if no headset. The Bluetooth device
list comes from `audioManager.availableCommunicationDevices` (verify the current API). Phone calls themselves are
routed by the system dialer, so do not touch routing for them.
