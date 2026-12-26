package app.rigremote.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where a running heat cycle is: still heating up, or holding at temperature. */
enum class SessionPhase { HEATING_UP, HOLDING }

fun sessionPhase(live: Int?, target: Int?): SessionPhase =
    if (live != null && target != null && target > 0 && live >= target - 3) SessionPhase.HOLDING else SessionPhase.HEATING_UP

/**
 * A large countdown ring for the hold. While the coil is heating up the ring sweeps (the rig
 * doesn't count down yet); once at temperature it empties as the seconds run out, turning
 * from ember to red over the last five.
 */
@Composable
fun SessionTimerRing(remaining: Int, phase: SessionPhase, modifier: Modifier = Modifier) {
    // The longest value seen in this session is its full length (hold + any extends).
    var total by remember { mutableIntStateOf(remaining.coerceAtLeast(1)) }
    if (remaining > total) total = remaining
    val frac by animateFloatAsState(
        if (phase == SessionPhase.HEATING_UP) 1f else (remaining.toFloat() / total).coerceIn(0f, 1f),
        tween(900, easing = LinearEasing), label = "timer",
    )
    val spin = rememberInfiniteTransition(label = "spin")
    val sweep = if (phase == SessionPhase.HEATING_UP) spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "s").value else 0f
    val pulse = if (remaining in 1..5 && phase == SessionPhase.HOLDING)
        spin.animateFloat(0.55f, 1f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "p").value else 1f
    val ending = phase == SessionPhase.HOLDING && remaining in 1..5

    Box(
        modifier.semantics {
            contentDescription = if (phase == SessionPhase.HEATING_UP) "Heating up" else "$remaining seconds of hold left"
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.085f
            val inset = w / 2 + 2f
            val arcSize = Size(size.minDimension - inset * 2, size.minDimension - inset * 2)
            val topLeft = Offset((size.width - arcSize.width) / 2, (size.height - arcSize.height) / 2)
            drawArc(Palette.Surface3, 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
            if (phase == SessionPhase.HEATING_UP) {
                drawArc(
                    Brush.sweepGradient(listOf(Palette.Ember.copy(alpha = 0f), Palette.Ember, Palette.EmberLight)),
                    sweep - 90f, 110f, false, topLeft, arcSize, style = Stroke(w, cap = StrokeCap.Round),
                )
            } else {
                val color = if (ending) Palette.Danger else Palette.Ember
                // Soft glow underneath, then the crisp ring.
                drawArc(color.copy(alpha = 0.22f * pulse), -90f, 360f * frac, false, topLeft, arcSize, style = Stroke(w * 2.4f, cap = StrokeCap.Round))
                drawArc(
                    if (ending) Brush.linearGradient(listOf(Palette.Danger, Palette.EmberDeep)) else Palette.EmberGradient,
                    -90f, 360f * frac, false, topLeft, arcSize, style = Stroke(w, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (phase == SessionPhase.HEATING_UP) {
                Text("Heating", style = MaterialTheme.typography.titleMedium, color = Palette.TextHi)
                Text("up", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            } else {
                Text(
                    "$remaining", style = Numeric.merge(MaterialTheme.typography.displaySmall).copy(fontSize = 40.sp, lineHeight = 42.sp),
                    color = if (ending) Palette.Danger.copy(alpha = pulse) else Palette.TextHi,
                )
                Text("sec left", style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
            }
        }
    }
}
