// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.mine.companion.store.ChatMessage
import com.mine.companion.store.ScreenId
import com.mine.companion.store.Sender
import com.mine.companion.ui.screens.ChatAndDayPage
import org.junit.Rule
import org.junit.Test

/**
 * Verifies reverse-layout chat rendering opens at the newest message cleanly with long histories,
 * streaming turns, and empty conversation state.
 */
class ChatScrollBoundsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun testScrollLandsOnLatestMessageWithLongHistory() {
        val msgs = (1..40).map { i ->
            ChatMessage(
                id = "m$i",
                sender = if (i % 2 == 1) Sender.user else Sender.assistant,
                text = "message $i",
                timestamp = "12:${(i % 60).toString().padStart(2, '0')}",
            )
        }
        val state = mutableStateOf(
            testMineState {
                copy(
                    currentScreen = ScreenId.S15,
                    todayMessages = msgs,
                    chatBusy = false,
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                ChatAndDayPage(isPastDayPage = false)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("message 40").assertIsDisplayed()
    }

    @Test
    fun testStreamingReplyComposesCleanly() {
        val msgs = listOf(
            ChatMessage("u1", Sender.user, "Plan my afternoon", "14:00"),
            ChatMessage("a1", Sender.assistant, "Starting with emails then deep work.", "14:00"),
        )
        val state = mutableStateOf(
            testMineState {
                copy(currentScreen = ScreenId.S15, todayMessages = msgs, chatBusy = true)
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                ChatAndDayPage(isPastDayPage = false)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Plan my afternoon").assertIsDisplayed()
    }

    @Test
    fun testEmptyChatDoesNotThrow() {
        val state = mutableStateOf(testMineState { copy(currentScreen = ScreenId.S15, todayMessages = emptyList()) })
        compose.setContent {
            ProvideTestMine(state) {
                ChatAndDayPage(isPastDayPage = false)
            }
        }
        compose.waitForIdle()
    }
}
