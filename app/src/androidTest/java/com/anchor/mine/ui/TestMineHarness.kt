// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.mine.companion.store.LocalMine
import com.mine.companion.store.MineAction
import com.mine.companion.store.MineHandle
import com.mine.companion.store.MineSeed
import com.mine.companion.store.MineUiState
import com.mine.companion.ui.theme.DarkPalette
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineTheme

/** Minimal Compose harness feeding `LocalMine` + `MineTheme` cleanly for instrumentation UI tests. */
@Composable
internal fun ProvideTestMine(
    state: MutableState<MineUiState> = remember { mutableStateOf(MineSeed.initial.copy(isHydrating = false)) },
    onAction: (MineAction) -> Unit = {},
    content: @Composable () -> Unit,
) {
    Mine.palette = DarkPalette
    val handle = remember(state, onAction) { MineHandle(state, onAction) }
    MineTheme(dark = true) {
        CompositionLocalProvider(LocalMine provides handle) {
            content()
        }
    }
}

internal fun testMineState(block: MineUiState.() -> MineUiState = { this }): MineUiState =
    MineSeed.initial.copy(isHydrating = false).block()
