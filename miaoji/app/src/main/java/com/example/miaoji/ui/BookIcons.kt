package com.example.miaoji.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class Glyph(val vector: String? = null) {
    Detail, Stats, Settings, Search, Down, Next, Back, List, Theme, Scan, Tag, Budget, Eye, Book, Check,
    Education, Home, Food, Shopping, Transit, Income, Video,
    Sun("M7.5 12a4.5 4.5 0 1 0 9 0a4.5 4.5 0 1 0-9 0M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.4 1.4M17.6 17.6L19 19M5 19l1.4-1.4M17.6 6.4L19 5"),
    Week("M3 7q0-2 2-2h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2zM7 3v4M17 3v4M3 10h18M7 15h5"),
    Month("M3 7q0-2 2-2h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2zM7 3v4M17 3v4M3 10h18M7 14h1M12 14h1M17 14h.1M7 17h1M12 17h1"),
    Year("M4 20h16M6 16v-5M12 16V4M18 16V8"),
    Archive("M3 4h18v5H3zM5 9v11h14V9M10 13h4"),
    ImportFile("M12 3v12M7 10l5 5 5-5M4 15v5h16v-5"),
    ExportFile("M12 15V3M7 8l5-5 5 5M4 15v5h16v-5"),
    SideJob("M3 9q0-2 2-2h14q2 0 2 2v9q0 2-2 2H5q-2 0-2-2ZM8 7V5q0-2 2-2h4q2 0 2 2v2M3 12q9 4 18 0M12 13v3"),
    Bonus("M6 3h12v5a6 6 0 0 1-12 0ZM6 5H2q0 6 5 6M18 5h4q0 6-5 6M12 14v5M8 21h8"),
    Packet("M5 5q0-2 2-2h10q2 0 2 2v14q0 2-2 2H7q-2 0-2-2ZM5 7q7 7 14 0M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0"),
    Invest("M3 17l6-6 4 4 8-10M14 5h7v7M3 21h18"),
    Claim("M5 3h14v18l-3.5-2-3.5 2-3.5-2L5 21ZM9 8h6M9 13l2 2 4-4"),
    Close("M6 6l12 12M6 18L18 6"),
    Health("M9 3h6v6h6v6h-6v6H9v-6H3V9h6z"),
    Travel("M3 8q0-2 2-2h14q2 0 2 2v10q0 2-2 2H5q-2 0-2-2zM9 6V3h6v3M7 6v14M17 6v14"),
    Sport("M2 10v4M5 7v10h3V7zM8 12h8M16 7v10h3V7zM22 10v4M2 12h3M19 12h3"),
    Pet("M7 13q5-7 10 0l2 3q2 5-3 5l-4-1-4 1q-5 0-3-5zM6 6a1.5 2 0 1 0 3 0 1.5 2 0 1 0-3 0M15 6a1.5 2 0 1 0 3 0 1.5 2 0 1 0-3 0M2 10a1.2 1.6 0 1 0 2.4 0 1.2 1.6 0 1 0-2.4 0M19.6 10a1.2 1.6 0 1 0 2.4 0 1.2 1.6 0 1 0-2.4 0"),
    Gift("M3 8h18v4H3zM5 12v9h14v-9M12 8v13M12 8C1 8 6-4 12 8C23 8 18-4 12 8"),
    Phone("M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2M10 18h4")
}

@Composable
internal fun PathIcon(data: String, tint: Color, sizeDp: Dp, modifier: Modifier = Modifier, filled: Boolean = false) {
    val vector = remember(data) { PathParser().parsePathString(data).toPath() }
    Canvas(modifier.size(sizeDp)) {
        withTransform({ scale(size.width / 24f, size.height / 24f, Offset.Zero) }) {
            if (filled) drawPath(vector, tint.copy(alpha = .13f))
            drawPath(vector, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun BookIcon(glyph: Glyph, description: String? = null, tint: Color = LocalContentColor.current, sizeDp: Dp = 21.dp) {
    val modifier = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    glyph.vector?.let { return PathIcon(it, tint, sizeDp, modifier) }
    Canvas(modifier.size(sizeDp)) {
        withTransform({ scale(size.width / 24f, size.height / 24f, Offset.Zero) }) {
            val pen = Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg points: Float) {
                val path = Path().apply { moveTo(points[0], points[1]); for (i in 2 until points.size step 2) lineTo(points[i], points[i+1]) }
                drawPath(path, tint, style = pen)
            }
            fun ring(x: Float, y: Float, r: Float) = drawCircle(tint, r, Offset(x,y), style = pen)
            when (glyph) {
                Glyph.Detail -> {
                    drawRoundRect(tint, Offset(5f,3f), Size(14f,18f), CornerRadius(2.5f), style = pen)
                    for (y in listOf(7f,12f,17f)) line(3f,y,7f,y)
                    line(10f,9f,15f,9f); line(10f,13f,14f,13f)
                }
                Glyph.Book -> {
                    line(13f,3f, 6f,3f, 4f,5f, 4f,20f, 6f,21f, 18f,21f, 19f,19f, 19f,13f)
                    for (y in listOf(7f,12f,17f)) line(2f,y,6f,y)
                    line(10f,14f,11f,10f,18f,3f,21f,6f,14f,13f,10f,14f)
                }
                Glyph.Stats -> {
                    drawArc(tint, 0f, 270f, false, Offset(3f,3f), Size(18f,18f), style = pen)
                    line(12f,3f,12f,12f,21f,12f)
                    drawArc(tint, -72f, 54f, false, Offset(3f,2f), Size(19f,19f), style = pen)
                    line(15.4f,2.5f,15.4f,8.6f,21.5f,8.6f)
                }
                Glyph.Settings -> {
                    val path = Path()
                    for (i in 0 until 32) {
                        val a = i * PI / 16
                        val r = if (i % 4 == 1 || i % 4 == 2) 10f else 8f
                        val x = 12 + r * cos(a).toFloat(); val y = 12 + r * sin(a).toFloat()
                        if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                    }
                    path.close(); drawPath(path, tint, style = pen); ring(12f,12f,3.2f)
                }
                Glyph.Search -> { ring(10f,10f,7f); line(15f,15f,21f,21f) }
                Glyph.Down -> line(6f,9f,12f,15f,18f,9f)
                Glyph.Next -> line(9f,5f,16f,12f,9f,19f)
                Glyph.Back -> { line(10f,5f,3f,12f,10f,19f); line(4f,12f,21f,12f) }
                Glyph.List -> for (y in listOf(5f, 12f, 19f)) {
                    drawCircle(tint, 1.35f, Offset(3.5f, y))
                    line(8f, y, 21f, y)
                }
                Glyph.Theme -> { ring(12f,12f,9f); drawArc(tint, -45f, 180f,true,Offset(3f,3f),Size(18f,18f)) }
                Glyph.Scan -> { line(3f,9f,3f,3f,9f,3f); line(15f,3f,21f,3f,21f,9f); line(21f,15f,21f,21f,15f,21f); line(9f,21f,3f,21f,3f,15f); line(5f,12f,19f,12f) }
                Glyph.Tag -> { line(3f,3f,12f,3f,21f,12f,12f,21f,3f,12f,3f,3f); ring(8f,8f,1f) }
                Glyph.Budget -> {
                    drawRoundRect(tint, Offset(3f,6f), Size(18f,14f), CornerRadius(2.5f), style = pen)
                    line(5f,6f,15f,3f,15f,6f); line(21f,11f,15f,11f,15f,15f,21f,15f)
                }
                Glyph.Eye -> { line(2f,12f,6f,7f,12f,5f,18f,7f,22f,12f,18f,17f,12f,19f,6f,17f,2f,12f); ring(12f,12f,3f) }
                Glyph.Check -> line(4f,12f,10f,18f,20f,6f)
                Glyph.Video -> {
                    drawRoundRect(tint, Offset(2.5f, 5f), Size(19f, 14f), CornerRadius(3f), style = pen)
                    line(10f, 9f, 15f, 12f, 10f, 15f, 10f, 9f)
                }
                Glyph.Education -> {
                    line(2f,6f,7f,5f,12f,7f,17f,5f,22f,6f,22f,18f,17f,17f,12f,19f,7f,17f,2f,18f,2f,6f)
                    line(12f,7f,12f,19f)
                }
                Glyph.Home -> { line(2f,11f,12f,3f,22f,11f); line(5f,10f,5f,21f,19f,21f,19f,10f) }
                Glyph.Food -> {
                    line(4f,3f,4f,9f,6f,11f,9f,11f,11f,9f,11f,3f)
                    line(7.5f,3f,7.5f,21f)
                    line(19f,21f,19f,3f,16f,7f,15f,12f,19f,12f)
                }
                Glyph.Shopping -> { line(4f,8f,20f,8f,21f,21f,3f,21f,4f,8f); line(8f,10f,8f,6f,10f,3f,14f,3f,16f,6f,16f,10f) }
                Glyph.Transit -> {
                    line(5f,5f,7f,3f,17f,3f,19f,5f,19f,16f,17f,18f,7f,18f,5f,16f,5f,5f)
                    line(5f,11f,19f,11f); line(8f,18f,5f,21f); line(16f,18f,19f,21f)
                }
                Glyph.Income -> {
                    // A folded pay envelope with a small gold yuan coin.
                    drawRoundRect(Color(0xFF148674), Offset(1.5f, 4.5f), Size(19f, 15f), CornerRadius(3.5f))
                    val flap = Path().apply {
                        moveTo(1.7f, 7f)
                        quadraticTo(2.3f, 4.5f, 5f, 4.5f)
                        lineTo(17f, 4.5f)
                        quadraticTo(19.7f, 4.5f, 20.3f, 7f)
                        lineTo(12.3f, 12.3f)
                        quadraticTo(11f, 13.2f, 9.7f, 12.3f)
                        close()
                    }
                    drawPath(flap, Color(0xFF45C4A0))
                    drawCircle(Color(0xFFFFF1C9), 6.1f, Offset(17.2f, 16f))
                    drawCircle(Color(0xFFFFC65A), 5.1f, Offset(17.2f, 16f))
                    val gold = Color(0xFF84480D)
                    val yuan = Path().apply {
                        moveTo(15.2f, 13.6f); lineTo(17.2f, 16f); lineTo(19.2f, 13.6f)
                        moveTo(15.4f, 16.5f); lineTo(19f, 16.5f)
                        moveTo(17.2f, 16f); lineTo(17.2f, 19f)
                    }
                    drawPath(yuan, gold, style = Stroke(1.35f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                else -> Unit
            }
        }
    }
}
