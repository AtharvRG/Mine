// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.retrieval

import com.anchor.core.retrieval.Embedder
import com.anchor.core.retrieval.QuantVector
import com.anchor.core.voice.ModelCatalog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * The embedder the app hands to retrieval: the model picked in Settings → Models, or the built-in
 * projection when none is installed. Switching changes [version], so old vectors are ignored by
 * search until the re-index writes new ones.
 *
 * Fixes over the first version:
 * - A model is never closed while a call is still running on it (closing an ONNX session mid-run
 *   crashed the call, which then silently reverted the app to the fallback for good).
 * - One bad call no longer drops the chosen model. It falls back for that call only; three failures
 *   in a row disable the model and record why in [lastError], so the UI can say so instead of
 *   pretending the model is in use.
 * - Switches are serialised, so startup loading and a user tap can't race each other.
 */
class SwitchableEmbedder(private val fallback: Embedder) : Embedder {
    private class Slot(val embedder: Embedder, val entryId: String?) {
        val inFlight = AtomicInteger(0)
        @Volatile var retired = false
        fun closeIfIdle() {
            if (retired && inFlight.get() == 0) (embedder as? Closeable)?.let { runCatching { it.close() } }
        }
    }

    @Volatile private var slot = Slot(fallback, null)
    private val switchLock = Mutex()
    private val failures = AtomicInteger(0)

    /** Why the chosen model isn't in use, or null. Plain words for the Models screen. */
    @Volatile var lastError: String? = null
        private set

    /** Catalog id of the model in use, or null for the built-in fallback. */
    val activeId: String? get() = slot.entryId

    override val version: String get() = slot.embedder.version
    override val dim: Int get() = slot.embedder.dim

    override suspend fun embed(texts: List<String>, kind: Embedder.Kind): List<QuantVector> {
        var s: Slot
        while (true) {
            s = slot
            s.inFlight.incrementAndGet()
            if (!s.retired && slot === s) break
            s.inFlight.decrementAndGet()
            s.closeIfIdle()
        }
        try {
            val out = s.embedder.embed(texts, kind)
            failures.set(0)
            return out
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (s.entryId != null && failures.incrementAndGet() >= MAX_FAILURES && slot === s) {
                lastError = "Stopped using this model after repeated errors: ${t.message ?: t.javaClass.simpleName}"
                swapTo(Slot(fallback, null))
            }
            // Vectors must match the version search reads, so a fallback call only stands in when
            // the slot itself is already the fallback; otherwise this item is simply not embedded
            // this time and keyword search still finds it.
            if (s.entryId == null) throw t
            return emptyList()
        } finally {
            s.inFlight.decrementAndGet()
            s.closeIfIdle()
        }
    }

    /**
     * Activates [entry] from [dir], or the fallback when either is null. Returns true on success
     * (or when the fallback was asked for). On failure the previous model stays in use.
     */
    suspend fun use(entry: ModelCatalog.Entry?, dir: File?): Boolean = switchLock.withLock {
        if (entry == null || dir == null) {
            lastError = null
            swapTo(Slot(fallback, null))
            return@withLock true
        }
        if (slot.entryId == entry.id) return@withLock true
        val next = try {
            OnnxEmbedder(entry, dir).also { emb ->
                try {
                    probe(emb)
                } catch (t: Throwable) {
                    runCatching { emb.close() }
                    throw t
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            lastError = "${entry.name} wouldn't load: ${t.message ?: t.javaClass.simpleName}"
            return@withLock false
        }
        lastError = null
        failures.set(0)
        swapTo(Slot(next, entry.id))
        true
    }

    /** A model that loads but can't embed a word is caught here, before it replaces a working one. */
    private suspend fun probe(e: OnnxEmbedder) {
        val v = e.embed(listOf("hello"), Embedder.Kind.DOCUMENT)
        require(v.isNotEmpty()) { "produced no vector" }
    }

    private fun swapTo(next: Slot) {
        val old = slot
        slot = next
        if (old !== next && old.embedder !== fallback) {
            old.retired = true
            old.closeIfIdle()
        }
    }

    private companion object {
        const val MAX_FAILURES = 3
    }
}
