package app.rigremote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC

val Accent = Color(0xFFFF7A3D)
val Heat = Color(0xFFFF4D2E)
val Ok = Color(0xFF3DDC84)
val Warn = Color(0xFFFFC24D)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color.Black,
    secondary = Color(0xFF8FB8FF),
    background = Color(0xFF0E1116),
    surface = Color(0xFF0E1116),
    surfaceVariant = Color(0xFF1A1F27),
    surfaceContainer = Color(0xFF161A21),
    surfaceContainerHigh = Color(0xFF1C222B),
    onSurface = Color(0xFFECEFF4),
    onSurfaceVariant = Color(0xFFA7B0BF),
    error = Color(0xFFFF5C5C),
)

@Composable
fun RigTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)

@Composable
fun Section(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
            }
            content()
        }
    }
}

/** Formats a °F value in the rig's display unit. */
fun fmtTemp(tempF: Int?, unit: TempUnit): String =
    if (tempF == null) "—" else if (unit == TempUnit.F) "$tempF°F" else "${fToC(tempF)}°C"

fun unitLabel(unit: TempUnit) = if (unit == TempUnit.F) "°F" else "°C"
