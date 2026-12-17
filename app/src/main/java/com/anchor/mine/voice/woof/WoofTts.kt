// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice.woof

import android.content.Context
import com.anchor.core.voice.ModelCatalog
import com.anchor.core.voice.woof.WoofConfig
import com.anchor.core.voice.woof.WoofNormalizer
import com.anchor.core.voice.woof.WoofRespeller
import com.anchor.core.voice.woof.WoofSynth
import com.anchor.mine.models.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Underdog Woof as one of Mine's voices ("Voice by Underdog Woof", underdog.ai).
 *
 * Loaded lazily and kept loaded (about 60 MB of RAM); released on delete, reinstall or low memory.
 * Every failure (missing files, a runtime that won't load, a bad export) leaves Woof unavailable
 * and Mine uses its other voices, so speaking never breaks because of it.
 */
object WoofTts {

    const val ID = "tts-underdog-woof"
    val VOICES = listOf("juno" to "Juno", "mira" to "Mira")

    /** The voice picked in Settings → Models ("juno" / "mira"). Set from settings. */
    @Volatile var voice: String = "juno"

    private class Loaded(val cfg: WoofConfig, val graphs: WoofOrtGraphs, val synth: WoofSynth, val respeller: WoofRespeller)

    @Volatile private var loaded: Loaded? = null
    @Volatile var lastError: String? = null
        private set
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var warming: Job? = null
    @Volatile private var lastTry = 0L

    fun dir(context: Context) = File(File(context.filesDir, "models"), ModelCatalog.TTS_UNDERDOG_WOOF.installDir)

    fun isInstalled(context: Context): Boolean {
        val d = dir(context)
        return File(d, ModelManager.MARKER).exists() && ModelCatalog.TTS_UNDERDOG_WOOF.requiredFiles.all { File(d, it).isFile }
    }

    val sampleRate: Int get() = loaded?.cfg?.sampleRate ?: 24_000

    /** Loads in the background so the first spoken reply doesn't wait for it. */
    fun prewarm(context: Context) {
        if (loaded != null || warming?.isActive == true) return
        // Called often (every state change while Woof is the voice): retry a failed load at most every 30 s.
        val now = System.currentTimeMillis()
        if (now - lastTry < 30_000L) return
        lastTry = now
        if (!isInstalled(context)) return
        val app = context.applicationContext
        warming = scope.launch { load(app) }
    }

    /** The loaded engine, waiting up to [timeoutMs] for a load in progress (or starting one). */
    suspend fun ready(context: Context, timeoutMs: Long): Boolean {
        if (loaded != null) return true
        if (!isInstalled(context)) return false
        if (warming?.isActive != true && lastError == null) lastTry = 0L
        prewarm(context)
        withTimeoutOrNull(timeoutMs) { warming?.join() }
        return loaded != null
    }

    private fun load(context: Context): Loaded? = synchronized(lock) {
        loaded?.let { return it }
        try {
            val d = dir(context)
            val cfg = WoofConfig.parse(File(d, WoofConfig.FILE).readText())
            val graphs = WoofOrtGraphs(d, cfg)
            val lex = File(d, "respell.tsv").takeIf { it.isFile }?.let { runCatching { WoofRespeller.parse(it.readText()) }.getOrNull() } ?: WoofRespeller.EMPTY
            Loaded(cfg, graphs, WoofSynth(graphs, cfg), lex).also {
                loaded = it
                lastError = null
                com.anchor.core.devlog.DevLog.event("job", "Woof voice loaded", "${cfg.layers} layers, ${cfg.voices.keys}, lexicon ${lex.size}")
            }
        } catch (t: Throwable) {
            // UnsatisfiedLinkError (a libonnxruntime.so clash) lands here too: Woof just stays off.
            lastError = t.message ?: t.javaClass.simpleName
            com.anchor.core.devlog.DevLog.event("job", "Woof voice couldn't load", lastError)
            null
        }
    }

    /** Text Woof can say as-is: written-out numbers, dates, money; respelled names; only its characters. */
    fun prepare(text: String): String? {
        val l = loaded ?: return null
        return WoofNormalizer.normalize(text, l.respeller, l.cfg.vocab.chars)
    }

    /**
     * Speaks [text] clause by clause through [onPiece] (24 kHz float PCM). Returns false when
     * Woof isn't loaded, failed, or [cancelled] said stop.
     */
    fun synthesize(text: String, cancelled: () -> Boolean, onPiece: (FloatArray) -> Unit): Boolean {
        return synchronized(lock) {
            val l = loaded ?: return@synchronized false
            val prepared = WoofNormalizer.normalize(text, l.respeller, l.cfg.vocab.chars).takeIf { it.isNotBlank() }
                ?: return@synchronized false
            try {
                l.synth.speak(voice, prepared, cancelled, onPiece)
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
                com.anchor.core.devlog.DevLog.event("job", "Woof failed on a sentence", lastError)
                false
            }
        }
    }

    /** Frees the model (it waits for a sentence in progress). */
    fun release() {
        warming?.cancel()
        lastTry = 0L
        synchronized(lock) {
            loaded?.graphs?.close()
            loaded = null
        }
    }
}
