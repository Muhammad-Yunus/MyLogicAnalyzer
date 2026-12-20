package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ConnectionState
import com.example.data.LogicAnalyzerUiState
import com.example.ui.components.DecoderTrack
import com.example.ui.components.WaveformMiniMap
import com.example.ui.components.WaveformViewportCanvas
import com.example.ui.theme.AutoGreen
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.ChannelGreen
import com.example.ui.theme.ChannelMagenta
import com.example.ui.theme.ChannelTeal
import com.example.ui.theme.CoralBadgeBorder
import com.example.ui.theme.CoralEnd
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralStart
import com.example.ui.theme.CoralTintBg
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.StopRed
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSlateElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

/**
 * Screen 1: Capture & Waveform View — strictly real hardware state (zero fake badges/data).
 */
@Composable
fun WaveformScreen(
    uiState: LogicAnalyzerUiState,
    onRunCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onToggleAuto: () -> Unit,
    onScanUsb: () -> Unit,
    onOpenTriggerConfig: () -> Unit,
    onOpenDecoderTab: () -> Unit = {},
    onToggleSampleRateMenu: (Boolean) -> Unit,
    onSelectSampleRate: (Int) -> Unit,
    onViewportChange: (startUs: Float, spanUs: Float) -> Unit,
    onMoveCursor1: (Float) -> Unit,
    onMoveCursor2: (Float) -> Unit,
    onResetViewport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buffer = uiState.captureBuffer
    val trig = uiState.triggerConfig
    val proto = uiState.protocolConfig
    val maxStdMsps = ((uiState.deviceInfo?.maxFrequencyHz ?: 200_000_000L) / 1_000_000L).toInt()
    val isBlastRate = uiState.sampleRateMsps > maxStdMsps
    val decoderTracks = buildList {
        if (proto.i2c.enabled) add(DecoderTrack("I2C", ChannelCyan, buffer.i2cBubbles))
        if (proto.uart.enabled) add(DecoderTrack("UART", ChannelMagenta, buffer.uartBubbles))
        if (proto.spi.enabled) add(DecoderTrack("SPI", ChannelGreen, buffer.spiBubbles))
        if (proto.i2s.enabled) add(DecoderTrack("I2S", ChannelTeal, buffer.i2sBubbles))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundCharcoal)
            .padding(horizontal = 14.dp)
            .padding(top = 14.dp, bottom = 10.dp)
    ) {
        // 1. Top Header with REAL USB connection badge & link indicator
        WaveformHeader(
            sampleRateMsps = uiState.sampleRateMsps,
            pointsLabel = buffer.totalPointsLabel,
            connectionState = uiState.connectionState,
            deviceName = uiState.deviceInfo?.name,
            onBadgeClick = onScanUsb
        )

        // Slim live USB transfer progress strip during SRAM readback
        if (uiState.isCapturing || uiState.transferStatusText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LinearProgressIndicator(
                    progress = { uiState.transferProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = CoralPrimary,
                    trackColor = BorderStroke
                )
                Text(
                    text = uiState.transferStatusText ?: "${(uiState.transferProgress * 100).toInt()}%",
                    style = MonoStyles.readoutSmall.copy(color = CoralPrimary, fontSize = 10.sp),
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Real Buffer Overview Mini-Map
        WaveformMiniMap(
            captureBuffer = buffer,
            viewportStartUs = uiState.viewportStartUs,
            viewportSpanUs = uiState.viewportSpanUs,
            onViewportStartChange = { newStart ->
                onViewportChange(newStart, uiState.viewportSpanUs)
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 3. High-Performance Decimated Waveform Canvas
        WaveformViewportCanvas(
            captureBuffer = buffer,
            decimatedTraces = uiState.decimatedTraces,
            connectionState = uiState.connectionState,
            lastError = uiState.lastError,
            viewportStartUs = uiState.viewportStartUs,
            viewportSpanUs = uiState.viewportSpanUs,
            cursor1Us = uiState.cursor1Us,
            cursor2Us = uiState.cursor2Us,
            onViewportChange = onViewportChange,
            onMoveCursor1 = onMoveCursor1,
            onMoveCursor2 = onMoveCursor2,
            onDoubleTapReset = onResetViewport,
            onScanUsb = onScanUsb,
            decoderTracks = decoderTracks,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        if (decoderTracks.isNotEmpty() && !buffer.isEmpty) {
            Spacer(modifier = Modifier.height(6.dp))
            val summaryParts = buildList {
                if (proto.i2c.enabled && buffer.i2cPackets.isNotEmpty()) {
                    add("I2C: ${buffer.i2cPackets.size} ev")
                }
                if (proto.uart.enabled && buffer.uartPreview != null) {
                    val u = buffer.uartPreview
                    add("UART: ${u.byteCount} B • \"${u.asciiText.take(12)}\"")
                }
                if (proto.spi.enabled && buffer.spiPreview != null) {
                    val s = buffer.spiPreview
                    add("SPI: ${s.byteCount} B • ${s.hexPreview.take(14)}")
                }
                if (proto.i2s.enabled && buffer.i2sPreview != null) {
                    val a = buffer.i2sPreview
                    val fsText = a.estimatedFsHz?.let { hz ->
                        if (hz >= 1000f) String.format(Locale.US, " • %.1f kHz", hz / 1000f)
                        else String.format(Locale.US, " • %.0f Hz", hz)
                    } ?: ""
                    add("I2S: ${a.sampleCount} W$fsText")
                }
            }
            val summaryText = if (summaryParts.isNotEmpty()) {
                summaryParts.joinToString("  |  ")
            } else {
                "No decoded frames • tap to configure"
            }
            val summaryAccent = when {
                summaryParts.isEmpty() -> ChannelAmber
                proto.i2s.enabled && buffer.i2sPreview != null -> ChannelTeal
                proto.spi.enabled && buffer.spiPreview != null -> ChannelGreen
                proto.uart.enabled && buffer.uartPreview != null -> ChannelMagenta
                else -> ChannelCyan
            }
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = SurfaceSlate,
                border = androidx.compose.foundation.BorderStroke(1.dp, summaryAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .clickable(onClick = onOpenDecoderTab)
                    .semantics { contentDescription = "Open decoded protocol payloads" }
                    .testTag("decoded_summary_strip")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = summaryText,
                        style = MonoStyles.readoutSmall.copy(
                            color = if (summaryParts.isNotEmpty()) TextPrimary else ChannelAmber,
                            fontSize = 11.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "View ›",
                        style = MonoStyles.readoutSmall.copy(
                            color = summaryAccent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 4. Trigger & Sample Rate Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceSlate,
                border = androidx.compose.foundation.BorderStroke(1.dp, BorderStroke),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenTriggerConfig)
                    .semantics { contentDescription = "Open trigger configuration" }
                    .testTag("trigger_summary_pill")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val triggerLabel = if (trig.mode == com.example.data.TriggerMode.EDGE) {
                        val ch = uiState.channelById(trig.edgeChannelId)
                        val pinText = ch?.let { "${it.pinLabel}(${it.alias})" } ?: com.example.data.CaptureBuffer.gpioToChannelLabel(trig.edgeChannelId)
                        "$pinText ${trig.edgeType.symbol} Edge"
                    } else {
                        val setBits = trig.patternBits.count { (id, bit) ->
                            bit != com.example.data.PatternBit.DONT_CARE && uiState.activeModeChannels.any { it.id == id }
                        }
                        "${trig.mode.label} ($setBits bit)"
                    }
                    val triggerText = buildAnnotatedString {
                        withStyle(SpanStyle(color = TextSecondary, fontFamily = InterFontFamily)) {
                            append("Trigger: ")
                        }
                        withStyle(SpanStyle(color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)) {
                            append(triggerLabel)
                        }
                        withStyle(SpanStyle(color = TextMuted)) { append("  •  ") }
                        withStyle(SpanStyle(color = TextSecondary, fontFamily = InterFontFamily)) {
                            append("Pre: ")
                        }
                        withStyle(SpanStyle(color = TextPrimary, fontFamily = JetBrainsMonoFamily, fontFeatureSettings = "tnum")) {
                            append(if (isBlastRate) "0% (Blast)" else "${trig.preTriggerPercent}%")
                        }
                    }
                    Text(text = triggerText, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Box {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceSlate,
                    border = androidx.compose.foundation.BorderStroke(1.dp, BorderStroke),
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleSampleRateMenu(true) }
                        .semantics { contentDescription = "Select sample rate" }
                        .testTag("sample_rate_dropdown")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${uiState.sampleRateMsps} MS/s",
                            style = MonoStyles.readout.copy(fontSize = 12.5.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }

                DropdownMenu(
                    expanded = uiState.showSampleRateMenu,
                    onDismissRequest = { onToggleSampleRateMenu(false) },
                    modifier = Modifier
                        .background(SurfaceSlateElevated)
                        .border(1.dp, BorderStroke, RoundedCornerShape(8.dp))
                ) {
                    val maxBlastMsps = ((uiState.deviceInfo?.blastFrequencyHz ?: 400_000_000L) / 1_000_000L).toInt()
                    uiState.availableSampleRatesMsps
                        .filter { it <= maxOf(maxStdMsps, maxBlastMsps) }
                        .forEach { rate ->
                            val isSelected = rate == uiState.sampleRateMsps
                            val label = if (rate > maxStdMsps) "$rate MS/s (Blast)" else "$rate MS/s"
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        style = MonoStyles.readout.copy(
                                            color = if (isSelected) CoralPrimary else TextPrimary,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    )
                                },
                                onClick = { onSelectSampleRate(rate) }
                            )
                        }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 5. Action Controls Row
        val canCapture = uiState.isHardwareConnected
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1.38f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (canCapture) {
                            Brush.horizontalGradient(listOf(CoralStart, CoralEnd))
                        } else {
                            Brush.horizontalGradient(listOf(Color(0xFF4A3330), Color(0xFF3E2B29)))
                        }
                    )
                    .clickable(onClick = onRunCapture)
                    .testTag("run_capture_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    if (uiState.isCapturing) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, null, tint = if (canCapture) Color.White else TextSecondary, modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = stringResource(R.string.action_run_capture),
                        color = if (canCapture) Color.White else TextSecondary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        letterSpacing = 0.2.sp,
                        maxLines = 1
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(11.dp),
                color = SurfaceSlate,
                border = androidx.compose.foundation.BorderStroke(1.dp, BorderStroke),
                modifier = Modifier
                    .weight(0.92f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable(onClick = onStopCapture)
                    .testTag("stop_capture_button")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Box(modifier = Modifier.size(11.dp).background(StopRed, RoundedCornerShape(2.dp)))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_stop), color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                }
            }

            val autoBorder by animateColorAsState(
                if (uiState.autoTrigger) AutoGreen.copy(alpha = 0.7f) else BorderStroke,
                label = "autoBorder"
            )
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (uiState.autoTrigger) Color(0x184ADE80) else SurfaceSlate,
                border = androidx.compose.foundation.BorderStroke(1.dp, autoBorder),
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable(onClick = onToggleAuto)
                    .testTag("auto_toggle_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .background(if (uiState.autoTrigger) AutoGreen.copy(alpha = 0.25f) else SurfaceSlateElevated, CircleShape)
                            .border(1.2.dp, if (uiState.autoTrigger) AutoGreen else TextMuted, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (uiState.autoTrigger) {
                            Box(modifier = Modifier.size(7.dp).background(AutoGreen, CircleShape))
                        }
                    }
                    Text(
                        text = stringResource(R.string.action_auto),
                        color = if (uiState.autoTrigger) TextPrimary else TextSecondary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 6. Real Cursor Readout Footer Strip
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = SurfaceSlate,
            border = androidx.compose.foundation.BorderStroke(1.dp, BorderStroke),
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .testTag("cursor_footer_readout")
        ) {
            Text(
                text = if (buffer.isEmpty) {
                    "ΔT: --  |  T1: --  |  T2: --"
                } else {
                    String.format(
                        Locale.US,
                        "ΔT: %.1f uS  |  T1: %.1f uS  |  T2: %.1f uS",
                        uiState.deltaTimeUs,
                        uiState.cursor1Us,
                        uiState.cursor2Us
                    )
                },
                style = MonoStyles.readout.copy(fontSize = 12.sp, color = TextPrimary.copy(alpha = 0.92f)),
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun WaveformHeader(
    sampleRateMsps: Int,
    pointsLabel: String,
    connectionState: ConnectionState,
    deviceName: String?,
    onBadgeClick: () -> Unit
) {
    val (badgeColor, badgeBg, badgeBorder) = when (connectionState) {
        ConnectionState.CONNECTED, ConnectionState.CAPTURING, ConnectionState.TRANSFERRING ->
            Triple(CoralPrimary, CoralTintBg, CoralBadgeBorder)
        ConnectionState.CONNECTING, ConnectionState.PERMISSION_REQUIRED ->
            Triple(ChannelAmber, Color(0x22FACC15), Color(0x88FACC15))
        ConnectionState.ERROR ->
            Triple(StopRed, Color(0x22FF5252), Color(0x88FF5252))
        ConnectionState.DISCONNECTED ->
            Triple(TextSecondary, SurfaceSlate, BorderStroke)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.app_name),
                color = TextPrimary,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = when (connectionState) {
                    ConnectionState.CONNECTED, ConnectionState.CAPTURING, ConnectionState.TRANSFERRING ->
                        "${deviceName ?: "Pico 2"} • USB OTG Active"
                    ConnectionState.CONNECTING -> "Handshaking via USB CDC…"
                    ConnectionState.PERMISSION_REQUIRED -> "Awaiting USB OTG permission"
                    ConnectionState.ERROR -> "USB Error • tap badge to retry"
                    ConnectionState.DISCONNECTED -> "No USB OTG device detected"
                },
                color = TextSecondary,
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = badgeBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, badgeBorder),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onBadgeClick)
                    .testTag("connected_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).background(badgeColor, CircleShape))
                    Text(
                        text = connectionState.badgeLabel,
                        color = badgeColor,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "$sampleRateMsps MS/s • $pointsLabel",
                style = MonoStyles.readoutSmall.copy(fontSize = 11.sp, color = TextSecondary),
                maxLines = 1
            )
        }
    }
}
