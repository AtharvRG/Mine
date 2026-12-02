// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class VoiceAudioPrepTest {

    @Test fun prepareUtterance_removesDcOffsetAndNormalizesQuietSpeech() {
        val sr = 16_000
        // Quiet 200Hz voice sitting on a heavy +0.25 DC bias
        val raw = FloatArray(sr) { i ->
            0.25f + 0.02f * sin(2.0 * Math.PI * 200.0 * i / sr).toFloat()
        }
        val clean = VoiceAudioPrep.prepareUtterance(raw, sr)
        val mean = clean.average()
        assertEquals(0.0, mean, 1e-3)
        val rms = sqrt(clean.sumOf { (it * it).toDouble() } / clean.size)
        assertTrue("Quiet utterance should be brought toward healthy RMS level ($rms)", rms > 0.08)
        assertTrue("Peak must stay below clipping (${clean.maxOf { abs(it) }})", clean.maxOf { abs(it) } <= 0.92f)
    }

    @Test fun prepareUtterance_sanitizesNonFiniteAndLeavesDeadSilenceUnamplified() {
        val noisy = FloatArray(1600) { i -> if (i % 10 == 0) Float.NaN else 0.001f }
        val clean = VoiceAudioPrep.prepareUtterance(noisy, 16_000)
        assertTrue(clean.all { it.isFinite() })
        assertTrue("Dead silence must not be boosted into noise", clean.maxOf { abs(it) } < 0.01f)
    }

    @Test fun joinSegments_addsSilentGapAndPreservesTotalSpeechEnergy() {
        val sr = 16_000
        val seg1 = FloatArray(sr / 2) { i -> 0.05f * sin(2.0 * Math.PI * 180.0 * i / sr).toFloat() }
        val seg2 = FloatArray(sr / 2) { i -> 0.05f * sin(2.0 * Math.PI * 220.0 * i / sr).toFloat() }
        val joined = VoiceAudioPrep.joinSegments(listOf(seg1, seg2), sr)
        val expectedGap = (sr * 32) / 1000
        assertEquals(seg1.size + seg2.size + expectedGap, joined.size)
        // Mid-gap should be 0 (clean silence separating disjoint VAD chunks)
        val midGap = seg1.size + expectedGap / 2
        assertEquals(0f, joined[midGap], 1e-6f)
    }

    @Test fun poolNormalizedEmbeddings_weightsL2NormalizedVectors() {
        val v1 = floatArrayOf(10f, 0f, 0f)
        val v2 = floatArrayOf(0f, 1f, 0f)
        // Unequal raw magnitudes should be normalized per segment before weighting
        val pooled = VoiceAudioPrep.poolNormalizedEmbeddings(listOf(v1 to 1f, v2 to 1f))
        assertNotNull(pooled)
        assertEquals(1.0 / sqrt(2.0), pooled!![0].toDouble(), 1e-4)
        assertEquals(1.0 / sqrt(2.0), pooled[1].toDouble(), 1e-4)
        assertFalse(VoiceAudioPrep.isValidEmbedding(floatArrayOf(0f, 0f, 0f)))
        assertFalse(VoiceAudioPrep.isValidEmbedding(floatArrayOf(Float.NaN, 1f)))
        assertNull(VoiceAudioPrep.poolNormalizedEmbeddings(emptyList()))
    }
}
