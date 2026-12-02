// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.models.Edge
import com.anchor.core.models.EdgeTypes
import com.anchor.core.models.Node
import com.anchor.core.models.NodeTypes
import com.anchor.core.storage.Storage
import com.anchor.core.time.Clock
import java.util.UUID

/**
 * The changes a suggestion may make, always through the gateway (op log, undo).
 * Kept as an interface so the reasoner is tested without a full gateway.
 */
interface GraphActions {
    /** done | cancelled | in_progress …; false when the gateway refused. */
    suspend fun setStatus(nodeId: String, status: String): Boolean
    /** Re-points a `part_of` link to a new parent. */
    suspend fun moveChild(edge: Edge, newParentId: String): Boolean
    /** Removes a link the user said was wrong. */
    suspend fun removeEdge(edge: Edge): Boolean
}

/**
 * The life graph reasoning about itself (Phase 7).
 *
 * - When a root item closes (it has steps, dependents or a replacement), it asks the right
 *   question in the Inbox: achieved goal → are its open steps moot; dropped goal → cancel them
 *   too; done prerequisite → the dependent is unblocked; replaced item → move its open steps over.
 * - Once a week the gardener looks for duplicates, clashes and empty projects, and quietly
 *   removes links whose ends no longer exist.
 * - Mentions strengthen links ([GraphWeights]); answers teach it ([GraphSuggestionStore]).
 *
 * Closed roots are found by sweeping the graph, not by hooking every status change, so items
 * closed from an alarm notification, a widget or an import are handled the same way. Every
 * suggestion has a stable key; a key that was answered is never suggested again.
 */
class GraphReasoner(
    private val storage: Storage,
    private val clock: Clock,
    private val actions: GraphActions,
) {
    val store = GraphSuggestionStore(storage)
    @Volatile private var lastSweep = 0L

    // ------------------------------------------------------------------------------- sweep

    /** Finds new questions to ask. Cheap and idempotent; throttled unless [force]. Returns how many were added. */
    suspend fun sweep(force: Boolean = false): Int {
        val now = clock.now()
        if (!force && now - lastSweep < SWEEP_THROTTLE_MS) return 0
        lastSweep = now
        val since = maxOf(
            storage.getSetting(KEY_SWEEP_AT)?.toLongOrNull()?.minus(SWEEP_OVERLAP_MS) ?: 0L,
            now - LOOKBACK_MS,
        )
        val edges = runCatching { storage.getAllEdges(EDGE_SCAN_LIMIT) }.getOrDefault(emptyList()).filter { it.deletedAt == null && it.dstKind == "node" }
        val nodes = NodeCache(storage)
        val fresh = ArrayList<GraphSuggestion>()
        fresh += closures(edges, nodes, since, now)
        val gardenAt = storage.getSetting(KEY_GARDEN_AT)?.toLongOrNull()
        if (gardenAt == null || now - gardenAt >= GARDEN_EVERY_MS) {
            fresh += garden(edges, nodes, now)
            storage.saveSetting(KEY_GARDEN_AT, now.toString())
        }
        storage.saveSetting(KEY_SWEEP_AT, now.toString())
        return add(fresh, nodes)
    }

    /** Open suggestions, with ones that no longer apply (targets closed or gone) dropped. */
    suspend fun open(): List<GraphSuggestion> {
        val list = store.open()
        if (list.isEmpty()) return list
        val nodes = NodeCache(storage)
        val valid = list.filter { stillApplies(it, nodes) }
        if (valid.size != list.size) store.save(valid)
        return valid
    }

    private suspend fun add(fresh: List<GraphSuggestion>, nodes: NodeCache): Int {
        if (fresh.isEmpty()) return 0
        val tallies = store.tallies()
        val seen = store.seenKeys()
        val current = store.open().filter { stillApplies(it, nodes) }
        val keys = current.map { it.key }.toHashSet()
        val added = fresh
            .filter { it.key !in keys && it.key !in seen && tallies[it.kind]?.muted != true }
            .distinctBy { it.key }
            .sortedByDescending { it.score }
            .take(MAX_NEW_PER_SWEEP)
        if (added.isEmpty() && current.size == store.open().size) return 0
        store.save(current + added)
        if (added.isNotEmpty()) com.anchor.core.devlog.DevLog.event("job", "Graph: ${added.size} new suggestion(s)", added.joinToString("\n") { "${it.kind} · ${it.title} · score ${"%.2f".format(it.score)}" })
        return added.size
    }

    private suspend fun stillApplies(s: GraphSuggestion, nodes: NodeCache): Boolean {
        val targets = s.targetIds.mapNotNull { nodes.get(it) }
        return when (s.kind) {
            GraphSuggestion.MOOT, GraphSuggestion.DROP_CHILDREN, GraphSuggestion.MOVE_CHILDREN -> {
                val root = s.rootId?.let { nodes.get(it) }
                root != null && root.status in CLOSED && targets.any { it.status in OPEN } &&
                    (s.kind != GraphSuggestion.MOVE_CHILDREN || s.extra?.let { nodes.get(it) }?.status in OPEN)
            }
            GraphSuggestion.UNBLOCKED, GraphSuggestion.EMPTY_PROJECT -> targets.isNotEmpty() && targets.all { it.status in OPEN }
            GraphSuggestion.DUPLICATE, GraphSuggestion.CONFLICT -> targets.size >= 2 && targets.all { it.status in OPEN }
            else -> false
        }
    }

    // ------------------------------------------------------------------------------- closures

    private suspend fun closures(edges: List<Edge>, nodes: NodeCache, since: Long, now: Long): List<GraphSuggestion> {
        val out = ArrayList<GraphSuggestion>()
        val byDst = edges.groupBy { it.dstId }
        val structural = setOf(EdgeTypes.PART_OF, EdgeTypes.DEPENDS_ON, EdgeTypes.SUPERSEDES)
        val roots = edges.filter { it.type in structural }.map { it.dstId }.toSet()
        for (rootId in roots) {
            val root = nodes.get(rootId) ?: continue
            if (root.status !in CLOSED || root.localOnly) continue
            val closedAt = root.closedAt ?: root.updatedAt
            if (closedAt < since) continue
            val incoming = byDst[rootId].orEmpty()
            val childEdges = incoming.filter { it.type == EdgeTypes.PART_OF }
            val openChildren = childEdges.mapNotNull { e -> nodes.get(e.srcId)?.takeIf { it.status in OPEN }?.let { e to it } }
            val replacement = incoming.filter { it.type == EdgeTypes.SUPERSEDES }
                .mapNotNull { nodes.get(it.srcId) }.firstOrNull { it.status in OPEN }
            val title = q(root.title)
            when {
                replacement != null && openChildren.isNotEmpty() -> out += GraphSuggestion(
                    id = newId(), kind = GraphSuggestion.MOVE_CHILDREN, key = "move:${root.id}:${replacement.id}",
                    title = "Move ${count(openChildren.size, "open step")} from $title to ${q(replacement.title)}?",
                    subtitle = list(openChildren.map { it.second.title }) + " · $title was replaced.",
                    primaryLabel = "Move them", secondaryLabel = "Leave them",
                    rootId = root.id, targetIds = openChildren.map { it.second.id }, extra = replacement.id,
                    createdAt = now, score = urgency(openChildren.map { it.second }, now, 0.8),
                )
                root.status == "done" && openChildren.isNotEmpty() -> out += GraphSuggestion(
                    id = newId(), kind = GraphSuggestion.MOOT, key = "moot:${root.id}",
                    title = "You finished $title. Still need ${if (openChildren.size == 1) "this step" else "these ${openChildren.size} steps"}?",
                    subtitle = list(openChildren.map { it.second.title }),
                    primaryLabel = "Close them", secondaryLabel = "Keep them",
                    rootId = root.id, targetIds = openChildren.map { it.second.id },
                    createdAt = now, score = urgency(openChildren.map { it.second }, now, 0.7),
                )
                root.status == "cancelled" && openChildren.isNotEmpty() -> out += GraphSuggestion(
                    id = newId(), kind = GraphSuggestion.DROP_CHILDREN, key = "drop:${root.id}",
                    title = "You dropped $title. Cancel its ${count(openChildren.size, "open step")} too?",
                    subtitle = list(openChildren.map { it.second.title }),
                    primaryLabel = "Cancel them", secondaryLabel = "Keep them",
                    rootId = root.id, targetIds = openChildren.map { it.second.id },
                    createdAt = now, score = urgency(openChildren.map { it.second }, now, 0.7),
                )
            }
            if (root.status == "done") {
                for (dep in incoming.filter { it.type == EdgeTypes.DEPENDS_ON }) {
                    val waiting = nodes.get(dep.srcId) ?: continue
                    if (waiting.status !in OPEN || waiting.localOnly) continue
                    // Only when nothing else still blocks it.
                    val others = storage.getEdgesForSource(waiting.id, EdgeTypes.DEPENDS_ON).filter { it.dstId != root.id }
                    if (others.any { nodes.get(it.dstId)?.status in OPEN }) continue
                    out += GraphSuggestion(
                        id = newId(), kind = GraphSuggestion.UNBLOCKED, key = "unblocked:${waiting.id}:${root.id}",
                        title = "${q(waiting.title)} is unblocked",
                        subtitle = "$title is done, so nothing is holding it up now.",
                        primaryLabel = "Start it", secondaryLabel = "Later",
                        rootId = root.id, targetIds = listOf(waiting.id),
                        createdAt = now, score = urgency(listOf(waiting), now, 0.9),
                    )
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------------------- gardener

    private suspend fun garden(edges: List<Edge>, nodes: NodeCache, now: Long): List<GraphSuggestion> {
        val out = ArrayList<GraphSuggestion>()
        // Links whose ends are gone are removed quietly (blueprint 13 §6: orphan edges are tombstoned).
        var removed = 0
        for (e in edges) {
            if (nodes.get(e.srcId) == null || nodes.get(e.dstId) == null) {
                if (runCatching { storage.deleteEdge(e.id) }.isSuccess) removed++
            }
        }
        if (removed > 0) com.anchor.core.devlog.DevLog.event("job", "Graph gardener removed $removed broken link(s)")

        val open = runCatching { storage.getActiveNodes(GARDEN_NODE_LIMIT) }.getOrDefault(emptyList())
            .filter { it.status in OPEN && !it.localOnly && it.status != "proposed" }
        open.forEach { nodes.put(it) }

        // Duplicates: same kind of thing, nearly the same words, not clearly at different times.
        val groups = open.groupBy { dupFamily(it.type) }
        for ((_, group) in groups) {
            val norm = group.map { it to words(it.title) }.filter { it.second.isNotEmpty() }
            for (i in norm.indices) for (j in i + 1 until norm.size) {
                val (a, wa) = norm[i]; val (b, wb) = norm[j]
                if (!similar(wa, wb)) continue
                if (a.dueAt != null && b.dueAt != null && kotlin.math.abs(a.dueAt - b.dueAt) > DAY_MS) continue
                val (keep, dup) = if (a.createdAt <= b.createdAt) a to b else b to a
                out += GraphSuggestion(
                    id = newId(), kind = GraphSuggestion.DUPLICATE, key = "dup:${minOf(a.id, b.id)}:${maxOf(a.id, b.id)}",
                    title = "Same thing twice? ${q(keep.title)} and ${q(dup.title)}",
                    subtitle = "Merging keeps the older one${if (keep.dueAt != null) " and its time" else ""} and closes the newer.",
                    primaryLabel = "Merge", secondaryLabel = "They're different",
                    targetIds = listOf(keep.id, dup.id), createdAt = now, score = 0.5,
                )
            }
        }

        // Clashes the graph already knows about, plus timed events at the same moment.
        for (e in edges.filter { it.type == EdgeTypes.CONFLICTS_WITH }) {
            val a = nodes.get(e.srcId) ?: continue; val b = nodes.get(e.dstId) ?: continue
            if (a.status !in OPEN || b.status !in OPEN || GraphWeights.effective(e, now) < 0.3) continue
            out += conflict(a, b, e.id, now, "You said these clash.")
        }
        val timed = open.filter { it.dueAt != null && it.type == NodeTypes.EVENT && it.dueAt > now }.sortedBy { it.dueAt }
        for (i in 0 until timed.size - 1) {
            val a = timed[i]; val b = timed[i + 1]
            if (b.dueAt!! - a.dueAt!! <= SAME_TIME_MS && words(a.title) != words(b.title)) {
                out += conflict(a, b, null, now, "Both are at about the same time.")
            }
        }

        // Projects and goals with nothing left to do and no activity.
        val parents = open.filter { it.type == NodeTypes.PROJECT || it.type == NodeTypes.GOAL }
        for (p in parents) {
            if (now - maxOf(p.updatedAt, p.createdAt) < EMPTY_AFTER_MS) continue
            val kids = storage.getEdgesForDestination(p.id, EdgeTypes.PART_OF).mapNotNull { nodes.get(it.srcId) }
            if (kids.any { it.status in OPEN }) continue
            out += GraphSuggestion(
                id = newId(), kind = GraphSuggestion.EMPTY_PROJECT, key = "empty:${p.id}:${p.updatedAt / DAY_MS}",
                title = "${q(p.title)} has no next step",
                subtitle = if (kids.isEmpty()) "Nothing is planned for it and it hasn't come up in a while. Tell Mine the next step, or close it."
                else "Its steps are all finished. Is the ${p.type} done?",
                primaryLabel = if (kids.isEmpty()) "Close it" else "Mark done", secondaryLabel = "Keep it",
                targetIds = listOf(p.id), extra = if (kids.isEmpty()) "cancelled" else "done",
                createdAt = now, score = 0.35 + 0.1 * p.severity,
            )
        }
        return out
    }

    private fun conflict(a: Node, b: Node, edgeId: String?, now: Long, why: String) = GraphSuggestion(
        id = newId(), kind = GraphSuggestion.CONFLICT, key = "clash:${minOf(a.id, b.id)}:${maxOf(a.id, b.id)}",
        title = "${q(a.title)} clashes with ${q(b.title)}",
        subtitle = "$why Move one, or tell Mine it's fine.",
        primaryLabel = "Got it", secondaryLabel = "Not a clash",
        targetIds = listOf(a.id, b.id), extra = edgeId, createdAt = now,
        score = urgency(listOf(a, b), now, 0.8),
    )

    // ------------------------------------------------------------------------------- answers

    /** Acts on the user's answer. Returns a short message for a toast, or null when it no longer applied. */
    suspend fun resolve(id: String, accept: Boolean): String? {
        val all = store.open()
        val s = all.firstOrNull { it.id == id } ?: return null
        store.save(all.filter { it.id != id })
        store.markSeen(listOf(s.key))
        store.record(s.kind, accept)
        val now = clock.now()
        val msg = runCatching { if (accept) accept(s, now) else decline(s, now) }.getOrElse { "Couldn't do that: ${it.message ?: "unknown error"}" }
        com.anchor.core.devlog.DevLog.event("job", "Graph suggestion ${if (accept) "accepted" else "declined"}: ${s.kind}", s.title)
        return msg
    }

    private suspend fun accept(s: GraphSuggestion, now: Long): String {
        // What the user confirmed matters: strengthen the links involved.
        GraphWeights.reinforce(storage, listOfNotNull(s.rootId) + s.targetIds, now, ignoreCooldown = true)
        return when (s.kind) {
            GraphSuggestion.MOOT -> "Closed ${count(closeAll(s.targetIds, "cancelled"), "step")}"
            GraphSuggestion.DROP_CHILDREN -> "Cancelled ${count(closeAll(s.targetIds, "cancelled"), "step")}"
            GraphSuggestion.UNBLOCKED -> if (actions.setStatus(s.targetIds.first(), "in_progress")) "Started" else "Couldn't start it"
            GraphSuggestion.MOVE_CHILDREN -> {
                val newParent = s.extra ?: return "Nothing to move to"
                var moved = 0
                for (child in s.targetIds) {
                    val e = storage.getEdgesForSource(child, EdgeTypes.PART_OF).firstOrNull { it.dstId == s.rootId } ?: continue
                    if (actions.moveChild(e, newParent)) moved++
                }
                "Moved ${count(moved, "step")}"
            }
            GraphSuggestion.DUPLICATE -> if (actions.setStatus(s.targetIds[1], "cancelled")) "Merged: kept the older one" else "Couldn't merge"
            GraphSuggestion.CONFLICT -> "Noted"
            GraphSuggestion.EMPTY_PROJECT -> if (actions.setStatus(s.targetIds.first(), s.extra ?: "cancelled")) "Closed" else "Couldn't close it"
            else -> "Done"
        }
    }

    private suspend fun decline(s: GraphSuggestion, now: Long): String {
        if (s.kind == GraphSuggestion.CONFLICT) {
            // "Not a clash": the stored link was wrong. Weaken it so it fades out of advice, or remove it.
            s.extra?.let { storage.getEdge(it) }?.let { e ->
                if (e.source == "user") storage.saveEdge(GraphWeights.weakened(e, now)) else actions.removeEdge(e)
            }
        }
        return "Dismissed"
    }

    private suspend fun closeAll(ids: List<String>, status: String): Int {
        var n = 0
        for (id in ids) {
            val node = storage.getNode(id) ?: continue
            if (node.status !in OPEN) continue
            if (actions.setStatus(id, status)) n++
        }
        return n
    }

    /** Strengthens the links of items named in what the user just said. */
    suspend fun onUserMessage(text: String): Int {
        val mentioned = GraphText.mentions(text, runCatching { storage.getActiveNodes(GARDEN_NODE_LIMIT) }.getOrDefault(emptyList()))
        if (mentioned.isEmpty()) return 0
        return GraphWeights.reinforce(storage, mentioned.map { it.id }, clock.now())
    }

    // ------------------------------------------------------------------------------- helpers

    private class NodeCache(private val storage: Storage) {
        private val map = HashMap<String, Node?>()
        fun put(n: Node) { map[n.id] = n }
        suspend fun get(id: String): Node? = if (map.containsKey(id)) map[id] else runCatching { storage.getNode(id) }.getOrNull().also { map[id] = it }
    }

    private fun newId() = "g_" + UUID.randomUUID().toString().take(12)
    private fun q(t: String) = "“" + t.trim().take(60) + "”"
    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
    private fun list(titles: List<String>): String {
        val shown = titles.take(3).joinToString(", ") { it.take(40) }
        return if (titles.size > 3) "$shown and ${titles.size - 3} more" else shown
    }

    /** 0–1: how much a question about these items matters now (severity and closeness of dates). */
    private fun urgency(items: List<Node>, now: Long, base: Double): Double {
        val sev = items.maxOfOrNull { it.severity } ?: 0
        val soon = items.mapNotNull { it.dueAt }.minOrNull()?.let { d -> if (d - now in 0..3 * DAY_MS) 0.15 else 0.0 } ?: 0.0
        return (base * 0.7 + sev / 3.0 * 0.15 + soon).coerceIn(0.0, 1.0)
    }

    private fun dupFamily(type: String) = when (type) {
        NodeTypes.TASK, NodeTypes.COMMITMENT -> "todo"
        else -> type
    }

    private fun words(title: String) = GraphText.words(title)

    private fun similar(a: Set<String>, b: Set<String>): Boolean {
        if (a == b) return true
        if (a.size < 2 || b.size < 2) return false
        val inter = a.intersect(b).size.toDouble()
        return inter / (a.size + b.size - inter) >= 0.8
    }

    companion object {
        val OPEN = setOf("active", "in_progress", "paused")
        val CLOSED = setOf("done", "cancelled", "superseded", "archived")
        const val KEY_SWEEP_AT = "graph.sweep_at"
        const val KEY_GARDEN_AT = "graph.garden_at"
        private const val DAY_MS = 24L * 3600_000L
        const val SWEEP_THROTTLE_MS = 20_000L
        private const val SWEEP_OVERLAP_MS = 3600_000L
        /** Closures older than this when Mine first looks are left alone. */
        private const val LOOKBACK_MS = 14 * DAY_MS
        const val GARDEN_EVERY_MS = 7 * DAY_MS
        private const val EMPTY_AFTER_MS = 21 * DAY_MS
        private const val SAME_TIME_MS = 15 * 60_000L
        private const val EDGE_SCAN_LIMIT = 4_000
        private const val GARDEN_NODE_LIMIT = 400
        const val MAX_NEW_PER_SWEEP = 6
    }
}

/** Shared text helpers: title words and "was this item mentioned?". */
object GraphText {
    private val STOP = setOf("the", "a", "an", "to", "for", "of", "and", "my", "on", "in", "at", "with", "is", "it", "this", "that", "me", "i")

    fun words(title: String): Set<String> =
        title.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").split(Regex("""\s+""")).filter { it.length > 1 && it !in STOP }.toSet()

    /** Open items the text names: the whole title, or (for longer titles) all of its key words. */
    fun mentions(text: String, nodes: List<Node>): List<Node> {
        val lower = " " + text.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ") + " "
        val tw = words(text)
        return nodes.filter { n ->
            if (n.localOnly) return@filter false
            val t = n.title.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
            if (t.length < 3) return@filter false
            if (lower.contains(" $t ")) return@filter true
            val w = words(n.title)
            w.size >= 2 && tw.containsAll(w)
        }.take(12)
    }
}
