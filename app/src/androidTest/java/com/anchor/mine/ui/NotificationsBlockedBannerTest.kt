// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.anchor.core.ui.UiState
import com.mine.companion.store.PlatformSnapshot
import com.mine.companion.store.StatusChipState
import com.mine.companion.ui.components.StatusChip
import com.mine.companion.ui.screens.S26Settings
import org.junit.Rule
import org.junit.Test

/**
 * Verifies warning indicators when notifications are blocked or offline/at-risk states are active.
 */
class NotificationsBlockedBannerTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun statusChip_AtRiskOrOffline_DisplaysWarning() {
        val state = mutableStateOf(testMineState { copy(statusChip = StatusChipState.reminders_at_risk) })
        compose.setContent {
            ProvideTestMine(state) {
                StatusChip(onPress = {})
            }
        }

        compose.onNodeWithText("Reminders at risk").assertIsDisplayed()

        state.value = state.value.copy(statusChip = StatusChipState.offline, queuedChatCount = 2)
        compose.waitForIdle()
        compose.onNodeWithText("Offline").assertIsDisplayed()
    }

    @Test
    fun settings_BlockedNotifications_ShowsNeedsAttention() {
        val state = mutableStateOf(
            testMineState {
                copy(
                    engine = UiState(onboardingDone = true, atRisk = false),
                    platform = PlatformSnapshot(notificationsGranted = false),
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                S26Settings()
            }
        }

        compose.onNodeWithText("Needs attention").assertIsDisplayed()
    }
}
