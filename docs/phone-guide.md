# Phone guide

[Back to the project](../README.md)

## Everyday commands

Use sample data and a test contact. Some commands open other apps, require a model or need permission. Review the proposed action before approving it.

- **New topic** clears the conversational window and preserves the visible chat and saved facts. **Change the subject** does the same. Start a new chat for a separate transcript.
- **Plan my week** lists pending reminders from today through the next six local dates. **Plan tomorrow** returns only the following day. Unlock before asking for a briefing.
- **What is on my calendar tomorrow?** reads the visible Android calendar after approval. Timed meetings that overlap are marked. Free and all-day entries do not trigger overlap warnings.
- **Extract action items: Riya must review the draft. Do not send it.** shows candidate lines for review. This local English rule does not require model weights. It never creates reminders or sends messages.
- **Search my notes for warranty** limits retrieval to notes. A source that requires its own approval is excluded from automatic retrieval. Use **What do you remember about warranty?** for a direct, policy-checked saved-fact request.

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

## Interpreter

Open **Tools → Translate**. Choose a language for each speaker. For example, pair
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

Run the scripts from the repository root. Add `-Preview` to each script for Jarvis Preview. Without that switch, they target MyAssistant.

## Chats and connected apps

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

## Local model

For the local model smoke test, download
[`gemma-4-E2B-it.litertlm`](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm).
This tested revision has SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`.
Verify the checksum before copying. For Jarvis Preview, replace `com.example.myassistant` with `com.example.myassistant.englishqa` in both run-as commands. Use a debug build and back up any existing model with the same name first.


```powershell
adb push .\gemma-4-E2B-it.litertlm /data/local/tmp/gemma-4-E2B-it.litertlm
adb shell chmod 644 /data/local/tmp/gemma-4-E2B-it.litertlm
adb shell run-as com.example.myassistant mkdir -p files/models
adb shell run-as com.example.myassistant cp /data/local/tmp/gemma-4-E2B-it.litertlm files/models/gemma-4-E2B-it.litertlm
adb shell rm /data/local/tmp/gemma-4-E2B-it.litertlm
```

Open **Tools → Engine**, refresh model status and try a prompt. If loading fails, check the package, available memory and file checksum. See [build and device tuning](github-build-and-tuning.md).
