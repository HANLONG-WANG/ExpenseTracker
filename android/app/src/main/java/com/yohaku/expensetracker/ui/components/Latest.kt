package com.yohaku.expensetracker.ui.components

import androidx.compose.runtime.*

/**
 * The newest [value] for code that outlives a composition: gestures, effects, listeners and content composed on its own.
 * Not rememberUpdatedState: that compares with equals, and two `::localFunction` references are equal whatever they captured,
 * so it would hold on to the first callback.
 */
@Composable internal fun <T> rememberLatest(value:T):State<T> =
    remember{mutableStateOf(value,referentialEqualityPolicy())}.apply{this.value=value}
