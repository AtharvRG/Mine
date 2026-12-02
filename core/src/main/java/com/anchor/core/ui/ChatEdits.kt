// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ui

import com.anchor.core.models.ChatMessage
import com.anchor.core.storage.Storage
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Editing a message the user already sent, and running it again.
 *
 * `raw_message` is append-only, so an edit never rewrites a row. The original is redacted, the new
 * text is stored as a new message carrying `edit_of`, and everything the original turn changed
 * (tasks, reminders, facts, notes: every `raw_event` caused by it) is undone first, so
 * "I love cows" edited to "I love bees" leaves no cow behind.
 *
 * How far the edit reaches depends on how much was said after it ([LATER_TURNS_TO_REWIND]):
 *  - 0 to 2 later user messages: the conversation is rewound to the edit. Those later turns are
 *    removed (their changes undone too) and the edited message is answered as the newest one.
 *  - 3 or more: the later conversation stays. Only the edited message's own reply is replaced,
 *    in place, and the model answers it seeing only what came before it.
 */
object ChatEdits {

    /** At most this many later user messages are rewound; more and only the one reply is redone. */
    const val LATER_TURNS_TO_REWIND = 2

    /** Setting holding the ids an edit removed from view (redacted rows stay in the log). */
    const val KEY_HIDDEN = "chat.edit.hidden"
    private const val MAX_HIDDEN = 4_000

    private val json = Json { ignoreUnknownKeys = true }
    private val listSer = ListSerializer(String.serializer())

    data class Plan(
        val target: ChatMessage,
        /** User messages written after the target (proactive lines and reminders don't count). */
        val laterUserTurns: Int,
        /** True when the later turns are removed and the edit becomes the newest message. */
        val rewind: Boolean,
        /** Messages taken out of the conversation (the old reply, and later turns when rewinding). */
        val removed: List<ChatMessage>,
    ) {
        /** Every message whose changes are undone: the target and everything removed. */
        val causeIds: List<String> get() = listOf(target.id) + removed.map { it.id }
    }

    /** Messages that are part of a turn (not Mine's own check-ins, reminders or bridge lines). */
    fun isConversational(m: ChatMessage): Boolean {
        if (m.role != "user" && m.role != "assistant") return false
        val kind = MessageAttrs.parse(m.attrs).kind
        return kind == null
    }

    /**
     * Works out what an edit of [targetId] does, from [messages] in conversation order. Null when
     * the target isn't there, isn't the user's, or is already gone.
     */
    fun plan(messages: List<ChatMessage>, targetId: String): Plan? {
        val at = messages.indexOfFirst { it.id == targetId }
        if (at < 0) return null
        val target = messages[at]
        if (target.role != "user" || target.content == null) return null
        val after = messages.drop(at + 1).filter { isConversational(it) && it.content != null }
        val laterUsers = after.count { it.role == "user" }
        val rewind = laterUsers <= LATER_TURNS_TO_REWIND
        val removed = if (rewind) after else {
            // Only this message's own reply: the assistant rows up to the next user message, plus
            // any row that names it as its cause.
            val nextUser = after.indexOfFirst { it.role == "user" }
            val direct = if (nextUser < 0) after else after.take(nextUser)
            (direct.filter { it.role == "assistant" } + after.filter { it.causeMsgId == targetId }).distinctBy { it.id }
        }
        return Plan(target, laterUsers, rewind, removed)
    }

    suspend fun hiddenIds(storage: Storage): Set<String> {
        val raw = storage.getSetting(KEY_HIDDEN) ?: return emptySet()
        return runCatching { json.decodeFromString(listSer, raw).toSet() }.getOrDefault(emptySet())
    }

    suspend fun hide(storage: Storage, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val merged = (hiddenIds(storage).toList() + ids).distinct().takeLast(MAX_HIDDEN)
        storage.saveSetting(KEY_HIDDEN, json.encodeToString(listSer, merged))
    }

    /**
     * Puts an edited message where the original was, followed by its new reply, instead of at
     * the bottom where its timestamp would place it. Hidden rows are dropped. Everything else
     * keeps its order. Used for the chat and for the model's history alike.
     */
    fun arrange(messages: List<ChatMessage>, hidden: Set<String>): List<ChatMessage> {
        val byId = messages.associateBy { it.id }
        val replacementFor = HashMap<String, ChatMessage>() // original id -> its replacement
        for (m in messages) {
            val of = MessageAttrs.parse(m.attrs).editOf ?: continue
            if (byId.containsKey(of)) replacementFor[of] = m
        }
        if (replacementFor.isEmpty()) return if (hidden.isEmpty()) messages else messages.filterNot { it.id in hidden }

        val moved = HashSet<String>()
        // The replacement and every reply caused by it travel together.
        val group = HashMap<String, List<ChatMessage>>()
        // Oldest edit first, so an edit of an edit follows the first one wherever it went.
        for ((orig, rep) in replacementFor.entries.sortedBy { it.value.tsUtc }) {
            // Only an edit that left later turns in place needs moving.
            val origIdx = messages.indexOfFirst { it.id == orig }
            val repIdx = messages.indexOfFirst { it.id == rep.id }
            val laterBetween = messages.subList(minOf(origIdx + 1, repIdx), repIdx).any { it.role == "user" && it.id !in hidden && isConversational(it) }
            if (!laterBetween && orig !in moved) continue
            val replies = messages.filter { it.causeMsgId == rep.id && it.role == "assistant" }
            group[orig] = listOf(rep) + replies
            moved += rep.id
            replies.forEach { moved += it.id }
        }
        val out = ArrayList<ChatMessage>(messages.size)
        val emitted = HashSet<String>()
        // An edit of an edit: the second replacement rides inside the first one's group.
        fun emit(m: ChatMessage, depth: Int) {
            if (!emitted.add(m.id)) return
            if (depth < 8) group[m.id]?.forEach { emit(it, depth + 1) }
            if (m.id !in hidden) out.add(m)
        }
        for (m in messages) {
            if (m.id in moved) continue
            emit(m, 0)
        }
        // Anything a broken chain left out still shows, in its own place.
        if (out.size + hidden.count { byId.containsKey(it) } < messages.size) {
            for (m in messages) if (m.id !in emitted && m.id !in hidden) out.add(m)
        }
        return out
    }
}
