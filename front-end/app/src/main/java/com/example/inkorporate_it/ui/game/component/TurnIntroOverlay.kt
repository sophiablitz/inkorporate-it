package com.example.inkorporate_it.ui.game.component

import androidx.compose.material3.rememberDrawerState
import com.example.inkorporate_it.ui.game.GameUiState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier




/**
 * Overlay for the drawer on DrawingScreen:
 * Shows "Your word to draw is [word]" with the countdown ring.
 */
@Composable
fun DrawerTurnOverlay(
    word: String,
    modifier: Modifier = Modifier,
    durationSeconds: Int,
    onFinished: () -> Unit = {}
) {
    CountdownCard(
        title = "Your word to draw is",
        headline = word,
        modifier = modifier,
        durationSeconds = durationSeconds,
        onFinished = onFinished
    )
}


/**
 * Overlay for the guesser on DrawingScreen:
 * Shows "The drawer is getting their word" with the countdown ring.
 */
@Composable
fun GuesserTurnOverlay(
    drawerName: String?,
    modifier: Modifier = Modifier,
    durationSeconds: Int,
    onFinished: () -> Unit = {}
) {
    CountdownCard(
        title = "${drawerName ?: "The drawer"} is getting their word",
        headline = null,
        modifier = modifier,
        durationSeconds = durationSeconds,
        onFinished = onFinished
    )
}