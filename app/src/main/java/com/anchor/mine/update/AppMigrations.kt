// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.update

import android.util.Log
import com.anchor.core.storage.Storage
import com.anchor.mine.BuildConfig

/**
 * One-time steps that run the first time a new version opens, after the database's own schema
 * migrations (MineDatabaseHelper). Each step is keyed by the versionCode that introduced it and
 * runs once, in order, even when the user jumps several versions. A step that fails is logged
 * and retried on the next start; the version marker only moves past steps that succeeded.
 *
 * Add a step here whenever a release changes what saved settings or data mean.
 */
object AppMigrations {
    private const val KEY = "app.version_code"
    private const val TAG = "AppMigrations"

    private val steps: List<Pair<Int, suspend (Storage) -> Unit>> = listOf(
        // 1.1.0: what's new moved from the chat into Settings → Updates; flag it once.
        10_100 to { s -> s.saveSetting(UpdateManager.KEY_CHANGELOG_UNSEEN, "1") },
        // 1.1.0: notification reading in "without listening" mode reads chosen apps only;
        // existing users keep their old behaviour (independent stays off) — nothing to rewrite.
        // 1.1.0: change cards are undoable forever; nothing stored needs changing.
    )

    /** Returns true when this start is the first of a newer version. */
    suspend fun run(storage: Storage): Boolean {
        val current = BuildConfig.VERSION_CODE
        val last = storage.getSetting(KEY)?.toIntOrNull()
        if (last == null) {
            // Fresh install (or first run of a build that has migrations): nothing to migrate.
            storage.saveSetting(KEY, current.toString())
            return false
        }
        if (last == current) return false
        if (last > current) {
            // Downgrades aren't supported (blueprint 92 §3.5); remember it for Diagnostics.
            Log.w(TAG, "Running an older build ($current) over data from $last")
            storage.saveSetting("app.downgraded_from", last.toString())
            storage.saveSetting(KEY, current.toString())
            return false
        }
        var reached = last
        for ((code, step) in steps.sortedBy { it.first }) {
            if (code <= last || code > current) continue
            try {
                step(storage)
                reached = code
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.e(TAG, "Step $code failed; will retry next start", e)
                storage.saveSetting(KEY, reached.toString())
                return true
            }
        }
        storage.saveSetting(KEY, current.toString())
        storage.saveSetting("app.updated_from", last.toString())
        return true
    }
}
