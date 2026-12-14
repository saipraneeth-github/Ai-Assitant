# Android production verification

## 2026-12-13 integration check

- The installed Jarvis Preview matched the latest isolated debug APK by SHA-256. Android's signing tool verified its v2 signature. The existing standard release APK was unsigned and predated the voice changes. It was not installed.
- A disposable installation showed the microphone rationale and the recovery card. Permission changed from denied to granted during the interaction. A retry captured approximately nine seconds and ended with no match. The grant source was not established. This does not verify the denial path or recognition accuracy. The disposable package was removed.
- The repository scan included 481 tracked and non-ignored untracked paths. It raised two review items before public distribution. Confirm redistribution rights for the weather-question audio fixture and choose a repository license. Passing the limited pattern scan does not certify the entire history or a packaged APK.
- Only main was visible. New worktrees based on its current commit omit local edits and untracked files. Compare against the dated private source snapshot before taking any agent changes. Keep personal files, model weights, signing keys, APKs and local credentials outside agent handoffs.

## Earlier verification

Scope: release readiness for MyAssistant/Jarvis, starting from local work based on `4f322ef`. No publishing, real communications, production keys, personal data reset, or hardware actions are part of this test.

## Defects under verification

| Area | Reproduction and cause | Expected regression check |
|---|---|---|
| Historical price follow-up | Ask “how much was it yesterday compared to today?”, “So, what was the price difference?”, or “I was just telling you to check 9 December price.” All fell through to local Gemma because the general policy did not recognize the lookup/follow-up and treated the pronoun as local. | Test exact wording, a distinct paraphrase, explicit prior submitted public subject, missing subject, two dates with fake quotes, new chat, off mode, approval denial, and settings revoked before dispatch. |
| Contacts | Ask “can you find any contacts name of mc”. The singular/unanchored matcher missed the intended form and matched a negative control. | Exercise the user's wording, a standard form, missing name, denied permissions, negation, and ambiguous/no matches using fake contacts; never dial or send. |
| Settings and origin | Auto/Off UI collapsed two stored modes into Auto. Home labeled lookup policy “Online” and on-device output “Offline”. A settings I/O failure could be treated as a new install. | Verify four distinct selections and persistence, status labels and privacy defaults; use a synthetic I/O failure and test network eligibility separately. |
| Weather | A response containing only today's data could label it Tomorrow. Briefing did not independently enforce the Weather tool setting; policy could change during retrieval. | Test no tomorrow forecast and a valid future day, briefing denied, revocation before approval and during geocoding. |
| Release credentials and article extraction | Build-time developer credentials were available to Release. The experimental WebView checked DNS separately from connecting and uses process-wide storage/cookie operations. | Probe fake keys across variants, inspect generated release metadata without printing secrets. Static public article reading remains in Release; JavaScript rendering is excluded from Release pending proper isolation. |
| Private data writes | Keystore failures could lead to plaintext writes; a corrupt routine file could be replaced silently. | Exercise key unavailability, malformed or authenticated corrupt fixture, legacy read/next-write migration, and unchanged files after failure. |

## Coverage matrix

Mark the level exercised: source review, JVM fixture, Android instrumentation, live physical check, or signed release artifact. An entry is not a pass just because its screen opened.

| Area | Required checks |
|---|---|
| Assistant & chat | Header modes and origin badges; command composer, typed submit/stop, new conversations and scoped context, history search/reopen, explicit voice edit/send, cancellation while awaiting action, permissions and undo. |
| Voice, wake and translate | Legacy and on-device preview, Command/Dictation, mic denial, real microphone/fixtures/locale packs separately, stop and reacquire, playback/TTS rate and language, Live Voice, wake foreground/notification/locked screen, Android role/widget/tile, wired/Bluetooth/headset/car, repeat run and idle battery, interpreter direction/scripts and missing pack. |
| General settings | Assistant/user name, city/saved places, music app, all web modes, digest/scheduling, light/dark and large text, settings persistence, permissions return from OS Settings. Use a scratch install for persistent-setting sweeps. |
| Voice & AI and privacy settings | Idle unload values (5/10/30/Never), RAM override, continuous voice, TTS controls, each tool policy, audio/contacts/call/SMS/notification/Bluetooth/exact-alarm/digital-assistant access, no unrequested sends or permission changes. |
| Memory, notes, reminders & lists | Four segments; scratch facts/chats, notes/list read and mutations/undo, reminder parse/relaunch/reboot/reply/snooze/denied notifications, deterministic shortcuts/routines/digest; no clear-all against owner data. |
| On-device model & Engine | Models/Speech/Device, debug-only Tests, installed/corrupt/missing model and storage, warm/unload/restart and time to first token; model and ASR pack labels independent, warm GPU instability tracked separately. |
| Private Lens & share | Camera and permissions, image, supplied text, PDF multipage and empty/corrupt/large inputs, OCR/coverage, cancellation and model lease, local save and clipboard behavior, approval for exact URL only, static article and unsupported JS-only site. |
| IR Lab | Remote/Sweep/Import/Saved, no emitter, validated file import/export, macros, exact signal, stop, camera denial/foreground exit & auto-stop, physical appliance verification only with approved test hardware. |
| Platform actions | Timers, alarms, calendar drafts, contacts/call/SMS/WhatsApp, navigation/Maps delay, notifications, flashlight/volume, media, commute/parked/DND. Use fake or intercepted sinks for external communications. Physical receiver/device modes remain separate. |
| Providers | Synthetic weather and search responses; offline/no-permission, timeouts/malformed/rate-limited, explicit public query approval, stale approval/out-of-scope text, search provider fallback and browser handoff. No production developer credentials in the artifact. |
| Release artifact | Debug regression APK and Release APK/AAB are separate. Record revision, version, hashes, build/test status, certificate if present; clean install and supported upgrade on a scratch app profile with the actual release signer. If using Google Play, verify delivered device splits from a test track. Never uninstall the owner's build to resolve a signer mismatch. |

## Build and handoff

Use the local SDK/JDK cache if available or the Gradle wrapper with a configured Android SDK. Build and lint Debug and Release separately if needed for memory. Phone instrumentation targets the matching Debug APK and synthetic test APK. Never claim that passing Debug tests verifies Release signing or distribution. Production signing, channel, any unverified physical peripherals, live providers, and installation identity must be resolved separately.

Initial status: candidate source changes and fixture verification in progress; no production authorization.

## Observed on the December 10 iQOO 12 Debug candidate

- Android 16 / API 36, ARM64. In-place update succeeded without uninstall or data clear.
- App `EAEE56724A55F9872FC26DB8216E491BBD448B4ECD07307B08B0673CD74AD8BA`; test APK `40CC64DCEE7572C0778E1AC1783B26436C1AB9F9150538655947C7E0E9E042D2`. Both Debug APKs used the same verified signer.
- Runtime/instrumentation artifact source fingerprint: `80B897B83B965C6C7FBD0F801E91572EBC963D7A86CD3C2F21610FF1399D9ECE`. The subsequent host-only expected-invalid-setting assertion updated the test source fingerprint to `A239E3F6EF6373806253001019041791B89EBF7BD990B8EB7D110B653CEE1FDB`; no runtime or Android instrumentation files changed in that edit. Git base `4f322ef6150cef71da0c3b187dfe1a90f15d67d6`; neither fingerprint is a Git commit.
- Debug JVM: **659/659 across 86 suites**, no skipped tests or failures on rerun. The earlier failing legacy test expected an invalid stored web-mode value to re-enable Auto; the new contract explicitly expects Off.
- Android, no UI required: 20/20 for app routing (including the original price and contacts fixtures), fake call/WhatsApp/navigation handoffs, undo, database and migration; 8/8 preview and passive system speech checks; 5/6 English voice fixtures; 2/2 Telugu/Odia fixture assertions; 4/4 local model/intent/interpreter; 1/1 real mic capture/release with no retained or sent audio. The single legacy failure reproduces the known forced-Whisper-Tiny “Open Settings” miss. Legacy remains selected. Android reported en-US installed, en-IN/en-GB available but not installed; separate local Indic packs passed their fixture assertions.
- Foreground UI initial run: 0/3 test methods passed in full. Two tests could not find the exact accessibility labels they expected. The transcript fixture confirmed draft preservation on a normal cancel and corrected submit, no early dispatch, and protection against a stale approval. The final assertion could not find the editable draft while a separate confirmation remained pending. These are not proof that the controls or draft are missing. A direct check was interrupted by loss of the app’s active window.
- Fake provider keys: real AGP variant probe put all four artificial values in Debug and none in Release. The actual generated Release BuildConfig held four empty values. Explicitly excluded providers are shown as not configured; keyless public lookup and static article reading remain. JS-only in-app article extraction is not release-enabled.

### Release decisions still open

No production signer or distribution channel established; clean install and supported upgrade of the final signed build remain open. If Google Play is chosen, verify the Play-delivered device build; the current manifest includes direct carrier SMS and no Play approval has been established. See [Google Play's SMS permissions policy](https://support.google.com/googleplay/android-developer/answer/10208820) and [Android signing guidance](https://developer.android.com/studio/publish/app-signing).

The price test used a trusted fake source: exact consent and routing passed, but current/historical quote accuracy and pricing-provider date handling do not follow from that fixture. Some model-driven actions use a separate authorization layer. Contact and notification response content can persist in local chat when saving is enabled; do not claim that a revoked permission erases past copies. Retention, live accent/turn accuracy, physical Bluetooth/car/IR equipment, reboot/scheduling behavior, soak testing and other Android versions are not covered by the successful checks above.

### Direct handset recheck after the foreground fixture failures

- Opened the updated app and confirmed Home says **Web auto** rather than **Online**. Direct screen inspection showed all four lookup choices and the General, Voice & AI, and Privacy sections. Selected Off, Search providers only, Ask first, and Auto in the real Settings screen; each selected indicator changed to the expected row. Restored the original Auto choice. No web search was submitted.
- Opened the real Memory, Engine, and IR Lab pages. Confirmed the four Memory sections, the four Debug Engine sections, and the four IR Lab sections. This checks reachability and labels, not successful execution of every action on those screens or TalkBack behavior.
- Opened Android's Share target with a synthetic plain-text paragraph. The local response retained the opening time, borrow limit, and seed-exchange time. Closed the preview without saving. No assertion here covers camera, an arbitrary PDF, website content, or hardware accessories.
- The automated ledger remains **40 passed / 44 attempted**. Two foreground selector failures were followed by the direct checks above; the final transcript-draft state with a separate pending approval and the forced-Tiny recognition failure remain unresolved. Successfully capturing and releasing a real phone microphone is not equivalent to validating spontaneous dictation accuracy.

### December 11 unsigned Release artifact verification

- Resumed on Windows. The 373 previously fingerprinted build and test source files matched. Gradle completed the Release APK and bundle build, fatal-error lint and the separate Release JVM test task. Release host reports: **660/660 tests across 87 suites**, with no failures, errors or skips. This does not change the December 10 handset result of 40/44.
- AAB: `app/build/outputs/bundle/release/app-release.aab`, 103,025,164 bytes, SHA-256 `B04B5EDF35A739A413929FFC649ECA16B368DCBE037BD5A3889ACFE0D3937272`. Embedded identity: `com.example.myassistant`, version 0.1.0 (1), API 31 minimum, API 37 target. No signer or signature block. Confirm the permanent ID before a first public release; a changed ID cannot update the existing app in place.
- Unsigned APK: SHA-256 `5C61AEE3D3786760EA88D6F429A0913F05084A7E55B92F155CF900AFBD6D1AA9` with verified 16 KiB ZIP alignment. The bundle's configuration independently reports `PAGE_ALIGNMENT_16K`; every LOAD segment in its six ARM64 libraries is 16 KiB-aligned and satisfies the segment offset/address congruence. A real 16 KiB install and runtime test remain open.
- The bundled manifest explicitly disables cloud backup and links rules that exclude the entire app-private file domain from both cloud backup and standard Android-to-Android transfer. This covers current and legacy in-place file paths for chat history, memory, routines, and Private Lens documents, including their temporary files. It does not establish nonstandard OEM migration behavior or new-phone continuity. These tests did not perform any backup or restore.
- The AAB declares `android.permission.SEND_SMS`; no other SMS/Call Log permission was found in the manifest audit. It contains **35,382,796 uncompressed DEX bytes** across three entries and Release code minification is disabled. If Google Play is chosen, check SMS eligibility and Google Play's [February 15, 2027 DEX optimization requirements](https://support.google.com/googleplay/android-developer/answer/18852573). The store's App Bundle Explorer is authoritative for optimization scores; no upload or policy pass is claimed.
- On a disposable API 37 device, test the already-supported locked/screen-off assist path separately from the foreground mic pass. Verify foreground and background speech output where intended and check `AudioHardening` only if output disappears. For the model and Lens, use a compatible low-RAM device to measure anonymous RSS plus swap through load, inference, scanning and return from background. The iQOO token rate does not establish memory use or Play Vitals compliance.


- Full lint completed successfully on December 11: Debug **0 errors, 7 warnings, 5 hints**; Release **0 errors, 6 warnings, 5 hints**. Reports: `app/build/reports/lint-results-{debug,release}.html`. The IR macro builder warning points to a lambda that does add parsed valid steps; the multi-step persistence fixture passed, but this is not a physical IR result.
- To reproduce the host checks with the project-local SDK and Gradle cache, use the project helper `.gradle/run-android-build.ps1` (if present) or a configured Android SDK/JDK and `gradlew.bat :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease`. Build unsigned Release with `gradlew.bat :app:assembleRelease :app:bundleRelease`. On a constrained Windows host, run variants serially with one worker and route temporary files to a drive with space. For instrumented verification, use the matching Debug and test APKs on a disposable profile/device rather than uninstalling an owner's app; repeat exact voice/settings fixtures with fake transaction sinks and document hardware-only coverage.

**Release recommendation: No-go.** Host checks passed, but the confirmed Whisper Tiny miss, unresolved transcript accessibility verification, unverified physical flows, and absence of a signed clean-install/upgrade test still prevent production sign-off.

