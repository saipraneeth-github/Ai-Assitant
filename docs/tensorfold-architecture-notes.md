# TensorFold lessons for Jarvis

Reviewed 13 December 2026. These are design notes for future experiments. Jarvis keeps Kotlin, Compose, LiteRT-LM, local speech and Android's device APIs. No TensorFold code, server or dependency has been added.

## What to study

The [upstream project](https://github.com/ashhart/TensorFold) and [ThinkOffApp fork](https://github.com/ThinkOffApp/TensorFold) share much of their history. The fork's separate Android branches are particularly useful. Its [Vulkan prototype](https://github.com/ThinkOffApp/TensorFold/blob/android-0.4.2/vulkan_m1/README.md) targets Qwen4 on a specific Samsung GPU. Its results do not establish compatibility, speed or battery savings on the iQOO.

| Idea and source | Where it fits in Jarvis | How to tell whether it helps |
|---|---|---|
| [Measure the entire model session](https://github.com/ThinkOffApp/TensorFold/blob/main/docs/memory-profiling.md) | Track load time, time to first visible text, total time and peak memory around `llm/ModelManager.kt` and `llm/LiteRtLlmEngine.kt`. | Compare cold and warm turns, including stalled and cancelled requests. Keep only aggregate measurements. |
| [Check capacity before starting](https://github.com/ashhart/TensorFold/blob/main/zig/src/core/engine_admission.zig) | Reserve space for the reply before assembling a long prompt. Respect the existing shared model slot for text and Private Lens. | Oversized requests get a clear recovery option. A rejected request never blocks the following turn. |
| [Compact older conversation turns](https://github.com/ashhart/TensorFold/blob/main/docs/run-guide.md#context-compaction) | In `skills/OfflineAnswer.kt`, retain recent exchanges verbatim and condense older context in the current chat only. Preserve exact names, dates and numbers. | Long follow-ups stay correct. A new chat starts clean. Original encrypted messages stay intact. |
| [Reuse unchanged prompt history](https://github.com/ThinkOffApp/TensorFold/blob/android-0.4.2/vulkan_m1/vk_android_chat.zig) | First check whether the pinned LiteRT-LM runtime can safely reuse prior computation. The current engine creates a conversation per generation. | Compare two identical workloads. Invalidate on edits, chat switches, cancellation, permission changes and model unload. Discard the experiment if correctness or memory regresses. |
| [Distinguish unavailable from missing](https://github.com/ashhart/TensorFold/blob/main/app/mobile/src/lib/session-restore.ts) | Audit how the UI handles errors from `data/ChatHistoryStore.kt` and speech pack checks. The store already handles absent files separately from malformed JSON. | Simulate a temporary read failure. Retry should restore the list without replacing saved data or silently resetting settings. |

## First experiment on the iQOO

Use a disposable profile with the current Gemma version and synthetic prompts. Keep speech recognition separate from model timing by starting with typed prompts.

1. Record device, app build, model revision, runtime, battery and thermal conditions. Leave web lookups off. Run five cold starts with the model unloaded, then five warm follow-ups with it loaded.
2. Use a fixed conversation about a fictional trip with two stops. After ten unrelated turns, ask which stop came second. Correct the second stop, ask again, then start another chat and repeat the question. Expect the correction in the original chat and clarification in the new one.
3. Cancel a response, immediately ask another question, then repeat a turn with the app backgrounded and resumed. Check for duplicate replies, stuck generation and delayed playback. Record freezes separately from model errors.
4. Record median and slowest time to first text, total response time, peak app memory, correct answers, failures and cancellations. Never record speech, message content, contacts or model output in diagnostics.
5. Repeat after changing one variable. Start with a bounded summary only if the baseline shows lost context. Keep it only if recall improves, the short-chat results hold and there is no cross-chat leakage or unintended action.

## Safety and decision rules

- A summary is conversation context. It cannot approve a call, message, reminder edit or external lookup. Resolve references against current records and recheck permissions and approvals through `core/SkillRouter.kt` and `core/Orchestrator.kt`.
- Keep summaries separate from Saved facts. Clearing a chat must clear any derived context. Never send local summaries to a web provider automatically.
- Keep timers, alarms, notes and other deterministic actions available when the model is busy or out of memory.
- Defer custom GPU kernels, changing model weights and larger models until the baseline identifies a bottleneck. Verify official runtime support and licensing before any implementation.
