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
> Wikipedia reference lookups and public article highlights work without an API key. Configure a
> search provider in `local.properties` for broader in-chat web results. For time-sensitive web
> questions without a configured provider, MyAssistant can offer an approved browser search.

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
- `search Wikipedia for Mars` · `summarize https://example.org/` (both show results in chat after approval)
- `open WhatsApp and search for Asha` · `send a WhatsApp message to Asha saying See you at 7!`
- `show notifications` · `read WhatsApp notifications`
- `change the song` · `pause the music` · `resume` · `play Take On Me on Spotify`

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
API keys live only in `local.properties` → `BuildConfig`. Private and Online lookups show the
destination and exact query or URL for approval. Offline disables new lookups. Article highlights
and notification previews are processed on the phone.

## License
See [`NOTICE`](NOTICE) for third-party libraries and their licenses.
