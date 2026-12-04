package com.example.inkorporate_it.ui.game

import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.ink.strokes.Stroke
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.inkorporate_it.model.Avatar
import com.example.inkorporate_it.ui.component.LeaveButton
import com.example.inkorporate_it.ui.component.LeaveGameDialog
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

/*
 * The game: one screen that shows a different composable for each part of the game.
 *
 *   Lobby ──Start──▶ Drawing / Guessing ──▶ End of round ──▶ Drawing / Guessing ...
 *                                                       └──▶ End of game ──▶ Lobby
 *
 * In two parts:
 * 1. GameScreen(gameCode, username, avatar, onLeave): what the app's NavHost calls. Creates the
 *    GameViewModel for this game, reads its uiState, and passes it down.
 * 2. GameScreen(state, ...): picks what to show with when(state.phase). Draws only from
 *    the state it's given, so previews can hand it any GameUiState.
 *
 * The game state decides what shows, not navigation: when the server says the round
 * ended, every phone switches to End of round together.
 *
 * STUB: the placeholder screens' buttons call onStubPhase to jump between phases, so the
 * team can click through the whole game now. Remove them once the server sends the phase.
 */

/**
 * - gameCode: null = create a new game, a 6-digit code = join that game
 * - username, avatar: this player, as set on Home. Sent to the room when creating or joining.
 * - onLeave: go back out of the game (MainActivity pops it off the back stack).
 *   The Leave button and the Back gesture first show LeaveGameDialog; onLeave runs after
 *   GameViewModel.leaveGame(), once the player confirms.
 * - onJoinFailed: the server said no to creating or joining (wrong code, room full...).
 *   MainActivity goes back to Home and shows the message under the code field (#232).
 */
@Composable
fun GameScreen(
    gameCode: String?,
    username: String,
    avatar: Avatar,
    onLeave: () -> Unit,
    onJoinFailed: (message: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Creates the ViewModel the first time, with this game's code and player; after that
    // (rotation, dark mode) it returns the same one. It's tied to this screen's place on the
    // back stack, so it's cleared when the player leaves the game.
    val viewModel: GameViewModel = viewModel(
        factory = GameViewModel.factory(gameCode, username, avatar),
    )

    // collectAsStateWithLifecycle stops listening while the app is in the background.
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // The room closed (the host left or closed it): leave the game. The error toast below
    // says why. In a LaunchedEffect so it runs once when the phase changes, not on every
    // redraw: calling onLeave() on each redraw popped Home too and left a white screen.
    LaunchedEffect(state.phase) {
        if (state.phase == GamePhase.None) onLeave()
    }

    // Whether the "Leave the game?" dialog is showing. rememberSaveable keeps it open
    // when the phone rotates.
    var showLeaveDialog by rememberSaveable { mutableStateOf(false) }

    // The Leave button and the Back gesture both ask first, so a stray tap or swipe
    // doesn't drop the player out of the game.
    val askToLeave = { showLeaveDialog = true }
    // Without this, Back would close the game without asking or telling the ViewModel.
    BackHandler(onBack = askToLeave)

    // When the state has an error, show it as a toast once, then tell the ViewModel it was
    // shown so it clears errorMessage. Keyed on the message, so this runs again only when
    // a new error arrives.
    val context = LocalContext.current
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            viewModel.onErrorShown()
        }
    }

    // Joining failed: there's no game to show, so leave it. The message goes to Home.
    LaunchedEffect(state.joinFailedMessage) {
        state.joinFailedMessage?.let(onJoinFailed)
    }

    if (showLeaveDialog) {
        LeaveGameDialog(
            onConfirm = {
                showLeaveDialog = false
                viewModel.leaveGame()
                onLeave()
            },
            onDismiss = { showLeaveDialog = false },
        )
    }

    GameScreen(
        state = state,
        onStartGame = viewModel::onStartGame,
        onSendMessage = viewModel::onSendMessage,
        onSendStrokes = viewModel::onSendStrokes,
        onClearCanvas = viewModel::onClearCanvas,
        onUndo = viewModel::onUndo,
        onStartDrawing = viewModel::onStartDrawing,
        onContinueGame = viewModel::onStartNextRound,
        onCloseRoom = viewModel::onCloseRoom,
        onGoToLobby = viewModel::onGoToLobby,
        onLeave = askToLeave,
        onStubPhase = viewModel::stubSetPhase,
        modifier = modifier,
    )
}

@Composable
fun GameScreen(
    state: GameUiState,
    onStartGame: () -> Unit,
    onSendMessage: (String) -> Unit,  // for GuessingScreen
    onSendStrokes: (List<Stroke>) -> Unit,  // for DrawingScreen
    onClearCanvas: () -> Unit,  // for DrawingScreen
    onUndo: () -> Unit, // for DrawingScreen
    onStartDrawing: () -> Unit, // for DrawingScreen's getting-ready overlay: the drawer tapped Start
    onContinueGame: () -> Unit,  // for EndOfRound host to continue came after a round
    onCloseRoom: () -> Unit,  // for EndOfGame host to close a room
    onGoToLobby: () -> Unit,  // for EndOfGame host to return to lobby in same room
    onLeave: () -> Unit,  // for player to leave a game
    onStubPhase: (phase: GamePhase, isMyTurnToDraw: Boolean) -> Unit, // STUB: placeholder buttons
    modifier: Modifier = Modifier,
) {
    // Waiting for the server to answer create_room or join_room. Without this, an empty
    // lobby shows, and stays if the join fails (#232). Back still offers to leave.
    if (state.isJoining) {
        JoiningRoom(modifier)
        return
    }

    Column {
        // End of game has its own title and uses the whole height, so it skips the top bar.
        if (state.phase != GamePhase.GameOver) {
            TopBar(
                state = state,
                onLeave = onLeave,
            )
        }

        when (state.phase) {
            GamePhase.Waiting -> LobbyScreen(
                state = state,
                onStart = onStartGame,
                modifier = modifier,
            )

            GamePhase.GettingReady, GamePhase.Drawing -> if (state.isMyTurnToDraw) {
                DrawingScreen(state, onSendStrokes, onClearCanvas, onUndo, onStartDrawing, modifier)
            } else {
                GuessingScreen(state, onSendMessage, modifier)
            }

            GamePhase.RoundOver -> EndOfRoundScreen(state, onContinueGame, modifier)

            GamePhase.GameOver -> EndOfGameScreen(
                state = state,
                onCloseRoom = onCloseRoom,
                onGoToLobby = onGoToLobby,
                modifier = modifier,
                onStubPhase = onStubPhase,
            )

            // The room closed and this screen is on its way out, so there's nothing to show.
            GamePhase.None -> Unit
        }
    }
}

/** A spinner and "Joining the room…", centered, while the server hasn't answered yet. */
@Composable
private fun JoiningRoom(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Joining the room…",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

/*
 * Pieces for DrawingScreen and GuessingScreen, from the first version of this file.
 * Not used yet: move them into those screens' files when they're built.
 */

/**
 * The Leave button, the title, and on the right either the round and timer or the brand.
 * - round, totalRounds, secondsLeft: when all three are given, the right side shows
 *   "Round 2 of 4" above the time left ("0:42"). If any is null, it shows "Inkorporate.it".
 */
@Composable
private fun TopBar(
    state: GameUiState,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, if (isSystemInDarkTheme()) Color.White else Color.Black),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            // The title, Leave button, and right side line up on the bar's middle, even when
            // the right side (round and timer) is taller than the title.
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeaveButton(onClick = onLeave)
            Spacer(Modifier.width(12.dp))
            // weight(1f): the title takes the space in the middle and cuts off with "…"
            // instead of pushing the right side off the screen.
            val titleModifier = Modifier.weight(1f)
            when (state.phase) {
                GamePhase.Waiting -> TopBarTitle(
                    text = "Lobby",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = null,
                    modifier = titleModifier,
                )

                // The drawer sees the word with a "YOUR WORD" label; guessers see the hint
                // ("_ _ _ _"), spaced out so each blank is easy to count.
                GamePhase.GettingReady, GamePhase.Drawing -> if (state.isMyTurnToDraw) {
                    TopBarTitle(
                        text = state.wordHint.uppercase(),
                        label = "YOUR WORD",
                        // Getting ready: the drawer needs to read the whole word before
                        // starting, so a long one wraps to a second line instead of "…".
                        maxLines = if (state.phase == GamePhase.GettingReady) 2 else 1,
                        modifier = titleModifier,
                    )
                } else if (state.phase == GamePhase.GettingReady) {
                    // Guessers don't get the hint yet: show who is about to draw.
                    TopBarTitle(
                        text = state.players.firstOrNull { it.isDrawing }?.name ?: "The drawer",
                        subtitle = "is getting ready",
                        modifier = titleModifier,
                    )
                } else {
                    TopBarTitle(
                        text = state.wordHint.uppercase(),
                        letterSpacing = 2.sp,
                        modifier = titleModifier,
                    )
                }

                GamePhase.RoundOver -> TopBarTitle(
                    text = state.wordHint.uppercase(),
                    letterSpacing = 2.sp,
                    modifier = titleModifier,
                )

                GamePhase.GameOver, GamePhase.None -> Spacer(titleModifier)
            }

            Spacer(Modifier.width(12.dp))
            if (state.phase == GamePhase.GettingReady || state.phase == GamePhase.Drawing || state.phase == GamePhase.RoundOver) {
                RoundAndTimer(state.round, state.totalRounds, state.secondsLeft)
            } else {
                Text(
                    text = "Inkorporate.it",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF451FCF),
                )
            }
        }
    }
}

/** White reads clearly on the top bar's purple (primaryContainer) in light and dark mode. */
private val TopBarTitleColor = Color.White

/**
 * The title in the middle of the top bar: centered, white, cut off with "…" if it's too
 * long. Every phase's title goes through here so they all match.
 * - label: optional small caption above the title, such as "YOUR WORD".
 * - subtitle: optional second line under the title, such as "is getting ready".
 * - maxLines: 1 by default; 2 lets a long title wrap instead of cutting off.
 * - style, fontWeight, letterSpacing: change these for a title that should look different
 *   (the lobby uses titleLarge at its normal weight). fontWeight = null keeps the style's own.
 */
@Composable
private fun TopBarTitle(
    text: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    subtitle: String? = null,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    fontWeight: FontWeight? = FontWeight.ExtraBold,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    maxLines: Int = 1,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = TopBarTitleColor.copy(alpha = 0.75f),
            )
        }
        Text(
            text = text,
            textAlign = TextAlign.Center,
            style = style,
            fontWeight = fontWeight,
            letterSpacing = letterSpacing,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            color = TopBarTitleColor,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = TopBarTitleColor,
            )
        }
    }
}

/** "Round 2 of 4" above the time left, right-aligned. */
@Composable
private fun RoundAndTimer(round: Int, totalRounds: Int, secondsLeft: Int) {
    Column(horizontalAlignment = Alignment.End) {
        Timer(secondsLeft)
        Text(
            text = "Round $round/$totalRounds",
            modifier = Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * Displays the remaining round time (e.g. "0:45").
 * Turns red when 10 seconds or less remain.
 */
@Composable
private fun Timer(
    secondsLeft: Int,
    modifier: Modifier = Modifier,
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
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isLowTime) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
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

/** 42 -> "0:42", 75 -> "1:15". Never shows a negative time. */
internal fun formatSeconds(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "${safe / 60}:${(safe % 60).toString().padStart(2, '0')}"
}

// --- Previews (dynamicColor = false shows the team's colors, not wallpaper colors) ---

@Composable
private fun GameScreenPreview(state: GameUiState) {
    InkorporateitTheme(dynamicColor = false) {
        Surface {
            GameScreen(
                state = state,
                onStartGame = {},
                onSendMessage = {},
                onSendStrokes = {},
                onClearCanvas = {},
                onUndo = {},
                onStartDrawing = {},
                onContinueGame = {},
                onCloseRoom = {},
                onGoToLobby = {},
                onLeave = {},
                onStubPhase = { _, _ -> },
            )
        }
    }
}

@Preview(showBackground = true, name = "Game, joining")
@Composable
fun GameScreenJoiningPreview() {
    GameScreenPreview(GameUiState(isJoining = true))
}

@Preview(showBackground = true, name = "Game, lobby, light")
@Composable
fun GameScreenLobbyPreview() {
    GameScreenPreview(previewGuesserState.copy(phase = GamePhase.Waiting))
}

@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Game, guessing, dark"
)
@Composable
fun GameScreenGuessingPreview() {
    GameScreenPreview(previewGuesserState)
}

@Preview(showBackground = true, name = "Drawing")
@Composable
fun GameScreenDrawingPreview() {
    GameScreenPreview(
        previewGuesserState.copy(
            phase = GamePhase.Drawing,
            isMyTurnToDraw = true,
            wordHint = "TREE"
        )
    )
}

@Preview(showBackground = true, name = "Game, end of round")
@Composable
fun GameScreenEndOfRoundPreview() {
    GameScreenPreview(previewGuesserState.copy(phase = GamePhase.RoundOver))
}
