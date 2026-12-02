// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SherpaVoiceEngineTest {

    @Test
    fun testCleanTextForSpeech_StripsCodeFencesAndInlineCode() {
        val input = """
            Here is the code:
            ```kotlin
            fun main() { println("secret") }
            ```
            Use `val x = 1` to define it.
        """.trimIndent()

        val cleaned = SherpaVoiceEngine.cleanTextForSpeech(input)
        assertFalse(cleaned.contains("println"))
        assertFalse(cleaned.contains("val x = 1"))
        assertTrue(cleaned.contains("Here is the code:"))
        assertTrue(cleaned.contains("Use to define it."))
    }

    @Test
    fun testCleanTextForSpeech_StripsXmlAndHtmlTags() {
        val input = "Your reminder for <data>Doctor appointment</data> is set."
        val cleaned = SherpaVoiceEngine.cleanTextForSpeech(input)
        assertEquals("Your reminder for Doctor appointment is set.", cleaned)
    }

    @Test
    fun testCleanTextForSpeech_StripsMarkdownMarkersAndFormatsLinks() {
        val input = "Check out [Mine AI](https://github.com/anchor/mine) for **great** *offline* notes!"
        val cleaned = SherpaVoiceEngine.cleanTextForSpeech(input)
        assertEquals("Check out Mine AI for great offline notes!", cleaned)
    }

    @Test
    fun testVoiceModelPaths_NonExistentDir_ReportsIncomplete() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "non_existent_models_${System.currentTimeMillis()}")
        val paths = VoiceModelPaths.fromBaseDir(tempDir)
        assertFalse(paths.isComplete)
    }

    @Test
    fun testVoiceModelPaths_AllFilesPresent_ReportsComplete() {
        val tempDir = File.createTempFile("models_test", "")
        tempDir.delete()
        tempDir.mkdirs()
        try {
            val vadDir = tempDir.resolve("vad").also { it.mkdirs() }
            val sttDir = tempDir.resolve("stt/zipformer").also { it.mkdirs() }
            val ttsDir = tempDir.resolve("tts/kokoro").also { it.mkdirs() }

            vadDir.resolve("silero_vad.onnx").writeText("fake-vad")
            sttDir.resolve("encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx").writeText("fake-encoder")
            sttDir.resolve("decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx").writeText("fake-decoder")
            sttDir.resolve("joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx").writeText("fake-joiner")
            sttDir.resolve("tokens.txt").writeText("fake-tokens")
            ttsDir.resolve("model.int8.onnx").writeText("fake-tts")
            ttsDir.resolve("voices.bin").writeText("fake-voices")
            ttsDir.resolve("tokens.txt").writeText("fake-tts-tokens")
            ttsDir.resolve("espeak-ng-data").also { it.mkdirs() }
            ttsDir.resolve("lexicon-us-en.txt").writeText("fake-lexicon")

            val paths = VoiceModelPaths.fromBaseDir(tempDir)
            assertTrue(paths.isComplete)
            assertFalse(paths.speakerModel?.exists() == true)

            // When speaker model is added
            val speakerDir = tempDir.resolve("speaker").also { it.mkdirs() }
            speakerDir.resolve("campplus.onnx").writeText("fake-campplus")
            val pathsWithSpeaker = VoiceModelPaths.fromBaseDir(tempDir)
            assertTrue(pathsWithSpeaker.speakerModel?.exists() == true)
            assertEquals("campplus.onnx", pathsWithSpeaker.speakerModel?.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testVoiceModelPaths_SpeakerModelPriorityAndSpeakerOnlyInstall() {
        val tempDir = File.createTempFile("speaker_priority", "")
        tempDir.delete()
        tempDir.mkdirs()
        try {
            val speakerDir = tempDir.resolve("speaker").also { it.mkdirs() }
            speakerDir.resolve("speaker.onnx").writeText("s3")
            var paths = VoiceModelPaths.fromBaseDir(tempDir)
            assertTrue(paths.speakerPresent)
            assertFalse("Speaker-only dir must not mark STT/TTS complete", paths.isComplete)
            assertEquals("speaker.onnx", paths.speakerModel?.name)

            speakerDir.resolve("3dspeaker.onnx").writeText("s2")
            paths = VoiceModelPaths.fromBaseDir(tempDir)
            assertEquals("3dspeaker.onnx", paths.speakerModel?.name)

            speakerDir.resolve("campplus.onnx").writeText("s1")
            paths = VoiceModelPaths.fromBaseDir(tempDir)
            assertEquals("campplus.onnx", paths.speakerModel?.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testAudioRecorderHelper_ForegroundMicClaimAndRelease() {
        AudioRecorderHelper.releaseForegroundMic()
        assertFalse(AudioRecorderHelper.isForegroundMicActive)

        AudioRecorderHelper.claimForegroundMic()
        assertTrue(AudioRecorderHelper.isForegroundMicActive)

        AudioRecorderHelper.releaseForegroundMic()
        assertFalse(AudioRecorderHelper.isForegroundMicActive)
    }

    @Test
    fun testVoiceEnrollmentSession_SaveWithoutClipsReturnsDescriptiveError() = kotlinx.coroutines.runBlocking {
        VoiceEnrollmentSession.reset()
        val fakeStorage = java.lang.reflect.Proxy.newProxyInstance(
            com.anchor.core.storage.Storage::class.java.classLoader,
            arrayOf(com.anchor.core.storage.Storage::class.java),
        ) { _, method, _ ->
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                List::class.java -> emptyList<Any?>()
                Map::class.java -> emptyMap<Any?, Any?>()
                Set::class.java -> emptySet<Any?>()
                else -> null
            }
        } as com.anchor.core.storage.Storage
        val outcome = VoiceEnrollmentSession.saveWithError(fakeStorage)
        assertFalse(outcome.ok)
        assertTrue(outcome.error?.isNotBlank() == true)
    }
}
