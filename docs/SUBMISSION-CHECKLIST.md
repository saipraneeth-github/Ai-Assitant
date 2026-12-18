# Submission checklist

Original open markers at ea3cc70. Done means the indicated slice has direct evidence. Not Done includes partial implementations pending acceptance. T numbers refer to previously completed cards in TASKS.md and do not imply a new physical test. Follow the links for full requirements.

## docs/TASKS.md

- [26](TASKS.md#L26) **Not Done - device background selection, distances and unseen mixed speech pending**. Verify background CPU selection on real hardware, test very quiet speech across more distances, and evaluate natural mixed turns with unseen names, negation and numbers before considering automatic switching.
- [33](TASKS.md#L33) **Not Done - onset conditioning exists, actual quiet-room threshold pending**. Investigate low-level speech onset without automatically recording a second turn or accepting background noise.
- [40](TASKS.md#L40) **Not Done - foreground switch passed previously, new headset and multilingual regressions pending**. Check mixed-language speech and no silent rerecord after real capture. Investigate the interrupted automated CPU-to-GPU run. See SA-03 for quiet speech and Project B-only retrieval.
- [69](TASKS.md#L69) **Not Done - signed install, permissions and full physical matrix pending**. T-088e Reported routing fixes and production verification
- [79](TASKS.md#L79) **Not Done - physical equipment check required**. Compare the historical Tiny miss with live short, quiet and mixed-language speech. Finish representative peripheral and permission recovery checks.
- [80](TASKS.md#L80) **Not Done - release signer, disposable profile and distribution choice required**. Verify a signed production-equivalent clean install and supported upgrade on a disposable profile; verify the actual delivery track and SMS policy if Google Play is chosen.
- [89](TASKS.md#L89) **Not Done - large text and live sweep need a display and IR device**. Follow-up device coverage: repeat at a larger font scale and verify Stop and Device responded stay visible while a live sweep scrolls. Coordinate the appliance check with T-088c.
- [92](TASKS.md#L92) **Not Done - physical sweep and response detection pending**. T-088c Flipper Jr IR device discovery
- [100](TASKS.md#L100) **Not Done - physical equipment check required**. On an IR-capable phone, aim at a TV and frame its status lamp or picture in Sweep. Enable Camera auto-stop, start Power sweep, verify the candidate holds when the TV responds, then test another button and save a name. Repeat with camera permission denied using Device responded. Repeat on a non-TV appliance with a known compatible IR remote.
- [105](TASKS.md#L105) **Not Done - real confirmation, on-device speech and routing checks pending**. T-088b Confirmation, speech privacy, and Maps alerts
- [112](TASKS.md#L112) **Not Done - controlled recipient test outstanding**. On a phone with a test recipient, request a carrier SMS by voice. Verify that the assistant reads the exact message and last four digits. Reply with a different request, then say “no.” The original action should stay unapproved and then cancel.
- [115](TASKS.md#L115) **Not Done - recognizer labels and Maps handoff failure need a handset**. Check that the Engine tab distinguishes Android on-device recognition from the Moonshine command pack. Check “traffic ahead” during Maps navigation with notification access granted, then try a destination with Maps disabled and without a browser. Check that the app reports the handoff failure.
- [120](TASKS.md#L120) **Not Done - native pipeline requires physical mic, stop and cancellation coverage**. Phase 1 · Shared speech recognition
- [125](TASKS.md#L125) **Not Done - physical recovery and permission checks pending**. T-088a Speech capture and offline recovery audit
- [130](TASKS.md#L130) **Not Done - foreground notification Stop requires Android**. Tap the Assistant mic, stop capture from its notification, and tap the mic again. Repeat in AI Chat and verify a spoken command in airplane mode.
- [133](TASKS.md#L133) **Not Done - mixed language, command corrections and physical voice checks pending**. T-088 Command execution, correction memory and voice reliability
- [215](TASKS.md#L215) **Not Done - scheduled delivery and follow-up reply need Android**. T-025a Spoken reminders and replies
- [257](TASKS.md#L257) **Not Done - controlled recipient test outstanding**. T-032a Confirmed carrier SMS
- [355](TASKS.md#L355) **Not Done - model-backed summary and private provider fixture pending**. T-055 PrivatePipeline
- [373](TASKS.md#L373) **Not Done - Android share and clipboard checks pending**. T-056 Share target + "summarize clipboard"
- [380](TASKS.md#L380) **Not Done - configured provider, fixtures and device results pending**. T-057 Search link providers and local summaries
- [393](TASKS.md#L393) **Not Done - settings persistence and model paths require phone acceptance**. T-060 Settings UI
- [399](TASKS.md#L399) **Not Done - benchmark session outstanding**. T-061 [HUMAN] Benchmarks + 1-hour battery/RAM session · Accept: docs/benchmarks.md complete.
- [401](TASKS.md#L401) **Not Done - prior baseline exists, cancellation and long-chat matrix incomplete**. Run the iQOO baseline for cold and warm Gemma turns, long-chat recall, cancellation and background recovery before changing the runtime.
- [402](TASKS.md#L402) **Done - README covers setup and NOTICE maps all 25 catalog libraries plus direct dependencies**. T-062 README + NOTICE · Accept: README setup (keys, models, build); NOTICE lists every third-party library and license.
- [410](TASKS.md#L410) **Not Done - controlled duplicate contacts and recipient required**. T-080 Reliable call confirmation and typed local tools
- [421](TASKS.md#L421) **Not Done - history and policy coverage implemented, phone undo scenarios pending**. T-081 Action history, policies, and everyday tools
- [439](TASKS.md#L439) **Not Done - JVM golden fixture present, on-device Gemma delegation outstanding**. T-085 Tool contracts, prompt, and golden fixture
- [463](TASKS.md#L463) **Not Done - local prompt tests present, model and live-routing acceptance pending**. T-086 Offline answers and calculator
- [517](TASKS.md#L517) **Not Done - 30 offline speech turns, TalkBack, speed and energy checks outstanding**. T-082 Voice controls, performance, and accessibility
- [557](TASKS.md#L557) **Not Done - lock checks and calendar overlap implemented, context triggers and scheduling still open**. T-083 Personal context, notifications, and proactive routines
- [570](TASKS.md#L570) **Not Done - preview exists, device approval and cancellation pending**. T-083a Custom routine previews
- [574](TASKS.md#L574) **Not Done - encrypted progress exists, actual process restart pending**. T-083b Resumable custom routines
- [578](TASKS.md#L578) **Not Done - real provider and query approval check pending**. T-084a Read-only Research
- [582](TASKS.md#L582) **Not Done - vision gate and compatible home setup required**. T-084 Multimodal workflows and optional integrations
- [600](TASKS.md#L600) **Not Done - isolated storage test present, handset acceptance pending**. T-075 Explicit local memory
- [604](TASKS.md#L604) **Not Done - shopping and navigation acceptance pending**. T-076 Validated Gemma intent fallback and short context
- [627](TASKS.md#L627) **Not Done - review-only action extraction added, editable note and real model acceptance pending**. T-077 Write, rewrite, and find personal information
- [635](TASKS.md#L635) **Not Done - opt-in wake accuracy, screen-off and battery pending**. T-078 Optional hands-free and device integrations
- [647](TASKS.md#L647) **Not Done - Odia fidelity pending**. T-079 Two-person offline interpreter
- [678](TASKS.md#L678) **Not Done - provider, account and playback checks need the device**. T-070 Voice media controls and song search
- [683](TASKS.md#L683) **Not Done - physical equipment check required**. T-071 Car voice activation and safe preferences
- [691](TASKS.md#L691) **Not Done - Gemma capture, approved save and reminder delivery pending**. T-072 Capture and follow up with Gemma
- [699](TASKS.md#L699) **Not Done - seven-day agenda and scoped retrieval added, next-day phone recall pending**. T-073 Recall and daily briefing
- [707](TASKS.md#L707) **Not Done - commute destinations and external handoff checks require a handset**. T-074 Personal routines and app handoffs

## plan.md

- [66](../plan.md#L66) **Done - T-010 to T-013**. Push-to-talk voice loop (STT -> parse -> act -> TTS)
- [67](../plan.md#L67) **Done - T-020 to T-025**. Timers, alarms, reminders, notes, shopping/to-do lists
- [68](../plan.md#L68) **Not Done - physical equipment check required**. Calls by voice (contact lookup + confirmation) with Bluetooth routing
- [69](../plan.md#L69) **Not Done - controlled recipient test outstanding**. SMS drafts and voice-dictated messages (spoken confirmation)
- [70](../plan.md#L70) **Not Done - live search fixtures missing**. Web Q&A via Gemini grounded search -> spoken summary + ranked key points + sources
- [71](../plan.md#L71) **Done - T-042**. "Open in Google AI Mode" fallback
- [72](../plan.md#L72) **Not Done - T-055 and T-056 acceptance incomplete**. Summarize shared URL/text/clipboard (share sheet), private pipeline with local LLM
- [73](../plan.md#L73) **Done - T-026**. Weather (Open-Meteo)
- [74](../plan.md#L74) **Done - T-027 and T-028**. Navigation (`google.navigation:` intent), open apps, flashlight, volume
- [77](../plan.md#L77) **Not Done - external provider or consent check outstanding**. Private-mode toggle (Programmable Search or Brave + local LLM)
- [78](../plan.md#L78) **Not Done - T-073 briefing scope incomplete**. Morning briefing (weather, calendar, reminders, headlines)
- [79](../plan.md#L79) **Not Done - calendar handoff acceptance outstanding**. Calendar read/create
- [80](../plan.md#L80) **Not Done - T-070 provider checks pending**. Media control (media key events)
- [81](../plan.md#L81) **Not Done - T-083 notification access checks pending**. Read notifications aloud (`NotificationListenerService`) + quick replies
- [82](../plan.md#L82) **Not Done - physical equipment check required**. Car mode (auto-start on car Bluetooth connect)
- [83](../plan.md#L83) **Not Done - local routing implemented, model acceptance pending**. Short conversation memory for follow-ups
- [84](../plan.md#L84) **Not Done - T-079 Odia fidelity failure**. Two-person offline interpreter (T-079): alternate spoken turns, show both texts, and read each translation aloud.
- [85](../plan.md#L85) **Not Done - T-084 camera and document coverage incomplete**. Camera/screenshot text -> summary (ML Kit OCR + LLM)
- [86](../plan.md#L86) **Not Done - offline voice pack and trigger matrix incomplete**. sherpa-onnx upgrade (Whisper ASR, Piper TTS) and opt-in wake word
- [87](../plan.md#L87) **Not Done - assistant role requires device selection**. Default assistant role (`ROLE_ASSISTANT`)
- [90](../plan.md#L90) **Not Done - retrieval coverage incomplete for imported documents**. Local RAG over notes/PDFs/saved articles (embeddings + vector index)
- [91](../plan.md#L91) **Not Done - memo transcription and summary flow incomplete**. Voice memos with Whisper + auto-summary
- [92](../plan.md#L92) **Not Done - controlled recipient test outstanding**. Incoming-call announcements and voice answer (`ANSWER_PHONE_CALLS`)
- [93](../plan.md#L93) **Not Done - conflicts with current project rules**. LLM function calling (replace regex with tool-calling model)
- [94](../plan.md#L94) **Not Done - T-083b integration coverage missing**. Routines ("good night") + optional Tasker/Home Assistant hooks
- [95](../plan.md#L95) **Not Done - conflicts with current project rules**. Accessibility-service app control (last, risky)
- [286](../plan.md#L286) **Done - app/build.gradle.kts declares Compose and API 31**. Android Studio project (Kotlin, Compose, minSdk 31)
- [287](../plan.md#L287) **Not Done - revised layout differs from original proposal**. Package layout from §5.3
- [288](../plan.md#L288) **Not Done - physical equipment check required**. Permission-request flow with rationale text (RECORD_AUDIO, CALL_PHONE, READ_CONTACTS, POST_NOTIFICATIONS, BLUETOOTH_CONNECT)
- [289](../plan.md#L289) **Done - debugLocalProps and provider field isolation in app/build.gradle.kts**. Secrets via `local.properties` → `BuildConfig` (Gemini key placeholder)
- [290](../plan.md#L290) **Done - .gitignore covers local.properties, signing keys and .litertlm**. `.gitignore` covers keys and model files
- [294](../plan.md#L294) **Not Done - standard network recognition fallback restricted by local-only rule**. `SttEngine` using on-device `SpeechRecognizer` (fallback to the standard one with a visible warning)
- [295](../plan.md#L295) **Done - voice/AndroidTtsEngine.kt**. `TtsEngine` using Android TTS
- [296](../plan.md#L296) **Not Done - echo prototype superseded by action routing**. Talk button -> listen -> echo back what was heard
- [297](../plan.md#L297) **Done - T-013 and Orchestrator.failureMessage**. Handle errors (no speech, busy, no permission)
- [301](../plan.md#L301) **Not Done - SkillRouter and per-skill rules supersede original parser contract**. `Command` + rule-based `IntentParser` (15–20 phrases, see §10)
- [302](../plan.md#L302) **Done - T-002 with SkillRouter**. `Skill` interface + `ActionRouter`
- [303](../plan.md#L303) **Done - T-020 and T-021**. Timer and alarm (`AlarmClock` intents)
- [304](../plan.md#L304) **Done - T-022 to T-024**. Notes, lists (Room)
- [305](../plan.md#L305) **Done - T-025**. Reminders (`AlarmManager` exact alarm + notification; handle the exact-alarm permission)
- [306](../plan.md#L306) **Done - T-026**. Weather (Open-Meteo)
- [307](../plan.md#L307) **Done - T-027 and T-028**. Open app, flashlight, volume, navigation intent
- [311](../plan.md#L311) **Done - T-030 and T-031**. Contact lookup with fuzzy match + spoken confirmation ("Call Mom, yes or no?")
- [312](../plan.md#L312) **Done - T-031**. `ACTION_CALL` (system dialer handles in-call Bluetooth automatically)
- [313](../plan.md#L313) **Done - T-032 draft only**. SMS: dictate, read back, open prefilled `ACTION_SENDTO` draft
- [314](../plan.md#L314) **Done - T-033**. `AudioSessionManager`: detect BT headset; `setCommunicationDevice()` for assistant mic + TTS; fall back to the phone
- [315](../plan.md#L315) **Done - T-034 and T-035**. Triggers: home-screen widget, Quick Settings tile, headset button (media session)
- [319](../plan.md#L319) **Done - T-040**. `SearchProvider` interface and `GeminiGroundedSearch` (verify the model name and endpoint ⚠)
- [320](../plan.md#L320) **Done - T-040 and T-041**. Prompt format: `SUMMARY:` + ranked `KEY POINTS:`; parse the response and grounding citations
- [321](../plan.md#L321) **Done - T-041**. UI: summary, ranked key points, tappable sources
- [322](../plan.md#L322) **Done - T-042**. `openInGoogle(query, aiMode=true)` fallback
- [323](../plan.md#L323) **Done - T-042**. Connectivity check and friendly offline message
- [327](../plan.md#L327) **Not Done - benchmark session outstanding**. Run the official sample (MediaPipe/Gallery and/or llama.cpp Android) unchanged; record tokens/sec and RAM
- [328](../plan.md#L328) **Not Done - revised model installation path, see T-051**. `ModelManager` (download, checksum, storage location)
- [329](../plan.md#L329) **Done - T-052**. `LlmEngine` implementation with lazy load/unload
- [330](../plan.md#L330) **Done - T-053**. `ReadabilityExtractor` (Jsoup + Readability4J)
- [331](../plan.md#L331) **Done - T-054**. `TextRank` + position/number/entity boosts -> top ~10 sentences
- [332](../plan.md#L332) **Not Done - T-055 acceptance incomplete**. Summary prompt -> 3 sentences + 3–5 ranked key points
- [333](../plan.md#L333) **Not Done - T-056 acceptance incomplete**. Share-sheet target: "Summarize with MyAssistant"
- [334](../plan.md#L334) **Not Done - external provider or consent check outstanding**. `ProgrammableSearch` or `BraveSearch` provider and PRIVATE mode toggle
- [335](../plan.md#L335) **Not Done - source highlighting coverage outstanding**. Highlight source sentences in the UI
- [339](../plan.md#L339) **Not Done - T-060 settings checks incomplete**. Mode indicator (ONLINE/PRIVATE/OFFLINE)
- [340](../plan.md#L340) **Not Done - T-060 settings checks incomplete**. Settings screen (keys, mode, voice, model)
- [341](../plan.md#L341) **Not Done - benchmark session outstanding**. Battery and RAM check over a 1-hour session
- [342](../plan.md#L342) **Done - README.md and NOTICE**. README with setup steps; NOTICE file for third-party licenses
- [424](../plan.md#L424) **Not Done - per-candidate freshness check**. Last commit within about 6 months, or the project is feature-complete
- [425](../plan.md#L425) **Not Done - per-candidate license gate**. License acceptable (MIT/Apache fine; GPL → study only, don't copy)
- [426](../plan.md#L426) **Not Done - full acceptance scenario outstanding**. Official Android demo builds with my Gradle/AGP version
- [427](../plan.md#L427) **Not Done - full acceptance scenario outstanding**. arm64 build runs with acceptable speed on my phone
- [428](../plan.md#L428) **Not Done - Preview includes private English assets**. Models downloaded at runtime, not bundled in the APK
- [429](../plan.md#L429) **Not Done - external provider or consent check outstanding**. API quotas, pricing, and availability checked for a new account today
- [430](../plan.md#L430) **Not Done - per-candidate notice gate**. Added to NOTICE with license text
- [436](../plan.md#L436) **Not Done - owner or device decision pending**. Phone brand/Android version: does it support Gemini Nano/AICore (Tier E)?
- [437](../plan.md#L437) **Not Done - external provider or consent check outstanding**. Can I still create a Programmable Search engine and key?
- [438](../plan.md#L438) **Not Done - no comparative benchmark**. Which 3B model is fastest and best on my phone (benchmark 2)?
- [439](../plan.md#L439) **Not Done - physical equipment check required**. Headset/car model to test Bluetooth routing with?
- [440](../plan.md#L440) **Not Done - owner or device decision pending**. Preferred languages besides English?
- [462](../plan.md#L462) **Not Done - T-084a reference and freshness checks outstanding**. Return source links and dates. Distinguish official project evidence, independent tests and firsthand reports. Say when there is no indexed result, a page cannot be read, or comments could not be checked. Treat retrieved text as evidence, never as permission to perform actions. Do not send audio, chat history, or private records as search context.
- [463](../plan.md#L463) **Not Done - external provider or consent check outstanding**. Before direct Reddit search or comment retrieval, verify Reddit's approval policy and Data API rules; use approved authentication, limits and retention handling. Public indexed links are the first release scope. No account sign-in or posting is needed for it.
- [469](../plan.md#L469) **Not Done - requires matched independent recordings and verified pack**. Compare the exact Shruti Telugu Android-format pack (~54 MB) against Jarvis's existing IndicConformer with identical, fresh Telugu-English audio on the PC first. No hints or action dispatch. Score song and artist names, dates, explicit playback vetoes, and false speech on silence; include Telugu-only and English-only controls. Verify the pinned pack and runtime compatibility. The publisher reports better mixed-conversation but worse read-Telugu results for its native model; an independent live-mic result for the Android pack was not found. Retest acoustically on the phone only if the candidate earns it.
- [470](../plan.md#L470) **Not Done - benchmark session outstanding**. Keep Sarvam Saaras v4 as a separate opt-in online comparison. Independent read-Telugu testing was promising but mixed-language number formatting hurt exact date matching; another benchmark found v3 ahead on fresh Hindi/Hinglish, not Telugu-English. Start with synthetic files and no hints if authorized. Verify workspace retention and organization training consent before any real recordings.

## docs/CAR_AND_HANDSFREE.md

- [38](CAR_AND_HANDSFREE.md#L38) **Not Done - physical equipment check required**. Pair the phone with the car; press the steering-wheel voice button; record which app opens.
- [39](CAR_AND_HANDSFREE.md#L39) **Not Done - full acceptance scenario outstanding**. Verify MyAssistant handles `VOICE_COMMAND` / `VoiceInteractionService` reliably both unlocked and locked.
- [40](CAR_AND_HANDSFREE.md#L40) **Not Done - physical equipment check required**. Confirm headset play-pause trigger works while the screen is off (`MediaButtonReceiver` / `HeadsetTrigger`).
- [41](CAR_AND_HANDSFREE.md#L41) **Not Done - physical equipment check required**. Confirm preferred music app + Bluetooth communication mic routing work cleanly from `"start my commute"` and `"driving mode"` in the car.

## docs/PREVIEW-QA-2026-12-15.md

- [22](PREVIEW-QA-2026-12-15.md#L22) **Not Done - full acceptance scenario outstanding**. One operator, one identified Preview build on the handset. Use synthetic notes, docs, and speech; do not dispatch calls, messages, or other external actions.
- [23](PREVIEW-QA-2026-12-15.md#L23) **Not Done - full acceptance scenario outstanding**. Rerun the tracker’s Android and model scenarios before closing the affected rows.

## Numbered setup tasks in plan.md

- [446](../plan.md#L446) **Not Done - owner API key and live grounded request required**. Gemini setup
- [447](../plan.md#L447) **Not Done - remote review only**. Clone and study Dicio
- [448](../plan.md#L448) **Not Done - separate demo builds outstanding**. Sherpa demos
- [449](../plan.md#L449) **Not Done - separate model benchmarks outstanding**. Gallery 1B and 3B
- [450](../plan.md#L450) **Done - project exists**. Start P0
