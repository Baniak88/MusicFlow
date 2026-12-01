package app.musicflow.core.designsystem.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * The app's switch. Off is clearly a switch too: a light knob and a visible outline on a dark
 * track (the default off colours almost vanish on the near-black background). On uses the accent.
 */
@Composable
fun MfSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val dark = c.background.luminance() < 0.5f
    Switch(
        checked, onCheckedChange, modifier, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onPrimary,
            checkedTrackColor = c.primary,
            checkedBorderColor = c.primary,
            uncheckedThumbColor = if (dark) Color(0xFFC4C7CE) else Color(0xFF6B7079),
            uncheckedTrackColor = if (dark) Color(0xFF26282D) else Color(0xFFE6E7EC),
            uncheckedBorderColor = if (dark) Color(0xFF8B9099) else Color(0xFF6B7079),
        ),
    )
}
