package app.rigremote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The app's own outline icon set, drawn on a 24 × 24 grid with a 1.8 px rounded stroke.
 * Filled icons pass [fill].
 */
object RigIcons {
    private fun icon(name: String, vararg paths: String, fill: Boolean = false): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { d ->
            b.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                fill = if (fill) SolidColor(Color.Black) else null,
                stroke = if (fill) null else SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val Flame = icon(
        "flame",
        "M12 3c.6 3.2 5.5 5.4 5.5 10.5a5.5 5.5 0 0 1-11 0c0-2.4 1.2-4.1 2.7-5.3.2 1.7 1 2.9 2.2 3.4-.6-2.9-.2-5.9.6-8.6z",
    )
    val FlameSolid = icon(
        "flameSolid",
        "M12 3c.6 3.2 5.5 5.4 5.5 10.5a5.5 5.5 0 0 1-11 0c0-2.4 1.2-4.1 2.7-5.3.2 1.7 1 2.9 2.2 3.4-.6-2.9-.2-5.9.6-8.6z",
        fill = true,
    )
    val Light = icon(
        "light",
        "M12 8.5a3.5 3.5 0 1 1 0 7a3.5 3.5 0 1 1 0-7z",
        "M12 2.8v2.4M12 18.8v2.4M2.8 12h2.4M18.8 12h2.4M5.5 5.5l1.7 1.7M16.8 16.8l1.7 1.7M5.5 18.5l1.7-1.7M16.8 7.2l1.7-1.7",
    )
    val Presets = icon("presets", "M7 3.8h10a1.2 1.2 0 0 1 1.2 1.2v15.2l-6.2-4-6.2 4V5A1.2 1.2 0 0 1 7 3.8z")
    val History = icon(
        "history",
        "M3.5 12a8.5 8.5 0 1 0 2.5-6",
        "M3.5 4.5V8H7",
        "M12 7.5V12l3 2",
    )
    val Settings = icon(
        "settings",
        "M4 7h9M17 7h3M4 17h3M11 17h9",
        "M15 5a2 2 0 1 1 0 4a2 2 0 1 1 0-4z",
        "M9 15a2 2 0 1 1 0 4a2 2 0 1 1 0-4z",
    )
    val Bolt = icon("bolt", "M13.2 2.5 5 13.6h6.2l-1 7.9 8.8-11.4h-6.3z", fill = true)
    val Plus = icon("plus", "M12 5.5v13M5.5 12h13")
    val Minus = icon("minus", "M5.5 12h13")
    val Bluetooth = icon("bluetooth", "M7 7.5l10 9-5 4.5V3l5 4.5-10 9")
    val Chevron = icon("chevron", "M9.5 6l6 6-6 6")
    val Power = icon("power", "M12 3.5v8", "M7 6.6a7.5 7.5 0 1 0 10 0")
    val Pencil = icon("pencil", "M4.5 19.5h4l10.3-10.3a2 2 0 0 0 0-2.8l-1.2-1.2a2 2 0 0 0-2.8 0L4.5 15.5z", "M13.5 6.5l4 4")
    val Trash = icon("trash", "M4.5 7h15", "M9.5 7V4.8h5V7", "M6.5 7l.9 12.2a1.5 1.5 0 0 0 1.5 1.3h6.2a1.5 1.5 0 0 0 1.5-1.3L17.5 7")
    val Refresh = icon("refresh", "M19.5 12a7.5 7.5 0 1 1-2.2-5.3", "M19.5 4.5v4h-4")
    val Download = icon("download", "M12 4v11", "M7.5 10.5 12 15l4.5-4.5", "M5 19.5h14")
    val Code = icon("code", "M8.5 7 3.5 12l5 5M15.5 7l5 5-5 5")
    val Check = icon("check", "M5 12.5l4.5 4.5L19 7.5")
    val Copy = icon("copy", "M9 9h10.5v10.5H9z", "M5.5 15H4.5V4.5H15v1")
    val Vibrate = icon("vibrate", "M8.5 3.5h7a1 1 0 0 1 1 1v15a1 1 0 0 1-1 1h-7a1 1 0 0 1-1-1v-15a1 1 0 0 1 1-1z", "M3.5 9v6M20.5 9v6")
    val Thermometer = icon("thermo", "M10 4.5a2 2 0 0 1 4 0v9.3a4 4 0 1 1-4 0z", "M12 10v6")
    val Timer = icon("timer", "M12 21a7.5 7.5 0 1 0 0-15a7.5 7.5 0 1 0 0 15z", "M12 10v3.5", "M9.5 2.5h5")
    val Sparkle = icon("sparkle", "M12 3.5l1.9 5.2 5.1 1.8-5.1 1.9L12 17.5l-1.9-5.1L5 10.5l5.1-1.8z")
    val Link = icon("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1", "M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Info = icon("info", "M12 21a9 9 0 1 0 0-18a9 9 0 1 0 0 18z", "M12 11v5.5", "M12 7.6v.1")
    val Drop = icon("drop", "M12 3.5s6 6.4 6 10.5a6 6 0 0 1-12 0c0-4.1 6-10.5 6-10.5z")
    val Close = icon("close", "M6 6l12 12M18 6 6 18")
    val Bell = icon("bell", "M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 2h-14z", "M10 20.5a2.2 2.2 0 0 0 4 0")
    val Star = icon("star", "M12 3.8l2.5 5.3 5.8.7-4.3 4 1.1 5.8L12 16.8l-5.1 2.8 1.1-5.8-4.3-4 5.8-.7z")
    val StarSolid = icon("star-solid", "M12 3.8l2.5 5.3 5.8.7-4.3 4 1.1 5.8L12 16.8l-5.1 2.8 1.1-5.8-4.3-4 5.8-.7z", fill = true)
    val Chart = icon("chart", "M4.5 19.5h15", "M7.5 16v-5", "M12 16V7", "M16.5 16v-8")
    val Home = icon("home", "M4.5 10.5 12 4l7.5 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-4V20H5.5a1 1 0 0 1-1-1z")

    val Globe = icon(
        "globe",
        "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z",
        "M3.5 9h17M3.5 15h17",
        "M12 3c2.4 2.5 3.6 5.5 3.6 9s-1.2 6.5-3.6 9c-2.4-2.5-3.6-5.5-3.6-9s1.2-6.5 3.6-9z",
    )
    val Trophy = icon(
        "trophy",
        "M8 4h8v5.5a4 4 0 0 1-8 0V4z",
        "M8 6H5.5a3 3 0 0 0 3 4M16 6h2.5a3 3 0 0 1-3 4",
        "M12 13.5V17M8.5 20h7M10 17h4",
    )
    val User = icon(
        "user",
        "M12 12a4 4 0 1 0 0-8a4 4 0 1 0 0 8z",
        "M4.5 20c1.2-3.6 4-5.5 7.5-5.5s6.3 1.9 7.5 5.5",
    )
    val Target = icon(
        "target",
        "M12 5a7 7 0 1 0 0 14a7 7 0 1 0 0-14z",
        "M12 2v3M12 19v3M2 12h3M19 12h3",
    )
}
