package com.zerowaste.music.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

object LiquidGlassIcons {
    val Settings = icon("Settings", "M4 7h16 M4 12h16 M4 17h16 M8 5v4 M15 10v4 M10 15v4")
    val Mic = icon("Mic", "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3z M5 11v1a7 7 0 0 0 14 0v-1 M12 19v3 M8 22h8")
    val Play = icon("Play", "M8 5l11 7-11 7z", filled = true)
    val Pause = icon("Pause", "M8 5v14 M16 5v14")
    val Previous = icon("Previous", "M5 5h2.2v14H5z M19 5.5L8.5 12 19 18.5z", filled = true)
    val Next = icon("Next", "M16.8 5H19v14h-2.2z M5 5.5L15.5 12 5 18.5z", filled = true)
    val Repeat = icon("Repeat", "M17 2l4 4-4 4 M3 11V9a4 4 0 0 1 4-4h14 M7 22l-4-4 4-4 M21 13v2a4 4 0 0 1-4 4H3")
    val RepeatOne = icon("RepeatOne", "M17 2l4 4-4 4 M3 11V9a4 4 0 0 1 4-4h14 M7 22l-4-4 4-4 M21 13v2a4 4 0 0 1-4 4H3 M11 10.5l1.3-1v5 M10.8 14.5h2.4")
    val Shuffle = icon("Shuffle", "M16 3h5v5 M4 20L21 3 M21 16v5h-5 M15 15l6 6 M4 4l5 5")
    val ArrowBack = icon("ArrowBack", "M19 12H5 M12 19l-7-7 7-7")
    val Send = icon("Send", "M22 2 15 22l-4-9-9-4z M22 2 11 13")
    val Clear = icon("Clear", "M18 6 6 18 M6 6l12 12")
    val MusicNote = icon("MusicNote", "M9 18V6l11-2v12 M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0z M20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z")
    val VolumeOn = icon("VolumeOn", "M11 5L6 9H3v6h3l5 4V5z M15.54 8.46a5 5 0 0 1 0 7.07 M18.36 5.64a9 9 0 0 1 0 12.73")
    val VolumeOff = icon("VolumeOff", "M11 5L6 9H3v6h3l5 4V5z M22 9l-6 6 M16 9l6 6")
    val HeartFilled = icon(
        "HeartFilled",
        "M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z",
        filled = true
    )
    val HeartOutline = icon(
        "HeartOutline",
        "M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"
    )
    val ChevronDown = icon("ChevronDown", "M6 9l6 6 6-6")

    private fun icon(name: String, data: String, filled: Boolean = false): ImageVector {
        val path = PathParser().parsePathString(data).toNodes()
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = path,
                pathFillType = androidx.compose.ui.graphics.PathFillType.NonZero,
                fill = if (filled) SolidColor(Color.White) else null,
                stroke = if (filled) null else SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ).build()
    }
}
