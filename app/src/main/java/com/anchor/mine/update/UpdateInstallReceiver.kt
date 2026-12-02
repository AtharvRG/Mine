// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/** Result of an update install session: shows Android's confirmation, or reports the outcome. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { UpdateManager.onInstallFinished("Couldn't open Android's installer: ${it.message}") }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> UpdateManager.onInstallFinished(null)
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                UpdateManager.onInstallFinished(
                    when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> "Update cancelled."
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android refused the update: it conflicts with the installed app (usually a different signing key)."
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage to install the update."
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This update isn't compatible with this phone."
                        else -> "Update failed${msg?.let { ": $it" } ?: "."}"
                    }
                )
            }
        }
    }
}
