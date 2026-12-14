package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.PermissionNeeded
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.data.CustomRoutine
import com.example.myassistant.data.CustomRoutineStore
import com.example.myassistant.data.RoutineJournal.State
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

/** Custom saved routines only. No scheduler, no persisted approvals and no automatic retries. */
internal class RoutineWorkflow(
    private val store: CustomRoutineStore,
    private val execute: suspend (String) -> AssistantResponse?,
) {
    private val journal = store.journal

    suspend fun request(mode: String, name: String) = checked {
        if (mode == "discard") return@checked discard(name)
        val state = if (mode == "preview") null else journal.load()
        if (state?.plan != null) {
            val saved = state.plan
            if (state.inFlight || mode != "resume" || !sameName(saved, name)) {
                return@checked blocked(state)
            }
            if (store.find(name) != saved) return@checked changed(saved)
            return@checked preview(saved, state)
        }
        if (mode == "resume") return@checked AssistantResponse("There is no paused routine.")
        val plan = store.find(name)?.takeIf { sameName(it, name) }
            ?: return@checked AssistantResponse("I couldn't find that saved routine.")
        preview(plan, state)
    }

    private fun preview(plan: CustomRoutine, state: State?): AssistantResponse {
        val ordered = plan.steps.mapIndexed { i, step -> "${i + 1}. $step" }.joinToString("\n")
        val title = "Routine: ${plan.name}\n$ordered"
        if (state == null) return AssistantResponse("Plan only. Nothing ran.", "$title\nPreview only. Nothing ran.")
        if (plan.steps.any { nested.containsMatchIn(Utterance(it).text) || it.any(Char::isISOControl) }) {
            return AssistantResponse("This plan has an unsupported step. Nothing ran.", "$title\nNested routines and research are unavailable here.")
        }
        val prompt = if (state.plan == null) {
            "Start step 1 of ${plan.steps.size}?"
        } else {
            "Check the earlier results. Resume at step ${state.index + 1}? Earlier steps won't be repeated."
        }
        return AssistantResponse(
            spoken = "Review the plan on screen. $prompt",
            display = "$title\n$prompt",
            pending = Confirm(onYes = { step(plan, state, emptyList()) })
                .forRoutineStep { AssistantResponse("Nothing started. No progress was changed.") },
        )
    }

    private fun blocked(state: State): AssistantResponse {
        val plan = checkNotNull(state.plan)
        val detail = if (state.inFlight) {
            "I can't verify the outcome of step ${state.index + 1}. I won't retry it. Check the result first."
        } else "Paused before step ${state.index + 1}. To review, say: resume routine ${plan.name}."
        return AssistantResponse("$detail To clear progress only, say: discard routine ${plan.name}.")
    }

    private fun changed(plan: CustomRoutine) = AssistantResponse(
        "The saved plan changed or was removed. I won't continue. To clear progress, say: discard routine ${plan.name}.",
    )

    private suspend fun discard(name: String): AssistantResponse {
        val state = journal.load()
        val plan = state.plan?.takeIf { sameName(it, name) }
            ?: return AssistantResponse("No matching routine progress to discard.")
        val warning = if (state.inFlight) "Step ${state.index + 1} may already have run. " else ""
        return AssistantResponse(
            "${warning}Discard progress for ${plan.name}? This won't undo actions or delete the saved routine.",
            pending = Confirm(onYes = { clear(state, AssistantResponse("Progress discarded. Nothing was retried.")) })
                .forRoutineStep { AssistantResponse("Progress kept.") },
        )
    }

    private suspend fun clear(state: State, result: AssistantResponse): AssistantResponse = checked {
        journal.exclusive { journal.change(state) }
        result
    }

    private suspend fun step(plan: CustomRoutine, state: State, previous: List<String>): AssistantResponse =
        dispatch(plan, state, previous) { execute(plan.steps[state.index]) }

    /** The durable in-flight marker must be written and verified before any child or callback. */
    private suspend fun dispatch(
        plan: CustomRoutine,
        expected: State,
        previous: List<String>,
        child: suspend () -> AssistantResponse?,
    ): AssistantResponse = checked {
        journal.exclusive {
            if (store.find(plan.name) != plan) return@exclusive changed(plan)
            val claimed = journal.change(expected, plan, expected.index, inFlight = true)
            resolve(plan, claimed, previous, child)
        }
    }

    private suspend fun resolve(
        plan: CustomRoutine,
        claimed: State,
        previous: List<String>,
        child: suspend () -> AssistantResponse?,
    ): AssistantResponse {
        val index = claimed.index
        val label = "Step ${index + 1} of ${plan.steps.size}"
        fun stopped(reason: String) = AssistantResponse("$label: $reason Routine stopped.", keyPoints = previous)
        val result = try {
            child() ?: run {
                journal.change(claimed)
                return stopped("I couldn't match this command.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (missing: PermissionNeeded) {
            return stopped("Permission needed.").copy(needsPermission = missing.permission)
        } catch (_: Exception) {
            return stopped(blocked(claimed).spoken)
        }
        val receipt = "$label: ${result.display}"
        val response = result.copy(
            panel = com.example.myassistant.core.ResponsePanel.ROUTINE,
            spoken = "$label: ${result.spoken}", display = receipt, keyPoints = previous + result.keyPoints,
        )
        val pending = result.pending
        val grant = result.afterPermissionGranted
        if (pending != null && result.needsPermission != null) return stopped("Conflicting prompts.")
        if (pending is Confirm) {
            return response.copy(pending = pending.guardExecution { action ->
                dispatch(plan, claimed, previous, action)
            }.forRoutineStep { declined -> clear(claimed, stopped(declined.spoken)) })
        }
        if (pending != null) {
            val used = AtomicBoolean()
            return response.copy(pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    if (used.getAndSet(true)) return stale()
                    if (YesNo.isNo(reply.text)) return clear(claimed, stopped(Spoken.CANCELLED))
                    return dispatch(plan, claimed, previous) { pending.onReply(reply) }
                }
            })
        }
        if (result.needsPermission != null) {
            if (grant == null) return stopped(result.spoken).copy(needsPermission = result.needsPermission)
            val used = AtomicBoolean()
            return response.copy(afterPermissionGranted = {
                if (used.getAndSet(true)) stale() else dispatch(plan, claimed, previous, grant)
            })
        }
        if (result.spoken == Spoken.CANCELLED || index == plan.steps.lastIndex) {
            journal.change(claimed)
            return if (result.spoken == Spoken.CANCELLED) stopped(result.spoken) else response
        }

        // A terminal response is not evidence of success. Only the user may choose the next step.
        val next = index + 1
        val checkpoint = journal.change(claimed, plan, next)
        val prompt = "Try step ${next + 1}?"
        return response.copy(
            spoken = "${response.spoken} $prompt Review it on screen.",
            display = "$receipt\n$prompt ${plan.steps[next]}\nTo continue later: resume routine ${plan.name}",
            pending = Confirm(onYes = { step(plan, checkpoint, previous + receipt) }).forRoutineStep {
                clear(checkpoint, AssistantResponse("Routine stopped before step ${next + 1}.", keyPoints = previous + receipt))
            },
        )
    }

    private suspend fun checked(block: suspend () -> AssistantResponse): AssistantResponse = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        AssistantResponse("Routine stopped. The plan or progress couldn't be verified. Check any earlier actions before retrying.")
    }

    private fun stale() = AssistantResponse("That step is no longer waiting.")
    private fun sameName(plan: CustomRoutine, name: String) = Utterance(plan.name).text == Utterance(name).text

    private companion object {
        val nested = Regex("""\b(?:(?:run|start|execute|preview|resume|discard|create|save|delete|remove)\s+(?:(?:a|my)\s+)?routine|research)\b""")
    }
}
