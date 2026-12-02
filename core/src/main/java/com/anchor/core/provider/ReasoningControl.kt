// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.provider

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Per-model "request reasoning" for NVIDIA NIM's Nemotron models, which each switch it differently:
 *
 * - Llama Nemotron v1 / v1.1 (`…-nemotron-nano-8b-v1`, `…-super-49b-v1`, `…-ultra-253b-v1`):
 *   the system prompt starts with `detailed thinking on` / `detailed thinking off`.
 * - Nemotron v1.5, Nano 9B/12B v2 and Nemotron 3 Super: `/think` / `/no_think` in the system prompt.
 * - Nemotron 3 Nano 30B and Nemotron 3.5: `chat_template_kwargs.enable_thinking`.
 *
 * [Mode.DEFAULT] leaves the request untouched, so a model Mine doesn't recognise never changes.
 */
object ReasoningControl {

    enum class Mode(val wire: String) {
        DEFAULT("default"), ON("on"), OFF("off");
        companion object { fun fromWire(v: String?) = entries.firstOrNull { it.wire == v } ?: DEFAULT }
    }

    enum class Style { DETAILED_THINKING, SLASH_THINK, TEMPLATE_KWARG, NONE }

    /** Setting key holding the mode for [model]. */
    fun key(model: String): String = "provider.reasoning." + model.trim().lowercase()

    fun styleFor(model: String?): Style {
        val m = model?.lowercase()?.trim() ?: return Style.NONE
        if ("nemotron" !in m) return Style.NONE
        return when {
            Regex("""nemotron-3(\.5)?-nano|nemotron-3\.5""").containsMatchIn(m) -> Style.TEMPLATE_KWARG
            Regex("""v1[._]5|nano-(9|12)b-v2|nemotron-3-super|nemotron-nano-12b-v2""").containsMatchIn(m) -> Style.SLASH_THINK
            Regex("""llama-3\.[13]-nemotron-(nano|super|ultra)-[\d.]+b-v1(\b|$|[^._\d])""").containsMatchIn(m) ||
                Regex("""nemotron-(nano|super|ultra)-[\d.]+b-v1(\.1)?$""").containsMatchIn(m) -> Style.DETAILED_THINKING
            else -> Style.NONE
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** [prompt] (OpenAI wire JSON) with reasoning switched for [model]; unchanged when it can't be. */
    fun apply(prompt: String, model: String?, mode: Mode): String {
        if (mode == Mode.DEFAULT) return prompt
        val root = runCatching { json.parseToJsonElement(prompt).jsonObject }.getOrNull() ?: return prompt
        val effectiveModel = model ?: (root["model"] as? JsonPrimitive)?.contentOrNull
        val on = mode == Mode.ON
        return when (styleFor(effectiveModel)) {
            Style.NONE -> prompt
            Style.TEMPLATE_KWARG -> {
                val kw = (root["chat_template_kwargs"] as? JsonObject).orEmpty() + ("enable_thinking" to JsonPrimitive(on))
                JsonObject(root + ("chat_template_kwargs" to JsonObject(kw))).toString()
            }
            Style.DETAILED_THINKING -> withSystem(root, if (on) "detailed thinking on" else "detailed thinking off", prefix = true)
            Style.SLASH_THINK -> withSystem(root, if (on) "/think" else "/no_think", prefix = false)
        }
    }

    /** Puts [directive] in the first system message (creating one at the front if there is none). */
    private fun withSystem(root: JsonObject, directive: String, prefix: Boolean): String {
        val msgs = (root["messages"] as? JsonArray)?.toMutableList() ?: return root.toString()
        val strip = Regex("""(?i)^\s*detailed thinking (on|off)\s*|\s*/(no_)?think\b""")
        val i = msgs.indexOfFirst { (it as? JsonObject)?.get("role")?.let { r -> (r as? JsonPrimitive)?.contentOrNull } == "system" }
        if (i < 0) {
            msgs.add(0, JsonObject(mapOf("role" to JsonPrimitive("system"), "content" to JsonPrimitive(directive))))
        } else {
            val m = msgs[i] as JsonObject
            val content = (m["content"] as? JsonPrimitive)?.contentOrNull ?: return root.toString()
            val clean = content.replace(strip, "").trim()
            val next = if (prefix) "$directive\n\n$clean" else "$clean\n\n$directive"
            msgs[i] = JsonObject(m + ("content" to JsonPrimitive(next.trim())))
            // The v1 models need it in the very first message.
            if (prefix && i != 0) { val sys = msgs.removeAt(i); msgs.add(0, sys) }
        }
        return JsonObject(root + ("messages" to JsonArray(msgs))).toString()
    }
}
