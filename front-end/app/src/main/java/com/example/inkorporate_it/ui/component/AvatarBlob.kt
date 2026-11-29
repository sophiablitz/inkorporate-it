package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.inkorporate_it.R
import com.example.inkorporate_it.model.Avatar
import com.example.inkorporate_it.ui.theme.InkorporateitTheme
import com.example.inkorporate_it.ui.theme.onSurfaceLight
import com.example.inkorporate_it.ui.theme.surfaceContainerLowestLight

private val GuessedGreen = Color(0xFF2E7D32)
private val CrownGold = Color(0xFFFFD54F)

/*
- A player's ink blob. Shared: Home shows it big, and the Lobby / Guessing screens show it small.
 *
- - size: how big the blob is (width and height)
- - showAsGuessed: draws a green border around the blob when the player guesses the word
- - showHostIcon: draws a gold crown icon at the top-left of the blob for the room host
- - onEdit: if given, an "Edit" button appears at the bottom right.
 */
@Composable
fun AvatarBlob(
    avatar: Avatar,
    modifier: Modifier = Modifier,
    size: Dp = 200.dp,
    showAsGuessed: Boolean = false,
    showHostIcon: Boolean = false,
    onEdit: ((Avatar) -> Unit)? = null,
) {
    val defaultOutline = MaterialTheme.colorScheme.onBackground
    val blobOutline = if (showAsGuessed) GuessedGreen else defaultOutline

    Box(modifier = modifier.size(size)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Player avatar" }
        ) {
            val unit = this.size.width / DESIGN_SIZE
            scale(scale = unit, pivot = Offset.Zero) {
                drawBlob(
                    inkColor = avatar.inkColor,
                    outline = blobOutline,
                    strokeWidth = if (showAsGuessed) 7f else 4f,
                )
                if (showHostIcon) {
                    drawHostCrown(outline = defaultOutline)
                }
            }
        }
        val context = LocalContext.current
        if (onEdit != null) {
            InkButton(
                onClick = {
                    Toast.makeText(
                        context,
                        "Edits not available yet!",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = inkOnYellow(),
                shape = CircleShape,
                shadow = 3.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text("Edit")
            }
        }
    }
}

private const val DESIGN_SIZE = 200f

private val BlobPath: Path = PathParser()
    .parsePathString("M100 20 C150 10 190 50 185 100 C180 150 150 185 100 185 C50 185 15 150 18 100 C20 50 50 28 100 20Z")
    .toPath()

private val MouthPath: Path = PathParser()
    .parsePathString("M78 128 Q100 146 122 128")
    .toPath()

// 3-point gold crown positioned at the top-left of the 200x200 design box
private val CrownPath: Path = PathParser()
    .parsePathString("M16 52 L12 22 L32 36 L44 16 L56 36 L76 22 L72 52 Z")
    .toPath()

private val EyeWhite = surfaceContainerLowestLight
private val FaceInk = onSurfaceLight

private fun DrawScope.drawBlob(
    inkColor: Color,
    outline: Color,
    strokeWidth: Float = 4f,
) {
    // 1. Shadow
    translate(top = 7f) {
        drawPath(BlobPath, color = outline)
    }

    // 2. Blob fill + border (green when guessed, theme outline otherwise)
    drawPath(BlobPath, color = inkColor)
    drawPath(BlobPath, color = outline, style = Stroke(width = strokeWidth))

    // 3. Eyes
    for (eyeCenter in listOf(Offset(72f, 92f), Offset(128f, 92f))) {
        drawCircle(EyeWhite, radius = 16f, center = eyeCenter)
        drawCircle(FaceInk, radius = 16f, center = eyeCenter, style = Stroke(width = 3f))
    }

    // 4. Pupils
    drawCircle(FaceInk, radius = 7f, center = Offset(76f, 95f))
    drawCircle(FaceInk, radius = 7f, center = Offset(132f, 95f))

    // 5. Mouth
    drawPath(MouthPath, color = FaceInk, style = Stroke(width = 4f, cap = StrokeCap.Round))
}

private fun DrawScope.drawHostCrown(outline: Color) {
    drawPath(CrownPath, color = CrownGold)
    drawPath(
        CrownPath,
        color = outline,
        style = Stroke(width = 3.5f, join = StrokeJoin.Round),
    )
}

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

@Preview(showBackground = true, name = "Small (Lobby), no Edit")
@Composable
fun AvatarBlobSmallPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(avatar = Avatar(), size = 48.dp)
    }
}

@Preview(showBackground = true, name = "Small - Guessed & Host")
@Composable
fun AvatarBlobGuessedHostPreview() {
    InkorporateitTheme(dynamicColor = false) {
        AvatarBlob(
            avatar = Avatar(),
            size = 48.dp,
            showAsGuessed = true,
            showHostIcon = true,
        )
    }
}