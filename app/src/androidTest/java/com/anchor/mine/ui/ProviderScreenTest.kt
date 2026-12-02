// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.anchor.core.ui.UiAction
import com.anchor.core.ui.UiState
import com.mine.companion.store.MineAction
import com.mine.companion.ui.screens.ProviderSettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Verifies O-2 on `ProviderSettingsScreen`: persisted config re-seeds cleanly without concatenation,
 * and editing + clicking Save dispatches `SaveProvider` with the exact field values.
 */
class ProviderScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun providerSettings_RecomposedWithPersistedConfig_ShowsExactValues() {
        val state = mutableStateOf(testMineState())
        compose.setContent {
            ProvideTestMine(state) {
                ProviderSettingsScreen()
            }
        }

        state.value = state.value.copy(
            engine = UiState(
                providerEndpoint = "https://api.mistral.ai/v1/chat/completions",
                providerKey = "sk-live-key",
                providerModel = "mistral-small-latest",
            )
        )
        compose.waitForIdle()

        compose.onNodeWithText("https://api.mistral.ai/v1/chat/completions").assertIsDisplayed()
        compose.onNodeWithText("mistral-small-latest").assertIsDisplayed()
    }

    @Test
    fun providerSettings_EditAndSave_DispatchesExactConfig() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(
            testMineState {
                copy(
                    engine = UiState(
                        providerEndpoint = "https://api.openai.com/v1/chat/completions",
                        providerKey = "sk-old",
                        providerModel = "gpt-4o-mini",
                    )
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                ProviderSettingsScreen()
            }
        }

        compose.onNodeWithText("https://api.openai.com/v1/chat/completions")
            .performTextReplacement("https://api.mistral.ai/v1/chat/completions")
        compose.onNodeWithText("gpt-4o-mini").performTextReplacement("mistral-small-latest")
        compose.onNodeWithText("Save").performClick()

        val saved = actions.filterIsInstance<MineAction.Engine>()
            .map { it.action }
            .filterIsInstance<UiAction.SaveProvider>()
            .single()
        assertEquals("https://api.mistral.ai/v1/chat/completions", saved.endpoint)
        assertEquals("sk-old", saved.key)
        assertEquals("mistral-small-latest", saved.model)
    }
}
