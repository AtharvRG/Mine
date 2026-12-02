// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.context.PromptSanitizer
import com.anchor.core.models.Edge
import com.anchor.core.models.EdgeTypes
import com.anchor.core.models.Node
import com.anchor.core.models.NodeTypes
import com.anchor.core.models.SearchResult
import com.anchor.core.storage.Storage
import com.anchor.core.time.Clock
import kotlin.math.pow

/**
 * The part of the graph around what the user is talking about, for the chat context, so advice
 * can use connections: a clash with an exam, a blocked prerequisite, "you promised Ravi this
 * 3 weeks ago".
 *
 * Relevance is hybrid (blueprint 21): keyword/meaning rank from [search] (FTS BM25 fused with
 * embeddings by [com.anchor.core.retrieval.HybridRetriever]) or plain FTS, plus graph distance
 * from the items named, recency, and severity. The numbers appear only in developer mode.
 */
class GraphContext(
    private val storage: Storage,
    private val clock: Clock,
    /** Hybrid search when available (it needs the embedder); FTS otherwise. */
    var search: (suspend (String, Int) -> List<SearchResult>)? = null,
) {

    data class Scored(val node: Node, val score: Double, val text: Double, val graph: Double, val recency: Double, val severity: Double, val focus: Boolean)

    /** Weights of the hybrid score. They sum to 1; a due-soon bonus may push past it. */
    object W { const val TEXT = 0.40; const val GRAPH = 0.30; const val RECENCY = 0.15; const val SEVERITY = 0.15; const val DUE_SOON = 0.10 }

    fun score(node: Node, textRank: Int?, mentioned: Boolean, graph: Double, now: Long, focus: Boolean): Scored {
        val text = when {
            mentioned -> 1.0
            textRank != null -> 1.0 / (1.0 + textRank * 0.35)
            else -> 0.0
        }
        val last = maxOf(node.updatedAt, node.createdAt)
        val recency = 0.5.pow(((now - last).coerceAtLeast(0L) / DAY_MS.toDouble()) / 14.0)
        val severity = node.severity.coerceIn(0, 3) / 3.0
        val soon = node.dueAt?.let { if (it - now in 0..3 * DAY_MS) W.DUE_SOON else 0.0 } ?: 0.0
        val total = W.TEXT * text + W.GRAPH * graph + W.RECENCY * recency + W.SEVERITY * severity + soon
        return Scored(node, total, text, graph, recency, severity, focus)
    }

    /**
     * The "Connections" block for [userText], or null when the graph has nothing to add.
     * [alias] turns ids into the short aliases the model uses; [devMode] adds the score parts.
     */
    suspend fun block(userText: String, alias: (String) -> String, compact: Boolean, devMode: Boolean): String? {
        if (userText.isBlank()) return null
        val now = clock.now()
        val active = runCatching { storage.getActiveNodes(400) }.getOrDefault(emptyList()).filter { !it.localOnly }
        val byId = active.associateBy { it.id }.toMutableMap()
        suspend fun node(id: String): Node? = byId[id] ?: runCatching { storage.getNode(id) }.getOrNull()?.takeIf { !it.localOnly }?.also { byId[id] = it }

        val hits = runCatching { (search ?: { q, n -> storage.searchMemoryFts(q, n) })(userText.take(300), 12) }.getOrDefault(emptyList())
        val textRank = HashMap<String, Int>()
        hits.forEachIndexed { i, h -> if (node(h.id) != null) textRank.putIfAbsent(h.id, i) }
        val mentioned = GraphText.mentions(userText, active).map { it.id }.toSet()

        // Focus: what the message is about. Then one hop out along live, not-faded links.
        val focusIds = (mentioned + textRank.entries.sortedBy { it.value }.map { it.key }).distinct().take(MAX_FOCUS)
        if (focusIds.isEmpty()) return null
        val links = HashMap<String, MutableList<Pair<Edge, String>>>() // focus id -> (edge, other end)
        val graphScore = HashMap<String, Double>()
        for (f in focusIds) {
            graphScore[f] = 1.0
            val edges = runCatching { storage.getEdgesForSource(f) + storage.getEdgesForDestination(f) }.getOrDefault(emptyList())
            for (e in edges) {
                if (e.deletedAt != null || e.dstKind != "node") continue
                val w = GraphWeights.effective(e, now)
                if (w < MIN_WEIGHT) continue
                val other = if (e.srcId == f) e.dstId else e.srcId
                val n = node(other) ?: continue
                if (n.status !in VISIBLE) continue
                links.getOrPut(f) { mutableListOf() } += e to other
                graphScore[other] = maxOf(graphScore[other] ?: 0.0, (w / 1.5).coerceAtMost(1.0) * 0.6)
            }
        }

        val scored = (focusIds + links.values.flatten().map { it.second }).distinct().mapNotNull { id ->
            val n = node(id) ?: return@mapNotNull null
            score(n, textRank[id], id in mentioned, graphScore[id] ?: 0.0, now, id in focusIds)
        }.associateBy { it.node.id }

        val budget = if (compact) 380 else 760
        val lines = ArrayList<String>()
        var used = 0
        fun add(line: String): Boolean {
            if (lines.isNotEmpty() && used + line.length > budget) return false
            lines += line; used += line.length; return true
        }
        fun dev(s: Scored) = if (devMode) " [s%.2f t%.2f g%.2f r%.2f v%.2f]".format(s.score, s.text, s.graph, s.recency, s.severity) else ""

        val focusOrdered = focusIds.mapNotNull { scored[it] }.sortedByDescending { it.score }
        for (f in focusOrdered) {
            val n = f.node
            val connections = links[n.id].orEmpty()
                .sortedByDescending { (e, other) -> GraphWeights.effective(e, now) * (scored[other]?.score ?: 0.0) }
                .take(MAX_LINKS)
                .mapNotNull { (e, other) -> describe(n, e, node(other) ?: return@mapNotNull null, now, alias, devMode) }
            val promises = if (n.type == NodeTypes.PERSON) openPromisesFor(n, now, alias) else emptyList()
            if (connections.isEmpty() && promises.isEmpty()) continue
            if (!add("${alias(n.id)} ${PromptSanitizer.sanitize(n.title, 60)} (${n.type}${statusBit(n, now)})${dev(f)}")) break
            for (c in connections + promises) if (!add("  - $c")) break
        }
        if (lines.isEmpty()) return null
        com.anchor.core.devlog.DevLog.event("job", "Graph context: ${focusIds.size} focus, ${lines.size} lines",
            focusOrdered.joinToString("\n") { "${it.node.title}: %.2f (text %.2f, graph %.2f, recent %.2f, severity %.2f)".format(it.score, it.text, it.graph, it.recency, it.severity) })
        return lines.joinToString("\n") + "\n" + GUIDANCE
    }

    private fun describe(focus: Node, e: Edge, other: Node, now: Long, alias: (String) -> String, devMode: Boolean): String? {
        val out = e.srcId == focus.id
        val o = "${alias(other.id)} “${PromptSanitizer.sanitize(other.title, 60)}”${statusBit(other, now)}"
        val w = if (devMode) " (w%.2f)".format(GraphWeights.effective(e, now)) else ""
        val open = other.status in OPEN
        return when (e.type) {
            EdgeTypes.CONFLICTS_WITH -> if (open) "CLASHES with $o$w" else null
            EdgeTypes.DEPENDS_ON -> if (out) (if (open) "blocked by $o (not done yet)$w" else "its prerequisite $o is done$w")
                else "$o is waiting on it$w"
            EdgeTypes.PART_OF -> if (out) "part of $o$w" else (if (open) "open step: $o$w" else null)
            EdgeTypes.SUPPORTS -> if (out) "helps $o$w" else "helped by $o$w"
            EdgeTypes.ELEVATES -> if (out) "makes $o more urgent$w" else "made more urgent by $o$w"
            EdgeTypes.NEGATES -> if (out) "would make $o unnecessary$w" else "may be made unnecessary by $o$w"
            EdgeTypes.SUPERSEDES -> if (out) "replaces $o$w" else "replaced by $o$w"
            EdgeTypes.INVOLVES -> if (out) "with ${PromptSanitizer.sanitize(other.title, 40)}$w"
                else if (open) "${promiseWord(other)} $o, ${ago(other.createdAt, now)}$w" else null
            EdgeTypes.AT -> if (out) "at ${PromptSanitizer.sanitize(other.title, 40)}$w" else null
            EdgeTypes.FOLLOW_UP -> if (out) "follows up on $o$w" else "followed up by $o$w"
            else -> "related: $o$w"
        }
    }

    /** "promised Ravi, 3 weeks ago": open commitments that involve this person, oldest first. */
    private suspend fun openPromisesFor(person: Node, now: Long, alias: (String) -> String): List<String> {
        val inc = runCatching { storage.getEdgesForDestination(person.id, EdgeTypes.INVOLVES) }.getOrDefault(emptyList())
        return inc.mapNotNull { e -> runCatching { storage.getNode(e.srcId) }.getOrNull() }
            .filter { it.status in OPEN && it.type == NodeTypes.COMMITMENT && !it.localOnly && now - it.createdAt >= 3 * DAY_MS }
            .sortedBy { it.createdAt }
            .take(3)
            .map { "promised ${PromptSanitizer.sanitize(person.title, 30)}: ${alias(it.id)} “${PromptSanitizer.sanitize(it.title, 60)}”, ${ago(it.createdAt, now)}${statusBit(it, now)}" }
    }

    private fun promiseWord(n: Node) = if (n.type == NodeTypes.COMMITMENT) "promised" else "involved in"

    private fun statusBit(n: Node, now: Long): String = buildString {
        if (n.status != "active") append(", ").append(n.status.replace('_', ' '))
        n.dueAt?.let { d ->
            append(", ")
            append(if (d < now && n.status in OPEN) "overdue by ${span(now - d)}" else if (d >= now) "due in ${span(d - now)}" else "was due ${span(now - d)} ago")
        }
    }

    companion object {
        val OPEN = setOf("active", "in_progress", "paused")
        val VISIBLE = OPEN + setOf("done", "cancelled", "superseded")
        const val MIN_WEIGHT = 0.15
        const val MAX_FOCUS = 5
        const val MAX_LINKS = 4
        private const val DAY_MS = 24L * 3600_000L
        const val GUIDANCE = "Use these links when they matter: warn about clashes, point at what's blocking, and mention an old promise if it's relevant. Don't list them unprompted."

        fun ago(t: Long, now: Long): String {
            val d = ((now - t).coerceAtLeast(0L) / DAY_MS).toInt()
            return when {
                d == 0 -> "today"
                d == 1 -> "yesterday"
                d < 14 -> "$d days ago"
                d < 60 -> "${d / 7} weeks ago"
                else -> "${d / 30} months ago"
            }
        }

        fun span(ms: Long): String {
            val h = ms / 3600_000L
            return when {
                h < 1 -> "under an hour"
                h < 24 -> "${h}h"
                h < 48 -> "a day"
                else -> "${h / 24} days"
            }
        }
    }
}
