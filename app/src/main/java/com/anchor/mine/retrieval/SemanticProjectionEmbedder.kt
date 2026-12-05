// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.retrieval

import com.anchor.core.retrieval.Embedder
import com.anchor.core.retrieval.QuantVector
import com.anchor.core.retrieval.SemanticProjection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Zero-weight deterministic fallback embedder used only until an on-device ONNX embedder
 * (default: IBM Granite Embedding R2 via [OnnxEmbedder]) is downloaded or staged (D-078).
 *
 * Uses [SemanticProjection] (256-dim signed int8 projection) and keeps the `"hash-projection-v1"`
 * vector version tag so existing offline vectors remain comparable without forcing an unnecessary
 * re-index before Granite R2 weights are installed.
 */
class SemanticProjectionEmbedder : Embedder, java.io.Closeable {

    companion object {
        const val HASH_VERSION = "hash-projection-v1"

        fun quantizeFloats(floats: FloatArray, targetDim: Int = 256): QuantVector {
            return SemanticProjection.quantizeFloats(floats, targetDim)
        }

        fun generateDeterministicVector(text: String, targetDim: Int = 256): QuantVector {
            return generateSemanticVector(text, targetDim)
        }

        fun generateSemanticVector(text: String, targetDim: Int = 256): QuantVector {
            return SemanticProjection.projectSemanticVector(text, targetDim)
        }
    }

    override val version: String = HASH_VERSION
    override val dim: Int = 256

    override suspend fun embed(texts: List<String>, kind: Embedder.Kind): List<QuantVector> =
        withContext(Dispatchers.Default) {
            if (texts.isEmpty()) return@withContext emptyList()
            val prefix = when (kind) {
                Embedder.Kind.DOCUMENT -> "task: search result | "
                Embedder.Kind.QUERY -> "task: search query | "
            }
            texts.map { text ->
                generateDeterministicVector("$prefix${text.trim()}", dim)
            }
        }

    override fun close() {
        // No-op: zero-alloc deterministic projection.
    }
}
