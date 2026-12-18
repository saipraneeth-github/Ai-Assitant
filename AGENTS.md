# AGENTS.md: MyAssistant

You are working on a personal, on-device Android voice assistant.
Owner: beginner-to-intermediate developer. Explain jargon briefly, keep code simple.

## Read order (every session)
1. This file  2. docs/PROGRESS.md  3. docs/TASKS.md (find the next unchecked task)
4. docs/ARCHITECTURE.md  5. plan.md (only the sections the task references)

## Stack (fixed)
Kotlin · Jetpack Compose · single Gradle module `:app` · minSdk 31 · coroutines/Flow ·
Room (data) · DataStore (settings) · OkHttp + Jsoup (network) · manual DI (`AppContainer`, no Hilt).
JNI/C++ only if a library requires it.

## Commands
- Build:        ./gradlew :app:assembleDebug
- Unit tests:   ./gradlew :app:testDebugUnitTest
- Lint:         ./gradlew :app:lintDebug
- Install:      ./gradlew :app:installDebug   (physical phone over adb)
Batch verification after 2–3 completed features. Run the build and affected unit tests once per batch.
Run full Android lint once for a major build or a substantial change. Skip full lint for routine
edits, documentation, and minor fixes. Skip unit tests for small intermediate edits and
documentation-only changes. If a check fails, fix or report it and rerun only the affected
checks. Keep diagnostic output brief.

## Non-negotiable rules
1. No server that the owner hosts. Speech, intent parsing, and the local LLM run on the phone.
   Allowed network: Gemini API (grounded search), search APIs, public web pages, Open-Meteo.
2. Deterministic actions (timer, alarm, call, SMS draft, notes, navigation) use rules and Android APIs.
   The LLM is only for summaries, key points, and (later) fuzzy-command fallback.
3. Never log transcripts, contacts, phone numbers, or message text. Use `Log` with non-sensitive tags only.
4. Secrets only in `local.properties` → `BuildConfig`. Never hardcode keys. Never commit models or keys.
5. Every skill must work when: permission denied, offline, input unknown. Return a friendly spoken message; never crash.
6. Do NOT: scrape google.com results, record or transcribe calls, use accessibility services,
   or run always-on listening, until a task explicitly says so.
7. License hygiene: study GPL code (e.g. Dicio) but do not copy it. MIT/Apache is allowed with a NOTICE entry.
8. Do not add a dependency that is not listed in gradle/libs.versions.toml without asking.
   If a new one is needed, state: name, version, license, why, and the alternative.

## Verification protocol (anti-hallucination)
Before using any external library, Android API added after API 31, REST endpoint, or model file:
- Check the official docs or README (versions, class names, endpoints, license).
- If you cannot check, write `UNVERIFIED:` in your reply with what the owner must confirm. Do not guess.
- Never invent method names. If unsure, write a thin wrapper behind our interface and mark the TODO.

## Working style
- One task card at a time, in order, unless the owner says otherwise.
- Small vertical slice: it builds, runs on the phone, and has a one-line manual test.
- Complete files, no "..." placeholders in code the owner must paste.
- Ask at most 3 questions, and only if blocked. Otherwise state the assumption and proceed.
- Do not refactor unrelated code. Do not rename public contracts in `core/` without approval.

## Definition of Done (verification shared across the batch)
- [ ] Builds and affected unit tests pass. For major builds or substantial changes, lint has no new errors.
- [ ] Task's acceptance criteria are met and its manual test is written in the reply
- [ ] Handles denied permission, offline, and unknown input
- [ ] No secrets or PII logging
- [ ] docs/TASKS.md checkbox ticked and docs/PROGRESS.md updated (see handoff format there)

## Reply format for each task
1. Task ID and one-line goal  2. Files changed (paths)  3. Code  4. Gradle/manifest changes
5. How to test on the phone  6. What can go wrong and how to debug  7. UNVERIFIED items  8. Proposed next task

## Git & Google Drive sync policy

| What | Git | Google Drive |
|---|---|---|
| `app/src/`, `app/schemas/`, `docs/`, `prompts/`, `README.md`, `AGENTS.md`, `NOTICE`, and `plan.md` | Commit | Sync |
| Gradle build files, `gradle/` including the wrapper JAR, `gradlew`, `gradlew.bat`, and `local.properties.example` | Commit | Sync |
| `local.properties`, API keys, signing keystores, and personal app data | Keep local | Exclude |
| `.gradle/`, `.kotlin/`, `.idea/`, `.harness/`, `.playwright-mcp/`, `build/`, `app/build/`, `artifacts/`, APKs, crash/replay logs (`hs_err_pid*.log`, `replay_pid*.log`), applied patches (`*.patch`, `*_patch*.txt`, `*-patch.txt`), and model weights such as `*.litertlm` | Ignore | Exclude |
During submission review, read docs/SUBMISSION.md on resume and after each task. Update evidence before continuing.
