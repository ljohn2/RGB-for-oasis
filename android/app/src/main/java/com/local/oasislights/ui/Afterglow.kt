package com.local.oasislights.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

// At the sides of the arc, vertical motion is ambiguous. Only the handle
// owns vertical drags. Elsewhere the page keeps its normal scroll gesture.
internal fun followsDial(x: Float, y: Float, dx: Float, dy: Float, onHandle: Boolean): Boolean {
    if (!onHandle && abs(dy) >= abs(dx)) return false
    return abs(x * dy - y * dx) > abs(x * dx + y * dy)
}

@Composable
internal fun RoomDial(value: Int, scope: String, tint: Color, onChange: (Int) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    val currentValue by rememberUpdatedState(value)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (LocalDensity.current.fontScale > 1.25f || maxWidth < 264.dp) {
            Column {
                ControlLabel("Brightness · Live", "$value%")
                Text(scope, color = TextSub, fontSize = 13.sp)
                LightSlider("Room brightness", value.toFloat(), 1f..100f) { onChange(it.roundToInt()) }
            }
        } else {
            val height = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
            val small = with(LocalDensity.current) { height.toDp() <= 820.dp }
            val radiusDp = if (small) 86.dp else 106.dp
            val centerY = radiusDp + 18.dp
            val sweep = 260f * (value - 1) / 99f
            Canvas(Modifier.fillMaxWidth().height(radiusDp * 2 + 20.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Room brightness · $scope"
                    stateDescription = "$value percent"
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 1f..100f, 98)
                    setProgress {
                        val next = it.roundToInt().coerceIn(1, 100)
                        if (next != value) latest(next)
                        next != value
                    }
                }
                .pointerInput(radiusDp) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val origin = Offset(size.width / 2f, centerY.toPx())
                        val radius = radiusDp.toPx()
                        val hitBand = 25.dp.toPx()
                        if (abs((down.position - origin).getDistance() - radius) > hitBand) return@awaitEachGesture
                        fun angle(point: Offset): Float {
                            val d = point - origin
                            return (atan2(d.y, d.x) * 180f / PI.toFloat() + 220f) % 360f
                        }
                        val startAngle = angle(down.position)
                        if (startAngle > 260f) return@awaitEachGesture

                        // Wait for tap-up or a ring-following drag past touchSlop so vertical
                        // scrolling starting on the dial is not hijacked.
                        val handleAngle = 260f * (currentValue - 1) / 99f
                        val onHandle = abs(startAngle - handleAngle) * PI / 180 * radius <= 24.dp.toPx()
                        var previous = startAngle
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                            if (change.isConsumed) return@awaitEachGesture
                            if (!change.pressed) {
                                change.consume()
                                latest((1 + startAngle * 99 / 260).roundToInt())
                                return@awaitEachGesture
                            }
                            if ((change.position - down.position).getDistance() >= slop) {
                                // Yield to vertical scroll if finger moved off the dial ring.
                                if (abs((change.position - origin).getDistance() - radius) > hitBand + 8.dp.toPx()) {
                                    return@awaitEachGesture
                                }
                                val start = down.position - origin
                                val delta = change.position - down.position
                                if (!followsDial(start.x, start.y, delta.x, delta.y, onHandle)) return@awaitEachGesture
                                change.consume()
                                val current = angle(change.position)
                                if (abs(current - previous) < 90f) {
                                    previous = current.coerceAtMost(260f)
                                }
                                latest((1 + previous * 99 / 260).roundToInt())
                                break
                            }
                        }

                        drag(down.id) { change ->
                            change.consume()
                            val angle = angle(change.position)
                            // Clamp drags in the gap to the endpoint they came from.
                            if (abs(angle - previous) < 90f) {
                                previous = angle.coerceAtMost(260f)
                                latest((1 + previous * 99 / 260).roundToInt())
                            }
                        }
                    }
                }) {
                val origin = Offset(center.x, centerY.toPx())
                val radius = radiusDp.toPx()
                val start = origin - Offset(radius, radius)
                val bounds = Size(radius * 2, radius * 2)
                val stroke = Stroke(12.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = .42f), Color.Transparent),
                    origin, radius * 1.2f), radius * 1.2f, origin)
                drawArc(Hairline, 140f, 260f, false, start, bounds, style = stroke)
                drawArc(Brush.horizontalGradient(listOf(tint, WarmGold)), 140f, sweep, false, start, bounds, style = stroke)
                val radians = (140f + sweep) * PI.toFloat() / 180f
                val thumb = origin + Offset(cos(radians), sin(radians)) * radius
                drawCircle(CardSurface, 14.dp.toPx(), thumb)
                drawCircle(TextMain, 11.dp.toPx(), thumb)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics {}) {
                Text("$value%", color = TextMain, fontSize = if (small) 42.sp else 50.sp, letterSpacing = (-2).sp)
                Text("Brightness · Live", color = TextMain, fontSize = 14.sp)
            }
            Text(scope, Modifier.align(Alignment.BottomCenter), color = TextSub, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun PowerButton(name: String, on: Boolean, onToggle: () -> Unit) {
    androidx.compose.material3.IconToggleButton(checked = on, onCheckedChange = { onToggle() },
        modifier = Modifier.semantics { contentDescription = "Power for $name" }) {
        Canvas(Modifier.size(38.dp)) {
            val tint = if (on) WarmGold else TextSub
            drawCircle(tint.copy(alpha = .10f))
            val r = 8.dp.toPx()
            drawArc(tint, -55f, 290f, false, center - Offset(r, r), Size(2*r, 2*r),
                style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round))
            drawLine(tint, center - Offset(0f, r*1.15f), center, 1.7.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun NavMark(clock: Boolean, active: Boolean) {
    Canvas(Modifier.size(24.dp)) {
        val tint = if (active) WarmGold else TextSub
        val width = 1.8.dp.toPx()
        fun line(x: Int, y: Int, endX: Int, endY: Int) = drawLine(tint,
            Offset(x.dp.toPx(), y.dp.toPx()), Offset(endX.dp.toPx(), endY.dp.toPx()), width, StrokeCap.Round)
        if (clock) {
            drawCircle(tint, 9.dp.toPx(), style = Stroke(width))
            line(12, 7, 12, 12)
            line(12, 12, 16, 14)
        } else {
            line(4, 15, 8, 4)
            line(8, 4, 16, 4)
            line(16, 4, 20, 15)
            line(20, 15, 4, 15)
            line(12, 15, 12, 21)
            line(8, 21, 16, 21)
        }
    }
}
