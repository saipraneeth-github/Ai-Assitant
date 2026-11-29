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
`Utterance`, `Match`, `Source`, `AssistantResponse`, `PendingAction`, `Skill`, `SkillContext`, `SttEngine`,
`SttResult`, `TtsEngine`, `Orchestrator`, `SkillRouter`. Starter code is in app/src/main/.../core/.
Changing a contract requires owner approval and an update to this file.

Other contracts (create when their task arrives):
```kotlin
// LlmEngine — owner-approved shape (T-051/T-052). Lives in llm/LlmEngine.kt.
interface LlmEngine {
    val isLoaded: Boolean
    suspend fun load()
    suspend fun generate(prompt: String, maxTokens: Int = 200): String
    fun generateStream(prompt: String, maxTokens: Int = 200): Flow<String>   // tokens as they arrive
    fun unload()
}
interface SearchProvider { val id: String; suspend fun answer(query: String): WebAnswer? }   // null = failed, try next
data class WebAnswer(val spoken: String, val keyPoints: List<String>, val sources: List<Source>)
enum class AssistantMode { ONLINE, PRIVATE, OFFLINE }
```

`ModelManager` (llm/, T-051) owns model files in `filesDir/models/` (download/resume, SHA-256 when
published, progress as a `StateFlow`, delete, free space). Owner additions: per-model
`keepAliveMinutes`, `preload()`, and `onTrimMemory() -> unload()`. Downloads run in the
application-owned scope so they survive rotation. The concrete `LlmEngine` is injected in T-052.

## 5. Threading rules
- `SpeechRecognizer` must be created and called on the **main thread**. `AndroidSttEngine` wraps this with `withContext(Dispatchers.Main)`.
- `TextToSpeech` callbacks arrive on arbitrary threads. Bridge with `suspendCancellableCoroutine`.
- Network, Room, file, and LLM work run on `Dispatchers.IO` / `Dispatchers.Default`. LLM calls are serialized with a `Mutex`.
- Never use `GlobalScope`. The Orchestrator scope is owned by `AppContainer` (`SupervisorJob + Dispatchers.Main.immediate`).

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
