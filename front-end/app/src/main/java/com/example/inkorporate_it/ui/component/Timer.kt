package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

/**
 * Displays the remaining round time (e.g. "0:45").
 * Turns red when 10 seconds or less remain.
 */
@Composable
fun GameTimer(
    secondsLeft: Int,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = MaterialTheme.colorScheme.outline,
) {
    val safeSeconds = secondsLeft.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val seconds = safeSeconds % 60
    val formattedTime = "%d:%02d".format(minutes, seconds)

    val isLowTime = safeSeconds in 1..10
    val textColor = if (isLowTime) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isLowTime) MaterialTheme.colorScheme.error else borderColor,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = formattedTime,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor,
            )
        }
    }
}

/**
 * Reusable top game status bar shared by both the Guessing and Drawing screens.
 *
 * - Left: Current round progress (e.g. "Round 1/3")
 * - Center: Word dashes for guessers (`isDrawing = false`) or the full secret word for the drawer (`isDrawing = true`)
 * - Right: Live round countdown via [GameTimer]
 */
@Composable
fun GameInfoBar(
    round: Int,
    totalRounds: Int,
    wordText: String,
    secondsLeft: Int,
    isDrawing: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val borderColor = if (isDark) Color.White else Color.Black

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Left: Round indicator
            Text(
                text = "Round $round/$totalRounds",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            // Center: Secret word (for drawer) or blank dashes / revealed letters (for guessers)
            if (isDrawing) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "YOUR WORD",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                    Text(
                        text = wordText.uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            } else {
                Text(
                    text = wordText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            // Right: Countdown timer
            GameTimer(secondsLeft = secondsLeft)
        }
    }
}

@Preview(showBackground = true, name = "GameInfoBar - Guessing (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "GameInfoBar - Guessing (Dark)")
@Composable
fun GameInfoBarGuessingPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background,
        ) {
            GameInfoBar(
                round = 1,
                totalRounds = 3,
                wordText = "_ _ _ _ _",
                secondsLeft = 45,
                isDrawing = false,
            )
        }
    }
}

@Preview(showBackground = true, name = "GameInfoBar - Drawing (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "GameInfoBar - Drawing (Dark)")
@Composable
fun GameInfoBarDrawingPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface(
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.background,
        ) {
            GameInfoBar(
                round = 2,
                totalRounds = 3,
                wordText = "APPLE",
                secondsLeft = 9,
                isDrawing = true,
            )
        }
    }
}