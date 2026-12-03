package com.ainasa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private val THUMB = 7.dp
private val TRACK = 2.dp
private val SIDE = 16.dp

/**
 * thin seek bar like enasa's (platform SeekBar): a 2 dp line, the played part in the text colour,
 * a round thumb. Dragging and tapping report values continuously; [onDone] when the finger lifts.
 */
@Composable
fun ThinSlider(
    value: Float, max: Float, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 40.dp,
    onChange: (Float) -> Unit, onDone: () -> Unit = {},
) {
    val p = pal
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val mx by rememberUpdatedState(max)
    Canvas(
        modifier.fillMaxWidth().height(height).alpha(if (enabled) 1f else 0.4f)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onTap = { o ->
                    val side = SIDE.toPx()
                    change(((o.x - side) / (size.width - 2 * side)).coerceIn(0f, 1f) * mx); done()
                })
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val side = SIDE.toPx()
                fun v(x: Float) = ((x - side) / (size.width - 2 * side)).coerceIn(0f, 1f) * mx
                detectHorizontalDragGestures(
                    onDragStart = { change(v(it.x)) }, onDragEnd = { done() }, onDragCancel = { done() },
                ) { c, _ -> change(v(c.position.x)) }
            },
    ) {
        val side = SIDE.toPx()
        val y = size.height / 2
        val w = size.width - 2 * side
        val f = if (max > 0) (value / max).coerceIn(0f, 1f) else 0f
        val x = side + w * f
        drawLine(p.border, Offset(side, y), Offset(side + w, y), TRACK.toPx(), StrokeCap.Round)
        drawLine(p.text, Offset(side, y), Offset(x, y), TRACK.toPx(), StrokeCap.Round)
        drawCircle(p.text, THUMB.toPx(), Offset(x, y))
    }
}

/** range slider with two thumbs on [steps] + 1 positions (mix editor: 0..10) */
@Composable
fun ThinRangeSlider(lo: Int, hi: Int, steps: Int, modifier: Modifier = Modifier, onChange: (Int, Int) -> Unit) {
    val p = pal
    val change by rememberUpdatedState(onChange)
    val l by rememberUpdatedState(lo)
    val h by rememberUpdatedState(hi)
    var dragging by remember { mutableIntStateOf(-1) }
    Canvas(
        modifier.fillMaxWidth().height(36.dp).pointerInput(steps) {
            val side = SIDE.toPx()
            fun pos(x: Float) = (((x - side) / (size.width - 2 * side)).coerceIn(0f, 1f) * steps).roundToInt()
            detectHorizontalDragGestures(
                onDragStart = { o ->
                    val v = pos(o.x)
                    dragging = when {
                        l == h -> if (v > h || (v == h && h == 0)) 1 else 0
                        v <= l -> 0
                        v >= h -> 1
                        abs(v - l) <= abs(v - h) -> 0
                        else -> 1
                    }
                },
                onDragEnd = { dragging = -1 }, onDragCancel = { dragging = -1 },
            ) { c, _ ->
                val v = pos(c.position.x)
                if (dragging == 0) change(minOf(v, h), h) else if (dragging == 1) change(l, maxOf(v, l))
            }
        }.pointerInput(steps) {
            val side = SIDE.toPx()
            detectTapGestures { o ->
                val v = (((o.x - side) / (size.width - 2 * side)).coerceIn(0f, 1f) * steps).roundToInt()
                if (abs(v - l) <= abs(v - h) && v <= h) change(v, h) else change(l, maxOf(v, l))
            }
        },
    ) {
        val side = SIDE.toPx()
        val y = size.height / 2
        val w = size.width - 2 * side
        val x1 = side + w * lo / steps
        val x2 = side + w * hi / steps
        drawLine(p.border, Offset(side, y), Offset(side + w, y), TRACK.toPx(), StrokeCap.Round)
        for (i in 0..steps) drawCircle(p.border, 1.5.dp.toPx(), Offset(side + w * i / steps, y))
        drawLine(p.text, Offset(x1, y), Offset(x2, y), TRACK.toPx(), StrokeCap.Round)
        drawCircle(p.text, THUMB.toPx(), Offset(x1, y))
        drawCircle(p.text, THUMB.toPx(), Offset(x2, y))
    }
}
