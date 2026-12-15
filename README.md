# MyAssistant

A personal, **on-device** Android voice assistant. Push-to-talk voice loop, everyday utilities
(timers, alarms, reminders, notes, lists), calls/SMS drafts, weather, navigation, web Q&A with
spoken summaries and ranked key points, local Gemma workflows (capture, recall, writing help), an
offline multilingual interpreter, and personal routines. Speech, intent parsing, and a local
Gemma LLM run on the phone; the network is used only for grounded web search, weather, and fetching
public pages.

> **Status:** active development (Material 3 4-tab redesign: **Assistant**, **Memory**, **IR Lab**,
> **Engine**, plus top-bar **Translate** and **Settings** overlays). Implemented: unified on-device
> voice I/O (`UnifiedSpeechEngine` with Indic/English speech packs + Android STT/TTS), instant
> offline greetings (`GreetingSkill`), daily utilities (Timer, Alarm, Reminders, Notes, Lists,
> Weather, Navigation + Maps live traffic monitoring, Device control), calls/SMS/WhatsApp drafts &
> replies, Bluetooth commute routing (`BluetoothCommuteMonitor` + `CommuteModeScreen`), digital
> assistant role integration (`VoiceInteractionService`, `VOICE_COMMAND`, `SEARCH_LONG_PRESS`,
> Quick Settings tile, widget, app shortcuts, headset media button), IR Blaster remote + macros +
> Flipper `.ir` SAF import/export (`IR Lab`), online & private/local web/article summaries,
> Second-Brain local search/capture/writing helpers, an offline two-speaker interpreter, custom voice
> routines + Morning Daily Digest, AES-256-GCM at-rest encryption (`LocalFileCrypto`), and System
> Diagnostics. See [`docs/TASKS.md`](docs/TASKS.md) for the roadmap and
> [`docs/PROGRESS.md`](docs/PROGRESS.md) for the latest handoff. **Read [`AGENTS.md`](AGENTS.md)
> first** — it is the source of truth for rules.
>
> Wikipedia reference lookups and public article highlights work without an API key. Configure a
> search provider in `local.properties` for broader in-chat web results. For time-sensitive web
> questions without a configured provider, MyAssistant can offer an approved browser search.
>
> The local Gemma model is **side-loaded** (`adb push`, below); it is not bundled. Opt-in
> openWakeWord listening (`VoiceForegroundService`) is **off by default** and requires
> installing wake-word weights locally — see [`docs/CAR_AND_HANDSFREE.md`](docs/CAR_AND_HANDSFREE.md).
> Vision/smart-home features remain gated feasibility work — see
> [`docs/GATE_L_MULTIMODAL.md`](docs/GATE_L_MULTIMODAL.md).

## Source setup and device tuning

Jarvis is maintained as a personal assistant on an iQOO 12. For a clean build, optional packs, device tuning, and the pre-share check, see [Build and tune Jarvis from source](docs/github-build-and-tuning.md).

## Requirements
- Android Studio (latest stable) with **Android SDK Platform 37.1**.
- A physical Android phone, **Android 12+ (API 31)**; Android 14/15+ recommended.
- JDK 17+ (Android Studio ships one).

## Build & run
```bash
# 1. Configure secrets (optional for now) — copy the template and edit:
cp local.properties.example local.properties
#    Android Studio usually sets sdk.dir for you. Optional keys (see local.properties.example):
#      GEMINI_API_KEY                       — grounded online search
#      SEARCH_API_KEY + SEARCH_ENGINE_ID    — Google Programmable Search (private web results)
#      BRAVE_API_KEY                        — Brave Search (alternative private provider)
#    Without a provider, Wikipedia + public article highlights still work offline-of-keys.

# 2. Build, test, lint, install (phone connected over adb):
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:installDebug
```
Then open **MyAssistant**, tap **Talk**, and try things like:
- `help me plan a quiet Sunday` followed by `make it a rainy-day plan` (requires the local Gemma model)
- `set a timer for 5 minutes` · `wake me at 6:30 am`
- `remind me in 20 minutes to stretch` · `remind me to call dad at 6 pm`
- `note buy milk` · `read my notes` · `add eggs to my shopping list`
- `what's the weather` · `will it rain tomorrow in London`
- `navigate to the airport` · `turn on the flashlight` · `volume up` · `open Spotify`
- `call mom` (asks to confirm) · `text mom saying i'm running late` (opens a draft)
- `search Wikipedia for Mars` · `summarize https://example.org/` (both show results in chat after approval)
- `open WhatsApp and search for Asha` · `send a WhatsApp message to Asha saying See you at 7!`
- `show notifications` · `read WhatsApp notifications`
- `change the song` · `pause the music` · `resume` · `play Take On Me on Spotify`
- `the bike service is Friday at ten. Remind me Thursday evening to check the warranty` (capture → preview → confirm)
- `what did I say about the bike?` · `search my notes for warranty` (local recall, works without the model)
- `rewrite this politely: ...` · `draft a short reply saying ...` · `clean up my last note` (drafts stay reviewable)
- `summarize this text: ...` · `extract key points: ...` (up to 375 characters of source text, processed by the installed local model)
- `save my home address as 12 MG Road` · `take me home` · `start my commute` · `focus mode for 25 minutes` · `good night`
- `remember that my passport is in the drawer` · `what do you remember?` (manage in the **Memory** tab or **Settings → Personal Memory**)
- `check traffic to work` · `start my commute` · `open driving mode` · `tv power` / `create a movie night routine`

Tap **Translate** in the top bar (two-speaker Interpreter) and choose a language for each speaker. For Odisha, choose
Odia and English, Telugu, or Hindi. Tap the keyboard icon to translate text offline with the
installed Gemma model. The app's web lookup mode does not change how Interpreter works.
To install standalone playback in a USB-connected debug build, run
`./scripts/install-indic-voices.ps1 -Language or,bn,hi,te,ta,kn,en` from PowerShell.
The setup script downloads and verifies the voice packs and places them in MyAssistant's private
storage. Each installed pack reads text locally. Android's installed offline voices cover languages
without a standalone playback pack.

To enable the Odia and Telugu microphones, run `./scripts/install-indic-recognition.ps1` with the
debug app installed and the phone connected over ADB. Use `-Language or` to install just Odia.
The one-time setup downloads about 138 MB per language. For a two-way conversation, select Odia on
one side and English, Telugu, or Hindi on the other, then take turns tapping the mic on each side.
The Interpreter uses Android's on-device recognizer when a standalone microphone pack is absent.
Interpreter turns stay in RAM and are discarded on Clear or exit.

Gemma uses up to six recent exchanges to answer follow-ups. Use **New** in the top bar to start a fresh chat, or
reopen a saved chat from the **Memory** tab (**Chats**) to continue it. Saved chats and personal memory are encrypted at rest on this phone.

To test media commands, start playback and enable MyAssistant under Android **Notification access**.
Playback controls use this access to find the active player. Named-song search depends on whether the
music app supports Android's search-and-play intent. For a car test, pair Bluetooth and try the
commands while parked with MyAssistant on screen.

WhatsApp opens the saved contact's chat or an international number directly. After approving a draft
in MyAssistant, review it and tap **Send** in WhatsApp. To read notifications, grant **MyAssistant
notification reading** in Android settings. MyAssistant shows the five latest readable active
notifications on request and speaks them only for the voice command **read notifications**.
If a one-to-one WhatsApp notification has a **Reply** action, say **Reply to Asha on WhatsApp saying
See you at 7**. MyAssistant asks whether to send the exact reply and hands it to WhatsApp after yes.

For the local model smoke test, download
[`gemma-4-E2B-it.litertlm`](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm).
This tested revision has SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`.
Use `adb push` to copy it into the model directory shown on the app's home screen. If the phone
restricts access to that directory, you can copy the model into the debug app's private storage:

```powershell
adb push .\gemma-4-E2B-it.litertlm /data/local/tmp/gemma-4-E2B-it.litertlm
adb shell chmod 644 /data/local/tmp/gemma-4-E2B-it.litertlm
adb shell run-as com.example.myassistant mkdir -p files/models
adb shell run-as com.example.myassistant cp /data/local/tmp/gemma-4-E2B-it.litertlm files/models/gemma-4-E2B-it.litertlm
```

Open the **Engine** tab, tap **Refresh**, then run a prompt under **Live Model Debug** to verify
streamed text, cancellation, and unload behavior. Lookups and wake-word status pills also appear in
the top status header.

You can also trigger the assistant from the **Quick Settings tile**, the **home-screen widget**,
**app shortcuts**, the **headset / Bluetooth `VOICE_COMMAND` or media button**, or by selecting
MyAssistant as Android's **Default digital assistant** (`Settings → Default apps → Digital assistant`).

## Project layout
```
app/src/main/java/com/example/myassistant/
  core/      contracts & turn runtime: Utterance, Skill, SkillRouter, Orchestrator, SttEngine, TtsEngine,
             AssistantMode, Confirm, InternetLookups, StreamingSpeech, WakeCommandCapture
  nlu/       pure parsers: Time, Note, List, Reminder, Weather, Navigation, Device, Call, Sms,
             WebQuery, Media, WhatsApp, ReminderClock, IntentProposal
  skills/    Greeting, Timer, Alarm, Reminder, ReminderStatus, Notes, Lists, Weather, Navigation, Device,
             Call, Sms, Web, Capture, PersonalSearch, WriteAssist, Briefing, Routine, IrSkill, Media,
             Notification, WhatsApp, WhatsAppReply, Undo, UnitConvert, Calculator, ClipboardSummarize,
             PersonalMemory, Capability, ActivityPatterns, IntentRefinement, MemoryLearner, ContactResolver
  data/      Room (AppDatabase + Note/ListItem/Reminder/ActionLog/ToolPolicy entities & DAOs),
             SettingsStore + PlacesStore (DataStore), LocalFileCrypto (AES-256-GCM), PersonalMemoryStore,
             ChatHistoryStore, CustomRoutineStore, PersonalKnowledgeIndex, LocalDocumentReader, SmartHomeGate, Secrets
  ir/        Infrared blaster support: IrTransmitter, IrDatabase, IrEncoders, FlipperIrFormat,
             IrRemoteStore, IrMacroStore
  service/   ReminderScheduler, ReminderReceiver, ReminderAnnouncementService, BootReceiver, DailyDigestScheduler,
             DailyDigestReceiver, AssistantTileService, NotificationAccessService, MediaButtonReceiver,
             VoiceForegroundService, AssistantRecognitionService, AssistantVoiceInteractionService/SessionService
  voice/     UnifiedSpeechEngine, AndroidSttEngine, AndroidTtsEngine, SpeechSession, AudioSessionManager,
             BluetoothCommuteMonitor, HeadsetTrigger, HeadsetKeys, IndicSpeechRecognizer, IndicVoiceEngine,
             SherpaQwenAsr, SherpaWhisperAsr, SileroVad, OnnxWakeWord, SaarasV4WebSocketClient
  web/       OpenMeteoClient, GeminiGroundedSearch, PrivatePipeline + PrivateSearch (Programmable/Brave/DDG),
             ReadabilityExtractor, TextRank, WikipediaSearch, ConnectivityChecker, SearchCache, GoogleHandoff
  ui/        4-tab Material 3 Compose UI (AssistantScreen, MemoryScreen, IrRemoteScreen, AssistantModelTab,
             AssistantSettingsTab, CommuteModeScreen, DiagnosticsScreen, InterpreterScreen, VoiceSettingsScreen),
             AssistantViewModel, AssistantWidget, AppShortcuts, ShareActivity, ReminderReplyActivity, PermissionGate
  llm/       ModelManager, LiteRtLlmEngine, LocalTranslator, GateL + MultimodalGate (debug)
```

## Documentation
- [`AGENTS.md`](AGENTS.md) — rules every coding agent reads first.
- [`plan.md`](plan.md) — full project plan (source of truth).
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — turn flow, contracts, threading, scoring.
- [`docs/TASKS.md`](docs/TASKS.md) — task cards with acceptance tests.
- [`docs/SPEC_INTENTS.md`](docs/SPEC_INTENTS.md) — phrases → skills → slots.
- [`docs/CONVENTIONS.md`](docs/CONVENTIONS.md) — code style, privacy, tests.
- [`docs/PROGRESS.md`](docs/PROGRESS.md) — handoff log + verified API/version facts.
- [`docs/CAR_AND_HANDSFREE.md`](docs/CAR_AND_HANDSFREE.md) — car/steering-wheel + opt-in wake-word notes.
- [`docs/GATE_L_MULTIMODAL.md`](docs/GATE_L_MULTIMODAL.md) — Gate L image-input probe + smart-home gate.
- [`docs/STORAGE_SECURITY.md`](docs/STORAGE_SECURITY.md) — AES-256-GCM at-rest file encryption details.

## Privacy
No transcript/contact/message logging; the action history is PII-free (operation type + outcome only).
Notes, reminders, lists, custom routines, saved chats, and personal memory stay on the phone
(`allowBackup=false`), and `memory.md`, `chat_history.json`, and `custom_routines.json` are encrypted
at rest via `AndroidKeyStore` AES-256-GCM ([`LocalFileCrypto`](app/src/main/java/com/example/myassistant/data/LocalFileCrypto.kt);
see [`docs/STORAGE_SECURITY.md`](docs/STORAGE_SECURITY.md)). API keys live only in `local.properties` → `BuildConfig`.
Private and Online lookups show the destination and exact query or URL for approval; Offline disables new lookups.
Article highlights and notification/traffic alerts are processed on the phone. Interpreter turns live in RAM only
and are discarded on Clear/exit. Drafts (SMS/WhatsApp/ETA/writing) are always reviewed before any handoff —
nothing is auto-sent. Wake-word listening is strictly opt-in and OFF by default; by default microphone input is
push-to-talk or explicit assistant button trigger. Saved memory can be viewed, edited, individually deleted, or wiped
from the **Memory** tab or **Settings → Personal Memory**.

## License
See [`NOTICE`](NOTICE) for third-party libraries and their licenses.
