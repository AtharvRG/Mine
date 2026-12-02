// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What Mine did while it worked on a reply: the model's own reasoning (when the provider sends
 * it, as `reasoning_content` / `reasoning` or `<think>` tags) and the steps it took (memory
 * lookups, web searches with the sites read, changes saved). Shown above the reply, collapsed to
 * one line once it's done; nothing at all when the turn had neither.
 */
@Serializable
data class ThinkStep(
    /** memory | web | save | link | wakeup | note */
    val kind: String,
    val label: String,
    val detail: String? = null,
    val sites: List<String> = emptyList(),
)

@Serializable
data class ThinkingTrace(
    val text: String = "",
    val steps: List<ThinkStep> = emptyList(),
    val startedAt: Long = 0L,
    val endedAt: Long? = null,
) {
    val isEmpty: Boolean get() = text.isBlank() && steps.isEmpty()
    val seconds: Int? get() = endedAt?.let { ((it - startedAt) / 1000L).toInt().coerceAtLeast(1) }

    fun encode(): String = JSON.encodeToString(serializer(), this.copy(text = text.take(MAX_TEXT)))

    companion object {
        const val MAX_TEXT = 24_000
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun decode(raw: String?): ThinkingTrace? =
            raw?.takeIf { it.isNotBlank() }?.let { runCatching { JSON.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** The in-progress trace for the turn answering [causeMsgId]. */
data class LiveThinking(val causeMsgId: String, val trace: ThinkingTrace)

/**
 * Splits `<think>…</think>` out of streamed content. Some models put their reasoning inline
 * instead of in a separate field; it must not reach the envelope parser or the bubble. Tags may
 * arrive split across chunks, so a possible partial tag at the end of a chunk is held back.
 */
class ThinkSplitter {
    private val pending = StringBuilder()
    private var inThink = false
    val thinking = StringBuilder()

    /** Feeds one chunk; returns the visible part (may be empty). */
    fun feed(chunk: String): String {
        pending.append(chunk)
        val out = StringBuilder()
        while (true) {
            val tag = if (inThink) CLOSE else OPEN
            val idx = pending.indexOf(tag)
            if (idx >= 0) {
                (if (inThink) thinking else out).append(pending, 0, idx)
                pending.delete(0, idx + tag.length)
                inThink = !inThink
                continue
            }
            val keep = partialSuffix(pending, tag)
            (if (inThink) thinking else out).append(pending, 0, pending.length - keep)
            pending.delete(0, pending.length - keep)
            break
        }
        return out.toString()
    }

    /** End of stream: whatever was held back. */
    fun flush(): String {
        val rest = pending.toString()
        pending.clear()
        return if (inThink) { thinking.append(rest); "" } else rest
    }

    fun reset() {
        pending.clear(); thinking.clear(); inThink = false
    }

    private fun partialSuffix(buf: StringBuilder, tag: String): Int {
        val max = minOf(tag.length - 1, buf.length)
        for (n in max downTo 1) if (buf.endsWith(tag.substring(0, n))) return n
        return 0
    }

    private companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"
    }
}

/** Builds a [ThinkingTrace] across the loops of one turn. */
class ThinkingRecorder(private val startedAt: Long) {
    private val reasoning = StringBuilder()
    private val steps = mutableListOf<ThinkStep>()

    fun reasoning(text: String) { if (reasoning.length < ThinkingTrace.MAX_TEXT) reasoning.append(text) }
    fun step(s: ThinkStep) { if (steps.size < 30) steps += s }
    fun snapshot(endedAt: Long? = null): ThinkingTrace = ThinkingTrace(reasoning.toString().trim(), steps.toList(), startedAt, endedAt)
    val isEmpty: Boolean get() = reasoning.isBlank() && steps.isEmpty()

    companion object {
        private val SITE = Regex("""https?://(?:www\.)?([A-Za-z0-9.-]+\.[A-Za-z]{2,})""")

        /** Distinct site names in a web-search result, in order. */
        fun sitesIn(text: String): List<String> = SITE.findAll(text).map { it.groupValues[1].lowercase() }.distinct().take(8).toList()
    }
}
