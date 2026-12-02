// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ambient

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The listening verification panel: what happened to each stretch of conversation, stage by
 * stage. Never holds audio or words, only what happened, so it's safe to show and costs nothing.
 *
 * Heard → Matched you → Kept in memory (RAM) → Transcribed (on phone / sent to NVIDIA) →
 * Processed → Inbox items. Each stage is ok / failed / skipped with a short reason.
 */
object AmbientTrace {
    enum class Mark { OK, FAILED, SKIPPED, WAITING }

    data class Stage(val mark: Mark, val note: String? = null)

    data class Clip(
        val id: String,
        val at: Long,
        val seconds: Int,
        val userSegments: Int,
        val otherSegments: Int,
        val heard: Stage = Stage(Mark.OK),
        val matched: Stage = Stage(Mark.WAITING),
        val recorded: Stage = Stage(Mark.WAITING),
        val transcribed: Stage = Stage(Mark.WAITING),
        /** Audio left the phone (NVIDIA Whisper). SKIPPED = stayed on the phone. */
        val sent: Stage = Stage(Mark.WAITING),
        val processed: Stage = Stage(Mark.WAITING),
        val inboxItems: Int = 0,
    )

    private const val MAX = 50
    private val clips = ArrayDeque<Clip>()
    private val _flow = MutableStateFlow<List<Clip>>(emptyList())
    val flow: StateFlow<List<Clip>> = _flow.asStateFlow()

    /** Today's totals for the panel header. */
    data class Totals(val clips: Int = 0, val transcribed: Int = 0, val sentToCloud: Int = 0, val processed: Int = 0, val items: Int = 0, val dropped: Int = 0)
    private val _totals = MutableStateFlow(Totals())
    val totals: StateFlow<Totals> = _totals.asStateFlow()
    private var totalsDay = -1

    fun windowReady(id: String, startedAt: Long, endedAt: Long, userSegments: Int, otherSegments: Int) {
        val matched = if (userSegments > 0) Stage(Mark.OK, "$userSegments by you") else Stage(Mark.SKIPPED, "only other voices")
        put(
            Clip(
                id = id, at = startedAt, seconds = ((endedAt - startedAt) / 1000L).toInt().coerceAtLeast(1),
                userSegments = userSegments, otherSegments = otherSegments,
                matched = matched, recorded = Stage(Mark.OK, "in memory only"),
            )
        )
        bump { it.copy(clips = it.clips + 1) }
    }

    /** A stretch the gate threw away before transcription (nobody you, too short, a TV). */
    fun dropped(id: String, at: Long, reason: String) {
        put(Clip(id, at, 0, 0, 0, matched = Stage(Mark.SKIPPED, reason), recorded = Stage(Mark.SKIPPED, "discarded"),
            transcribed = Stage(Mark.SKIPPED), sent = Stage(Mark.SKIPPED), processed = Stage(Mark.SKIPPED)))
        bump { it.copy(dropped = it.dropped + 1) }
    }

    fun transcribed(id: String, route: String, ok: Boolean, note: String? = null) {
        val cloud = route == "nim_whisper"
        update(id) {
            it.copy(
                transcribed = Stage(if (ok) Mark.OK else Mark.FAILED, note ?: if (cloud) "NVIDIA Whisper" else "on this phone"),
                sent = if (cloud) Stage(Mark.OK, "audio sent to NVIDIA") else Stage(Mark.SKIPPED, "stayed on this phone"),
                processed = if (ok) it.processed else Stage(Mark.SKIPPED, "nothing to read"),
            )
        }
        bump { t -> t.copy(transcribed = t.transcribed + if (ok) 1 else 0, sentToCloud = t.sentToCloud + if (cloud) 1 else 0) }
    }

    fun processed(id: String, items: Int, note: String? = null) {
        update(id) { it.copy(processed = Stage(Mark.OK, note ?: if (items == 0) "no plans or promises" else null), inboxItems = items) }
        bump { it.copy(processed = it.processed + 1, items = it.items + items) }
    }

    fun processFailed(id: String, note: String) {
        update(id) { it.copy(processed = Stage(Mark.FAILED, note)) }
    }

    fun clear() {
        synchronized(clips) { clips.clear() }
        _flow.value = emptyList()
    }

    private fun put(c: Clip) {
        synchronized(clips) {
            clips.removeAll { it.id == c.id }
            clips.addLast(c)
            while (clips.size > MAX) clips.removeFirst()
            _flow.value = clips.toList().asReversed()
        }
        com.anchor.core.devlog.DevLog.event("ambient", "Clip ${c.seconds}s · you ${c.userSegments} / others ${c.otherSegments}")
    }

    private fun update(id: String, f: (Clip) -> Clip) {
        synchronized(clips) {
            val i = clips.indexOfFirst { it.id == id }
            if (i < 0) return
            clips[i] = f(clips[i])
            _flow.value = clips.toList().asReversed()
        }
    }

    private fun bump(f: (Totals) -> Totals) {
        val day = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
        if (day != totalsDay) { totalsDay = day; _totals.value = Totals() }
        _totals.value = f(_totals.value)
    }
}
