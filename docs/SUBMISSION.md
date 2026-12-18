# Submission review - 16 December 2026

Read after each task and on resuming. Record evidence before advancing. Prioritize correctness and stability.

[SA-21](SA-21.md) records live owner speech, backend switching, translation interruption and web follow-up checks. Installed 838F5CFF passed 62 device checks. Live award extraction remains conservative.

SA-20 verified A005D47A on I2220 after a currency correction. [Verification details](SA-20.md). Weight training, human speech and background translation reliability remain open.

SA-19 installed 5EF26AD7. [Verification](SA-19.md) includes local Whisper decoding and a two-turn lookup. Actual owner voice, match accuracy and background latency remain open.

SA-18 installed C493FEE7. [Search evidence](SA-18.md) covers the transcript-to-web path and supersedes the prior ordinal speech expectation. Audible output and independent match verification remain open.

SA-17 installed Preview A1189986 on I2220. [Evidence](SA-17.md) covers live routing, speech text and multi-part translation. Audio and semantic sign-off remain open.

SA-16 checked Talk and Translator on 72C113CA. Power and simulated short headset taps worked. Dedicated hands-free and long headset presses remain open. See [device evidence](SA-15-PHONE.md).

SA-15 installed Preview 72C113CA on I2220 and verified both package hashes. See [phone evidence](SA-15-PHONE.md) and the 72C113CA tab in [Phone tests](outputs/sa08-release/Jarvis-Phone-Tests.xlsx). Release is on hold. Do not promote the 83 distinct Android test passes to full manual case results.

Desktop evidence for SA-15 includes 986/987 initial unit passes, the corrected fan setup assertion and a successful 18/18 IR rerun. Lint reported zero errors, six warnings and five hints.

SA-14 release hold. Read [architecture findings](SA-14-ARCHITECTURE.md) before phone acceptance. [Phone tests](outputs/sa08-release/Jarvis-Phone-Tests.xlsx) now separate 2DC92286 historical results from the 223 AA031567 checks. Original Cases and Readings values were compared after export. No new Android build or live result in this review.

SA-11 to SA-13 desktop results and file hashes are in [SA-12-REVIEW.md](SA-12-REVIEW.md). The original 976-test run passed and all affected checks passed after a catalog test correction. Both signed APKs are ready. Installation, physical IR, microphone, accessibility and real model verification remain open.

SA-11 baseline (18 December). On I2220, Preview 2DC92286 exited on Back from both top-level tabs. The Device accessibility tree showed the frequency string without its row label. The supplied pass list contains 31 IDs including partial paths, while its heading says 26. Keep per-case results separate pending reconciliation. A model load failure alone does not establish an incompatible bundle.

DEV-01 (18 December) added project-local completion checks. Both skill files match revision e5148a18. The MIT license matches after line-ending normalization. Phone acceptance remains separate.

- [~] 1. Review latest code end to end. Record path, line/function, severity (critical/major/minor), symptom, cause, fix and two regression checks for every finding.
- [~] 2. Inventory every pending plan, roadmap and TODO entry. Implement in order, map changes to IDs and give Done/Not Done with reasons including owner gates.
- [~] 3. Evaluate Jarvis animation quality, smoothness, responsiveness, accessibility and state handling. Improve transitions, theme and indicators. Verify idle, listening, processing, speaking and error on phone and desktop-sized windows.
- [x] 4. Maintain rolling recent turns and topic, resolve follow-ups and drop unrelated history on shifts. Test both cases.
- [x] 5. Research skills.sh. Rank tools by impact, explain function, load/model/training effects, effort and adoption. Apply feasible top choices to Preview and regression check.
- [x] 6. Research comparable offline assistants on GitHub and blogs. List key features and fit per project. Implement relevant features safely and verify each.
- [~] 7. Run full suite and build, fix failures. Walk voice, chat, memory, UI states and errors manually. Second regression pass including console and exceptions. Report under seven headings with runnable diffs, results, limitations and unverified checks.

## Evidence

- Read [the review](SUBMISSION-REPORT.md) for path-level findings, root causes, changes, research and phone scenarios. Check [the inventory](SUBMISSION-CHECKLIST.md) before closing roadmap cards. Tilde means partial or awaiting verification.
- Pass 1 followed voice failure, local-answer history and logging. The focused run found a reset test failure against an earlier compiled class. The full batch passed that case and all 948 others. Lint completed with zero errors, ten warnings and five hints.
- Pass 2 checked approval routing, restored sessions, lock transitions, layout, animation and briefing policies. Added a synthetic Android layout test. The owner requested desktop-only checking after the handset disconnected.
- Pass 3 traced tool prompts and data loading. Track scope, disabled sources, duplicate fact feedback and review-only action extraction in the final batch.
- The inventory includes all 137 original open markers. Existing board completions are distinguished from fresh test evidence. Remaining device-specific work must stay open until verified.
- Final batch passed both APK builds and 957 JVM tests. Verified the debug signature. Read section 7 of the report before resuming hardware checks. Steps 1, 2, 3 and 7 remain partial.
