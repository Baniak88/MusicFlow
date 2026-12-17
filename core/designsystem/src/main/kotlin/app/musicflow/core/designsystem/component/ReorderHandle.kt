package app.musicflow.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.musicflow.core.designsystem.R

/** The same handle supports dragging, a single tap and keyboard activation. */
@Composable
fun ReorderHandle(
    index: Int,
    size: Int,
    label: String,
    modifier: Modifier = Modifier,
    onMove: (Int) -> Unit,
) {
    if (size <= 1 || index !in 0 until size) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = modifier) {
            Icon(Icons.Rounded.DragHandle, label)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            listOf(
                index - 1 to R.string.mf_move_up,
                index + 1 to R.string.mf_move_down,
                0 to R.string.mf_move_first,
                size - 1 to R.string.mf_move_last,
            ).distinctBy { it.first }.forEach { (destination, text) ->
                if (destination in 0 until size && destination != index) {
                    DropdownMenuItem(
                        text = { Text(stringResource(text)) },
                        onClick = { expanded = false; onMove(destination) },
                    )
                }
            }
        }
    }
}
