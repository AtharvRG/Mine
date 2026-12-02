// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.SharedFakeStorage
import com.anchor.core.models.Edge
import com.anchor.core.models.EdgeTypes
import com.anchor.core.models.Node
import com.anchor.core.time.Clock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphReasonerTest {

    private val day = 24L * 3600_000L
    private class TestClock(var t: Long) : Clock { override fun now(): Long = t }

    private val clock = TestClock(100 * 24L * 3600_000L)
    private val storage = SharedFakeStorage(clock)

    /** Records what the reasoner asked for and applies it to the fake, like the gateway would. */
    private inner class FakeActions : GraphActions {
        val statuses = mutableListOf<Pair<String, String>>()
        val moved = mutableListOf<Pair<String, String>>()
        val removed = mutableListOf<String>()
        override suspend fun setStatus(nodeId: String, status: String): Boolean {
            statuses += nodeId to status
            val i = storage.activeNodes.indexOfFirst { it.id == nodeId }
            if (i < 0) return false
            storage.activeNodes[i] = storage.activeNodes[i].copy(status = status, closedAt = clock.t, updatedAt = clock.t)
            return true
        }
        override suspend fun moveChild(edge: Edge, newParentId: String): Boolean {
            moved += edge.srcId to newParentId
            storage.deleteEdge(edge.id)
            storage.saveEdge(edge.copy(id = edge.id + "_m", dstId = newParentId))
            return true
        }
        override suspend fun removeEdge(edge: Edge): Boolean { removed += edge.id; storage.deleteEdge(edge.id); return true }
    }

    private val actions = FakeActions()
    private val reasoner = GraphReasoner(storage, clock, actions)

    private fun node(id: String, title: String, type: String = "task", status: String = "active", created: Long = clock.t - 2 * day,
                     due: Long? = null, severity: Int = 0, closedAt: Long? = null) =
        Node(id = id, type = type, title = title, status = status, createdAt = created, updatedAt = closedAt ?: created,
            closedAt = closedAt, dueAt = due, severity = severity).also { storage.activeNodes.add(it) }

    private fun edge(src: String, dst: String, type: String, source: String = "extracted", updated: Long = clock.t - day) =
        Edge(id = "e_${src}_${dst}_$type", srcId = src, dstId = dst, type = type, source = source, createdAt = updated, updatedAt = updated)
            .also { runBlocking { storage.saveEdge(it) } }

    @Test fun `achieved goal asks whether its open steps are moot, and closing them goes through actions`() = runBlocking {
        node("n_goal", "Run a 10k", type = "goal", status = "done", closedAt = clock.t - 3600_000L)
        node("n_a", "Buy running shoes")
        node("n_b", "Week 6 long run")
        node("n_c", "Warm-up plan", status = "done")
        edge("n_a", "n_goal", EdgeTypes.PART_OF); edge("n_b", "n_goal", EdgeTypes.PART_OF); edge("n_c", "n_goal", EdgeTypes.PART_OF)

        assertEquals(1, reasoner.sweep(force = true))
        val s = reasoner.open().single()
        assertEquals(GraphSuggestion.MOOT, s.kind)
        assertEquals(setOf("n_a", "n_b"), s.targetIds.toSet())
        assertTrue(s.title.contains("Run a 10k"))

        val msg = reasoner.resolve(s.id, accept = true)
        assertEquals("Closed 2 steps", msg)
        assertEquals(setOf("n_a" to "cancelled", "n_b" to "cancelled"), actions.statuses.toSet())
        assertTrue(reasoner.open().isEmpty())
        // Answered once: never asked again, even if a step is reopened.
        storage.activeNodes[storage.activeNodes.indexOfFirst { it.id == "n_a" }] = storage.activeNodes.first { it.id == "n_a" }.copy(status = "active")
        assertEquals(0, reasoner.sweep(force = true))
    }

    @Test fun `dropped goal proposes cancelling its steps`() = runBlocking {
        node("n_trip", "Goa trip", type = "project", status = "cancelled", closedAt = clock.t - 3600_000L)
        node("n_t", "Book train")
        edge("n_t", "n_trip", EdgeTypes.PART_OF)
        reasoner.sweep(force = true)
        val s = reasoner.open().single()
        assertEquals(GraphSuggestion.DROP_CHILDREN, s.kind)
        assertEquals("Cancel them", s.primaryLabel)
        assertEquals("Dismissed", reasoner.resolve(s.id, accept = false))
        assertTrue(actions.statuses.isEmpty())
    }

    @Test fun `a done prerequisite unblocks only what nothing else holds up`() = runBlocking {
        node("n_api", "Build the API", status = "done", closedAt = clock.t - 3600_000L)
        node("n_db", "Set up the database")
        node("n_demo", "Demo for Ravi")
        node("n_app", "Ship the app")
        edge("n_demo", "n_api", EdgeTypes.DEPENDS_ON)
        edge("n_app", "n_api", EdgeTypes.DEPENDS_ON); edge("n_app", "n_db", EdgeTypes.DEPENDS_ON)
        reasoner.sweep(force = true)
        val s = reasoner.open().single()
        assertEquals(GraphSuggestion.UNBLOCKED, s.kind)
        assertEquals(listOf("n_demo"), s.targetIds)
        assertEquals("Started", reasoner.resolve(s.id, accept = true))
        assertEquals(listOf("n_demo" to "in_progress"), actions.statuses)
    }

    @Test fun `replaced item offers to move its open steps to the replacement`() = runBlocking {
        node("n_old", "Old portfolio site", type = "project", status = "superseded", closedAt = clock.t - 3600_000L)
        node("n_new", "New portfolio in Next.js", type = "project")
        node("n_s", "Write the about page")
        edge("n_new", "n_old", EdgeTypes.SUPERSEDES)
        edge("n_s", "n_old", EdgeTypes.PART_OF)
        reasoner.sweep(force = true)
        val s = reasoner.open().single()
        assertEquals(GraphSuggestion.MOVE_CHILDREN, s.kind)
        assertEquals("n_new", s.extra)
        assertEquals("Moved 1 step", reasoner.resolve(s.id, accept = true))
        assertEquals(listOf("n_s" to "n_new"), actions.moved)
    }

    @Test fun `old closures are left alone on first run`() = runBlocking {
        node("n_goal", "Learn chess", type = "goal", status = "done", closedAt = clock.t - 30 * day)
        node("n_a", "Read a book")
        edge("n_a", "n_goal", EdgeTypes.PART_OF)
        storage.saveSetting(GraphReasoner.KEY_GARDEN_AT, clock.t.toString())
        assertEquals(0, reasoner.sweep(force = true))
    }

    @Test fun `gardener finds duplicates, clashes and empty projects, and removes broken links`() = runBlocking {
        node("n_1", "Call the bank about the card", created = clock.t - 5 * day)
        node("n_2", "call the bank about my card!", created = clock.t - day)
        node("n_ex", "Maths exam", type = "event", due = clock.t + 2 * day, severity = 3)
        node("n_party", "Riya's birthday party", type = "event", due = clock.t + 2 * day + 10 * 60_000L)
        node("n_p", "Learn Spanish", type = "project", created = clock.t - 40 * day)
        edge("n_gone", "n_p", EdgeTypes.RELATES_TO)
        val added = reasoner.sweep(force = true)
        val kinds = reasoner.open().map { it.kind }.toSet()
        assertEquals(3, added)
        assertEquals(setOf(GraphSuggestion.DUPLICATE, GraphSuggestion.CONFLICT, GraphSuggestion.EMPTY_PROJECT), kinds)
        assertNull(storage.getEdge("e_n_gone_n_p_${EdgeTypes.RELATES_TO}"))
        val dup = reasoner.open().first { it.kind == GraphSuggestion.DUPLICATE }
        assertEquals(listOf("n_1", "n_2"), dup.targetIds) // keeps the older
        reasoner.resolve(dup.id, accept = true)
        assertEquals(listOf("n_2" to "cancelled"), actions.statuses)
        // The gardener waits a week before running again.
        clock.t += day
        node("n_3", "Book dentist"); node("n_4", "book the dentist")
        assertEquals(0, reasoner.sweep(force = true))
    }

    @Test fun `declining a stored clash removes or weakens the link`() = runBlocking {
        node("n_a", "Gym at 7", type = "event", due = clock.t + day)
        node("n_b", "Standup at 7", type = "event", due = clock.t + 3 * day)
        edge("n_a", "n_b", EdgeTypes.CONFLICTS_WITH)
        reasoner.sweep(force = true)
        val s = reasoner.open().single { it.kind == GraphSuggestion.CONFLICT }
        reasoner.resolve(s.id, accept = false)
        assertEquals(listOf("e_n_a_n_b_${EdgeTypes.CONFLICTS_WITH}"), actions.removed)
    }

    @Test fun `a kind declined again and again is muted`() = runBlocking {
        val store = reasoner.store
        repeat(4) { store.record(GraphSuggestion.EMPTY_PROJECT, accepted = false) }
        assertTrue(store.tallies()[GraphSuggestion.EMPTY_PROJECT]!!.muted)
        store.record(GraphSuggestion.MOOT, accepted = true)
        repeat(4) { store.record(GraphSuggestion.MOOT, accepted = false) }
        assertFalse(store.tallies()[GraphSuggestion.MOOT]!!.muted)
        node("n_p", "Learn Spanish", type = "project", created = clock.t - 40 * day)
        assertEquals(0, reasoner.sweep(force = true))
    }

    @Test fun `suggestions that no longer apply disappear`() = runBlocking {
        node("n_goal", "Run a 10k", type = "goal", status = "done", closedAt = clock.t - 3600_000L)
        node("n_a", "Buy running shoes")
        edge("n_a", "n_goal", EdgeTypes.PART_OF)
        reasoner.sweep(force = true)
        assertEquals(1, reasoner.open().size)
        actions.setStatus("n_a", "done")
        assertTrue(reasoner.open().isEmpty())
    }

    @Test fun `links fade without mention and strengthen when mentioned`() = runBlocking {
        val now = clock.t
        val e = Edge("e1", "a", "b", EdgeTypes.SUPPORTS, weight = 1.0, createdAt = now - 45 * day, updatedAt = now - 45 * day)
        assertEquals(0.5, GraphWeights.effective(e, now), 1e-9)
        val user = e.copy(source = "user", createdAt = now - 400 * day, updatedAt = now - 400 * day)
        assertEquals(GraphWeights.USER_FLOOR, GraphWeights.effective(user, now), 1e-9)
        assertEquals(0.85, GraphWeights.reinforced(e, now).weight, 1e-9)

        node("n_a", "Finish the portfolio site")
        node("n_b", "Apply to internships")
        edge("n_a", "n_b", EdgeTypes.SUPPORTS, updated = now - 10 * day)
        assertEquals(1, reasoner.onUserMessage("ok I'll finish the portfolio site tonight"))
        val after = storage.getEdge("e_n_a_n_b_${EdgeTypes.SUPPORTS}")!!
        assertEquals(now, after.updatedAt)
        // Within the cooldown nothing is written again.
        assertEquals(0, reasoner.onUserMessage("portfolio site again"))
    }

    @Test fun `chat context shows clashes, blockers and old promises, with numbers only in dev mode`() = runBlocking {
        val now = clock.t
        node("n_exam", "Maths exam", type = "event", due = now + day, severity = 3)
        node("n_trip", "Trek with friends", type = "event", due = now + day)
        node("n_ravi", "Ravi", type = "person")
        node("n_notes", "Send Ravi the notes", type = "commitment", created = now - 21 * day)
        node("n_slides", "Finish exam revision slides")
        edge("n_exam", "n_trip", EdgeTypes.CONFLICTS_WITH)
        edge("n_notes", "n_ravi", EdgeTypes.INVOLVES)
        edge("n_exam", "n_slides", EdgeTypes.DEPENDS_ON)
        val gc = GraphContext(storage, clock)

        val block = gc.block("should I go on the trek before my maths exam?", { it.removePrefix("n_") }, compact = false, devMode = false)
        assertNotNull(block)
        assertTrue(block!!, block.contains("CLASHES with trip “Trek with friends”"))
        assertTrue(block, block.contains("blocked by slides “Finish exam revision slides” (not done yet)"))
        assertFalse(block, block.contains("[s"))

        val ravi = gc.block("what do I owe Ravi?", { it.removePrefix("n_") }, compact = false, devMode = true)!!
        assertTrue(ravi, ravi.contains("promised Ravi: notes “Send Ravi the notes”, 3 weeks ago"))
        assertTrue(ravi, ravi.contains("[s"))

        assertNull(gc.block("hello there", { it }, compact = false, devMode = false))
    }

    @Test fun `hybrid score weighs text, graph, recency and severity`() {
        val gc = GraphContext(storage, clock)
        val n = Node("n", "task", "Thing", "active", createdAt = clock.t, updatedAt = clock.t, severity = 3)
        val s = gc.score(n, textRank = null, mentioned = true, graph = 1.0, now = clock.t, focus = true)
        assertEquals(1.0, s.score, 1e-9)
        val weak = gc.score(n.copy(severity = 0, updatedAt = clock.t - 28 * day, createdAt = clock.t - 28 * day), textRank = 3, mentioned = false, graph = 0.0, now = clock.t, focus = false)
        assertTrue(weak.score < 0.3)
    }

    @Test fun `suggestions survive a round trip through settings`() {
        val s = GraphSuggestion("g1", GraphSuggestion.MOOT, "moot:x", "T “q”", "sub", "Close them", "Keep them", "x", listOf("a", "b"), null, 5L, 0.7)
        assertEquals(listOf(s), GraphSuggestionStore.decode(GraphSuggestionStore.encode(listOf(s))))
        assertTrue(GraphSuggestionStore.decode("not json").isEmpty())
    }
}
