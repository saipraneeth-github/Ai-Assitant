# Private English speech setup

This optional debug build recreates the English microphone setup that worked on the iQOO. It uses the separate application ID `com.example.myassistant.englishqa`. Keep the APK private. It can contain developer credentials from local.properties.

## Build and install

1. Place the three files from the [Sherpa Whisper Base pack](https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/tree/main) in `.gradle/private-english/whisper-base/`. They are `base-encoder.int8.onnx`, `base-decoder.int8.onnx` and `base-tokens.txt`. This workstation already has the working iQOO copies. Keep these files out of Git and Drive.
2. Run `./gradlew :app:assembleDebug -PprivateEnglish=true`. Only this debug option includes the three files. The normal debug and release builds omit them.
3. Install the private APK and open Tools → Engine → Speech. Check Whisper Base shows Installed. Under Manage, verify English, Command and On-device preview. With microphone permission allowed, tap Talk, wait for Listening and ask for the time.

## How it works

The first launch copies the pack in the background, checks SHA-256 for each file, then publishes the directory in one rename. This needs about 161 MB of free working space beyond the APK. The first Talk or Live Voice turn waits for setup. With English selected, setup enables the local pipeline only when the user has no saved pipeline selection and dictation is off. A saved Legacy choice remains in effect.

An interrupted or failed copy can be retried by restarting the app. Free space first if needed. Existing manually installed directories are preserved. The Installed status for an existing directory checks file presence and nonzero size. It does not certify recognition quality. If an existing pack is incomplete, restore the missing files before restarting. Command recognition can fall back to Legacy when the selected language has no compatible pack.

## Model boundaries

The speech pack is separate from the [Gemma 4 E2B local chat model](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/main/gemma-4-E2B-it.litertlm). Gemma is installed separately in the existing Jarvis Preview profile. The private English APK does not contain Gemma, other language packs, conversations or settings.

## Code map

- `app/build.gradle.kts` selects assets and isolates the private build.
- `app/src/main/java/com/example/myassistant/voice/EnglishPack.kt` handles staging and validation. `voice/OfflineAsrEngine.kt` uses the same model path.
- `AppContainer.kt` coordinates startup. `data/SettingsStore.kt` preserves explicit preferences.
- `ui/AssistantModelTab.kt` displays pack status and `ui/VoiceSettingsScreen.kt` explains language and dictation behavior.
- `EnglishPackTest.kt` covers missing, interrupted, corrupted and existing packs. `VoicePreviewOfflineFixturePhoneTest.kt` checks first-run selection with the instrumentation arguments `runVoicePreviewOfflineFixture=true` and `expectBundledEnglish=true` using synthetic PCM.

## iQOO checks on 2026-12-13

The owner confirmed live Talk in Jarvis Preview after the manual Whisper Base setup. A separate fresh install of the private debug APK passed the synthetic command check twice, including after process restart. The forced Tiny fallback test used a separately staged Tiny model and two new synthetic clips for opening Settings and playing music. Both matched with no action executed. The pending-approval transcript test also passed. The temporary app and test APKs were removed. These checks do not establish that every historical recording now works.

Jarvis Preview retained its existing settings. The on-device Gemma file matched the model page SHA-256 before and after copying. A background test stalled and a separate run failed after the phone froze the process. All three LocalIntentPhoneTest cases passed together in the foreground. Background reliability remains open.
