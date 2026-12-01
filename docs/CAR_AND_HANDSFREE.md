# Car activation & hands-free feasibility (T-071, T-078)

Status: **documentation / spike only.** No always-on microphone code ships in this wave.
Wake word remains strictly **opt-in and OFF by default**; no native wake-word binary is added
without owner sign-off. Sources verified 2026-11-28; phone/car behavior still UNVERIFIED on the
target iQOO 12 + car until the owner runs the checklist below.

## T-071 — Car mode & preferred music app

### What ships now
- `SettingsStore.preferredMusicApp` (DataStore) + a Settings field. `MediaSkill` uses it for
  play/search when no player is named; the commute routine uses it for the music step.
- Existing surfaces reused: Quick Settings tile / widget (T-034), headset play-pause via a
  foreground `MediaSession` (`HeadsetTrigger`, T-035), push-to-talk in the app.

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

### ROLE_ASSISTANT / VoiceInteractionService feasibility
- `android.app.role.ASSISTANT` is **not requestable** via `RoleManager`; the user must select the
  app under Settings → Apps → Default apps → Digital assistant. The app can only show whether it
  holds the role (`RoleManager.isRoleHeld`) and deep-link to the picker. [2](https://github.com/arteeh/uniichat/issues/76)
- To appear in that list and show a panel over other apps (including the lock screen), the app
  needs a `VoiceInteractionService` + `VoiceInteractionSessionService` declared with
  `BIND_VOICE_INTERACTION` and an `android.voice_interaction` XML metadata file. Home Assistant's
  Android app (Apache-2.0) is the mature reference implementation. [2](https://github.com/arteeh/uniichat/issues/76)
- Play policy: declaring the assistant role is allowed for genuine assistant apps; it does not
  grant background microphone rights by itself. Mic capture still obeys the FGS rules below.
- Recommendation: **defer** the VoiceInteractionService integration. The tile + headset button +
  (future) VOICE_COMMAND alias cover the car use case with far less surface area. Revisit only if
  the owner wants long-press-home / side-button assignment.

### Owner car checklist (UNVERIFIED)
- [ ] Pair iQOO 12 with the car; press the steering-wheel voice button; record which app opens.
- [ ] Set MyAssistant as the VOICE_COMMAND handler (once the alias ships); repeat locked/unlocked.
- [ ] Confirm headset play-pause trigger works while the screen is off (MediaSession, T-035).
- [ ] Confirm preferred music app launches from "start my commute" with the car's Bluetooth audio.

## T-078 — Hands-free wake-word spike (no code shipped)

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

### Recommendation
1. Keep wake word **OFF by default**; expose it later as an explicit opt-in toggle.
2. If the owner approves a spike: prototype **sherpa-onnx KWS (int8)** inside a microphone FGS
   started from the visible app, persistent notification + mic indicator, battery-exemption
   prompt, and a hard "stop listening" control. Confirm the exact model's license before bundling.
3. Do **not** ship openWakeWord's pre-trained models (CC BY-NC-SA) in a distributable build.
4. No native binary enters the repo without owner sign-off (name/version/license/size/why).

### Sources
[1] https://github.com/Domi-cc/phonak-assistant — Bluetooth HFP voice button → ACTION_VOICE_COMMAND; lock-screen chooser behavior.
[2] https://github.com/arteeh/uniichat/issues/76 — ASSISTANT role not requestable; VoiceInteractionService requirements; Home Assistant reference.
[3] https://developer.android.com/develop/background-work/services/fgs/service-types — Android 14+ microphone FGS type, permission, while-in-use limits, Play declaration.
[4] https://www.signaltrace.wiki/voice-activated-help/TechnicalConstraints/Android-Background-Voice-Recognition — FGS + notification requirement; OEM battery kills.
[5] https://pypi.org/project/sherpa-onnx/ — Apache-2.0; Android builds.
[6] https://huggingface.co/openEuler/sherpa-kws — k2-fsa KWS weights Apache-2.0; per-model caveat.
[7] https://github.com/xiaonengmiao/xiaoguang-kws — model sizes (13.5 MB / 5.4 MB int8; 88 KB + 2.4 MB) and ~1.6–1.8 ms/80 ms CPU.
[8] https://github.com/dscripka/openWakeWord/blob/main/README.md — code Apache-2.0; pre-trained models CC BY-NC-SA 4.0; English-only.
