package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BubbleKind
import com.example.data.CaptureBuffer
import com.example.data.ConnectionState
import com.example.data.DecimatedChannelTrace
import com.example.data.I2cBubble
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.CoralBadgeBorder
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralTintBg
import com.example.ui.theme.GridLineMajor
import com.example.ui.theme.GridLineMinor
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.PillAmberBg
import com.example.ui.theme.PillAmberBorder
import com.example.ui.theme.PillCyanBg
import com.example.ui.theme.PillCyanBorder
import com.example.ui.theme.PillGreenBg
import com.example.ui.theme.PillGreenBorder
import com.example.ui.theme.PillSlateBg
import com.example.ui.theme.StopRed
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSunken
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs

private enum class DragTarget { NONE, CURSOR_1, CURSOR_2, PAN }

/**
 * Represents a single enabled protocol decoder track rendered inline inside the waveform plot.
 */
data class DecoderTrack(
    val label: String,
    val accentColor: Color,
    val bubbles: List<I2cBubble>
)

/**
 * High-performance O(screenPixels) waveform viewport consuming pre-decimated pixel envelopes.
 * Displays an honest hardware waiting state when no real Pico 2 capture is loaded.
 */
@Composable
fun WaveformViewportCanvas(
    captureBuffer: CaptureBuffer,
    decimatedTraces: List<DecimatedChannelTrace>,
    connectionState: ConnectionState,
    lastError: String?,
    viewportStartUs: Float,
    viewportSpanUs: Float,
    cursor1Us: Float,
    cursor2Us: Float,
    onViewportChange: (startUs: Float, spanUs: Float) -> Unit,
    onMoveCursor1: (Float) -> Unit,
    onMoveCursor2: (Float) -> Unit,
    onDoubleTapReset: () -> Unit,
    onScanUsb: () -> Unit,
    decoderTracks: List<DecoderTrack> = emptyList(),
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val gutterWidth = 58.dp
    val headerBandHeight = 26.dp
    val axisBandHeight = 24.dp

    val latestStart by rememberUpdatedState(viewportStartUs)
    val latestSpan by rememberUpdatedState(viewportSpanUs)
    val latestC1 by rememberUpdatedState(cursor1Us)
    val latestC2 by rememberUpdatedState(cursor2Us)
    val latestOnViewport by rememberUpdatedState(onViewportChange)
    val latestOnC1 by rememberUpdatedState(onMoveCursor1)
    val latestOnC2 by rememberUpdatedState(onMoveCursor2)
    val latestOnReset by rememberUpdatedState(onDoubleTapReset)

    val visibleChannels = captureBuffer.channels.filter { it.enabled }
    val hasDecoderTracks = decoderTracks.isNotEmpty()
    val splitIndex = if (hasDecoderTracks && visibleChannels.size >= 2) 2 else visibleChannels.size
    val topChannels = visibleChannels.take(splitIndex)
    val bottomChannels = visibleChannels.drop(splitIndex)
    val traceMap = decimatedTraces.associateBy { it.channel.id }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(SurfaceSunken)
    ) {
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Left Channel Label Gutter
                Column(
                    modifier = Modifier
                        .width(gutterWidth)
                        .fillMaxHeight()
                        .padding(top = headerBandHeight, bottom = axisBandHeight)
                ) {
                    topChannels.forEach { ch ->
                        ChannelLabelCell(ch.pinLabel, ch.alias, ch.color, Modifier.weight(1f))
                    }
                    decoderTracks.forEach { track ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.68f),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Text(
                                text = track.label,
                                color = track.accentColor,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }
                    }
                    bottomChannels.forEach { ch ->
                        ChannelLabelCell(ch.pinLabel, ch.alias, ch.color, Modifier.weight(1f))
                    }
                    Box(modifier = Modifier.height(26.dp))
                }

                // Interactive Canvas Plot
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { contentDescription = "Multi-channel logic analyzer waveform view" }
                        .testTag("waveform_canvas")
                        .pointerInput(captureBuffer.isEmpty) {
                            if (captureBuffer.isEmpty) return@pointerInput
                            detectTapGestures(onDoubleTap = { latestOnReset() })
                        }
                        .pointerInput(captureBuffer.isEmpty, captureBuffer.durationUs) {
                            if (captureBuffer.isEmpty) return@pointerInput
                            val hitSlopPx = with(density) { 22.dp.toPx() }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                val start0 = latestStart
                                val span0 = latestSpan.coerceAtLeast(1f)
                                val c1X = ((latestC1 - start0) / span0) * widthPx
                                val c2X = ((latestC2 - start0) / span0) * widthPx
                                val d1 = abs(down.position.x - c1X)
                                val d2 = abs(down.position.x - c2X)
                                val inBadge = down.position.y < with(density) { 52.dp.toPx() }

                                var target = when {
                                    d1 <= hitSlopPx && d1 <= d2 && (inBadge || d1 <= hitSlopPx * 0.85f) -> DragTarget.CURSOR_1
                                    d2 <= hitSlopPx && (inBadge || d2 <= hitSlopPx * 0.85f) -> DragTarget.CURSOR_2
                                    else -> DragTarget.PAN
                                }
                                var curStart = start0
                                var curSpan = span0

                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        target = DragTarget.PAN
                                        val zoom = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (zoom != 1f || pan.x != 0f) {
                                            val maxDur = captureBuffer.durationUs.coerceAtLeast(0.1f)
                                            val minSpan = (32f / captureBuffer.sampleRateMsps.coerceAtLeast(1f)).coerceAtLeast(0.08f)
                                            val nextSpan = (curSpan / zoom).coerceIn(minSpan.coerceAtMost(maxDur), maxDur)
                                            val centerUs = curStart + curSpan * 0.5f
                                            curStart = centerUs - nextSpan * 0.5f - (pan.x / widthPx) * nextSpan
                                            curSpan = nextSpan
                                            latestOnViewport(curStart, curSpan)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } else {
                                        val change = event.changes.firstOrNull { it.pressed }
                                        if (change != null) {
                                            val dx = change.position.x - change.previousPosition.x
                                            when (target) {
                                                DragTarget.CURSOR_1 -> {
                                                    latestOnC1(latestStart + (change.position.x / widthPx) * latestSpan)
                                                    change.consume()
                                                }
                                                DragTarget.CURSOR_2 -> {
                                                    latestOnC2(latestStart + (change.position.x / widthPx) * latestSpan)
                                                    change.consume()
                                                }
                                                DragTarget.PAN -> if (dx != 0f) {
                                                    curStart -= (dx / widthPx) * curSpan
                                                    latestOnViewport(curStart, curSpan)
                                                    change.consume()
                                                }
                                                DragTarget.NONE -> Unit
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val topPx = headerBandHeight.toPx()
                    val bottomAxisPx = axisBandHeight.toPx()
                    val deltaBandPx = 26.dp.toPx()
                    val plotBottom = (h - bottomAxisPx - deltaBandPx).coerceAtLeast(topPx + 60f)
                    val plotHeight = (plotBottom - topPx).coerceAtLeast(1f)
                    val spanSafe = viewportSpanUs.coerceAtLeast(0.08f)
                    val viewEndUs = viewportStartUs + spanSafe
                    fun usToX(us: Float): Float = ((us - viewportStartUs) / spanSafe) * w

                    // Grid lines
                    val stepUs = chooseGridStepUs(spanSafe)
                    val firstTick = kotlin.math.floor(viewportStartUs / stepUs) * stepUs
                    var t = firstTick
                    while (t <= viewEndUs + stepUs * 0.01f) {
                        val x = usToX(t)
                        if (x >= -2f && x <= w + 2f) {
                            drawLine(GridLineMajor, Offset(x, topPx), Offset(x, plotBottom + deltaBandPx), 0.8.dp.toPx())
                            val mx = usToX(t + stepUs * 0.5f)
                            if (mx in 0f..w) {
                                drawLine(GridLineMinor, Offset(mx, topPx), Offset(mx, plotBottom), 0.5.dp.toPx())
                            }
                        }
                        t += stepUs
                    }

                    val decoderWeightEach = 0.68f
                    val totalWeight = (topChannels.size + decoderTracks.size * decoderWeightEach + bottomChannels.size).coerceAtLeast(1f)
                    var curY = topPx

                    clipRect(0f, topPx, w, plotBottom) {
                        topChannels.forEach { ch ->
                            val rowH = plotHeight * (1f / totalWeight)
                            traceMap[ch.id]?.let { trace -> drawDecimatedTrace(trace, curY, rowH) }
                            curY += rowH
                            drawLine(GridLineMinor, Offset(0f, curY), Offset(w, curY), 0.6.dp.toPx())
                        }

                        decoderTracks.forEach { track ->
                            val decoderH = plotHeight * (decoderWeightEach / totalWeight)
                            if (track.bubbles.isNotEmpty()) {
                                drawProtocolDecoderTrack(
                                    track = track,
                                    usToX = ::usToX,
                                    rowTop = curY,
                                    rowHeight = decoderH,
                                    canvasWidth = w,
                                    textMeasurer = textMeasurer
                                )
                            } else {
                                val midY = curY + decoderH * 0.5f
                                drawLine(track.accentColor.copy(alpha = 0.25f), Offset(0f, midY), Offset(w, midY), 0.8.dp.toPx())
                                if (!captureBuffer.isEmpty) {
                                    val emptyLayout = textMeasurer.measure(
                                        "no frames",
                                        TextStyle(
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 8.5.sp,
                                            color = TextMuted
                                        ),
                                        maxLines = 1
                                    )
                                    val ex = ((w - emptyLayout.size.width) * 0.5f).coerceAtLeast(8.dp.toPx())
                                    val ey = midY - emptyLayout.size.height * 0.5f
                                    drawRoundRect(
                                        SurfaceSunken,
                                        Offset(ex - 4.dp.toPx(), ey - 1.dp.toPx()),
                                        Size(emptyLayout.size.width + 8.dp.toPx(), emptyLayout.size.height + 2.dp.toPx()),
                                        CornerRadius(3.dp.toPx())
                                    )
                                    drawText(emptyLayout, topLeft = Offset(ex, ey))
                                }
                            }
                            curY += decoderH
                            drawLine(GridLineMinor, Offset(0f, curY), Offset(w, curY), 0.6.dp.toPx())
                        }

                        bottomChannels.forEachIndexed { idx, ch ->
                            val rowH = plotHeight * (1f / totalWeight)
                            traceMap[ch.id]?.let { trace -> drawDecimatedTrace(trace, curY, rowH) }
                            curY += rowH
                            if (idx < bottomChannels.lastIndex) {
                                drawLine(GridLineMinor, Offset(0f, curY), Offset(w, curY), 0.6.dp.toPx())
                            }
                        }
                    }

                    drawLine(GridLineMajor, Offset(0f, plotBottom), Offset(w, plotBottom), 0.9.dp.toPx())

                    // Draw cursors & ΔT bar only when real capture data exists
                    if (!captureBuffer.isEmpty) {
                        val x1 = usToX(cursor1Us)
                        val x2 = usToX(cursor2Us)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
                        val arrowY = plotBottom + deltaBandPx * 0.52f

                        if (x1 in -12f..(w + 12f)) {
                            drawLine(CoralPrimary.copy(alpha = 0.9f), Offset(x1, topPx), Offset(x1, arrowY + 8.dp.toPx()), 1.1.dp.toPx(), pathEffect = dash)
                            drawCursorBadge(x1, topPx, "1", textMeasurer)
                        }
                        if (x2 in -12f..(w + 12f)) {
                            drawLine(CoralPrimary.copy(alpha = 0.9f), Offset(x2, topPx), Offset(x2, arrowY + 8.dp.toPx()), 1.1.dp.toPx(), pathEffect = dash)
                            drawCursorBadge(x2, topPx, "2", textMeasurer)
                        }

                        val lx = minOf(x1, x2).coerceIn(0f, w)
                        val rx = maxOf(x1, x2).coerceIn(0f, w)
                        if (rx - lx > 28.dp.toPx()) {
                            drawLine(CoralPrimary, Offset(lx + 2.dp.toPx(), arrowY), Offset(rx - 2.dp.toPx(), arrowY), 1.2.dp.toPx())
                            drawArrowHead(lx + 2.dp.toPx(), arrowY, true, CoralPrimary)
                            drawArrowHead(rx - 2.dp.toPx(), arrowY, false, CoralPrimary)

                            val deltaUs = abs(cursor2Us - cursor1Us)
                            val freqKhz = if (deltaUs > 0.001f) 1000f / deltaUs else 0f
                            val label = String.format(Locale.US, "ΔT: %.1f uS (%.2f kHz)", deltaUs, freqKhz)
                            val layout = textMeasurer.measure(
                                label,
                                TextStyle(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Medium, fontSize = 9.5.sp, fontFeatureSettings = "tnum", color = TextPrimary)
                            )
                            val pw = layout.size.width + 14.dp.toPx()
                            val ph = layout.size.height + 6.dp.toPx()
                            val mx = ((lx + rx) * 0.5f).coerceIn(pw * 0.5f + 2f, (w - pw * 0.5f - 2f).coerceAtLeast(pw * 0.5f + 2f))
                            drawRoundRect(SurfaceSlate, Offset(mx - pw * 0.5f, arrowY - ph * 0.5f), Size(pw, ph), CornerRadius(5.dp.toPx()))
                            drawRoundRect(GridLineMajor, Offset(mx - pw * 0.5f, arrowY - ph * 0.5f), Size(pw, ph), CornerRadius(5.dp.toPx()), style = Stroke(0.8.dp.toPx()))
                            drawText(layout, topLeft = Offset(mx - layout.size.width * 0.5f, arrowY - layout.size.height * 0.5f))
                        }

                        // Time axis ticks
                        val axisY = h - bottomAxisPx * 0.85f
                        var lt = firstTick
                        while (lt <= viewEndUs + stepUs * 0.01f) {
                            val x = usToX(lt)
                            if (x in 2f..(w - 4f)) {
                                val m = textMeasurer.measure(
                                    formatAxisTime(lt),
                                    TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, fontFeatureSettings = "tnum", color = TextSecondary)
                                )
                                drawText(m, topLeft = Offset((x - m.size.width * 0.5f).coerceIn(0f, (w - m.size.width).coerceAtLeast(0f)), axisY))
                            }
                            lt += stepUs
                        }
                    }
                }
            }

            // Honest empty-state overlay when no real capture has been read yet
            if (captureBuffer.isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = gutterWidth, end = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceSlate.copy(alpha = 0.94f))
                            .border(1.dp, BorderStroke, RoundedCornerShape(14.dp))
                            .padding(horizontal = 20.dp, vertical = 18.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Usb,
                            contentDescription = null,
                            tint = if (connectionState == ConnectionState.ERROR) StopRed else CoralPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = when (connectionState) {
                                ConnectionState.DISCONNECTED -> "No Pico 2 Connected"
                                ConnectionState.PERMISSION_REQUIRED -> "USB Permission Needed"
                                ConnectionState.CONNECTING -> "Handshaking with RP2350…"
                                ConnectionState.CONNECTED -> "Ready to Capture"
                                ConnectionState.CAPTURING -> "Waiting for Trigger…"
                                ConnectionState.TRANSFERRING -> "Reading SRAM Buffer…"
                                ConnectionState.ERROR -> "USB Connection Error"
                            },
                            color = TextPrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = lastError ?: when (connectionState) {
                                ConnectionState.CONNECTED -> "Tap RUN CAPTURE to read real samples from RP2350 SRAM."
                                else -> "Attach Raspberry Pi Pico 2 (gusmanb firmware) via USB OTG cable."
                            },
                            color = TextSecondary,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        if (connectionState == ConnectionState.DISCONNECTED ||
                            connectionState == ConnectionState.ERROR ||
                            connectionState == ConnectionState.PERMISSION_REQUIRED
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CoralTintBg)
                                    .border(1.dp, CoralBadgeBorder, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onScanUsb)
                                    .padding(horizontal = 16.dp)
                                    .testTag("empty_scan_usb_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Scan USB OTG",
                                    color = CoralPrimary,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
    }
}

@Composable
private fun ChannelLabelCell(pin: String, alias: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(end = 8.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = pin, color = color, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 14.sp, maxLines = 1)
        Text(text = alias, color = TextMuted, fontFamily = InterFontFamily, fontSize = 8.5.sp, lineHeight = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Draws a pre-decimated pixel-column min-max envelope (O(columns), max ~680 steps).
 */
private fun DrawScope.drawDecimatedTrace(
    trace: DecimatedChannelTrace,
    rowTop: Float,
    rowHeight: Float
) {
    val cols = trace.columnCount
    if (cols <= 0) return
    val highY = rowTop + rowHeight * 0.24f
    val lowY = rowTop + rowHeight * 0.78f
    val colW = size.width / cols
    val strokeW = 1.05.dp.toPx()
    val color = trace.channel.color

    var prevExitY = if (trace.exitLevel[0].toInt() != 0) highY else lowY
    for (c in 0 until cols) {
        val x = c * colW
        val lo = trace.minLevel[c].toInt()
        val hi = trace.maxLevel[c].toInt()
        if (lo != hi) {
            // Multiple transitions inside this pixel column: draw full vertical envelope bar
            drawLine(color, Offset(x, highY), Offset(x, lowY), strokeW, cap = StrokeCap.Butt)
            prevExitY = if (trace.exitLevel[c].toInt() != 0) highY else lowY
        } else {
            val y = if (hi != 0) highY else lowY
            if (c > 0 && prevExitY != y) {
                drawLine(color, Offset(x, prevExitY), Offset(x, y), strokeW, cap = StrokeCap.Butt)
            }
            drawLine(color, Offset(x, y), Offset(x + colW + 0.5f, y), strokeW, cap = StrokeCap.Butt)
            prevExitY = y
        }
    }
}

private fun DrawScope.drawProtocolDecoderTrack(
    track: DecoderTrack,
    usToX: (Float) -> Float,
    rowTop: Float,
    rowHeight: Float,
    canvasWidth: Float,
    textMeasurer: TextMeasurer
) {
    val midY = rowTop + rowHeight * 0.5f
    val pillH = (rowHeight * 0.68f).coerceIn(17.dp.toPx(), 24.dp.toPx())
    val pillTop = midY - pillH * 0.5f
    val corner = 4.5.dp.toPx()
    val isI2c = track.label.equals("I2C", ignoreCase = true)
    drawLine(track.accentColor.copy(alpha = 0.35f), Offset(0f, midY), Offset(canvasWidth, midY), 1.dp.toPx())

    track.bubbles.forEach { bubble ->
        val x1 = usToX(bubble.startUs)
        val x2 = usToX(bubble.endUs)
        if (x2 < -10f || x1 > canvasWidth + 10f) return@forEach
        val bw = (x2 - x1).coerceAtLeast(18.dp.toPx())
        val (bg, border, textColor) = if (isI2c) {
            when (bubble.kind) {
                BubbleKind.START_STOP -> Triple(PillSlateBg, PillCyanBorder.copy(alpha = 0.7f), ChannelCyan)
                BubbleKind.ADDRESS -> Triple(PillCyanBg, PillCyanBorder, TextPrimary)
                BubbleKind.DATA -> Triple(PillAmberBg, PillAmberBorder, Color(0xFFFDE68A))
                BubbleKind.ACK -> Triple(PillGreenBg, PillGreenBorder.copy(alpha = 0.85f), Color(0xFFA7F3D0))
                BubbleKind.NACK -> Triple(Color(0x28FF5252), StopRed.copy(alpha = 0.9f), Color(0xFFFFB4B4))
            }
        } else {
            val isAlt = bubble.kind == BubbleKind.ADDRESS
            Triple(
                track.accentColor.copy(alpha = if (isAlt) 0.28f else 0.14f),
                track.accentColor.copy(alpha = if (isAlt) 0.92f else 0.68f),
                TextPrimary
            )
        }
        drawRoundRect(bg, Offset(x1, pillTop), Size(bw, pillH), CornerRadius(corner))
        drawRoundRect(border, Offset(x1, pillTop), Size(bw, pillH), CornerRadius(corner), style = Stroke(0.9.dp.toPx()))

        val measured = textMeasurer.measure(
            bubble.label,
            TextStyle(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 7.6.sp, fontFeatureSettings = "tnum", color = textColor),
            maxLines = 1
        )
        if (measured.size.width <= bw + 2.dp.toPx()) {
            drawText(measured, topLeft = Offset(x1 + (bw - measured.size.width) * 0.5f, midY - measured.size.height * 0.5f))
        }
    }
}

private fun DrawScope.drawCursorBadge(centerX: Float, topPx: Float, label: String, textMeasurer: TextMeasurer) {
    val sz = 19.dp.toPx()
    val top = (topPx - sz - 3.dp.toPx()).coerceAtLeast(1f)
    drawRoundRect(CoralPrimary, Offset(centerX - sz * 0.5f, top), Size(sz, sz), CornerRadius(4.dp.toPx()))
    val tri = Path().apply {
        moveTo(centerX - 3.dp.toPx(), top + sz - 0.5f)
        lineTo(centerX + 3.dp.toPx(), top + sz - 0.5f)
        lineTo(centerX, top + sz + 3.dp.toPx())
        close()
    }
    drawPath(tri, CoralPrimary)
    val m = textMeasurer.measure(label, TextStyle(fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = Color.White))
    drawText(m, topLeft = Offset(centerX - m.size.width * 0.5f, top + (sz - m.size.height) * 0.5f))
}

private fun DrawScope.drawArrowHead(tipX: Float, centerY: Float, pointingLeft: Boolean, color: Color) {
    val len = 5.5.dp.toPx()
    val hh = 3.2.dp.toPx()
    val dir = if (pointingLeft) 1f else -1f
    val path = Path().apply {
        moveTo(tipX, centerY)
        lineTo(tipX + dir * len, centerY - hh)
        lineTo(tipX + dir * len, centerY + hh)
        close()
    }
    drawPath(path, color)
}

private fun chooseGridStepUs(spanUs: Float): Float = when {
    spanUs <= 0.4f -> 0.1f
    spanUs <= 1.2f -> 0.25f
    spanUs <= 2.8f -> 0.5f
    spanUs <= 6f -> 1f
    spanUs <= 20f -> 2f
    spanUs <= 75f -> 10f
    spanUs <= 160f -> 25f
    spanUs <= 360f -> 50f
    spanUs <= 900f -> 100f
    else -> (spanUs / 5f).toInt().coerceAtLeast(100).toFloat()
}

private fun formatAxisTime(us: Float): String = when {
    abs(us) < 0.001f -> "0.0 uS"
    us < 10f -> String.format(Locale.US, "%.2f uS", us)
    us < 100f -> String.format(Locale.US, "%.1f uS", us)
    else -> String.format(Locale.US, "%.0f uS", us)
}
