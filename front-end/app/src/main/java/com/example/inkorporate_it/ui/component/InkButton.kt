package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.inkorporate_it.ui.theme.InkorporateitTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The app's "ink" look: thick dark outline + a hard shadow (no blur) under it.
 * Shared, so the Lobby and other screens can use the same buttons.
 */

// Thickness of the dark outline on buttons and fields.
val InkOutlineWidth = 2.5.dp

/*
 * Text color for the yellow (secondaryContainer) buttons: near-black in light AND dark mode.
 * Our yellow is the same in both modes, so its text should be too. The theme's
 * onSecondaryContainer is brown, and onBackground turns light in dark mode, so
 * this picks whichever of background / onBackground is darker.
 * (Better long-term: set onSecondaryContainer in Theme.kt; ask Ismael.)
 */
@Composable
fun inkOnYellow(): Color {
    val colors = MaterialTheme.colorScheme
    // luminance(): 0 = black, 1 = white
    return if (colors.background.luminance() < colors.onBackground.luminance()) {
        colors.background
    } else {
        colors.onBackground
    }
}

/*
 * Hard shadow: paints a copy of the shape, moved down by `offset`, behind
 * whatever this modifier is on.
 *
 * It also seals the outer edge. The thing on top draws its fill and its outline
 * with soft (anti-aliased) edges, so a hairline of the FILL color shows through
 * the edge pixels, which is easy to see over the dark shadow. A thin line in the
 * shadow color, drawn on the edge AFTER the content, covers it.
 * That line reaches 1 pixel outside the shape, so the shadow gets the same line,
 * otherwise the outline would stick out past the shadow's sides.
 * Assumes the content's outline is the same color as the shadow (true for all ink pieces).
 */
fun Modifier.hardShadow(shape: Shape, color: Color, offset: Dp): Modifier =
    this.drawWithContent {
        val outline = shape.createOutline(size, layoutDirection, this) // shape at this size
        // 2-pixel line centered on the edge: 1 pixel inside, 1 pixel outside.
        // The soft edge is about 1 pixel wide on any screen, so 2 pixels always covers it.
        val edgeLine = Stroke(width = 2f)

        // 1. Shadow, shifted down: filled shape plus the edge line, so it's exactly
        //    as wide as the outline drawn in step 3.
        translate(top = offset.toPx()) {
            drawOutline(outline, color)
            drawOutline(outline, color, style = edgeLine)
        }
        drawContent()                                   // 2. the button / frame itself
        drawOutline(outline, color, style = edgeLine)   // 3. seal the outer edge
    }

// Press animation timing: the slide takes 80 ms, and each half of a tap's bounce
// waits 90 ms, so a tap runs its action about 0.18 s after the finger lifts.
private const val PressAnimationMillis = 80
private const val PressHoldMillis = 90L

/*
 * A button in the ink style.
 * - containerColor / contentColor: fill and text color when enabled
 * - enabled = false: grey fill, light outline, and sitting pressed in (moved down onto
 *   where its shadow would be). When it becomes enabled it slides up and the shadow appears.
 * - shadow: how far down the hard shadow sits (0.dp = none)
 * - outlineWidth: how thick the dark outline is (InkOutlineWidth unless the caller asks)
 * - onClick runs about 0.18 s after the tap, once the press bounce has played
 *   (instantly if shadow = 0.dp). Extra taps during the bounce are ignored.
 * - clickRightAway = true: onClick runs at the tap instead, and the bounce only plays as
 *   animation. For buttons whose action must use what's on screen at the tap (Send).
 */
@Composable
fun InkButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    shape: Shape = RoundedCornerShape(18.dp),
    shadow: Dp = 5.dp,
    outlineWidth: Dp = InkOutlineWidth,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    clickRightAway: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    // Pick enabled or disabled colors from the theme.
    val fill = if (enabled) containerColor else colors.surfaceContainerHigh
    val text = if (enabled) contentColor else colors.outline
    val border = if (enabled) colors.onBackground else colors.outlineVariant
    val hasShadow = enabled && shadow > 0.dp

    // Press animation: while a finger is down, the button slides down onto its shadow.
    // interactionSource tells us about touches; collectIsPressedAsState() turns that
    // into a true/false that updates the screen when it changes.
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // A quick tap is too short to see (and the next screen opens right away), so every
    // tap also plays a full bounce: down, wait, up, and only THEN runs onClick.
    val scope = rememberCoroutineScope()                       // runs code with waits in it

    // onClick runs after a wait. If the screen redraws during that wait with a new
    // onClick, we want the NEW one, not the one from when the tap started.
    // rememberUpdatedState always holds the latest onClick passed in.
    val currentOnClick by rememberUpdatedState(onClick)
    var bouncing by remember { mutableStateOf(false) }         // true = hold the button down
    var clickPending by remember { mutableStateOf(false) }     // true = ignore extra taps

    // How far the button has moved down: 0 normally, the full shadow when pressed.
    // A disabled button stays down ("pressed in"), so it looks not ready yet; when it
    // becomes enabled it slides up. animateDpAsState slides instead of jumping.
    val sunk = (!enabled || isPressed || bouncing) && shadow > 0.dp
    val pressOffset by animateDpAsState(
        targetValue = if (sunk) shadow else 0.dp,
        animationSpec = tween(durationMillis = PressAnimationMillis),
        label = "press"
    )

    // Material's clickable Surface makes itself at least 48dp. A smaller button
    // (a 46dp button, for example) then gets squeezed back and drawn about 1 pixel off
    // from its shadow, so the outline and shadow don't line up. Turning that off
    // here keeps the button exactly the size the caller asked for. Taps just
    // outside a small button still count: Compose widens the touch area by itself.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            onClick = {
                if (!hasShadow) {
                    currentOnClick() // nothing to animate, so no wait
                } else if (!clickPending) {
                    clickPending = true
                    if (clickRightAway) currentOnClick() // run now; the bounce below is just the look
                    scope.launch {
                        bouncing = true
                        delay(PressHoldMillis)   // button goes (or stays) down
                        bouncing = false
                        delay(PressHoldMillis)   // button pops back up
                        clickPending = false
                        // Usual case: now open the next screen, etc. (the latest onClick)
                        if (!clickRightAway) currentOnClick()
                    }
                }
            },
            enabled = enabled,
            shape = shape,
            color = fill,
            contentColor = text,
            border = BorderStroke(outlineWidth, border),
            interactionSource = interactionSource, // so we hear about presses
            // The shadow goes on the outside, so it's added before Surface draws.
            // The button moves down by pressOffset and the shadow shrinks by the same
            // amount, so the shadow stays put and the button "sinks" into it.
            modifier = when {
                hasShadow -> modifier
                    // Lambda form: the animation only re-places the button each frame,
                    // instead of rebuilding it (lint's advice). roundToPx(): dp → whole pixels.
                    .offset { IntOffset(x = 0, y = pressOffset.roundToPx()) }
                    .hardShadow(shape, colors.onBackground, shadow - pressOffset)
                // Disabled: moved down (pressed in) but no shadow. hardShadow would also
                // draw a dark edge line over the light disabled outline.
                shadow > 0.dp -> modifier
                    .offset { IntOffset(x = 0, y = pressOffset.roundToPx()) }
                else -> modifier
            }
        ) {
            // Button text uses the theme's titleMedium (Sniglet) unless the caller sets a style.
            ProvideTextStyle(MaterialTheme.typography.titleMedium) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp) // big enough to tap
                        .padding(contentPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content
                )
            }
        }
    }
}

// --- Previews: default (white), yellow, disabled ---

@Preview(showBackground = true, name = "InkButton, light")
@Composable
fun InkButtonPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InkButton(onClick = {}) { Text("Free Draw") }
            InkButton(
                onClick = {},
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = inkOnYellow()
            ) { Text("Join game") }
            InkButton(onClick = {}, enabled = false) { Text("Join game") }
        }
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "InkButton, dark")
@Composable
fun InkButtonDarkPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Surface {
            InkButton(onClick = {}, modifier = Modifier.padding(16.dp)) { Text("Free Draw") }
        }
    }
}
