# Jarvis Preview submission review

Base commit ea3cc70, Android Preview debug variant. This is a release assessment of the current checkout. A clean unit run alone does not establish device readiness.

**SA-08 live phone verification** — [Open the Excel test plan](outputs/sa08-release/Jarvis-Phone-Tests.xlsx)

The workbook contains 181 hands-on checks across 19 feature areas. Start with J001 on the phone and filter **Cases** by P0 for the 104 highest-priority checks. Enter actual results and the build ID. Use **Readings** for CPU and GPU trials and the one-hour stability run. **Summary** tracks outstanding coverage automatically.

The installed Preview launched successfully on the iQOO. This workbook starts a fresh run with every case marked Not run. Neither the Preview launch nor the desktop test results below count as acceptance of a production build. Repeat the checks on the signed release candidate. Mark unavailable hardware or permissions as Blocked and record what is missing.

## 1. Code review and bug fixes

Paths below are relative to app/src/main/java/com/example/myassistant. A finding is identified by the function so the location survives line changes.

| Severity | File and function | Root cause and symptom | Fix and second check |
|---|---|---|---|
| Major | core/Orchestrator.kt runConversation | BUSY and OTHER shared the normal end-of-speech branch. Live Voice could disappear silently. | Only silence and no match end quietly. Show and speak a failure once and clear the error in finally. Check busy, approval retry and cancellation paths in OrchestratorTest. |
| Major | voice/LiveVoiceBargeInMonitor.kt exception handler | Exception messages could include private device details. No disclosure was observed. | Log the exception type alone. Re-read the log sites and checked that cancellation propagates. |
| Major | skills/DialogueHistory.kt payload | Recent turns were sent wholesale, including different projects and unrelated subjects. Only older turns checked labels. | Filter by active topic or explicit relevant terms, require adjacent labels, exclude reminders unless requested. Check current and archived turns plus escaped JSON limits. |
| Major | skills/OfflineAnswer.kt rememberTurn and core/SkillRouter.kt route | Reopening a saved conversation replayed turns from before an explicit reset. Semantic working memory also survived the old fallback. | Give exact resets precedence over inference, clear semantic memory and honor the recorded reset pair during replay. Test direct and hydrated context. |
| Major | ui/LiveVoiceAndLensUi.kt LiveVoiceOverlay | Fixed height content with no scroll could displace exit and approval controls. A non-speaking mascot exposed a no-op button. | Scroll content independently, pin End Live and show the interrupt action only during speech. LiveVoiceLayoutPhoneTest covers three sizes and five states, pending execution. |
| Minor | ui/AnimatedVoiceFigure.kt AnimatedVoiceFigure | Fractional sine cycles restarted with discontinuities. Unbounded invalid levels could enter drawing math. | Complete two rotations before restarting and use whole or half frequencies. Clamp non-finite levels to zero. Reviewed loop endpoints and draw-state reads. |
| Minor | ui/AssistantScreen.kt AssistantHomeContent | The pulse was read in the chat composition and ran while hidden. Both chat and live input applied smoothing twice. | Isolate halo animation to the visible control and read scale during drawing. The mascot smooths the raw level once. Physical profiling pending. |
| Major | skills/BriefingSkill.kt run | Briefings bypassed individual tool preferences and read protected information while locked. | Check lock before and after reads, skip nonautomatic sources, honor disabled weather, handle a lost notification grant. Test initial lock, lock during read and disabled sources. |
| Minor | skills/BriefingSkill.kt run and skills/ReminderAgenda.kt reminderAgenda | Date selection ignored the injected clock. Speech repeated the time preposition and used plural for a single remaining item. | Use the same clock and local midnight boundaries, correct spoken phrasing. Test local midnight across a daylight-saving change. |
| Major | skills/PersonalSearchSkill.kt run and data/PersonalKnowledgeIndex.kt ensureLoaded | Memory was missing from the source matcher. All sources were loaded, embedded and then filtered. | Intersect requested and permitted sources before loading. Key the cache by this scope and rebuild for full statistics. Verify memory-only searches, loader counts, scope switches and source suppression. |
| Major | AppContainer.kt offlineAnswer and skills/ToolPolicyStore.kt searchableSources | A local answer could draw on facts and records even if the corresponding tool required separate consent. | Restrict implicit access to automatic sources on unlocked devices. Test disabled, ask-first and automatic policies. Direct approved recall remains available. |
| Major | skills/LocalIntentFallback.kt interpret | The tool classifier included six previous requests even for unrelated prompts. | Remove the log of requests. Keep explicit, time-limited timer or reminder revisions and the current clarification. Verify prompt isolation and timer revision. |
| Minor | data/PersonalMemoryStore.kt remember, skills/PersonalMemorySkill.kt run and ui/AssistantViewModel.kt addMemory | The store silently ignored duplicates while voice announced success. | Return an atomic outcome to both surfaces, without an extra read. Verify duplicate, reopen and clear on isolated storage. |
| Major | skills/CalendarSkill.kt readAgenda | Day queries were not checked for lock transitions. Local midnight could include the wrong all-day entry, and events ending at the boundary could appear on both days. | Recheck lock, use the injected clock, filter cancelled rows, use UTC dates for all-day rows and local half-open time intervals for timed events. Test midnight, nested meetings and adjacent events. |
| Minor | NOTICE, AndroidX coverage | The catalog list named an obsolete WorkManager entry and omitted the direct Media3 dependency. | Checked the 1.11.1 artifact metadata and all 25 catalog aliases. Updated attribution and README. |
| Major, open | llm/LocalTranslator.kt translate | Prior device QA reports missing or rejected Odia ticket and direction translations. The tracked checkout includes validation and a synthetic diagnostic. | Preserve strict checks. Rerun the synthetic diagnostic on the installed model before changing validation. See PREVIEW-QA-2026-12-15.md. |

Review passes covered routing, cancellation, local prompts, persistence, Compose layout, voice state, logging, permissions, model lifecycle, packaging and the final diff. Coverage is risk-based. No claim of exhaustive defect detection or independent line-by-line inspection of every file.

## 2. Pending work

See [the checklist](SUBMISSION-CHECKLIST.md) for the original markers and corresponding evidence. T-073 gains a local seven-day plan. T-083 gains per-source suppression and lock checks. T-076 and T-086 gain topic filtering and reset. T-082 gains responsive Live Voice and interrupt semantics. SA-04 gains explicit busy recovery. Existing task cards still require their own acceptance checks.

T-075 now distinguishes a duplicate save. T-077 extracts review-only action items from short English text and limits search to the requested source. T-083 also warns about overlapping timed events when the user requests a calendar agenda. Android documents [instance ranges](https://developer.android.com/reference/android/provider/CalendarContract.Instances), [UTC all-day dates](https://developer.android.com/reference/android/provider/CalendarContract.Events) and [availability and status](https://developer.android.com/reference/android/provider/CalendarContract.EventsColumns). These reminders and calendar views remain separate. T-062 updates setup and dependency coverage.

Physical checks are grouped below. Release signing, the one-hour benchmark, provider fixtures, hardware, user-selected accounts, unapproved new dependencies and integrations outside the on-device architecture cannot be certified by JVM tests. No new dependencies, permissions, remote credentials or server were added.

## 3. Voice and animated UI

The original mascot distinguishes four states with eyes, mouth, glow and movement. The main weaknesses were short-screen overflow, redundant animations, invisible error state and misleading touch semantics. The new layout caps content at 640 dp, scales the mascot from 116 to 248 dp, uses Material theme colors, announces state changes politely, and pairs error color with recovery text. The Android instrumentation test simulates 320 by 520 dp at 1.3x font scale, 412 by 860 and 1024 by 720. It checks semantics and visibility, not visual fidelity, actual TalkBack output or frame timing. There is no separate desktop app.

## 4. Conversation context

Six recent turns plus up to three relevant excerpts from 24 older turns, bounded to 2400 and 640 characters respectively. Topic membership is reconstructed from saved turns with a local lexical heuristic. No second model call or new persistent copy. Pronouns and continuation requests retain the chain. Explicit project labels constrain recall. Unrelated subjects normally get empty history. Ambiguous pronouns, common vocabulary and mixed-language transitions can still confuse the heuristic. A new topic does not delete chat history or saved facts.

Try Explain Saturn, What are its rings made of?, Explain sourdough, How does it work? The final answer should concern bread. Type New topic, reopen the thread and verify the earlier subject is absent from conversational history. The tests inspect prompt data directly, independently of model output.

## 5. Skills and tooling

Ranked for this release using the [skills directory](https://www.skills.sh/). These are developer workflows. None trains the model, adds model weights, or independently increases tokens per second.

| Rank and source | Purpose and likely effect | Effort and decision |
|---|---|---|
| 1 [Compose recomposition performance](https://www.skills.sh/chrisbanes/skills/compose-recomposition-performance) | Identify state reads that redraw an entire screen each frame. | Low. Applied to the mic halo and removed redundant animation in Preview. Measure frames before claiming a gain. |
| 2 [Mobile Android design](https://www.skills.sh/wshobson/agents/mobile-android-design) | Adaptive Compose layout, accessible controls and themes. | Low. Already installed. Applied to Live Voice and its test matrix. |
| 3 [LiteRT-LM](https://www.skills.sh/android/skills/litert-lm) | Engine reuse, streamed local inference, backend lifecycle. Fewer irrelevant input characters can reduce prompt processing. | Medium. Existing engine already stays loaded. Kept per-request isolation for tool and chat privacy and reduced prompt history. No native runtime change. |
| 4 [Android performance](https://www.skills.sh/openai/plugins/android-performance) | Focused ADB frame, CPU and trace measurements to identify device bottlenecks. | Medium. Use once a phone is available. No trace data was collected this run. |

## 6. Similar projects

- [Dicio](https://github.com/DicioTeam/dicio-android) provides Android skills with spoken and visual feedback and local recognition. Applied this pattern to spoken failure recovery and weekly reminders with a short spoken list and full on-screen detail. No code copied.
- [Google AI Edge Gallery](https://github.com/google-ai-edge/gallery) demonstrates local chat, speech and modular tools. Kept local generation separate from actions, bounded conversational input and exposed a fresh topic without deleting the transcript. Loading arbitrary remote skills would expand the trust boundary.
- [Home Assistant Voice chapter 9](https://www.home-assistant.io/blog/2025/02/13/voice-chapter-9-speech-to-phrase/) describes efficient local recognition for bounded commands. Applied the narrower idea of exact phrase handling for topic reset and weekly planning. No additional speech engine or server.

## 7. Verification and phone handoff

The first verification batch built the Preview app and test APKs. All 949 JVM cases passed including the explicit reset regression that failed against an older compiled class. A repository pre-share scan flagged missing root licensing and unresolved provenance of app/src/androidTest/assets/weather-question.pcm. It found no matching secret patterns. This is a limited scan.

Lint ran once on the first major batch and reported zero errors, 10 warnings and five hints. Warnings include catalog placement, available dependency updates, redundant Android resources, an empty superclass method, Compose modifier order and an IR list diagnostic. The IR parser adds steps inside a nested loop and adds each nonempty macro to its parent list. This warning did not establish a missing step. No physical IR test was performed. The subsequent batch uses Gradle compilation and JVM tests without repeating full lint.

### Final regression pass

- Gradle 9.6.0, cached JDK 17, privateEnglish=true, offline. Final tasks :app:assembleDebug, :app:assembleDebugAndroidTest and :app:testDebugUnitTest all passed after specifying the calendar cursor result type. The XML files record 957 tests in 121 suites with zero failures, errors or skips. This includes the eight final tests for calendar, scope, policy, duplicate handling, tool context and action items.
- Verified the Preview debug APK signature with apksigner. Package com.example.myassistant.englishqa. APK SHA-256 88BE41DB65E04126E548DB87B2F4122AFFB493A20DBBF93712517CEC21A84CB7. The signer matches the certificate recorded in PREVIEW-QA-2026-12-15.md. No production release was signed or distributed.
- Android tests compiled only. The phone was disconnected at the owner's direction. There was no current-build physical walkthrough, model benchmark, logcat pass or frame profile. The remaining acceptance checks are release blockers for a fully verified submission.
- Additional smoke checks when connected include Extract action items with one positive and one negated task, a calendar with two overlapping busy events plus a free event, and Search my memory with a similarly named note. Verify scoped recall while unlocked, disable the source and repeat. Confirm a second identical fact reports a duplicate.

### On-device checks

1. Install only the matching Preview APK and instrumentation APK with the existing signer. Never clear real user data. Run LiveVoiceLayoutPhoneTest, ConversationStoragePhoneTest and VoiceTurnAndroidAcceptanceTest first.
2. In a scratch chat run the four context prompts above. Try New topic by voice and typed. Reopen the chat. Check that an unrelated question does not revive earlier turns and explicit facts remain available.
3. Test idle, starting mic, listening, recognition, thinking, speech, interrupt, silence, busy mic and denied permission. End Live must stay visible during an approval. Check dark mode, landscape, large text and TalkBack. Capture frame statistics and inspect exceptions without logging text or audio.
4. With only test data, try Plan my week and Daily briefing. Toggle individual sources to Ask or Disabled. Confirm no private output while locked. Deny weather approval. Check that nothing leaves the phone.
5. Complete the device-specific tasks in the checklist including mixed-language accuracy, Odia diagnostics, very quiet speech, physical Bluetooth, IR and representative CPU/GPU switching. Use only controlled recipients and disposable profiles for external actions and destructive acceptance tests.
