// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mine.companion.store.ItemStatus
import com.mine.companion.store.ItemType
import com.mine.companion.store.MemoryTab
import com.mine.companion.store.MineAction
import com.mine.companion.store.MineItem
import com.mine.companion.store.SoulCategory
import com.mine.companion.store.SoulFact
import com.mine.companion.store.SoulSource
import com.mine.companion.ui.screens.S20AboutYouSoul
import com.mine.companion.ui.screens.S22MemoryHub
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Verifies the `S22MemoryHub` viewer for tasks, soul facts, and tab switches.
 */
class MemoryScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun item(id: String, title: String, localOnly: Boolean = false) = MineItem(
        id = id,
        title = title,
        type = ItemType.task,
        status = ItemStatus.todo,
        dueLabel = "Today",
        strikethroughHistory = emptyList(),
        slipCount = 0,
        localOnly = localOnly,
        provenance = "You",
        relations = emptyList(),
    )

    private fun fact(id: String, text: String, localOnly: Boolean = false) = SoulFact(
        id = id,
        text = text,
        category = SoulCategory.Preferences,
        confidence = 3,
        source = SoulSource.chat,
        pinned = false,
        localOnly = localOnly,
    )

    @Test
    fun memoryScreen_ListsItemsAndSoulFactsAcrossTabs() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(
            testMineState {
                copy(
                    memoryActiveTab = MemoryTab.Items,
                    items = listOf(item("n1", "Pay the electricity bill"), item("n2", "Book the dentist", localOnly = true)),
                    soulFacts = listOf(fact("s1", "Prefers tea over coffee")),
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S22MemoryHub()
            }
        }

        compose.onNodeWithText("Pay the electricity bill").assertIsDisplayed()
        compose.onNodeWithText("Book the dentist").assertIsDisplayed()

        compose.onNodeWithText("Calendar").performClick()
        assertTrue(actions.contains(MineAction.SetMemoryTab(MemoryTab.Agenda)))
        compose.onNodeWithText("Trash").performClick()
        assertTrue(actions.contains(MineAction.SetMemoryTab(MemoryTab.Trash)))
    }

    @Test
    fun aboutYouSoul_DisplaysFacts() {
        val state = mutableStateOf(
            testMineState {
                copy(soulFacts = listOf(fact("s1", "Prefers tea over coffee")))
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                S20AboutYouSoul()
            }
        }

        compose.onNodeWithText("Prefers tea over coffee").assertIsDisplayed()
    }

    @Test
    fun memoryScreen_EmptyAgenda_RendersGracefully() {
        val state = mutableStateOf(
            testMineState {
                copy(memoryActiveTab = MemoryTab.Agenda, items = emptyList(), soulFacts = emptyList())
            }
        )
        compose.setContent {
            ProvideTestMine(state) {
                S22MemoryHub()
            }
        }

        compose.onNodeWithText("Memory").assertIsDisplayed()
    }
}
