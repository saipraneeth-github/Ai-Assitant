# SA-14 Android architecture review

18 December 2026. Reviewed the working tree based on ea3cc70 including uncommitted files. Hold release until the high-priority findings are resolved or explicitly accepted and the candidate is tested. This is a review of source and existing evidence. No new APK was built or installed.

## Findings in priority order

Paths start under `app/src/main/java/com/example/myassistant/`. R IDs match the candidate phone test sheet. Expected behavior in the added tests is the acceptance target, including where current code is likely to fail.

| Priority | Evidence and impact | Recommendation |
|---|---|---|
| P0 R001–R003 | `skills/IrSkill.kt:161–190,284–290`. Direct non-power commands select the first matching category for an unknown device, even if the spoken room differs. With no saved device, a generic request iterates built-in profiles. The stricter macro and power paths do not protect this branch. | Resolve one exact device or ask which one. Keep trying multiple profiles exclusive to an explicitly initiated sweep. Verify the chosen target and send count with fake hardware before physical use. |
| P0 R004 | `ir/IrMacroStore.kt:37–51,134` and `ui/IrRemoteScreen.kt:925–941`. Saving a new macro prepends it and writes only the first 32. The UI offers Save at capacity and the discarded record is not reported. | At capacity reject creation with guidance or require explicit selection of a record to replace. Allow edits without eviction. |
| P0 R005 | `ir/IrMacroStore.kt:74–98,42–50`. A read or JSON failure returns the same empty list as a new installation. A later successful save can replace the only copy. This is a separate failure from the capacity limit. | Distinguish absent, unreadable and malformed storage. Preserve the original and block destructive writes until recovery. Exercise this with a disposable fixture, never the owner's files. |
| P1 R006 | `skills/QuickUtilitySkill.kt:167–173`, `core/Models.kt:24–26`, `core/Orchestrator.kt:635`, `ui/ChatTimeline.kt:65–76,131–136,182–191`. A clipboard read includes up to 300 characters in the reply. Display defaults to speech and the timeline saves that display. An encrypted history still makes copied text available on reopening. This is a retention risk, not evidence of network disclosure. | Introduce an explicit transient response mode and apply it to history, context and search. Show a deliberate Save action if retention is wanted. |
| P1 R007 | `llm/LiteRtLlmEngine.kt:136–151` and `llm/ModelManager.kt:181–203`. A native close exception is caught and the engine reference cleared. The caller receives success and may proceed with vision allocation despite uncertain cleanup. The failure branch is visible in source. No native failure was induced. | Return a failed release and keep the allocation gate closed until recovery. Inject a throwing close in a test and assert that no second allocation starts. |
| P1 R008 | `skills/PolicyEnforcedSkill.kt:76–81` and `skills/ToolPolicyStore.kt:91–94`. Clear uses a separate permission key from its parent. Disabling Lists alone can still leave Clear a list available after confirmation. The same separation exists for saved memory. | Decide and document whether a disabled parent disables destructive children. If so, enforce both at execution and confirmation. Use only disposable data when checking. |
| P2 R009 | `nlu/ListParser.kt:10–19`. Splitting every comma separates numeric quantities such as 1,000. Quotation only protects one wholly quoted input and cannot distinguish a quoted compound within a list. | Tokenize delimiters outside quotes and preserve numeric punctuation. Add tests covering commas, identifiers, and conjunctions. |

## Design assessment

The single Gradle module is reasonable for this team. Keep the manual composition root and deterministic action routing. The stronger parts include explicit intent handling, local model ownership, encrypted chat storage and transactional list writes. A package import inventory across 254 production Kotlin files shows where the boundaries weaken.

1. Break the dependency from `nlu/ReminderParser.kt:3` to `skills.DurationParser`. Move the pure parser beside the other parsers. This breaks a path from core through NLU back into skills.
2. Move backend preference types to a neutral settings contract. `data/SettingsStore.kt:14–16` imports model code while model code imports data. Keep the model lifecycle independent of Android preferences.
3. Put all appliance selection and execution behind one interface. The UI currently creates a skill in `ui/IrRemoteController.kt:129–132`. The composition root separately wires a guarded skill at `AppContainer.kt:515`. One executor should own cancellation, target selection and concurrency across UI and voice.
4. Track chat write cost. `ui/ChatTimeline.kt:131–136` maps up to 2,000 entries per append. `data/ChatHistoryStore.kt:86–114,162–180,237–284` reloads and rewrites the archive. Measure long-history latency and memory before considering incremental storage.

## Evidence boundaries

This pass inspected package imports and selected end-to-end paths, including input routing, storage, service lifecycle, voice, model release, web limits, settings and UI. It was not a manual inspection of every line. The prior suite numbers belong to [SA-12](SA-12-REVIEW.md). The baseline workbook records 30 passes, 4 failures, 17 blocked and 130 not run. J089 remains blocked because the actual locked-screen delivery was not observed. Never apply baseline passes to AA031567 automatically.
