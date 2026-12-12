package app.rigremote.ui

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.rigremote.R
import app.rigremote.community.Pin
import java.io.DataInputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 8f
private const val FADE_IN_MS = 450L
private const val FADE_OUT_MS = 1_100L
private const val IDLE_SPIN_AFTER_MS = 4_000L
private const val SPIN_DEG_PER_S = 5f

/** Land as unit vectors (x, y, z per dot), from the bundled Natural Earth sample. */
private object LandDots {
    @Volatile private var cached: FloatArray? = null

    fun get(context: Context): FloatArray = cached ?: synchronized(this) {
        cached ?: DataInputStream(context.resources.openRawResource(R.raw.land_dots).buffered()).use { inp ->
            val n = inp.readUnsignedShort()
            FloatArray(n * 3).also { out ->
                for (i in 0 until n) {
                    val lat = inp.readShort() / 100.0 * PI / 180
                    val lon = inp.readShort() / 100.0 * PI / 180
                    out[i * 3] = (cos(lat) * sin(lon)).toFloat()
                    out[i * 3 + 1] = sin(lat).toFloat()
                    out[i * 3 + 2] = (cos(lat) * cos(lon)).toFloat()
                }
            }
        }.also { cached = it }
    }
}

/** A pin on screen, kept for a moment after its session ends so it can fade out. */
private class PinLife(val pin: Pin, val born: Long) {
    var gone: Long = -1
}

/**
 * An interactive dot-matrix globe. Drag to turn it in any direction, pinch (or use the buttons)
 * to zoom. [pins] glow while their session runs and fade out when it ends.
 */
@Composable
fun Globe(pins: List<Pin>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val land = remember { LandDots.get(context) }
    val tap = rememberTap()

    // Start over North America, tilted a little so the curvature reads.
    var lon0 by remember { mutableFloatStateOf(-98f) }
    var lat0 by remember { mutableFloatStateOf(28f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var now by remember { mutableLongStateOf(0L) }
    var lastTouch by remember { mutableLongStateOf(-IDLE_SPIN_AFTER_MS) }

    val lives = remember { LinkedHashMap<String, PinLife>() }
    LaunchedEffect(pins) {
        val ids = pins.mapTo(HashSet()) { it.id }
        pins.forEach { p -> lives[p.id].let { if (it == null || it.gone >= 0) lives[p.id] = PinLife(p, now) } }
        lives.values.forEach { if (it.pin.id !in ids && it.gone < 0) it.gone = now }
    }

    // One clock drives the pulse, the fades and the idle spin.
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { t ->
                val dt = (t - last).coerceIn(0, 100)
                last = t
                now += dt
                if (now - lastTouch > IDLE_SPIN_AFTER_MS) lon0 = wrap(lon0 + SPIN_DEG_PER_S * dt / 1000f)
                lives.values.removeAll { it.gone >= 0 && now - it.gone > FADE_OUT_MS }
            }
        }
    }

    val landPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val buckets = remember { Array(4) { FloatArray(land.size / 3 * 2) } }
    val counts = remember { IntArray(4) }

    Box(modifier.clipToBounds()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Globe of people in a session now" }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        lastTouch = now
                        zoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val r = min(size.width, size.height) * 0.44f * zoom
                        val degPerPx = (180 / PI / r).toFloat()
                        lon0 = wrap(lon0 - pan.x * degPerPx)
                        lat0 = (lat0 + pan.y * degPerPx).coerceIn(-80f, 80f)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { lastTouch = now },
                        onDoubleTap = { lastTouch = now; zoom = (zoom * 1.8f).let { if (it > MAX_ZOOM) MIN_ZOOM else it } },
                    )
                },
        ) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = min(size.width, size.height) * 0.44f * zoom
            val lonR = lon0 * PI.toFloat() / 180
            val latR = lat0 * PI.toFloat() / 180
            val cl = cos(lonR); val sl = sin(lonR)
            val ca = cos(latR); val sa = sin(latR)

            // Atmosphere and ocean.
            drawCircle(
                Brush.radialGradient(
                    0.86f to Palette.Cool.copy(alpha = 0.16f), 1f to Color.Transparent,
                    center = c, radius = r * 1.16f,
                ),
                radius = r * 1.16f, center = c,
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF1B1F33), Color(0xFF0E1020), Color(0xFF08080D)),
                    center = c + Offset(-r * 0.35f, -r * 0.4f), radius = r * 1.5f,
                ),
                radius = r, center = c,
            )
            drawCircle(Palette.Cool.copy(alpha = 0.25f), radius = r, center = c, style = Stroke(1.dp.toPx()))

            // Land: four depth bands, so dots towards the edge are dimmer (reads as a sphere).
            counts.fill(0)
            val n = land.size / 3
            for (i in 0 until n) {
                val x = land[i * 3]; val y = land[i * 3 + 1]; val z = land[i * 3 + 2]
                val x1 = x * cl - z * sl
                val z1 = x * sl + z * cl
                val y2 = y * ca - z1 * sa
                val z2 = y * sa + z1 * ca
                if (z2 <= 0.02f) continue
                val sx = c.x + r * x1
                val sy = c.y - r * y2
                if (sx < -4 || sy < -4 || sx > size.width + 4 || sy > size.height + 4) continue
                val b = when { z2 > 0.75f -> 3; z2 > 0.5f -> 2; z2 > 0.25f -> 1; else -> 0 }
                val k = counts[b]
                buckets[b][k] = sx; buckets[b][k + 1] = sy
                counts[b] = k + 2
            }
            val dot = (1.9f * sqrt(zoom)).coerceAtMost(5f).dp.toPx()
            drawIntoCanvas { canvas ->
                for (b in 0..3) {
                    if (counts[b] == 0) continue
                    landPaint.strokeWidth = dot
                    landPaint.color = Color(0xFFB9C0FF).copy(alpha = 0.16f + 0.17f * b).toArgb()
                    canvas.nativeCanvas.drawPoints(buckets[b], 0, counts[b], landPaint)
                }
            }

            // Sessions.
            val pulse = 0.5f + 0.5f * sin(now / 1000f * 2 * PI.toFloat() / 1.6f)
            for (life in lives.values) {
                val la = life.pin.lat * PI.toFloat() / 180
                val lo = life.pin.lon * PI.toFloat() / 180
                val x = cos(la) * sin(lo); val y = sin(la); val z = cos(la) * cos(lo)
                val x1 = x * cl - z * sl
                val z1 = x * sl + z * cl
                val y2 = y * ca - z1 * sa
                val z2 = y * sa + z1 * ca
                if (z2 <= 0.05f) continue
                val p = Offset(c.x + r * x1, c.y - r * y2)
                val fadeIn = ((now - life.born).toFloat() / FADE_IN_MS).coerceIn(0f, 1f)
                val fadeOut = if (life.gone < 0) 1f else 1f - ((now - life.gone).toFloat() / FADE_OUT_MS).coerceIn(0f, 1f)
                val a = fadeIn * fadeOut * (0.35f + 0.65f * z2)
                if (a <= 0.01f) continue
                val glow = (9f + 5f * pulse) * (0.7f + 0.3f * sqrt(zoom)).coerceAtMost(1.6f)
                drawCircle(
                    Brush.radialGradient(
                        0f to Palette.EmberLight.copy(alpha = 0.75f * a),
                        0.35f to Palette.Ember.copy(alpha = 0.35f * a),
                        1f to Color.Transparent,
                        center = p, radius = glow.dp.toPx(),
                    ),
                    radius = glow.dp.toPx(), center = p,
                )
                drawCircle(Color.White.copy(alpha = a), radius = 1.8.dp.toPx(), center = p)
            }
        }

        Column(
            Modifier.align(Alignment.BottomEnd).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundButton({ lastTouch = now; zoom = (zoom * 1.5f).coerceAtMost(MAX_ZOOM) }, size = 38.dp, haptic = { it.tick() }) {
                Icon(RigIcons.Plus, "Zoom in", Modifier.size(18.dp))
            }
            RoundButton({ lastTouch = now; zoom = (zoom / 1.5f).coerceAtLeast(MIN_ZOOM) }, size = 38.dp, haptic = { it.tick() }) {
                Icon(RigIcons.Minus, "Zoom out", Modifier.size(18.dp))
            }
            RoundButton({ tap.tick(); lastTouch = -IDLE_SPIN_AFTER_MS; zoom = 1f; lat0 = 28f }, size = 38.dp, haptic = {}) {
                Icon(RigIcons.Target, "Reset view", Modifier.size(18.dp))
            }
        }
        if (zoom > 1.01f) {
            Text(
                "%.1f×".format(zoom),
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = Palette.TextLo,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
            )
        }
    }
}

private fun wrap(deg: Float) = ((deg + 540f) % 360f) - 180f
