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
import androidx.compose.ui.test.performTextInput
import com.mine.companion.store.MineAction
import com.mine.companion.store.ScreenId
import com.mine.companion.ui.screens.S01LaunchGate
import com.mine.companion.ui.screens.S03Consent
import com.mine.companion.ui.screens.S04SetupBasics
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies first-run onboarding gates (`S01LaunchGate`, `S03Consent`, `S04SetupBasics`).
 */
class OnboardingGateTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun launchGate_OffersGetStarted_WhenNotOnboarded() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(testMineState { copy(onboardingDone = false) })
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S01LaunchGate()
            }
        }

        compose.onNodeWithText("Get started").assertIsDisplayed().performClick()
        assertTrue(actions.contains(MineAction.Navigate(ScreenId.S02)))
    }

    @Test
    fun consentStep_RequiresExplicitAcceptanceBeforeContinue() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(testMineState { copy(onboardingDone = false, consentAccepted = false) })
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S03Consent()
            }
        }

        compose.onNodeWithText("Your words stay yours.").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsNotEnabled()

        compose.onNodeWithText("I understand").performClick()
        assertTrue(actions.contains(MineAction.SetConsent(true)))

        state.value = state.value.copy(consentAccepted = true)
        compose.waitForIdle()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()
        assertTrue(actions.contains(MineAction.Navigate(ScreenId.S04)))
    }

    @Test
    fun setupBasics_TypingName_DispatchesSetUserName() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(testMineState { copy(onboardingDone = false) })
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S04SetupBasics()
            }
        }

        compose.onNodeWithText("What should I call you?").assertIsDisplayed()
        compose.onNodeWithText("Your name").performTextInput("Alex")
        assertTrue(actions.any { it is MineAction.SetUserName && it.name == "Alex" })
    }
}
