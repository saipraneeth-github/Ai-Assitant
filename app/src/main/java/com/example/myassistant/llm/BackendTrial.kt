package com.example.myassistant.llm

import com.example.myassistant.core.LlmEngine
import kotlin.time.TimeSource

internal data class BackendTrial(val model: String, val performance: TextPerformance, val firstMs: Long, val totalMs: Long)

internal suspend fun benchmarkBackend(model: String, engine: LlmEngine, snapshot: () -> TextPerformance?): BackendTrial {
    engine.load()
    val start = TimeSource.Monotonic.markNow()
    var first: Long? = null
    engine.generateStream("List six ways to save water at home. Give one short sentence per item.", 96).collect {
        if (first == null && it.isNotBlank()) first = start.elapsedNow().inWholeMilliseconds
    }
    val metrics = checkNotNull(snapshot())
    check(metrics.active == TextBackend.CPU || metrics.active == TextBackend.GPU)
    return BackendTrial(model, metrics, checkNotNull(first), start.elapsedNow().inWholeMilliseconds)
}
