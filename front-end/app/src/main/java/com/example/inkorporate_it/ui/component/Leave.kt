package com.example.inkorporate_it.ui.component

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.inkorporate_it.R
import com.example.inkorporate_it.ui.theme.InkorporateitTheme

// Ink-style Leave button for the game's top bar: a back arrow in a white square
// with a dark outline and a hard shadow.
@Composable
fun LeaveButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    InkButton(
        onClick = onClick,
        modifier = modifier.size(48.dp), // square: same width and height
        shape = RoundedCornerShape(12.dp),
        shadow = 4.dp,
        contentPadding = PaddingValues(0.dp), // no padding, so the arrow stays centered
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = "Leave the game", // read out by screen readers
            modifier = Modifier.size(24.dp),
        )
    }
}

@Preview(showBackground = true, name = "Leave button, light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Leave button, dark")
@Composable
fun LeaveButtonPreview() {
    InkorporateitTheme(dynamicColor = false) {
        LeaveButton(onClick = {}, modifier = Modifier.padding(12.dp))
    }
}

/**
 * Asks "Leave the game?" before the player leaves.
 * - onConfirm: the player tapped Leave. Leave the game.
 * - onDismiss: the player tapped Stay, tapped outside the dialog, or used Back. Close the dialog.
 */
@Composable
fun LeaveGameDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = { Text("Leave the game?") },
        text = { Text("You'll leave this room. To come back, join again with the game code.") },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                // Red text: leaving is the action that can't be undone.
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text("Leave")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Stay")
            }
        },
    )
}

@Preview(showBackground = true, name = "Leave dialog, light")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Leave dialog, dark")
@Composable
fun LeaveGameDialogPreview() {
    InkorporateitTheme(dynamicColor = false) {
        LeaveGameDialog(onConfirm = {}, onDismiss = {})
    }
}
