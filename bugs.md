# MyAssistant exploratory QA report

## Test environment

- Device: iQOO 12, model I2220 (Android version not verified during this run).
- Build: debug APK, version/build number not recovered from the device.
- Network: Android reported `Active default network: none` during offline recognition and translation checks.
- Scope: physical-device checks and instrumented tests were run during this session. ADB later stopped starting because its home directory could not be created. Earlier device results below are retained; scenarios that could not be executed are marked accordingly.

## Scenario summary

| ID | Scenario and observed steps | Expected result | Actual result | Status |
|---|---|---|---|---|
| S01 | Install debug APK on connected iQOO 12 | Installation succeeds | ADB streamed install succeeded | PASS |
| S02 | Open Interpreter from the main screen | Interpreter opens | UI automation found Interpreter entry; screen opened | PASS |
| S03 | Start Telugu microphone with Telugu pack installed | Listening begins | Speak Telugu control entered Listening | PASS |
| S04 | Transcribe short Telugu FLEURS validation utterance locally | Telugu text is returned | Model returned text matching 8 distinct reference words; some spelling/content differences | PARTIAL |
| S05 | Run Telugu model test on handset without network | Recognition completes offline | Instrumented test passed with active default network reported as none | PASS |
| S06 | Install Odia recognition pack into app private storage | Pack is staged and verified | Installer verified hashes and staged model, vocabulary and frontend | PASS |
| S07 | Start Odia microphone without network | Odia listening begins | Speak Odia control entered Listening while active default network was none | PASS |
| S08 | Transcribe Odia Common Voice test utterance locally | Odia words are returned | Output matched 3 reference words; missed or altered other words | PARTIAL |
| S09 | Run Odia and Telugu transcription instrumentation | Both local model checks pass | Telugu passed; Odia passed its broad reference-word assertion | PASS |
| S10 | Translate English to Odia through installed Gemma | Odia translation is shown | Directional translation assertions passed on handset | PASS |
| S11 | Translate Odia to English through installed Gemma | English translation is shown | Directional translation assertions passed on handset | PASS |
| S12 | Synthesize Odia speech through standalone voice pack | Playback completes | Odia playback instrumentation passed | PASS |
| S13 | Test Android's built-in Telugu offline language support | Telugu model is offered or available | Handset's earlier recognition support probe reported Telugu was not offered | FAIL |
| S14 | Test Android built-in Odia offline language support | Odia model is offered or available | Earlier handset probe reported Odia was not offered | FAIL |
| S15 | Test Bengali translation in the combined translation suite | Bengali text is returned | Bengali script assertion failed in a combined run after the Odia/English checks; a separate translation-only run had passed | PARTIAL |
| S16 | Run all JVM unit tests | All tests pass | 446 tests ran; 9 failed, 437 passed | FAIL |
| S17 | Run Android lint | No lint errors | 0 errors, 4 warnings, 2 hints | PASS |
| S18 | Build debug app and instrumentation APKs | Both APKs build | Both assembleDebug and assembleDebugAndroidTest succeeded | PASS |
| S19 | Check whether phone has active network during offline model test | No network is active | `Active default network: none` observed | PASS |
| S20 | Open Interpreter with Odia and English selected | Both language controls are visible | UI automation verified Speak Odia and Speak English controls | PASS |
| S21 | Test an actual spoken Odia-to-English conversation | Spoken phrase is captured, translated and played | Not executed because no participant speech was supplied during automated testing | NOT RUN |
| S22 | Test rapid repeated microphone taps and cancellation during capture | No crash or stuck microphone | Not executed | NOT RUN |
| S23 | Test rotation, app background/resume and notification interruption | State and audio recover cleanly | Not executed | NOT RUN |
| S24 | Test Wi-Fi/mobile switching and airplane-mode toggle | Offline and online state changes remain clear | Offline state observed; toggling airplane mode and mobile network was not tested | NOT RUN |
| S25 | Test low battery behavior | App stays responsive or reports limits | Not executed | NOT RUN |
| S26 | Test empty, very long, emoji and special-character typed input | Friendly validation, no crash or layout break | Not executed | NOT RUN |
| S27 | Test missing microphone permission | Friendly permission message, no crash | Code path exists; denied-permission behavior not exercised on handset | NOT RUN |
| S28 | Test incoming call or system interruption | Listening/playback stops or resumes safely | Not executed | NOT RUN |
| S29 | Test force-stop/relaunch with installed speech packs | App relaunches and packs remain usable | Pack hashes verified after install; force-stop/relaunch transcription not exercised | NOT RUN |
| S30 | Test initial screen loading and repeated navigation | Screens remain responsive and stable | Only launch into Interpreter was checked; broad navigation stress not executed | PARTIAL |

## Bugs

### BUG-001 — Nine JVM tests fail

- **Severity:** Major
- **Preconditions:** Run `:app:testDebugUnitTest` against the current working tree.
- **Steps to reproduce:** Run the complete local JVM unit-test suite.
- **Expected behavior:** All unit tests pass.
- **Actual behavior:** 446 tests ran and 9 failed. Three failures are in `OfflineAnswerTest` and six in `SpeechSessionTest`. The same failures were present in the prior verification notes, so they are treated as pre-existing in this report.
- **Evidence:** `app/build/reports/tests/testDebugUnitTest/index.html` and XML under `app/build/test-results/testDebugUnitTest/`.
- **Notes:** Reproduced during this session. iQOO 12 test environment. Failure details are in the Gradle test report.

### BUG-002 — Odia speech recognition misses words in a short reference recording

- **Severity:** Major
- **Preconditions:** Install the Odia recognition pack and use the tested IndicConformer model.
- **Steps to reproduce:** Transcribe Common Voice `Indic_ASR_Eval` commonvoice test row 400, approximately 2.78 seconds long.
- **Expected behavior:** Transcript closely matches the Odia reference sentence.
- **Actual behavior:** Model output was `ବୋହୁ ବି ଗାଳ ଆରମ୍ଭ କଲା`; reference was `ବୋହୂ ବି ଗାଳି ଆରମ୍ଭ କଲା`. Three distinct reference words matched. The test passed only after asserting a subset of the reference.
- **Evidence:** Device instrumentation test `odia_recognition_when_requested`; reference and audio are from public benchmark row 400. Temporary device recording was removed after the run.
- **Notes:** Observed on iQOO 12 in offline mode. One sample only, so frequency is unknown. Recognition quality needs broader evaluation.

### BUG-003 — Bengali translation assertion varies between runs

- **Severity:** Major
- **Preconditions:** Installed Gemma model and run the multi-language translation instrumentation on iQOO 12.
- **Steps to reproduce:** Run `gemma_translates_travel_text`, which checks English↔Odia followed by English→Bengali.
- **Expected behavior:** Bengali translation contains Bengali-script characters.
- **Actual behavior:** In the combined run, Bengali script assertion failed after the Odia and English translation checks. A separate translation-only run passed earlier.
- **Evidence:** Instrumentation output from the combined run reported `Expected Bengali script` at `InterpreterLanguagePhoneTest.kt:60`.
- **Notes:** Intermittent or run-order dependent in the observed checks. Exact model output was not logged to avoid storing transcript content.

## Overall stability and priorities

The app installed and opened on the iQOO 12. Offline Odia and Telugu recognition models ran on-device, offline translation worked in both Odia/English directions, and Odia playback completed. Android's bundled speech service does not offer Telugu or Odia packs on this handset, so offline recognition depends on the separately installed app-private models. Recognition quality varied on the sampled recordings. The full JVM suite still has nine failures, and the Bengali translation assertion was inconsistent. The app's UI entry into Odia listening was confirmed, but an actual two-person spoken exchange has not been completed during this QA run.

Priority follow-up: fix the nine JVM failures, evaluate IndicConformer against a larger Odia/Telugu sample, investigate Bengali translation consistency, and complete live two-person and interruption testing. Rotation, rapid taps, permissions denial, low battery, network toggles, and unusual typed input remain untested.

## Evidence and execution limits

- Instrumented test APK: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`.
- Main debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Lint report: `app/build/reports/lint-results-debug.txt`.
- JVM report: `app/build/reports/tests/testDebugUnitTest/index.html`.
- No failure screenshots were captured. UI state was inspected through Android UI hierarchy dumps. Temporary test utterances were removed from the app cache after use.
- ADB stopped launching near the end because it could not create its `.android` home directory. No iOS device was connected or available. Hardware/version metadata beyond the iQOO 12 model could not be confirmed in the final test session.
