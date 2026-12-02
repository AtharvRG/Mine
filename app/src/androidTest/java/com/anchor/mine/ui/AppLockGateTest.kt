// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.anchor.core.ui.UiState
import com.mine.companion.store.MineAction
import com.mine.companion.store.ScreenId
import com.mine.companion.ui.screens.BootRecoveryScreen
import com.mine.companion.ui.screens.LockScreen
import com.mine.companion.ui.screens.S26Settings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies app lock gate, unlock action, and keystore recovery UI in production companion UI.
 */
class AppLockGateTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun lockScreen_DisplaysLockCopy_AndInvokesUnlock() {
        var unlocked = false
        compose.setContent {
            ProvideTestMine {
                LockScreen(onUnlock = { unlocked = true })
            }
        }

        compose.onNodeWithText("Mine is locked").assertIsDisplayed()
        compose.onNodeWithText("Unlock to see your chats and memories.").assertIsDisplayed()
        compose.onNodeWithText("Unlock").assertIsDisplayed().performClick()
        assertTrue(unlocked)
    }

    @Test
    fun bootRecoveryScreen_KeystoreLost_OffersResetAndBackupCheck() {
        val actions = mutableListOf<MineAction>()
        compose.setContent {
            ProvideTestMine(onAction = { actions += it }) {
                BootRecoveryScreen(error = "KEYSTORE_LOST")
            }
        }

        compose.onNodeWithText("Mine can't unlock your data").assertIsDisplayed()
        compose.onNodeWithText("Reset Mine").assertIsDisplayed().performClick()
        compose.onNodeWithText("Tap again to erase and start fresh").assertIsDisplayed()
    }

    @Test
    fun unlockedSettings_ReflectsAppLockState() {
        val state = mutableStateOf(
            testMineState {
                copy(
                    currentScreen = ScreenId.S26,
                    engine = UiState(onboardingDone = true, appLockEnabled = true, isAppLocked = false),
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                S26Settings()
            }
        }

        compose.onNodeWithText("App lock on").performScrollTo().assertIsDisplayed()
    }
}
