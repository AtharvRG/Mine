// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ui

/**
 * Why a message is in the chat, in a few words: the title over a message Mine wrote on its own
 * ("Morning briefing", "After your call") and the quiet tag on a message the user sent some other
 * way than typing ("Voice", "Call note").
 *
 * One place decides these so the chat, the notification and the model's history all name a
 * message the same way. Pure Kotlin; the app maps [Icon] to its own icon set.
 */
object MessageOrigin {

    enum class Icon { SUNRISE, SUN, SUNSET, MOON, BELL, BELL_OFF, PHONE, MAP_PIN, HOME, TARGET, CLOCK, COFFEE, SPARKLES, MIC, MESSAGE, ZAP, LINK }

    data class Origin(val title: String, val icon: Icon)

    // Sources (MessageAttrs.source) and their finer reasons (MessageAttrs.sub).
    const val SRC_WAKEUP = "wakeup"
    const val SRC_ANCHOR = "anchor"
    const val SRC_NUDGE = "nudge"
    const val SRC_PLACE = "place"
    const val SRC_CALL = "call"
    const val SRC_REMINDER = "reminder"

    const val SUB_MORNING = "morning"
    const val SUB_MIDDAY = "midday"
    const val SUB_EVENING = "evening"
    const val SUB_NIGHT = "night"
    const val SUB_DEFERRED = "deferred"
    const val SUB_BREAK = "break"
    const val SUB_FOLLOW_UP = "follow_up"
    const val SUB_TASK_CHECK = "task_check"
    const val SUB_LEFT_HOME = "left_home"
    const val SUB_ARRIVED = "arrived"
    const val SUB_WELCOME_HOME = "welcome_home"
    const val SUB_MISSED = "missed"
    const val SUB_WALK = "walk_return"
    const val SUB_WALK_START = "walk_start"

    /** Title for a message Mine wrote by itself, or null for an ordinary reply. */
    fun forAssistant(parsed: MessageAttrs.Parsed): Origin? {
        val kind = parsed.kind
        if (kind == MessageAttrs.KIND_BRIDGE) return Origin("Continued from yesterday", Icon.LINK)
        if (kind == MessageAttrs.KIND_REMINDER) {
            return if (parsed.sub == SUB_MISSED) Origin("Missed reminder", Icon.BELL_OFF) else Origin("Reminder", Icon.BELL)
        }
        if (kind != MessageAttrs.KIND_PROACTIVE) return null
        return when (parsed.source) {
            SRC_ANCHOR, SRC_WAKEUP -> when (parsed.sub) {
                SUB_MORNING -> Origin("Morning briefing", Icon.SUNRISE)
                SUB_MIDDAY -> Origin("Midday check-in", Icon.SUN)
                SUB_EVENING -> Origin("Evening wrap-up", Icon.SUNSET)
                SUB_NIGHT -> Origin("Night wind-down", Icon.MOON)
                SUB_DEFERRED -> Origin("Picking up where we left off", Icon.CLOCK)
                SUB_BREAK -> Origin("Break's over", Icon.COFFEE)
                SUB_TASK_CHECK -> Origin("Checking on a task", Icon.TARGET)
                SUB_WALK -> Origin("Back from your walk", Icon.MAP_PIN)
                SUB_FOLLOW_UP -> Origin("Follow-up you asked for", Icon.CLOCK)
                else -> Origin(if (parsed.source == SRC_ANCHOR) "Check-in" else "Follow-up you asked for", Icon.CLOCK)
            }
            SRC_NUDGE -> Origin("Task nudge", Icon.TARGET)
            SRC_PLACE -> when (parsed.sub) {
                SUB_LEFT_HOME -> Origin("You left home", Icon.MAP_PIN)
                SUB_ARRIVED -> Origin("You arrived", Icon.MAP_PIN)
                SUB_WELCOME_HOME -> Origin("Welcome home", Icon.HOME)
                SUB_WALK_START -> Origin("Off on a walk", Icon.MAP_PIN)
                else -> Origin("Where you are", Icon.MAP_PIN)
            }
            SRC_CALL -> Origin("After your call", Icon.PHONE)
            else -> Origin("Mine reached out", Icon.SPARKLES)
        }
    }

    /** Quiet tag for a user message that was not typed in the chat, or null when it was. */
    fun forUser(parsed: MessageAttrs.Parsed): Origin? = when (parsed.via) {
        MessageAttrs.VIA_VOICE -> Origin("Voice", Icon.MIC)
        MessageAttrs.VIA_NOTIFICATION -> Origin("Replied from a notification", Icon.MESSAGE)
        MessageAttrs.VIA_CALL_NOTE -> Origin("Call note", Icon.PHONE)
        MessageAttrs.VIA_CAPTURE -> Origin("Quick capture", Icon.ZAP)
        else -> null
    }

    /**
     * The label the model reads in front of a message Mine sent on its own, so it knows it was not
     * a reply to the user and does not treat the following user message as an answer to it blindly.
     */
    fun historyLabel(attrs: String?, role: String): String? {
        val parsed = MessageAttrs.parse(attrs)
        return when (role) {
            "assistant" -> forAssistant(parsed)?.let { o ->
                val why = parsed.reason?.let { ": $it" } ?: ""
                "[Sent by Mine on its own: ${o.title}$why]"
            }
            "user" -> forUser(parsed)?.let { "[${it.title}]" }
            else -> null
        }
    }

    /** Day-anchor phase for a clock time inside the day window, by how far through it is. */
    fun anchorPhase(minuteOfDay: Int, startMinute: Int, endMinute: Int): String {
        val len = ((endMinute - startMinute + 1440) % 1440).takeIf { it > 0 } ?: 1440
        val into = ((minuteOfDay - startMinute + 1440) % 1440).toFloat() / len
        return when {
            into < 0.30f -> SUB_MORNING
            into < 0.62f -> SUB_MIDDAY
            into < 0.92f -> SUB_EVENING
            else -> SUB_NIGHT
        }
    }
}
