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
