// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceMatchTest {

    private val me = floatArrayOf(1f, 0f, 0f, 0f)
    private fun near(x: Float) = floatArrayOf(1f, x, 0f, 0f)

    @Test fun legacyTags_mapToTwoFamilies() {
        assertEquals(VoiceMatch.Family.NEURAL, VoiceMatch.family("campplus"))
        assertEquals(VoiceMatch.Family.NEURAL, VoiceMatch.family("sherpa-campplus-v1"))
        assertEquals(VoiceMatch.Family.FALLBACK, VoiceMatch.family("dsp-fallback"))
        assertEquals(VoiceMatch.Family.FALLBACK, VoiceMatch.family("sherpa-onnx-v1"))
        assertEquals(VoiceMatch.Family.UNKNOWN, VoiceMatch.family(null))
    }

    @Test fun printFromOtherModel_asksForReRecording_insteadOfComparing() {
        val r = VoiceMatch.judge(me, me, "dsp-fallback", neuralAvailable = true, speechMs = 3_000, tLo = 0.6f, tHi = 0.8f)
        assertEquals(VoiceMatch.Verdict.NEEDS_REENROL, r.verdict)
        assertTrue(VoiceMatch.acceptInConversation(r))
    }

    @Test fun verdicts_followTheThresholds() {
        fun v(x: Float) = VoiceMatch.judge(near(x), me, VoiceMatch.MODEL_NEURAL, true, 3_000, 0.6f, 0.8f).verdict
        assertEquals(VoiceMatch.Verdict.RECOGNISED, v(0.1f))
        assertEquals(VoiceMatch.Verdict.PROBABLY, v(0.9f))
        assertEquals(VoiceMatch.Verdict.NOT_YOU, v(5f))
    }

    @Test fun shortReplies_alwaysGetThrough() {
        val r = VoiceMatch.judge(near(5f), me, VoiceMatch.MODEL_NEURAL, true, speechMs = 600, tLo = 0.6f, tHi = 0.8f)
        assertEquals(VoiceMatch.Verdict.TOO_SHORT, r.verdict)
        assertTrue(VoiceMatch.acceptInConversation(r))
    }

    @Test fun onlyAClearMismatch_isIgnoredInConversation() {
        val r = VoiceMatch.judge(near(5f), me, VoiceMatch.MODEL_NEURAL, true, 3_000, 0.6f, 0.8f)
        assertFalse(VoiceMatch.acceptInConversation(r))
        assertTrue(VoiceMatch.acceptInConversation(VoiceMatch.judge(null, null, null, true, 3_000, 0.6f, 0.8f)))
    }

    @Test fun separation_summarisesSelfAndOther() {
        assertNotNull(VoiceMatch.separation(listOf(0.85f, 0.82f), listOf(0.3f), 0.6f))
        assertTrue(VoiceMatch.separation(listOf(0.85f), listOf(0.3f), 0.6f)!!.startsWith("Mine tells you apart"))
        assertTrue(VoiceMatch.separation(listOf(0.5f), listOf(0.7f), 0.6f)!!.contains("can't tell"))
    }

    @Test fun qualitativeBands_mapFourClearTiersAroundThresholds() {
        val tLo = 0.60f
        val tHi = 0.72f
        assertEquals(VoiceMatch.Band.NOT_YOU, VoiceMatch.bandFor(0.45f, tLo, tHi))
        assertEquals(VoiceMatch.Band.DOUBTFUL, VoiceMatch.bandFor(0.65f, tLo, tHi))
        assertEquals(VoiceMatch.Band.GOOD, VoiceMatch.bandFor(0.74f, tLo, tHi))
        assertEquals(VoiceMatch.Band.STRONG, VoiceMatch.bandFor(0.81f, tLo, tHi))
        assertTrue(VoiceMatch.meterPosition(0.74f, tLo, tHi) > VoiceMatch.meterPosition(0.65f, tLo, tHi))
        assertTrue(VoiceMatch.meterPosition(0.81f, tLo, tHi) > VoiceMatch.meterPosition(0.74f, tLo, tHi))
    }
}
