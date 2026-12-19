package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke as ComposeBorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DecodedPacket
import com.example.data.LogicAnalyzerUiState
import com.example.data.PatternBit
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.ChannelGreen
import com.example.ui.theme.ChannelMagenta
import com.example.ui.theme.CoralEnd
import com.example.ui.theme.CoralGlowOuter
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralStart
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.PillAmberBg
import com.example.ui.theme.PillAmberBorder
import com.example.ui.theme.PillCyanBg
import com.example.ui.theme.PillCyanBorder
import com.example.ui.theme.PillGreenBg
import com.example.ui.theme.PillGreenBorder
import com.example.ui.theme.PillMagentaBg
import com.example.ui.theme.PillMagentaBorder
import com.example.ui.theme.SurfacePacketSelected
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

/**
 * Screen 2: Protocol Decoder & Trigger Config
 * Displays strictly REAL decoded I2C, UART, and SPI output from [ProtocolDecoderEngine].
 */
@Composable
fun ProtocolDecoderScreen(
    uiState: LogicAnalyzerUiState,
    onToggleLiveStream: () -> Unit,
    onPacketTap: (DecodedPacket) -> Unit,
    onCyclePatternBit: (Int) -> Unit,
    onOpenExportSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buffer = uiState.captureBuffer
    val patternBits = uiState.triggerConfig.patternBits

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundCharcoal)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BackgroundCharcoal)
                .padding(horizontal = 16.dp)
                .padding(top = 18.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.title_protocol_decoder),
                    color = TextPrimary,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    lineHeight = 26.sp,
                    letterSpacing = (-0.3).sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.subtitle_protocol_decoder),
                    color = TextSecondary,
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp
                )
            }
            LiveSignalButton(
                isStreaming = uiState.isLiveStreaming,
                enabled = uiState.isHardwareConnected,
                onClick = onToggleLiveStream
            )
        }

        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // I2C Bus Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, BorderStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("I2C Bus (GP2/GP3)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                        Text("${uiState.i2cClockKhz} kHz", style = MonoStyles.tableValue.copy(color = TextPrimary, fontWeight = FontWeight.SemiBold))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Address: 7-bit Hex • ${buffer.decodedPackets.size} decoded event(s)",
                        color = TextSecondary,
                        fontFamily = InterFontFamily,
                        fontSize = 12.5.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PinMappingChip("SCL: GP2", PillCyanBg, PillCyanBorder, ChannelCyan)
                        PinMappingChip("SDA: GP3", PillAmberBg, PillAmberBorder, ChannelAmber)
                    }
                }
            }

            // Real Decoded Packet Rows (or honest empty card)
            if (buffer.decodedPackets.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceSlate,
                    border = ComposeBorderStroke(1.dp, BorderStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (buffer.isEmpty) "No capture buffer yet" else "No I2C transactions detected",
                            color = TextPrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (buffer.isEmpty) {
                                "Connect Pico 2 via USB OTG and tap RUN CAPTURE."
                            } else {
                                "Verify SCL (GP2) and SDA (GP3) probes and sample rate."
                            },
                            color = TextSecondary,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    buffer.decodedPackets.forEach { packet ->
                        DecodedPacketCard(
                            packet = packet,
                            isSelected = packet.id == uiState.selectedPacketId,
                            onClick = { onPacketTap(packet) }
                        )
                    }
                }
            }

            // UART Bus Card (real decoded bytes only)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, BorderStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "UART Bus (GP4)",
                            color = TextPrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "${uiState.uartBaudRate} bps",
                            style = MonoStyles.tableValue.copy(color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val uart = buffer.uartPreview
                    Text(
                        text = if (uart != null) {
                            "ASCII: \"${uart.asciiText}\" ${uart.hexPreview} (${uart.byteCount} B)"
                        } else {
                            "No valid 8N1 UART frames decoded"
                        },
                        style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = TextSecondary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // SPI Bus Card (real decoded bytes only)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, BorderStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SPI Bus (GP5/GP6)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Mode 0 (MSB)", style = MonoStyles.readoutSmall.copy(color = TextSecondary))
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val spi = buffer.spiPreview
                    Text(
                        text = if (spi != null) {
                            "MOSI: ${spi.hexPreview} (${spi.byteCount} B)"
                        } else {
                            "No SPI clock edges detected"
                        },
                        style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = TextSecondary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Pattern Trigger & Buffer Footer Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, BorderStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text("Pattern Trigger", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PatternChip("GP2", patternBits[2] ?: PatternBit.DONT_CARE, PillCyanBg, PillCyanBorder, ChannelCyan, Modifier.weight(1f)) { onCyclePatternBit(2) }
                        PatternChip("GP3", patternBits[3] ?: PatternBit.HIGH, PillAmberBg, PillAmberBorder, ChannelAmber, Modifier.weight(1f)) { onCyclePatternBit(3) }
                        PatternChip("GP4", patternBits[4] ?: PatternBit.LOW, PillMagentaBg, PillMagentaBorder, ChannelMagenta, Modifier.weight(1f)) { onCyclePatternBit(4) }
                        PatternChip("GP5", patternBits[5] ?: PatternBit.DONT_CARE, PillGreenBg, PillGreenBorder, ChannelGreen, Modifier.weight(1f)) { onCyclePatternBit(5) }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenExportSheet)
                            .padding(vertical = 4.dp)
                            .testTag("buffer_export_footer"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        BufferCircularRing(
                            fillPercent = buffer.bufferFillPercent,
                            modifier = Modifier
                                .size(36.dp)
                                .semantics { contentDescription = "Capture buffer ${buffer.bufferFillPercent}% full" }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${buffer.bufferSizeKb} KB Buffer (${buffer.bufferFillPercent}% of ${buffer.captureMode.maxSamples / 1024}k)",
                                color = TextPrimary,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (buffer.transferThroughputKbps > 0f) {
                                    String.format(Locale.US, "USB: %.1f KB/s • .lac / sigrok", buffer.transferThroughputKbps)
                                } else {
                                    "Format: .lac / sigrok (.sr) / CSV"
                                },
                                color = TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        Text("Export", color = if (buffer.isEmpty) TextMuted else CoralPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSignalButton(isStreaming: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "signalPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    Box(
        modifier = Modifier
            .size(50.dp)
            .semantics { contentDescription = "Toggle live capture stream" }
            .testTag("live_stream_button")
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (enabled) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        Brush.radialGradient(listOf(CoralGlowOuter.copy(alpha = if (isStreaming) pulse else 0.45f), Color.Transparent)),
                        RoundedCornerShape(14.dp)
                    )
            )
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (enabled) Brush.linearGradient(listOf(CoralStart, CoralEnd))
                    else Brush.linearGradient(listOf(SurfaceSlate, SurfaceSlate))
                )
                .border(if (enabled) 0.dp else 1.dp, BorderStroke, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(22.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val sw = 1.9.dp.toPx()
                val tint = if (enabled) Color.White else TextMuted
                drawCircle(tint, 2.4.dp.toPx(), Offset(cx, cy))
                val r1 = 5.4.dp.toPx()
                drawArc(tint, -48f, 96f, false, Offset(cx - r1, cy - r1), Size(r1 * 2, r1 * 2), style = Stroke(sw, cap = StrokeCap.Round))
                drawArc(tint, 132f, 96f, false, Offset(cx - r1, cy - r1), Size(r1 * 2, r1 * 2), style = Stroke(sw, cap = StrokeCap.Round))
                val r2 = 8.9.dp.toPx()
                drawArc(tint.copy(alpha = 0.85f), -52f, 104f, false, Offset(cx - r2, cy - r2), Size(r2 * 2, r2 * 2), style = Stroke(sw, cap = StrokeCap.Round))
                drawArc(tint.copy(alpha = 0.85f), 128f, 104f, false, Offset(cx - r2, cy - r2), Size(r2 * 2, r2 * 2), style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun PinMappingChip(text: String, bgColor: Color, borderColor: Color, textColor: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, style = MonoStyles.readout.copy(fontSize = 11.5.sp, color = textColor, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

@Composable
private fun DecodedPacketCard(packet: DecodedPacket, isSelected: Boolean, onClick: () -> Unit) {
    val borderColor by animateColorAsState(if (isSelected) CoralPrimary else BorderStroke, label = "packetBorder")
    val cardBg by animateColorAsState(if (isSelected) SurfacePacketSelected else SurfaceSlate, label = "packetBg")
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = ComposeBorderStroke(if (isSelected) 1.3.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("packet_row_${packet.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1.05f)) {
                Text("Time", style = MonoStyles.tableHeader)
                Spacer(modifier = Modifier.height(3.dp))
                Text(packet.timeLabel, style = MonoStyles.tableValue, maxLines = 1)
            }
            Column(modifier = Modifier.weight(1.1f)) {
                Text(packet.col1Header, style = MonoStyles.tableHeader)
                Spacer(modifier = Modifier.height(3.dp))
                Text(packet.col1Value, style = MonoStyles.tableValue, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(modifier = Modifier.weight(0.95f)) {
                if (packet.col2Header != null && packet.col2Value != null) {
                    Text(packet.col2Header, style = MonoStyles.tableHeader)
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(packet.col2Value, style = MonoStyles.tableValue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(modifier = Modifier.width(42.dp), contentAlignment = Alignment.BottomEnd) {
                if (packet.statusBadge != null) {
                    Text(packet.statusBadge, style = MonoStyles.tableValue.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PatternChip(
    pin: String,
    bit: PatternBit,
    bgColor: Color,
    borderColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .testTag("pattern_chip_${pin.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("$pin: ${bit.symbol}", style = MonoStyles.readout.copy(fontSize = 11.5.sp, color = textColor, fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}

@Composable
private fun BufferCircularRing(fillPercent: Int, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sw = 3.8.dp.toPx()
        val inset = sw * 0.5f
        val arcSize = Size(size.width - sw, size.height - sw)
        drawArc(BorderStroke, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(sw))
        if (fillPercent > 0) {
            val sweep = (fillPercent.coerceIn(0, 100) / 100f) * 360f
            drawArc(Brush.sweepGradient(listOf(CoralEnd, CoralStart, CoralEnd)), -90f, sweep, false, Offset(inset, inset), arcSize, style = Stroke(sw, cap = StrokeCap.Round))
        }
    }
}
