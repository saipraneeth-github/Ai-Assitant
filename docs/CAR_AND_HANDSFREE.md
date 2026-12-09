# Car activation & hands-free integration (T-071, T-078)

Status: **hands-free triggers, assistant role integration, Commute Mode UI, and opt-in wake word shipped (wake word OFF by default).**
Sources verified 2026-11-28; physical car head-unit, lock-screen trigger, and long-duration wake-word battery behavior remain **UNVERIFIED** until tested in the car.

## T-071 — Car mode, assistant triggers & preferred music app

### What ships now
- `SettingsStore.preferredMusicApp` (DataStore) + a Settings field. `MediaSkill` uses it for play/search when no player is named; `RoutineSkill` uses it for `"start my commute"` / `"driving mode"`.
- `MainActivity` registers `ACTION_ASSIST`, `ACTION_VOICE_COMMAND`, `VOICE_SEARCH_HANDS_FREE`, and `SEARCH_LONG_PRESS` (`singleTop`), plus `MediaButtonReceiver`, `HeadsetTrigger`, `AssistantTileService` (Quick Settings tile), `AssistantWidget`, and dynamic launcher shortcuts (`AppShortcuts`).
- `AssistantVoiceInteractionService`, `AssistantVoiceInteractionSessionService`, and `AssistantRecognitionService` enable MyAssistant to be selected under Android Default Digital Assistant (`android.voice_interaction`).
- `BluetoothCommuteMonitor` and `CommuteModeScreen` provide the driving view and hands-free routing. With Notification Access and app notifications enabled, delay updates posted by Google Maps appear in the private **Maps traffic alerts** notification channel. Ask “traffic ahead” to read the newest active traffic alert, or name a destination to open its driving directions.

### Steering-wheel / Bluetooth voice button — how Android actually routes it
- A car's steering-wheel "voice" button over Bluetooth HFP sends a hands-free voice-recognition
  request. Android turns this into a plain `startActivity` with
  `android.intent.action.VOICE_COMMAND` — **it does not go through the assistant role**. Whoever
  the user picked as the default handler for that intent receives it; on many phones the Google
  app competes for it. Without a default handler, a press on a locked phone can silently do
  nothing (the chooser cannot show on the lock screen). [1](https://github.com/Domi-cc/phonak-assistant)
- Practical path for MyAssistant: declare an activity alias handling `ACTION_VOICE_COMMAND`
  (and `ACTION_ASSIST` / `ACTION_VOICE_SEARCH_HANDS_FREE`) that opens the assistant with the mic
  armed **only while visible**, mirroring the existing tile/widget trigger deferral to `onResume`.
  This is a manifest + small activity change, deferred until the owner confirms car behavior.
- Lock-screen limitation: an activity launched from the lock screen must opt in
  (`setShowWhenLocked` / `setTurnScreenOn`) or the system shows nothing. The current assistant
  deliberately starts the mic only while the activity is visible; a locked-phone voice button
  therefore needs an explicit owner decision about showing over the lock screen.

### Default assistant role (`VoiceInteractionService`)
- `android.app.role.ASSISTANT` is **not requestable** via `RoleManager`; the user must select the
  app under Settings → Apps → Default apps → Digital assistant. `DiagnosticsScreen` checks assistant role state and links directly to system settings. [2](https://github.com/arteeh/uniichat/issues/76)
- `AssistantVoiceInteractionService` + `AssistantVoiceInteractionSessionService` (`BIND_VOICE_INTERACTION` and `xml/voice_interaction_service.xml`) are registered so MyAssistant appears in the system Digital Assistant picker.
- Play policy: declaring the assistant role is allowed for genuine assistant apps; it does not
  grant background microphone rights by itself. Mic capture still obeys the foreground-service rules below.

### Owner car checklist (UNVERIFIED)
- [ ] Pair the phone with the car; press the steering-wheel voice button; record which app opens.
- [ ] Verify MyAssistant handles `VOICE_COMMAND` / `VoiceInteractionService` reliably both unlocked and locked.
- [ ] Confirm headset play-pause trigger works while the screen is off (`MediaButtonReceiver` / `HeadsetTrigger`).
- [ ] Confirm preferred music app + Bluetooth communication mic routing work cleanly from `"start my commute"` and `"driving mode"` in the car.

## T-078 — Opt-in ONNX wake-word service (shipped OFF by default)

### Platform constraints (Android 14–16)
- Always-on listening requires a **foreground service with a persistent notification**. Since
  Android 14 (API 34) the service must declare `android:foregroundServiceType="microphone"`, hold
  `FOREGROUND_SERVICE_MICROPHONE`, and pass `FOREGROUND_SERVICE_TYPE_MICROPHONE` to
  `startForeground()`; missing any of these throws `SecurityException` at start.
  [3](https://developer.android.com/develop/background-work/services/fgs/service-types)
- `RECORD_AUDIO` is a **while-in-use** permission: a microphone FGS cannot be started from the
  background or from `BOOT_COMPLETED` (few exceptions). The service must be started from a
  visible activity after the runtime grant. [3](https://developer.android.com/develop/background-work/services/fgs/service-types)
- Android 14+ also requires declaring FGS types in the Play Console (Policy → App content).
  [3](https://developer.android.com/develop/background-work/services/fgs/service-types)
- The status-bar mic indicator is shown whenever the mic is captured; there is no invisible
  always-on mode. Manufacturer battery layers (notably FuntouchOS on the iQOO 12) can throttle or
  kill long-running FGS audio capture, so a battery-optimization exemption prompt is needed.
  [4](https://www.signaltrace.wiki/voice-activated-help/TechnicalConstraints/Android-Background-Voice-Recognition)

### Engine comparison (license / size / cost)
| Engine | Code license | Model license | Size | CPU cost | Android fit |
|---|---|---|---|---|---|
| **sherpa-onnx KWS** (k2-fsa) | Apache-2.0 [5](https://pypi.org/project/sherpa-onnx/) | k2-fsa zipformer KWS weights Apache-2.0; **verify per model** (some community fine-tunes are CC BY-NC) [6](https://huggingface.co/openEuler/sherpa-kws) | ~13.5 MB fp32 / **5.4 MB int8** (3.3M-param streaming zipformer) [7](https://github.com/xiaonengmiao/xiaoguang-kws) | ~1.6 ms per 80 ms frame [7](https://github.com/xiaonengmiao/xiaoguang-kws) | Native Android libs + prebuilt APKs; streaming; custom keywords via pinyin/phoneme units |
| **openWakeWord** (dscripka) | Apache-2.0 [8](https://github.com/dscripka/openWakeWord/blob/main/README.md) | **Pre-trained models CC BY-NC-SA 4.0 (non-commercial)** [8](https://github.com/dscripka/openWakeWord/blob/main/README.md) | ~88 KB classifier head + ~2.4 MB shared front end [7](https://github.com/xiaonengmiao/xiaoguang-kws) | ~1.8 ms per 80 ms frame [7](https://github.com/xiaonengmiao/xiaoguang-kws) | Python-first, **no mobile SDK**; ONNX front end portable but needs a custom Android pipeline; English-only pre-trained models [8](https://github.com/dscripka/openWakeWord/blob/main/README.md) |

### Battery impact (estimate, to be measured)
- Continuous 16 kHz capture + a ~2 ms/80 ms classifier keeps a little core busy ~2.5% of one
  core plus mic/ADC power. Expect a **few percent of battery per hour** on a modern SoC; the
  dominant cost is keeping the audio path awake, not the model. The 1-hour idle battery/RAM
  benchmark (T-061) must be re-run with the wake service ON before any default change.
- openWakeWord's non-commercial model license is a **blocker for a shipped default**; a custom
  model trained on permissively-licensed/synthetic data would be required. sherpa-onnx's
  Apache-2.0 KWS weights are the cleaner starting point, with per-model license confirmation.

### Implementation notes & guardrails
1. Wake word remains **OFF by default** behind an explicit opt-in toggle in Voice settings.
2. `VoiceForegroundService` hosts on-device `OnnxWakeWord` listening using a `microphone` foreground service started from the visible app, persistent notification, and explicit stop controls; wake-word model packs are installed via [`scripts/install-wake-word.ps1`](../scripts/install-wake-word.ps1) (not bundled in APK/Git).
3. Keep battery impact and screen-off trigger latency flagged for on-device verification before changing the default.

### Sources
[1] https://github.com/Domi-cc/phonak-assistant — Bluetooth HFP voice button → ACTION_VOICE_COMMAND; lock-screen chooser behavior.
[2] https://github.com/arteeh/uniichat/issues/76 — ASSISTANT role not requestable; VoiceInteractionService requirements; Home Assistant reference.
[3] https://developer.android.com/develop/background-work/services/fgs/service-types — Android 14+ microphone FGS type, permission, while-in-use limits, Play declaration.
[4] https://www.signaltrace.wiki/voice-activated-help/TechnicalConstraints/Android-Background-Voice-Recognition — FGS + notification requirement; OEM battery kills.
[5] https://pypi.org/project/sherpa-onnx/ — Apache-2.0; Android builds.
[6] https://huggingface.co/openEuler/sherpa-kws — k2-fsa KWS weights Apache-2.0; per-model caveat.
[7] https://github.com/xiaonengmiao/xiaoguang-kws — model sizes (13.5 MB / 5.4 MB int8; 88 KB + 2.4 MB) and ~1.6–1.8 ms/80 ms CPU.
[8] https://github.com/dscripka/openWakeWord/blob/main/README.md — code Apache-2.0; pre-trained models CC BY-NC-SA 4.0; English-only.
