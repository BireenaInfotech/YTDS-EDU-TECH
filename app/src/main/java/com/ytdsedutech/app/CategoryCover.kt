package com.ytdsedutech.app

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.withTranslation
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private enum class Cover(val color: Color) {
    Orbit(Color(0xFF07399E)), Graph(Color(0xFF006B78)), Globe(Color(0xFF73124E)),
    Polygon(Color(0xFFC83220)), Letters(Color(0xFF302173)), Waves(Color(0xFF075734)),
    Circuit(Color(0xFF204B76)), Rings(Color(0xFF933516)), Pages(Color(0xFF474F97))
}

private fun coverFor(id: String) = when (id) {
    "Science", "Mock Test" -> Cover.Orbit
    "Mathematics", "Exam Test" -> Cover.Graph
    "General Knowledge", "Current Affairs" -> Cover.Globe
    "Reasoning", "Daily Quiz" -> Cover.Polygon
    "English" -> Cover.Letters
    "Hindi", "Free PDFs", "NCERT Test" -> Cover.Waves
    "Computer Knowledge", "Job Preparation", "Previous Year Papers" -> Cover.Circuit
    "Paid PDFs", "Test Pass" -> Cover.Rings
    else -> Cover.Pages
}

@Composable
internal fun CategoryCover(entry: LearningCategory, modifier: Modifier, open: () -> Unit) {
    val design = coverFor(entry.id)
    Surface(onClick = open, modifier = modifier, shape = RoundedCornerShape(15.dp)) {
        Box(Modifier.background(Brush.linearGradient(listOf(design.color, lerp(design.color, Color.Black, .24f))))
            .drawWithCache {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xDEFFFFFF.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = .9f
                }
                val scale = size.width / 160f
                onDrawBehind {
                    drawContext.canvas.nativeCanvas.withTranslation(y = size.height - 128f * scale) {
                        scale(scale, scale)
                        drawCover(design, paint)
                    }
                }
            }) {
            Spacer(Modifier.fillMaxWidth().aspectRatio(1.25f))
            Text(stringResource(entry.title), Modifier.padding(start = 14.dp, top = 12.dp, end = 9.dp, bottom = 68.dp),
                fontWeight = FontWeight.ExtraBold, fontSize = 21.sp, lineHeight = 22.sp,
                letterSpacing = (-.55).sp, color = Color.White)
        }
    }
}

// Artwork uses a 160 x 128 coordinate system anchored to the lower edge.
private fun Canvas.drawCover(design: Cover, pen: Paint) {
    when (design) {
        Cover.Orbit -> {
            rotate(-28f, 104f, 93f)
            drawOval(25f, 64f, 183f, 122f, pen)
            drawOval(57f, 78f, 151f, 108f, pen)
            pen.style = Paint.Style.FILL
            drawCircle(148f, 69f, 3f, pen)
            drawCircle(109f, 108f, 3.6f, pen)
            pen.style = Paint.Style.STROKE
        }
        Cover.Graph -> {
            drawLine(14f, 110f, 145f, 110f, pen)
            drawLine(73f, 46f, 73f, 132f, pen)
            drawLine(70f, 50f, 73f, 46f, pen)
            drawLine(76f, 50f, 73f, 46f, pen)
            drawPath(Path().apply {
                moveTo(24f, 71f)
                quadTo(73f, 156f, 122f, 63f)
            }, pen)
            repeat(10) { i ->
                drawLine(48f + i * 10, 135f, 166f, 31f + i * 9, pen)
            }
        }
        Cover.Globe -> {
            rotate(-13f, 111f, 130f)
            drawCircle(111f, 130f, 61f, pen)
            for (width in listOf(18f, 37f, 52f)) drawOval(111f - width, 69f, 111f + width, 191f, pen)
            drawLine(111f, 69f, 111f, 191f, pen)
            for (i in 1..5) {
                val angle = i * .29
                val radius = 61f * sin(angle).toFloat()
                val y = 130f - 61f * cos(angle).toFloat()
                drawOval(111f - radius, y - radius * .19f, 111f + radius, y + radius * .19f, pen)
            }
        }
        Cover.Polygon -> {
            repeat(6) { ring ->
                val r = 68f - ring * 10f
                drawPath(Path().apply {
                    for (i in 0..6) {
                        val a = 2 * Math.PI * i / 7 - 1.36
                        val x = 110f + r * cos(a).toFloat()
                        val y = 121f + r * sin(a).toFloat()
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }, pen)
            }
        }
        Cover.Letters -> {
            pen.typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
            pen.textSize = 99f
            drawText("Aa", 46f, 125f, pen)
        }
        Cover.Waves -> repeat(12) { i ->
            val y = 139f + i * 7
            drawPath(Path().apply {
                moveTo(11f, y)
                cubicTo(45f, y - 105f, 82f, y - 12f, 117f, y - 70f)
                quadTo(139f, y - 100f, 177f, y - 94f)
            }, pen)
        }
        Cover.Circuit -> repeat(7) { i ->
            val x = 23f + 20f * i
            val y = 76f + 12f * (i % 3)
            drawCircle(x, y, 3f, pen)
            drawPath(Path().apply {
                moveTo(x, y + 3)
                lineTo(x, y + 13)
                lineTo(x + 16, y + 29)
                lineTo(x + 16, 140f)
            }, pen)
        }
        Cover.Rings -> repeat(10) { drawCircle(138f, 126f, 10f + it * 7f, pen) }
        Cover.Pages -> repeat(8) {
            val y = 65f + it * 9
            drawPath(Path().apply {
                moveTo(18f, y)
                quadTo(61f, y - 6, 96f, y + 18)
                quadTo(130f, y - 6, 170f, y)
            }, pen)
        }
    }
}
