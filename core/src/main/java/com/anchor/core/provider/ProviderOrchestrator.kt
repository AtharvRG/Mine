// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.provider

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.CancellationException

class ProviderOrchestrator(
    private val limiter: RateLimiter,
    private val transport: HttpTransport,
    private val onDeviceEngine: OnDeviceLlmEngine = RuleBasedLocalLlmEngine()
) {
    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Per-model "request reasoning" (lower-cased model id → mode), set from settings. Chat turns only. */
    @Volatile var reasoningModes: Map<String, ReasoningControl.Mode> = emptyMap()

    suspend fun chat(chain: List<Target>, prompt: String, envelopeMode: Boolean = false, job: String = "chat"): Flow<StreamEvent> = flow {
        var lastError: Exception? = null
        // Declared outside the try: the catch clauses decide whether to emit Clear based on it.
        var emittedText = false

        for ((index, target) in chain.withIndex()) {
            if (!limiter.canRequest(target.limiterKey, target.limitRpm)) continue

            // Developer mode: the request exactly as sent (keys are added by the transport, never logged).
            val logId = com.anchor.core.devlog.DevLog.startCall(job, target.id.substringBefore('?').take(120), target.model, prompt)
            try {
                limiter.recordRequest(target.limiterKey)
                var emittedAnything = false
                emittedText = false

                if (target.id.startsWith("local://")) {
                    onDeviceEngine.generateStream(prompt).collect { event ->
                        if (event is StreamEvent.TextDelta) com.anchor.core.devlog.DevLog.appendResponse(logId, event.text)
                        else if (event is StreamEvent.ReasoningDelta) com.anchor.core.devlog.DevLog.appendResponse(logId, event.text, reasoning = true)
                        emit(event)
                        emittedAnything = true
                        if (event is StreamEvent.TextDelta) emittedText = true
                    }
                } else {
                    // Parse prompt JSON at most once per target attempt to read or rewrite the model field.
                    val parsedPrompt = if (target.model != null || job == "chat") {
                        runCatching { jsonParser.parseToJsonElement(prompt).jsonObject }.getOrNull()
                    } else null
                    val modelPrompt = target.model?.let { m ->
                        parsedPrompt?.let { JsonObject(it + ("model" to JsonPrimitive(m))).toString() }
                    } ?: prompt
                    // Phase 8: Nemotron reasoning on/off for chat turns, when the user chose one for this model.
                    val modelId = target.model ?: (parsedPrompt?.get("model") as? JsonPrimitive)?.content
                    val mode = if (job == "chat") reasoningModes[modelId?.trim()?.lowercase()] ?: ReasoningControl.Mode.DEFAULT else ReasoningControl.Mode.DEFAULT
                    val effectivePrompt = ReasoningControl.apply(modelPrompt, modelId, mode)

                    // B13: Catch 5xx, Timeouts, and empty 200s, then fallback to next target!
                    normalize(transport.postStream(target, effectivePrompt)).collect { event ->
                        if (event is StreamEvent.TextDelta) com.anchor.core.devlog.DevLog.appendResponse(logId, event.text)
                        else if (event is StreamEvent.ReasoningDelta) com.anchor.core.devlog.DevLog.appendResponse(logId, event.text, reasoning = true)
                        emit(event)
                        emittedAnything = true
                        if (event is StreamEvent.TextDelta) emittedText = true
                    }
                }

                if (!emittedAnything) throw Exception("Empty response from provider")

                limiter.recordSuccess(target.limiterKey)
                com.anchor.core.devlog.DevLog.finishCall(logId, "ok")
                return@flow // Success! Turn completes.
            } catch (e: Http429Exception) {
                com.anchor.core.devlog.DevLog.finishCall(logId, "rate_limited", "429 (retry after ${e.retryAfterSeconds ?: "?"}s)")
                limiter.apply429Cooldown(target.limiterKey, e.retryAfterSeconds ?: target.benchSecondsOn429)
                lastError = e
                // H-12 (R-16) / Audit Part 6: In envelope mode, failover must clear to prevent invalid concatenated JSON
                if (envelopeMode || !emittedText) emit(StreamEvent.Clear)
                continue // Try next fallback target
            } catch (e: OfflineException) {
                com.anchor.core.devlog.DevLog.finishCall(logId, "offline", e.message)
                // Blueprint 41 §2 no_network: check if an on-device local target is remaining in the chain
                val hasLocalRemaining = chain.drop(index + 1).any { it.id.startsWith("local://") }
                if (hasLocalRemaining) {
                    lastError = e
                    if (envelopeMode || !emittedText) emit(StreamEvent.Clear)
                    continue // Fall through to on-device LLM target!
                }
                // No local target available: rethrow so the controller queues on offline signal
                throw e
            } catch (e: Exception) {
                if (e is CancellationException) { com.anchor.core.devlog.DevLog.finishCall(logId, "cancelled"); throw e } // Never swallow coroutine cancellation
                com.anchor.core.devlog.DevLog.finishCall(logId, "error", "${e.javaClass.simpleName}: ${e.message}")
                lastError = e
                if (envelopeMode || !emittedText) emit(StreamEvent.Clear)
                continue // 5xx, timeout, or parsing error -> Try next fallback target!
            }
        }

        throw AllProvidersFailedException(lastError)
    }

    private fun normalize(rawStream: Flow<String>): Flow<StreamEvent> = flow {
        rawStream.collect { line ->
            // B13: Accepts with or without space
            if (line.startsWith("data:")) {
                val data = line.substring(5).trim()
                if (data == "[DONE]") {
                    emit(StreamEvent.Finish("stop"))
                } else if (data.isNotEmpty()) {
                    try {
                        val chunk = jsonParser.decodeFromString<ChatChunk>(data)
                        val choice = chunk.choices?.firstOrNull()
                        if (choice?.finish_reason != null) emit(StreamEvent.Finish(choice.finish_reason))
                        val thought = choice?.delta?.reasoning_content ?: choice?.delta?.reasoning
                        if (!thought.isNullOrEmpty()) emit(StreamEvent.ReasoningDelta(thought))
                        if (choice?.delta?.content != null) emit(StreamEvent.TextDelta(choice.delta.content))
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        // Ignore malformed chunks
                    }
                }
            }
        }
    }
}
