// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.settings

import com.anchor.core.SharedFakeStorage
import com.anchor.core.gateway.Gateway
import com.anchor.core.models.AlarmTier
import com.anchor.core.models.Node
import com.anchor.core.models.Reminder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAndGatewayStressTest {

    @Test
    fun settingsCatalog_everyEntryAcceptsItsOwnDefaultAndSectionsRestrictResets() = runBlocking {
        val storage = SharedFakeStorage()
        val manager = SettingsManager(storage)

        assertTrue(SettingsCatalog.ALL.isNotEmpty())
        assertEquals(SettingsCatalog.ALL.size, SettingsCatalog.ALL.map { it.key }.toSet().size)

        for (def in SettingsCatalog.ALL) {
            assertTrue("Default '${def.defaultValue}' for ${def.key} failed its own validator", def.validator(def.defaultValue))
            assertEquals("Default lookup mismatch for ${def.key}", def.defaultValue, manager.get(def.key))
        }

        // Stress validation rejections across time, enum, boolean, and bounded int settings.
        assertFalse(manager.set("day.start", "25:99"))
        assertFalse(manager.set("day.end", "not-a-time"))
        assertFalse(manager.set("provider.rpm_default", "0"))
        assertFalse(manager.set("provider.rpm_default", "999"))
        assertFalse(manager.set("soul.mode", "always"))
        assertFalse(manager.set("procrastination.mode", "harsh"))
        assertFalse(manager.set("nudge.enabled", "2"))

        // Allowed section resets (sections 4..8) vs protected sections (1..3, 9..12).
        manager.set("nudge.max_per_day", "12")
        assertTrue(manager.resetSectionToDefaults(SettingSection.NUDGES))
        assertEquals("40", manager.get("nudge.max_per_day"))

        manager.set("provider.rpm_default", "40")
        assertFalse(manager.resetSectionToDefaults(SettingSection.AI_AND_PROVIDERS))
        assertEquals("40", manager.get("provider.rpm_default"))
    }

    @Test
    fun gatewayPlanCompletion_transitionsOneShotTaskVsRecurringHabitCleanly() {
        val now = 1_700_000_000_000L

        val oneShot = Node(
            id = "n_once",
            type = "task",
            title = "Pay electricity bill",
            status = "active",
            dueAt = now - 3_600_000L,
            createdAt = now - 86_400_000L,
            updatedAt = now - 3_600_000L,
        )
        val oneShotRem = Reminder(
            id = "r_n_once",
            text = oneShot.title,
            fireAtMillis = now - 3_600_000L,
            nodeId = oneShot.id,
            tier = AlarmTier.ALARM,
        )
        val oneShotPlan = Gateway.planCompletion(oneShot, oneShotRem, now)
        assertFalse(oneShotPlan.isRecurring)
        assertEquals("done", oneShotPlan.newNode.status)
        assertEquals(now, oneShotPlan.newNode.closedAt)
        assertNull(oneShotPlan.upsertReminder)
        assertEquals("r_n_once", oneShotPlan.deleteReminderId)

        val habit = Node(
            id = "n_habit",
            type = "habit",
            title = "Evening mobility stretch",
            status = "active",
            dueAt = now - 60_000L,
            recurrenceRule = "FREQ=DAILY",
            streakCurrent = 3,
            streakBest = 5,
            lastCompletedAt = now - 86_400_000L,
            createdAt = now - 10 * 86_400_000L,
            updatedAt = now - 86_400_000L,
        )
        val habitRem = Reminder(
            id = "r_n_habit",
            text = habit.title,
            fireAtMillis = now - 60_000L,
            nodeId = habit.id,
            tier = AlarmTier.GENTLE,
            rrule = "FREQ=DAILY",
            iteration = 4,
        )
        val habitPlan = Gateway.planCompletion(habit, habitRem, now)
        assertTrue(habitPlan.isRecurring)
        assertEquals("active", habitPlan.newNode.status)
        assertNull(habitPlan.newNode.closedAt)
        assertEquals(4, habitPlan.newNode.streakCurrent)
        assertEquals(5, habitPlan.newNode.streakBest)
        assertTrue((habitPlan.newNode.dueAt ?: 0L) > now)
        assertNull(habitPlan.deleteReminderId)
        assertNotNull(habitPlan.upsertReminder)
        assertEquals(5, habitPlan.upsertReminder!!.iteration)
    }
}
