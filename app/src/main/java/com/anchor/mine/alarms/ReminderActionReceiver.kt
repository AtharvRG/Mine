// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.alarms

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.anchor.core.gateway.Gateway
import com.anchor.core.models.AlarmTier
import com.anchor.core.models.NodeStateSnapshot
import com.anchor.core.models.RawEvent
import com.anchor.core.models.Reminder
import com.anchor.mine.MineApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class ReminderActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_DONE = "com.anchor.mine.alarms.ACTION_DONE"
        const val ACTION_SNOOZE = "com.anchor.mine.alarms.ACTION_SNOOZE"
        const val ACTION_SILENCE = "com.anchor.mine.alarms.ACTION_SILENCE"

        const val EXTRA_REMINDER_ID = "EXTRA_REMINDER_ID"
        const val EXTRA_NODE_ID = "EXTRA_NODE_ID"
        const val EXTRA_TIER = "EXTRA_TIER"
        const val EXTRA_NOTIFICATION_ID = "EXTRA_NOTIFICATION_ID"
        const val EXTRA_TEXT = "EXTRA_TEXT"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notificationId != -1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notificationId)
        }

        val action = intent.action ?: return
        if (action == ACTION_SILENCE) {
            return
        }

        val pendingResult = try { goAsync() } catch (_: Exception) { null }
        val app = context.applicationContext as? MineApp
        val scope = app?.applicationScope ?: CoroutineScope(Dispatchers.IO)

        scope.launch {
            try {
                val storage = app?.ensureStorageInitialized()?.await() ?: return@launch
                val scheduler = AndroidAlarmScheduler(context)
                val now = System.currentTimeMillis()

                when (action) {
                    ACTION_DONE -> {
                        val nodeId = intent.getStringExtra(EXTRA_NODE_ID)
                        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID)
                        if (nodeId != null) {
                            val node = storage.getNode(nodeId)
                            if (node != null && node.status != "done") {
                                val existingRem = reminderId?.let { storage.getReminderById(it) } ?: storage.getReminderByNodeId(node.id)
                                val transition = Gateway.planCompletion(node, existingRem, now, completeVerb = "Completed")
                                val beforeSnapshot = NodeStateSnapshot(node, existingRem)
                                val afterSnapshot = NodeStateSnapshot(transition.newNode, transition.upsertReminder)
                                val event = RawEvent(
                                    opId = "op_${UUID.randomUUID()}",
                                    opType = "COMPLETE",
                                    targetType = "node",
                                    targetId = node.id,
                                    beforeJson = Json.encodeToString(beforeSnapshot),
                                    afterJson = Json.encodeToString(afterSnapshot),
                                    tsUtc = now
                                )
                                val deleteId = if (transition.isRecurring) null else (transition.deleteReminderId ?: reminderId)
                                storage.updateNodeAndCommit(
                                    transition.newNode,
                                    event,
                                    deleteReminderId = deleteId,
                                    upsertReminder = transition.upsertReminder
                                )
                                val nextRem = transition.upsertReminder
                                if (nextRem != null) {
                                    scheduler.schedule(nextRem)
                                } else if (deleteId != null) {
                                    scheduler.cancel(deleteId)
                                }
                            } else if (reminderId != null) {
                                storage.deleteReminder(reminderId)
                            }
                        } else if (reminderId != null) {
                            storage.deleteReminder(reminderId)
                        }

                        if (reminderId != null) {
                            try {
                                DirectBootAlarmStore(context).removeAlarm(reminderId)
                            } catch (_: Exception) {}
                        }
                    }
                    ACTION_SNOOZE -> {
                        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return@launch
                        val extraNodeId = intent.getStringExtra(EXTRA_NODE_ID)?.takeIf { it.isNotBlank() }
                        val extraTier = intent.getStringExtra(EXTRA_TIER)?.let {
                            if (it.equals("GENTLE", ignoreCase = true)) AlarmTier.GENTLE else AlarmTier.ALARM
                        } ?: AlarmTier.ALARM
                        val text = intent.getStringExtra(EXTRA_TEXT) ?: "Reminder"
                        val existing = storage.getReminderById(reminderId)
                        val isRecurring = existing?.rrule != null || reminderId.startsWith("snooze_")
                        // Never overwrite an already-advanced recurring reminder slot; snooze uses a one-shot id.
                        val targetId = if (existing == null || existing.rrule != null) "snooze_${reminderId.removePrefix("snooze_")}" else reminderId
                        val snoozeFireAt = now + 10 * 60_000L // 10 minutes
                        val snoozedReminder = Reminder(
                            id = targetId,
                            text = existing?.text ?: text,
                            fireAtMillis = snoozeFireAt,
                            nodeId = existing?.nodeId ?: extraNodeId,
                            tier = if (isRecurring) AlarmTier.ALARM else (existing?.tier ?: extraTier),
                            rrule = null
                        )
                        storage.saveReminder(snoozedReminder)
                        try {
                            DirectBootAlarmStore(context).saveAlarm(
                                id = targetId,
                                fireAtMillis = snoozeFireAt,
                                tier = snoozedReminder.tier,
                                label = "Reminder"
                            )
                        } catch (_: Exception) {}
                        scheduler.schedule(snoozedReminder)
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.e("ReminderActionReceiver", "Failed handling reminder action $action", t)
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
