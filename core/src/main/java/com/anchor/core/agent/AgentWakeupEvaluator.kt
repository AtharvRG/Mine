// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.agent

import com.anchor.core.ui.MessageOrigin

import com.anchor.core.models.AgentWakeup
import com.anchor.core.storage.Storage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

data class WakeupEvaluationResult(
    val wakeupId: String,
    val shouldNotify: Boolean,
    val notificationText: String?,
    val actionTaken: String,
    val snoozeUntilMs: Long? = null,
    /** Why Mine is writing (MessageOrigin.SUB_*), for the title over the chat message. */
    val originSub: String? = null,
    /** A short line naming what the user asked to be followed up on. */
    val originReason: String? = null,
)

object AgentWakeupEvaluator {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun evaluate(
        wakeup: AgentWakeup,
        storage: Storage,
        now: Long,
        contextEngine: com.anchor.core.sensing.ContextEngine? = null
    ): WakeupEvaluationResult {
        var targetNodeId: String? = null
        var messageIfNotDone: String? = null
        var cancelIfDone = false
        var wakeupType: String? = null
        var startedAt: Long? = null
        var jsonElement: JsonObject? = null

        if (!wakeup.payloadJson.isNullOrBlank()) {
            try {
                val element = json.parseToJsonElement(wakeup.payloadJson)
                if (element is JsonObject) {
                    jsonElement = element
                    wakeupType = element["type"]?.let { (it as? JsonPrimitive)?.content }
                    startedAt = element["started_at"]?.let { (it as? JsonPrimitive)?.content?.toLongOrNull() }
                    targetNodeId = element["node_id"]?.let { (it as? JsonPrimitive)?.content }
                    messageIfNotDone = element["message_if_not_done"]?.let { (it as? JsonPrimitive)?.content }
                    cancelIfDone = element["cancel_if_done"]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: false
                }
            } catch (_: Exception) {}
        }

        if (wakeupType == "DAY_ANCHOR" || wakeup.reason.startsWith("DAY_ANCHOR_")) {
            val dayRule = storage.getEffectiveDayRule(now)
            val dayKey = com.anchor.core.time.DayRollover.computeDayKey(now, dayRule)
            val inDayWindow = com.anchor.core.time.DayRollover.isInDayWindow(now, dayRule)
            val vehicleHold = contextEngine?.isVehicleHoldActive() ?: false
            val proactiveState = storage.getProactiveState()
            val nudgeEngine = com.anchor.core.nudge.NudgeEngine(object : com.anchor.core.time.Clock {
                override fun now() = now
            })
            val anchorPhase = jsonElement?.get("phase")?.let { (it as? JsonPrimitive)?.content }
                ?: if (wakeup.reason.contains("morning", ignoreCase = true)) "morning"
                else if (wakeup.reason.contains("evening", ignoreCase = true)) "evening"
                else if (wakeup.reason.contains("night", ignoreCase = true)) "night"
                else "midday"

            val messageText = when (anchorPhase) {
                // The morning line used to promise an agenda and list nothing; it now lists it.
                "morning" -> morningBriefing(storage, now, dayRule)
                "evening" -> "Evening wrap-up. Want to look back at today and park anything for tomorrow?"
                "night" -> "Winding down. Anything on your mind to note before tomorrow?"
                else -> "Midday check-in. How's the day going so far?"
            }
            val candidate = com.anchor.core.models.NudgeCandidate(
                triggerType = "day_anchor_$anchorPhase",
                isCritical = false,
                baseValue = 35.0
            )
            val gate = nudgeEngine.evaluate(
                candidate = candidate,
                state = proactiveState,
                isUserPresent = false,
                isInDayWindow = inDayWindow,
                currentDayKey = dayKey,
                isVehicle = vehicleHold
            )
            return if (gate is com.anchor.core.models.GateResult.Pass) {
                WakeupEvaluationResult(
                    wakeupId = wakeup.id,
                    shouldNotify = true,
                    notificationText = messageText,
                    actionTaken = "notified_day_anchor",
                    originSub = when (anchorPhase) {
                        "morning" -> MessageOrigin.SUB_MORNING
                        "evening" -> MessageOrigin.SUB_EVENING
                        "night" -> MessageOrigin.SUB_NIGHT
                        else -> MessageOrigin.SUB_MIDDAY
                    },
                )
            } else {
                val reason = (gate as? com.anchor.core.models.GateResult.Held)?.reason ?: "held"
                WakeupEvaluationResult(
                    wakeupId = wakeup.id,
                    shouldNotify = false,
                    notificationText = null,
                    actionTaken = "suppressed_nudge_$reason"
                )
            }
        }

        if (wakeupType == "WALK_RETURN_CHECKIN" || wakeup.reason.contains("walk return", ignoreCase = true)) {
            val currentState = contextEngine?.getState() ?: com.anchor.core.sensing.ContextState()
            val greeting = com.anchor.core.sensing.WalkCompanionEvaluator(storage, object : com.anchor.core.time.Clock {
                override fun now() = now
            }).evaluateWalkReturn(wakeup, currentState)

            if (greeting != null) {
                return WakeupEvaluationResult(
                    wakeupId = wakeup.id,
                    shouldNotify = true,
                    notificationText = greeting,
                    actionTaken = "notified",
                    originSub = MessageOrigin.SUB_WALK,
                )
            } else {
                val walkStart = startedAt ?: wakeup.createdAt
                if (walkStart > 0 && (now - walkStart) >= 2 * 3600_000L) {
                    return WakeupEvaluationResult(
                        wakeupId = wakeup.id,
                        shouldNotify = false,
                        notificationText = null,
                        actionTaken = "cancelled_walk_timeout"
                    )
                } else {
                    return WakeupEvaluationResult(
                        wakeupId = wakeup.id,
                        shouldNotify = false,
                        notificationText = null,
                        actionTaken = "snooze_15m",
                        snoozeUntilMs = now + 15 * 60_000L
                    )
                }
            }
        }

        if (targetNodeId != null) {
            val node = storage.getNode(targetNodeId)
            if (node != null && (node.status == "done" || node.status == "cancelled")) {
                return WakeupEvaluationResult(
                    wakeupId = wakeup.id,
                    shouldNotify = false,
                    notificationText = null,
                    actionTaken = "suppressed_task_already_${node.status}"
                )
            }
        }

        // Check Quiet Hours and Vehicle Hold: Postpone by 30 minutes instead of dropping or notifying
        val dayRule = storage.getEffectiveDayRule(now)
        val inDayWindow = com.anchor.core.time.DayRollover.isInDayWindow(now, dayRule)
        val vehicleHold = contextEngine?.isVehicleHoldActive() ?: false
        if (!inDayWindow || vehicleHold) {
            return WakeupEvaluationResult(
                wakeupId = wakeup.id,
                shouldNotify = false,
                notificationText = null,
                actionTaken = "snooze_30m",
                snoozeUntilMs = now + 30 * 60_000L
            )
        }

        val message = messageIfNotDone ?: wakeup.reason.ifBlank { "Checking in on your plans." }
        val sub = when {
            wakeupType == "DEFERRED_CHECKIN" -> MessageOrigin.SUB_DEFERRED
            wakeupType == "BREAK_TIMER" -> MessageOrigin.SUB_BREAK
            targetNodeId != null -> MessageOrigin.SUB_TASK_CHECK
            else -> MessageOrigin.SUB_FOLLOW_UP
        }
        return WakeupEvaluationResult(
            wakeupId = wakeup.id,
            shouldNotify = true,
            notificationText = message,
            actionTaken = "notified",
            originSub = sub,
            originReason = if (sub == MessageOrigin.SUB_FOLLOW_UP && messageIfNotDone != null) wakeup.reason.take(80).ifBlank { null } else null,
        )
    }

    /** "Good morning. On today: ..." with up to four of today's timed items, or a gentle opener. */
    private suspend fun morningBriefing(storage: Storage, now: Long, rule: com.anchor.core.models.DayRule): String {
        val start = com.anchor.core.time.DayRollover.getLogicalDayStart(now, rule)
        val due = runCatching { storage.getNodesDueBetween(start, start + 24L * 3600_000L, 6) }.getOrDefault(emptyList())
            .filter { it.status == "active" || it.status == "in_progress" }
            .sortedBy { it.dueAt ?: Long.MAX_VALUE }
            .take(4)
        if (due.isEmpty()) return "Good morning. Nothing is booked for today yet. What's the one thing you want to get done?"
        val zone = runCatching { java.time.ZoneId.of(rule.tzId) }.getOrDefault(java.time.ZoneId.systemDefault())
        val fmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault())
        val lines = due.joinToString("\n") { n ->
            val t = n.dueAt?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).format(fmt) }
            "- ${n.title.take(80)}${t?.let { " at $it" } ?: ""}"
        }
        return "Good morning. On today:\n$lines"
    }
}
