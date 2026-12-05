// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogDefaultEmbedderTest {

    @Test
    fun defaultEmbedder_isGraniteSmallR2FollowedByGraniteR2() {
        assertEquals(ModelCatalog.EMBED_GRANITE_SMALL_R2, ModelCatalog.DEFAULT_EMBEDDER)
        assertTrue(ModelCatalog.DEFAULT_EMBEDDER.recommended)
        assertEquals(
            listOf(ModelCatalog.EMBED_GRANITE_SMALL_R2, ModelCatalog.EMBED_GRANITE_R2),
            ModelCatalog.DEFAULT_EMBEDDER_CHAIN
        )
        assertEquals(384, ModelCatalog.DEFAULT_EMBEDDER.embed?.dim)
        assertEquals(ModelCatalog.Pooling.CLS, ModelCatalog.DEFAULT_EMBEDDER.embed?.pooling)
        assertEquals(ModelCatalog.TokenizerKind.BYTE_BPE, ModelCatalog.DEFAULT_EMBEDDER.embed?.tokenizer)
    }

    @Test
    fun catalog_hasZeroEmbeddingGemmaEntries() {
        for (entry in ModelCatalog.ALL) {
            assertFalse(
                "EmbeddingGemma must not appear in ModelCatalog: ${entry.id}",
                entry.id.contains("embeddinggemma", ignoreCase = true) ||
                    entry.id.contains("egemma", ignoreCase = true) ||
                    entry.name.contains("EmbeddingGemma", ignoreCase = true)
            )
        }
    }

    @Test
    fun selectDefaultEmbedder_prioritizesExplicitChoiceThenGraniteChain() {
        // Nothing installed -> null (falls back to SemanticProjectionEmbedder).
        assertNull(ModelCatalog.selectDefaultEmbedder(null) { false })

        // Unset choice picks Granite Small R2 over sibling and alternatives.
        val allInstalled = setOf(
            ModelCatalog.EMBED_MINILM.id,
            ModelCatalog.EMBED_GRANITE_R2.id,
            ModelCatalog.EMBED_GRANITE_SMALL_R2.id
        )
        assertEquals(
            ModelCatalog.EMBED_GRANITE_SMALL_R2,
            ModelCatalog.selectDefaultEmbedder(null) { it.id in allInstalled }
        )

        // When only base Granite R2 is installed, it acts as the default fallback in the chain.
        assertEquals(
            ModelCatalog.EMBED_GRANITE_R2,
            ModelCatalog.selectDefaultEmbedder("") { it.id == ModelCatalog.EMBED_GRANITE_R2.id }
        )

        // Explicit installed choice (e.g. MiniLM) is respected over Granite R2.
        assertEquals(
            ModelCatalog.EMBED_MINILM,
            ModelCatalog.selectDefaultEmbedder(ModelCatalog.EMBED_MINILM.id) { it.id in allInstalled }
        )

        // If explicit choice is missing on disk, fall back to installed Granite Small R2.
        assertEquals(
            ModelCatalog.EMBED_GRANITE_SMALL_R2,
            ModelCatalog.selectDefaultEmbedder(ModelCatalog.EMBED_MINILM.id) {
                it.id == ModelCatalog.EMBED_GRANITE_SMALL_R2.id
            }
        )

        // Non-Granite models without explicit selection do not auto-override Granite default chain.
        assertNull(
            ModelCatalog.selectDefaultEmbedder(null) { it.id == ModelCatalog.EMBED_MINILM.id }
        )

        // Blank/whitespace choice and non-embed catalog IDs fall back to the Granite default chain.
        assertEquals(
            ModelCatalog.EMBED_GRANITE_SMALL_R2,
            ModelCatalog.selectDefaultEmbedder("   ") { it.id in allInstalled }
        )
        assertEquals(
            ModelCatalog.EMBED_GRANITE_SMALL_R2,
            ModelCatalog.selectDefaultEmbedder(ModelCatalog.TTS_KOKORO.id) {
                it.id in allInstalled || it.id == ModelCatalog.TTS_KOKORO.id
            }
        )

        // Padded explicit embedder id and explicit base Granite R2 selection are honored when installed.
        assertEquals(
            ModelCatalog.EMBED_MINILM,
            ModelCatalog.selectDefaultEmbedder("  ${ModelCatalog.EMBED_MINILM.id} ") { it.id in allInstalled }
        )
        assertEquals(
            ModelCatalog.EMBED_GRANITE_R2,
            ModelCatalog.selectDefaultEmbedder(ModelCatalog.EMBED_GRANITE_R2.id) { it.id in allInstalled }
        )
    }
}
