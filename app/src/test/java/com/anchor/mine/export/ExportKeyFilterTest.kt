// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.export

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportKeyFilterTest {

    @Test
    fun isCredentialMetaKey_excludesAllApiKeysAndTokensWithoutDroppingDayKeys() {
        val mustExclude = listOf(
            "ep",
            "key",
            "mod",
            "provider.fallback.key",
            "key_fallback",
            "key.fallback",
            "key.worker",
            "provider.worker.key",
            "provider.extra_keys",
            "ambient.nim.keys",
            "ambient.nim_keys",
            "ambient.stt.nim_keys",
            "oauth.token",
            "service_token",
            "openai_api_key",
            "client_secret",
            "auth_key_v2",
        )
        for (k in mustExclude) {
            assertTrue("Expected credential key '$k' to be filtered", AndroidExportManager.isCredentialMetaKey(k))
        }

        val mustKeep = listOf(
            "day_key",
            "ui.last_day_key",
            "hotkey",
            "ambient.stt.nim_key_count",
            "keyboard.shortcuts",
            "voice.tts.engine",
            "update.post_update_popup_code",
            "ui.theme",
        )
        for (k in mustKeep) {
            assertFalse("Expected non-credential setting '$k' to be retained", AndroidExportManager.isCredentialMetaKey(k))
        }
    }
}
