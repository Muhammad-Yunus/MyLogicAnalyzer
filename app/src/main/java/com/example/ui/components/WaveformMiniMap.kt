package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CaptureBuffer
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralTintBg
import com.example.ui.theme.GridLineMinor
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.SurfaceSunken
import com.example.ui.theme.TextMuted

/**
 * Full-buffer compressed overview mini-map operating directly on primitive `IntArray` packed samples.
 * Renders min-max vertical envelopes per column in O(pixelWidth) with zero allocations.
 */
@Composable
fun WaveformMiniMap(
    captureBuffer: CaptureBuffer,
    viewportStartUs: Float,
    viewportSpanUs: Float,
    onViewportStartChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(6.dp)
    val latestSpan by rememberUpdatedState(viewportSpanUs)
    val latestOnChange by rememberUpdatedState(onViewportStartChange)
    val fullDuration = captureBuffer.durationUs

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(SurfaceSunken)
            .border(1.dp, BorderStroke, shape)
            .semantics { contentDescription = "Waveform overview mini-map" }
            .testTag("waveform_minimap"),
        contentAlignment = Alignment.Center
    ) {
        if (captureBuffer.isEmpty || fullDuration <= 0f) {
            Text(
                text = "NO BUFFER LOADED • 0 B",
                style = MonoStyles.readoutSmall.copy(color = TextMuted, fontSize = 10.sp)
            )
            return@Box
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(fullDuration) {
                    detectTapGestures { pos ->
                        val fraction = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestOnChange(fraction * fullDuration - latestSpan / 2f)
                    }
                }
                .pointerInput(fullDuration) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestOnChange(fraction * fullDuration - latestSpan / 2f)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val enabledChannels = captureBuffer.channels.filter { it.enabled }
            val samples = captureBuffer.packedSamples
            val sampleCount = samples.size
            if (enabledChannels.isEmpty() || sampleCount == 0) return@Canvas

            val rowHeight = h / enabledChannels.size
            for (i in 1 until enabledChannels.size) {
                val y = i * rowHeight
                drawLine(GridLineMinor, Offset(0f, y), Offset(w, y), strokeWidth = 0.75.dp.toPx())
            }

            // O(pixelWidth) envelope pass — fast even for 131k samples
            val colCount = w.toInt().coerceIn(64, 480)
            val colW = w / colCount
            val strokeW = 1.dp.toPx()

            enabledChannels.forEachIndexed { idx, channel ->
                val mask = 1 shl channel.bitIndex
                val topY = idx * rowHeight + rowHeight * 0.22f
                val bottomY = (idx + 1) * rowHeight - rowHeight * 0.22f
                val color = channel.color.copy(alpha = 0.82f)

                var prevExitY = topY
                for (c in 0 until colCount) {
                    val sStart = ((c.toLong() * sampleCount) / colCount).toInt().coerceIn(0, sampleCount - 1)
                    val sEnd = ((((c + 1).toLong() * sampleCount) / colCount).toInt() - 1)
                        .coerceIn(sStart, sampleCount - 1)

                    var has0 = false
                    var has1 = false
                    for (i in sStart..sEnd) {
                        if ((samples[i] and mask) != 0) has1 = true else has0 = true
                        if (has0 && has1) break
                    }
                    val x = c * colW
                    if (has0 && has1) {
                        drawLine(color, Offset(x, topY), Offset(x, bottomY), strokeW)
                        prevExitY = if ((samples[sEnd] and mask) != 0) topY else bottomY
                    } else {
                        val y = if (has1) topY else bottomY
                        if (c > 0 && prevExitY != y) {
                            drawLine(color, Offset(x, prevExitY), Offset(x, y), strokeW)
                        }
                        drawLine(color, Offset(x, y), Offset(x + colW, y), strokeW)
                        prevExitY = y
                    }
                }
            }

            // Active viewport overlay box
            val rectLeft = ((viewportStartUs / fullDuration) * w).coerceIn(0f, w)
            val rectWidth = ((viewportSpanUs / fullDuration) * w).coerceIn(8f, w - rectLeft)
            drawRoundRect(
                color = CoralTintBg,
                topLeft = Offset(rectLeft, 1.dp.toPx()),
                size = Size(rectWidth, h - 2.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawRoundRect(
                color = CoralPrimary,
                topLeft = Offset(rectLeft, 1.dp.toPx()),
                size = Size(rectWidth, h - 2.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx())
            )
            val hr = 3.dp.toPx()
            drawCircle(CoralPrimary, hr, Offset(rectLeft, h * 0.5f))
            drawCircle(CoralPrimary, hr, Offset(rectLeft + rectWidth, h * 0.5f))
        }
    }
}
