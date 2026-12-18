# Jarvis Preview · MyAssistant

**A personal Android assistant that can run everyday commands on your phone, even without a language model.**

Ask Jarvis to remember a detail, translate a conversation, or check a match result. The app chooses a different path for each request. A shopping list goes straight to local storage. Translation uses an installed model. A live score needs fresh evidence from the web.

**Android 12+** · **Kotlin** · **Jetpack Compose** · **Local inference** · **Developer preview**

[Build the app](#build-the-app) · [Try it](#your-first-minute) · [Architecture](#how-a-request-works) · [Phone tests](docs/outputs/sa08-release/Jarvis-Phone-Tests.xlsx) · [Latest verification](docs/SA-21.md)

## Your first minute

Open **Assistant** and type the following commands. These work without model weights or search keys.

| Try saying or typing | What to check |
| --- | --- |
| “What can you do?” | See the built-in tools even when the model is unavailable. |
| “Add milk and rice to my shopping list” | Two items appear. Remove milk and check that rice remains. |
| “How many lakhs are in one crore?” | The calculator returns 100 lakh. |
| “Note the bike warranty expires in June” | Try “Search my notes for warranty” to retrieve it. |

Tap **Talk** for one request. Grant microphone access when prompted. **Live Voice** keeps the conversation going until you end the session. If recognition is wrong, check the transcript before confirming an action.

| Screen | What you can do |
| --- | --- |
| **Assistant** | Type, talk, review a draft, inspect sources or start a new chat. |
| **Memory** | Reopen chats or manage saved facts. “New topic” clears conversational context while keeping the transcript and saved facts. |
| **Tools** | Open the interpreter, inspect model and device status in Engine, or configure an infrared remote in IR Lab. |
| **Settings** | Choose language, speech, lookup and tool preferences. Android permissions are separate. |

## Build the app

Use **JDK 17**, Android SDK **37.1**, and a phone running **Android 12 or later**. Open the repository in Android Studio and let it configure your SDK path. For command-line setup, see [build and device tuning](docs/github-build-and-tuning.md).

```sh
git clone https://github.com/saipraneeth-github/Ai-Assitant.git
cd Ai-Assitant
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# Connect a phone with USB debugging enabled and accept the device prompt.
./gradlew :app:installDebug
```

On Windows use `.\gradlew.bat` in place of `./gradlew`. The first build downloads dependencies. Start with the standard debug build.

| Build | Android package | Setup |
| --- | --- | --- |
| MyAssistant | `com.example.myassistant` | Standard debug build above |
| Jarvis Preview | `com.example.myassistant.englishqa` | Separate debug install with locally supplied English recognition assets |

For Preview, place `base-encoder.int8.onnx`, `base-decoder.int8.onnx` and `base-tokens.txt` from the matching Whisper base pack under `.gradle/private-english/whisper-base/`. Then run `./gradlew -PprivateEnglish=true :app:installDebug`. Each package has its own chats, settings, permissions and model files. You only need one build.

## Add capabilities as you need them

- **Local conversation and writing** — Install the [tested model](docs/phone-guide.md#local-model) and check it in **Tools → Engine**. Ask for a quiet Sunday plan, then say “Make it a rainy-day plan.” Ask an unrelated question to check that the old topic stays out of the answer.
- **Translation** — Choose the two languages and try typed input first. For speech, install [recognition and playback packs](docs/phone-guide.md#interpreter). Test each language separately before mixing them.
- **Fresh answers** — Try “India vs Sri Lanka match updates.” Check the lookup prompt and open the source links. Search coverage depends on provider configuration. On a follow-up, include the match date and format if the fixture is ambiguous.
- **Hands-free use** — Select the installed build under Android’s default digital assistant settings. Power-button and headset behavior depends on the phone and accessory. See [shortcuts and car controls](docs/CAR_AND_HANDSFREE.md).
- **Infrared** — On a phone with an IR emitter, import a supported Flipper `.ir` file and test a single button on your own appliance before creating a macro. An emitter can transmit a pattern. Learning from another remote requires receiving hardware.

## How a request works

```mermaid
flowchart TD
    A[Typed command] --> C[Orchestrator and skill router]
    B[Microphone] --> R[On-device recognition] --> C
    C --> D[Rules and permission checks]
    C --> E[Local model and recent context]
    C --> F[Lookup policy and approval]
    D --> G[Android actions or local storage]
    F --> H[Search, weather or public pages]
    G --> I[Chat and optional speech]
    E --> I
    H --> I
```

The app uses a single Android module. [AppContainer](app/src/main/java/com/example/myassistant/AppContainer.kt) connects the components. The [orchestrator](app/src/main/java/com/example/myassistant/core/Orchestrator.kt) manages turns and confirmations. The [router](app/src/main/java/com/example/myassistant/core/SkillRouter.kt) matches commands to skills. This keeps actions like setting a timer available when the model is unloaded.

Compose renders state from Kotlin coroutines and Flow. Room stores structured records and DataStore holds preferences. The local model handles open-ended language tasks. Web results follow a separate path for source selection and spoken summaries. See the [architecture notes](docs/ARCHITECTURE.md) and [intent examples](docs/SPEC_INTENTS.md).

## Privacy and limits

- Voice input starts with an explicit action by default. Wake-word listening is optional. Grant contacts, calendar and notification access only for the features you use.
- Online lookups can send a query or URL to external services. Check your lookup mode before using sensitive information. Other apps handle actions such as navigation and messaging under their own policies.
- Keep provider keys in ignored `local.properties` using [the template](local.properties.example). Debug APKs can contain those keys. Keep them private.
- Saved chats and personal memory use [local encryption](docs/STORAGE_SECURITY.md). Interpreter turns are temporary. Model quality, recognition and GPU performance vary by phone and language.

## Verification and project notes

Use the [phone test workbook](docs/outputs/sa08-release/Jarvis-Phone-Tests.xlsx) to record the build, device and outcome. [Recent device checks](docs/SA-21.md) distinguish observed results from open tests. Mixed-language speech, accessories and sustained performance need device-specific verification.

[Phone guide](docs/phone-guide.md) · [Roadmap](docs/TASKS.md) · [Progress](docs/PROGRESS.md) · [Project plan](plan.md) · [Working conventions](AGENTS.md)

Third-party credits are in [NOTICE](NOTICE). This repository has no declared project-wide source license. Model and speech-pack terms apply separately.
