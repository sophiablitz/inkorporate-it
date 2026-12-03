package com.example.inkorporate_it.ui.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inkorporate_it.ui.component.InkButton
import com.example.inkorporate_it.ui.component.ResultRow
import com.example.inkorporate_it.ui.component.dotGrid
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

@Composable
fun EndOfRoundScreen(
    state: GameUiState,
    onContinueGame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drawerName = state.players.firstOrNull { it.isDrawing }?.name
    // Sort players by total score descending
    val ranked = state.players.sortedByDescending { it.score }
    // Window size for scaling layout on small / large screens
    val windowSize = LocalWindowInfo.current.containerSize
    val (windowWidth, windowHeight) = with(LocalDensity.current) {
        windowSize.width.toDp() to windowSize.height.toDp()
    }
    val textScale = endOfRoundTextScale(windowHeight)
    val maxContentWidth = if (windowWidth >= 600.dp) 440.dp else 480.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .dotGrid(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = maxContentWidth)
                .fillMaxWidth(),
        ) {
            // Title Header: "Round 1 of *** Results"
            Title(
                round = state.round,
                totalRounds = state.totalRounds,
                drawerName = drawerName,
                textScale = textScale,
                modifier = Modifier
                    .weight(15f)
                    .fillMaxWidth(),
            )

            // Result rows for each player
            PlayerResultsList(
                players = ranked,
                textScale = textScale,
                modifier = Modifier
                    .weight(65f)
                    .fillMaxWidth(),
            )

            // Bottom action button / waiting text
            Box(
                modifier = Modifier
                    .weight(20f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (state.isHost) {
                    InkButton(onClick = onContinueGame) {
                        Text(if (state.round >= state.totalRounds && state.totalRounds > 0) "View Final Standings" else "Start Next Round")
                    }
                } else {
                    Text(
                        text = "Waiting for host to continue...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Text size multiplier based on window height */
fun endOfRoundTextScale(windowHeight: Dp): Float = when {
    windowHeight <= 640.dp -> 0.9f
    windowHeight >= 900.dp -> 1.05f
    else -> 1f
}

@Composable
fun Title(
    round: Int,
    totalRounds: Int,
    drawerName: String?,
    textScale: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Main Title
        Text(
            text = if (totalRounds > 0) "Round $round of $totalRounds" else "Round Results",
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp * textScale),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        // Subtitle under the round title
        Text(
            text = "End of ${drawerName ?: "the drawer"}'s turn",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp * textScale),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PlayerResultsList(
    players: List<GamePlayer>,
    textScale: Float,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(players) { index, player ->
            ResultRow(
                rank = index + 1,
                name = player.name,
                score = player.score,
                avatar = player.avatar,
                rowHeight = 46.dp,
                // By id, not name, so two players with the same name never both get "You" (#259).
                isMe = player.isMe,
                textScale = textScale,
            )
        }
    }
}

// The preview players, with Jerry (p2) as this phone, so the previews show the "You" pill.
private val previewRoundPlayers = previewPlayers.map { it.copy(isMe = it.id == "p2") }

@Composable
private fun EndOfRoundPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface {
            EndOfRoundScreen(
                state = previewGuesserState.copy(
                    phase = GamePhase.RoundOver,
                    round = 1,
                    totalRounds = 3,
                    isHost = true,
                    players = previewRoundPlayers,
                ),
                onContinueGame = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844, name = "End of round - Host")
@Composable
fun EndOfRoundScreenPreview() = EndOfRoundPreview()

@Preview(showBackground = true, widthDp = 390, heightDp = 844, name = "End of round - Guesser")
@Composable
fun EndOfRoundScreenGuesserPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface {
            EndOfRoundScreen(
                state = previewGuesserState.copy(
                    phase = GamePhase.RoundOver,
                    round = 1,
                    totalRounds = 3,
                    isHost = false,
                    players = previewRoundPlayers,
                ),
                onContinueGame = {},
            )
        }
    }
}