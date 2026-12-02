// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice

import android.content.Context
import com.anchor.core.ambient.EnergySegmenter
import com.anchor.core.ambient.SpeechSegmenter
import com.anchor.core.ambient.VoiceMatch
import com.anchor.core.storage.Storage
import com.anchor.mine.ambient.AmbientForegroundService
import com.mine.companion.store.VoiceCheckTryUi
import com.mine.companion.store.VoiceCheckUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Check it's you": after saving a voiceprint, the user (or someone else) says any sentence and
 * Mine shows how well it matches, against the same thresholds ambient listening and voice
 * conversations use. Several tries build up a picture: all of the user's should match, and
 * another person's should not. Audio stays in memory and is discarded after scoring.
 */
object VoiceCheckSession {

    private val _ui = MutableStateFlow(VoiceCheckUi())
    val ui: StateFlow<VoiceCheckUi> = _ui.asStateFlow()

    private var job: Job? = null
    @Volatile private var stopRequested = false

    fun reset() {
        job?.cancel()
        _ui.value = VoiceCheckUi()
    }

    fun stop() { stopRequested = true }

    /** Records one try. [other] = someone who isn't the user is speaking (should not match). */
    fun record(context: Context, scope: CoroutineScope, storage: Storage, other: Boolean) {
        if (job?.isActive == true) return
        stopRequested = false
        _ui.update { it.copy(phase = "recording", other = other, level = 0f, last = null) }
        job = scope.launch(Dispatchers.IO) {
            AudioRecorderHelper.claimForegroundMic()
            AmbientForegroundService.refresh(context)
            delay(120)
            val recorder = AudioRecorderHelper(maxDurationSeconds = 12, isForegroundUserMic = true)
            if (!recorder.startRecording(this)) {
                AudioRecorderHelper.releaseForegroundMic()
                AmbientForegroundService.refresh(context)
                _ui.update { it.copy(phase = "idle", problem = "The microphone is busy or not allowed.") }
                return@launch
            }
            val started = System.currentTimeMillis()
            var lastLoud = 0L
            var loudMs = 0L
            try {
                while (isActive && !stopRequested) {
                    delay(80)
                    val rms = recorder.currentRms
                    _ui.update { it.copy(level = (rms * 8f).coerceIn(0f, 1f)) }
                    val now = System.currentTimeMillis()
                    if (rms > 0.010f) { lastLoud = now; loudMs += 80 }
                    if (loudMs >= 1_600L && now - lastLoud > 1_200L) break
                    if (now - started > 10_000L) break
                }
            } finally {
                val samples = recorder.stopRecording()
                AudioRecorderHelper.releaseForegroundMic()
                AmbientForegroundService.refresh(context)
                score(context, storage, samples, other)
            }
        }
    }

    private suspend fun score(context: Context, storage: Storage, samples: FloatArray, other: Boolean) = withContext(Dispatchers.Default) {
        _ui.update { it.copy(phase = "analysing", level = 0f, problem = null) }
        val engine = SherpaVoiceEngine.getInstance(context)
        val neural = engine?.isSpeakerExtractorAvailable == true
        val seg: SpeechSegmenter = engine?.newSegmenter() ?: EnergySegmenter()
        val speech = try {
            seg.accept(samples)
            seg.flush()
            seg.drain()
        } finally {
            (seg as? java.io.Closeable)?.close()
        }
        val speechSamples = speech.sumOf { it.samples.size }
        val speechMs = speechSamples * 1000L / 16_000L
        val vp = runCatching { storage.getVoiceprint() }.getOrNull()
        val emb = if (speechSamples >= 8_000 && vp != null) {
            runCatching { engine?.embeddingForSegments(speech, vp.modelRef) }.getOrNull()
        } else null
        val tLo = storage.getSetting("ambient.t_lo")?.toFloatOrNull()?.coerceIn(0.3f, 0.9f) ?: 0.60f
        val tHi = storage.getSetting("ambient.t_hi")?.toFloatOrNull()?.coerceIn(0.4f, 0.95f) ?: 0.72f
        val r = VoiceMatch.judge(emb, vp?.toFloatArray(), vp?.modelRef, neural, speechMs, tLo, tHi)
        val band = r.band
        val attempt = VoiceCheckTryUi(
            other = other,
            score = r.score,
            verdict = r.verdict.name.lowercase(),
            title = r.verdict.title,
            counted = r.verdict in COUNTED,
            band = band.label,
            bandKey = band.name.lowercase(),
            speechMs = speechMs,
            modelTag = vp?.modelRef ?: VoiceMatch.modelRefFor(neural),
        )
        _ui.update { st ->
            val tries = (st.tries + attempt).takeLast(12)
            val selfScores = tries.filter { !it.other && it.counted }.map { it.score }
            val otherScores = tries.filter { it.other && it.counted }.map { it.score }
            st.copy(
                phase = "done",
                last = attempt,
                tries = tries,
                tLo = tLo,
                tHi = tHi,
                reliable = r.reliable,
                advice = if (other && r.verdict == VoiceMatch.Verdict.NOT_YOU) "Good: Mine didn't take that voice for yours." else r.advice,
                summary = VoiceMatch.separation(selfScores, otherScores, tLo),
                needsReenrol = r.verdict == VoiceMatch.Verdict.NEEDS_REENROL,
            )
        }
    }

    private val COUNTED = setOf(VoiceMatch.Verdict.RECOGNISED, VoiceMatch.Verdict.PROBABLY, VoiceMatch.Verdict.NOT_YOU)
}
