// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.models.Edge
import com.anchor.core.storage.Storage
import kotlin.math.max
import kotlin.math.pow

/**
 * How strong a link is right now. A link fades when neither end is mentioned (half-life
 * [HALF_LIFE_DAYS]) and strengthens each time one is. The stored `weight` is the strength at
 * `updated_at`; the current value is computed on read, so fading costs no writes.
 * Links the user made never fade below [USER_FLOOR].
 */
object GraphWeights {
    const val HALF_LIFE_DAYS = 45.0
    const val MAX = 3.0
    const val BUMP = 0.35
    const val USER_FLOOR = 0.3
    const val FLOOR = 0.05
    /** One reinforcement per link per this long, so a chatty hour isn't a write storm. */
    const val BUMP_COOLDOWN_MS = 6L * 3600_000L
    private const val DAY_MS = 24.0 * 3600_000.0

    fun effective(e: Edge, now: Long): Double {
        val last = max(e.updatedAt, e.createdAt)
        val days = ((now - last).coerceAtLeast(0L)) / DAY_MS
        val floor = if (e.source == "user") USER_FLOOR else FLOOR
        return max(floor, e.weight.coerceIn(0.0, MAX) * 0.5.pow(days / HALF_LIFE_DAYS))
    }

    /** The link after one more mention: what's left of it, plus [BUMP]. */
    fun reinforced(e: Edge, now: Long): Edge =
        e.copy(weight = (effective(e, now) + BUMP).coerceAtMost(MAX), updatedAt = now)

    /** The link after the user said it was wrong (a rejected clash, say). */
    fun weakened(e: Edge, now: Long, factor: Double = 0.4): Edge =
        e.copy(weight = (effective(e, now) * factor).coerceAtLeast(FLOOR), updatedAt = now)

    /** Strengthens every live link touching [nodeIds]. Returns how many changed. */
    suspend fun reinforce(storage: Storage, nodeIds: Collection<String>, now: Long, ignoreCooldown: Boolean = false): Int {
        var n = 0
        val seen = HashSet<String>()
        for (id in nodeIds.toSet()) {
            val edges = runCatching { storage.getEdgesForSource(id) + storage.getEdgesForDestination(id) }.getOrDefault(emptyList())
            for (e in edges) {
                if (e.deletedAt != null || !seen.add(e.id)) continue
                if (!ignoreCooldown && now - e.updatedAt < BUMP_COOLDOWN_MS) continue
                runCatching { storage.saveEdge(reinforced(e, now)) }.onSuccess { n++ }
            }
        }
        return n
    }
}
