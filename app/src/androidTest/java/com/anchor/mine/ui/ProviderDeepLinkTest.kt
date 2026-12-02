// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.anchor.mine.MainActivity
import com.anchor.mine.MineApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

class ProviderDeepLinkTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun testProviderDeepLink_ImportsConfigViaIntent() {
        val app = ApplicationProvider.getApplicationContext<MineApp>()
        val targetEndpoint = "https://api.groq.com/openai/v1"
        val prevSettings = runBlocking {
            val s = app.sharedStorage.await()
            val prev = mapOf(
                "ep" to (s.getSetting("ep") ?: ""),
                "mod" to (s.getSetting("mod") ?: ""),
                "key" to (s.getSetting("key") ?: ""),
                "privacy.app_lock" to (s.getSetting("privacy.app_lock") ?: "0"),
            )
            // Ensure clean pre-state even if earlier tests enabled app lock or imported Groq.
            s.saveSettings(
                mapOf(
                    "ep" to if (prev["ep"] == targetEndpoint) "" else prev.getValue("ep"),
                    "mod" to if (prev["ep"] == targetEndpoint) "" else prev.getValue("mod"),
                    "privacy.app_lock" to "0",
                )
            )
            prev
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("mine://provider?endpoint=https%3A%2F%2Fapi.groq.com%2Fopenai%2Fv1&model=llama-3.3-70b-versatile&key=gsk-deep-link")).apply {
            setClass(app, MainActivity::class.java)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        try {
            ActivityScenario.launch<MainActivity>(intent).use {
                compose.waitUntil(timeoutMillis = 10_000L) {
                    compose.onAllNodesWithText("Use this AI provider?").fetchSemanticsNodes().isNotEmpty()
                }

                // P0-03 security gate: deep links never silently overwrite saved provider config before user confirms.
                val storage = app.sharedStorage
                runBlocking {
                    val s = storage.await()
                    assertNotEquals(targetEndpoint, s.getSetting("ep"))
                }

                compose.onNodeWithText("Use it").performClick()

                runBlocking {
                    val s = storage.await()
                    var attempts = 0
                    while (attempts++ < 200 && s.getSetting("mod") != "llama-3.3-70b-versatile") {
                        kotlinx.coroutines.delay(100L)
                    }
                    assertEquals(targetEndpoint, s.getSetting("ep"))
                    assertEquals("llama-3.3-70b-versatile", s.getSetting("mod"))
                    assertEquals("gsk-deep-link", s.getSetting("key"))
                }
            }
        } finally {
            runBlocking {
                app.sharedStorage.await().saveSettings(prevSettings)
            }
        }
    }
}
