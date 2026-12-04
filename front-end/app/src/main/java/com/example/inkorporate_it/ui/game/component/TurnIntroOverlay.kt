package com.example.inkorporate_it.ui.game.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.example.inkorporate_it.ui.component.InkButton
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

/**
 * Overlay for the drawer on DrawingScreen:
 * Shows "Your word to draw is [word]" with the countdown ring and a "Start" button.
 */
@Composable
fun DrawerTurnOverlay(
    word: String,
    secondsLeft: Int,
    totalSeconds: Int,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CountdownCard(
        title = "Your word to draw is",
        headline = word,
        secondsLeft = secondsLeft,
        totalSeconds = totalSeconds,
        modifier = modifier,
        action = {
            InkButton(onClick = onStart) {
                Text("Start")
            }
        },
    )
}

/**
 * Overlay for the guesser on GuessingScreen:
 * Shows "[Drawer Name] is getting their word" with the countdown ring (no Start button).
 */
@Composable
fun GuesserTurnOverlay(
    drawerName: String?,
    secondsLeft: Int,
    totalSeconds: Int,
    modifier: Modifier = Modifier,
) {
    CountdownCard(
        title = "${drawerName ?: "The drawer"} is getting their word",
        headline = null,
        secondsLeft = secondsLeft,
        totalSeconds = totalSeconds,
        modifier = modifier,
    )
}
@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun DrawerTurnOverlayPreview() {
    InkorporateitTheme(dynamicColor = false) { // <--- Added dynamicColor = false
        Box(modifier = Modifier.background(Color.White)) {
            DrawerTurnOverlay(
                word = "TREE",
                secondsLeft = 3,
                totalSeconds = 5,
                onStart = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun GuesserTurnOverlayPreview() {
    InkorporateitTheme {
        GuesserTurnOverlay(
            drawerName = "Mia",
            secondsLeft = 3,
            totalSeconds = 5,
        )
    }
}