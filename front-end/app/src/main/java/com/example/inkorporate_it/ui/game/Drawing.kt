package com.example.inkorporate_it.ui.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.example.inkorporate_it.ui.game.previewChat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.inkorporate_it.ui.component.DrawerGettingWordOverlay
import com.example.inkorporate_it.ui.component.DrawingCanvas
import com.example.inkorporate_it.ui.component.DrawingState
import com.example.inkorporate_it.ui.component.PlayerAvatarRow
import com.example.inkorporate_it.ui.component.TurnIntroOverlay
import com.example.inkorporate_it.ui.component.WordRevealOverlay
import com.example.inkorporate_it.ui.component.fakeAvatarPlayers
import com.example.inkorporate_it.ui.component.randomFakeGuesserIds

@Composable
fun DrawingScreen(
    state: GameUiState,
    onSendStroke: (Stroke) -> Unit,
    onClearCanvas: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
    /* STUB: placeholder -- remove once connected */
    onStubPhase: (phase: GamePhase, isMyTurnToDraw: Boolean) -> Unit
) {
    val drawingState = remember { DrawingState() }
    var showIntro by rememberSaveable { mutableStateOf(true) }
    var draw by rememberSaveable { mutableStateOf(true) }

    Box(modifier = modifier.fillMaxSize()) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            // Using GuessingPlayersCard instead of PlayerAvatarRow
            GuessingPlayersCard(
                players = if (state.players.size < 4) previewPlayers else state.players,                chat = state.chat.ifEmpty { previewChat }
            )

            Spacer(modifier = Modifier.height(12.dp))

            DrawingCanvas(
                state = drawingState,
                isDrawing = draw && !showIntro,
                modifier = Modifier.weight(1f)
            )
        }

        // Overlay at start of turn
        if (showIntro) {
            if (draw) {
                WordRevealOverlay(
                    word = state.wordHint.ifEmpty { "Tree" },
                    onFinished = { showIntro = false }
                )
            } else {
                DrawerGettingWordOverlay(
                    drawerName = state.players.firstOrNull { it.isDrawing }?.name,
                    onFinished = { showIntro = false }
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun DrawingScreenPreview() {
    // uncomment the line below when stub has been removed
//    InkorporateitTheme { DrawingScreen (previewGuesserState, onSendStroke = {}, onClearCanvas = {} ) }
}