# MyAssistant

A personal, **on-device** Android voice assistant. Push-to-talk voice loop, everyday utilities
(timers, alarms, reminders, notes, lists), calls/SMS drafts, weather, navigation, and web Q&A with
spoken summaries and ranked key points. Speech, intent parsing, and (later) a local LLM run on the
phone; the network is used only for grounded web search, weather, and fetching public pages.

> **Status:** early development. P0 (skeleton) + P1 (voice I/O) + P2 (daily utilities) + P3 (calls, SMS,
> Bluetooth, triggers) are implemented: Timer, Alarm, Reminders, Notes, Lists, Weather, Navigation,
> Device control, voice calls/SMS drafts, Bluetooth headset routing, and Quick Settings / widget /
> headset-button triggers. See [`docs/TASKS.md`](docs/TASKS.md) for the roadmap and
> [`docs/PROGRESS.md`](docs/PROGRESS.md) for the latest handoff. **Read [`AGENTS.md`](AGENTS.md) first**
> — it is the source of truth for rules.

## Requirements
- Android Studio (latest stable) with an Android SDK that includes **API 37**.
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

You can also trigger the assistant from the **Quick Settings tile**, the **home-screen widget**, or a
**headset play/pause button** (while the app is open).

## Project layout
```
app/src/main/java/com/example/myassistant/
  core/      contracts: Utterance, Skill, SkillRouter, Orchestrator, SttEngine, TtsEngine, AssistantMode
  voice/     AndroidSttEngine, AndroidTtsEngine
  nlu/       pure parsers: Time, Note, List, Reminder, Weather, Navigation, Device, Call, Sms
  skills/    Timer, Alarm, Reminder, Notes, Lists, Weather, Navigation, Device, Call, Sms,
             ContactResolver, Echo (temporary)
  data/      Room (AppDatabase + Note/ListItem/Reminder entities & DAOs), SettingsStore (DataStore), Secrets
  service/   ReminderScheduler, ReminderReceiver, BootReceiver, AssistantTileService
  voice/     AndroidSttEngine, AndroidTtsEngine, AudioSessionManager (Bluetooth), HeadsetTrigger
  web/       OpenMeteoClient (OkHttp + org.json)
  ui/        Compose screen, ViewModel, permission helper, AssistantWidget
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
