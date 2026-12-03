package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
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

/*
- A player's ink blob. Shared: Home shows it big, and the Lobby/game screens show it small.
 *
- The blob is drawn on a Canvas from the design's 200 x 200 drawing. Every number
- below is in those design units; scale() stretches them to the real size, so the
- blob looks the same at 220dp on Home and at 48dp in the Lobby.
- The face is the same for everyone; only avatar.inkColor changes.
- Hats and eye styles (hatId, eyesId) are still placeholders and aren't drawn.
 *
- - size: how big the blob is (width and height)
- - onEdit: if given, an "Edit" button appears at the bottom right.
-   Leave it out (null) where editing isn't allowed, like the Lobby.
- - showCrown: true for the 1st-place leader during the game; draws a yellow crown.
- - showAsGuessed: true when this player guessed the word; highlights their outline in green.
- - showDrawingIcon: true when this player is currently drawing; shows a pencil at bottom-right.
 */
@Composable
fun AvatarBlob(
    avatar: Avatar,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    onEdit: ((Avatar) -> Unit)? = null,
    showCrown: Boolean = false,
    showAsGuessed: Boolean = false,
    showDrawingIcon: Boolean = false,
) {
    // Read theme colors here: the Canvas drawing code below can't call MaterialTheme.
    val outline = MaterialTheme.colorScheme.onBackground
    val crownFill = MaterialTheme.colorScheme.secondaryContainer
    val pencilFill = MaterialTheme.colorScheme.primary
    val guessedOutline = if (isSystemInDarkTheme()) guessedGreenDark else guessedGreenLight
    val blobOutline = if (showAsGuessed) guessedOutline else outline
    val blobOutlineWidth = if (showAsGuessed) 10f else 4f

    val description = buildString {
        append("Player avatar")
        if (showCrown) append(", 1st place")
        if (showDrawingIcon) append(", drawing")
        if (showAsGuessed) append(", guessed")
    }

    // Box stacks its children on top of each other: the blob, then the Edit button.
    Box(modifier = modifier.size(size)) {
        // semantics: a Canvas is silent to screen readers, so give it a label to read out.
        Canvas(modifier = Modifier.fillMaxSize().semantics { contentDescription = description }) {
            // How many pixels one design unit is. this.size is the Canvas size in pixels.
            val unit = this.size.width / DESIGN_SIZE
            // Draw in design units from the top-left corner (pivot = Offset.Zero).
            scale(scale = unit, pivot = Offset.Zero) {
                drawBlob(inkColor = avatar.inkColor, outlineColor = blobOutline, outlineWidth = blobOutlineWidth)
                if (showCrown) {
                    drawCrown(fill = crownFill, outline = outline)
                }
                if (showDrawingIcon) {
                    drawDrawingPencil(fill = pencilFill, outline = outline)
                }
            }
        }
        val context = LocalContext.current
        val isPreview = LocalInspectionMode.current
        // Only show the Edit button when someone passed an onEdit function.
        if (onEdit != null) {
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

// The blob's outline as SVG path text, parsed once into a Path that Canvas can draw.
// M = move to, C = curve to, Z = close the shape.
private val BlobPath: Path = PathParser()
    .parsePathString("M100 20 C150 10 190 50 185 100 C180 150 150 185 100 185 C50 185 15 150 18 100 C20 50 50 28 100 20Z")
    .toPath()

// The smile. Q = a curve with one bend point (100, 146).
private val MouthPath: Path = PathParser()
    .parsePathString("M78 128 Q100 146 122 128")
    .toPath()

// Small three-point crown perched on the top-left of the blob's head.
private val CrownPath: Path = Path().apply {
    moveTo(22f, 44f)
    lineTo(18f, 20f)
    lineTo(34f, 32f)
    lineTo(44f, 16f)
    lineTo(54f, 32f)
    lineTo(70f, 20f)
    lineTo(66f, 44f)
    close()
}

// Solid tilted pencil drawn on top of the blob at the bottom-right when drawing.
private val SolidPencilPath: Path = Path().apply {
    moveTo(132f, 188f)
    lineTo(136f, 168f)
    lineTo(176f, 128f)
    lineTo(192f, 144f)
    lineTo(152f, 184f)
    close()
}

// The face uses the LIGHT theme's white and ink on purpose: eyes stay white with
// dark pupils in dark mode too, like a drawing. (The theme's onBackground turns
// light in dark mode, which would make light pupils on white eyes.)
private val EyeWhite = surfaceContainerLowestLight
private val FaceInk = onSurfaceLight

/*
- Draws the blob in design units (0 to 200). Called inside scale(), so
- all positions and line widths grow and shrink with the blob's size.
 */
private fun DrawScope.drawBlob(inkColor: Color, outlineColor: Color, outlineWidth: Float) {
    // 1. Shadow: the same shape, 7 units lower, filled with the outline color.
    translate(top = 7f) {
        drawPath(BlobPath, color = outlineColor, style = Stroke(width = outlineWidth))
    }

    // 2. The blob: filled with the player's ink color, then a 4-unit outline on top.
    drawPath(BlobPath, color = inkColor)
    drawPath(BlobPath, color = outlineColor, style = Stroke(width = outlineWidth))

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

/*
- Draws the 1st-place crown scaled 1.5x around its center and nudged up-left
- so it reads clearly above the head even at 44dp–48dp.
 */
private fun DrawScope.drawCrown(fill: Color, outline: Color) {
    translate(left = -4f, top = -4f) {
        scale(scale = 1.5f, pivot = Offset(44f, 34f)) {
            drawPath(CrownPath, color = fill)
            drawPath(
                CrownPath,
                color = outline,
                style = Stroke(width = 3f, join = StrokeJoin.Round)
            )
        }
    }
}

/*
- Draws a solid pencil indicator on top of the blob at the bottom-right.
 */
private fun DrawScope.drawDrawingPencil(fill: Color, outline: Color) {
    drawPath(SolidPencilPath, color = fill)
    drawPath(
        SolidPencilPath,
        color = outline,
        style = Stroke(width = 4f, join = StrokeJoin.Round)
    )
    // Line separating the wood tip from the pencil body, plus the eraser band.
    drawLine(outline, start = Offset(136f, 168f), end = Offset(152f, 184f), strokeWidth = 3.5f)
    drawLine(outline, start = Offset(168f, 136f), end = Offset(184f, 152f), strokeWidth = 3.5f)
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

// Game states: 1st-place crown, drawing pencil, and guessed green outline.
@Preview(showBackground = true, name = "Game States (Crown, Drawing, Guessed)")
@Composable
fun AvatarBlobStatesPreview() {
    InkorporateitTheme(dynamicColor = false) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AvatarBlob(avatar = Avatar(), size = 48.dp, showCrown = true)
            AvatarBlob(avatar = Avatar(), size = 48.dp, showDrawingIcon = true)
            AvatarBlob(avatar = Avatar(), size = 48.dp, showAsGuessed = true)
        }
    }
}