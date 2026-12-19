package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke as ComposeBorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DiagnosticLogger
import com.example.data.ExportFormat
import com.example.data.LogEntry
import com.example.data.LogLevel
import com.example.data.LogicAnalyzerUiState
import com.example.data.LogicChannelMeta
import com.example.ui.theme.AutoGreen
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.CoralBadgeBorder
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralTintBg
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.StopRed
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSlateElevated
import com.example.ui.theme.SurfaceSunken
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val LABEL_PRESETS = listOf("SCL", "SDA", "TX", "RX", "SCK", "MOSI", "MISO", "CS", "CLK", "DATA", "RST", "INT")

/**
 * Hardware diagnostics, USB OTG scanner, dynamic 8/16/24-channel probe manager with rename labels,
 * protocol speeds, streaming exports, and live Diagnostic Log Console.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: LogicAnalyzerUiState,
    logEntries: List<LogEntry>,
    onScanUsb: () -> Unit,
    onToggleChannel: (Int) -> Unit,
    onRenameChannel: (Int, String) -> Unit,
    onSelectI2cClock: (Int) -> Unit,
    onSelectUartBaud: (Int) -> Unit,
    onExport: (ExportFormat) -> Unit,
    onSetLogFilter: (LogLevel?) -> Unit,
    onClearLogs: () -> Unit,
    onExportLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = uiState.deviceInfo
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val modeChannels = uiState.activeModeChannels
    val enabledCount = modeChannels.count { it.enabled }

    var editingChannel by remember { mutableStateOf<LogicChannelMeta?>(null) }

    val filteredLogs = if (uiState.logFilterLevel == null) {
        logEntries
    } else {
        logEntries.filter { it.level == uiState.logFilterLevel }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundCharcoal)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 18.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text(stringResource(R.string.title_settings), color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.3).sp)
            Spacer(modifier = Modifier.height(3.dp))
            Text(stringResource(R.string.subtitle_settings), color = TextSecondary, fontFamily = InterFontFamily, fontSize = 13.sp)
        }

        // Hardware USB OTG Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier.size(38.dp).background(CoralTintBg, RoundedCornerShape(10.dp)).border(1.dp, CoralBadgeBorder, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Usb, "USB OTG Device", tint = CoralPrimary, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(info?.name ?: "No RP2350 Linked", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                text = uiState.connectionState.badgeLabel,
                                color = if (uiState.isHardwareConnected) AutoGreen else TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.height(48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onScanUsb).testTag("scan_usb_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier.background(SurfaceSlateElevated, RoundedCornerShape(8.dp)).border(1.dp, BorderStroke, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                            Text("Scan", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.5.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
                Spacer(modifier = Modifier.height(10.dp))
                if (info != null) {
                    SpecRow("Firmware", info.firmwareVersion)
                    SpecRow("USB ID", info.usbVidPid)
                    SpecRow("Channels", "${uiState.triggerConfig.captureMode.channelCount} CH active (${info.channelCount} max)")
                    SpecRow("Max Rate", "${info.maxFrequencyHz / 1_000_000} MS/s (${info.blastFrequencyHz / 1_000_000} MS/s Blast)")
                } else {
                    SpecRow("Protocol", "gusmanb/logicanalyzer CDC ACM")
                    SpecRow("Target VID", "0x2E8A (Raspberry Pi Pico / Pico 2)")
                    SpecRow("USB State", uiState.lastError ?: "Waiting for OTG attachment")
                }
            }
        }

        // Dynamic Probe Channels Card (8 / 16 / 24 CH matching CaptureMode, with Rename Label!)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Active Probes (${uiState.triggerConfig.captureMode.channelCount} CH Mode)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Tap label or pencil to rename • $enabledCount/${modeChannels.size} ON", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 11.5.sp)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                modeChannels.forEachIndexed { idx, ch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { editingChannel = ch }
                                .padding(horizontal = 4.dp)
                                .testTag("rename_channel_${ch.id}")
                        ) {
                            Box(modifier = Modifier.size(10.dp).background(if (ch.enabled) ch.color else TextMuted.copy(alpha = 0.4f), CircleShape))
                            Text(
                                text = ch.pinLabel,
                                style = MonoStyles.tableValue.copy(color = if (ch.enabled) ch.color else TextMuted)
                            )
                            Text(
                                text = "(${ch.gpioLabel})",
                                style = MonoStyles.readoutSmall.copy(fontSize = 10.sp, color = TextMuted)
                            )
                            Text(
                                text = ch.alias,
                                color = if (ch.enabled) TextPrimary else TextMuted,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename ${ch.pinLabel}",
                                tint = TextMuted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Switch(
                            checked = ch.enabled,
                            onCheckedChange = { onToggleChannel(ch.id) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ch.color.copy(alpha = 0.85f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceSlateElevated
                            ),
                            modifier = Modifier.testTag("toggle_channel_${ch.id}")
                        )
                    }
                    if (idx < modeChannels.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
                    }
                }
            }
        }

        // Protocol Timing Card (quick speed shortcuts synced with Decoder tab)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Protocol Analyzer Speeds", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("Enable/disable & pin mapping are in the Decoder tab", color = TextMuted, fontSize = 11.5.sp, fontFamily = InterFontFamily)
                Spacer(modifier = Modifier.height(10.dp))
                Text("I2C Clock", color = TextSecondary, fontSize = 12.sp, fontFamily = InterFontFamily)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 400, 1000).forEach { khz ->
                        val active = uiState.i2cClockKhz == khz
                        Box(
                            modifier = Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(8.dp)).background(if (active) CoralTintBg else SurfaceSlateElevated).border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(8.dp)).clickable { onSelectI2cClock(khz) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (khz == 1000) "1 MHz" else "$khz kHz", style = MonoStyles.readout.copy(color = if (active) CoralPrimary else TextSecondary))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text("UART Baud Rate", color = TextSecondary, fontSize = 12.sp, fontFamily = InterFontFamily)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(9600, 115200, 921600).forEach { baud ->
                        val active = uiState.uartBaudRate == baud
                        Box(
                            modifier = Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(8.dp)).background(if (active) CoralTintBg else SurfaceSlateElevated).border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(8.dp)).clickable { onSelectUartBaud(baud) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$baud", style = MonoStyles.readout.copy(color = if (active) CoralPrimary else TextSecondary))
                        }
                    }
                }
            }
        }

        // Export Buffer Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Export Capture Buffer", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (uiState.captureBuffer.isEmpty) "Buffer empty — capture from Pico 2 first" else "Save ${uiState.captureBuffer.totalPointsLabel} (${uiState.captureBuffer.bufferSizeKb} KB)",
                    color = TextSecondary,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                ExportFormat.entries.forEach { format ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceSlateElevated)
                            .border(1.dp, BorderStroke, RoundedCornerShape(10.dp))
                            .clickable { onExport(format) }
                            .padding(horizontal = 14.dp)
                            .testTag("export_${format.name.lowercase()}"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(format.label, style = MonoStyles.readout.copy(fontSize = 12.5.sp, color = TextPrimary))
                        Icon(Icons.Rounded.Download, "Export ${format.label}", tint = if (uiState.captureBuffer.isEmpty) TextMuted else CoralPrimary, modifier = Modifier.size(18.dp))
                    }
                }
                uiState.lastExportPath?.let { path ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Last saved: ${path.substringAfterLast('/')}", style = MonoStyles.readoutSmall.copy(color = AutoGreen), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Comprehensive Diagnostic Log Console Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Diagnostic Log (PicoLA)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${filteredLogs.size} / ${logEntries.size} entries", style = MonoStyles.readoutSmall.copy(color = TextMuted))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    clipboard.setText(AnnotatedString(DiagnosticLogger.exportAsText()))
                                    Toast.makeText(context, "Diagnostic log copied", Toast.LENGTH_SHORT).show()
                                }
                                .testTag("copy_logs_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.ContentCopy, "Copy diagnostic log", tint = ChannelCyan, modifier = Modifier.size(18.dp))
                        }
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onExportLogs).testTag("export_logs_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Save, "Export diagnostic log", tint = CoralPrimary, modifier = Modifier.size(19.dp))
                        }
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClearLogs).testTag("clear_logs_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, "Clear logs", tint = TextSecondary, modifier = Modifier.size(19.dp))
                        }
                    }
                }

                // Filter chips: ALL / INF / WRN / ERR
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LogFilterChip("ALL", uiState.logFilterLevel == null, TextPrimary) { onSetLogFilter(null) }
                    LogFilterChip("INF", uiState.logFilterLevel == LogLevel.INFO, ChannelCyan) { onSetLogFilter(LogLevel.INFO) }
                    LogFilterChip("WRN", uiState.logFilterLevel == LogLevel.WARN, ChannelAmber) { onSetLogFilter(LogLevel.WARN) }
                    LogFilterChip("ERR", uiState.logFilterLevel == LogLevel.ERROR, StopRed) { onSetLogFilter(LogLevel.ERROR) }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 260.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceSunken)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Text("No matching log entries.", style = MonoStyles.readoutSmall.copy(color = TextMuted))
                    } else {
                        filteredLogs.asReversed().forEach { entry ->
                            val levelColor = when (entry.level) {
                                LogLevel.DEBUG -> TextMuted
                                LogLevel.INFO -> ChannelCyan
                                LogLevel.WARN -> ChannelAmber
                                LogLevel.ERROR -> StopRed
                            }
                            Column {
                                Text(
                                    text = "${entry.formattedTime} [${entry.level.tag}] [${entry.component}] ${entry.message}",
                                    style = MonoStyles.readoutSmall.copy(fontSize = 10.sp, lineHeight = 13.sp, color = levelColor)
                                )
                                if (!entry.details.isNullOrBlank()) {
                                    Text(
                                        text = "  ↳ ${entry.details}",
                                        style = MonoStyles.readoutSmall.copy(fontSize = 9.5.sp, lineHeight = 12.sp, color = TextSecondary)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Probe Rename Dialog
    editingChannel?.let { ch ->
        var text by remember(ch.id) { mutableStateOf(ch.alias) }
        AlertDialog(
            onDismissRequest = { editingChannel = null },
            containerColor = SurfaceSlate,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.size(12.dp).background(ch.color, CircleShape))
                    Text("Rename ${ch.pinLabel} (${ch.gpioLabel})", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { if (it.length <= 16) text = it },
                        label = { Text("Probe label", fontFamily = InterFontFamily) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ch.color,
                            unfocusedBorderColor = BorderStroke,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = CoralPrimary,
                            focusedLabelColor = ch.color,
                            unfocusedLabelColor = TextMuted
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("rename_channel_input")
                    )
                    Text("Quick presets", fontSize = 11.5.sp, color = TextMuted, fontFamily = InterFontFamily)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LABEL_PRESETS.forEach { preset ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (text == preset) ch.color.copy(alpha = 0.22f) else SurfaceSlateElevated)
                                    .border(1.dp, if (text == preset) ch.color else BorderStroke, RoundedCornerShape(6.dp))
                                    .clickable { text = preset }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(preset, style = MonoStyles.readoutSmall.copy(color = if (text == preset) ch.color else TextPrimary))
                            }
                        }
                    }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onRenameChannel(ch.id, "D${ch.bitIndex}")
                        editingChannel = null
                    }) {
                        Text("Reset", color = TextMuted, fontFamily = InterFontFamily)
                    }
                    TextButton(onClick = { editingChannel = null }) {
                        Text("Cancel", color = TextSecondary, fontFamily = InterFontFamily)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameChannel(ch.id, text)
                        editingChannel = null
                    },
                    modifier = Modifier.testTag("rename_channel_save")
                ) {
                    Text("Save", color = CoralPrimary, fontWeight = FontWeight.Bold, fontFamily = InterFontFamily)
                }
            }
        )
    }
}

@Composable
private fun LogFilterChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .height(34.dp)
                .background(if (selected) accent.copy(alpha = 0.2f) else SurfaceSlateElevated, RoundedCornerShape(8.dp))
                .border(1.dp, if (selected) accent else BorderStroke, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, style = MonoStyles.readoutSmall.copy(color = if (selected) accent else TextSecondary, fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TextMuted, fontFamily = InterFontFamily, fontSize = 12.5.sp)
        Text(value, style = MonoStyles.readout.copy(color = TextPrimary, fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
