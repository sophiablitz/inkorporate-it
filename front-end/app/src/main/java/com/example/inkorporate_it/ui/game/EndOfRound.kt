package com.example.inkorporate_it.ui.game

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.example.inkorporate_it.ui.component.ResultColumnLabels
import com.example.inkorporate_it.ui.component.ResultRow
import com.example.inkorporate_it.ui.component.dotGrid
import com.example.inkorporate_it.ui.theme.InkorporateitTheme
import it.inkorporate.protocol.MAX_PLAYERS

@Composable
fun EndOfRoundScreen(
    state: GameUiState,
    onContinueGame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drawerName = state.players.firstOrNull { it.isDrawing }?.name
    // Window size for scaling layout on small / large screens
    val windowSize = LocalWindowInfo.current.containerSize
    val (windowWidth, windowHeight) = with(LocalDensity.current) {
        windowSize.width.toDp() to windowSize.height.toDp()
    }
    // The same text sizes as End of Game, so the two results screens match.
    val textScale = endOfGameTextScale(windowHeight)
    val maxContentWidth = if (windowWidth >= 600.dp) 440.dp else 480.dp
    // Once everyone still in the room has drawn, this round is over: this was its last turn.
    val roundIsOver = state.players.all { it.hasDrawnThisRound }
    val ranked = endOfRoundOrder(state.players, roundIsOver)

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
            // "Round 1 of 3", whose turn just ended, and the word
            RoundTitle(
                round = state.round,
                totalRounds = state.totalRounds,
                drawerName = drawerName,
                word = state.wordHint,
                textScale = textScale,
                modifier = Modifier
                    .weight(20f)
                    .fillMaxWidth(),
            )

            // Result rows for each player
            PlayerResultsList(
                players = ranked,
                textScale = textScale,
                showRoundPoints = roundIsOver,
                modifier = Modifier
                    .weight(60f)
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
                        // After the last round comes End of Game, otherwise the next round.
                        val isLastRound = state.round == state.totalRounds && state.totalRounds != 0
                        Text(
                            when {
                                !roundIsOver -> "Start Next Turn"
                                isLastRound -> "View Final Standings"
                                else -> "Start Next Round"
                            }
                        )
                    }
                } else {
                    // Nobody has to wait for the host: the server starts the next turn by itself
                    // after TURN_RESULTS_SECONDS. The host's button only starts it sooner.
                    Text(
                        text = "Next turn starts soon...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun RoundTitle(
    round: Int,
    totalRounds: Int,
    drawerName: String?,
    word: String,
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
            text = if (totalRounds > 0) "Round $round of $totalRounds" else "Round results",
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp * textScale),
            fontWeight = FontWeight.SemiBold, // the same weight as End of Game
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

        // The word everyone was guessing. When the turn ends, the server reveals it to every
        // player, so wordHint holds the whole word here, not blanks.
        if (word.isNotBlank()) {
            Text(
                text = "The word was: $word",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp * textScale),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PlayerResultsList(
    players: List<GamePlayer>,
    textScale: Float,
    showRoundPoints: Boolean, // only on the round's last turn, when the round's points are all in
    modifier: Modifier = Modifier,
) {
    // The rows shrink on short phones so all 8 players fit without scrolling: there are only a
    // few seconds on this screen, too short to scroll to your own row.
    BoxWithConstraints(modifier) {
        // The labels take LabelsHeight plus a 4dp gap; the rows share what's left.
        val rowHeight = endOfRoundRowHeight(maxHeight - LabelsHeight - 4.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // "turn", and "round" on the round's last turn, each over its column, in the same colors as the numbers.
            ResultColumnLabels(
                textScale = textScale,
                showRound = showRoundPoints,
                showTotal = false, // totals are only on End of Game
                modifier = Modifier.height(LabelsHeight),
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(players) { index, player ->
                    ResultRow(
                        rank = index + 1,
                        name = player.name,
                        score = null, // totals are only on End of Game
                        avatar = player.avatar,
                        rowHeight = rowHeight,
                        // By id, not name, so two players with the same name never both get "You" (#259).
                        isMe = player.isMe,
                        textScale = textScale,
                        // This turn's points, shown as "+N", so players see what they just earned.
                        pointsThisTurn = player.pointsThisTurn,
                        // What each player got this round, in gold after the turn's "+N".
                        // null until the round's last turn, so the column only shows once it's complete.
                        pointsThisRound = if (showRoundPoints) player.pointsThisRound else null,
                    )
                }
            }
        }
    }
}

private val LabelsHeight = 18.dp

/**
 * End of Round's order: by the points the rows show, highest first. That's the round's points on
 * its last turn, and the turn's points on every other turn. Ties go to whoever joined first.
 */
internal fun endOfRoundOrder(players: List<GamePlayer>, roundIsOver: Boolean): List<GamePlayer> =
    rankPlayers(players) { if (roundIsOver) it.pointsThisRound else it.pointsThisTurn }

/**
 * Height of one row, from the height of the list's region: room for MAX_PLAYERS (8) rows,
 * the 8dp gaps between them, and 3dp for the last row's shadow. Kept between 30dp and 46dp,
 * like End of Game's rows. It counts 8 rows, not this game's players, so the rows don't change
 * size when someone joins or leaves.
 */
internal fun endOfRoundRowHeight(regionHeight: Dp): Dp =
    ((regionHeight - 3.dp - 8.dp * (MAX_PLAYERS - 1)) / MAX_PLAYERS).coerceIn(30.dp, 46.dp)

// The preview players, with Jerry (p2) as this phone, so the previews show the "You" pill,
// and some points this turn: Alejandro drew, Jerry guessed it, the others didn't.
private val previewTurnPoints = mapOf("p1" to 60, "p2" to 90)
private val previewRoundPoints = mapOf("p1" to 110, "p2" to 90, "p3" to 40)
// Getters, not stored vals: previewPlayers comes from GameUiState.kt, whose previews build ink
// strokes, and ink needs native code that only a device has. As getters, EndOfRoundTest can
// load this file on the computer.
private val previewRoundPlayers: List<GamePlayer>
    get() = previewPlayers.map {
        it.copy(
            isMe = it.id == "p2",
            pointsThisTurn = previewTurnPoints[it.id] ?: 0,
            pointsThisRound = previewRoundPoints[it.id] ?: 0,
        )
    }

// 8 players, for the small-phone preview: the rows have to shrink to fit.
private val previewEightPlayers: List<GamePlayer>
    get() = previewFinalPlayers.mapIndexed { i, player ->
        player.copy(
            pointsThisTurn = listOf(120, 0, 90, 60, 0, 30, 0, 0)[i],
            pointsThisRound = listOf(240, 80, 90, 160, 0, 30, 50, 0)[i],
            hasDrawnThisRound = true, // the round's last turn, so this preview shows the round column
        )
    }

@Composable
private fun EndOfRoundPreview(isHost: Boolean, players: List<GamePlayer> = previewRoundPlayers) {
    InkorporateitTheme(dynamicColor = false) {
        Surface {
            EndOfRoundScreen(
                state = previewGuesserState.copy(
                    phase = GamePhase.RoundOver,
                    round = 1,
                    totalRounds = 3,
                    isHost = isHost,
                    players = players,
                    wordHint = "barn",
                ),
                onContinueGame = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844, name = "End of round - Host")
@Composable
private fun EndOfRoundScreenPreview() = EndOfRoundPreview(isHost = true)

@Preview(showBackground = true, widthDp = 390, heightDp = 844, name = "End of round - Guesser")
@Composable
private fun EndOfRoundScreenGuesserPreview() = EndOfRoundPreview(isHost = false)

@Preview(showBackground = true, widthDp = 360, heightDp = 640, name = "End of round - small phone, 8 players")
@Composable
private fun EndOfRoundScreenSmallPreview() = EndOfRoundPreview(isHost = false, players = previewEightPlayers)
