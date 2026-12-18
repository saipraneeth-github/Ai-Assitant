package com.example.myassistant.ui

import com.example.myassistant.core.LlmException
import com.example.myassistant.llm.BackendTrial
import com.example.myassistant.llm.ModelManager
import com.example.myassistant.llm.benchmarkBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class BenchmarkCoordinator {
    private val _trials = MutableStateFlow<List<BackendTrial>>(emptyList())
    val trials: StateFlow<List<BackendTrial>> = _trials

    suspend fun measure(manager: ModelManager, run: MutableStateFlow<ModelRun>) {
        val name = manager.active.fileName
        try {
            val trial = benchmarkBackend(name, manager.llm) { manager.textPerformance }
            check(manager.active.fileName == name)
            _trials.value = _trials.value.filter {
                it.model == name && it.performance.active != trial.performance.active
            } + trial
            run.value = ModelRun(message = "Measurement complete.")
        } catch (cancelled: CancellationException) {
            run.value = ModelRun(message = "Measurement stopped.")
            throw cancelled
        } catch (e: Exception) {
            run.value = ModelRun(message = (e as? LlmException)?.message ?: "Measurement unavailable. Release the model and retry on CPU.")
        } finally {
            run.value = run.value.copy(running = false)
        }
    }
}
