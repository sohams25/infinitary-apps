package com.getinfinitary.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.tasks.TaskFacts

/** The batch gate's arc and line, shared with the desktop's row mark (`BATCH_GATE`, src/shared/batchGate.ts). */
private const val BATCH_ARC_DEG = 110f
private const val BATCH_LINE = 1.2f

/**
 * A task's state as a 12 dp mark in the desktop's 16-unit box (`TaskStatusMark`; the iPhone's `PhoneTaskMark`): shape carries
 * it as well as color, so a tick is done, a cross dropped, a filled disc working, idle or interrupted, a ring with a dot
 * queued or waiting, a partial ring starting, and a dashed ring a wait on checks or a batch.
 */
@Composable
fun TaskMark(status: TaskFacts.Status, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val wait = if (status.outOfReach) null else status.wait
    val mark = status.mark
    val color: Color = when {
        status.outOfReach -> palette.warning
        wait == "checks" || wait == "batch" -> palette.accent
        mark == "working" -> palette.warning
        mark == "starting" -> palette.accent
        mark == "idle" -> palette.ok
        mark == "interrupted" -> palette.danger
        mark == "waiting" -> palette.accent
        mark == "dropped" -> palette.muted
        else -> palette.secondary
    }
    Canvas(modifier.size(12.dp)) {
        scale(size.width / 16f, size.height / 16f, pivot = Offset.Zero) {
            // Inside the scale, every length is in the box's 16 units, as the desktop's mark draws them.
            fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val center = Offset(8f, 8f)
            when (mark) {
                "done" -> drawPath(Path().apply { moveTo(2f, 8f); lineTo(6f, 12f); lineTo(14f, 3f) }, color, style = stroke(1.5f))
                "dropped" -> drawPath(Path().apply { moveTo(3f, 3f); lineTo(13f, 13f); moveTo(13f, 3f); lineTo(3f, 13f) }, color, style = stroke(1.5f))
                else -> {
                    when {
                        mark == "starting" -> {
                            drawCircle(palette.lineStrong, 5f, center, style = Stroke(1.5f))
                            drawArc(palette.accent, -90f, 270f, false, topLeft = Offset(3f, 3f), size = Rect(3f, 3f, 13f, 13f).size, style = Stroke(1.5f))
                        }
                        wait == "batch" -> {
                            for (middle in listOf(0f, 180f)) {
                                drawArc(palette.accent, middle - BATCH_ARC_DEG / 2, BATCH_ARC_DEG, false, topLeft = Offset(2f, 2f),
                                    size = Rect(2f, 2f, 14f, 14f).size, style = Stroke(BATCH_LINE, cap = StrokeCap.Round))
                            }
                            drawCircle(color, 3f, center)
                        }
                        wait != null -> {
                            drawCircle(palette.accent, 6f, center, style = Stroke(1.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.6f, 2.1f))))
                            drawCircle(color, 3f, center)
                        }
                        else -> {
                            if (mark == "working" || mark == "idle" || mark == "interrupted") drawCircle(color, 6f, center)
                            drawCircle(color, 6f, center, style = Stroke(1.2f))
                        }
                    }
                    if (mark == "queued" || mark == "waiting") drawCircle(color, if (mark == "waiting") 3f else 2f, center)
                }
            }
        }
    }
}
