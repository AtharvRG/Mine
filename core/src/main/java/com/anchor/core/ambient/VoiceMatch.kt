// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ambient

import kotlin.math.sqrt

/**
 * Is this the user speaking? One decision used by the voice check, voice conversations and
 * ambient listening, so all three agree.
 *
 * A voiceprint only means something next to embeddings from the same model. The neural speaker
 * model (CAM++) and the signal-processing fallback produce vectors in different spaces (often of
 * different sizes); comparing across them gave scores that looked real and meant nothing. Every
 * stored print records its [family]; a print from another family is reported as needing a new
 * recording instead of being compared.
 */
object VoiceMatch {

    /** Model tag stored with a voiceprint made by the neural speaker model. */
    const val MODEL_NEURAL = "sherpa-campplus-v1"
    /** Model tag for a voiceprint made by the built-in fallback (not good at telling voices apart). */
    const val MODEL_FALLBACK = "dsp-fallback-v1"

    enum class Family { NEURAL, FALLBACK, UNKNOWN }

    /** Old builds wrote four different tags for two models; they all map here. */
    fun family(modelRef: String?): Family = when (modelRef?.trim()?.lowercase()) {
        null, "" -> Family.UNKNOWN
        "campplus", MODEL_NEURAL -> Family.NEURAL
        "dsp-fallback", "sherpa-onnx-v1", MODEL_FALLBACK -> Family.FALLBACK
        else -> if (modelRef.contains("campplus", ignoreCase = true)) Family.NEURAL else Family.FALLBACK
    }

    fun modelRefFor(neural: Boolean): String = if (neural) MODEL_NEURAL else MODEL_FALLBACK

    /** True when a print with [printRef] can be compared with embeddings made right now. */
    fun compatible(printRef: String?, neuralAvailable: Boolean): Boolean =
        family(printRef) == if (neuralAvailable) Family.NEURAL else Family.FALLBACK

    /** Below this much speech an x-vector is too unsteady to decide on. */
    const val MIN_SPEECH_MS = 1_500L

    enum class Verdict(val title: String) {
        RECOGNISED("That's you"),
        PROBABLY("Probably you"),
        NOT_YOU("Didn't recognise that voice"),
        TOO_SHORT("Too short to tell"),
        NO_PRINT("Teach Mine your voice first"),
        NEEDS_REENROL("Record your voice again"),
    }

    /** Four qualitative match bands derived from cosine score relative to the calibrated thresholds. */
    enum class Band(val label: String) {
        STRONG("Strong match"),
        GOOD("Good match"),
        DOUBTFUL("Doubtful match"),
        NOT_YOU("Not you"),
    }

    /** Threshold above [tHi] where a speaker embedding clearly exceeds baseline recognition. */
    fun strongThreshold(tHi: Float): Float = (tHi + 0.06f).coerceAtMost(0.84f)

    /** Maps a raw cosine similarity [score] onto four qualitative bands around [tLo] and [tHi]. */
    fun bandFor(score: Float, tLo: Float, tHi: Float): Band = when {
        score >= strongThreshold(tHi) -> Band.STRONG
        score >= tHi -> Band.GOOD
        score >= tLo -> Band.DOUBTFUL
        else -> Band.NOT_YOU
    }

    /**
     * Maps raw cosine similarity onto a visual 0..1 track where [tLo], [tHi], and strong sit at
     * balanced anchor positions rather than misrepresenting raw cosine as a linear percentage.
     */
    fun meterPosition(score: Float, tLo: Float, tHi: Float): Float {
        val lo = tLo.coerceIn(0.30f, 0.85f)
        val hi = tHi.coerceIn(lo + 0.05f, 0.94f)
        val st = strongThreshold(hi).coerceAtLeast(hi + 0.04f)
        return when {
            score <= 0.15f -> 0f
            score < lo -> ((score - 0.15f) / (lo - 0.15f)) * 0.36f
            score < hi -> 0.36f + ((score - lo) / (hi - lo)) * 0.32f
            score < st -> 0.68f + ((score - hi) / (st - hi)) * 0.20f
            else -> (0.88f + ((score - st) / (1.0f - st).coerceAtLeast(0.05f)) * 0.12f).coerceIn(0f, 1f)
        }.coerceIn(0f, 1f)
    }

    data class Result(
        val verdict: Verdict,
        /** Cosine similarity with the voiceprint, -1..1; 0 when nothing was compared. */
        val score: Float,
        val tLo: Float,
        val tHi: Float,
        /** False with the fallback model: the score is a rough guess. */
        val reliable: Boolean,
    ) {
        val band: Band get() = bandFor(score, tLo, tHi)
        /** Plain advice for the user. */
        val advice: String
            get() = when (verdict) {
                Verdict.RECOGNISED -> "A clear match."
                Verdict.PROBABLY -> "A match, but not a strong one. Re-recording in a quiet room makes it steadier."
                Verdict.NOT_YOU -> "If that was you, try again in your normal voice, or re-record your voiceprint."
                Verdict.TOO_SHORT -> "Say a full sentence, about three seconds of speech."
                Verdict.NO_PRINT -> "Record a few sentences in Teach Mine your voice."
                Verdict.NEEDS_REENROL -> "The speaker model changed since you recorded. Record your voice again so Mine can compare like with like."
            } + if (!reliable && verdict != Verdict.NO_PRINT && verdict != Verdict.NEEDS_REENROL) " Install the speaker model in Models for real recognition." else ""
    }

    /**
     * Decides from one utterance's embedding. [print] and [printRef] are the stored voiceprint,
     * [neuralAvailable] says which model made [embedding], [speechMs] how much voice it held.
     */
    fun judge(
        embedding: FloatArray?,
        print: FloatArray?,
        printRef: String?,
        neuralAvailable: Boolean,
        speechMs: Long,
        tLo: Float,
        tHi: Float,
    ): Result {
        val reliable = neuralAvailable
        if (print == null || print.isEmpty()) return Result(Verdict.NO_PRINT, 0f, tLo, tHi, reliable)
        if (!compatible(printRef, neuralAvailable)) return Result(Verdict.NEEDS_REENROL, 0f, tLo, tHi, reliable)
        if (speechMs < MIN_SPEECH_MS || embedding == null) return Result(Verdict.TOO_SHORT, 0f, tLo, tHi, reliable)
        if (embedding.size != print.size) return Result(Verdict.NEEDS_REENROL, 0f, tLo, tHi, reliable)
        val s = cosine(embedding, print)
        val v = when {
            s >= tHi -> Verdict.RECOGNISED
            s >= tLo -> Verdict.PROBABLY
            else -> Verdict.NOT_YOU
        }
        return Result(v, s, tLo, tHi, reliable)
    }

    /**
     * In a voice conversation: answer unless the voice was checked and clearly isn't the user's.
     * Short replies ("yes", "stop") and anything that couldn't be compared go through, so the
     * check never leaves the user unheard.
     */
    fun acceptInConversation(r: Result): Boolean = r.verdict != Verdict.NOT_YOU

    /**
     * The voice check's summary over several tries: the gap between the user's own scores and
     * someone else's says whether the print separates them.
     */
    fun separation(selfScores: List<Float>, otherScores: List<Float>, tLo: Float): String? {
        if (selfScores.isEmpty() || otherScores.isEmpty()) return null
        val worstSelf = selfScores.minOrNull() ?: return null
        val bestOther = otherScores.maxOrNull() ?: return null
        return when {
            bestOther < tLo && worstSelf >= tLo -> "Mine tells you apart: every try of yours matched, the other voice didn't."
            bestOther >= worstSelf -> "Mine can't tell these two voices apart yet. Re-record your voiceprint in a quiet room."
            bestOther >= tLo -> "The other voice came close. Re-recording in a quiet room will widen the gap."
            else -> "Some of your tries didn't match. Speak normally, or re-record your voiceprint."
        }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in 0 until n) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na <= 1e-12 || nb <= 1e-12) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }
}
