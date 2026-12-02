// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.storage

import com.anchor.core.SharedFakeStorage
import com.anchor.core.models.Node
import com.anchor.core.time.Clock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 8: the fake must filter like AndroidStorage. People and places are context, never
 * to-dos: they're kept out of ranking, counts, stale, urgent and the home list.
 */
class ContextOnlyParityTest {
    private val day = 24L * 3600_000L
    private val now = 400 * day
    private val storage = SharedFakeStorage(object : Clock { override fun now() = now })

    private fun add(id: String, type: String, age: Long, due: Long? = null) {
        storage.activeNodes += Node(id = id, type = type, title = id, status = "active", createdAt = now - age, updatedAt = now - age, dueAt = due)
    }

    @Test fun `people and places never count as to-dos`() = runBlocking {
        add("task", "task", day, due = now - 3600_000L)
        add("ravi", "person", day)
        add("home", "place", day)
        add("oldRavi", "person", 60 * day)
        add("oldTask", "task", 60 * day)

        assertEquals(listOf("task"), storage.getRankedCandidates(now, 30 * day).map { it.id })
        assertEquals(1, storage.getActiveNodeCounts(now, 30 * day).totalOpen)
        assertEquals(listOf("oldTask"), storage.getStaleNodes(now, 30 * day).map { it.id })
        assertTrue(storage.getUrgentNodes().none { it.type == "person" || it.type == "place" })
        assertTrue(storage.getHomePriorityList(now).none { it.type == "person" || it.type == "place" })
        // They are still memory: the full active list keeps them.
        assertTrue(storage.getActiveNodes(50).any { it.id == "ravi" })
    }
}
