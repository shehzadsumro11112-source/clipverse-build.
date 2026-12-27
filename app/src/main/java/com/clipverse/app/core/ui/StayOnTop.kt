package com.clipverse.app.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow

/**
 * A list that stands at its beginning stays there when something new comes in above (a new chat, people that were found a moment later).
 * Without this the list holds on to the line that was the first one, and the new things are hidden above it. [again] = a new question: always to the top.
 */
@Composable
fun StayOnTop(state: LazyListState, new: Any?, again: Any? = null) = Stay(new, again, { state.isScrollInProgress }, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) { state.requestScrollToItem(0) }

@Composable
fun StayOnTop(state: LazyGridState, new: Any?, again: Any? = null) = Stay(new, again, { state.isScrollInProgress }, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) { state.requestScrollToItem(0) }

@Composable
private fun Stay(new: Any?, again: Any?, moving: () -> Boolean, first: () -> Boolean, up: () -> Unit) {
    val top = remember(again) { mutableStateOf(true) }
    // only a finger (or its swing) takes the list away from its beginning, not a new line
    LaunchedEffect(top) { snapshotFlow { moving() to first() }.collect { (m, f) -> if (m || f) top.value = f } }
    LaunchedEffect(new, again) { if (top.value) up() }
}
