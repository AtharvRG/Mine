// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice.woof

import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Woof's text → audio loop, independent of ONNX Runtime so it can be tested with fakes.
 *
 * Behaviour matches Woof's reference runtime: one BOS-led id sequence per piece; per frame, stop
 * once the EOS logit passes `ln(eos / (1 − eos))` (checked before drawing noise, and only after
 * frame 3); noise is standard normal times `temp`; frames are capped by the model's limit and by
 * the attention window. Each piece gets `1 + retries` takes, scored by (failed checks, longest
 * internal silence, seconds per character); the first clean take wins, otherwise the best one.
 */
object WoofVocab {
    /** Character ids with the leading BOS id. Unknown characters get the unknown id. */
    fun encode(text: String, vocab: WoofConfig.Vocab): LongArray {
        val out = LongArray(text.length + 1)
        out[0] = vocab.bosId.toLong()
        for (i in text.indices) {
            val at = vocab.chars.indexOf(text[i])
            out[i + 1] = (if (at < 0) vocab.unknownId else at + vocab.offset).toLong()
        }
        return out
    }
}

/** One loaded model. Implementations hold the ONNX sessions and the attention cache. */
interface WoofGraphs : AutoCloseable {
    /** Starts a piece: runs the prefix over voice + [ids]. */
    fun begin(voice: String, ids: LongArray): WoofRun
    /** Raw latents [frames × latent] → audio samples at the config's sample rate. */
    fun decode(latents: Array<FloatArray>): FloatArray
}

/** One piece being generated, frame by frame. */
interface WoofRun : AutoCloseable {
    /** Attention positions already used (voice + text + BOS, plus frames so far). */
    val position: Int
    /** The EOS logit predicted for the next frame. */
    val eosLogit: Float
    /** Runs one frame with [noise] (already scaled by temp); returns its latent. */
    fun step(noise: FloatArray): FloatArray
}

/** Gaussian noise source; swappable for tests. */
fun interface WoofNoise { fun next(n: Int): FloatArray }

class WoofSynth(
    private val graphs: WoofGraphs,
    private val config: WoofConfig,
    private val noise: WoofNoise = run {
        val r = java.util.Random()
        WoofNoise { n -> FloatArray(n) { r.nextGaussian().toFloat() } }
    },
) {
    data class Take(val audio: FloatArray, val frames: Int, val bad: Int, val stallSeconds: Float, val secondsPerChar: Float, val hitLimit: Boolean)

    private val d = config.defaults
    private val eosThreshold = ln(d.eos / (1f - d.eos))

    /** Raw latents for [text] (one piece). [cancelled] is polled every frame. */
    fun latents(voice: String, text: String, cancelled: () -> Boolean = { false }): Array<FloatArray> {
        val ids = WoofVocab.encode(text, config.vocab)
        graphs.begin(voice, ids).use { run ->
            val maxFrames = min(config.maxFrames, config.maxPositions - run.position).coerceAtLeast(0)
            val out = ArrayList<FloatArray>(min(maxFrames, 256))
            for (f in 0 until maxFrames) {
                if (cancelled()) break
                if (f > 3 && run.eosLogit > eosThreshold) break
                val n = noise.next(config.latent)
                for (i in n.indices) n[i] *= d.temp
                out += run.step(n)
            }
            return out.toTypedArray()
        }
    }

    /** One piece, with Woof's checks and retries. Null when cancelled before any take finished. */
    fun piece(voice: String, text: String, cancelled: () -> Boolean = { false }): Take? {
        var best: Take? = null
        for (attempt in 0..d.retries.coerceAtLeast(0)) {
            if (cancelled()) break
            val lat = latents(voice, text, cancelled)
            if (cancelled()) break
            val audio = if (lat.isEmpty()) FloatArray(0) else graphs.decode(lat)
            val take = score(audio, lat.size, text.length)
            if (best == null || better(take, best)) best = take
            if (take.bad == 0) break
        }
        return best
    }

    /** Normalized, split text → audio per piece, in order, through [onPiece]. Returns false if cancelled. */
    fun speak(voice: String, normalizedText: String, cancelled: () -> Boolean = { false }, onPiece: (FloatArray) -> Unit): Boolean {
        val pieces = WoofSplit.split(normalizedText, d.clauseMax).ifEmpty { listOf(normalizedText.trim()) }.filter { it.isNotBlank() }
        for (p in pieces) {
            val take = piece(voice, p, cancelled) ?: return false
            if (take.audio.isNotEmpty()) onPiece(take.audio)
            if (cancelled()) return false
        }
        return true
    }

    fun score(audio: FloatArray, frames: Int, chars: Int): Take {
        val seconds = audio.size.toFloat() / config.sampleRate
        val spc = seconds / max(chars, 1)
        val stall = WoofStall.longestQuietRun(audio, config.sampleRate)
        val hitLimit = frames >= config.maxFrames
        var bad = 0
        if (stall >= d.stallSeconds) bad++
        if (spc > d.maxSecondsPerChar || hitLimit) bad++
        return Take(audio, frames, bad, stall, spc, hitLimit)
    }

    private fun better(a: Take, b: Take): Boolean = compareValuesBy(a, b, { it.bad }, { it.stallSeconds }, { it.secondsPerChar }) < 0
}

/** Woof's stall detector: the longest run of quiet 40 ms hops between the first and last voiced one. */
object WoofStall {
    const val HOP = 960
    const val QUIET_DB = -50.0

    fun longestQuietRun(audio: FloatArray, sampleRate: Int): Float {
        val n = audio.size / HOP
        if (n < 3) return 0f
        val quiet = BooleanArray(n) { i ->
            var s = 0.0
            for (j in i * HOP until (i + 1) * HOP) s += audio[j].toDouble() * audio[j]
            val rms = sqrt(s / HOP)
            20 * log10(rms + 1e-12) < QUIET_DB
        }
        val first = quiet.indexOfFirst { !it }
        val last = quiet.indexOfLast { !it }
        if (first < 0 || quiet.count { !it } < 2) return 0f
        var best = 0
        var run = 0
        for (i in first..last) {
            if (quiet[i]) { run++; if (run > best) best = run } else run = 0
        }
        return best * HOP.toFloat() / sampleRate
    }
}

/**
 * Woof's text splitter: sentences on whitespace after `. ! ? …`; sentences over [max] characters
 * become clauses (after `, ; :` or at `—`/`--`), merged greedily up to [max]; anything still too
 * long is cut before a conjunction nearest its middle, at least 30 characters from either end.
 */
object WoofSplit {
    private const val MIN_PIECE = 30
    private val SENTENCE = Regex("""(?<=[.!?…])\s+""")
    private val CONJ = setOf("and", "but", "or", "nor", "that", "which", "who", "whom", "whose", "when", "where", "while",
        "because", "although", "though", "so", "if", "as", "than", "until")

    fun split(text: String, max: Int = 120): List<String> {
        val out = ArrayList<String>()
        for (s in text.trim().split(SENTENCE)) {
            val sentence = s.trim()
            if (sentence.isEmpty()) continue
            if (sentence.length <= max) { out += sentence; continue }
            for (piece in mergeClauses(clauses(sentence), max)) out += byConjunction(piece, max)
        }
        return out
    }

    private data class Clause(val text: String, val afterDash: Boolean)

    private fun clauses(s: String): List<Clause> {
        val out = ArrayList<Clause>()
        var start = 0
        var afterDash = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val punctBreak = (c == ',' || c == ';' || c == ':') && i + 1 < s.length && s[i + 1].isWhitespace()
            val dash = c == '—' || (c == '-' && i + 1 < s.length && s[i + 1] == '-')
            when {
                punctBreak -> {
                    out += Clause(s.substring(start, i + 1).trim(), afterDash); afterDash = false
                    i++
                    while (i < s.length && s[i].isWhitespace()) i++
                    start = i
                }
                dash -> {
                    val dashLen = if (c == '—') 1 else 2
                    out += Clause(s.substring(start, i + dashLen).trim(), afterDash); afterDash = true
                    i += dashLen
                    while (i < s.length && s[i].isWhitespace()) i++
                    start = i
                }
                else -> i++
            }
        }
        if (start < s.length) out += Clause(s.substring(start).trim(), afterDash)
        return out.filter { it.text.isNotEmpty() }
    }

    private fun mergeClauses(cs: List<Clause>, max: Int): List<String> {
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (c in cs) {
            val sep = if (c.afterDash) "" else " "
            if (cur.isEmpty()) cur.append(c.text)
            else if (cur.length + sep.length + c.text.length <= max) cur.append(sep).append(c.text)
            else { out += cur.toString(); cur = StringBuilder(c.text) }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    private fun byConjunction(s: String, max: Int): List<String> {
        if (s.length <= max) return listOf(s)
        val mid = s.length / 2
        val cut = Regex("""\s(?=(\w+)\b)""").findAll(s)
            .filter { it.groupValues[1] in CONJ }
            .map { it.range.first }
            .filter { it >= MIN_PIECE && s.length - it >= MIN_PIECE }
            .minByOrNull { kotlin.math.abs(it - mid) } ?: return listOf(s)
        return byConjunction(s.substring(0, cut).trim(), max) + byConjunction(s.substring(cut).trim(), max)
    }
}
