// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.models

import kotlinx.serialization.Serializable

@Serializable
data class Node(
    val id: String,
    val type: String,
    val title: String,
    val status: String,
    val dueAt: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val closedAt: Long? = null,
    val priority: Int = 0,
    val severity: Int = 0,
    val pinned: Boolean = false,
    val localOnly: Boolean = false,
    val sensitive: Boolean = false,
    val origin: String = "user_edit",
    val recurrenceRule: String? = null,
    val streakCurrent: Int = 0,
    val streakBest: Int = 0,
    val lastCompletedAt: Long? = null,
    val originalDueAt: Long? = null,
    val dueHistoryJson: String? = null,
    val slipCount: Int = 0,
    val contextTrigger: String? = null,
    val fallbackFireAt: Long? = null,
    /** Free text about the item: what the project is, what was said about it. Columns existed; the model never used them. */
    val body: String? = null,
    /** Where it came from: chat | worker | remember | ambient | notification | onboarding | user_manual. */
    val source: String? = null
)

/** Node types the AI may create. Strings, so new ones need no migration (blueprint 13 §3.1). */
object NodeTypes {
    const val TASK = "task"; const val EVENT = "event"; const val NOTE = "note"; const val HABIT = "habit"
    const val PROJECT = "project"; const val GOAL = "goal"; const val COMMITMENT = "commitment"
    const val PERSON = "person"; const val PLACE = "place"
    val ALL = listOf(TASK, EVENT, NOTE, HABIT, PROJECT, GOAL, COMMITMENT, PERSON, PLACE)
    /** Types that are about the user's life rather than a to-do: never get reminders by default. */
    val CONTEXT_ONLY = setOf(PERSON, PLACE, NOTE)
    fun normalize(raw: String?): String {
        val t = raw?.trim()?.lowercase()?.removeSuffix("s") ?: return TASK
        return when (t) {
            in ALL -> t
            "promise" -> COMMITMENT
            "exam", "test", "interview", "meeting", "appointment", "deadline" -> EVENT
            "plan", "idea", "fact" -> NOTE
            "people", "contact", "friend" -> PERSON
            "routine" -> HABIT
            "ambition", "aim" -> GOAL
            else -> TASK
        }
    }
}

@Serializable
data class TopicNote(
    val id: String,
    val topic: String,
    val content: String,
    val bulletsJson: String = "[]",
    val pinned: Boolean = false,
    val lastEditedAt: Long,
    val createdAt: Long
)

@Serializable
data class NoteReference(
    val id: String,
    val noteId: String,
    val nodeId: String,
    val createdAt: Long,
    val mode: String = "read_write"
)

@Serializable
data class AgentWakeup(
    val id: String,
    val fireAt: Long,
    val reason: String,
    val payloadJson: String? = null,
    val state: String = "pending", // pending, fired, cancelled
    val createdAt: Long
)

@Serializable
data class NodeCounts(
    val totalOpen: Int,
    val overdue: Int
)

@Serializable
enum class AlarmTier {
    ALARM,
    GENTLE
}

@Serializable
data class Reminder(
    val id: String,
    val text: String,
    val fireAtMillis: Long,
    val nodeId: String? = null, // D5: Explicit relational tie to the Node
    val tier: AlarmTier = AlarmTier.ALARM,
    val rrule: String? = null,
    val iteration: Int = 0
)

@Serializable
data class RegisteredAlarm(
    val reminderId: String,
    val registeredFor: Long,
    val api: String = "alarm_clock"
)

object EdgeTypes {
    const val FOLLOW_UP = "follow_up"
    // Blueprint 13 §3.6. Direction: from -> to, as described.
    const val PART_OF = "part_of"            // child -> parent (sub-task -> project/goal)
    const val DEPENDS_ON = "depends_on"      // dependent -> prerequisite
    const val SUPPORTS = "supports"          // helps the target succeed
    const val CONFLICTS_WITH = "conflicts_with" // symmetric collision
    const val ELEVATES = "elevates"          // raises the target's urgency
    const val NEGATES = "negates"            // makes the target moot (proposes cancelling, never auto)
    const val SUPERSEDES = "supersedes"      // new -> old
    const val INVOLVES = "involves"          // item -> person
    const val AT = "at"                      // item -> place
    const val RELATES_TO = "relates_to"      // weak, retrieval only

    val ALL = listOf(FOLLOW_UP, PART_OF, DEPENDS_ON, SUPPORTS, CONFLICTS_WITH, ELEVATES, NEGATES, SUPERSEDES, INVOLVES, AT, RELATES_TO)
    /** Edges whose source can't sensibly exist without the target: undoing the target warns about them. */
    val STRUCTURAL = setOf(PART_OF, DEPENDS_ON, FOLLOW_UP, SUPERSEDES)
    /** Edges that must not form cycles. */
    val ACYCLIC = setOf(FOLLOW_UP, PART_OF, DEPENDS_ON, SUPERSEDES)

    fun normalize(raw: String?): String? {
        val t = raw?.trim()?.lowercase()?.replace(' ', '_')?.replace('-', '_') ?: return null
        return when (t) {
            in ALL -> t
            "parent", "subtask_of", "belongs_to", "child_of" -> PART_OF
            "blocked_by", "requires", "needs" -> DEPENDS_ON
            "contradicts", "conflicts", "clashes_with" -> CONFLICTS_WITH
            "helps", "supports_goal" -> SUPPORTS
            "replaces" -> SUPERSEDES
            "with", "about_person", "mentions" -> INVOLVES
            "located_at", "place" -> AT
            "related", "related_to" -> RELATES_TO
            else -> null
        }
    }
}

@Serializable
data class Edge(
    val id: String,
    val srcId: String,
    val dstId: String,
    val type: String = EdgeTypes.FOLLOW_UP,
    val dstKind: String = "node",
    val weight: Double = 1.0,
    val source: String = "user",
    val origin: String = "manual",
    val sourceMsgIds: String? = null,
    val attrs: String? = null,
    val hlc: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null
)

// Used for JSON serialization in RawEvent
@Serializable
data class NodeStateSnapshot(val node: Node, val reminder: Reminder?)

enum class IntentType {
    CREATE, UPDATE, COMPLETE, CANCEL, RESCHEDULE, PAUSE, RESUME
}

sealed interface Resolution {
    data class ClearWinner(val node: Node) : Resolution
    data class Ambiguous(val options: List<Node>) : Resolution
    data object NotFound : Resolution
}

data class ChatMessage(
    val id: String,
    val role: String, // "system", "user", "assistant"
    val content: String?, // Null means redacted
    val dayKey: String? = null,
    val tsUtc: Long = 0L,
    /** `raw_message.attrs`: reply reference and proactive kind (see MessageAttrs). */
    val attrs: String? = null,
    /** The message this one answers (`raw_message.client_msg_id`), when stored with one. */
    val causeMsgId: String? = null,
)

@Serializable
data class ProposalOption(val id: String, val title: String, val dueTime: String? = null)

@Serializable
data class ProposalPayload(
    val targetAtMillis: Long? = null,
    val title: String? = null,
    val type: String? = null,
    val followUpTo: String? = null,
    val tier: AlarmTier? = null,
    val intent: IntentType? = null,
    val hint: String? = null,
    val priority: Int? = null,
    val severity: Int? = null,
    val pinned: Boolean? = null,
    val targetId: String? = null,
    val untitled: Boolean = false,
    val label: String? = null,
    val newTitle: String? = null,
    val contextTrigger: String? = null,
    val fallbackFireAt: Long? = null
)

@Serializable
data class Proposal(
    val id: String,
    val kind: String,
    val intent: IntentType,
    val options: List<ProposalOption>,
    val status: String = "open",
    val payload: String? = null
)

@Serializable
data class DayRule(
    val id: String,
    val effectiveFrom: Long,
    val startMinute: Int,
    val endMinute: Int = 1320,
    val tzId: String,
    val createdAt: Long
)

@Serializable
data class SoulFact(
    val id: String,
    val category: String,
    val statement: String,
    val confidence: Double,
    val source: String,
    val origin: String,
    val status: String,
    val createdAt: Long,
    val localOnly: Boolean = false,
    val sensitive: Boolean = false
)

@Serializable
data class SearchResult(
    val id: String,
    val kind: String,
    val title: String,
    val details: String,
    /** Epoch ms of the underlying row, when the kind has a meaningful time (chat chunks). */
    val tsUtc: Long? = null
)

/**
 * One row of the `outbox` table (blueprint 41 §4). Deferred work that could not run at the moment
 * it was requested — today only `chat_turn`, but the table is job-type agnostic by design.
 */
data class OutboxJob(
    val id: String,
    val jobType: String,
    val priority: Int,
    val payloadJson: String,
    val idemKey: String,
    val status: String = STATUS_PENDING,
    val attempts: Int = 0,
    val nextTryAt: Long,
    val deadlineAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val lastError: String? = null
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
        const val STATUS_DROPPED = "dropped"

        /** Blueprint 41 §3.3: the user's own message waiting for a model reply. */
        const val JOB_CHAT_TURN = "chat_turn"
        const val JOB_OPENER_TEXT = "opener_text"
        const val JOB_WORKER_BATCH = "worker_batch"
        const val JOB_SUMMARY = "summary"
        const val JOB_REBUILD = "rebuild"

        const val PRIORITY_P0 = 0
        const val PRIORITY_P1 = 1
        const val PRIORITY_P2 = 2
        const val PRIORITY_P3 = 3
    }
}
