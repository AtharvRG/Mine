// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.anchor.core.ui.ChatController
import com.anchor.core.ui.UiAction
import com.anchor.core.voice.HandsFreeState
import com.anchor.core.voice.HandsFreeStateMachine
import com.anchor.core.voice.VoiceSpeechSanitizer
import com.anchor.mine.ambient.AmbientForegroundService
import com.anchor.mine.notifications.NotificationReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max

/**
 * The hands-free conversation loop: listen → transcribe → send → speak the answer → listen.
 *
 * It used to live inside a Composable, where recomposition, rotation or leaving the screen
 * could leave the microphone open or the loop half-way. Here it is a single coroutine owned by
 * the process, with one entry ([start]) and one exit ([stop]); every path out releases the mic,
 * stops speech and tells the engine the session ended.
 *
 * Speech-to-text prefers the offline Sherpa model and falls back to Android's speech recogniser,
 * so voice works on any device that has either.
 */
object VoiceSession {

    enum class Phase { IDLE, LISTENING, THINKING, SPEAKING, PAUSED }

    data class Ui(
        val phase: Phase = Phase.IDLE,
        /** What Mine heard the user say this turn (live while listening, when the recogniser streams). */
        val heard: String = "",
        /** What Mine is saying (or said) back. */
        val reply: String = "",
        /** Mic level 0..1 for the waveform; 0 when not listening. */
        val level: Float = 0f,
        /** A plain-language problem the user can act on, e.g. no speech engine. */
        val problem: String? = null,
        /** A quiet note, e.g. that another person's voice was ignored. */
        val notice: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var appContext: Context? = null
    private var controller: ChatController? = null

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val level = java.util.concurrent.atomic.AtomicReference(0f)
    /** The last utterance was someone else's voice and was let pass (not a miss). */
    @Volatile private var lastIgnored = false
    /** Read every frame by the waveform; cheap and lock-free. */
    fun currentLevel(): Float = level.get()

    private const val SILENCE_END_MS = 1_100L
    private const val IDLE_END_MS = 15_000L
    private const val MAX_UTTERANCE_MS = 60_000L
    private const val REPLY_TIMEOUT_MS = 90_000L
    private const val MAX_MISSES = 3

    fun hasMicPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts (or resumes) the session. Call only after the RECORD_AUDIO permission is granted. */
    fun start(context: Context, chat: ChatController) {
        appContext = context.applicationContext
        controller = chat
        if (loop?.isActive == true) {
            if (_ui.value.phase == Phase.PAUSED) resume()
            return
        }
        if (!hasMicPermission(context)) {
            _ui.value = Ui(problem = "Mine needs microphone access for voice. Allow it and try again.")
            return
        }
        chat.onAction(UiAction.SetHandsFree(true))
        NotificationReader.setConversationBusy(true, context)
        SherpaVoiceEngine.prewarm(context)
        _ui.value = Ui(phase = Phase.LISTENING)
        loop = scope.launch { runLoop() }
    }

    fun pause() {
        if (loop?.isActive != true) return
        Speaker.stopAll()
        _ui.update { it.copy(phase = Phase.PAUSED, level = 0f) }
        level.set(0f)
    }

    fun resume() {
        if (_ui.value.phase == Phase.PAUSED) _ui.update { it.copy(phase = Phase.LISTENING, problem = null) }
    }

    /** Ends the session from any state. Safe to call repeatedly. */
    fun stop() {
        loop?.cancel()
        loop = null
        Speaker.stopAll()
        level.set(0f)
        _ui.value = Ui()
        controller?.onAction(UiAction.SetHandsFree(false))
        appContext?.let {
            NotificationReader.setConversationBusy(false, it)
            AmbientForegroundService.refresh(it)
        }
    }

    /** Reads one chat message aloud (the speaker button under a reply). */
    fun speakMessage(context: Context, id: String, text: String) {
        val spoken = VoiceSpeechSanitizer.chunkSentences(text).joinToString(" ").ifBlank { text }
        if (Speaker.speakingId.value == id) {
            Speaker.stopAll()
            return
        }
        Speaker.stopAll()
        Speaker.enqueue(context, spoken, Speaker.Kind.CONVERSATION, id = id)
    }

    // ---------------------------------------------------------------------------------------

    private suspend fun runLoop() {
        val ctx = appContext ?: return
        val chat = controller ?: return
        val thisJob = kotlinx.coroutines.currentCoroutineContext()[Job]
        var misses = 0
        AudioRecorderHelper.claimForegroundMic()
        AmbientForegroundService.refresh(ctx)
        try {
            while (scope.isActive) {
                // Paused: wait until resumed or stopped.
                if (_ui.value.phase == Phase.PAUSED) {
                    ui.first { it.phase != Phase.PAUSED }
                    continue
                }
                _ui.update { it.copy(phase = Phase.LISTENING, heard = "", problem = null) }
                chat.onAction(UiAction.UpdateHandsFreeState(HandsFreeState.LISTENING))

                val heard = listenOnce(ctx) ?: break // null = idle timeout or fatal problem
                if (_ui.value.phase == Phase.PAUSED) continue
                if (heard.isBlank()) {
                    // Someone else talking is not the user going quiet: keep listening.
                    if (lastIgnored) { lastIgnored = false; continue }
                    misses++
                    if (misses >= MAX_MISSES) break
                    continue
                }
                _ui.update { it.copy(notice = null) }
                misses = 0
                if (HandsFreeStateMachine.isStopWord(heard)) break

                _ui.update { it.copy(phase = Phase.THINKING, heard = heard, reply = "", level = 0f) }
                level.set(0f)
                chat.onAction(UiAction.UpdateHandsFreeState(HandsFreeState.PROCESSING))

                val before = chat.state.value.chatMessages.lastOrNull()?.id
                chat.onAction(UiAction.SendText(heard, via = com.anchor.core.ui.MessageAttrs.VIA_VOICE))
                val reply = awaitReply(chat, before)

                _ui.update { it.copy(phase = Phase.SPEAKING, reply = reply) }
                chat.onAction(UiAction.UpdateHandsFreeState(HandsFreeState.SPEAKING))
                Speaker.speak(ctx, reply, Speaker.Kind.CONVERSATION, id = "voice-reply")
                delay(250)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            _ui.update { it.copy(problem = "Voice stopped unexpectedly. Tap the orb to try again.") }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                AudioRecorderHelper.releaseForegroundMic()
                level.set(0f)
                if (loop === thisJob) {
                    if (_ui.value.problem == null) _ui.value = Ui() else _ui.update { it.copy(phase = Phase.IDLE, level = 0f) }
                    chat.onAction(UiAction.SetHandsFree(false))
                    NotificationReader.setConversationBusy(false, ctx)
                    loop = null
                }
                AmbientForegroundService.refresh(ctx)
            }
        }
    }

    /** Waits for the turn started after [beforeId] to finish and returns what should be spoken. */
    private suspend fun awaitReply(chat: ChatController, beforeId: String?): String {
        // Let the turn start before waiting for it to end.
        withTimeoutOrNull(3_000) { chat.state.first { it.isChatLoading } }
        val done = withTimeoutOrNull(REPLY_TIMEOUT_MS) { chat.state.first { !it.isChatLoading } } ?: return "Sorry, that took too long. Let's try again."
        val msgs = done.chatMessages
        val startIdx = msgs.indexOfFirst { it.id == beforeId }.let { if (it < 0) 0 else it + 1 }
        val fresh = msgs.drop(startIdx)
        val lastReply = fresh.lastOrNull { it.role == "assistant" && !it.content.isNullOrBlank() }?.content
        return when {
            lastReply != null -> lastReply
            done.openProposals.isNotEmpty() -> "I need you to pick one option. It's on your screen."
            done.receipts.isNotEmpty() -> done.receipts.last().message
            done.connectionError != null -> done.connectionError!!
            else -> "Done."
        }
    }

    /**
     * Records one utterance and returns its transcript: "" when nothing intelligible was said,
     * null when the session should end (long silence or no speech engine).
     */
    private suspend fun listenOnce(ctx: Context): String? {
        val sherpa = runCatching {
            (SherpaVoiceEngine.peek() ?: SherpaVoiceEngine.awaitWarm(6_000) ?: SherpaVoiceEngine.getInstance(ctx))
                ?.takeIf { it.isSttAvailable }
        }.getOrNull()
        if (sherpa != null) {
            val spoken = runCatching { listenWithSherpa(ctx, sherpa) }.getOrNull()
            if (spoken != null) return spoken
        }
        val sysAvailable = runCatching { SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false)
        if (sysAvailable) {
            val spoken = runCatching { listenWithSystem(ctx) }.getOrNull()
            if (spoken != null) return spoken
        }
        _ui.update { it.copy(problem = "No speech recognition is available on this phone. Install the offline voice model in Settings → Voice.") }
        return null
    }

    private suspend fun listenWithSherpa(ctx: Context, engine: SherpaVoiceEngine): String? {
        // Ask ambient listening to let go of the mic *before* opening ours; two recorders at
        // once is how voice mode used to hear nothing.
        AudioRecorderHelper.claimForegroundMic()
        AmbientForegroundService.refresh(ctx)
        delay(150)
        val recorder = AudioRecorderHelper(isForegroundUserMic = true)
        if (!recorder.startRecording(scope)) {
            AudioRecorderHelper.releaseForegroundMic()
            _ui.update { it.copy(problem = "The microphone is busy. Close other apps using it and try again.") }
            return null
        }
        try {
            var noiseFloor = 0.006f
            var heardSpeech = false
            var silentMs = 0L
            var elapsed = 0L
            while (true) {
                delay(80)
                elapsed += 80
                if (_ui.value.phase == Phase.PAUSED) {
                    recorder.cancelRecording()
                    return ""
                }
                val rms = recorder.currentRms
                level.set((rms * 14f).coerceIn(0f, 1f))
                // Adaptive threshold: a noisy café should not count as speech forever.
                if (!heardSpeech) noiseFloor = noiseFloor * 0.96f + rms * 0.04f
                val threshold = max(0.012f, noiseFloor * 2.6f)
                if (rms > threshold) {
                    heardSpeech = true
                    silentMs = 0
                } else if (heardSpeech) {
                    silentMs += 80
                    if (silentMs >= SILENCE_END_MS) break
                } else if (elapsed >= IDLE_END_MS) {
                    recorder.cancelRecording()
                    return null
                }
                if (elapsed >= MAX_UTTERANCE_MS) break
            }
            val samples = recorder.stopRecording()
            AudioRecorderHelper.claimForegroundMic()
            level.set(0f)
            // "Only respond to my voice": another person's voice is let pass, not answered.
            if (!voiceAccepted(ctx, engine, samples)) {
                lastIgnored = true
                _ui.update { it.copy(notice = "That didn't sound like you, so I let it pass.") }
                return ""
            }
            _ui.update { it.copy(phase = Phase.THINKING) }
            val text = runCatching { engine.transcribe(samples).trim() }.getOrDefault("")
            if (text.isNotEmpty()) _ui.update { it.copy(heard = text) }
            return text
        } finally {
            recorder.cancelRecording()
            level.set(0f)
        }
    }

    /**
     * True unless "Only respond to my voice" is on and this utterance clearly isn't the user's.
     * Anything that can't be checked (no voiceprint, too short, model changed) is answered, so
     * the check never leaves the user unheard. Same decision as the voice check and ambient.
     */
    private suspend fun voiceAccepted(ctx: Context, engine: SherpaVoiceEngine, samples: FloatArray): Boolean {
        val chat = controller ?: return true
        if (chat.state.value.profile.prefs["voice.verify_speaker"] != "1") return true
        val app = ctx.applicationContext as? com.anchor.mine.MineApp ?: return true
        if (!app.sharedStorage.isCompleted) return true
        return runCatching {
            val storage = app.sharedStorage.await()
            val vp = storage.getVoiceprint() ?: return true
            val seg: com.anchor.core.ambient.SpeechSegmenter = engine.newSegmenter() ?: com.anchor.core.ambient.EnergySegmenter()
            val speech = try {
                seg.accept(samples)
                seg.flush()
                seg.drain()
            } finally {
                (seg as? java.io.Closeable)?.close()
            }
            val speechMs = speech.sumOf { it.samples.size } * 1000L / 16_000L
            val emb = if (speechMs >= com.anchor.core.ambient.VoiceMatch.MIN_SPEECH_MS) engine.embeddingForSegments(speech, vp.modelRef) else null
            val tLo = storage.getSetting("ambient.t_lo")?.toFloatOrNull()?.coerceIn(0.3f, 0.9f) ?: 0.60f
            val tHi = storage.getSetting("ambient.t_hi")?.toFloatOrNull()?.coerceIn(0.4f, 0.95f) ?: 0.72f
            val r = com.anchor.core.ambient.VoiceMatch.judge(emb, vp.toFloatArray(), vp.modelRef, engine.isSpeakerExtractorAvailable, speechMs, tLo, tHi)
            com.anchor.core.devlog.DevLog.event("voice", "Speaker check: ${r.verdict.name.lowercase()}", "score ${"%.2f".format(java.util.Locale.ROOT, r.score)}")
            com.anchor.core.ambient.VoiceMatch.acceptInConversation(r)
        }.getOrDefault(true)
    }

    /** Android's recogniser must run on the main thread; results stream into [Ui.heard]. */
    private suspend fun listenWithSystem(ctx: Context): String? {
        AudioRecorderHelper.claimForegroundMic()
        AmbientForegroundService.refresh(ctx)
        delay(150)
        return try { listenWithSystemInner(ctx) } finally { AudioRecorderHelper.releaseForegroundMic() }
    }

    private suspend fun listenWithSystemInner(ctx: Context): String? = withContext(Dispatchers.Main) {
        val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(ctx) }.getOrNull()
        if (recognizer == null) {
            _ui.update { it.copy(problem = "Speech recognition could not be started on this phone.") }
            return@withContext null
        }
        val result = CompletableDeferred<String?>()
        try {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) { level.set(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { _ui.update { it.copy(phase = Phase.THINKING) } }
                override fun onError(error: Int) {
                    // Real failures end the turn with a reason; only "heard nothing" counts as a miss.
                    // (Every error used to count as a miss, so voice quietly gave up after three.)
                    val problem = when (error) {
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> { result.complete(null); return }
                        SpeechRecognizer.ERROR_NO_MATCH -> { result.complete(""); return }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mine needs microphone access for voice."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_AUDIO ->
                            "The microphone is busy. Close other apps using it, or turn off listening for a moment."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                            "Android's speech service needs internet. Download the offline speech model in Settings → Models."
                        else -> "Speech recognition stopped (code $error). Tap the orb to try again."
                    }
                    _ui.update { it.copy(problem = problem) }
                    result.complete(null)
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    result.complete(text)
                }
                override fun onPartialResults(partial: Bundle?) {
                    val text = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!text.isNullOrBlank()) _ui.update { it.copy(heard = text) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_END_MS)
            recognizer.startListening(intent)
            withTimeoutOrNull(MAX_UTTERANCE_MS + 5_000) { result.await() } ?: ""
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            _ui.update { it.copy(problem = "Speech recognition error: ${t.message ?: t.javaClass.simpleName}") }
            null
        } finally {
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
            level.set(0f)
        }
    }
}
