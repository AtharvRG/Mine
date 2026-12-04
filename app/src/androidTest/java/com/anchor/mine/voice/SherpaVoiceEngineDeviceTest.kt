// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.anchor.core.ambient.VoiceMatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SherpaVoiceEngineDeviceTest {

    private lateinit var context: Context
    private var engine: SherpaVoiceEngine? = null

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelsDir = context.filesDir.resolve("models")
        val tmpRoot = File("/data/local/tmp/models")
        if (tmpRoot.exists()) {
            modelsDir.mkdirs()
            for (sub in listOf("vad", "stt", "tts", "speaker")) {
                val src = File(tmpRoot, sub)
                val dst = File(modelsDir, sub)
                if (src.exists()) {
                    copyMissingOrChanged(src, dst)
                }
            }
        }
    }

    private fun copyMissingOrChanged(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            val expected = src.listFiles()?.map { it.name }?.toSet().orEmpty()
            dst.listFiles()?.forEach { child ->
                if (child.name !in expected) child.deleteRecursively()
            }
            src.listFiles()?.forEach { child ->
                copyMissingOrChanged(child, File(dst, child.name))
            }
        } else {
            if (!dst.exists() || dst.length() != src.length()) {
                dst.parentFile?.mkdirs()
                src.copyTo(dst, overwrite = true)
            }
        }
    }

    @After
    fun tearDown() {
        SherpaVoiceEngine.resetInstanceForTesting()
        engine?.close()
        engine = null
    }

    @Test
    fun testOfflineVoiceEngine_InitializesAndSynthesizesSpeech_AndTranscribes() {
        val paths = VoiceModelPaths.resolve(context)
        assertNotNull("Voice model paths must be resolvable from app storage or /data/local/tmp/models", paths)
        assertTrue("All model files must exist on device", paths!!.isComplete)

        engine = SherpaVoiceEngine.create(context, paths)
        assertNotNull("SherpaVoiceEngine must initialize successfully with valid model paths", engine)

        val voice = engine!!
        assertTrue("Kokoro TTS must be available", voice.isTtsAvailable)
        assertTrue("Zipformer STT must be available", voice.isSttAvailable)
        assertTrue("Silero VAD must be available", voice.isVadAvailable)

        // 1. Synthesize offline speech using Kokoro
        val testText = "Mine is running fully offline."
        val samples = voice.synthesize(testText, sid = 0, speed = 1.0f)
        assertNotNull(samples)
        assertTrue("Synthesized PCM samples must not be empty", samples.isNotEmpty())
        assertTrue("TTS sample rate must be 24000 Hz", voice.ttsSampleRate() == 24000)

        // 2. Transcribe the speech samples (resampled or fed directly to STT)
        // Verify transcription pipeline accepts float waveform and executes offline without crashing
        val transcript = voice.transcribe(samples, sampleRate = voice.ttsSampleRate())
        assertNotNull("Transcription result must not be null", transcript)

        // 3. Verify singleton returns the cached instance without reloading models
        val instance1 = SherpaVoiceEngine.getInstance(context, paths)
        val instance2 = SherpaVoiceEngine.getInstance(context, paths)
        assertNotNull("getInstance must return valid engine", instance1)
        assertTrue("getInstance must return identical singleton instance", instance1 === instance2)
    }

    @Test
    fun testOfflineVoiceEngine_VadAndEdgeInputs_DoNotCrashAndDistinguishSpeechFromSilence() {
        val paths = VoiceModelPaths.resolve(context)
        assertNotNull(paths)
        assertTrue(paths!!.isComplete)

        engine = SherpaVoiceEngine.create(context, paths)
        val voice = engine!!

        val speech24k = voice.synthesize("Please set an alarm for seven in the morning.", sid = 0, speed = 1.0f)
        val speech16k = downsample24kTo16k(speech24k)
        assertTrue("Kokoro speech must trigger Silero VAD at 16kHz", voice.isSpeech(speech16k))
        assertFalse("Pure silence must not trigger Silero VAD", voice.isSpeech(FloatArray(16_000)))

        // Edge / hostile inputs must never crash native sherpa/ONNX JNI code
        assertTrue("Empty PCM transcription must be blank", voice.transcribe(FloatArray(0), 16_000).isBlank())
        assertFalse("Empty PCM VAD must be false", voice.isSpeech(FloatArray(0)))
        assertFalse("Sub-window PCM VAD must be false", voice.isSpeech(FloatArray(256)))
        assertTrue("Blank TTS input must produce empty audio", voice.synthesize("   \n\t  ").isEmpty())

        val cleanedSamples = voice.synthesize("Reminder \uD83C\uDF89 ready!", sid = 0, speed = 1.0f)
        assertTrue("Sanitized TTS input must still synthesize audio", cleanedSamples.isNotEmpty())

        val hostileAudio = FloatArray(1_600) { if (it % 2 == 0) Float.NaN else 3.5f }
        voice.isSpeech(hostileAudio)
        val hostileText = voice.transcribe(hostileAudio, 16_000)
        assertNotNull("Hostile PCM transcription must return non-null string", hostileText)
    }

    @Test
    fun testOfflineVoiceEngine_StressRapidSequentialInference_AndVoiceprintSpaceSafety() {
        val paths = VoiceModelPaths.resolve(context)
        assertNotNull(paths)
        assertTrue(paths!!.isComplete)

        engine = SherpaVoiceEngine.create(context, paths)
        val voice = engine!!

        val phrases = listOf(
            "Buy milk at five",
            "Call doctor tomorrow",
            "Review pull request",
            "Check the oven timer",
            "Take evening medicine",
            "Join team standup"
        )
        val startMs = System.currentTimeMillis()
        var lastSpeech16k = FloatArray(0)
        for (phrase in phrases) {
            val pcm24k = voice.synthesize(phrase, sid = 0, speed = 1.0f)
            assertTrue("TTS output for '$phrase' too short (${pcm24k.size})", pcm24k.size > 2_400)
            val pcm16k = downsample24kTo16k(pcm24k)
            assertTrue("VAD failed on synthesized phrase '$phrase'", voice.isSpeech(pcm16k))
            val text = voice.transcribe(pcm16k, 16_000)
            assertTrue("STT returned empty transcript for '$phrase'", text.isNotBlank())
            lastSpeech16k = pcm16k
        }
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Rapid 6x TTS+VAD+STT cycle exceeded 60s bound (${elapsedMs}ms)", elapsedMs < 60_000L)

        // Voiceprint extraction must never silently mix neural and fallback embedding spaces
        if (voice.isSpeakerExtractorAvailable) {
            val emb = voice.embeddingFor(lastSpeech16k, VoiceMatch.MODEL_NEURAL)
            assertNotNull("Neural speaker model installed: neural embedding must succeed", emb)
            assertEquals(1f, VoiceMatch.cosine(emb!!, emb), 0.01f)
            assertNull("Must reject mismatched fallback printRef when neural extractor is active", voice.embeddingFor(lastSpeech16k, VoiceMatch.MODEL_FALLBACK))
        } else {
            assertNull("Must never fall back to spectral space for a neural voiceprint", voice.embeddingFor(lastSpeech16k, VoiceMatch.MODEL_NEURAL))
            val fallback = voice.embeddingFor(lastSpeech16k, VoiceMatch.MODEL_FALLBACK)
            assertNotNull("Fallback voiceprint extraction must succeed offline", fallback)
            assertEquals(1f, VoiceMatch.cosine(fallback!!, fallback), 0.01f)
        }
    }

    @Test
    fun testNeuralSpeakerCamPlus_ExtractsStableEmbeddingsAndJudgesSpeakers() {
        val paths = VoiceModelPaths.resolve(context)
        assertNotNull(paths)
        assertTrue("speaker/campplus.onnx must be staged in /data/local/tmp/models/speaker or filesDir", paths!!.speakerPresent)

        engine = SherpaVoiceEngine.create(context, paths)
        val voice = engine!!
        assertTrue("Neural CAM++ speaker extractor must initialize when speaker/campplus.onnx exists", voice.isSpeakerExtractorAvailable)

        val s1 = downsample24kTo16k(voice.synthesize("Remember to call the doctor tomorrow morning at nine.", sid = 0, speed = 1.0f))
        val s2 = downsample24kTo16k(voice.synthesize("Pick up fresh coffee beans and bread on the way home.", sid = 0, speed = 1.0f))

        val t0 = System.currentTimeMillis()
        val emb1 = voice.extractSpeakerEmbeddingStrict(s1, 16_000)
        val emb2 = voice.extractSpeakerEmbeddingStrict(s2, 16_000)
        val elapsedMs = System.currentTimeMillis() - t0

        assertNotNull("First neural CAM++ embedding must succeed", emb1)
        assertNotNull("Second neural CAM++ embedding must succeed", emb2)
        assertTrue("CAM++ embedding dim unexpectedly small (${emb1!!.size})", emb1.size >= 128)
        assertEquals("Both utterances must produce equal CAM++ embedding dims", emb1.size, emb2!!.size)
        assertTrue("CAM++ extraction for 2 utterances exceeded 10s (${elapsedMs}ms)", elapsedMs < 10_000L)

        val sameVoiceSim = VoiceMatch.cosine(emb1, emb2)
        assertTrue("Same-voice cross-sentence CAM++ similarity too low ($sameVoiceSim)", sameVoiceSim > 0.35f)

        val speechMs = (s2.size * 1_000L) / 16_000L
        val resSame = VoiceMatch.judge(
            embedding = emb2,
            print = emb1,
            printRef = VoiceMatch.MODEL_NEURAL,
            neuralAvailable = true,
            speechMs = speechMs,
            tLo = 0.25f,
            tHi = 0.35f,
        )
        assertEquals("Same voice must be RECOGNISED", VoiceMatch.Verdict.RECOGNISED, resSame.verdict)
        assertTrue("Neural verdict must be marked reliable", resSame.reliable)

        val resIncompatible = VoiceMatch.judge(
            embedding = emb2,
            print = emb1,
            printRef = VoiceMatch.MODEL_FALLBACK,
            neuralAvailable = true,
            speechMs = speechMs,
            tLo = 0.25f,
            tHi = 0.35f,
        )
        assertEquals("Fallback printRef must require re-enrollment under neural extractor", VoiceMatch.Verdict.NEEDS_REENROL, resIncompatible.verdict)

        val multiSeg = voice.embeddingForSegments(
            listOf(
                com.anchor.core.ambient.VadSegment(0L, s1, 16_000),
                com.anchor.core.ambient.VadSegment(s1.size.toLong(), s2, 16_000),
            ),
            VoiceMatch.MODEL_NEURAL,
            sampleRate = 16_000,
        )
        assertNotNull("Multi-segment neural pooling must succeed", multiSeg)
        assertTrue("Pooled x-vector must align closely with constituent utterances", VoiceMatch.cosine(multiSeg!!, emb1) > 0.55f)
    }

    private fun downsample24kTo16k(samples: FloatArray): FloatArray {
        if (samples.isEmpty()) return FloatArray(0)
        val outLen = ((samples.size.toLong() * 16_000L) / 24_000L).toInt().coerceAtLeast(1)
        return FloatArray(outLen) { idx ->
            val srcPos = idx * 1.5f
            val i0 = srcPos.toInt().coerceIn(0, samples.lastIndex)
            val i1 = (i0 + 1).coerceIn(0, samples.lastIndex)
            val frac = srcPos - i0
            samples[i0] * (1f - frac) + samples[i1] * frac
        }
    }
}
