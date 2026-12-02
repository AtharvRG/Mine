// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.provider

import com.anchor.core.provider.ReasoningControl.Mode
import com.anchor.core.provider.ReasoningControl.Style
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReasoningControlTest {

    @Test fun `each Nemotron family gets its own switch`() {
        assertEquals(Style.DETAILED_THINKING, ReasoningControl.styleFor("nvidia/llama-3.1-nemotron-nano-8b-v1"))
        assertEquals(Style.DETAILED_THINKING, ReasoningControl.styleFor("nvidia/llama-3.3-nemotron-super-49b-v1"))
        assertEquals(Style.DETAILED_THINKING, ReasoningControl.styleFor("nvidia/llama-3.1-nemotron-ultra-253b-v1"))
        assertEquals(Style.DETAILED_THINKING, ReasoningControl.styleFor("nvidia/llama-3.1-nemotron-nano-4b-v1.1"))
        assertEquals(Style.SLASH_THINK, ReasoningControl.styleFor("nvidia/llama-3.3-nemotron-super-49b-v1.5"))
        assertEquals(Style.SLASH_THINK, ReasoningControl.styleFor("nvidia/llama-3_3-nemotron-super-49b-v1_5"))
        assertEquals(Style.SLASH_THINK, ReasoningControl.styleFor("nvidia/nvidia-nemotron-nano-9b-v2"))
        assertEquals(Style.SLASH_THINK, ReasoningControl.styleFor("nvidia/nemotron-3-super-120b-a12b"))
        assertEquals(Style.TEMPLATE_KWARG, ReasoningControl.styleFor("nvidia/nemotron-3-nano-30b-a3b"))
        assertEquals(Style.NONE, ReasoningControl.styleFor("nvidia/llama-3.1-nemotron-70b-instruct"))
        assertEquals(Style.NONE, ReasoningControl.styleFor("meta/llama-3.3-70b-instruct"))
        assertEquals(Style.NONE, ReasoningControl.styleFor(null))
    }

    private val prompt = """{"model":"nvidia/llama-3.3-nemotron-super-49b-v1","messages":[{"role":"system","content":"You are Mine."},{"role":"user","content":"hi"}],"stream":true}"""
    private fun parse(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun `default changes nothing, and unknown models are left alone`() {
        assertEquals(prompt, ReasoningControl.apply(prompt, null, Mode.DEFAULT))
        val other = prompt.replace("nvidia/llama-3.3-nemotron-super-49b-v1", "gpt-4o-mini")
        assertEquals(other, ReasoningControl.apply(other, null, Mode.ON))
        assertEquals("not json", ReasoningControl.apply("not json", "nvidia/nvidia-nemotron-nano-9b-v2", Mode.ON))
    }

    @Test fun `v1 models get detailed thinking at the start of the first system message`() {
        val out = parse(ReasoningControl.apply(prompt, null, Mode.ON))
        val first = out["messages"]!!.jsonArray[0].jsonObject
        assertEquals("system", first["role"]!!.jsonPrimitive.content)
        assertEquals("detailed thinking on\n\nYou are Mine.", first["content"]!!.jsonPrimitive.content)
        // Switching again replaces the directive rather than stacking it.
        val off = parse(ReasoningControl.apply(out.toString(), null, Mode.OFF))
        assertEquals("detailed thinking off\n\nYou are Mine.", off["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals(true, off["stream"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test fun `v1_5 and v2 models get a slash directive at the end`() {
        val out = parse(ReasoningControl.apply(prompt, "nvidia/nvidia-nemotron-nano-9b-v2", Mode.OFF))
        assertEquals("You are Mine.\n\n/no_think", out["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
        val noSys = """{"messages":[{"role":"user","content":"hi"}]}"""
        val added = parse(ReasoningControl.apply(noSys, "nvidia/llama-3.3-nemotron-super-49b-v1.5", Mode.ON))
        assertEquals("/think", added["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test fun `nemotron 3 nano gets chat template kwargs`() {
        val out = parse(ReasoningControl.apply(prompt, "nvidia/nemotron-3-nano-30b-a3b", Mode.OFF))
        assertEquals("false", out["chat_template_kwargs"]!!.jsonObject["enable_thinking"]!!.jsonPrimitive.content)
        assertTrue(out["messages"].toString().contains("You are Mine."))
    }

    @Test fun `setting keys are per model and lower-cased`() {
        assertEquals("provider.reasoning.nvidia/nvidia-nemotron-nano-9b-v2", ReasoningControl.key(" NVIDIA/nvidia-nemotron-nano-9B-v2 "))
        assertEquals(Mode.ON, Mode.fromWire("on"))
        assertEquals(Mode.DEFAULT, Mode.fromWire(null))
    }
}
