package com.example.inkorporate_it.ui.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.inkorporate_it.ui.component.DrawingCanvas
import com.example.inkorporate_it.ui.component.DrawingState
import com.example.inkorporate_it.ui.component.GuessChatBubble
import com.example.inkorporate_it.ui.component.InkButton
import com.example.inkorporate_it.ui.component.InkOutlineWidth
import com.example.inkorporate_it.ui.component.InkTextField
import com.example.inkorporate_it.ui.component.PlayerEntry
import com.example.inkorporate_it.ui.component.inkOnYellow
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

// The guess field's height (Material's standard text field height) and Send's shadow.
private val GUESS_FIELD_HEIGHT = 56.dp
private val SEND_SHADOW = 4.dp

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun GuessingScreen(
    state: GameUiState,
    onSendMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Holds the strokes the canvas draws. Guessers can't draw, so it only shows the server's.
    val drawingState = remember { DrawingState() }
    // state.strokes is the whole drawing so far, so replace the list rather than add to it.
    // Adding would copy every stroke again each time the screen redraws (every timer tick).
    LaunchedEffect(state.strokes) {
        drawingState.strokes.clear()
        drawingState.strokes.addAll(state.strokes)
    }

    // Scoped strictly to GuessingScreen: applies ADJUST_NOTHING on entry
    // and restores the original softInputMode in onDispose when leaving this screen.
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val originalMode = window?.attributes?.softInputMode
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        onDispose {
            if (originalMode != null) {
                window.setSoftInputMode(originalMode)
            }
        }
    }

    var draftGuess by rememberSaveable { mutableStateOf("") }

    val submitGuess = {
        val trimmed = draftGuess.trim()
        if (trimmed.isNotEmpty()) {
            onSendMessage(trimmed)
            draftGuess = ""
        }
    }

    // Height of the guess bar, measured once it's drawn (0 until then). The canvas
    // stops this far above the bottom, so the bar never covers it while the keyboard is closed.
    var guessBarHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // The strip's color, and the height of the navigation bar (the swipe area at the bottom).
    val stripColor = MaterialTheme.colorScheme.surfaceContainerHigh // a light grey-lavender layer
    val navBarHeightPx = WindowInsets.navigationBars.getBottom(density)

    Box(modifier = modifier.fillMaxSize()) {
        // Main content stays fixed at the top and is not pushed around by the keyboard
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Players list positioned below the info bar with a theme-adaptive border
            GuessingPlayersCard(players = state.players, chat = state.chat)

            DrawingCanvas(
                state = drawingState,
                onSendStrokes = {},
                // Toolbar shows and touch drawing is enabled when it's my turn & intro is done
                isDrawing = state.isMyTurnToDraw, // TODO: show word overlay
                modifier = Modifier.weight(1f)
            )

            // Empty space the size of the guess bar (toDp(): pixels → dp).
            Spacer(Modifier.height(with(density) { guessBarHeightPx.toDp() }))
        }

        // Guess bar: a full-width strip docked to the bottom of the screen. When the
        // keyboard opens it rides on top of the keyboard (and covers the canvas's bottom).
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                // Lift the bar by the keyboard's height. exclude(navigationBars): MainActivity's
                // Scaffold already keeps us above the navigation bar, so don't count it twice.
                .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
                // After the padding, so this measures the bar only (not the keyboard space).
                .onSizeChanged { guessBarHeightPx = it.height }
                // Paint the strip's color, and keep going below it over the swipe area, so the
                // strip reaches the bottom of the screen. (MainActivity's Scaffold keeps every
                // screen above that area, so we draw past our own bottom edge to fill it.)
                // With the keyboard open, the extra part is hidden under the keyboard.
                .drawBehind {
                    drawRect(color = stripColor, size = Size(size.width, size.height + navBarHeightPx))
                },
        ) {
            // Ink line along the top edge, so the bar reads as one piece with the keyboard.
            HorizontalDivider(thickness = InkOutlineWidth, color = MaterialTheme.colorScheme.onBackground)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                // Top: the field and Send start at the same line (see Send below for how
                // their bottoms line up).
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Ink-style field (thick dark outline, same as Home's fields).
                // Left-aligned, like a chat box. InkTextField is always one line.
                InkTextField(
                    value = draftGuess,
                    onValueChange = { draftGuess = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "Type your guess...",
                    textAlign = TextAlign.Start,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Send,
                    ),
                    keyboardActions = KeyboardActions(onSend = { submitGuess() }),
                )
                // Ink-style Send button, yellow like Home's Join. Grey (InkButton's disabled
                // look) until something is typed.
                // Height = field height (56dp, Material's text field height) minus the shadow:
                // - yellow: button + shadow together are exactly as tall as the field.
                // - grey: InkButton sinks it by the shadow's height (no shadow drawn), so it's
                //   a bit shorter than the field, with the bottoms lined up.
                InkButton(
                    onClick = submitGuess,
                    enabled = draftGuess.isNotBlank(),
                    modifier = Modifier.heightIn(min = GUESS_FIELD_HEIGHT - SEND_SHADOW),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = inkOnYellow(), // near-black text on yellow
                    shadow = SEND_SHADOW,
                    // Send the guess at the tap, not after the bounce: otherwise letters typed
                    // during the bounce go out too, and a last-second tap could arrive too late.
                    // Same timing as the keyboard's Send key.
                    clickRightAway = true,
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@Composable
fun GuessingPlayersCard(
    players: List<GamePlayer>,
    chat: List<ChatMessage>,
    modifier: Modifier = Modifier,
) {
    // Latest chat line per sender, so each player shows their most recent guess. Keyed by
    // the sender's id, not their name, so two players with the same name each get their own
    // bubble (#259). Lines from the game itself have no sender and get no bubble.
    val latestBySender = chat.filter { it.senderId != null }.associate { it.senderId to it.text }
    val isDark = isSystemInDarkTheme()
    val borderColor = if (isDark) Color.White else Color.Black
    val contentColor = if (isDark) Color.White else Color.Black

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.5.dp, borderColor),
    ) {
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                onBackground = contentColor,
                onSurface = contentColor,
            )
        ) {
            LazyRow(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(players) { player ->
                    Column(
                        modifier = Modifier.width(72.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val message = latestBySender[player.id]
                        if (message != null && !player.hasGuessed) {
                            GuessChatBubble(text = message)
                        } else {
                            // Keep avatars aligned when there's no visible bubble
                            // (no guess yet, or a correct guess we don't reveal here).
                            Spacer(modifier = Modifier.height(34.dp))
                        }
                        // TODO: Update AvatarBlob
                        // TODO: add parameter for showAsGuessed = green BORDER of blob
                        // TODO: add parameter for showHostIcon that displays an icon as host.
                        PlayerEntry(player)
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Guessing - Light")
@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Guessing - Dark"
)
@Composable
fun GuessingScreenPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            GuessingScreen(
                state = previewGuesserState.copy(secondsLeft = 80, totalRounds = 3),
                onSendMessage = {},
            )
        }
    }
}
