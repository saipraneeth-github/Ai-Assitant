# Android repair and verification guide

Baseline: commit `4f322ef`, debug app on the I2220 test handset. "Phone" below means we observed the old behavior on that handset. "Source" means the affected path was identified in the old source, not reenacted against real data or hardware.

## Reproductions, causes, and expected behavior

| # | Reproduction and baseline observation | Root cause | Expected after repair |
|---|---|---|---|
| 1 | **Phone:** Ask Private Lens to translate an image-only PDF with `ALPHA ORCHID 2718` on page 1 and `BRAVO QUARTZ 6049` on page 2. Only page 1 appeared. | The scanned-PDF path rendered page index 0 and then reported the document's full page count. | Both pages are rendered and answered separately, in order. A partial scan states which pages were missed. |
| 2 | **Phone, synthetic audio:** Feed the segmented `Call Amma` fixture through offline speech recognition. It transcribed the name as `mother`. No call was placed. | The first nonblank general decoder output won even when the short command could be checked by the specialized English command decoder. | Preserve the proper name when the existing command decoder independently recognizes the same action. Never place a real call to verify transcription. |
| 3 | **Phone, synthetic audio:** Feed the `open settings` fixture through an intentionally empty primary recognizer then the installed Whisper recovery model. Recovery did not identify Settings. | The observed failure occurred in the recovery model's decode of the tightly trimmed PCM, not in opening a new recording; audio conditioning is the working diagnosis. | Recover the command from the same PCM when possible, without replacing supplied audio or starting another recording. If the model still misses, record the failure. |
| 4 | **Phone, live speech:** Say "What is seven times eight?" The transcript showed `wattage 7 times 8`; the displayed and spoken answer was still 56. | The recognition path accepted the top word hypothesis even when Android had another equivalent math hypothesis. The original live audio and alternatives were not retained, so their exact ranking is unverified. | Prefer a clear, equivalent hypothesis the recognizer actually emitted. Keep the mathematical answer correct; do not rewrite a transcript from the expected answer. |
| 5 | **Phone, recording skill:** "Nudge me to bring my charger at seven" offered a web search instead of asking AM or PM. Nothing was scheduled. | Indirect reminder intent could go through model fallback without a grounded task and clock clarification. | Ask AM/PM; after "P.M." require normal permission or send the recording skill a 19:00 request. |
| 6 | **Phone, recording skill:** "I'm by the supermarket shelves. What was I supposed to pick up?" proposed checking off a placeholder item. Validation blocked the write but nothing was read. | An indirect store question was not recognized as list read; model delegation could reach a mutation path. | Read the shopping list without marking any item complete. Confirm genuine indirect writes through the normal action flow. |
| 7 | **Source:** Give a local command containing a dummy private token, then an ambiguous follow-up. The old web fallback could include the previous command's text. | Web context came from the general prior turn rather than prior web-only queries; the private-data check applied to the current input before combining it. | Fake provider sees no dummy private token. Only eligible, grounded web context may be reused, with approval before submitting the combined query. |
| 8 | **Source:** After a web offer, give an unrelated local command, then say "yes." The old offer could still be selected. | Pending search intent lived across unrelated turns and lacked a single-use, bounded lifetime. | The old offer is gone. Timely approval of the current offer still works once. Verify with a fake provider. |
| 9 | **Source:** Run a note-plus-reminder command against a note writer that succeeds and a fake alarm scheduler that fails. The old confirmation claimed both succeeded. | Composite capture inferred success from the absence of a pending action/permission and did not distinguish each child's outcome. | Report the saved note and failed reminder separately without repeating the note write. |
| 10 | **Source:** While a long response is being spoken, say "stop" early or start a longer interruption. Early short speech could be missed and initial words of a detected interruption lost. | Recognition was armed after a delay and warm-up, and capture restarted after the detector signaled instead of handing off the utterance audio. | Capture the interruption's onset in a temporary in-memory buffer, interrupt playback, and decode that same utterance. Exact physical latency depends on the phone and audio route. |
| 11 | **Baseline helper reproduced:** Open a text document with Gemma installed, then use a fake model that errors, returns blank, or times out. The old null-answer path used the same "Install Gemma" fallback as a missing model. | Missing model and installed-model failures converged on an unconditional reinstall suggestion. | Keep a readable local preview and report the actual timeout, empty reply, or generation failure. Suggest installing only when missing. |

## Build and run on Windows

Use the repository root, a JDK 17, Android SDK with platform 37.1, and platform tools. Set `JAVA_HOME` and `ANDROID_HOME` for your installation. Set up `local.properties` only if you need optional online providers; do not share keys or model weights.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
adb devices -l
adb -d install -r app\build\outputs\apk\debug\app-debug.apk
adb -d install -r app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -d shell am instrument -w -r -e class com.example.myassistant.skills.LocalIntentPhoneTest com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner
```

The build machine with its existing local offline SDK/Gradle cache can instead run:

```powershell
.\.gradle\run-android-build.ps1 -Tasks @('--offline', ':app:testDebugUnitTest', ':app:assembleDebug', ':app:assembleDebugAndroidTest', ':app:lintDebug')
```

On that machine, use `.\.gradle\android-sdk\platform-tools\adb.exe` if `adb` is not on PATH. If more than one device is attached, replace `-d` with `-s <serial>` for the intended handset. Keep apps and user data intact: if Android reports a signing mismatch, do not uninstall the existing app. Obtain a matching build first. A model-dependent test marked skipped is not a pass: verify the intended local Gemma and offline speech packs are installed.

For focused voice fixtures, with the test app and the existing synthetic PCM fixtures and local speech packs staged:

```powershell
adb -d shell am instrument -w -r -e class com.example.myassistant.voice.EnglishWakeSpeechPhoneTest -e testEnglishWakeSpeech true -e testEnglishCallSpeech true -e testEnglishCommandRoutes true -e testUnifiedSpeech true -e testWhisperRecovery true com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner
```

Do not enable the separate playback flag unless deliberately testing an isolated playback setup. Capture skips, device errors, and model mismatch separately from real passes.

## Safe phone checklist

- Unlock the intended test phone. Use a dedicated QA chat, select Offline for local checks, and restore the prior mode afterward.
- **Lens:** Open an image-only one-page PDF, then the two-page fixture. Choose Translate to English and turn off Second Brain indexing for test files. Confirm page 2 contributes its own code, not just a heading. With a synthetic PDF of five or more pages, confirm the partial notice, then use `Pages 5-8: Translate to English` for an eight-page file. Confirm the output starts at page 5; use a range that fits the file. The on-device scan runs page by page, at most four pages per pass. Native inference may exceed a requested soft timeout, and page ranges are for scanned PDFs, not text-layer PDFs.
- **Voice:** Tap the mic, say the math phrase, and check both the transcript and spoken result. While a harmless long response is playing, interrupt briefly and then try speaking a longer alternate calculation. Verify playback stops and the new request includes the first words. Repeat on speaker and, only if available, a known headset. Synthetic PCM tests do not prove the behavior of every mic, accent, or Bluetooth route.
- **Routing:** Run the recording-skill timer, reminder, and shopping-list checks above, then test a harmless typed calculation and an unrelated topic switch. For outbound actions, only test preview, cancel, or a fake sender; don't create a real call, message, purchase, or personal calendar entry.
- **Privacy and combined writes:** Run fake provider and fake scheduler regression tests. Never test with a real note, contact or online dispatch. Remove any synthetic phone files and restore settings after verification.

## Verification status

- Baseline: 567 unit tests passed; 23 of 27 selected handset integration cases passed. Two handset issues observed outside that suite were captured separately: live transcription and scanned-PDF behavior. Use the table as the source of truth per case rather than treating counts as coverage for all functions.
- Fix-block Lens check: 13/13 isolated JVM tests passed against the current Lens source and cached Android/LiteRT dependencies. These verify traversal, page-number/partial summaries, continuation, and model failure handling; they do not exercise native PDF rendering and model inference on the handset.
- **Reviewed build, 2026-12-10:** 613 unit tests in 80 suites passed on KND; zero failures, errors, or skips. Both debug APKs assembled. App APK SHA-256: AB4B5EEF3CEB1773913B5D43E7E5B6FBA0CE06AD093F4F948D188295B2C24072. Full Gradle build completed successfully in 20m 6s. Fresh lint: 0 errors, 7 warnings, 5 hints.
- **Reviewed candidate on I2220:** installed in place without clearing app data. The same 27 instrumented checks returned 25 passes, 2 failures, no skips: all 17 adapter/storage/undo tests passed; 5/6 voice tests passed with the proper name preserved but forced Whisper recovery still failing; 3/4 model tests passed (shopping read, timer correction, multilingual translation). The combined model case now passed reminder clarification but then exposed a previously masked synthetic note-dispatch failure. The real Lens UI read and labeled both pages in the original scanned test PDF. The user confirmed that live arithmetic worked, but separately reported “why do volcanoes burst” was transcribed as “why do all canos burst.” General recognition accuracy remains open. Real sends, calls, purchases and personal records remained out of scope.
- See [module-by-module architecture review](android-architecture-review.md) for residual risks and production-release gates. Review signoff authorized a local debug validation build, not a production release or Git push.


### Follow-up on two masked or remaining failures

The combined local-model test progressed past the repaired reminder path and then failed to dispatch a synthetic note. Note creation now matches the command prefix independently of the literal note body. The fallback uses the same original span without granting the model authority to fabricate a note or bypass the tool policy. The focused parser, fallback, and golden-tool tests passed 35/35 before the next full build.

A diagnostic compared the same two existing, synthetic 16 kHz audio fixtures on the I2220. It never launched Settings or a music app. On Whisper Tiny, the normal 1,000-frame feature tail produced unusable output for the short Settings clip on both raw and conditioned audio. Doubling the token cap did not fix it. A 100-frame tail correctly recognized both Settings and the independent play command; 3,000 frames recognized Settings but failed the play control. Base also recognized both at its usual 1,000-frame tail. This is evidence about **these fixtures**, not a general accuracy claim for accents, other languages, or open questions.

### Exact original 27 handset regressions
Run from PowerShell after installing both reviewed APKs with `adb -d install -r`; this preserves app data. Use one authorized I2220 and leave other devices disconnected. Each `am instrument` command prints its own JUnit summary; an ADB exit code alone is not a pass. No fixture requires making a call, sending a message, playing a saved playlist, or using a real shopping list.

```powershell
$env:ANDROID_USER_HOME = 'C:\Users\yarra\.android'
$runner = 'com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner'
$pkg = 'com.example.myassistant'
$safe = ('skills.CommandRoutingPhoneTest','skills.NavigationSkillTest','skills.WhatsAppLaunchTest','skills.UndoSkillTest','data.DaoTest','data.MigrationTest' | ForEach-Object { "$pkg.$_" }) -join ','
adb -d shell am instrument -w -r -e class $safe $runner
$voice = ('recognizes_a_calculator_command_offline','sherpa_segments_speech_for_offline_asr','microphone_service_captures_and_releases_pcm','whisper_recovers_same_recording_after_empty_decode','recognizes_a_synthetic_call_request_without_opening_the_dialer','routes_spoken_open_and_play_commands' | ForEach-Object { "$pkg.voice.EnglishWakeSpeechPhoneTest#$_" }) -join ','
adb -d shell am instrument -w -r -e testEnglishWakeSpeech true -e testUnifiedSpeech true -e testWhisperRecovery true -e testEnglishCallSpeech true -e testEnglishCommandRoutes true -e class $voice $runner
$intent = "$pkg.skills.LocalIntentPhoneTest,$pkg.llm.InterpreterLanguagePhoneTest#gemma_translates_travel_text"
adb -d shell am instrument -w -r -e class $intent $runner
```
## Final local candidate B (I2220, 2026-12-10)

Debug APK SHA-256: `44C139E30B5EE82A12BA3F097FED39CB92B659ADED265F4CCA9C0587B3B72E0F`. Installed app and matching instrumentation in place; no data wipe, no Git push. All 619 JVM tests across 80 suites passed, zero skipped. The three unchanged device selectors above ran 27 cases: **26 passed, one failed**, none skipped. All 17 safe transaction/adapter/database cases and all four model/intent cases passed. The original note now preserves "Buy batteries" on the phone, and the combined scenario completed its arithmetic and offline explanation checks. Five of six voice cases passed.

The remaining case is `whisper_recovers_same_recording_after_empty_decode`. In the grouped run, the exact Settings route was absent; the Tiny backend took 6.276 seconds. In a separate standalone run, Settings passed but the independent synthetic playback clip did not route to PLAY. No real app launch or media playback was performed by these checks. The production guard permits only one short-feature-tail retry on the same PCM after an unusable result, and does not retry confirmation, dictation, translation, unsuitable audio or slow turns. Synchronous native inference cannot itself be interrupted by the result deadline. Do not infer overall speech accuracy or a resolved Whisper fallback from the two-clip diagnostic. The spontaneous �volcanoes� misrecognition reported on candidate A was not retested on B and remains unresolved. The earlier live arithmetic and two-page Lens UI checks were on A, not repeated on B.

To reproduce only this remaining case with the seeded synthetic fixtures after installing candidate B:

```powershell
adb -d shell am instrument -w -r -e testWhisperRecovery true -e class 'com.example.myassistant.voice.EnglishWakeSpeechPhoneTest#whisper_recovers_same_recording_after_empty_decode' com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner
```

The temporary synthetic PDF and its dedicated empty handset folder were removed after verification.
Candidate B full Gradle run: BUILD SUCCESSFUL in 13m 53s. Fresh debug lint XML (12:00:47 local): 0 errors, 7 warnings, 5 hints. On the standalone playback control, Tiny returned a sanitizer-usable transcript in 0.90s that did not route to PLAY; raising the timeout alone would not correct that error.

### Whisper short-command deadline diagnostic (test only)

Use the already installed test candidate or a disposable matching install, and preserve the original `EnglishWakeSpeechPhoneTest#whisper_recovers_same_recording_after_empty_decode` baseline first. This diagnostic does not launch settings/media, schedule a timer, record the microphone, or log transcripts.

```powershell
$runner = 'com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner'
$base = 'com.example.myassistant.voice'
adb -d shell am instrument -w -r -e testWhisperRecovery true -e class "$base.EnglishWakeSpeechPhoneTest#whisper_recovers_same_recording_after_empty_decode" $runner
adb -d shell am instrument -w -r -e testWhisperFallbackTiming true -e class "$base.WhisperFallbackTimingPhoneTest" $runner
adb -d logcat -d -s 'WhisperTimingQA:I' '*:S'
```

The probe expects the exact existing synthetic `english-open-test.pcm` and `english-play-test.pcm`, plus the known `timer_five.pcm` synthetic control staged as `whisper-timing-timer.pcm` in the Debug app cache. Preserve the original fixture bytes and use only synthetic 16 kHz signed 16-bit little-endian mono audio; do not substitute new takes for an exact reproduction. Use optional `-e whisperFixture settings` (or `music` or `timer`) to repeat one case alone. Record grouped and isolated timings separately. The test logs the production fallback route, per-attempt setup/input/inference timing for a diagnostic wrapper around the same guard, and direct standard/short-tail outcomes for the corresponding audio. Compare the two guarded runs rather than assuming the traced wrapper has identical timing. A successful instrumentation exit means the probe ran, not that any route passed. Report the prior 40/44 ledger unchanged until independently verified.


### December 11 iQOO follow-up: two distinct failures, not a deadline-only bug

The original runner and unchanged Debug app reproduced the playback failure: the Settings assertions passed, but the independent play fixture returned no PLAY match. The subsequent instrumented grouped and isolated runs used the original fixture bytes, plus a separate timer control. Only the test runner was updated.

| Fixture | Current forced fallback | Direct evidence |
|---|---|---|
| Settings | Expected route in both runs (1.64–1.77 s). The first traced attempt was unusable; the 100-frame retry ran and recovered the expected route. | Default on raw and conditioned audio missed in both runs. Short tail recovered in both. The older grouped failure did not reproduce in this session. |
| Music | No PLAY match in either run (0.77–0.98 s). The first conditioned decode produced text that passed sanitization, so the shorter retry was never attempted even though there was remaining time. | Default with conditioning missed both times; default on raw input and the 100-frame short-tail path matched both times. Default raw was 0.78 s isolated but took 20.82 s in the grouped diagnostic, so it cannot be assumed to be a cheap unconditional retry. |
| Timer control | Expected timer route in the grouped run (0.84 s). | Default on raw/conditioned input matched; the short-tail path did not. |

Conclusion: for the music fixture, the verified mechanism is that a conditioned misrecognition passes the text-quality guard; retry timeout is not the direct cause of that miss. For Settings, the short-tail retry helps when admitted; the earlier grouped failure is still not explained by these runs. Do not use the expected fixture intent as a production heuristic, increase deadlines globally, or make the short-tail path unconditional. A candidate correction must preserve the timer and spontaneous questions, avoid arbitrary action selection on conflicting transcripts, and pass the original and held-out fixtures. This is a diagnosis, not a production-code fix. No command was executed, no live audio captured, and both temporary synthetic files were removed.

