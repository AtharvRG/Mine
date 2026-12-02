// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.provider

import android.content.Context
import com.anchor.core.provider.LocalOutputFilter
import com.anchor.core.provider.LocalPromptFormat
import com.anchor.core.provider.OnDeviceLlmEngine
import com.anchor.core.provider.RuleBasedLocalLlmEngine
import com.anchor.core.provider.StreamEvent
import com.anchor.core.voice.ModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Android implementation of OnDeviceLlmEngine (v4 / P-010, Phase 5b).
 *
 * Runs the on-device chat model the user downloaded (see [OnDeviceModels.resolve]) through
 * LiteRT-LM, with that model family's chat template and a prompt cut to fit its cache. If there is
 * no model, the runtime is missing, or inference fails, it falls back to [RuleBasedLocalLlmEngine]
 * so the app never hangs or fails offline. Thinking models' `<think>` text is sent as reasoning,
 * never as the reply.
 */
class AndroidOnDeviceLlmEngine(
    private val context: Context,
    private val customModelPath: String? = null,
    private val ruleFallback: RuleBasedLocalLlmEngine = RuleBasedLocalLlmEngine()
) : OnDeviceLlmEngine {

    private val isNativeAvailable: Boolean by lazy {
        try {
            // Engine is referenced directly below, so it exists whenever this compiles; the check
            // guards against a stripped build. Native-library load errors are caught per reply.
            Class.forName("com.google.ai.edge.litertlm.Engine")
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun resolveModel(): OnDeviceModels.Resolved? =
        customModelPath?.let { OnDeviceModels.Resolved(null, it, ModelCatalog.LlmFamily.GEMMA, 1280) }
            ?: OnDeviceModels.resolve(context)

    override suspend fun generateStream(prompt: String): Flow<StreamEvent> = flow {
        currentCoroutineContext().ensureActive()
        val model = runCatching { resolveModel() }.getOrNull()
        val file = model?.let { File(it.path) }

        if (model != null && file != null && isNativeAvailable && file.exists() && file.length() > 0) {
            var emittedAny = false
            try {
                val rendered = LocalPromptFormat.format(model.family, prompt, model.contextTokens)
                val filter = LocalOutputFilter(rendered.startsInThink, LocalPromptFormat.stopMarkers(model.family))
                sessionMutex.withLock {
                    val engine = getOrCreateEngine(model.path)
                    val session = engine.createSession()
                    val streamFlow = callbackFlow<StreamEvent> {
                        val input = listOf(com.google.ai.edge.litertlm.InputData.Text(rendered.text))
                        val envelope = EnvelopeWriter { trySend(StreamEvent.TextDelta(it)) }

                        session.generateContentStream(input, object : com.google.ai.edge.litertlm.ResponseCallback {
                            override fun onNext(response: String) {
                                val out = filter.push(response)
                                if (out.reasoning.isNotEmpty()) trySend(StreamEvent.ReasoningDelta(out.reasoning))
                                if (out.reply.isNotEmpty()) envelope.push(out.reply)
                            }

                            override fun onDone() {
                                val out = filter.finish()
                                if (out.reasoning.isNotEmpty()) trySend(StreamEvent.ReasoningDelta(out.reasoning))
                                if (out.reply.isNotEmpty()) envelope.push(out.reply)
                                envelope.finish()
                                trySend(StreamEvent.Finish("stop"))
                                close()
                            }

                            override fun onError(throwable: Throwable) {
                                close(throwable)
                            }
                        })
                        awaitClose {
                            try { session.cancelProcess() } catch (_: Throwable) {}
                            try { session.close() } catch (_: Throwable) {}
                        }
                    }

                    streamFlow.collect { event ->
                        emittedAny = true
                        emit(event)
                    }
                }
                scheduleIdleUnload()
                if (emittedAny) return@flow
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) { scheduleIdleUnload(); throw e }
                if (emittedAny) {
                    emit(StreamEvent.Clear)
                }
                scheduleIdleUnload()
                com.anchor.core.devlog.DevLog.event("job", "On-device model failed; using built-in replies", e.message)
                android.util.Log.w("AndroidOnDeviceLlm", "Native LLM generation failed (${e.message}), falling back to rule engine")
            }
        }

        // Rule-based deterministic offline fallback
        ruleFallback.generateStream(prompt).collect { event ->
            currentCoroutineContext().ensureActive()
            emit(event)
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Mine's replies are a JSON envelope (`{"reply": …, "calls": […]}`). A small model either
     * writes that itself (passed through, minus code fences) or writes plain text (wrapped).
     * Which one is decided from the first few characters.
     */
    private class EnvelopeWriter(private val send: (String) -> Unit) {
        private val head = StringBuilder()
        private var mode = 0 // 0 = undecided, 1 = model writes JSON, 2 = plain text being wrapped

        fun push(text: String) {
            when (mode) {
                1 -> send(text.removeSuffix("```"))
                2 -> send(escapeJson(text))
                else -> {
                    head.append(text)
                    val t = head.toString().trimStart()
                    if (t.isEmpty()) return
                    val unfenced = when {
                        t.startsWith("```json") -> t.removePrefix("```json").trimStart()
                        t.startsWith("```") -> t.removePrefix("```").trimStart()
                        else -> t
                    }
                    val fenceOpen = t.startsWith("```")
                    when {
                        unfenced.startsWith("{") -> { mode = 1; send(unfenced.removeSuffix("```")) }
                        fenceOpen && (unfenced.isEmpty() || "json".startsWith(unfenced)) -> return // fence still arriving
                        unfenced.length >= 12 || unfenced.contains('\n') || !fenceOpen && t.length >= 12 -> {
                            mode = 2; send("{\"reply\": \""); send(escapeJson(unfenced))
                        }
                        else -> return
                    }
                }
            }
        }

        fun finish() {
            when (mode) {
                1 -> Unit
                2 -> send("\", \"calls\": []}")
                else -> {
                    val t = head.toString().trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                    if (t.startsWith("{")) send(t) else send("{\"reply\": \"${escapeJson(t)}\", \"calls\": []}")
                }
            }
        }
    }

    companion object {
        private val sessionMutex = Mutex()
        @Volatile
        private var cachedEngine: com.google.ai.edge.litertlm.Engine? = null
        @Volatile
        private var cachedPath: String? = null
        private val engineLock = Any()
        private var idleUnloadJob: kotlinx.coroutines.Job? = null
        private val unloadScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Default + kotlinx.coroutines.SupervisorJob())

        fun getOrCreateEngine(path: String): com.google.ai.edge.litertlm.Engine {
            idleUnloadJob?.cancel()
            return cachedEngine?.takeIf { cachedPath == path } ?: synchronized(engineLock) {
                cachedEngine?.takeIf { cachedPath == path } ?: run {
                    try { cachedEngine?.close() } catch (_: Throwable) {}
                    // Try GPU backend first, fall back to CPU if unavailable or unsupported
                    val engine = try {
                        val gpuConfig = com.google.ai.edge.litertlm.EngineConfig(
                            modelPath = path,
                            backend = com.google.ai.edge.litertlm.Backend.GPU()
                        )
                        val eng = com.google.ai.edge.litertlm.Engine(gpuConfig)
                        eng.initialize()
                        eng
                    } catch (_: Throwable) {
                        val cpuConfig = com.google.ai.edge.litertlm.EngineConfig(
                            modelPath = path,
                            backend = com.google.ai.edge.litertlm.Backend.CPU()
                        )
                        val eng = com.google.ai.edge.litertlm.Engine(cpuConfig)
                        eng.initialize()
                        eng
                    }
                    cachedEngine = engine
                    cachedPath = path
                    engine
                }
            }
        }

        fun scheduleIdleUnload() {
            synchronized(engineLock) {
                idleUnloadJob?.cancel()
                idleUnloadJob = unloadScope.launch {
                    kotlinx.coroutines.delay(120_000L) // Unload after 2 minutes of idle time
                    // Never close the engine under a reply that is still being written.
                    sessionMutex.withLock { closeCachedEngine() }
                }
            }
        }

        @Suppress("DEPRECATION")
        fun onTrimMemory(level: Int) {
            // Not on UI_HIDDEN: leaving the app for a moment shouldn't throw away a loaded model.
            val low = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
            if (low) {
                unloadScope.launch { sessionMutex.withLock { closeCachedEngine() } }
            }
        }

        /** Closes the engine once no reply is using it: before a model is deleted or switched. */
        suspend fun release() {
            sessionMutex.withLock { closeCachedEngine() }
        }

        fun closeCachedEngine() {
            synchronized(engineLock) {
                idleUnloadJob?.cancel()
                try { cachedEngine?.close() } catch (_: Throwable) {}
                cachedEngine = null
                cachedPath = null
            }
        }

        fun escapeJson(text: String): String {
            return text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\t", "\\t")
                .replace("\b", "\\b")
                .replace("\u000c", "\\f")
        }
    }
}
