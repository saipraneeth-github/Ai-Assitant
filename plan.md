# MyAssistant: Project Plan

> Personal on-device AI voice assistant for Android.
> Status legend: [ ] todo · [~] in progress · [x] done · ⚠ verify before use

---

## 1. Goals and Non-Goals

**Personal-use acceptance (2026-12-12).** Jarvis is a personal assistant first. The owner's iQOO 12 (I2220, observed Android 16/API 36) is the acceptance device; other handsets are best effort. The distribution goal is tunable source on GitHub, not Play Store distribution or a public APK. Before sharing source, verify a clean setup, keep iQOO tuning separate from portable defaults, and exclude keys, recordings, personal settings and local data.

**Current non-mic batch.** Reject one-off day/date or repeating schedules that the Clock handoff cannot represent; preserve approval and outcomes through custom routines; require grounded model suggestions for selected actions and private reads; keep notification readback to unlocked app counts; make passive memory an explicit opt-in. Use fake actions and data in the PC suite, then verify the changes together on the owner's phone. Leave the microphone pipeline and settings unchanged in this batch. See [the combined acceptance checklist](docs/android-personal-safety-batch.md).

**Goals**
- Voice in / voice out, push-to-talk first.
- Everyday utilities: timers, alarms, reminders, notes, lists, SMS drafts, navigation, weather.
- Voice calls with Bluetooth headset/car routing.
- Web Q&A with Google-quality results, spoken summary, ranked key points, and sources.
- Private mode: local LLM summarizes fetched pages (only the search query leaves the phone).
- Everything that can run locally does.

**Non-goals (for now)**
- Hosting any server or cloud backend
- Call recording or transcription (not possible on stock Android)
- Scraping google.com results (terms violation, fragile)
- Always-on wake word in v1
- iOS support

---

## 2. Device and Constraints

| Item | Value | Implication |
|---|---|---|
| SoC | Snapdragon 8 Gen 3 | Comfortable with 1B–4B LLMs at 4-bit; skip NPU for v1 |
| RAM | 16 GB | Budget: ASR 0.5 GB + LLM 2–3 GB + TTS 0.1 GB; lazy-load the LLM |
| Storage | 512 GB | Plenty for several models (each 0.1–3 GB) |
| OS | Android 14/15 (assumed) | Foreground-service and mic restrictions apply |
| Min SDK | 31 | `setCommunicationDevice()` for Bluetooth routing |

---

## 3. Decision Log

| # | Decision | Reason |
|---|---|---|
| D1 | Native Android, Kotlin + Compose | All hard features (Telecom, Bluetooth, alarms, services, on-device AI) are native APIs |
| D2 | Push-to-talk before wake word | Android 14+ background mic rules and battery |
| D3 | Rules first, LLM fallback | Deterministic, fast, and avoids hallucinated actions |
| D4 | Utilities before web/LLM | Gives a useful assistant sooner and de-risks the hardest part |
| D5 | Gemini + Google Search grounding for default web Q&A | Closest legitimate equivalent to Google AI Mode; no public AI Mode API exists |
| D6 | Private mode via search API + local LLM | Keeps page content and summarization on-device |
| D7 | Android `SpeechRecognizer` (on-device) + `TextToSpeech` in v1 | Zero setup; upgrade to sherpa-onnx (Whisper/Piper) later |
| D8 | Everything behind interfaces | Swap engines without rewriting the app |
| D9 | Study GPL projects, don't copy their code | License hygiene |
| D10 | Owner's target: Gemma-4-E2B-it, with LiteRT-LM Android as the runtime candidate and Gemma3-1B-IT as a low-memory fallback | Gallery 1.0.23, vivo I2220, GPU, 800/200/5: E2B prefill 1651 tok/s, decode 36.1 tok/s, TTFT 0.51 s, warm load 6.1 s, footprint 1.4-1.6 GiB. Gate L (T-050b) verifies the model in MyAssistant. Repeat the quality and format tests with the selected build. |
| D11 | LlmEngine gains `generateStream(): Flow<String>`; ModelManager holds one model, one global idle timeout (default 10 min), unloads on memory pressure, preloads on web/summarize intent | Streaming lets TTS start about 1.5 s after load. Per-model keep-alive dropped because E2B loads in 6 s. Approved by owner. |
| D12 | Speech starts from the first complete sentence of SUMMARY; KEY POINTS are never spoken, only displayed | Lowest perceived latency, and long lists are bad to listen to |
| D13 | Prioritize voice media controls, then Gemma-assisted capture and follow-up | Explicit commands go directly to Android skills. Gemma proposes notes and follow-ups from natural speech. The app validates drafts before applying them. See T-070–T-074 in the task tracker. |

---

## 4. Feature Tiers

### Tier 1: v1
- [ ] Push-to-talk voice loop (STT -> parse -> act -> TTS)
- [ ] Timers, alarms, reminders, notes, shopping/to-do lists
- [ ] Calls by voice (contact lookup + confirmation) with Bluetooth routing
- [ ] SMS drafts and voice-dictated messages (spoken confirmation)
- [ ] Web Q&A via Gemini grounded search -> spoken summary + ranked key points + sources
- [ ] "Open in Google AI Mode" fallback
- [ ] Summarize shared URL/text/clipboard (share sheet), private pipeline with local LLM
- [ ] Weather (Open-Meteo)
- [ ] Navigation (`google.navigation:` intent), open apps, flashlight, volume

### Tier 2: v1.5
- [ ] Private-mode toggle (Programmable Search or Brave + local LLM)
- [ ] Morning briefing (weather, calendar, reminders, headlines)
- [ ] Calendar read/create
- [ ] Media control (media key events)
- [ ] Read notifications aloud (`NotificationListenerService`) + quick replies
- [ ] Car mode (auto-start on car Bluetooth connect)
- [ ] Short conversation memory for follow-ups
- [ ] Two-person offline interpreter (T-079): alternate spoken turns, show both texts, and read each translation aloud.
- [ ] Camera/screenshot text -> summary (ML Kit OCR + LLM)
- [ ] sherpa-onnx upgrade (Whisper ASR, Piper TTS) and opt-in wake word
- [ ] Default assistant role (`ROLE_ASSISTANT`)

### Tier 3: v2
- [ ] Local RAG over notes/PDFs/saved articles (embeddings + vector index)
- [ ] Voice memos with Whisper + auto-summary
- [ ] Incoming-call announcements and voice answer (`ANSWER_PHONE_CALLS`)
- [ ] LLM function calling (replace regex with tool-calling model)
- [ ] Routines ("good night") + optional Tasker/Home Assistant hooks
- [ ] Accessibility-service app control (last, risky)

---

## 5. Architecture

### 5.1 On-device vs network

| On the phone | Needs internet |
|---|---|
| STT, TTS, intent parsing, routing | Gemini grounded search (online mode) |
| Local LLM summaries, key points | Search API call (private mode) |
| Notes, reminders, contacts, settings | Fetching web pages, weather |

### 5.2 Component diagram

```
 TRIGGERS: button / widget / QS tile / headset button / (later) wake word
          │
          ▼
 AudioSessionManager ◄──► BluetoothAudioLayer (SCO/BLE mic, A2DP out)
          │
          ▼
 SttEngine (Android on-device → later sherpa-onnx/Whisper)
          │
          ▼
 IntentParser: 1) regex/rules  2) LLM→JSON fallback (v1.5+)
          │
          ▼
 ActionRouter ──► Skills: Timer · Alarm · Reminder · Notes · Lists · Call
          │                SMS · Navigation · Weather · Media · Calendar · Web
          ▼
 AssistantResponse(spoken, display, keyPoints, sources, expectsFollowUp)
          │
          ├──► TtsEngine (Android TTS → later Piper) ──► speaker/BT
          └──► UI (full text, highlights, source links)

 WEB SKILL
  mode=ONLINE : GeminiGroundedSearch → answer + citations
  mode=PRIVATE: SearchProvider(Programmable|Brave) → fetch → Jsoup+Readability4J
                → sentence split → TextRank (+boosts) → top ~10 sentences
                → LlmEngine (summary + ranked key points)
  fallback    : openInGoogle(query, aiMode=true)
```

### 5.3 Package layout

```
com.example.myassistant/
  ui/        Compose screens, share-target activity, widget, QS tile
  voice/     SttEngine, TtsEngine, AudioSessionManager, BluetoothRouter
  nlu/       Command, IntentParser, (later) LlmIntentFallback
  skills/    Skill interface + one file per skill
  web/       SearchProvider, GeminiGroundedSearch, ProgrammableSearch,
             BraveSearch, PrivatePipeline, ReadabilityExtractor, TextRank
  llm/       LlmEngine, MediaPipeEngine / LlamaCppEngine, ModelManager
  data/      Room DB (notes, reminders, lists), SettingsStore
  service/   AssistantForegroundService, NotificationListener, CarModeReceiver
```

### 5.4 Core interfaces

```kotlin
interface SttEngine { fun listen(onText:(String)->Unit, onError:(String)->Unit); fun stop() }
interface TtsEngine { fun speak(text:String, onDone:()->Unit = {}); fun stop() }
interface LlmEngine { suspend fun load(); suspend fun generate(prompt:String, maxTokens:Int=200):String; fun unload() }
interface SearchProvider { suspend fun answer(query:String): WebAnswer? }

data class WebAnswer(val spoken:String, val keyPoints:List<String>, val sources:List<Pair<String,String>>)
data class AssistantResponse(val spoken:String, val display:String = spoken,
    val keyPoints:List<String> = emptyList(), val sources:List<Pair<String,String>> = emptyList(),
    val expectsFollowUp:Boolean=false)

interface Skill {
    val name: String
    fun match(text:String): SkillMatch?          // null = not mine
    suspend fun run(match:SkillMatch): AssistantResponse
}
```

(Skill and match pattern is inspired by Dicio's architecture; write our own implementation.)

---

## 6. Model Choices

| Role | v1 choice | Upgrade path | Notes |
|---|---|---|---|
| ASR | Android `SpeechRecognizer` (`createOnDeviceSpeechRecognizer`, API 33+) | sherpa-onnx Whisper-small or streaming Zipformer; Moonshine; Vosk as light fallback | Plain `createSpeechRecognizer` may use Google servers |
| TTS | Android `TextToSpeech` (Google voices) | Piper or Kokoro via sherpa-onnx | Offline voices need to be downloaded in system settings |
| LLM | Gemma-4-E2B-it (provisional, D10) | Gemma3-1B-IT (low memory); E4B only as optional quality mode later | Streamed output (D11); TextRank budget is a parameter (default 800 tokens, to be tuned after a 2,000-token benchmark) |
| Embeddings | None (TextRank) | all-MiniLM-L6-v2 via ONNX Runtime Mobile | For RAG in v2 |
| Wake word | None | openWakeWord / sherpa-onnx KWS / Porcupine | v1.5, opt-in |
| Tool-calling | Regex | FunctionGemma or similar ⚠ | v2 |

**Performance rules**
- Prefill (reading the prompt) is the slow part, so pre-shrink with TextRank to ≤ ~800 tokens.
- Cap output at ~200 tokens, context at 4k.
- Lazy-load the LLM and unload after ~2 min idle.
- Expect roughly 10–18 tokens/s on a 3B model (rough; measure it).

---

## 7. Web Search Strategy (Google)

| Tier | Option | Where | Notes |
|---|---|---|---|
| A (default online) | Gemini API + "Grounding with Google Search" (free key from Google AI Studio) | Cloud | Cited answers; query goes to Google; free-tier data may be used by Google; rate limits ⚠ |
| B (private) | Google Programmable Search (Custom Search JSON API) → fetch pages → local LLM | Search in cloud, summary local | ~100 free queries/day; availability for new users has been restricted ⚠ |
| C (hand-off) | Open `https://www.google.com/search?q=...&udm=50` in Custom Tab/Google app | Google's app | No text returned; `udm=50` for AI Mode ⚠ |
| D (alt private) | Brave Search API or SearXNG | Cloud/local | Non-Google fallback |
| E (on-device Google AI) | ML Kit GenAI / Gemini Nano via AICore | On-device | Only on supported devices ⚠ check support for my phone |

**Internet lookups:** Offline blocks requests, Private uses configured search providers, and Online
also allows Gemini grounding. The app displays the destination and exact query for approval.
A browser handoff has its own approval.

**Note:** There is no API for Google's "text reader". Android's `TextToSpeech` already uses Google voices by default on most phones.

---

## 8. Resource Map: Existing Projects to Learn From

> ⚠ Check each repo's latest commit, license, and Android build status before relying on it.

### 8.1 Closest reference app
| Repo | What to extract | License note |
|---|---|---|
| **Stypox/dicio-android** | Skill/intent-matching architecture, offline STT integration, how skills (timer, call, search, weather) are organized | Believed GPL-3.0 ⚠: read, don't copy |
| **google-ai-edge/gallery** | Official on-device LLM demo: model download, chat UI, performance display | Apache-2.0 ⚠ |

### 8.2 Local LLM
| Repo | What to extract |
|---|---|
| **google-ai-edge/mediapipe-samples** (LLM Inference Android) and **LiteRT-LM** | Easiest Kotlin path for Gemma-family models; APIs change often, so follow current docs |
| **ggml-org/llama.cpp** (`examples/llama.android`) | GGUF model support; GBNF grammars to force valid JSON for intent parsing |
| **shubham0204/SmolChat-Android** | Clean Kotlin + JNI wrapper around llama.cpp; model management; copy the structure ideas |
| **mlc-ai/mlc-llm** | GPU-accelerated Android inference (advanced, optional) |
| **a-ghorbani/pocketpal-ai** | React Native, but good reference for model download, quantization choices, benchmarks |
| **FunctionGemma / AI Edge function-calling guide** | v2 tool-calling ⚠ verify availability |

### 8.3 Speech
| Repo | What to extract |
|---|---|
| **k2-fsa/sherpa-onnx** | Best all-in-one toolkit: streaming ASR, Whisper, Piper/Kokoro TTS, VAD, keyword spotting, with Android demo apps and prebuilt models |
| **ggml-org/whisper.cpp** (`examples/whisper.android`) | Simple Whisper-on-device sample |
| **alphacep/vosk-api**, `vosk-android-demo` | Tiny streaming ASR fallback |
| **moonshine-ai/moonshine** | Small, fast edge ASR |
| **dscripka/openWakeWord**, **Picovoice Porcupine** | Wake word (Porcupine needs a free access key) |

### 8.4 Web extraction and ranking
| Resource | Use |
|---|---|
| **Jsoup**, **OkHttp** | HTML parsing and networking |
| **dankito/Readability4J** | Article body extraction |
| **ONNX Runtime Mobile** + `all-MiniLM-L6-v2` | Sentence embeddings (v2 RAG) |
| **TextRank** (original paper; Python `sumy` as reference) | About 60 lines in Kotlin |
| **Open-Meteo** | Free weather API, no key |
| **ai.google.dev**: Gemini API, Grounding with Google Search | Tier A |
| **Programmable Search Engine docs** | Tier B |
| **developers.google.com/ml-kit/genai** | Tier E |

### 8.5 Official Android docs to read
`SpeechRecognizer` / `createOnDeviceSpeechRecognizer` · `TextToSpeech` · `AudioManager.setCommunicationDevice` · Bluetooth SCO / LE Audio · `TelecomManager` · `AlarmClock` intents · `AlarmManager` / WorkManager · `NotificationListenerService` · foreground service types (`microphone`) · `VoiceInteractionService` / `ROLE_ASSISTANT` · Room · Compose

### 8.6 Discovery searches (GitHub, sort by recently updated)
`android offline voice assistant kotlin` · `llama.cpp android kotlin` · `sherpa-onnx android whisper tts` · `android wake word foreground service` · `readability android summarizer`
Also: r/LocalLLaMA, r/androiddev, sherpa-onnx and llama.cpp Discussions, Android Developers blog.

### 8.7 Study → Build loop (for every component)
1. Run the official sample unchanged on my phone; note speed and RAM.
2. Read the one file that matters.
3. Copy only the minimum idea behind my interface.
4. Write one test phrase that proves it end to end.

---

## 9. Roadmap

| Phase | Goal | Complexity | Time |
|---|---|---|---|
| P0 | Skeleton and permissions | Low | 2–3 days |
| P1 | Voice I/O loop | Low–Med | 3–5 days |
| P2 | Daily utilities | Low–Med | 5–7 days |
| P3 | Calls, SMS, Bluetooth, triggers | Medium | 5–7 days |
| P4 | Web Q&A (Gemini grounded) + Google hand-off | Medium | 4–5 days |
| P5 | Local LLM + private pipeline + share-sheet | **High** | 7–10 days |
| P6 | v1 polish and measurements | Low–Med | 3–4 days |
| P7+ | v1.5 / v2 features | Med–High | ongoing |

### P0: Skeleton
- [ ] Android Studio project (Kotlin, Compose, minSdk 31)
- [ ] Package layout from §5.3
- [ ] Permission-request flow with rationale text (RECORD_AUDIO, CALL_PHONE, READ_CONTACTS, POST_NOTIFICATIONS, BLUETOOTH_CONNECT)
- [ ] Secrets via `local.properties` → `BuildConfig` (Gemini key placeholder)
- [ ] `.gitignore` covers keys and model files
- **Test:** app launches, permissions prompt, nothing crashes if denied

### P1: Voice I/O
- [ ] `SttEngine` using on-device `SpeechRecognizer` (fallback to the standard one with a visible warning)
- [ ] `TtsEngine` using Android TTS
- [ ] Talk button -> listen -> echo back what was heard
- [ ] Handle errors (no speech, busy, no permission)
- **Test:** say "hello world" → the app speaks "You said hello world"

### P2: Utilities
- [ ] `Command` + rule-based `IntentParser` (15–20 phrases, see §10)
- [ ] `Skill` interface + `ActionRouter`
- [ ] Timer and alarm (`AlarmClock` intents)
- [ ] Notes, lists (Room)
- [ ] Reminders (`AlarmManager` exact alarm + notification; handle the exact-alarm permission)
- [ ] Weather (Open-Meteo)
- [ ] Open app, flashlight, volume, navigation intent
- **Test:** "set a timer for 5 minutes", "note buy milk", "add eggs to shopping list", "remind me at 6 pm to call dad", "what's the weather"

### P3: Calls, SMS, Bluetooth, triggers
- [ ] Contact lookup with fuzzy match + spoken confirmation ("Call Mom, yes or no?")
- [ ] `ACTION_CALL` (system dialer handles in-call Bluetooth automatically)
- [ ] SMS: dictate, read back, open prefilled `ACTION_SENDTO` draft
- [ ] `AudioSessionManager`: detect BT headset; `setCommunicationDevice()` for assistant mic + TTS; fall back to the phone
- [ ] Triggers: home-screen widget, Quick Settings tile, headset button (media session)
- **Test:** with BT headset: tap the widget, say "call Mom", mic and speech both route via headset; airplane mode still works for notes/timers

### P4: Web Q&A (online mode)
- [ ] `SearchProvider` interface and `GeminiGroundedSearch` (verify the model name and endpoint ⚠)
- [ ] Prompt format: `SUMMARY:` + ranked `KEY POINTS:`; parse the response and grounding citations
- [ ] UI: summary, ranked key points, tappable sources
- [ ] `openInGoogle(query, aiMode=true)` fallback
- [ ] Connectivity check and friendly offline message
- **Test:** "search for the latest news on electric cars" → spoken 2–3 sentences, 3–5 key points with sources on screen

### P5: Local LLM and private pipeline
- [ ] Run the official sample (MediaPipe/Gallery and/or llama.cpp Android) unchanged; record tokens/sec and RAM
- [ ] `ModelManager` (download, checksum, storage location)
- [ ] `LlmEngine` implementation with lazy load/unload
- [ ] `ReadabilityExtractor` (Jsoup + Readability4J)
- [ ] `TextRank` + position/number/entity boosts -> top ~10 sentences
- [ ] Summary prompt -> 3 sentences + 3–5 ranked key points
- [ ] Share-sheet target: "Summarize with MyAssistant"
- [ ] `ProgrammableSearch` or `BraveSearch` provider and PRIVATE mode toggle
- [ ] Highlight source sentences in the UI
- **Test:** share a news article → spoken summary in < ~20 s, key points shown, source link visible

### P6: v1 polish
- [ ] Mode indicator (ONLINE/PRIVATE/OFFLINE)
- [ ] Settings screen (keys, mode, voice, model)
- [ ] Battery and RAM check over a 1-hour session
- [ ] README with setup steps; NOTICE file for third-party licenses

### P7+: v1.5 / v2
Follow §4 Tier 2/3 in this order: sherpa-onnx ASR/TTS → morning briefing + calendar → notification reading + car mode → media control → wake word (foreground service) → `ROLE_ASSISTANT` → LLM intent fallback with GBNF JSON → RAG → function calling.

---

## 10. Starter Command Grammar (rules)

| Intent | Example phrases |
|---|---|
| Timer | "set a timer for 10 minutes" |
| Alarm | "wake me at 6:30", "set an alarm for 7 am" |
| Reminder | "remind me to X at/in …" |
| Note | "note …", "take a note …", "read my notes" |
| List | "add X to my shopping list", "what's on my list" |
| Call | "call/phone/dial NAME" |
| SMS | "text NAME saying …", "message NAME …" |
| Navigate | "navigate to …", "take me to …" |
| Weather | "what's the weather", "will it rain tomorrow" |
| Web | "search for / look up / tell me about / who is / what is …" |
| Summarize | "summarize this page/clipboard" |
| Device | "turn on the flashlight", "volume up", "open Spotify" |
| Meta | "private mode on/off", "stop", "cancel" |

Unmatched text: v1 asks "Do you want me to search the web for that?"; v1.5 hands it to the LLM-to-JSON fallback.

---

## 11. Permissions

| Permission | Used for | Ask when |
|---|---|---|
| RECORD_AUDIO | Speech input | First talk |
| CALL_PHONE | Direct calls | First call |
| READ_CONTACTS | Name → number | First call/SMS |
| POST_NOTIFICATIONS | Reminders, foreground service | First reminder |
| SCHEDULE_EXACT_ALARM / USE_EXACT_ALARM ⚠ | Accurate reminders | First reminder |
| BLUETOOTH_CONNECT | Detect and route headset | First BT use |
| READ_CALENDAR / WRITE_CALENDAR | Agenda (v1.5) | Calendar feature |
| Notification-listener access | Read notifications (v1.5) | Opt-in only |
| FOREGROUND_SERVICE_MICROPHONE | Wake word (v1.5) | Opt-in only |

Rule: ask in context with a one-line reason, and degrade gracefully if denied.

---

## 12. Challenges and Mitigations

| Challenge | Mitigation |
|---|---|
| Background mic limits (Android 14+) | Push-to-talk in v1; wake word later as an opt-in foreground service with a visible notification |
| Battery | Lazy-load models, unload when idle, "pause listening" toggle |
| Memory | Lazy-load the LLM, 4k context, one model loaded at a time |
| Thermal throttling | Shrink input first, cap output, avoid back-to-back long generations |
| Call control limits | v1: place calls only. Answer/hang-up needs extra permissions or roles (v2). No call transcription |
| Bluetooth quirks | A2DP has no mic; use SCO/LE Audio via `setCommunicationDevice`; fall back to the phone mic; test with both headset and car |
| Offline | Detect connectivity; utilities/notes/calls still work; cache recent summaries |
| Privacy | On-device STT; no transcript logging; encrypt notes (SQLCipher/EncryptedFile); disclose that online mode sends queries to Google |
| LLM hallucination | Summarize only supplied text; show sources; label model output |
| API changes (Gemini, Custom Search, MediaPipe) | Everything behind interfaces; verify docs before coding |
| API key exposure | `local.properties`/`BuildConfig` or encrypted prefs; never publish the APK or push the key |

---

## 13. Testing and Metrics

Track in `docs/benchmarks.md`:
- STT latency (end of speech → text)
- TTS start latency
- LLM load time, prefill and generation tokens/sec, peak RAM (per model)
- End-to-end "summarize article" time
- Battery drain per hour of idle and active use
- Bluetooth routing success on headset and car

Unit tests: `IntentParser` (many phrases), TextRank, Gemini response parser.
Manual script: the "Test" line under each phase.

---

## 14. Verification Checklist (before adopting any repo/API/model)

- [ ] Last commit within about 6 months, or the project is feature-complete
- [ ] License acceptable (MIT/Apache fine; GPL → study only, don't copy)
- [ ] Official Android demo builds with my Gradle/AGP version
- [ ] arm64 build runs with acceptable speed on my phone
- [ ] Models downloaded at runtime, not bundled in the APK
- [ ] API quotas, pricing, and availability checked for a new account today
- [ ] Added to NOTICE with license text

---

## 15. Open Questions

- [ ] Phone brand/Android version: does it support Gemini Nano/AICore (Tier E)?
- [ ] Can I still create a Programmable Search engine and key?
- [ ] Which 3B model is fastest and best on my phone (benchmark 2)?
- [ ] Headset/car model to test Bluetooth routing with?
- [ ] Preferred languages besides English?

---

## 16. This Week's Action List

1. [ ] Create the Gemini API key in Google AI Studio and test one grounded request using curl or a REST client
2. [ ] Clone and read `Stypox/dicio-android` (skills folder, intent matching); take notes only
3. [ ] Clone and run the `sherpa-onnx` Android demos (ASR and TTS)
4. [ ] Run Google AI Edge Gallery or the MediaPipe LLM sample, and record tokens/sec for a 1B and a 3B model
5. [ ] Start P0 using the Master Prompt

---

## 17. Deferred integrations: research toolkit and voice references (2026-12-12)

Status: first source implementation in place for Research, routine previews, and resumable workflows; handset acceptance pending. See [the first-slice acceptance checks](docs/android-preview-resume-research.md). Keep the Android microphone reliability work on its own track. Do not install a desktop CLI or switch the app's speech model based on this review.

### Read-only Research tool (build approved; independent of mic work)

- [Agent Reach](https://github.com/Panniantong/agent-reach) is an MIT-licensed Python CLI that selects tools per source and falls back when one is unavailable. Borrow the provider pattern and clear availability reporting, not its installer, browser sessions, account cookies, or all of its connectors.
- [x] Add consent-gated, online-only Research over existing search APIs. The first slice lists public GitHub repositories, READMEs, issues and releases, and indexed Reddit threads; no page fetch, no browser fallback, no silent conversion from Offline.
- [ ] Return source links and dates. Distinguish official project evidence, independent tests and firsthand reports. Say when there is no indexed result, a page cannot be read, or comments could not be checked. Treat retrieved text as evidence, never as permission to perform actions. Do not send audio, chat history, or private records as search context.
- [ ] Before direct Reddit search or comment retrieval, verify [Reddit's approval policy](https://support.reddithelp.com/hc/en-us/articles/42728983564564-Responsible-Builder-Policy) and [Data API rules](https://support.reddithelp.com/hc/en-us/articles/16160319875092-Reddit-Data-API-Wiki); use approved authentication, limits and retention handling. Public indexed links are the first release scope. No account sign-in or posting is needed for it.
- Acceptance: a fresh typed query such as "Find firsthand reports of Shruti on Android and show what was tested" returns relevant source links and accurately labels what was and was not verified. Test no results, duplicate results, inaccessible pages, blocked sources and offline operation. Confirm no regression in normal Web Q&A and that a research request cannot trigger device or account actions.

### Voice findings to carry into the speech plan

- [OpenUltron desktop source](https://github.com/codeWithNitish01/OpenUltron/blob/main/src/ultron/ultron_desktop.py#L425-L577) uses faster-whisper tiny.en for the wake check and base.en for the command by default, with English forced. Its short lead-in buffer and silence detection are useful test ideas; its [reply agent](https://github.com/codeWithNitish01/OpenUltron/blob/main/src/ultron/agents/ultron.py) handles text and does not improve recognition. Keep Jarvis's Android wake/capture/ASR/action separation, buffering and Silero VAD. Test soft starts and clipped endings rather than copying desktop thresholds or model hints.
- [ ] Compare the exact [Shruti Telugu Android-format pack](https://github.com/udgamlabs/shruti/blob/main/onnx/docs/languages.md) (~54 MB) against Jarvis's existing IndicConformer with identical, fresh Telugu-English audio on the PC first. No hints or action dispatch. Score song and artist names, dates, explicit playback vetoes, and false speech on silence; include Telugu-only and English-only controls. Verify the pinned pack and runtime compatibility. The publisher reports better mixed-conversation but worse read-Telugu results for its native model; an independent live-mic result for the Android pack was not found. Retest acoustically on the phone only if the candidate earns it.
- [ ] Keep [Sarvam Saaras v4](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/rest-api) as a separate opt-in online comparison. [Independent read-Telugu testing](https://github.com/shivanathd/sarvam-field-test) was promising but mixed-language number formatting hurt exact date matching; [another benchmark](https://github.com/Nemukai/logatra-benchmark) found v3 ahead on fresh Hindi/Hinglish, not Telugu-English. Start with synthetic files and no hints if authorized. Verify [workspace retention](https://docs.sarvam.ai/api/platform/data-retention) and [organization training consent](https://docs.sarvam.ai/api/platform/organisations-and-workspaces) before any real recordings.
- Do not promote Parakeet or remove Moonshine, Whisper fallback packs, or other existing models based on these reviews. See [local microphone trial results](docs/microphone-capture-research.md).
