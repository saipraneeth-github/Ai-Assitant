# PROGRESS (handoff log: newest entry on top)

## Current state
- Phase: P0 + P1 complete; P2 started (T-020, T-021 done)
- Last completed task: T-021 (AlarmSkill)
- Next task: T-022 (Room setup)
- Known issues: none in code; on-device build/run not yet performed (see sandbox note below)
- Open UNVERIFIED items: see the list in the latest handoff entry

> **Sandbox build note (read first):** this session ran in the Arena sandbox, which has **no Android
> SDK / Gradle / Maven access**. `./gradlew :app:assembleDebug`, `:app:testDebugUnitTest`, and
> `:app:lintDebug` could NOT be run here. Instead, the pure logic was compiled with a standalone
> **Kotlin 2.4.21** compiler and **55/55** unit/smoke tests passed (see "Measured" below). The voice
> engines, AppContainer, and Secrets were also compile-checked against stubs that mirror the real
> Android API signatures. The Compose UI was hand-reviewed (Compose/AndroidX jars unavailable here).
> **The owner must run the Gradle commands in AGENTS.md and the one-line phone tests before treating
> any task as fully Done.**

## Verified facts (checked against official sources, 2026-11-28)
- **AGP 9.5.3** is the latest stable (dl.google.com maven-metadata). AGP 9 uses **built-in Kotlin**:
  do NOT apply `org.jetbrains.kotlin.android`. Applying `org.jetbrains.kotlin.plugin.compose`
  (>= 2.2.10) aligns the Kotlin Gradle plugin automatically. Source: developer.android.com/build/migrate-to-built-in-kotlin.
- **AGP 9 new SDK DSL**: `compileSdk { version = release(37) }`, `minSdk { version = release(31) }`,
  `targetSdk { version = release(37) }`. Source: android/gradle-recipes `addCustomBuildConfigFields` (agp-9.0 branch).
- **AGP 9 BuildConfig fields** use the variant API: `androidComponents.onVariants { it.buildConfigFields?.put(name, BuildConfigField(type, value, comment)) }`.
  String values must include escaped quotes. Source: same recipe.
- **Kotlin 2.4.21** (github.com/JetBrains/kotlin releases), **KSP 2.3.14** (KSP2; AGP 9 needs >= 2.3.6),
  **coroutines 1.11.0**, **Compose BOM 2026.11.01** (compose 1.13.0 / material3 1.5.0),
  **Room 2.8.5**, **core-ktx 1.19.1**, **lifecycle 2.11.1**, **activity 1.13.0**, **datastore 1.3.0**,
  **browser 1.10.0**, **work 2.12.0**, **OkHttp 5.5.1**, **Jsoup 1.24.1**, **Readability4J 1.0.8**, **JUnit 4.13.2**.
- **Gradle 9.6.0** wrapper (AGP 9.5 minimum/default). Latest Gradle is 9.9.3 if the owner wants to bump.
- **compileSdk/targetSdk 37** (Android 17, stable since 2026-06-16). minSdk 31.
- **SpeechRecognizer.createOnDeviceSpeechRecognizer / isOnDeviceRecognitionAvailable are API 31, NOT 33**
  (the kit assumed 33). With minSdk 31 no SDK_INT guard is needed — only the availability check.
  Source: developer.android.com/reference/android/speech/SpeechRecognizer.
- **TextToSpeech.setLanguage(Locale) returns Int**, so Kotlin has NO synthetic `language` property —
  call `setLanguage(...)` explicitly. `speak(CharSequence, Int, Bundle?, String)` is API 21.
  Source: developer.android.com/reference/android/speech/tts/TextToSpeech.

## Handoff entry format (append after every task)
### YYYY-MM-DD: T-0XX <title>
- Done: <what works, one or two lines>
- Files: <paths>
- Manual test result on phone: <pass/fail + notes>
- Measured: <latency / tokens/sec / RAM if relevant>
- Decisions made: <short>
- UNVERIFIED / owner must check: <list>
- Next: T-0YY

---

### 2026-11-28: Session 1 — bootstrap + P0 + P1 + T-020/T-021
- Done: Added the full handoff kit (AGENTS/CLAUDE/plan/docs/prompts). Built the AGP 9 project skeleton,
  core contracts, TimerSkill, secrets + permission helper, AndroidSttEngine, AndroidTtsEngine,
  AppContainer, Compose UI (Talk button, transcript, key points/sources), permission events, and
  AlarmSkill + TimeParser. Registered Timer/Alarm/Echo skills.
- Files:
  - Root: AGENTS.md, CLAUDE.md, plan.md, .gitignore, settings.gradle.kts, build.gradle.kts,
    gradle.properties, gradlew(.bat), gradle/wrapper/*, gradle/libs.versions.toml, local.properties.example, README.md, NOTICE
  - docs/: ARCHITECTURE, TASKS, SPEC_INTENTS, PROMPTS, CONVENTIONS, REFERENCES, PROGRESS, benchmarks, MASTER_PROMPT
  - prompts/: session-start, do-task, verify-api, debug, handoff, review
  - app/build.gradle.kts, app/proguard-rules.pro, app/src/main/AndroidManifest.xml, res/*
  - core/: Models, Skill, Voice, Spoken, Confirm, SkillRouter, Orchestrator
  - skills/: TimerSkill, AlarmSkill, EchoSkill · nlu/: TimeParser · voice/: AndroidSttEngine, AndroidTtsEngine
  - data/: Secrets · ui/: MainActivity, AssistantScreen, AssistantViewModel, PermissionGate · AppContainer.kt, MyAssistantApp.kt
  - tests: core/OrchestratorTest, skills/{TimerSkillTest, DurationParserTest, AlarmSkillTest}, nlu/TimeParserTest
- Manual test result on phone: NOT RUN (no device in sandbox). Owner to run, per task:
  - T-001: install, launch → blank-ish Compose screen, no crash.
  - T-010/011/012: tap Talk, say "echo hello" → hears "hello"; button cancels mid-listen/speech.
  - T-013: revoke mic permission, tap Talk → rationale + system prompt; grant → retries.
  - T-020: "set a timer for 5 minutes" → system timer + spoken confirmation.
  - T-021: "wake me at 6:30 am" → system alarm.
- Measured: 55/55 pure unit/smoke tests pass under Kotlin 2.4.21 (TimerSkill 12, DurationParser 11,
  TimeParser 20, AlarmSkill 7, Orchestrator smoke 5). Voice/AppContainer/Secrets compile-checked vs API stubs.
- Decisions made:
  - Used AGP 9.5.3 built-in Kotlin (no kotlin-android plugin) + new SDK DSL + variant BuildConfig API.
  - Replaced the kit's `Theme.AppCompat` with a platform `Theme.MyAssistant` (no AppCompat dependency).
  - Used `compileOptions` (bytecode 17) instead of a Java 17 toolchain to avoid forcing a JDK download.
  - Fixed the kit's deliberate `DurationParser` typo (`else_` → proper `when`).
  - Added `testOptions.unitTests.isReturnDefaultValues = true` so `android.util.Log` works in JVM tests.
  - On-device STT: no SDK_INT guard needed (API 31); availability check only. Cloud fallback flags `usingCloudRecognizer`.
  - AlarmSkill: AlarmClock intents fire at the next occurrence of hour:minute; they cannot target a
    calendar date, so "tomorrow" is best-effort (exact-date scheduling belongs to ReminderSkill/T-025).
- UNVERIFIED / owner must check:
  - The full Gradle build (`assembleDebug`, `testDebugUnitTest`, `lintDebug`) on a machine with the Android SDK.
  - Compose UI compilation/runtime (could not compile Compose in the sandbox).
  - Real microphone/TTS behavior and Bluetooth routing on the phone.
  - That KSP 2.3.14 + Room 2.8.5 + Kotlin 2.4.21 resolve together in the owner's Gradle (versions are
    individually verified as latest stable; the combination is expected to work but was not resolved here).
- Next: T-022 (Room setup)

### 2026-11-28: Session 2 — P2 daily utilities (T-022 … T-029)
- Done: Implemented the whole P2 phase in task order.
  - T-022 Room: NoteEntity/ListItemEntity/ReminderEntity + DAOs, AppDatabase v1 (exportSchema=true,
    singleton get(context), file myassistant.db). Instrumented in-memory DaoTest (3 tests).
  - T-023 NotesSkill + NoteParser (add/read last 5/delete last; empty → "You have no notes.").
  - T-024 ListsSkill + ListParser (add/remove/read/clear; default list "shopping"; clear asks Confirm).
  - T-025 ReminderSkill + ReminderParser + service/{ReminderScheduler,ReminderReceiver,BootReceiver}.
    Room-backed; AlarmManager exact when canScheduleExactAlarms(), else inexact setAndAllowWhileIdle
    with a spoken note; notification channel "reminders"; POST_NOTIFICATIONS requested via PermissionNeeded;
    re-scheduled on BOOT_COMPLETED. Manifest receivers registered.
  - T-026 WeatherSkill + WeatherParser + web/OpenMeteoClient (OkHttp + org.json, no new deps).
    Geocoding + forecast endpoints verified against open-meteo.com/en/docs; WMO code table mapped;
    home-city fallback from SettingsStore; 30-min forecast cache + lifetime geocode cache;
    offline → "I can't reach the weather service right now."
  - T-027 NavigationSkill + NavigationParser (google.navigation:q= → geo:0,0?q= fallback).
  - T-028 DeviceSkill + DeviceParser (CameraManager torch, AudioManager volume up/down/max/mute,
    PackageManager "open <app>" with exact-then-contains label match; unknown app message).
  - T-029 SettingsStore (DataStore: mode/homeCity/ttsVoice/speechRate/geminiEnabled) + core/AssistantMode.
- Files added:
  - data/: NoteEntity, ListItemEntity, ReminderEntity, AppDatabase, SettingsStore
  - nlu/: NoteParser, ListParser, ReminderParser, WeatherParser, NavigationParser, DeviceParser
  - skills/: NotesSkill, ListsSkill, ReminderSkill, WeatherSkill, NavigationSkill, DeviceSkill
  - service/: ReminderScheduler, ReminderReceiver, BootReceiver · web/: OpenMeteoClient · core/: AssistantMode
  - tests: nlu/{NoteParserTest, ListParserTest, ReminderParserTest, WeatherParserTest, NavigationParserTest, DeviceParserTest}
  - androidTest: data/DaoTest
- Files modified: AppContainer (registered Reminder/Notes/Lists/Weather/Navigation/Device + OkHttpClient +
  SettingsStore), AndroidManifest (receivers + TTS_SERVICE query), SkillRouter (POST_NOTIFICATIONS description),
  app/build.gradle.kts (instrumentation runner, room.schemaLocation KSP arg, androidTest deps),
  gradle/libs.versions.toml (androidx.test.ext:junit 1.3.0, androidx.test:runner 1.7.0 — test-only, Apache-2.0).
- Measured: 129/129 pure unit/smoke tests pass under Kotlin 2.4.21. Breakdown: TimerSkill 12,
  DurationParser 11, TimeParser 20, AlarmSkill 7, Orchestrator smoke 2 (= 52 existing) + NoteParser 13,
  ListParser 13, ReminderParser 12, WeatherParser 14, NavigationParser 8, DeviceParser 17 (= 77 new).
  (The 3 coroutines-test OrchestratorTest methods and the 3 instrumented DaoTest methods are not run by
  the sandbox harness.) The full Android-dependent layer (core/nlu/data/web/service/skills)
  compile-checked against accurate API stubs (Room, DataStore, OkHttp, org.json, CameraManager,
  AudioManager, PackageManager, AlarmManager, NotificationCompat) — EXIT 0.
- Decisions made:
  - Reminder exact-alarm policy: SCHEDULE_EXACT_ALARM (not USE_EXACT_ALARM, which Play restricts to
    alarm/calendar apps). Falls back to inexact + tells the user when exact is denied (Android 14+ default).
  - ReminderParser computes the trigger at match time; "at 5" with no am/pm parses literally as 5:00
    (next occurrence), matching TimeParser. A time is required in v1.
  - Weather: no location permission; home-city setting + spoken city. Forecast cached 30 min per coords.
  - NavigationSkill id is "navigate" (matches SPEC_INTENTS); slot "destination".
  - DeviceSkill needs no runtime permission (torch mode ≠ camera capture); relies on manifest <queries>.
  - Verified: androidx.test.ext:junit:1.3.0 POM depends on androidx.test:core:1.7.0 (compile), so
    ApplicationProvider in DaoTest resolves transitively — no separate androidx.test:core dependency added.
- UNVERIFIED / owner must check:
  - Full Gradle build (assembleDebug, testDebugUnitTest, lintDebug) and connectedDebugAndroidTest (DaoTest)
    on a machine with the Android SDK. KSP 2.3.14 + Room 2.8.5 schema export not run here.
  - Reminder notification firing with the app closed, and re-schedule after a real reboot.
  - POST_NOTIFICATIONS runtime prompt flow on Android 13+; exact-alarm settings screen on Android 14+.
  - Live Open-Meteo responses (endpoints/params verified from docs, not called from the sandbox).
  - Flashlight/volume/app-launch on real hardware; "open <app>" label matching across launchers.
  - DataStore persistence across restart (SettingsStore) on device.
- Next: T-030 (ContactResolver) — start of P3 (calls/SMS/Bluetooth/triggers).
