package app.rigremote.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import app.rigremote.protocol.TempUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Dial scale for each unit: full range, labelled step, minor step and where the redline starts. */
private data class Scale(val max: Int, val major: Int, val minor: Int, val redline: Int)

private fun scaleFor(unit: TempUnit) =
    if (unit == TempUnit.F) Scale(max = 700, major = 100, minor = 20, redline = 600)
    else Scale(max = 370, major = 50, minor = 10, redline = 315)

private const val START = 150f
private const val SWEEP = 240f

/**
 * Temperature as a car speedometer: numbered dial, minor ticks, a redline zone near the rig's
 * maximum, an ember trail behind the needle, the target marked on the rim, and a sprung needle.
 * [content] sits in the open bottom of the dial (the digital readout).
 */
@Composable
fun Speedometer(
    live: Int?,
    target: Int?,
    unit: TempUnit,
    active: Boolean,
    modifier: Modifier = Modifier,
    targetRange: IntRange? = null,
    onTargetDrag: ((Int?) -> Unit)? = null,
    onTargetSet: ((Int) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val sc = scaleFor(unit)
    val frac = { v: Int? -> ((v ?: 0).toFloat() / sc.max).coerceIn(0f, 1f) }
    val tap = rememberTap()
    // While the marker is being dragged it follows the finger; otherwise it shows [target].
    var dragValue by remember { mutableStateOf<Int?>(null) }
    val draggable = onTargetSet != null && targetRange != null && target != null && target > 0
    val needle by animateFloatAsState(
        frac(live), spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow), label = "needle",
    )
    val animatedTarget by animateFloatAsState(frac(target), tween(500), label = "target")
    val targetFrac = dragValue?.let { frac(it) } ?: animatedTarget
    val glow by animateFloatAsState(if (active) 1f else 0f, tween(600), label = "glow")
    val breathe = if (active) {
        rememberInfiniteTransition(label = "breathe").animateFloat(0.7f, 1f, infiniteRepeatable(tween(1300), RepeatMode.Reverse), label = "b").value
    } else 1f

    val measurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Palette.TextMid, fontFeatureSettings = "tnum") }

    val dragModifier = if (!draggable) Modifier else Modifier
        .pointerInput(sc, targetRange) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val r = size.width.coerceAtMost(size.height) / 2f
                val c = Offset(size.width / 2f, size.height / 2f)
                val marker = polar(c, r * 0.90f + r * 0.045f * 1.8f, angle(frac(dragValue ?: target)))
                // Only a touch on (or near) the marker starts a drag, so the page still scrolls.
                if ((down.position - marker).getDistance() > 36.dp.toPx()) return@awaitEachGesture
                down.consume()
                var value = target!!
                dragValue = value
                onTargetDrag?.invoke(value)
                tap.tick()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    ch.consume()
                    val v = dialValue(ch.position - c, sc.max, targetRange!!)
                    if (v != value) { value = v; dragValue = v; onTargetDrag?.invoke(v); tap.fineTick() }
                }
                dragValue = null
                onTargetDrag?.invoke(null)
                if (value != target) { tap.confirm(); onTargetSet!!(value) }
            }
        }
        .semantics {
            // Accessibility (and tests): adjust the target like a slider.
            contentDescription = "Target temperature, drag the marker to change"
            progressBarRangeInfo = ProgressBarRangeInfo(target!!.toFloat(), targetRange!!.first.toFloat()..targetRange.last.toFloat())
            setProgress { v -> onTargetSet!!(snap(v.roundToInt(), targetRange)); true }
        }

    Box(modifier.then(dragModifier), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val c = center
            val ring = r * 0.045f
            val trackR = r * 0.90f

            // Ambient heat glow behind the dial.
            if (glow > 0f) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Palette.Ember.copy(alpha = 0.32f * glow * breathe), Palette.EmberDeep.copy(alpha = 0.08f * glow), Color.Transparent),
                        c, r,
                    ),
                    r,
                )
            }
            // Dial face.
            drawCircle(Brush.radialGradient(listOf(Palette.Surface2, Palette.Bg.copy(alpha = 0.6f)), c, r * 0.95f), r * 0.95f)
            drawCircle(Palette.HairlineStrong, r * 0.95f, style = Stroke(1.2f))

            // Track, redline, and the ember trail up to the needle.
            arc(trackR, 0f, 1f, Palette.Surface3, ring)
            arc(trackR, sc.redline.toFloat() / sc.max, 1f, Palette.Danger.copy(alpha = 0.55f), ring)
            if (needle > 0.002f) {
                rotate(START, c) {
                    drawArc(
                        Brush.sweepGradient(0f to Palette.EmberLight, 0.75f to Palette.EmberDeep, 1f to Palette.EmberLight, center = c),
                        0f, SWEEP * needle, false,
                        Offset(c.x - trackR, c.y - trackR), Size(trackR * 2, trackR * 2),
                        style = Stroke(ring, cap = StrokeCap.Round),
                    )
                }
            }

            // Ticks and numbers.
            var v = 0
            while (v <= sc.max) {
                val major = v % sc.major == 0
                val a = angle(v.toFloat() / sc.max)
                val outer = trackR - ring * 1.4f
                val inner = outer - if (major) r * 0.085f else r * 0.04f
                val hot = v >= sc.redline
                drawLine(
                    when {
                        hot -> Palette.Danger.copy(alpha = if (major) 0.95f else 0.6f)
                        major -> Palette.TextHi.copy(alpha = 0.85f)
                        else -> Palette.TextLo
                    },
                    polar(c, inner, a), polar(c, outer, a),
                    strokeWidth = if (major) 3f else 1.6f, cap = StrokeCap.Round,
                )
                if (major) {
                    val label = measurer.measure("$v", labelStyle.copy(color = if (hot) Palette.Danger else Palette.TextMid))
                    val p = polar(c, inner - r * 0.11f, a)
                    drawText(label, topLeft = Offset(p.x - label.size.width / 2f, p.y - label.size.height / 2f))
                }
                v += sc.minor
            }

            // Target marker: a small triangle just outside the track.
            if (target != null && target > 0) {
                val a = angle(targetFrac)
                val grab = dragValue != null
                val big = if (grab) 1.45f else 1f
                // A soft halo says "you can grab this"; it brightens while dragging.
                if (draggable) {
                    drawCircle(
                        Brush.radialGradient(listOf(Palette.EmberLight.copy(alpha = if (grab) 0.45f else 0.16f), Color.Transparent), polar(c, trackR + ring * 1.8f, a), ring * 3.4f * big),
                        ring * 3.4f * big, polar(c, trackR + ring * 1.8f, a),
                    )
                }
                val tip = polar(c, trackR + ring * 0.9f, a)
                val baseL = polar(c, trackR + ring * (0.9f + 1.7f * big), a - 0.07f * big)
                val baseR = polar(c, trackR + ring * (0.9f + 1.7f * big), a + 0.07f * big)
                drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(baseL.x, baseL.y); lineTo(baseR.x, baseR.y); close() }, if (grab) Color.White else Palette.EmberLight)
            }

            // Needle: tapered blade with a soft glow, on a two-tone hub.
            val a = angle(needle)
            val tip = polar(c, trackR - ring * 2.2f, a)
            val tail = polar(c, r * 0.14f, a + Math.PI.toFloat())
            val side = r * 0.028f
            val l = polar(c, side, a - Math.PI.toFloat() / 2)
            val rr = polar(c, side, a + Math.PI.toFloat() / 2)
            val blade = Path().apply { moveTo(tip.x, tip.y); lineTo(l.x, l.y); lineTo(tail.x, tail.y); lineTo(rr.x, rr.y); close() }
            drawPath(blade, Palette.Ember.copy(alpha = 0.25f + 0.25f * glow), style = Stroke(side * 1.6f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            drawPath(blade, Brush.linearGradient(listOf(Color.White, Palette.EmberLight, Palette.Ember), tip, tail))
            drawCircle(Brush.radialGradient(listOf(Palette.Surface3, Palette.Surface1), c, r * 0.09f), r * 0.085f)
            drawCircle(Palette.HairlineStrong, r * 0.085f, style = Stroke(1.5f))
            drawCircle(Palette.Ember, r * 0.03f)
        }
        content()
    }
}

/** The dial value (snapped to 5°, within [range]) under a point given relative to the dial's centre. */
internal fun dialValue(fromCentre: Offset, max: Int, range: IntRange): Int {
    val deg = (Math.toDegrees(atan2(fromCentre.y, fromCentre.x).toDouble()).toFloat() + 360f) % 360f
    var rel = (deg - START + 360f) % 360f
    // In the gap at the bottom: snap to whichever end is closer.
    if (rel > SWEEP) rel = if (rel - SWEEP < (360f - SWEEP) / 2) SWEEP else 0f
    return snap((rel / SWEEP * max).roundToInt(), range)
}

internal fun snap(v: Int, range: IntRange): Int = ((v / 5f).roundToInt() * 5).coerceIn(range.first, range.last)

private fun angle(frac: Float): Float = Math.toRadians((START + SWEEP * frac).toDouble()).toFloat()

private fun polar(c: Offset, radius: Float, a: Float) = Offset(c.x + cos(a) * radius, c.y + sin(a) * radius)

private fun DrawScope.arc(radius: Float, from: Float, to: Float, color: Color, width: Float) {
    drawArc(
        color, START + SWEEP * from, SWEEP * (to - from), false,
        Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2),
        style = Stroke(width, cap = StrokeCap.Butt),
    )
}
