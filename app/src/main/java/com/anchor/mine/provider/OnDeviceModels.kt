// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.provider

import android.content.Context
import com.anchor.core.voice.ModelAssetKind
import com.anchor.core.voice.ModelCatalog
import com.anchor.mine.models.ModelManager
import java.io.File

/**
 * Which on-device chat model the backup uses, readable without the database.
 *
 * The choice is a setting ([ModelCatalog.KEY_ACTIVE_LLM]) like every other, so it is exported
 * and restored with the rest; it is mirrored here so the engine can read it synchronously at the
 * moment a reply is needed, even in a process started by a notification reply.
 */
object OnDeviceModels {

    private const val PREFS = "mine_ondevice"
    private const val KEY_ACTIVE = "active_llm"
    /** A model copied by hand before downloads existed. Still honoured. */
    const val LEGACY_FILE = "gemma-2b-it.litertlm"

    data class Resolved(val entryId: String?, val path: String, val family: ModelCatalog.LlmFamily, val contextTokens: Int)

    fun activeId(context: Context): String? =
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE, null) }
            .getOrNull()?.takeIf { it.isNotBlank() }

    fun setActive(context: Context, id: String?) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACTIVE, id.orEmpty()).apply()
        }
    }

    /** The model file for [e] when it is fully downloaded (verified, marker written), else null. */
    fun installedFile(context: Context, e: ModelCatalog.Entry): File? {
        if (e.kind != ModelAssetKind.LLM) return null
        val dir = File(File(context.filesDir, "models"), e.installDir)
        val f = File(dir, ModelCatalog.LLM_FILE)
        return f.takeIf { it.isFile && it.length() > 0 && File(dir, ModelManager.MARKER).exists() }
    }

    fun installed(context: Context): List<ModelCatalog.Entry> =
        ModelCatalog.ALL.filter { it.kind == ModelAssetKind.LLM && it.runnable && installedFile(context, it) != null }

    /**
     * The model to run: the chosen one if it is installed; otherwise any installed one (so a
     * cleared choice never silently turns the backup off); otherwise a hand-copied Gemma file.
     * Null means there is none, and the built-in rule replies are used.
     */
    fun resolve(context: Context): Resolved? {
        val chosen = activeId(context)?.let { ModelCatalog.byId(it) }
        val entry = chosen?.takeIf { installedFile(context, it) != null } ?: installed(context).firstOrNull()
        if (entry != null) {
            val spec = entry.llm ?: return null
            val file = installedFile(context, entry) ?: return null
            return Resolved(entry.id, file.absolutePath, spec.family, spec.contextTokens)
        }
        val legacy = File(File(context.filesDir, "models"), LEGACY_FILE)
        // Old Gemma 2B exports used a 1280-token cache; assume the small one.
        return if (legacy.isFile && legacy.length() > 0) Resolved(null, legacy.absolutePath, ModelCatalog.LlmFamily.GEMMA, 1280) else null
    }

    /** Total RAM in whole gigabytes (rounded), or null when Android won't say. */
    fun deviceRamGb(context: Context): Int? = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        ((info.totalMem + 512L * 1024 * 1024) / (1024L * 1024 * 1024)).toInt()
    }.getOrNull()
}
