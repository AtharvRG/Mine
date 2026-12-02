// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.provider

import com.anchor.core.voice.ModelCatalog.LlmFamily
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Prompt formatting for on-device chat models (Phase 5b).
 *
 * LiteRT-LM's session API takes raw text, so the chat template is applied here, per model family.
 * The cloud prompt (OpenAI wire JSON) is far bigger than a phone model's 4096-token cache, so it is
 * cut to fit: the start and end of the system prompt, then the newest turns that still fit, always
 * keeping the latest user message. Anything that isn't wire JSON is sent as one user turn.
 */
object LocalPromptFormat {

    data class Msg(val role: String, val content: String)

    /** What to send, and whether the model's reply starts inside a `<think>` block. */
    data class Rendered(val text: String, val startsInThink: Boolean)

    /** Rough characters per token for English text with these tokenizers; on the safe side. */
    private const val CHARS_PER_TOKEN = 3.0
    /** Tokens kept free for the reply (and for the template's own tokens). */
    const val REPLY_RESERVE_TOKENS = 900
    private const val CUT = "\n…\n"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun format(family: LlmFamily, rawPrompt: String, contextTokens: Int): Rendered {
        val msgs = parse(rawPrompt) ?: listOf(Msg("user", rawPrompt.trim()))
        val budget = ((contextTokens - REPLY_RESERVE_TOKENS).coerceAtLeast(256) * CHARS_PER_TOKEN).toInt()
        return render(family, fit(msgs, budget))
    }

    /** Messages from OpenAI wire JSON; null when [raw] isn't that. Content arrays are joined. */
    fun parse(raw: String): List<Msg>? = runCatching {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return null
        val arr = json.parseToJsonElement(trimmed).jsonObject["messages"] as? JsonArray ?: return null
        arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val role = (o["role"] as? JsonPrimitive)?.contentOrNull ?: "user"
            val content = when (val c = o["content"]) {
                is JsonPrimitive -> c.contentOrNull.orEmpty()
                is JsonArray -> c.mapNotNull { part ->
                    (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: (part as? JsonPrimitive)?.contentOrNull
                }.joinToString("\n")
                else -> ""
            }
            Msg(normalRole(role), content)
        }.filter { it.content.isNotBlank() }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun normalRole(role: String) = when (role.lowercase()) {
        "system", "developer" -> "system"
        "assistant", "model" -> "assistant"
        else -> "user" // user, tool, function: the model sees them as things said to it
    }

    /** Fits [msgs] into [budget] characters. Public for tests. */
    fun fit(msgs: List<Msg>, budget: Int): List<Msg> {
        val system = msgs.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val turns = msgs.filter { it.role != "system" }
        val sysBudget = if (system.isEmpty()) 0 else minOf(system.length, (budget * 0.45).toInt())
        val sys = squeeze(system, sysBudget)
        var left = budget - sys.length
        val kept = ArrayDeque<Msg>()
        for (m in turns.asReversed()) {
            if (kept.isEmpty()) {
                // The latest message always goes in; when too long, its end is what matters.
                val c = if (m.content.length > left) "…" + m.content.takeLast((left - 1).coerceAtLeast(200)) else m.content
                kept.addFirst(m.copy(content = c)); left -= c.length
                continue
            }
            if (m.content.length > left) break
            kept.addFirst(m); left -= m.content.length
        }
        // Templates need the conversation to start with the user.
        while (kept.size > 1 && kept.first().role == "assistant") kept.removeFirst()
        return buildList {
            if (sys.isNotBlank()) add(Msg("system", sys))
            addAll(kept)
        }
    }

    /** Keeps the start (persona, rules) and the end (the "now" block, the ask) of [text]. */
    private fun squeeze(text: String, max: Int): String {
        if (text.length <= max) return text
        if (max <= CUT.length + 20) return text.take(max)
        val head = ((max - CUT.length) * 0.6).toInt()
        val tail = max - CUT.length - head
        return text.take(head) + CUT + text.takeLast(tail)
    }

    fun render(family: LlmFamily, msgs: List<Msg>): Rendered {
        val system = msgs.firstOrNull { it.role == "system" }?.content
        val turns = msgs.filter { it.role != "system" }
        return when (family) {
            LlmFamily.QWEN_CHATML -> Rendered(buildString {
                if (system != null) append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
                for (m in turns) append("<|im_start|>").append(m.role).append('\n').append(m.content).append("<|im_end|>\n")
                append("<|im_start|>assistant\n")
            }, startsInThink = false)

            // DeepSeek advises no system turn: its text goes at the top of the first user turn.
            LlmFamily.DEEPSEEK_R1 -> Rendered(buildString {
                append("<｜begin▁of▁sentence｜>")
                turns.forEachIndexed { i, m ->
                    val c = if (i == 0 && system != null) system + "\n\n" + m.content else m.content
                    if (m.role == "assistant") append("<｜Assistant｜>").append(stripThink(c)).append("<｜end▁of▁sentence｜>")
                    else append("<｜User｜>").append(c)
                }
                append("<｜Assistant｜><think>\n")
            }, startsInThink = true)

            LlmFamily.PHI4 -> Rendered(buildString {
                if (system != null) append("<|system|>").append(system).append("<|end|>")
                for (m in turns) append(if (m.role == "assistant") "<|assistant|>" else "<|user|>").append(m.content).append("<|end|>")
                append("<|assistant|>")
            }, startsInThink = false)

            // Gemma has no system role either.
            LlmFamily.GEMMA -> Rendered(buildString {
                turns.forEachIndexed { i, m ->
                    val c = if (i == 0 && system != null) system + "\n\n" + m.content else m.content
                    append("<start_of_turn>").append(if (m.role == "assistant") "model" else "user").append('\n').append(c).append("<end_of_turn>\n")
                }
                append("<start_of_turn>model\n")
            }, startsInThink = false)
        }
    }

    /** Earlier answers from a thinking model go back without their reasoning. */
    fun stripThink(text: String): String = text.replace(Regex("(?s)<think>.*?</think>"), "").trim()

    /** End-of-turn markers that sometimes leak into the text; output stops at the first one. */
    fun stopMarkers(family: LlmFamily): List<String> = when (family) {
        LlmFamily.QWEN_CHATML -> listOf("<|im_end|>", "<|im_start|>", "<|endoftext|>")
        LlmFamily.DEEPSEEK_R1 -> listOf("<｜end▁of▁sentence｜>", "<｜User｜>", "<|im_end|>", "<|endoftext|>")
        LlmFamily.PHI4 -> listOf("<|end|>", "<|user|>", "<|endoftext|>")
        LlmFamily.GEMMA -> listOf("<end_of_turn>", "<start_of_turn>")
    }
}

/**
 * Splits a streamed local reply into the answer and the reasoning, across chunk boundaries:
 * `<think>…</think>` goes to reasoning, and everything after a stop marker is dropped. A partial
 * tag at the end of a chunk is held back until the next one shows what it is.
 */
class LocalOutputFilter(startsInThink: Boolean, private val stops: List<String>) {

    data class Out(val reply: String = "", val reasoning: String = "") {
        val isEmpty get() = reply.isEmpty() && reasoning.isEmpty()
    }

    private var inThink = startsInThink
    private var stopped = false
    private val pending = StringBuilder()
    private val replySoFar = StringBuilder()
    private val reasoningSoFar = StringBuilder()

    val stoppedEarly: Boolean get() = stopped

    fun push(chunk: String): Out {
        if (stopped) return Out()
        pending.append(chunk)
        return drain(final = false)
    }

    /**
     * Flushes what is held back. When the model never closed its thinking (or wrote nothing but
     * thinking), the reasoning becomes the reply, so the user is never left with nothing.
     */
    fun finish(): Out {
        val out = if (stopped) Out() else drain(final = true)
        if (replySoFar.isBlank() && (reasoningSoFar.isNotBlank() || out.reasoning.isNotBlank())) {
            val all = (reasoningSoFar.toString() + out.reasoning).trim()
            return Out(reply = all, reasoning = out.reasoning)
        }
        return out
    }

    private fun drain(final: Boolean): Out {
        val reply = StringBuilder()
        val reasoning = StringBuilder()
        while (pending.isNotEmpty() && !stopped) {
            val s = pending.toString()
            val markers = buildList {
                addAll(stops.map { it to "stop" })
                add(if (inThink) "</think>" to "close" else "<think>" to "open")
                if (inThink) add("<think>" to "reopen")
            }
            val hit = markers.mapNotNull { (m, kind) -> s.indexOf(m).takeIf { it >= 0 }?.let { Triple(it, m, kind) } }.minByOrNull { it.first }
            if (hit != null) {
                val (at, m, kind) = hit
                (if (inThink) reasoning else reply).append(s, 0, at)
                pending.delete(0, at + m.length)
                when (kind) {
                    "stop" -> { stopped = true; pending.clear() }
                    "open" -> inThink = true
                    "close" -> inThink = false
                    else -> Unit // a second <think> inside thinking: drop the tag
                }
                continue
            }
            // No whole marker: keep back the longest tail that could still become one.
            val hold = if (final) 0 else markers.maxOf { (m, _) -> partialSuffix(s, m) }
            val emit = s.length - hold
            (if (inThink) reasoning else reply).append(s, 0, emit)
            pending.delete(0, emit)
            break
        }
        var r = reply.toString()
        // The answer after </think> usually starts with blank lines.
        if (replySoFar.isEmpty()) r = r.trimStart()
        replySoFar.append(r)
        reasoningSoFar.append(reasoning)
        return Out(r, reasoning.toString())
    }

    /** Length of the longest suffix of [s] that is a proper prefix of [marker]. */
    private fun partialSuffix(s: String, marker: String): Int {
        val max = minOf(s.length, marker.length - 1)
        for (n in max downTo 1) if (s.regionMatches(s.length - n, marker, 0, n)) return n
        return 0
    }
}
