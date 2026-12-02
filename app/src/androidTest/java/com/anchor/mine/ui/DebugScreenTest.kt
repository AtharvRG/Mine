// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.anchor.core.ui.UiAction
import com.anchor.core.ui.UiState
import com.mine.companion.store.MineAction
import com.mine.companion.store.PlatformSnapshot
import com.mine.companion.ui.screens.S30Debug
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Diagnostics (`S30Debug`) UI & destructive-reset guard verification.
 */
class DebugScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun debugScreen_RendersSectionsAndStats() {
        val state = mutableStateOf(
            testMineState {
                copy(
                    engine = UiState(onboardingDone = true, debugStats = "Nodes: 12\nReminders: 3", selfTestStatus = "All clear"),
                    platform = PlatformSnapshot(micGranted = true, notificationsGranted = true),
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                S30Debug()
            }
        }

        compose.onNodeWithText("Diagnostics").assertIsDisplayed()
        compose.onNodeWithText("Proactive gate").assertIsDisplayed()
        compose.onNodeWithText("Nodes: 12\nReminders: 3").assertIsDisplayed()
        compose.onNodeWithText("Refresh").assertIsDisplayed()
    }

    @Test
    fun resetDatabase_RequiresTypingDELETE() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(testMineState())
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S30Debug()
            }
        }

        compose.onNodeWithText("Refresh").performScrollTo().performClick()
        assertTrue(actions.any { it == MineAction.Engine(UiAction.RefreshStats) })

        compose.onNodeWithText("Reset database…").performScrollTo().performClick()
        compose.onNodeWithText("Erase everything permanently").performScrollTo().assertIsNotEnabled()

        compose.onNodeWithText("Type DELETE").performScrollTo().performTextInput("DELETE")
        compose.onNodeWithText("Erase everything permanently").performScrollTo().assertIsEnabled().performClick()
        assertTrue(actions.any { it == MineAction.Engine(UiAction.ConfirmResetDatabase(true)) })
    }
}
