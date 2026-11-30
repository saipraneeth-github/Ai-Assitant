# MyAssistant

A personal, **on-device** Android voice assistant. Push-to-talk voice loop, everyday utilities
(timers, alarms, reminders, notes, lists), calls/SMS drafts, weather, navigation, and web Q&A with
spoken summaries and ranked key points. Speech, intent parsing, and (later) a local LLM run on the
phone; the network is used only for grounded web search, weather, and fetching public pages.

> **Status:** early development. P0–P4 are implemented: voice I/O; daily utilities (Timer, Alarm,
> Reminders, Notes, Lists, Weather, Navigation, Device control); calls/SMS drafts, Bluetooth headset
> routing, and Quick Settings / widget / headset-button triggers; and online web Q&A with grounded
> Gemini search, spoken summaries, numbered key points, and tappable sources. See
> [`docs/TASKS.md`](docs/TASKS.md) for the roadmap and [`docs/PROGRESS.md`](docs/PROGRESS.md) for the
> latest handoff. **Read [`AGENTS.md`](AGENTS.md) first** — it is the source of truth for rules.
>
> Web Q&A needs a `GEMINI_API_KEY` in `local.properties` (see `local.properties.example`). Without it,
> online search returns nothing and the assistant offers to open Google instead.

## Requirements
- Android Studio (latest stable) with **Android SDK Platform 37.1**.
- A physical Android phone, **Android 12+ (API 31)**; Android 14/15+ recommended.
- JDK 17+ (Android Studio ships one).

## Build & run
```bash
# 1. Configure secrets (optional for now) — copy the template and edit:
cp local.properties.example local.properties
#    Android Studio usually sets sdk.dir for you. Add GEMINI_API_KEY / SEARCH_API_KEY later.

# 2. Build, test, install (phone connected over adb):
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:installDebug
```
Then open **MyAssistant**, tap **Talk**, and try things like:
- `set a timer for 5 minutes` · `wake me at 6:30 am`
- `remind me in 20 minutes to stretch` · `remind me to call dad at 6 pm`
- `note buy milk` · `read my notes` · `add eggs to my shopping list`
- `what's the weather` · `will it rain tomorrow in London`
- `navigate to the airport` · `turn on the flashlight` · `volume up` · `open Spotify`
- `call mom` (asks to confirm) · `text mom saying i'm running late` (opens a draft)
- `search for latest news on electric cars` · `who is the prime minister of canada` (needs a Gemini key)
- `change the song` · `pause the music` · `resume` · `play Take On Me on Spotify`

To test media commands, start playback and enable MyAssistant under Android **Notification access**.
Playback controls use this access to find the active player. Named-song search depends on whether the
music app supports Android's search-and-play intent. For a car test, pair Bluetooth and try the
commands while parked with MyAssistant on screen.

For the local model smoke test, download
[`gemma-4-E2B-it.litertlm`](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/main/gemma-4-E2B-it.litertlm).
Use `adb push` to copy it into the model directory shown on the app's home screen. Tap **Test local
model**, enter a short prompt, and tap **Generate (streamed)**. Try cancelling a longer response,
starting another, and releasing the model. The first build uses CPU text inference.

You can also trigger the assistant from the **Quick Settings tile**, the **home-screen widget**, or a
**headset play/pause button** (while the app is open).

## Project layout
```
app/src/main/java/com/example/myassistant/
  core/      contracts: Utterance, Skill, SkillRouter, Orchestrator, SttEngine, TtsEngine, AssistantMode
  voice/     AndroidSttEngine, AndroidTtsEngine
  nlu/       pure parsers: Time, Note, List, Reminder, Weather, Navigation, Device, Call, Sms, WebQuery
  skills/    Timer, Alarm, Reminder, Notes, Lists, Weather, Navigation, Device, Call, Sms, Web,
             ContactResolver, Echo (temporary)
  data/      Room (AppDatabase + Note/ListItem/Reminder entities & DAOs), SettingsStore (DataStore), Secrets
  service/   ReminderScheduler, ReminderReceiver, BootReceiver, AssistantTileService
  voice/     AndroidSttEngine, AndroidTtsEngine, AudioSessionManager (Bluetooth), HeadsetTrigger
  web/       OpenMeteoClient, GeminiGroundedSearch (+SearchProvider), ConnectivityChecker, SearchCache, GoogleHandoff
  ui/        Compose screen, ViewModel, permission helper, AssistantWidget, ResultsPanel
  llm/       (local LLM arrives in P5)
```

## Documentation
- [`AGENTS.md`](AGENTS.md) — rules every coding agent reads first.
- [`plan.md`](plan.md) — full project plan (source of truth).
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — turn flow, contracts, threading, scoring.
- [`docs/TASKS.md`](docs/TASKS.md) — task cards with acceptance tests.
- [`docs/SPEC_INTENTS.md`](docs/SPEC_INTENTS.md) — phrases → skills → slots.
- [`docs/CONVENTIONS.md`](docs/CONVENTIONS.md) — code style, privacy, tests.
- [`docs/PROGRESS.md`](docs/PROGRESS.md) — handoff log + verified API/version facts.

## Privacy
No transcript/contact/message logging. Notes and reminders stay on the phone (`allowBackup=false`).
API keys live only in `local.properties` → `BuildConfig` and are never committed. Online web Q&A sends
your query to Google; a private mode (local LLM) is planned for P5.

## License
See [`NOTICE`](NOTICE) for third-party libraries and their licenses.
