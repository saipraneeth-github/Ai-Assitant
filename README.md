# MyAssistant

A personal, **on-device** Android voice assistant. Push-to-talk voice loop, everyday utilities
(timers, alarms, reminders, notes, lists), calls/SMS drafts, weather, navigation, web Q&A with
spoken summaries and ranked key points, local Gemma workflows (capture, recall, writing help), an
offline multilingual interpreter, and personal routines. Speech, intent parsing, and a local
Gemma LLM run on the phone; the network is used only for grounded web search, weather, and fetching
public pages.

> **Status:** active development. Implemented: voice I/O with natural-pause handling and a Send
> button; daily utilities (Timer, Alarm, Reminders, Notes, Lists, Weather, Navigation, Device
> control); calls/SMS drafts, Bluetooth headset routing, and Quick Settings / widget / headset-button
> triggers; online web Q&A (grounded Gemini search) **and** private/local article summaries with a
> Share-to-summarize target and "summarize clipboard"; a PII-free action history with transactional
> undo and per-tool policies; local Gemma capture (note + reminder), personal-data search, and
> write/rewrite drafts; an offline two-speaker interpreter; saved places + a commute routine; and a
> saved-memory manager (view/edit/delete/clear). See [`docs/TASKS.md`](docs/TASKS.md) for the roadmap
> and [`docs/PROGRESS.md`](docs/PROGRESS.md) for the latest handoff. **Read [`AGENTS.md`](AGENTS.md)
> first** — it is the source of truth for rules.
>
> Wikipedia reference lookups and public article highlights work without an API key. Configure a
> search provider in `local.properties` for broader in-chat web results. For time-sensitive web
> questions without a configured provider, MyAssistant can offer an approved browser search.
>
> The local Gemma model is **side-loaded** (`adb push`, below); it is not bundled. Wake-word listening
> is **off by default** and not shipped — see [`docs/CAR_AND_HANDSFREE.md`](docs/CAR_AND_HANDSFREE.md).
> Vision/smart-home features are gated feasibility work, not enabled — see
> [`docs/GATE_L_MULTIMODAL.md`](docs/GATE_L_MULTIMODAL.md).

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
- `save my home address as 12 MG Road` · `take me home` · `start my commute` · `focus mode for 25 minutes` · `good night`
- `remember that my passport is in the drawer` · `what do you remember?` (manage in Settings → Manage saved memory)

Tap **Interpreter** in the top bar and choose a language for each speaker. For Odisha, choose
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

Gemma uses up to six recent exchanges to answer follow-ups. Use **New** to start a fresh chat, or
reopen a saved chat from **History** to continue it. Saved chats are stored on this phone.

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

Tap **Refresh model status**, open **Test local model**, enter a short prompt, and tap
**Generate (streamed)**. Try cancelling a longer response, starting another, and releasing the
model. This build uses CPU text inference.

You can also trigger the assistant from the **Quick Settings tile**, the **home-screen widget**, or a
**headset play/pause button** (while the app is open).

## Project layout
```
app/src/main/java/com/example/myassistant/
  core/      contracts: Utterance, Skill, SkillRouter, Orchestrator, SttEngine, TtsEngine, AssistantMode
  voice/     AndroidSttEngine, AndroidTtsEngine
  nlu/       pure parsers: Time, Note, List, Reminder, Weather, Navigation, Device, Call, Sms, WebQuery
  skills/    Timer, Alarm, Reminder, Notes, Lists, Weather, Navigation, Device, Call, Sms, Web,
             Capture, PersonalSearch, WriteAssist, Briefing, Routine, Media, Notification, WhatsApp,
             Undo, UnitConvert, Calculator, ClipboardSummarize, PersonalMemory, ContactResolver
  data/      Room v2 (AppDatabase + Note/ListItem/Reminder/ActionLog/ToolPolicy entities & DAOs),
             SettingsStore + PlacesStore (DataStore), PersonalMemoryStore, SmartHomeGate, Secrets
  service/   ReminderScheduler, ReminderReceiver, BootReceiver, AssistantTileService, NotificationAccessService
  voice/     AndroidSttEngine, AndroidTtsEngine, SpeechSession, AudioSessionManager (Bluetooth), HeadsetTrigger
  web/       OpenMeteoClient, GeminiGroundedSearch, PrivatePipeline + PrivateSearch (Programmable/Brave),
             ReadabilityExtractor, TextRank, ConnectivityChecker, SearchCache, GoogleHandoff
  ui/        Compose screen, ViewModel, Interpreter + Memory + VoiceSettings screens, ShareActivity,
             permission helper, AssistantWidget, ResultsPanel
  llm/       ModelManager, LiteRtLlmEngine (LiteRT-LM 0.18.0), LocalTranslator, GateL + MultimodalGate (debug)
```

## Documentation
- [`AGENTS.md`](AGENTS.md) — rules every coding agent reads first.
- [`plan.md`](plan.md) — full project plan (source of truth).
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — turn flow, contracts, threading, scoring.
- [`docs/TASKS.md`](docs/TASKS.md) — task cards with acceptance tests.
- [`docs/SPEC_INTENTS.md`](docs/SPEC_INTENTS.md) — phrases → skills → slots.
- [`docs/CONVENTIONS.md`](docs/CONVENTIONS.md) — code style, privacy, tests.
- [`docs/PROGRESS.md`](docs/PROGRESS.md) — handoff log + verified API/version facts.
- [`docs/CAR_AND_HANDSFREE.md`](docs/CAR_AND_HANDSFREE.md) — car/steering-wheel + wake-word feasibility.
- [`docs/GATE_L_MULTIMODAL.md`](docs/GATE_L_MULTIMODAL.md) — Gate L image-input probe + smart-home gate.
- [`docs/STORAGE_SECURITY.md`](docs/STORAGE_SECURITY.md) — encrypted-at-rest storage evaluation.

## Privacy
No transcript/contact/message logging; the action history is PII-free (operation type + outcome only).
Notes, reminders, lists and saved memory stay on the phone (`allowBackup=false`). API keys live only
in `local.properties` → `BuildConfig`. Private and Online lookups show the destination and exact query
or URL for approval; Offline disables new lookups. Article highlights and notification previews are
processed on the phone. Interpreter turns live in RAM only and are discarded on Clear/exit. Drafts
(SMS/WhatsApp/ETA/writing) are always reviewed before any handoff — nothing is auto-sent. The
microphone is push-to-talk; there is no always-on listening. Saved memory can be viewed, edited,
individually deleted, or wiped in **Settings → Manage saved memory**. Encrypted-at-rest storage is
evaluated but not yet enabled — see [`docs/STORAGE_SECURITY.md`](docs/STORAGE_SECURITY.md).

## License
See [`NOTICE`](NOTICE) for third-party libraries and their licenses.
