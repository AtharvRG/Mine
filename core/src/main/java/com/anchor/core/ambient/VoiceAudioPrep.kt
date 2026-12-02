// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ambient

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * Pure-Kotlin PCM conditioning for speaker embedding extraction (CAM++ / DSP fallback).
 *
 * Phone microphones often carry subtle DC bias, gain differences across distances, and harsh step
 * discontinuities when Silero VAD segments are concatenated back-to-back. Conditioning removes DC
 * offset, brings low speaking volumes into a consistent headroom envelope without inflating dead
 * silence, and applies short raised-cosine fades + silent guard gaps between segments.
 */
object VoiceAudioPrep {

    private const val TARGET_RMS = 0.12f
    private const val MAX_GAIN = 8.0f
    private const val MAX_PEAK = 0.92f
    private const val MIN_ACTIVE_PEAK = 0.008f
    private const val EDGE_FADE_MS = 8
    private const val INTER_SEGMENT_GAP_MS = 32

    /** Removes DC offset and applies bounded RMS leveling to a single speech segment or utterance. */
    fun prepareUtterance(samples: FloatArray, sampleRate: Int = 16_000): FloatArray {
        if (samples.isEmpty()) return samples
        var sum = 0.0
        for (s in samples) {
            if (s.isFinite()) sum += s
        }
        val mean = (sum / samples.size).toFloat()

        val out = FloatArray(samples.size)
        var peak = 0f
        var sq = 0.0
        var activeCount = 0
        for (i in samples.indices) {
            val raw = samples[i]
            val v = if (raw.isFinite()) (raw - mean).coerceIn(-1f, 1f) else 0f
            out[i] = v
            val av = abs(v)
            if (av > peak) peak = av
            if (av > 0.005f) {
                sq += v * v
                activeCount++
            }
        }
        if (peak >= MIN_ACTIVE_PEAK && activeCount > 0) {
            val activeRms = sqrt(sq / activeCount).toFloat()
            if (activeRms > 1e-4f && activeRms < TARGET_RMS) {
                val gain = min(TARGET_RMS / activeRms, min(MAX_GAIN, MAX_PEAK / peak)).coerceAtLeast(1f)
                if (gain > 1.05f) {
                    for (i in out.indices) {
                        out[i] = (out[i] * gain).coerceIn(-MAX_PEAK, MAX_PEAK)
                    }
                }
            }
        }
        applyEdgeFades(out, min(out.size / 4, (sampleRate * EDGE_FADE_MS) / 1000))
        return out
    }

    /** Smoothly concatenates voiced segments with edge tapers and short silent guard gaps. */
    fun joinSegments(segments: List<FloatArray>, sampleRate: Int = 16_000): FloatArray {
        val nonEmpty = segments.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return FloatArray(0)
        if (nonEmpty.size == 1) return prepareUtterance(nonEmpty[0], sampleRate)

        val gapSamples = (sampleRate * INTER_SEGMENT_GAP_MS) / 1000
        val fadeSamples = (sampleRate * EDGE_FADE_MS) / 1000
        val prepared = nonEmpty.map { raw ->
            // Remove per-segment DC offset first; level jointly after concatenation below.
            var sum = 0.0
            for (v in raw) if (v.isFinite()) sum += v
            val mean = (sum / raw.size).toFloat()
            FloatArray(raw.size) { i ->
                val v = raw[i]
                if (v.isFinite()) (v - mean).coerceIn(-1f, 1f) else 0f
            }.also { seg ->
                applyEdgeFades(seg, min(seg.size / 4, fadeSamples))
            }
        }

        val totalLen = prepared.sumOf { it.size } + gapSamples * (prepared.size - 1)
        val joined = FloatArray(totalLen)
        var offset = 0
        for ((idx, seg) in prepared.withIndex()) {
            System.arraycopy(seg, 0, joined, offset, seg.size)
            offset += seg.size
            if (idx < prepared.lastIndex) offset += gapSamples
        }
        return prepareUtterance(joined, sampleRate)
    }

    /** Returns true if an embedding vector contains finite values with non-trivial L2 norm. */
    fun isValidEmbedding(embedding: FloatArray?): Boolean {
        if (embedding == null || embedding.isEmpty()) return false
        var normSq = 0.0
        for (v in embedding) {
            if (!v.isFinite()) return false
            normSq += v * v
        }
        return normSq > 1e-10
    }

    /** Pools weighted embeddings (each normalized before accumulation) into one unit vector. */
    fun poolNormalizedEmbeddings(weighted: List<Pair<FloatArray, Float>>): FloatArray? {
        val valid = weighted.filter { (vec, w) -> w > 0f && isValidEmbedding(vec) }
        if (valid.isEmpty()) return null
        val dim = valid.minOf { it.first.size }
        if (dim == 0) return null
        val acc = DoubleArray(dim)
        for ((vec, weight) in valid) {
            var normSq = 0.0
            for (i in 0 until dim) normSq += vec[i] * vec[i]
            val invNorm = 1.0 / sqrt(max(normSq, 1e-12))
            val w = weight.toDouble()
            for (i in 0 until dim) {
                acc[i] += vec[i] * invNorm * w
            }
        }
        var totalSq = 0.0
        for (v in acc) totalSq += v * v
        if (totalSq <= 1e-12) return null
        val invTotal = 1.0 / sqrt(totalSq)
        return FloatArray(dim) { i -> (acc[i] * invTotal).toFloat() }
    }

    private fun applyEdgeFades(samples: FloatArray, fadeLen: Int) {
        if (fadeLen <= 1 || samples.size < fadeLen * 2) return
        for (i in 0 until fadeLen) {
            val g = (0.5 * (1.0 - cos(PI * i / fadeLen))).toFloat()
            samples[i] *= g
            val tailIdx = samples.lastIndex - i
            samples[tailIdx] *= g
        }
    }
}
