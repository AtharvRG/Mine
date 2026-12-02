// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.anchor.core.storage.Storage
import com.anchor.mine.MainActivity
import com.anchor.mine.MineApp
import com.anchor.mine.alarms.NotificationChannels
import com.anchor.mine.capture.CaptureNotifications
import kotlinx.coroutines.launch

object ChatReplyNotifier {
    const val NOTIFICATION_ID = 202611

    /** Storage provider for testing or direct access */
    var storageProvider: (() -> Storage?)? = null

    /** Last known "hide notification content" choice, for calls made on the main thread; null until read. */
    @Volatile private var hideContentCache: Boolean? = null

    /**
     * Posts Mine's message. [title] names why it was sent ("Morning briefing", "After your call");
     * plain replies keep "Mine".
     */
    fun notify(context: Context, reply: String, title: String? = null) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snippet = reply.trim().take(120)
        val channelId = NotificationChannels.CHAT_REPLY
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(com.anchor.mine.R.drawable.ic_notification)
            .setContentTitle(title?.let { "Mine \u00B7 $it" } ?: "Mine")
            .setContentText(snippet)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reply.trim()))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .addAction(CaptureNotifications.replyAction(context, NOTIFICATION_ID))
            .setAutoCancel(true)
            .setVibrate(null)

        // Never block the main thread on storage: there, the last known choice is used and the
        // cache is refreshed in the background; elsewhere the setting is read directly.
        val onMain = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        val app = context.applicationContext as? MineApp
        val hideContent = if (onMain) {
            if (app != null && app.sharedStorage.isCompleted) {
                app.applicationScope.launch {
                    runCatching { hideContentCache = app.sharedStorage.await().getSetting("privacy.hide_notification_content") == "1" }
                }
            }
            // Not read yet: hide, the private choice, rather than risk showing content.
            hideContentCache ?: true
        } else {
            val storage = storageProvider?.invoke() ?: if (app != null && app.sharedStorage.isCompleted) {
                runCatching { kotlinx.coroutines.runBlocking { app.sharedStorage.await() } }.getOrNull()
            } else null
            (storage?.let { st ->
                runCatching { kotlinx.coroutines.runBlocking { st.getSetting("privacy.hide_notification_content") == "1" } }.getOrNull()
            } ?: hideContentCache ?: false).also { hideContentCache = it }
        }
        if (hideContent) {
            val publicNotification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(com.anchor.mine.R.drawable.ic_notification)
                .setContentTitle("Mine")
                .setContentText("New message")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            builder.setPublicVersion(publicNotification)
        }

        manager.notify(NOTIFICATION_ID, builder.build())
    }
}
