# Jarvis Preview phone regression and IR review

18 December 2026 · baseline 2DC92286 · iQOO I2220 · Android 16

## Scope and method

The project has one Gradle module, `:app`. The review covered the 253 original production Kotlin files by static inventory, targeted manual reading of the paths below, and package-level tests. Pass one followed inputs, persistence and output. Pass two looked for failures, ambiguity, lifecycle changes and regressions. This is a risk-based review. It does not certify every line, device or provider.

| Area | Pass one | Pass two |
|---|---|---|
| Application wiring | Checked skill registration and policy lookup | Traced resumed activity ownership, clipboard focus and activity replacement |
| core | Followed direct rules and fallback routing | Checked cancellation, permission handling and greeting paths |
| data | Checked list insertion and removal by text | Inspected generated Room transaction and chat retention when storage is full |
| ir | Compared raw and parsed captures with Flipper fields | Checked timing limits after padding, duplicate saves, carrier fitting and macro targets |
| llm | Followed private versus external model selection and load failures | Checked reference digest, cancellation, load fallback and memory-sensitive paths |
| nlu | Reviewed list and date parsing boundaries | Checked punctuation, identifiers, custom task text and duration range conversion |
| service | Traced reboot, digest, reminder and headset entry points | Checked timeout cleanup, missing permission and independent alarm failures |
| skills | Traced offline help, clipboard, list and IR routes | Checked denied reads, disabled tools, individual item removal and ambiguous macros |
| ui | Followed Assistant, Memory, Tools, Engine and IR import | Checked nested Back, width pressure, saved-state size and button indices |
| voice | Followed headset, wake audio and recognizer selection | Checked file bounds, cancellation, permission failure and log fields |
| web | Reviewed provider reads and existing bounded page paths | Checked decoded size limits, response closing and oversize failure behavior |

## Findings and fixes

Paths below are relative to `app/src/main/java/com/example/myassistant/`.

| Severity / case | File and function | Cause and correction |
|---|---|---|
| Major J008 | ui/AssistantScreen.kt, AssistantScreen | Only details handled Back. Top-level Memory and Tools now return home. Details still return to Tools. |
| Major J164 | skills/GreetingSkill.kt, match/run and AppContainer.kt | Help had no direct route. Exact help questions return enabled local examples without loading Gemma. |
| Critical J106 | skills/ListsSkill.kt, run and nlu/ListParser.kt, additions | One combined row prevented individual removal. Split shopping additions and insert in one Room transaction. Existing rows are untouched. Quote an entire product name containing “and” to keep it together. |
| Major J133 | ui/MainActivity.kt, onResume/onPause and AppContainer.kt, clipboardFocused | A cached focus event could be stale. Query the resumed window on the main thread and distinguish denied, empty and indirect requests. The reported cause still needs confirmation on the handset. |
| Minor J084 | ui/AssistantModelTab.kt, ModelTabContent | Long status text crowded out the IR label. Frequencies now wrap below a short status. |
| Major | ir/IrRemoteStore.kt, importFlipperIr | Identical sanitized names could overwrite an earlier import. Allocate a unique ID under the write lock. |
| Major | ir/FlipperIrFormat.kt, parseBlock/parseFlipperHex and ir/IrTransmitter.kt, prepareForHal | Invalid numbers could be substituted or truncated. Reject bad fields and reserve space under Android's strict two-second ceiling. |
| Major | ui/IrRemoteScreen.kt, FlipperImportTab | Large imports could enter saved state and were parsed on each edit on the main thread. Keep the draft in memory only and debounce background parsing. Reopen an unsaved file after activity recreation. |
| Major | web/ProviderResponse.kt, providerText | Five search, weather and grounded-response readers could allocate an entire response. Limit each to 1 MiB of decoded data and reject oversized results before parsing. |
| Major | skills/IrSkill.kt, executeMacro and ui/IrRemoteController.kt, runIrMacro | Touch and voice used different resolvers. Partial matches or stripped signs could select the wrong device or button. Both paths now require a unique macro target and preserve direction. Skipped steps do not count as sends. |
| Major | ui/IrRemoteController.kt, updateStorage | An I/O failure during a macro or remote write could escape the UI coroutine. Report missing access or storage instead. |
| Major | service/BootReceiver.kt, restoreReminderAlarms | A single rejected alarm could terminate the rest of the restore loop. Count failed schedules, continue with later reminders and propagate cancellation. |
| Major | llm/ModelInfo.kt, ModelCatalog and llm/ModelManager.kt, integrity | The catalog lacked the published E2B digest, so a nonempty file could pass verification. Compare against the pinned revision on demand, on an I/O thread, and stop reading when cancelled. A mismatch does not block a deliberate alternate revision. |
| Minor | ui/FlipperButtonPreview.kt, FlipperButtonPreview | Rapid taps between recompositions could advance beyond the available buttons. Recheck the bounds inside each callback. |

## What was verified

- SA-11 assembled the Preview APK and passed 40 focused JVM tests. Before the update, both top-level exits and the missing IR label were observed on the handset. J106, J133 and J164 originated in the supplied report.
- SA-12 assembled Preview and passed 976 JVM tests in 128 suites. There were zero failures, errors or skips. Debug lint reported 0 errors, 7 warnings and 5 hints before the follow-up changes. The nested IR list builder does add steps. The lint warning is inconsistent with the source and the macro round-trip test.
- Suite counts were core 62, data 48, IR 22, model 99, parsing 162, services 4, skills 344, UI 54, voice 106 and web 75. Focused reruns overlap the full suite.
- No new permissions, Android dependencies, background capture or app network endpoints were added.
- SA-13 built both APKs and ran 184 affected tests across IR, model, UI and services. 183 passed. The old ModelCatalogTest expected the E2B digest to be null. Updated that assertion to the exact published value and kept the missing-reference case for Gemma 3. All four ModelCatalogTest cases passed on the targeted rerun. No outstanding JVM failure. No second full lint or full-suite rerun after these follow-ups.
- The original and both final APKs have the same signing certificate (SHA-256 prefix A789BA23). The updated phone build is still pending installation. A matching certificate permits an in-place update but does not prove installation.

| Artifact | SHA-256 |
|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | `aa031567e48ac5d38ac1c7b7b78ee56b41c8c08bd571f68578dd5ceedd7c0fdf` |
| `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` | `feffaf6b395c7b15d95751ab1af1a45a0241cac81b210ad58997ea3d9dd1872c` |

Build configuration used the local Gradle 9.6.0 distribution with JDK 17, offline cache, `-PprivateEnglish=true` and `ANDROID_USER_HOME=.gradle/android-user` for the existing Preview signing identity. The debug package is `com.example.myassistant.englishqa`.

## Manual acceptance on the updated phone

Use test data only. The previous launch and Back reproduction are baseline observations. Run these again after updating Preview.

1. J008. Assistant → Memory → Back and Assistant → Tools → Back must show the composer. Tools → Engine → Back must show Tools. Check Settings and keyboard dismissal separately.
2. J164. With the model released and airplane mode on, ask “What can you do?” Disable a tool and confirm its example disappears. A longer unrelated question must not trigger help.
3. J106. Start with an empty test list. Add milk and rice together. Remove milk, read the list, then remove rice. Confirm a quoted compound product and a work task stay in one row.
4. J133. With an empty test clipboard, ask to summarize it. Repeat after pausing and resuming with synthetic text. Confirm direct use works while focused and background requests do not read content.
5. J084. In Engine → Device, check IR emitter and frequencies with large text and TalkBack.
6. IR Lab. Learn two harmless buttons on a remote you own with a Flipper Zero. Transfer the .ir file, select each button, inspect frequency and waveform, and explicitly test one. Verify the appliance response. Import twice under one name, reopen both, export and reimport. Check unsupported and malformed buttons, absent hardware, and simultaneous macro and sweep attempts.
7. Gemma. Compare the selected private copy against the reference digest before a CPU load. Then check GPU, fallback, switching, release and thermal behavior. File integrity alone cannot prove runtime compatibility.
8. Create two test reminders, reboot and confirm each fires once. Check the inexact fallback with exact-alarm access disabled. Delete only the test reminders.

The Android test `QuickActionsUiPhoneTest.topLevelBackReturnsHomeAndDeviceListsEmitter` checks navigation and the label on an unlocked device. It never clicks a remote button. It does not replace TalkBack, actual appliance tests or the manual checklist.

## Research

- [Android ConsumerIrManager](https://developer.android.com/reference/android/hardware/ConsumerIrManager) exposes emitter detection, carrier ranges and transmission. The standard API does not expose remote capture.
- [Flipper Zero learning](https://docs.flipper.net/zero/infrared/read) and [Flipper file format](https://developer.flipper.net/flipperzero/doxygen/infrared_file_format.html) describe external capture and portable raw or decoded buttons. A capture may contain at most 1,024 timings per raw button. The preview estimates Android output. Actual carrier fallback and appliance response depend on hardware.
- [Flipper IRDB](https://github.com/Lucaslhm/Flipper-IRDB) and the repository's bundled profiles informed name matching. Bundled files include Vol_dn, Vol_up, Ch_next and Ch_prev. No additional database or third-party application code was bundled.
- [OkHttp Response source](https://github.com/square/okhttp/blob/master/okhttp/src/commonJvmAndroid/kotlin/okhttp3/Response.kt) documents bounded response peeking.
- [Gemma E2B release](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm) is the reference from the November iQOO run. A different checksum may indicate a different revision or a damaged copy.
