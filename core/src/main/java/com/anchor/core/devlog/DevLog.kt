// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.devlog

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Developer mode's black box: every AI request and response (chat, memory keeper, about-you,
 * ambient extraction …) and a log of background jobs, reminders and memory changes.
 *
 * Off unless developer mode is on ([enabled]). Kept in memory only, never written to disk or a
 * backup, and API keys are never recorded (the transport adds them; requests are logged before).
 * Bounded ring buffers, so it costs nothing measurable even when on.
 */
object DevLog {
    @Volatile var enabled: Boolean = false

    data class AiCall(
        val id: Long,
        /** chat | memory | about_you | ambient | rebuild | test … */
        val job: String,
        val target: String,
        val model: String?,
        val startedAt: Long,
        val request: String,
        val response: String = "",
        val reasoning: String = "",
        val endedAt: Long? = null,
        /** ok | error | rate_limited | offline | cancelled | streaming */
        val outcome: String = "streaming",
        val error: String? = null,
    ) {
        val ms: Long? get() = endedAt?.let { it - startedAt }
    }

    data class Event(val id: Long, val at: Long, val category: String, val message: String, val detail: String? = null)

    private const val MAX_CALLS = 60
    private const val MAX_EVENTS = 400
    private const val MAX_BODY = 96_000
    private val seq = AtomicLong(0)
    private val calls = ArrayDeque<AiCall>()
    private val events = ArrayDeque<Event>()

    private val _calls = MutableStateFlow<List<AiCall>>(emptyList())
    val callsFlow: StateFlow<List<AiCall>> = _calls.asStateFlow()
    private val _events = MutableStateFlow<List<Event>>(emptyList())
    val eventsFlow: StateFlow<List<Event>> = _events.asStateFlow()

    fun startCall(job: String, target: String, model: String?, request: String): Long {
        if (!enabled) return -1
        val id = seq.incrementAndGet()
        synchronized(calls) {
            calls.addLast(AiCall(id, job, target, model, System.currentTimeMillis(), request.take(MAX_BODY)))
            while (calls.size > MAX_CALLS) calls.removeFirst()
        }
        publishCalls()
        return id
    }

    /** Streaming text per call, appended in place (copying the whole string per token was quadratic). */
    private class Buffers { val response = StringBuilder(); val reasoning = StringBuilder() }
    private val buffers = HashMap<Long, Buffers>()

    fun appendResponse(id: Long, text: String, reasoning: Boolean = false) {
        if (id < 0) return
        synchronized(calls) {
            val b = buffers.getOrPut(id) { Buffers() }
            val sb = if (reasoning) b.reasoning else b.response
            if (sb.length < MAX_BODY) sb.append(text, 0, minOf(text.length, MAX_BODY - sb.length))
        }
        // Published on finish; streaming deltas would be too chatty.
    }

    fun finishCall(id: Long, outcome: String, error: String? = null) {
        if (id < 0) return
        synchronized(calls) {
            val b = buffers.remove(id)
            val i = calls.indexOfFirst { it.id == id }
            if (i >= 0) calls[i] = calls[i].copy(
                endedAt = System.currentTimeMillis(), outcome = outcome, error = error?.take(2_000),
                response = b?.response?.toString() ?: calls[i].response,
                reasoning = b?.reasoning?.toString() ?: calls[i].reasoning,
            )
            // A call that never finished (process killed mid-stream) mustn't keep its buffer forever.
            if (buffers.size > MAX_CALLS) buffers.keys.sorted().take(buffers.size - MAX_CALLS).forEach { buffers.remove(it) }
        }
        publishCalls()
    }

    /** A background job, reminder or memory change. [category]: job | reminder | memory | ambient | notification | update | error. */
    fun event(category: String, message: String, detail: String? = null) {
        if (!enabled) return
        synchronized(events) {
            events.addLast(Event(seq.incrementAndGet(), System.currentTimeMillis(), category, message.take(300), detail?.take(8_000)))
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
        _events.value = synchronized(events) { events.toList().asReversed() }
    }

    fun clear() {
        synchronized(calls) { calls.clear(); buffers.clear() }
        synchronized(events) { events.clear() }
        publishCalls()
        _events.value = emptyList()
    }

    private fun publishCalls() {
        _calls.value = synchronized(calls) { calls.toList().asReversed() }
    }

    private val prettyJson = kotlinx.serialization.json.Json { prettyPrint = true }

    /** Pretty-prints a JSON body for display; returns it unchanged when it isn't JSON. */
    fun pretty(body: String): String = try {
        val el = kotlinx.serialization.json.Json.parseToJsonElement(body)
        prettyJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), el)
    } catch (_: Exception) { body }
}
