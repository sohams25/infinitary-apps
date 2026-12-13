package com.getinfinitary.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The first mate as the widget draws it at rest, the iPhone's `GlanceFirstMate`: a tesseract in its settled pose, still,
 * since a widget plays no motion, with an ember dot for each working task beside it, at most six, as the crew stands
 * around the first mate on Home. Glance has no canvas, so the widget shows it as a picture.
 */
internal fun firstMate(working: Int, colors: GlanceColors, size: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    // The iPhone's drawing is in points on a view about 80 points across.
    val unit = size / 80f
    val center = size / 2f
    val corners = CORNERS.map { project(it, center, size * 0.27f) }
    val near = Path()
    val far = Path()
    for (i in 0 until 16) for (j in i + 1 until 16) {
        if ((i xor j).countOneBits() != 1) continue
        // Edges along the fourth axis join the inner cube to the outer one and draw dim, as on Home.
        (if ((i xor j) == 8) far else near).apply { moveTo(corners[i].first, corners[i].second); lineTo(corners[j].first, corners[j].second) }
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    canvas.drawPath(far, paint.apply { color = colors.wireDim.toArgb(); strokeWidth = 0.8f * unit })
    canvas.drawPath(near, paint.apply { color = colors.wire.toArgb(); strokeWidth = unit })
    paint.apply { style = Paint.Style.FILL; color = colors.hot.toArgb() }
    for (n in 0 until min(working, 6)) {
        val angle = -Math.PI / 2 + n * 2 * Math.PI / 6 + Math.PI / 6
        canvas.drawCircle((center + cos(angle) * size * 0.46).toFloat(), (center + sin(angle) * size * 0.42).toFloat(), 2.5f * unit, paint)
    }
    return bitmap
}

/** The sixteen corners of the unit tesseract, each coordinate ±1; bit k of the index sets axis k (x, y, z, w). */
private val CORNERS: List<List<Double>> = (0 until 16).map { i -> (0 until 4).map { if ((i shr it) and 1 == 1) 1.0 else -1.0 } }

/** Home's settled pose (a 0.4 turn in x–w, 0.9 in y–z), seen in perspective from w and then from z. */
private fun project(p: List<Double>, center: Float, radius: Float): Pair<Float, Float> {
    val a = 0.4
    val b = 0.9
    val x1 = p[0] * cos(a) - p[3] * sin(a)
    val w1 = p[0] * sin(a) + p[3] * cos(a)
    val y1 = p[1] * cos(b) - p[2] * sin(b)
    val z1 = p[1] * sin(b) + p[2] * cos(b)
    val k4 = 2.6 / (2.6 - w1 * 0.55)
    val k3 = 3.4 / (3.4 - z1 * k4 * 0.5)
    return (center + x1 * k4 * k3 * radius).toFloat() to (center + y1 * k4 * k3 * radius).toFloat()
}
