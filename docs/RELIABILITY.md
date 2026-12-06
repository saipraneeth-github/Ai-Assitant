# Android assistant reliability audit and target design

## Baseline

Windows host, physical I2220, Kotlin single-module Android app, minSdk 31. The current checkout includes uncommitted speech, interpreter, reminder and routing changes. Findings below apply to that checkout. The earlier iQOO observations in bugs.md used a different build.

| Entry point and baseline line | Failure mechanism | Observable consequence |
|---|---|---|
| MainActivity.kt 59,87 | MediaSession is active only while resumed | Home or screen lock removes the foreground play/pause handler |
| MediaButtonReceiver.kt 27–38 | Different key allowlist from the session. Launch result discarded | Dedicated play and pause keys ignored even when delivered. Background launch depends on OS policy |
| AudioSessionManager.kt 34–53 | First SCO/BLE candidate selected. Boolean acceptance used without an active-route callback | Multiple paired devices and slow route changes can select or start on the wrong microphone. A capture-device trace is required to attribute a missed phrase |
| AndroidSttEngine.kt 153 and SpeechSession.kt 78,136 | Ordinary commands start a second recognizer and wait three seconds for a continuation | Built-in endpoint delay plus an extra silence interval after even a complete command. Interpreter uses a different path |
| SkillRouter.kt 59–68 | Equal high scores go to first registered skill | Ambiguous input can invoke an arbitrary action |
| OfflineAnswer.kt 106–123,175–185 | Model sentinel can call lookup with lookup disabled. Short follow-ups use previous output to form an external query | Lookup policy and previous private content can cross the chat boundary |
| ActionLogEntity.kt 22–29 and MemoryLearner.kt 19–52 | Undo log covers selected mutations. Preference extraction has no route outcome or explicit correction key | Repeating a misunderstood phrase can choose the same skill again |
| bugs.md S04,S08,S15 | Previous model runs report partial word matches and inconsistent Bengali output | A passing script/word-presence assertion is insufficient for translation or recognition accuracy |
| WhatsAppParser.kt command parser | Dictated punctuation and `in <group>` skipped chat parsing or were passed to phone contacts | No deterministic WhatsApp chat lookup and possible generic app selection |
| DeviceSkill.kt openApp | App identity could be selected by fuzzy matching or Gemma and auto-launched | An explicit request could open YouTube or Messages |
| NotificationSkill.kt matcher | Typical polite prefixes excluded from the grammar | Device capability question reached conversational Gemma |

## Target turn

```mermaid
flowchart LR
    A[Talk / assistant gesture / typed input] --> B[One cancellable turn]
    B --> C[Final transcript or typed command]
    C --> D{Direct input and approved correction?}
    D --> E[Rules and typed slots]
    E --> F{Unique validated action?}
    F -->|yes| G[Tool policy and confirmation]
    F -->|ambiguous| H[Clarification]
    F -->|miss| I[Local schema-limited proposal or chat]
    I -->|proposal| G
    I -->|answer| J[Display and speech]
    G --> K[Android adapter]
    K --> J
    K --> L[Local outcome and failure category]
    L --> M[User-reviewed correction]
    M --> D
```

Working memory belongs to the active chat and its cancellable turn. Episodic records should contain tool, coarse time, result category and explicit correction occurrence. Keep arbitrary utterances and recipients out of telemetry. Store user-authored exact aliases separately from telemetry, resolve before ordinary matching and re-run the full permission and confirmation path. Keep aliases inspectable, removable and bounded. An inferred time-of-day routine can suggest an action after repeated confirmed uses. It must still pass normal policy on invocation. This adapts Reflexion's feedback loop and CoALA's memory partition to deterministic tools. [Reflexion](https://arxiv.org/abs/2303.11366) · [CoALA](https://arxiv.org/abs/2309.02427)

Keep the existing Gemma runtime for chat and constrained proposals. For execution, Kotlin owns the tool allowlist, required slots, bounds, ambiguity, authorization and the OS result. Distinguish opening an external editor from delivery. Automatically retry only pre-dispatch transient failures. An uncertain side effect requires inspection before retry. [Building effective agents](https://www.anthropic.com/research/building-effective-agents)

Keep the installed on-device SpeechRecognizer and IndicConformer packs as the baseline. Select local language support, bound startup and cancellation, retain explicit dictation stitching, measure command latency separately. Benchmark whisper.cpp multilingual base with Silero VAD on the same recordings before adding native code and weights. Use its smaller multilingual tiny model if base misses the latency or RAM budget. Faster-Whisper exposes a Python runtime and is a desktop comparison candidate. A hosted STT introduces connectivity and disclosure dependencies. Compare command and slot accuracy, word error rate, p50/p95 endpoint latency, peak RSS and offline behavior. [Android recognition](https://developer.android.com/reference/android/speech/SpeechRecognizer) · [whisper.cpp](https://github.com/ggml-org/whisper.cpp) · [Silero VAD](https://github.com/snakers4/silero-vad) · [Faster-Whisper](https://github.com/SYSTRAN/faster-whisper)

For WhatsApp contacts, use the verified phone-number chat link. For groups, share text explicitly to WhatsApp and let the user select the chat in its picker. For notifications, read the Android listener's active snapshot after access is granted. [WhatsApp Click to chat](https://faq.whatsapp.com/5913398998672934/) · [Android ACTION_SEND](https://developer.android.com/reference/android/content/Intent#ACTION_SEND)

Use the Android assistant role for background assist gestures. Android arbitrates media buttons between playback sessions. Claiming playback continuously would interfere with music. Request a communication route only during capture, observe device activation, and release on completion or cancellation. Classic headset microphone operation can switch playback to HFP. Verify restoration on the actual headset. [Media buttons](https://developer.android.com/media/legacy/media-buttons) · [Voice interaction service](https://developer.android.com/reference/android/service/voice/VoiceInteractionService) · [Audio routing](https://developer.android.com/develop/connectivity/bluetooth/ble-audio/audio-manager)

## Implementation and acceptance sequence

1. Reproduce Gradle failures. Repair routing, chat lookup boundaries and speech timing. Run the whole JVM suite, debug build and lint.
2. Add explicit correction retrieval and replay through normal policy. Test replacement, persistence, removal, denied permissions and external input.
3. Exercise media-key delivery and audio cleanup independently, with handset only and a paired headset, before/during/after a turn. Test cancellation, disconnect, foreground, Home, lock and competing playback.
4. Inventory skills, UI, storage, providers and device integration. Record the exact assertion or hardware observation per row. Leave an unverified result wherever evidence is missing.
