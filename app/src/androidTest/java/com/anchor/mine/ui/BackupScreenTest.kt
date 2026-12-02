// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.anchor.core.ui.UiAction
import com.anchor.core.ui.UiState
import com.mine.companion.store.BackupUi
import com.mine.companion.store.MineAction
import com.mine.companion.store.PlatformSnapshot
import com.mine.companion.ui.screens.S28Backup
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Backup screen UI verification for `S28Backup`.
 */
class BackupScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun backupScreen_ShowsExportRestoreVerifyAndAutoControls() {
        val state = mutableStateOf(testMineState())
        compose.setContent {
            ProvideTestMine(state) {
                S28Backup()
            }
        }

        compose.onNodeWithText("Export encrypted backup").assertIsDisplayed()
        compose.onNodeWithText("Export readable copy (Markdown)").assertIsDisplayed()
        compose.onNodeWithText("Restore from a backup…").assertIsDisplayed()
        compose.onNodeWithText("Check a backup opens").assertIsDisplayed()
        compose.onNodeWithText("Weekly backups").assertIsDisplayed()
    }

    @Test
    fun backupScreen_BusyBannerAndAutoBackupToggleWork() {
        val actions = mutableListOf<MineAction>()
        val state = mutableStateOf(
            testMineState {
                copy(
                    engine = UiState(autoBackupUri = "content://backups/mine", autoBackupEnabled = true),
                    platform = PlatformSnapshot(backup = BackupUi(busy = false, message = "Backup saved.")),
                )
            }
        )
        compose.setContent {
            ProvideTestMine(state, onAction = { actions += it }) {
                S28Backup()
            }
        }

        compose.onNodeWithText("Saving to your chosen folder").assertIsDisplayed()
        compose.onNodeWithText("Weekly backups").performClick()
        assertTrue(actions.any { it is MineAction.Engine && it.action is UiAction.SetAutoBackup })
    }
}
