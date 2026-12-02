// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.retrieval

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.anchor.core.retrieval.Embedder
import com.anchor.core.retrieval.HfTokenizer
import com.anchor.core.retrieval.QuantVector
import com.anchor.core.retrieval.SemanticProjection
import com.anchor.core.voice.ModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * A downloaded sentence-embedding model (IBM Granite R2, MiniLM, BGE…) run with ONNX Runtime.
 * Tokenizes with the model's own `tokenizer.json` ([HfTokenizer]), pools the last hidden state
 * (CLS or mean, per the model card), L2-normalises, and stores int8 at the model's native size.
 */
class OnnxEmbedder(private val entry: ModelCatalog.Entry, dir: File) : Embedder, Closeable {
    private val spec = entry.embed ?: error("${entry.id} is not an embedding model")
    private val env: OrtEnvironment = com.anchor.mine.retrieval.OrtRuntime.environment()
    private val session: OrtSession
    private val tokenizer: HfTokenizer = HfTokenizer.fromJson(File(dir, "tokenizer.json").readText())
    private val lock = Any()

    private val needsInputIds: Boolean
    private val needsAttentionMask: Boolean
    private val needsTokenTypeIds: Boolean
    private val needsPositionIds: Boolean
    private val sentenceOutputName: String?
    @Volatile private var supportsBatching = true

    init {
        val opts = com.anchor.mine.retrieval.OrtRuntime.createSessionOptions()
        // From a path, so ONNX Runtime finds the external weights file (.onnx_data) beside it.
        session = try {
            env.createSession(File(dir, spec.onnxFile).absolutePath, opts)
        } finally {
            runCatching { opts.close() }
        }
        val inNames = session.inputNames
        needsInputIds = "input_ids" in inNames
        needsAttentionMask = "attention_mask" in inNames
        needsTokenTypeIds = "token_type_ids" in inNames
        needsPositionIds = "position_ids" in inNames
        sentenceOutputName = session.outputNames.firstOrNull { it == "sentence_embedding" }
    }

    override val version: String = ModelCatalog.embedVersion(entry)
    override val dim: Int = spec.dim

    override suspend fun embed(texts: List<String>, kind: Embedder.Kind): List<QuantVector> = withContext(Dispatchers.Default) {
        if (texts.isEmpty()) return@withContext emptyList()
        val prefix = if (kind == Embedder.Kind.QUERY) spec.queryPrefix else spec.documentPrefix
        val encoded = Array(texts.size) { i -> tokenizer.encode(prefix + texts[i].trim(), spec.maxTokens) }
        val out = ArrayList<QuantVector>(texts.size)
        var offset = 0
        while (offset < encoded.size) {
            val end = if (supportsBatching) minOf(encoded.size, offset + MAX_BATCH) else offset + 1
            val vectors = embedBatch(encoded, offset, end)
            for (v in vectors) {
                out.add(SemanticProjection.quantizeFloats(v, spec.dim))
            }
            offset = end
        }
        out
    }

    private fun embedBatch(encoded: Array<HfTokenizer.Encoding>, start: Int, end: Int): List<FloatArray> {
        val batch = end - start
        if (batch <= 0) return emptyList()
        if (batch == 1) return listOf(runChunk(encoded, start, 1)[0])
        return try {
            runChunk(encoded, start, batch)
        } catch (_: Throwable) {
            // Some third-party exports lock batch=1 statically; disable batching permanently and run 1x1.
            supportsBatching = false
            List(batch) { idx -> runChunk(encoded, start + idx, 1)[0] }
        }
    }

    private fun runChunk(encoded: Array<HfTokenizer.Encoding>, start: Int, batch: Int): List<FloatArray> = synchronized(lock) {
        var maxLen = 1
        for (b in 0 until batch) {
            val s = encoded[start + b].size
            if (s > maxLen) maxLen = s
        }
        val total = batch * maxLen
        val padId = tokenizer.padId.toLong()
        val shape = longArrayOf(batch.toLong(), maxLen.toLong())
        val inputs = HashMap<String, OnnxTensor>(4)
        try {
            if (needsInputIds) {
                val buf = LongArray(total) { padId }
                for (b in 0 until batch) {
                    val ids = encoded[start + b].ids
                    val rowOff = b * maxLen
                    for (t in ids.indices) buf[rowOff + t] = ids[t].toLong()
                }
                inputs["input_ids"] = OnnxTensor.createTensor(env, LongBuffer.wrap(buf), shape)
            }
            if (needsAttentionMask) {
                val buf = LongArray(total)
                for (b in 0 until batch) {
                    val mask = encoded[start + b].attentionMask
                    val rowOff = b * maxLen
                    for (t in mask.indices) buf[rowOff + t] = mask[t].toLong()
                }
                inputs["attention_mask"] = OnnxTensor.createTensor(env, LongBuffer.wrap(buf), shape)
            }
            if (needsTokenTypeIds) {
                inputs["token_type_ids"] = OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(total)), shape)
            }
            if (needsPositionIds) {
                val buf = LongArray(total)
                for (b in 0 until batch) {
                    val rowOff = b * maxLen
                    for (t in 0 until maxLen) buf[rowOff + t] = t.toLong()
                }
                inputs["position_ids"] = OnnxTensor.createTensor(env, LongBuffer.wrap(buf), shape)
            }
            session.run(inputs).use { result ->
                val out = (if (sentenceOutputName != null) result.get(sentenceOutputName).orElse(null) else null) ?: result.get(0)
                val value = out.value
                require(value is Array<*> && value.size == batch) { "Unexpected batch output shape" }
                return@synchronized List(batch) { b ->
                    @Suppress("UNCHECKED_CAST")
                    val raw = when (val row = value[b]) {
                        is FloatArray -> row // [batch, dim]
                        is Array<*> -> pool(row as Array<FloatArray>, encoded[start + b].attentionMask) // [batch, seq, dim]
                        else -> error("Unexpected output shape")
                    }
                    l2(raw)
                }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun pool(hidden: Array<FloatArray>, mask: IntArray): FloatArray = when (spec.pooling) {
        ModelCatalog.Pooling.CLS -> hidden[0].copyOf()
        ModelCatalog.Pooling.MEAN -> {
            val d = hidden[0].size
            val sum = FloatArray(d)
            var count = 0
            val activeLen = minOf(hidden.size, mask.size)
            for (t in 0 until activeLen) {
                if (mask[t] == 1) {
                    val tok = hidden[t]
                    for (i in 0 until d) sum[i] += tok[i]
                    count++
                }
            }
            if (count > 0) {
                val inv = 1f / count
                for (i in 0 until d) sum[i] *= inv
            }
            sum
        }
    }

    companion object {
        private const val MAX_BATCH = 8
    }

    private fun l2(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val norm = sqrt(s).toFloat().coerceAtLeast(1e-12f)
        return FloatArray(v.size) { v[it] / norm }
    }

    override fun close() {
        runCatching { session.close() }
    }
}

// SwitchableEmbedder moved to SwitchableEmbedder.kt.
