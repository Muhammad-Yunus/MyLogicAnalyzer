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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.data.CaptureBuffer
import com.example.data.DecodedPacket
import com.example.data.I2sFormat
import com.example.data.LogicAnalyzerUiState
import com.example.data.LogicChannelMeta
import com.example.data.PatternBit
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.ChannelGreen
import com.example.ui.theme.ChannelMagenta
import com.example.ui.theme.ChannelPurple
import com.example.ui.theme.ChannelTeal
import com.example.ui.theme.CoralEnd
import com.example.ui.theme.CoralGlowOuter
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralStart
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.SurfacePacketSelected
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSlateElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private val UART_BAUDS = listOf(9600, 19200, 38400, 57600, 115200, 230400, 460800, 921600)
private val I2C_CLOCKS = listOf(100, 400, 1000)
private val I2S_WORD_BITS = listOf(16, 24, 32)

/**
 * Screen 2: Configurable Protocol Decoder & Pattern Trigger
 * Lets users toggle each protocol ON/OFF and assign ANY probe from the active 8/16/24 CH list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtocolDecoderScreen(
    uiState: LogicAnalyzerUiState,
    onToggleLiveStream: () -> Unit,
    onPacketTap: (DecodedPacket) -> Unit,
    onCyclePatternBit: (Int) -> Unit,
    onOpenExportSheet: () -> Unit,
    onUpdateI2c: (enabled: Boolean, sclId: Int, sdaId: Int, clockKhz: Int) -> Unit,
    onUpdateUart: (enabled: Boolean, rxId: Int, baudRate: Int) -> Unit,
    onUpdateSpi: (enabled: Boolean, sckId: Int, mosiId: Int, misoId: Int?, csId: Int?) -> Unit,
    onUpdateI2s: (enabled: Boolean, bclkId: Int, wsId: Int, sdId: Int, wordBits: Int, format: I2sFormat) -> Unit,
    modifier: Modifier = Modifier
) {
    val buffer = uiState.captureBuffer
    val patternBits = uiState.triggerConfig.patternBits
    val modeChannels = uiState.activeModeChannels
    val proto = uiState.protocolConfig
    val i2c = proto.i2c
    val uart = proto.uart
    val spi = proto.spi
    val i2s = proto.i2s
    var expandI2c by remember { mutableStateOf(false) }
    var expandUart by remember { mutableStateOf(false) }
    var expandSpi by remember { mutableStateOf(false) }
    var expandI2s by remember { mutableStateOf(false) }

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
                    text = proto.summarySubtitle(),
                    color = TextSecondary,
                    fontFamily = InterFontFamily,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
            // 1. I2C Bus Card (Toggle + Pin Mapping + Clock Picker)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, if (i2c.enabled) BorderStroke else BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("I2C Decoder", color = if (i2c.enabled) TextPrimary else TextMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                            Text(
                                text = if (i2c.enabled) "7-bit Hex • ${buffer.i2cPackets.size} event(s)" else "Disabled",
                                color = TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = i2c.enabled,
                            onCheckedChange = { onUpdateI2c(it, i2c.sclChannelId, i2c.sdaChannelId, i2c.clockKhz) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ChannelCyan.copy(alpha = 0.85f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceSlateElevated
                            ),
                            modifier = Modifier.testTag("toggle_i2c_decoder")
                        )
                    }

                    if (i2c.enabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ProbeAssignChip(
                                roleLabel = "SCL",
                                selectedId = i2c.sclChannelId,
                                channels = modeChannels,
                                accent = ChannelCyan,
                                allowNone = false,
                                testTag = "i2c_scl_picker",
                                onSelect = { id -> if (id != null) onUpdateI2c(true, id, i2c.sdaChannelId, i2c.clockKhz) }
                            )
                            ProbeAssignChip(
                                roleLabel = "SDA",
                                selectedId = i2c.sdaChannelId,
                                channels = modeChannels,
                                accent = ChannelAmber,
                                allowNone = false,
                                testTag = "i2c_sda_picker",
                                onSelect = { id -> if (id != null) onUpdateI2c(true, i2c.sclChannelId, id, i2c.clockKhz) }
                            )
                            ValueSelectChip(
                                label = if (i2c.clockKhz == 1000) "1 MHz" else "${i2c.clockKhz} kHz",
                                options = I2C_CLOCKS,
                                formatOption = { if (it == 1000) "1 MHz" else "$it kHz" },
                                selected = i2c.clockKhz,
                                onSelect = { onUpdateI2c(true, i2c.sclChannelId, i2c.sdaChannelId, it) }
                            )
                        }
                        if (i2c.sclChannelId == i2c.sdaChannelId) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Warning: SCL and SDA are assigned to the same probe.", color = ChannelAmber, fontSize = 11.5.sp, fontFamily = InterFontFamily)
                        }
                    }
                }
            }

            // Real I2C Decoded Packet Rows (only when I2C is enabled)
            if (i2c.enabled) {
                if (buffer.i2cPackets.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceSlate,
                        border = ComposeBorderStroke(1.dp, BorderStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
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
                                    "Check SCL (${CaptureBuffer.gpioToChannelLabel(i2c.sclChannelId)}) / SDA (${CaptureBuffer.gpioToChannelLabel(i2c.sdaChannelId)}) wiring and sample rate."
                                },
                                color = TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    ExpandablePacketList(
                        packets = buffer.i2cPackets,
                        expanded = expandI2c,
                        selectedPacketId = uiState.selectedPacketId,
                        accent = ChannelCyan,
                        testTagPrefix = "i2c",
                        onToggleExpand = { expandI2c = !expandI2c },
                        onPacketTap = onPacketTap
                    )
                }
            }

            // 2. UART Bus Card (Toggle + RX Pin Picker + Baud Picker)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, if (uart.enabled) BorderStroke else BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("UART Decoder (8N1)", color = if (uart.enabled) TextPrimary else TextMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(if (uart.enabled) "${uart.baudRate} bps on ${CaptureBuffer.gpioToChannelLabel(uart.rxChannelId)}" else "Disabled", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 12.sp)
                        }
                        Switch(
                            checked = uart.enabled,
                            onCheckedChange = { onUpdateUart(it, uart.rxChannelId, uart.baudRate) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ChannelMagenta.copy(alpha = 0.85f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceSlateElevated
                            ),
                            modifier = Modifier.testTag("toggle_uart_decoder")
                        )
                    }
                    if (uart.enabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ProbeAssignChip(
                                roleLabel = "RX",
                                selectedId = uart.rxChannelId,
                                channels = modeChannels,
                                accent = ChannelMagenta,
                                allowNone = false,
                                testTag = "uart_rx_picker",
                                onSelect = { id -> if (id != null) onUpdateUart(true, id, uart.baudRate) }
                            )
                            ValueSelectChip(
                                label = "${uart.baudRate} bps",
                                options = UART_BAUDS,
                                formatOption = { "$it bps" },
                                selected = uart.baudRate,
                                onSelect = { onUpdateUart(true, uart.rxChannelId, it) }
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val uartData = buffer.uartPreview
                        Text(
                            text = if (uartData != null) {
                                "ASCII: \"${uartData.asciiText}\" ${uartData.hexPreview} (${uartData.byteCount} B)"
                            } else {
                                "No valid 8N1 UART frames decoded on ${CaptureBuffer.gpioToChannelLabel(uart.rxChannelId)}"
                            },
                            style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = TextSecondary),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (uart.enabled && buffer.uartPackets.isNotEmpty()) {
                ExpandablePacketList(
                    packets = buffer.uartPackets,
                    expanded = expandUart,
                    selectedPacketId = uiState.selectedPacketId,
                    accent = ChannelMagenta,
                    testTagPrefix = "uart",
                    onToggleExpand = { expandUart = !expandUart },
                    onPacketTap = onPacketTap
                )
            }

            // 3. SPI Bus Card (Toggle + SCK / MOSI / optional MISO / optional CS Pin Pickers)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, if (spi.enabled) BorderStroke else BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SPI Decoder (Mode 0 MSB)", color = if (spi.enabled) TextPrimary else TextMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(if (spi.enabled) "SCK ${CaptureBuffer.gpioToChannelLabel(spi.sckChannelId)} • MOSI ${CaptureBuffer.gpioToChannelLabel(spi.mosiChannelId)}" else "Disabled", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 12.sp)
                        }
                        Switch(
                            checked = spi.enabled,
                            onCheckedChange = { onUpdateSpi(it, spi.sckChannelId, spi.mosiChannelId, spi.misoChannelId, spi.csChannelId) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ChannelGreen.copy(alpha = 0.85f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceSlateElevated
                            ),
                            modifier = Modifier.testTag("toggle_spi_decoder")
                        )
                    }
                    if (spi.enabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ProbeAssignChip(
                                roleLabel = "SCK",
                                selectedId = spi.sckChannelId,
                                channels = modeChannels,
                                accent = ChannelGreen,
                                allowNone = false,
                                testTag = "spi_sck_picker",
                                onSelect = { id -> if (id != null) onUpdateSpi(true, id, spi.mosiChannelId, spi.misoChannelId, spi.csChannelId) }
                            )
                            ProbeAssignChip(
                                roleLabel = "MOSI",
                                selectedId = spi.mosiChannelId,
                                channels = modeChannels,
                                accent = ChannelPurple,
                                allowNone = false,
                                testTag = "spi_mosi_picker",
                                onSelect = { id -> if (id != null) onUpdateSpi(true, spi.sckChannelId, id, spi.misoChannelId, spi.csChannelId) }
                            )
                            ProbeAssignChip(
                                roleLabel = "MISO",
                                selectedId = spi.misoChannelId,
                                channels = modeChannels,
                                accent = ChannelCyan,
                                allowNone = true,
                                testTag = "spi_miso_picker",
                                onSelect = { id -> onUpdateSpi(true, spi.sckChannelId, spi.mosiChannelId, id, spi.csChannelId) }
                            )
                            ProbeAssignChip(
                                roleLabel = "CS",
                                selectedId = spi.csChannelId,
                                channels = modeChannels,
                                accent = ChannelAmber,
                                allowNone = true,
                                testTag = "spi_cs_picker",
                                onSelect = { id -> onUpdateSpi(true, spi.sckChannelId, spi.mosiChannelId, spi.misoChannelId, id) }
                            )
                        }
                        if (spi.sckChannelId == spi.mosiChannelId) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Warning: SCK and MOSI are assigned to the same probe.", color = ChannelAmber, fontSize = 11.5.sp, fontFamily = InterFontFamily)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val spiData = buffer.spiPreview
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (spiData != null) {
                                    "MOSI: ${spiData.hexPreview} (${spiData.byteCount} B)"
                                } else {
                                    "No SPI clock edges detected on ${CaptureBuffer.gpioToChannelLabel(spi.sckChannelId)}"
                                },
                                style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = TextSecondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (spiData?.misoHexPreview != null) {
                                Text(
                                    text = "MISO: ${spiData.misoHexPreview}",
                                    style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = ChannelCyan),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (spi.csChannelId != null && spiData == null && !buffer.isEmpty) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "No active-low CS frames on ${CaptureBuffer.gpioToChannelLabel(spi.csChannelId)} — try setting CS to Off if wired differently.",
                                    color = ChannelAmber,
                                    fontFamily = InterFontFamily,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            }

            if (spi.enabled && buffer.spiPackets.isNotEmpty()) {
                ExpandablePacketList(
                    packets = buffer.spiPackets,
                    expanded = expandSpi,
                    selectedPacketId = uiState.selectedPacketId,
                    accent = ChannelGreen,
                    testTagPrefix = "spi",
                    onToggleExpand = { expandSpi = !expandSpi },
                    onPacketTap = onPacketTap
                )
            }

            // 4. I2S Audio Bus Card (Toggle + BCLK / WS / SD Pin Pickers + Word Bits + Format)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceSlate,
                border = ComposeBorderStroke(1.dp, if (i2s.enabled) BorderStroke else BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("I2S Audio Decoder", color = if (i2s.enabled) TextPrimary else TextMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                text = if (i2s.enabled) {
                                    "${i2s.format.label} • ${i2s.wordBits}-bit • ${CaptureBuffer.gpioToChannelLabel(i2s.bclkChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.wsChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.sdChannelId)}"
                                } else {
                                    "Disabled"
                                },
                                color = TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = i2s.enabled,
                            onCheckedChange = {
                                onUpdateI2s(it, i2s.bclkChannelId, i2s.wsChannelId, i2s.sdChannelId, i2s.wordBits, i2s.format)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ChannelTeal.copy(alpha = 0.85f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceSlateElevated
                            ),
                            modifier = Modifier.testTag("toggle_i2s_decoder")
                        )
                    }
                    if (i2s.enabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ProbeAssignChip(
                                roleLabel = "BCLK",
                                selectedId = i2s.bclkChannelId,
                                channels = modeChannels,
                                accent = ChannelTeal,
                                allowNone = false,
                                testTag = "i2s_bclk_picker",
                                onSelect = { id ->
                                    if (id != null) onUpdateI2s(true, id, i2s.wsChannelId, i2s.sdChannelId, i2s.wordBits, i2s.format)
                                }
                            )
                            ProbeAssignChip(
                                roleLabel = "WS",
                                selectedId = i2s.wsChannelId,
                                channels = modeChannels,
                                accent = ChannelAmber,
                                allowNone = false,
                                testTag = "i2s_ws_picker",
                                onSelect = { id ->
                                    if (id != null) onUpdateI2s(true, i2s.bclkChannelId, id, i2s.sdChannelId, i2s.wordBits, i2s.format)
                                }
                            )
                            ProbeAssignChip(
                                roleLabel = "SD",
                                selectedId = i2s.sdChannelId,
                                channels = modeChannels,
                                accent = ChannelPurple,
                                allowNone = false,
                                testTag = "i2s_sd_picker",
                                onSelect = { id ->
                                    if (id != null) onUpdateI2s(true, i2s.bclkChannelId, i2s.wsChannelId, id, i2s.wordBits, i2s.format)
                                }
                            )
                            ValueSelectChip(
                                label = "${i2s.wordBits}-bit",
                                options = I2S_WORD_BITS,
                                formatOption = { "$it-bit" },
                                selected = i2s.wordBits,
                                onSelect = { bits ->
                                    onUpdateI2s(true, i2s.bclkChannelId, i2s.wsChannelId, i2s.sdChannelId, bits, i2s.format)
                                }
                            )
                            ValueSelectChip(
                                label = i2s.format.label,
                                options = I2sFormat.entries,
                                formatOption = { it.label },
                                selected = i2s.format,
                                onSelect = { fmt ->
                                    onUpdateI2s(true, i2s.bclkChannelId, i2s.wsChannelId, i2s.sdChannelId, i2s.wordBits, fmt)
                                }
                            )
                        }
                        if (setOf(i2s.bclkChannelId, i2s.wsChannelId, i2s.sdChannelId).size < 3) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Warning: BCLK, WS, and SD must be assigned to 3 distinct probes.",
                                color = ChannelAmber,
                                fontSize = 11.5.sp,
                                fontFamily = InterFontFamily
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val i2sData = buffer.i2sPreview
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (i2sData != null) {
                                    "PCM (${i2sData.sampleCount} W): ${i2sData.hexPreview}"
                                } else {
                                    "No complete ${i2s.wordBits}-bit I2S frames decoded on ${CaptureBuffer.gpioToChannelLabel(i2s.bclkChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.wsChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.sdChannelId)}"
                                },
                                style = MonoStyles.tableValue.copy(fontSize = 12.sp, color = TextSecondary),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val fsHz = i2sData?.estimatedFsHz
                            if (fsHz != null) {
                                val fsLabel = if (fsHz >= 1000f) {
                                    String.format(Locale.US, "Estimated Fs: %.2f kHz", fsHz / 1000f)
                                } else {
                                    String.format(Locale.US, "Estimated Fs: %.0f Hz", fsHz)
                                }
                                Text(
                                    text = fsLabel,
                                    style = MonoStyles.readoutSmall.copy(fontSize = 11.sp, color = ChannelTeal)
                                )
                            }
                        }
                    }
                }
            }

            if (i2s.enabled && buffer.i2sPackets.isNotEmpty()) {
                ExpandablePacketList(
                    packets = buffer.i2sPackets,
                    expanded = expandI2s,
                    selectedPacketId = uiState.selectedPacketId,
                    accent = ChannelTeal,
                    testTagPrefix = "i2s",
                    onToggleExpand = { expandI2s = !expandI2s },
                    onPacketTap = onPacketTap
                )
            }

            // 5. Dynamic Pattern Trigger Quick Bar & Buffer Export Footer Card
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
                        Text("Pattern Trigger (${modeChannels.size} CH)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Tap to cycle", color = TextMuted, fontFamily = InterFontFamily, fontSize = 11.sp)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        modeChannels.forEach { ch ->
                            PatternChip(
                                channel = ch,
                                bit = patternBits[ch.id] ?: PatternBit.DONT_CARE,
                                onClick = { onCyclePatternBit(ch.id) }
                            )
                        }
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
private fun ProbeAssignChip(
    roleLabel: String,
    selectedId: Int?,
    channels: List<LogicChannelMeta>,
    accent: Color,
    allowNone: Boolean,
    testTag: String,
    onSelect: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedCh = channels.firstOrNull { it.id == selectedId }
    val displayText = when {
        selectedCh != null -> "$roleLabel: ${selectedCh.pinLabel} (${selectedCh.alias})"
        selectedId != null -> "$roleLabel: ${CaptureBuffer.gpioToChannelLabel(selectedId)}"
        else -> "$roleLabel: Off"
    }

    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selectedId != null) accent.copy(alpha = 0.14f) else SurfaceSlateElevated)
                .border(1.dp, if (selectedId != null) accent.copy(alpha = 0.6f) else BorderStroke, RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = displayText,
                style = MonoStyles.readoutSmall.copy(
                    color = if (selectedId != null) accent else TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (selectedId != null) accent else TextMuted, modifier = Modifier.size(16.dp))
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(SurfaceSlateElevated)
                .border(1.dp, BorderStroke, RoundedCornerShape(8.dp))
        ) {
            if (allowNone) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Off (None)",
                            style = MonoStyles.readout.copy(color = if (selectedId == null) CoralPrimary else TextSecondary)
                        )
                    },
                    onClick = {
                        onSelect(null)
                        expanded = false
                    }
                )
            }
            channels.forEach { ch ->
                val isSelected = ch.id == selectedId
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(modifier = Modifier.size(8.dp).background(ch.color, CircleShape))
                            Text(
                                text = "${ch.pinLabel} (${ch.gpioLabel}) — ${ch.alias}",
                                style = MonoStyles.readout.copy(
                                    color = if (isSelected) ch.color else TextPrimary,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        }
                    },
                    onClick = {
                        onSelect(ch.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun <T> ValueSelectChip(
    label: String,
    options: List<T>,
    formatOption: (T) -> String,
    selected: T,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceSlateElevated)
                .border(1.dp, BorderStroke, RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(label, style = MonoStyles.readoutSmall.copy(color = TextPrimary, fontSize = 11.sp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(SurfaceSlateElevated)
                .border(1.dp, BorderStroke, RoundedCornerShape(8.dp))
        ) {
            options.forEach { opt ->
                val isSel = opt == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = formatOption(opt),
                            style = MonoStyles.readout.copy(
                                color = if (isSel) CoralPrimary else TextPrimary,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                    },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    }
                )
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
private fun ExpandablePacketList(
    packets: List<DecodedPacket>,
    expanded: Boolean,
    selectedPacketId: String?,
    accent: Color,
    testTagPrefix: String,
    onToggleExpand: () -> Unit,
    onPacketTap: (DecodedPacket) -> Unit
) {
    val defaultLimit = 12
    val visible = if (expanded || packets.size <= defaultLimit) packets else packets.take(defaultLimit)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        visible.forEach { packet ->
            DecodedPacketCard(
                packet = packet,
                isSelected = packet.id == selectedPacketId,
                onClick = { onPacketTap(packet) }
            )
        }
        if (packets.size > defaultLimit) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceSlateElevated)
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("${testTagPrefix}_expand_packets"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (expanded) "Show less" else "Show all (${packets.size})",
                    style = MonoStyles.readoutSmall.copy(color = accent, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                )
            }
        }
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
    channel: LogicChannelMeta,
    bit: PatternBit,
    onClick: () -> Unit
) {
    val active = bit != PatternBit.DONT_CARE
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .testTag("pattern_chip_${channel.pinLabel.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (active) channel.color.copy(alpha = 0.22f) else channel.color.copy(alpha = 0.08f))
                .border(1.dp, if (active) channel.color else channel.color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "${channel.pinLabel}: ${bit.symbol}",
                style = MonoStyles.readout.copy(fontSize = 11.5.sp, color = channel.color, fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
            Text(
                text = channel.alias,
                fontSize = 9.sp,
                color = TextMuted,
                fontFamily = InterFontFamily,
                maxLines = 1
            )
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
