// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.provider

import com.anchor.core.voice.ModelAssetKind
import com.anchor.core.voice.ModelCatalog
import com.anchor.core.voice.ModelCatalog.LlmFamily
import com.anchor.core.voice.ModelCatalog.RepoFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLlmTest {

    private val qwenRepo = listOf(
        RepoFile(".gitattributes", 2_240),
        RepoFile("Qwen2.5-1.5B-Instruct_multi-prefill-seq_f32_ekv4096.litertlm", 6_180_000_000),
        RepoFile("Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task", 1_600_000_000),
        RepoFile("Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm", 1_600_000_000),
        RepoFile("Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task", 1_600_000_000),
        RepoFile("README.md", 8_820),
    )

    @Test fun `picker takes the int8 4096 litertlm under the cap`() {
        val src = ModelCatalog.LLM_QWEN_1_5B.source as ModelCatalog.Source.HuggingFacePick
        assertEquals("Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm", ModelCatalog.pick(src, qwenRepo)?.path)
    }

    @Test fun `picker falls back down the preference list and skips chip builds`() {
        val src = ModelCatalog.Source.HuggingFacePick("x/y", maxBytes = 3_000_000_000)
        val files = listOf(
            RepoFile("m_q8_ekv4096_sm8750.litertlm", 1_000_000_000),
            RepoFile("m_q8_ekv1280.litertlm", 1_100_000_000),
            RepoFile("model.litertlm", 900_000_000),
        )
        assertEquals("m_q8_ekv1280.litertlm", ModelCatalog.pick(src, files)?.path)
        assertEquals("model.litertlm", ModelCatalog.pick(src, files.drop(1).drop(1))?.path)
    }

    @Test fun `picker returns null when nothing fits`() {
        val src = ModelCatalog.Source.HuggingFacePick("x/y", maxBytes = 1_000)
        assertNull(ModelCatalog.pick(src, qwenRepo))
        assertNull(ModelCatalog.pick(ModelCatalog.Source.HuggingFacePick("x/y", maxBytes = 9_000_000_000), listOf(RepoFile("a.task", 5))))
    }

    @Test fun `every llm entry is complete`() {
        val llms = ModelCatalog.ALL.filter { it.kind == ModelAssetKind.LLM }
        assertTrue(llms.size >= 4)
        for (e in llms) {
            assertTrue(e.id, e.llm != null)
            assertTrue(e.id, e.source is ModelCatalog.Source.HuggingFacePick)
            assertEquals(e.id, listOf(ModelCatalog.LLM_FILE), e.requiredFiles)
            if (!e.runnable) assertTrue(e.id, !e.note.isNullOrBlank())
        }
        assertEquals(llms.size, llms.map { it.installDir }.toSet().size)
    }

    private val wire = """{"model":"m","messages":[
        {"role":"system","content":"You are Mine."},
        {"role":"user","content":"hi"},
        {"role":"assistant","content":"<think>hmm</think>Hello!"},
        {"role":"user","content":[{"type":"text","text":"remind me"}]}]}"""

    @Test fun `qwen gets chatml`() {
        val r = LocalPromptFormat.format(LlmFamily.QWEN_CHATML, wire, 4096)
        assertTrue(r.text.startsWith("<|im_start|>system\nYou are Mine.<|im_end|>\n<|im_start|>user\nhi<|im_end|>\n"))
        assertTrue(r.text.contains("<|im_start|>user\nremind me<|im_end|>\n"))
        assertTrue(r.text.endsWith("<|im_start|>assistant\n"))
        assertFalse(r.startsInThink)
    }

    @Test fun `deepseek folds the system prompt and opens thinking`() {
        val r = LocalPromptFormat.format(LlmFamily.DEEPSEEK_R1, wire, 4096)
        assertTrue(r.text.startsWith("<｜begin▁of▁sentence｜><｜User｜>You are Mine.\n\nhi<｜Assistant｜>Hello!<｜end▁of▁sentence｜>"))
        assertTrue(r.text.endsWith("<｜User｜>remind me<｜Assistant｜><think>\n"))
        assertTrue(r.startsInThink)
    }

    @Test fun `phi and gemma templates`() {
        val phi = LocalPromptFormat.format(LlmFamily.PHI4, wire, 4096).text
        assertTrue(phi.startsWith("<|system|>You are Mine.<|end|><|user|>hi<|end|><|assistant|>"))
        assertTrue(phi.endsWith("<|user|>remind me<|end|><|assistant|>"))
        val gemma = LocalPromptFormat.format(LlmFamily.GEMMA, wire, 4096).text
        assertTrue(gemma.startsWith("<start_of_turn>user\nYou are Mine.\n\nhi<end_of_turn>\n<start_of_turn>model\n"))
        assertTrue(gemma.endsWith("<start_of_turn>model\n"))
    }

    @Test fun `plain text becomes one user turn`() {
        val r = LocalPromptFormat.format(LlmFamily.QWEN_CHATML, "just text", 4096)
        assertEquals("<|im_start|>user\njust text<|im_end|>\n<|im_start|>assistant\n", r.text)
    }

    @Test fun `long prompts are cut to fit and keep the latest message`() {
        val sys = "RULES " + "x".repeat(40_000) + " NOW-BLOCK"
        val msgs = listOf(LocalPromptFormat.Msg("system", sys)) +
            (1..50).flatMap { listOf(LocalPromptFormat.Msg("user", "u$it " + "y".repeat(500)), LocalPromptFormat.Msg("assistant", "a$it")) } +
            LocalPromptFormat.Msg("user", "latest question")
        val fitted = LocalPromptFormat.fit(msgs, 9_000)
        assertTrue(fitted.sumOf { it.content.length } <= 9_000)
        val s = fitted.first()
        assertEquals("system", s.role)
        assertTrue(s.content.startsWith("RULES"))
        assertTrue(s.content.endsWith("NOW-BLOCK"))
        assertEquals("latest question", fitted.last().content)
        assertEquals("user", fitted[1].role)
    }

    @Test fun `filter splits thinking across chunk boundaries`() {
        val f = LocalOutputFilter(startsInThink = true, stops = LocalPromptFormat.stopMarkers(LlmFamily.DEEPSEEK_R1))
        val outs = listOf("Let me ", "think.</th", "ink>\n\nHi ", "there<｜end▁of", "▁sentence｜>junk").map { f.push(it) } + f.finish()
        assertEquals("Hi there", outs.joinToString("") { it.reply })
        assertEquals("Let me think.", outs.joinToString("") { it.reasoning })
        assertTrue(f.stoppedEarly)
    }

    @Test fun `filter handles inline think and stop markers`() {
        val f = LocalOutputFilter(startsInThink = false, stops = LocalPromptFormat.stopMarkers(LlmFamily.QWEN_CHATML))
        val outs = listOf("<thi", "nk>a</think>Answer", " done<|im", "_end|>more").map { f.push(it) } + f.finish()
        assertEquals("Answer done", outs.joinToString("") { it.reply })
        assertEquals("a", outs.joinToString("") { it.reasoning })
    }

    @Test fun `thinking that never closes becomes the reply`() {
        val f = LocalOutputFilter(startsInThink = true, stops = emptyList())
        f.push("only thoughts")
        val end = f.finish()
        assertEquals("only thoughts", end.reply)
    }

    @Test fun `a lone less-than sign is not swallowed`() {
        val f = LocalOutputFilter(startsInThink = false, stops = LocalPromptFormat.stopMarkers(LlmFamily.PHI4))
        val outs = listOf("3 <", " 5 and <", "b>").map { f.push(it) } + f.finish()
        assertEquals("3 < 5 and <b>", outs.joinToString("") { it.reply })
    }
}
