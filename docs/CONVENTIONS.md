# CONVENTIONS

## Code
- Kotlin official style. Max ~300 lines per file; one public class per file for skills.
- Explicit types on public APIs; `val` over `var`; no `!!` outside tests.
- Parsing logic is **pure** (no Android imports) so it can be unit-tested on the JVM.
- Spoken strings live in `core/Spoken.kt` (one object, named constants), so wording is easy to change.
- No Hilt/Dagger in v1: `AppContainer` constructs everything and the Activity/ViewModel gets it from `Application`.
- Coroutines: `suspend` for one-shot work, `Flow` for streams; always rethrow `CancellationException`.
- Network: OkHttp singleton, 8–10 s connect/read timeouts, a User-Agent `MyAssistant/0.1`, no logging of bodies.

## Logging and privacy
- `Log.d/e` with a tag per class. Never log: transcripts, contact names, numbers, message bodies, API keys, URLs with tokens.
- Crash handling: no analytics SDKs.
- Notes and reminders are stored locally. Don't put them in logs or backups (`allowBackup=false` for v1).

## Tests
- JUnit4 + kotlinx-coroutines-test. Fakes over mocks (`FakeSttEngine`, `FakeTtsEngine`).
- Naming: `fun parses_one_hour_thirty_minutes()`. Table-driven tests for phrase lists.
- A new parser requires at least 8 positive and 3 negative cases from SPEC_INTENTS.md.
- Network parsers are tested with recorded fixtures in `src/test/resources/` (no live calls in unit tests).

## Git
- Branch per task: `t-021-alarm-skill`. Commit message: `T-021: add AlarmSkill with TimeParser and tests`.
- Never commit: local.properties, models, keystores, API keys.
- (Arena session note: work happens on the session branch; the per-task branch rule applies when the owner works locally.)

## UX voice rules
- Replies under ~25 words where possible. Put long content on screen and say only the summary.
- Confirm before irreversible or costly actions (calls, SMS, clearing lists).
- Always speak failures in plain words and say what the user can do next.
