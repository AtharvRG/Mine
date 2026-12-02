// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Plays float PCM chunks as they arrive, on one streaming track, for voices that don't go through
 * sherpa-onnx (Woof). Same behaviour as [SherpaVoiceEngine.playStream]: ~0.4 s of buffer, the tail
 * is drained before returning, and [stop] unblocks a write without releasing under it.
 */
object PcmStreamPlayer {

    private val lock = Any()
    @Volatile private var track: AudioTrack? = null

    /** True when everything was played; false when stopped, stale or the track failed. */
    suspend fun play(chunks: ReceiveChannel<FloatArray>, sampleRate: Int, stopped: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val t = try {
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, sampleRate * 4 * 2 / 5))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            return@withContext false
        }
        synchronized(lock) { track = t }
        var written = 0L
        var complete = true
        try {
            t.play()
            outer@ for (pcm in chunks) {
                if (stopped() || track !== t) { complete = false; break }
                // Woof can overshoot [-1, 1] slightly; clip like its reference writer does.
                for (i in pcm.indices) pcm[i] = pcm[i].coerceIn(-1f, 1f)
                var off = 0
                while (off < pcm.size) {
                    val n = t.write(pcm, off, pcm.size - off, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0 || track !== t) { complete = false; break@outer }
                    off += n
                }
                written += pcm.size
            }
            if (complete && written > 0) {
                val deadline = System.currentTimeMillis() + written * 1000L / sampleRate + 600L
                while (System.currentTimeMillis() < deadline && !stopped() && track === t) {
                    if ((t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) >= written) break
                    delay(30L)
                }
            }
            complete && !stopped()
        } finally {
            synchronized(lock) {
                runCatching { t.stop() }
                runCatching { t.release() }
                if (track === t) track = null
            }
        }
    }

    fun stop() {
        track?.let { t ->
            track = null
            runCatching { t.pause(); t.flush(); t.stop() }
        }
    }
}
