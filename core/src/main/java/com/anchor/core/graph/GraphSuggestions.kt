// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.graph

import com.anchor.core.storage.Storage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * An Inbox suggestion that comes from reasoning over the graph. Nothing here changes the user's
 * items on its own: each suggestion waits for a tap, and its action goes through the gateway.
 */
data class GraphSuggestion(
    val id: String,
    val kind: String,
    /** Stable identity of what is being suggested, so the same thing is never asked twice. */
    val key: String,
    val title: String,
    val subtitle: String,
    val primaryLabel: String,
    val secondaryLabel: String,
    val rootId: String? = null,
    val targetIds: List<String> = emptyList(),
    /** Kind-specific: the new parent for MOVE, the clashing edge for CONFLICT. */
    val extra: String? = null,
    val createdAt: Long,
    /** 0–1 relevance; shown only in developer mode. */
    val score: Double = 0.0,
) {
    companion object Kinds {
        /** A goal or project was achieved: are its open steps moot? */
        const val MOOT = "moot"
        /** A goal or project was dropped: cancel its open steps too? */
        const val DROP_CHILDREN = "drop_children"
        /** A prerequisite is done: the item waiting on it can start. */
        const val UNBLOCKED = "unblocked"
        /** Something was replaced: move its still-open steps to the replacement? */
        const val MOVE_CHILDREN = "move_children"
        const val DUPLICATE = "duplicate"
        const val CONFLICT = "conflict"
        /** A project or goal with no open steps and no recent activity. */
        const val EMPTY_PROJECT = "empty_project"
        val ALL = listOf(MOOT, DROP_CHILDREN, UNBLOCKED, MOVE_CHILDREN, DUPLICATE, CONFLICT, EMPTY_PROJECT)
    }
}

/**
 * Suggestions and what the user thought of them, kept in settings (small, no migration, and they
 * travel with backups). Learning is per kind: a kind the user keeps turning down is muted, and a
 * declined suggestion is never asked again.
 */
class GraphSuggestionStore(private val storage: Storage) {

    data class Tally(val accepted: Int = 0, val rejected: Int = 0) {
        val muted: Boolean get() = rejected >= MUTE_AFTER && accepted * 4 < rejected
    }

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun open(): List<GraphSuggestion> = runCatching { decode(storage.getSetting(KEY_OPEN)) }.getOrDefault(emptyList())

    suspend fun save(list: List<GraphSuggestion>) {
        storage.saveSetting(KEY_OPEN, encode(list.sortedByDescending { it.createdAt }.take(MAX_OPEN)))
    }

    suspend fun seenKeys(): Set<String> = runCatching {
        storage.getSetting(KEY_SEEN)?.let { json.parseToJsonElement(it).jsonArray.mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull }.toSet() }
    }.getOrNull() ?: emptySet()

    /** Remembers keys that were answered (either way), newest last, capped. */
    suspend fun markSeen(keys: Collection<String>) {
        val list = (runCatching {
            storage.getSetting(KEY_SEEN)?.let { json.parseToJsonElement(it).jsonArray.mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull } }
        }.getOrNull() ?: emptyList()) + keys
        val trimmed = list.distinct().takeLast(MAX_SEEN)
        storage.saveSetting(KEY_SEEN, buildJsonArray { trimmed.forEach { add(JsonPrimitive(it)) } }.toString())
    }

    suspend fun tallies(): Map<String, Tally> = runCatching {
        val o = storage.getSetting(KEY_LEARNING)?.let { json.parseToJsonElement(it).jsonObject } ?: return emptyMap()
        o.mapValues { (_, v) ->
            val t = v.jsonObject
            Tally((t["a"] as? JsonPrimitive)?.intOrNull ?: 0, (t["r"] as? JsonPrimitive)?.intOrNull ?: 0)
        }
    }.getOrDefault(emptyMap())

    suspend fun record(kind: String, accepted: Boolean) {
        val all = tallies().toMutableMap()
        val t = all[kind] ?: Tally()
        all[kind] = if (accepted) t.copy(accepted = t.accepted + 1) else t.copy(rejected = t.rejected + 1)
        storage.saveSetting(KEY_LEARNING, buildJsonObject {
            all.forEach { (k, v) -> put(k, buildJsonObject { put("a", v.accepted); put("r", v.rejected) }) }
        }.toString())
    }

    companion object {
        const val KEY_OPEN = "graph.suggestions"
        const val KEY_SEEN = "graph.suggestions_seen"
        const val KEY_LEARNING = "graph.learning"
        const val MAX_OPEN = 25
        const val MAX_SEEN = 500
        /** A kind is muted after this many declines with fewer than one accept per four. */
        const val MUTE_AFTER = 4

        fun encode(list: List<GraphSuggestion>): String = buildJsonArray {
            for (s in list) add(buildJsonObject {
                put("id", s.id); put("kind", s.kind); put("key", s.key); put("title", s.title); put("subtitle", s.subtitle)
                put("primary", s.primaryLabel); put("secondary", s.secondaryLabel)
                s.rootId?.let { put("root", it) }
                put("targets", buildJsonArray { s.targetIds.forEach { add(JsonPrimitive(it)) } })
                s.extra?.let { put("extra", it) }
                put("at", s.createdAt); put("score", s.score)
            })
        }.toString()

        fun decode(raw: String?): List<GraphSuggestion> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
                GraphSuggestion(
                    id = s("id") ?: return@mapNotNull null,
                    kind = s("kind") ?: return@mapNotNull null,
                    key = s("key") ?: return@mapNotNull null,
                    title = s("title").orEmpty(),
                    subtitle = s("subtitle").orEmpty(),
                    primaryLabel = s("primary") ?: "OK",
                    secondaryLabel = s("secondary") ?: "Dismiss",
                    rootId = s("root"),
                    targetIds = (o["targets"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                    extra = s("extra"),
                    createdAt = (o["at"] as? JsonPrimitive)?.longOrNull ?: 0L,
                    score = (o["score"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                )
            }
        }
    }
}
