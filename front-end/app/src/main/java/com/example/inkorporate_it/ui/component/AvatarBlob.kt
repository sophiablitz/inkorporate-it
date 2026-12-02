package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.inkorporate_it.R
import com.example.inkorporate_it.model.Avatar
import com.example.inkorporate_it.ui.theme.InkorporateitTheme
import com.example.inkorporate_it.ui.theme.guessedGreenDark
import com.example.inkorporate_it.ui.theme.guessedGreenLight
import com.example.inkorporate_it.ui.theme.onSurfaceLight
import com.example.inkorporate_it.ui.theme.surfaceContainerLowestLight

/**
 * A player's ink blob. Shared: Home shows it big, and the Lobby/game screens show it small.
 *
 * The blob is drawn on a Canvas from the design's 200 x 200 drawing. Every number
 * below is in those design units; scale() stretches them to the real size, so the
 * blob looks the same at 220dp on Home and at 48dp in the Lobby.
 * The face is the same for everyone; only avatar.inkColor changes.
 * Hats and eye styles (hatId, eyesId) are still placeholders and aren't drawn.
 *
 * - size: how big the blob is (width and height)
 * - showCrown: draws a crown above the blob (used for 1st place on Drawing/Guessing screens)
 * - showAsGuessed: turns the blob's border green once the player has guessed (Drawing/Guessing screens)
 * - showDrawingIcon: shows a solid pencil filled with Material 3 secondary color and a
 *   theme-adaptive outline on top of the blob when the player is drawing (Drawing/Guessing screens)
 * - onEdit: if given, an "Edit" button appears at the bottom right.
 *   Leave it out (null) where editing isn't allowed, like the Lobby.
 */
@Composable
fun AvatarBlob(
    avatar: Avatar,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    showCrown: Boolean = false,
    showAsGuessed: Boolean = false,
    showDrawingIcon: Boolean = false,
    onEdit: ((Avatar) -> Unit)? = null
) {
    // Read theme colors here: the Canvas drawing code below can't call MaterialTheme.
    val outline = MaterialTheme.colorScheme.onBackground
    val crownColor = MaterialTheme.colorScheme.secondaryContainer
    val pencilColor = MaterialTheme.colorScheme.primary
    val guessedColor = if (isSystemInDarkTheme()) guessedGreenDark else guessedGreenLight

    // Box stacks its children on top of each other: the blob, then any Edit button.
    Box(modifier = modifier.size(size)) {
        // semantics: a Canvas is silent to screen readers, so give it a label to read out.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = buildString {
                        append("Player avatar")
                        if (showCrown) append(", in first place")
                        if (showDrawingIcon) append(", drawing")
                        if (showAsGuessed) append(", guessed the word")
                    }
                }
        ) {
            // How many pixels one design unit is. this.size is the Canvas size in pixels.
            val unit = this.size.width / DESIGN_SIZE
            // Draw in design units from the top-left corner (pivot = Offset.Zero).
            scale(scale = unit, pivot = Offset.Zero) {
                drawBlob(
                    inkColor = avatar.inkColor,
                    outline = outline,
                    guessedColor = guessedColor,
                    showAsGuessed = showAsGuessed,
                )
                if (showCrown) {
                    drawCrown(fill = crownColor, outline = outline)
                }
                if (showDrawingIcon) {
                    drawPencil(fill = pencilColor, outline = outline)
                }
            }
        }
        // Only show the Edit button when someone passed an onEdit function.
        if (onEdit != null) {
            val context = LocalContext.current
            val isPreview = LocalInspectionMode.current
            // A small pill in the theme's secondaryContainer color (yellow in our theme).
            InkButton(
                onClick = {
                    if (!isPreview) {
                        Toast.makeText(
                            context,
                            "Edits not available yet!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = inkOnYellow(), // near-black on yellow, in light and dark mode
                shape = CircleShape,
                shadow = 3.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = null, // the "Edit" text already says what it does
                    modifier = Modifier.size(18.dp)
                )
                Text("Edit")
            }
        }
    }
}

// The design is drawn in a 200 x 200 box.
private const val DESIGN_SIZE = 200f

// The blob's outline built directly with native Path commands so both runtime and
// Android Studio previews render cleanly without PathParser SVG parsing issues.
private val BlobPath: Path = Path().apply {
    moveTo(100f, 20f)
    cubicTo(150f, 10f, 190f, 50f, 185f, 100f)
    cubicTo(180f, 150f, 150f, 185f, 100f, 185f)
    cubicTo(50f, 185f, 15f, 150f, 18f, 100f)
    cubicTo(20f, 50f, 50f, 28f, 100f, 20f)
    close()
}

// The smile. quadraticTo = a curve with one bend point (100, 146).
private val MouthPath: Path = Path().apply {
    moveTo(78f, 128f)
    quadraticTo(100f, 146f, 122f, 128f)
}

private val CrownPath: Path = Path().apply {
    moveTo(16f, 52f)
    lineTo(12f, 22f)
    lineTo(32f, 36f)
    lineTo(44f, 16f)
    lineTo(56f, 36f)
    lineTo(76f, 22f)
    lineTo(72f, 52f)
    close()
}

// Solid thick pencil silhouette (body + tip) drawn in design units, centered at (0, 0).
private val SolidPencilPath: Path = Path().apply {
    moveTo(-11f, -38f)
    lineTo(11f, -38f)
    lineTo(11f, 16f)
    lineTo(0f, 36f)
    lineTo(-11f, 16f)
    close()
}

// The face uses the LIGHT theme's white and ink on purpose: eyes stay white with
// dark pupils in dark mode too, like a drawing. (The theme's onBackground turns
// light in dark mode, which would make light pupils on white eyes.)
private val EyeWhite = surfaceContainerLowestLight
private val FaceInk = onSurfaceLight

/**
 * Draws a solid pencil filled with Material 3 secondary color and stroked with
 * black (light mode) / white (dark mode) on top of the bottom-right of the blob.
 */
private fun DrawScope.drawPencil(fill: Color, outline: Color) {
    translate(left = 166f, top = 162f) {
        rotate(degrees = 42f, pivot = Offset.Zero) {
            drawPath(SolidPencilPath, color = fill)
            drawPath(
                SolidPencilPath,
                color = outline,
                style = Stroke(width = 4f, join = StrokeJoin.Round),
            )
        }
    }
}

/**
 * Draws the blob in design units (0 to 200). Called inside scale(), so
 * all positions and line widths grow and shrink with the blob's size.
 */
private fun DrawScope.drawBlob(
    inkColor: Color,
    outline: Color,
    guessedColor: Color,
    showAsGuessed: Boolean = false,
) {
    // 1. Shadow: the same shape, 7 units lower, filled with the outline color.
    translate(top = 7f) {
        drawPath(BlobPath, color = outline)
    }

    // 2. The blob: filled with the player's ink color, then its border on top
    //    (green when the player has guessed, standard outline otherwise).
    drawPath(BlobPath, color = inkColor)
    drawPath(
        path = BlobPath,
        color = if (showAsGuessed) guessedColor else outline,
        style = Stroke(width = if (showAsGuessed) 8f else 4f),
    )

    // 3. Eyes: white circles (radius 16) with a 3-unit outline.
    for (eyeCenter in listOf(Offset(72f, 92f), Offset(128f, 92f))) {
        drawCircle(EyeWhite, radius = 16f, center = eyeCenter)
        drawCircle(FaceInk, radius = 16f, center = eyeCenter, style = Stroke(width = 3f))
    }

    // 4. Pupils: dark circles (radius 7), a little right of and below each eye's center.
    drawCircle(FaceInk, radius = 7f, center = Offset(76f, 95f))
    drawCircle(FaceInk, radius = 7f, center = Offset(132f, 95f))

    // 5. Mouth: a 4-unit line with round ends, not filled in.
    drawPath(MouthPath, color = FaceInk, style = Stroke(width = 4f, cap = StrokeCap.Round))
}

private fun DrawScope.drawCrown(fill: Color, outline: Color) {
    // 1.5x bigger, growing out from the crown's center (44, 34 in design units),
    // shifted slightly up-left so it sits cleanly above the left eye.
    translate(left = -4f, top = -6f) {
        scale(scale = 1.5f, pivot = Offset(44f, 34f)) {
            drawPath(CrownPath, color = fill)
            drawPath(
                CrownPath,
                color = outline,
                style = Stroke(width = 3.5f, join = StrokeJoin.Round),
            )
        }
    }
}

// dynamicColor = false so the preview shows the team's colors, not wallpaper colors.
@Preview(showBackground = true, name = "Light, with Edit")
@Composable
fun AvatarBlobPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), onEdit = {})
    }
}

@Preview(
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    name = "Dark, with Edit"
)
@Composable
fun AvatarBlobDarkPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), onEdit = {})
    }
}

// Lobby size: the blob still looks right when it's small.
@Preview(showBackground = true, name = "Small (Lobby), no Edit")
@Composable
fun AvatarBlobSmallPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), size = 48.dp)
    }
}

@Preview(showBackground = true, name = "Small - 1st Place Crown")
@Composable
fun AvatarBlobCrownPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), size = 48.dp, showCrown = true)
    }
}

@Preview(showBackground = true, name = "Small - Guessed")
@Composable
fun AvatarBlobGuessedPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), size = 48.dp, showAsGuessed = true)
    }
}

@Preview(showBackground = true, name = "Small - Drawing")
@Composable
fun AvatarBlobDrawingPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), size = 48.dp, showDrawingIcon = true)
    }
}
