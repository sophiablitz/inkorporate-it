package com.example.inkorporate_it.ui.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.ink.strokes.Stroke
import com.example.inkorporate_it.ui.component.DrawingCanvas
import com.example.inkorporate_it.ui.component.DrawingState
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

/**
 * DrawingScreen displays the active drawing interface for the drawer during a game turn.
 *
 * @param state Read-only snapshot of current game state (wordHint, players, chat, isMyTurnToDraw).
 * @param onSendStroke Called with the strokes the user just finished drawing.
 * @param onClearCanvas Called when the drawer taps Clear, so the guessers' canvases clear too.
 * @param onUndo Called when the drawer taps Undo, so the guessers lose that stroke too.
 * @param onStartDrawing Call when the drawer taps Start on the getting-ready overlay
 *   (state.phase == GamePhase.GettingReady). The server then moves everyone to Drawing.
 * @param modifier Optional layout Modifier passed from GameScreen.
 */
@Composable
fun DrawingScreen(
    state: GameUiState,
    onSendStroke: (List<Stroke>) -> Unit,
    onClearCanvas: () -> Unit,
    onUndo: () -> Unit,
    onStartDrawing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Local state holder for drawing canvas tools (color, brush size, finished strokes list).
    // Saveable, so a rotation keeps the color and size. It starts from the strokes the game
    // already has, so after a rotation the drawing is still there and Undo and Clear still work.
    val drawingState = rememberSaveable(saver = DrawingState.saver(state.strokes)) {
        DrawingState(initialStrokes = state.strokes)
    }
    // The canvas shows the game's strokes: the server's canvas plus the drawer's own strokes,
    // undos and clears still on their way (GameSession.strokes). The canvas adds each finished
    // stroke and does Undo and Clear on its own list first, so nothing waits; this then puts
    // the game's list back, so the drawer always sees what everyone else will see.
    // Replace rather than add, like GuessingScreen.
    LaunchedEffect(state.strokes) {
        drawingState.strokes.clear()
        drawingState.strokes.addAll(state.strokes)
    }

    // State flag controlling the 5-second turn intro overlay ("Your word to draw is...")
    var showIntro by rememberSaveable { mutableStateOf(true) }

    // Outer Box container to layer the TurnIntroOverlay on top of the main screen content
    Box(modifier = modifier.fillMaxSize()) {
        // Main vertical column containing player avatars at top and the canvas below
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            // Player avatars and live guess chat bubbles row
            GuessingPlayersCard(
                players = state.players,
                chat = state.chat
            )

            // 12dp spacing between avatar row and drawing surface
            Spacer(modifier = Modifier.height(12.dp))

            // Reusable Jetpack Ink canvas component
            DrawingCanvas(
                state = drawingState,
                onSendStrokes = onSendStroke,
                // Toolbar shows and touch drawing is enabled when it's my turn & intro is done
                isDrawing = state.isMyTurnToDraw, // TODO: show word overlay
                onUndo = onUndo,
                onClear = onClearCanvas,
                modifier = Modifier.weight(1f)
            )
        }

        // 5-second countdown overlay shown at the start of each turn
        /*if (showIntro) {
            TurnIntroOverlay(
                state = state,
                durationSeconds = 5,
                onFinished = { showIntro = false }
            )
        } */
    }
}

/**
 * Preview for Android Studio's design editor.
 */
@Preview(showBackground = true)
@Composable
fun DrawingScreenPreview() {
    InkorporateitTheme {
        DrawingScreen(
            state = previewGuesserState.copy(isMyTurnToDraw = true, wordHint = "TREE"),
            onSendStroke = {},
            onClearCanvas = {},
            onUndo = {},
            onStartDrawing = {},
        )
    }
}
