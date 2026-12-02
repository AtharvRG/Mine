// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.retrieval

import ai.onnxruntime.OrtEnvironment

/**
 * The one way Mine starts ONNX Runtime (search models and the Woof voice).
 *
 * When the runtime's native library fails to load, Java reports the real reason exactly once
 * (an UnsatisfiedLinkError or an ExceptionInInitializerError around it). Every later use only
 * says "Could not initialize class ai.onnxruntime.OrtEnvironment", which is what the Models
 * screen used to show. This keeps the first reason and repeats it, so the user and the dev log
 * see why, and a second model never retries a runtime that is known to be broken.
 */
object OrtRuntime {

    @Volatile private var failure: String? = null

    /** Why the runtime can't start on this phone, or null when it started (or was never tried). */
    val lastFailure: String? get() = failure

    fun environment(): OrtEnvironment {
        failure?.let { throw IllegalStateException(it) }
        return try {
            OrtEnvironment.getEnvironment()
        } catch (t: Throwable) {
            val reason = describe(t)
            failure = reason
            com.anchor.core.devlog.DevLog.event("job", "ONNX Runtime couldn't start", reason)
            throw IllegalStateException(reason, t)
        }
    }

    /** Plain words plus the root technical cause. */
    internal fun describe(t: Throwable): String {
        var root: Throwable = t
        while (true) {
            val c = root.cause ?: break
            if (c === root) break
            root = c
        }
        val detail = (root.message ?: root.javaClass.simpleName).take(240)
        val hint = when {
            root is UnsatisfiedLinkError || detail.contains("dlopen", true) || detail.contains("symbol", true) ->
                "its native library didn't load (usually two copies of libonnxruntime.so clashing)"
            detail.contains("API version", true) || detail.contains("version", true) ->
                "the bundled runtime version doesn't match"
            else -> "it failed to start"
        }
        return "ONNX Runtime couldn't start on this phone: $hint. Detail: $detail"
    }
}
