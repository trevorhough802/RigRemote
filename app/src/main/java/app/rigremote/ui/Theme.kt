package app.rigremote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rigremote.R
import app.rigremote.protocol.TempUnit
import app.rigremote.protocol.fToC

// ------------------------------------------------------------------ palette

object Palette {
    val Bg = Color(0xFF060608)
    val Surface1 = Color(0xFF121217)
    val Surface2 = Color(0xFF1A1A21)
    val Surface3 = Color(0xFF25252E)
    val Hairline = Color(0x14FFFFFF)
    val HairlineStrong = Color(0x24FFFFFF)

    val TextHi = Color(0xFFF5F5F7)
    val TextMid = Color(0xFFA3A3B2)
    val TextLo = Color(0xFF6C6C7A)

    val EmberLight = Color(0xFFFFB547)
    val Ember = Color(0xFFFF6A3D)
    val EmberDeep = Color(0xFFFF2E63)
    val Cool = Color(0xFF7C8CFF)
    val Ok = Color(0xFF34D399)
    val Warn = Color(0xFFFBBF24)
    val Danger = Color(0xFFFF4D6A)

    // Dark glass: translucent fills with a light top edge, over the ambient glow behind every screen.
    val GlassTop = Color(0x1AFFFFFF)
    val GlassBottom = Color(0x0AFFFFFF)
    val GlassEdgeTop = Color(0x38FFFFFF)
    val GlassEdgeBottom = Color(0x08FFFFFF)

    val EmberGradient = Brush.linearGradient(listOf(EmberLight, Ember, EmberDeep))
    val EmberHorizontal = Brush.horizontalGradient(listOf(Ember, EmberDeep))
}

// Older names still used by a few screens.
val Accent = Palette.Ember
val Heat = Palette.Ember
val Ok = Palette.Ok
val Warn = Palette.Warn

// ------------------------------------------------------------------ type

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
)

/** Numbers that don't jiggle as they change. */
val Numeric = TextStyle(fontFamily = Manrope, fontFeatureSettings = "tnum")

private fun t(size: Int, weight: FontWeight, line: Int, track: Double = 0.0) =
    TextStyle(fontFamily = Manrope, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp, letterSpacing = track.sp)

private val typography = Typography(
    displayLarge = t(68, FontWeight.ExtraBold, 72, -2.4),
    headlineLarge = t(32, FontWeight.ExtraBold, 38, -1.0),
    headlineMedium = t(24, FontWeight.Bold, 30, -0.5),
    headlineSmall = t(20, FontWeight.Bold, 26, -0.3),
    titleLarge = t(20, FontWeight.Bold, 26, -0.3),
    titleMedium = t(16, FontWeight.SemiBold, 22, -0.1),
    titleSmall = t(14, FontWeight.SemiBold, 20),
    bodyLarge = t(16, FontWeight.Medium, 23),
    bodyMedium = t(14, FontWeight.Medium, 20),
    bodySmall = t(12, FontWeight.Medium, 17),
    labelLarge = t(14, FontWeight.Bold, 18, 0.1),
    labelMedium = t(12, FontWeight.SemiBold, 16, 0.2),
    labelSmall = t(11, FontWeight.Bold, 14, 1.2),
)

private val scheme = darkColorScheme(
    primary = Palette.Ember,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1A12),
    onPrimaryContainer = Palette.EmberLight,
    secondary = Palette.Cool,
    onSecondary = Color.White,
    tertiary = Palette.Ok,
    background = Palette.Bg,
    onBackground = Palette.TextHi,
    surface = Palette.Bg,
    onSurface = Palette.TextHi,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.TextMid,
    surfaceContainerLowest = Palette.Bg,
    surfaceContainerLow = Palette.Surface1,
    surfaceContainer = Palette.Surface1,
    surfaceContainerHigh = Palette.Surface2,
    surfaceContainerHighest = Palette.Surface3,
    outline = Palette.HairlineStrong,
    outlineVariant = Palette.Hairline,
    error = Palette.Danger,
    onError = Color.White,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun RigTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        // Text and icons default to the light foreground everywhere, not only inside Surfaces.
        CompositionLocalProvider(
            LocalContentColor provides Palette.TextHi,
            LocalTextStyle provides typography.bodyMedium,
            content = content,
        )
    }

// ------------------------------------------------------------------ haptics

/** Whether the phone gives tap feedback (Settings → Phone). */
val LocalTapFeedback = staticCompositionLocalOf { true }

/** Light, purpose-specific vibrations for taps. Follows the phone's own touch-feedback setting too. */
class Tap(private val enabled: Boolean, private val perform: (HapticFeedbackType) -> Unit) {
    fun click() = go(HapticFeedbackType.ContextClick)
    fun tick() = go(HapticFeedbackType.SegmentTick)
    fun fineTick() = go(HapticFeedbackType.SegmentFrequentTick)
    fun confirm() = go(HapticFeedbackType.Confirm)
    fun reject() = go(HapticFeedbackType.Reject)
    fun toggle(on: Boolean) = go(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    private fun go(type: HapticFeedbackType) { if (enabled) perform(type) }
}

@Composable
fun rememberTap(): Tap {
    val h = LocalHapticFeedback.current
    val enabled = LocalTapFeedback.current
    return remember(h, enabled) { Tap(enabled) { h.performHapticFeedback(it) } }
}

@Composable
fun ProvideTapFeedback(enabled: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTapFeedback provides enabled, content = content)

// ------------------------------------------------------------------ building blocks

/** Pressed items shrink a touch, the way physical buttons give. */
@Composable
fun Modifier.pressable(
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // Springs down quickly and back with a little bounce, like a physical key.
    val k by animateFloatAsState(if (pressed) 0.955f else 1f, spring(dampingRatio = if (pressed) 1f else 0.45f, stiffness = 900f), label = "press")
    return this
        .scale(k)
        .clip(shape)
        .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), enabled = enabled, role = role, onClick = onClick)
}

/** Card surface: soft fill, hairline edge, faint top highlight. */
/** Frosted-glass surface: a translucent fill and a hairline that catches light on its top edge. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(28.dp), edge: Brush? = null, strong: Boolean = false): Modifier =
    this.clip(shape)
        .background(
            Brush.verticalGradient(
                if (strong) listOf(Palette.GlassTop.copy(alpha = 0.16f), Palette.GlassBottom.copy(alpha = 0.07f))
                else listOf(Palette.GlassTop, Palette.GlassBottom),
            ),
        )
        .border(1.dp, edge ?: Brush.verticalGradient(listOf(Palette.GlassEdgeTop, Palette.GlassEdgeBottom)), shape)

/**
 * The backdrop behind every screen: near-black with a warm glow at the top and a cool one at
 * the bottom, so the glass cards have something to be translucent against.
 */
@Composable
fun AmbientBackground(heat: Float = 0f, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().background(Palette.Bg).drawBehind {
            val w = size.width; val h = size.height
            drawCircle(
                Brush.radialGradient(
                    listOf(Palette.Ember.copy(alpha = 0.20f + 0.14f * heat), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(w * 0.15f, h * 0.05f), radius = w * 0.95f,
                ),
                radius = w * 0.95f, center = androidx.compose.ui.geometry.Offset(w * 0.15f, h * 0.05f),
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Palette.EmberDeep.copy(alpha = 0.10f + 0.08f * heat), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(w * 0.95f, h * 0.28f), radius = w * 0.7f,
                ),
                radius = w * 0.7f, center = androidx.compose.ui.geometry.Offset(w * 0.95f, h * 0.28f),
            )
            drawCircle(
                Brush.radialGradient(
                    listOf(Palette.Cool.copy(alpha = 0.11f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(w * 0.8f, h * 0.95f), radius = w * 1.0f,
                ),
                radius = w * 1.0f, center = androidx.compose.ui.geometry.Offset(w * 0.8f, h * 0.95f),
            )
        },
    )
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    shape: Shape = RoundedCornerShape(28.dp),
    highlight: Brush? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .riseIn()
            .glass(shape, edge = highlight)
            .padding(padding),
        content = content,
    )
}

/** Small uppercase label above a group. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Palette.TextLo) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, modifier = modifier)
}

/** A titled card. Kept for the debug screen and simple sections. */
@Composable
fun Section(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Panel(modifier) {
        if (title != null) {
            Eyebrow(title)
            Spacer(Modifier.height(12.dp))
        }
        content()
    }
}

enum class ButtonKind { Primary, Secondary, Danger, Ghost }

@Composable
fun RigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    haptic: (Tap) -> Unit = { it.click() },
) {
    val tap = rememberTap()
    val shape = RoundedCornerShape(height / 2)
    val bg: Brush = when (kind) {
        ButtonKind.Primary -> Palette.EmberGradient
        ButtonKind.Secondary -> Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x14FFFFFF)))
        ButtonKind.Danger -> Brush.verticalGradient(listOf(Color(0xFF3A1520), Color(0xFF2E1018)))
        ButtonKind.Ghost -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    val fg = when (kind) {
        ButtonKind.Primary -> Color.White
        ButtonKind.Secondary -> Palette.TextHi
        ButtonKind.Danger -> Palette.Danger
        ButtonKind.Ghost -> Palette.Ember
    }
    Row(
        modifier
            .heightIn(min = height)
            // The primary action casts a soft ember glow (coloured shadows need Android 9+; older phones get a plain one).
            .then(if (kind == ButtonKind.Primary && enabled) Modifier.shadow(14.dp, shape, ambientColor = Palette.Ember, spotColor = Palette.Ember) else Modifier)
            .alpha(if (enabled) 1f else 0.38f)
            .pressable(enabled = enabled, shape = shape) { haptic(tap); onClick() }
            .background(bg, shape)
            .then(
                when (kind) {
                    ButtonKind.Danger -> Modifier.border(1.dp, Palette.Danger.copy(alpha = 0.35f), shape)
                    ButtonKind.Secondary -> Modifier.border(1.dp, Brush.verticalGradient(listOf(Palette.GlassEdgeTop, Palette.GlassEdgeBottom)), shape)
                    else -> Modifier
                },
            )
            .padding(horizontal = if (kind == ButtonKind.Ghost) 12.dp else 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(if (height >= 56.dp) 22.dp else 18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = fg, style = if (height >= 56.dp) MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.labelLarge)
    }
}

/** Round icon or short-label button. */
@Composable
fun RoundButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    enabled: Boolean = true,
    filled: Boolean = false,
    haptic: (Tap) -> Unit = { it.click() },
    content: @Composable () -> Unit,
) {
    val tap = rememberTap()
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.38f)
            .pressable(enabled = enabled, shape = CircleShape) { haptic(tap); onClick() }
            .then(if (filled) Modifier.shadow(12.dp, CircleShape, ambientColor = Palette.Ember, spotColor = Palette.Ember) else Modifier)
            .background(if (filled) Palette.EmberGradient else Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x10FFFFFF))), CircleShape)
            .border(1.dp, Brush.verticalGradient(listOf(Palette.GlassEdgeTop, Palette.GlassEdgeBottom)), CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Small rounded label, e.g. a status. */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = true, icon: ImageVector? = null) {
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
        } else if (dot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

/** Two to four options in a sliding capsule. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val tap = rememberTap()
    val index = options.indexOfFirst { it.first == selected }
    // The highlight glides between options instead of fading in place.
    val pos by animateFloatAsState(index.coerceAtLeast(0).toFloat(), spring(dampingRatio = 0.72f, stiffness = 520f), label = "seg")
    val shown by animateFloatAsState(if (index >= 0) 1f else 0f, tween(180), label = "segShown")
    BoxWithConstraints(
        modifier
            .glass(CircleShape)
            .padding(4.dp)
            .alpha(if (enabled) 1f else 0.4f),
    ) {
        val w = maxWidth / options.size.coerceAtLeast(1)
        // Sized to the option row (measured below), so the capsule is exactly one option tall.
        Box(Modifier.matchParentSize()) {
            Box(
                Modifier
                    .offset(x = w * pos)
                    .width(w)
                    .fillMaxHeight()
                    .alpha(shown)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x1AFFFFFF))))
                    .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x0DFFFFFF))), CircleShape),
            )
        }
        Row {
            options.forEach { (value, label) ->
                val on = value == selected
                val fg by animateColorAsState(if (on) Palette.TextHi else Palette.TextMid, label = "segFg")
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable(enabled = enabled) { if (!on) { tap.tick(); onSelect(value) } }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = fg, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** Cards rise a few dp and fade in the first time they appear, so screens settle in rather than pop. */
@Composable
fun Modifier.riseIn(delayMs: Int = 0): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(340, delayMillis = delayMs, easing = FastOutSlowInEasing)) }
    return this.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 14.dp.toPx()
    }
}

/** A whole number that counts to its new value instead of jumping. */
@Composable
fun animatedCount(target: Int): Int {
    val v by animateIntAsState(target, tween(700, easing = FastOutSlowInEasing), label = "count")
    return v
}

@Composable
fun rigSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Palette.Ember,
    checkedBorderColor = Color.Transparent,
    uncheckedThumbColor = Palette.TextMid,
    uncheckedTrackColor = Palette.Surface3,
    uncheckedBorderColor = Color.Transparent,
)

@Composable
fun rigSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = Palette.Ember,
    inactiveTrackColor = Palette.Surface3,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

/** A settings row: icon tile, title, optional subtitle and a trailing control. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Palette.TextMid,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val tap = rememberTap()
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled) { tap.click(); onClick() } else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = iconTint, modifier = Modifier.size(19.dp)) }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.TextHi)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextMid)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Palette.TextMid,
    onChange: (Boolean) -> Unit,
) {
    val tap = rememberTap()
    SettingRow(
        label, subtitle = subtitle, icon = icon, iconTint = iconTint, enabled = enabled,
        onClick = { tap.toggle(!checked); onChange(!checked) },
    ) {
        Switch(
            checked = checked, enabled = enabled, colors = rigSwitchColors(),
            onCheckedChange = { tap.toggle(it); onChange(it) },
        )
    }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Hairline))

// ------------------------------------------------------------------ formatting

/** Formats a °F value in the rig's display unit. */
fun fmtTemp(tempF: Int?, unit: TempUnit): String =
    if (tempF == null) "—" else if (unit == TempUnit.F) "$tempF°F" else "${fToC(tempF)}°C"

fun unitLabel(unit: TempUnit) = if (unit == TempUnit.F) "°F" else "°C"

/** Value in the display unit, no unit suffix. */
fun tempValue(tempF: Int?, unit: TempUnit): String =
    if (tempF == null) "—" else if (unit == TempUnit.F) "$tempF" else "${fToC(tempF)}"
