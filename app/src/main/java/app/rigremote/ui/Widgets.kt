package app.rigremote.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Space the floating tab bar takes at the bottom of every tab. */
val TabBarSpace = 108.dp

fun Modifier.tabContentPadding() = this.navigationBarsPadding().padding(bottom = TabBarSpace)

/**
 * Heat gauge: a 270° arc filling from room temperature toward the target, with a marker
 * at the target. Glows and breathes while a session is heating.
 */
@Composable
fun HeatGauge(
    progress: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing), label = "gauge")
    val glowTarget = if (active) 1f else 0f
    val glow by animateFloatAsState(glowTarget, tween(600), label = "glow")
    val breathe = if (active) {
        val t = rememberInfiniteTransition(label = "breathe")
        t.animateFloat(0.75f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "b").value
    } else 1f

    Box(
        modifier.layout { m, c ->
            val placeable = m.measure(c)
            // The arc leaves the bottom of the circle open: hand that space back to the layout.
            layout(placeable.width, (placeable.height * 0.86f).toInt()) { placeable.place(0, 0) }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.055f
            val inset = stroke / 2 + size.minDimension * 0.06f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            val start = 135f
            val sweep = 270f

            if (glow > 0f) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Palette.Ember.copy(alpha = 0.30f * glow * breathe), Palette.EmberDeep.copy(alpha = 0.08f * glow), Color.Transparent),
                        center = center, radius = size.minDimension * 0.62f,
                    ),
                    radius = size.minDimension * 0.62f,
                )
            }
            // Tick marks around the track.
            val r = arcSize.width / 2
            for (i in 0..54) {
                val a = Math.toRadians((start + sweep * i / 54.0))
                val major = i % 9 == 0
                val outer = r - stroke * 1.25f
                val inner = outer - (if (major) stroke * 0.9f else stroke * 0.45f)
                drawLine(
                    if (major) Palette.TextLo else Palette.Surface3,
                    Offset(center.x + (cos(a) * inner).toFloat(), center.y + (sin(a) * inner).toFloat()),
                    Offset(center.x + (cos(a) * outer).toFloat(), center.y + (sin(a) * outer).toFloat()),
                    strokeWidth = if (major) 2.2f else 1.6f, cap = StrokeCap.Round,
                )
            }
            drawArc(Palette.Surface3, start, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (p > 0.001f) {
                rotate(start, center) {
                    drawArc(
                        Brush.sweepGradient(
                            0f to Palette.EmberLight, 0.75f * p.coerceAtLeast(0.15f) to Palette.Ember,
                            0.75f to Palette.EmberDeep, 1f to Palette.EmberLight,
                            center = center,
                        ),
                        0f, sweep * p, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
            // Target marker at the end of the track.
            val end = Math.toRadians((start + sweep).toDouble())
            val m = Offset(center.x + (cos(end) * r).toFloat(), center.y + (sin(end) * r).toFloat())
            drawCircle(Palette.Bg, stroke * 0.75f, m)
            drawCircle(if (p >= 0.999f) Palette.EmberLight else Palette.TextMid, stroke * 0.42f, m)
        }
        content()
    }
}

/** Little battery outline with a fill level. */
@Composable
fun BatteryGlyph(pct: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val nub = size.width * 0.09f
        val body = Size(size.width - nub - 1.5f, size.height)
        val r = CornerRadius(size.height * 0.28f)
        drawRoundRect(Palette.TextMid, size = body, cornerRadius = r, style = Stroke(1.5.dp.toPx()))
        drawRoundRect(
            Palette.TextMid, topLeft = Offset(body.width + 1.5f, size.height * 0.3f),
            size = Size(nub, size.height * 0.4f), cornerRadius = CornerRadius(nub / 2),
        )
        val pad = 2.5.dp.toPx()
        val w = (body.width - pad * 2) * (pct.coerceIn(0, 100) / 100f)
        if (w > 0) drawRoundRect(color, Offset(pad, pad), Size(w, body.height - pad * 2), CornerRadius(r.x / 2))
    }
}

/** Horizontal level meter with rounded ends. */
@Composable
fun LevelBar(fraction: Float, brush: Brush, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "level")
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(Palette.Surface3, cornerRadius = r)
        if (f > 0f) drawRoundRect(brush, size = Size(maxOf(size.height, size.width * f), size.height), cornerRadius = r)
    }
}

/** Soft glowing orb previewing a light mode's colors. */
@Composable
fun LightOrb(colors: List<Color>, modifier: Modifier = Modifier, glow: Boolean = true, dim: Float = 1f) {
    Canvas(modifier) {
        val c = if (colors.isEmpty()) listOf(Color.DarkGray) else colors
        val rad = size.minDimension / 2
        if (glow) {
            drawCircle(
                Brush.radialGradient(listOf(c.first().copy(alpha = 0.45f * dim), Color.Transparent), center, rad * 1.0f),
                rad,
            )
        }
        val core = rad * 0.72f
        val brush = if (c.size == 1) {
            Brush.radialGradient(listOf(lerpWhite(c[0], 0.35f), c[0], c[0].copy(alpha = 0.9f)), center - Offset(core * 0.3f, core * 0.35f), core * 1.5f)
        } else {
            Brush.sweepGradient(c + c.first(), center)
        }
        drawCircle(brush, core, alpha = 0.35f + 0.65f * dim)
        // Glass highlight.
        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), center - Offset(core * 0.35f, core * 0.4f), core * 0.6f),
            core,
        )
        drawCircle(Color.White.copy(alpha = 0.12f), core, style = Stroke(1.dp.toPx()))
    }
}

private fun lerpWhite(c: Color, t: Float) = Color(
    c.red + (1 - c.red) * t, c.green + (1 - c.green) * t, c.blue + (1 - c.blue) * t, c.alpha,
)
