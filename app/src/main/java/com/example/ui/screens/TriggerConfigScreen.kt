package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CaptureBuffer
import com.example.data.CaptureMode
import com.example.data.EdgeType
import com.example.data.LogicAnalyzerUiState
import com.example.data.PatternBit
import com.example.data.TriggerMode
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.CoralEnd
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralStart
import com.example.ui.theme.CoralTintBg
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSlateElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val SAMPLE_DEPTH_PRESETS = listOf(2_048, 4_096, 8_192, 16_384, 32_767, 65_535, 131_071)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriggerConfigScreen(
    uiState: LogicAnalyzerUiState,
    onSelectMode: (TriggerMode) -> Unit,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onSelectTotalSamples: (Int) -> Unit,
    onSelectEdgeChannel: (Int) -> Unit,
    onSelectEdgeType: (EdgeType) -> Unit,
    onPreTriggerChange: (Int) -> Unit,
    onToggleInvert: () -> Unit,
    onCyclePatternBit: (Int) -> Unit,
    onClearPatternBits: () -> Unit,
    onLoopCountChange: (Int) -> Unit,
    onArmAndCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trig = uiState.triggerConfig
    val modeChannels = uiState.activeModeChannels
    val availableDepths = SAMPLE_DEPTH_PRESETS.filter { it <= trig.captureMode.maxSamples }
    val maxStdMsps = ((uiState.deviceInfo?.maxFrequencyHz ?: 200_000_000L) / 1_000_000L).toInt()
    val isBlastRate = uiState.sampleRateMsps > maxStdMsps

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
            Text(stringResource(R.string.title_trigger_config), color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.3).sp)
            Spacer(modifier = Modifier.height(3.dp))
            Text("Configure width, depth, edge & pattern triggers for ${modeChannels.size} probes", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 13.sp)
        }

        // 1. RP2350 Capture Width Mode & Sample Depth Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("RP2350 Buffer Width Mode", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaptureMode.entries.forEach { mode ->
                        val active = trig.captureMode == mode
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) CoralTintBg else SurfaceSlateElevated)
                                .border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(10.dp))
                                .clickable { onSelectCaptureMode(mode) }
                                .testTag("capture_mode_${mode.channelCount}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("${mode.channelCount} CH", style = MonoStyles.readout.copy(color = if (active) CoralPrimary else TextPrimary, fontWeight = FontWeight.Bold))
                            Text("${mode.maxSamples / 1024}k max", style = MonoStyles.readoutSmall.copy(color = TextMuted, fontSize = 9.5.sp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Sample Depth", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 12.5.sp)
                    Text("${trig.totalSamples} pts", style = MonoStyles.readoutSmall.copy(color = CoralPrimary, fontWeight = FontWeight.SemiBold))
                }
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableDepths.forEach { depth ->
                        val active = trig.totalSamples == depth ||
                            (depth == availableDepths.last() && trig.totalSamples > availableDepths.dropLast(1).lastOrNull().let { it ?: 0 })
                        val label = when {
                            depth >= 131_000 -> "128k"
                            depth >= 65_000 -> "64k"
                            depth >= 32_000 -> "32k"
                            else -> "${depth / 1024}k"
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) CoralTintBg else SurfaceSlateElevated)
                                .border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(8.dp))
                                .clickable { onSelectTotalSamples(depth) }
                                .padding(horizontal = 12.dp)
                                .testTag("sample_depth_$label"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, style = MonoStyles.readoutSmall.copy(color = if (active) CoralPrimary else TextSecondary, fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
            }
        }

        // 2. Trigger Mode Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Trigger Mode", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TriggerMode.entries.forEach { mode ->
                        val active = trig.mode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) CoralTintBg else SurfaceSlateElevated)
                                .border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(10.dp))
                                .clickable { onSelectMode(mode) }
                                .testTag("trigger_mode_${mode.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(mode.label, color = if (active) CoralPrimary else TextSecondary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
                if (isBlastRate) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Blast mode active (${uiState.sampleRateMsps} MS/s): Edge trigger only, Pre-Trigger=0, Loop=0.",
                        color = if (trig.mode != TriggerMode.EDGE) CoralPrimary else ChannelAmber,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 3. Dynamic Edge Trigger Channel & Polarity Card (shows ALL 8/16/24 active mode channels!)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, if (trig.mode == TriggerMode.EDGE) CoralPrimary.copy(alpha = 0.65f) else BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Edge Channel & Polarity", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${modeChannels.first().pinLabel}–${modeChannels.last().pinLabel} mapped to ${modeChannels.first().gpioLabel}–${modeChannels.last().gpioLabel}", color = TextMuted, fontFamily = InterFontFamily, fontSize = 10.5.sp)
                    }
                    if (trig.mode == TriggerMode.EDGE) {
                        Text("ACTIVE", style = MonoStyles.readoutSmall.copy(color = CoralPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    modeChannels.forEach { ch ->
                        val active = trig.edgeChannelId == ch.id
                        Column(
                            modifier = Modifier
                                .widthIn(min = 66.dp)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) ch.color.copy(alpha = 0.22f) else SurfaceSlateElevated)
                                .border(1.dp, if (active) ch.color else BorderStroke, RoundedCornerShape(8.dp))
                                .clickable { onSelectEdgeChannel(ch.id) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("edge_channel_${ch.id}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(ch.pinLabel, style = MonoStyles.readoutSmall.copy(color = if (active) ch.color else TextPrimary, fontWeight = FontWeight.SemiBold))
                            Text(ch.alias, fontSize = 9.sp, color = if (active) TextPrimary else TextMuted, fontFamily = InterFontFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EdgeType.entries.forEach { edge ->
                        val active = trig.edgeType == edge
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) CoralTintBg else SurfaceSlateElevated)
                                .border(1.dp, if (active) CoralPrimary else BorderStroke, RoundedCornerShape(10.dp))
                                .clickable { onSelectEdgeType(edge) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${edge.symbol}  ${edge.label} Edge", color = if (active) CoralPrimary else TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        }
                    }
                }
                val selectedEdgeCh = modeChannels.firstOrNull { it.id == trig.edgeChannelId }
                if (trig.mode == TriggerMode.EDGE && selectedEdgeCh != null && !selectedEdgeCh.enabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Warning: ${selectedEdgeCh.pinLabel} is hidden/disabled in Settings — enable it to inspect the trigger waveform.",
                        color = ChannelAmber,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 4. Dynamic Pattern Mask Card (ALL 8/16/24 active mode channels + Clear button!)
        val activeBitCount = trig.patternBits.count { (id, bit) ->
            bit != PatternBit.DONT_CARE && modeChannels.any { it.id == id }
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, if (trig.mode != TriggerMode.EDGE) CoralPrimary.copy(alpha = 0.65f) else BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pattern Mask (0 / 1 / X)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("$activeBitCount active bit(s) • Tap probe to cycle", color = TextMuted, fontFamily = InterFontFamily, fontSize = 11.5.sp)
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceSlateElevated)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable(onClick = onClearPatternBits)
                            .padding(horizontal = 10.dp)
                            .testTag("clear_pattern_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Clear (X)", style = MonoStyles.readoutSmall.copy(color = TextSecondary, fontSize = 10.5.sp))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    modeChannels.forEach { ch ->
                        val bit = trig.patternBits[ch.id] ?: PatternBit.DONT_CARE
                        val isSet = bit != PatternBit.DONT_CARE
                        Column(
                            modifier = Modifier
                                .widthIn(min = 70.dp)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSet) ch.color.copy(alpha = 0.22f) else ch.color.copy(alpha = 0.08f))
                                .border(1.dp, if (isSet) ch.color else ch.color.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                                .clickable { onCyclePatternBit(ch.id) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("trig_pattern_${ch.id}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("${ch.pinLabel}: ${bit.symbol}", style = MonoStyles.readoutSmall.copy(color = ch.color, fontWeight = FontWeight.SemiBold))
                            Text(ch.alias, fontSize = 9.sp, color = TextMuted, fontFamily = InterFontFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                val activePatternEntries = modeChannels.filter { ch ->
                    (trig.patternBits[ch.id] ?: PatternBit.DONT_CARE) != PatternBit.DONT_CARE
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (activePatternEntries.isEmpty()) {
                    Text(
                        "No active bits set — tap probe(s) above to select 1 or 0 for Pattern/Fast trigger.",
                        color = if (trig.mode != TriggerMode.EDGE) ChannelAmber else TextMuted,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp
                    )
                } else {
                    val firstCh = activePatternEntries.first()
                    val lastCh = activePatternEntries.last()
                    val baseIdx = CaptureBuffer.gpioToChannelIndex(firstCh.id)
                    val endIdx = CaptureBuffer.gpioToChannelIndex(lastCh.id)
                    val span = endIdx - baseIdx + 1
                    var hasInteriorX = false
                    val bitString = buildString {
                        for (idx in baseIdx..endIdx) {
                            val ch = modeChannels.getOrNull(idx)
                            val bit = if (ch != null) trig.patternBits[ch.id] ?: PatternBit.DONT_CARE else PatternBit.DONT_CARE
                            if (bit == PatternBit.DONT_CARE) hasInteriorX = true
                            append(if (bit == PatternBit.HIGH) '1' else '0')
                        }
                    }
                    Text(
                        "HW range: ${firstCh.pinLabel}–${lastCh.pinLabel} ($span bit) • LSB→MSB: $bitString",
                        style = MonoStyles.readoutSmall.copy(color = TextSecondary, fontSize = 10.5.sp)
                    )
                    if (trig.mode == TriggerMode.PATTERN_FAST && span > 5) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Fast mode supports max 5 contiguous channels (currently $span). Narrow pins or select Pattern mode.",
                            color = CoralPrimary,
                            fontFamily = InterFontFamily,
                            fontSize = 11.sp
                        )
                    } else if (hasInteriorX) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Note: Hardware has no don't-care mask inside a range — interior X pins are matched as 0.",
                            color = ChannelAmber,
                            fontFamily = InterFontFamily,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 5. Buffer Split & Options
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = if (isBlastRate) "Pre-Trigger Buffer (Blast: 0%)" else "Pre-Trigger Buffer",
                        color = if (isBlastRate) TextSecondary else TextPrimary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (isBlastRate) "0% / 100%" else "${trig.preTriggerPercent}% / ${100 - trig.preTriggerPercent}%",
                        style = MonoStyles.readout.copy(color = if (isBlastRate) TextMuted else CoralPrimary)
                    )
                }
                Slider(
                    value = if (isBlastRate) 5f else trig.preTriggerPercent.toFloat(),
                    onValueChange = { if (!isBlastRate) onPreTriggerChange(it.toInt()) },
                    enabled = !isBlastRate,
                    valueRange = 5f..95f,
                    colors = SliderDefaults.colors(
                        thumbColor = CoralPrimary,
                        activeTrackColor = CoralPrimary,
                        inactiveTrackColor = BorderStroke,
                        disabledThumbColor = TextMuted,
                        disabledActiveTrackColor = BorderStroke,
                        disabledInactiveTrackColor = BorderSubtle
                    ),
                    modifier = Modifier.testTag("pre_trigger_slider")
                )
                if (isBlastRate) {
                    Text(
                        text = "Disabled in Blast mode — firmware stores 100% post-trigger samples.",
                        color = TextMuted,
                        fontFamily = InterFontFamily,
                        fontSize = 10.5.sp
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Invert Trigger Polarity", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text("Fire when condition is NOT met", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 12.sp)
                    }
                    Switch(
                        checked = trig.inverted,
                        onCheckedChange = { onToggleInvert() },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = CoralPrimary, uncheckedThumbColor = TextSecondary, uncheckedTrackColor = SurfaceSlateElevated)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Burst Loop Count", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text("Firmware v5/v6 multi-burst capture", color = TextSecondary, fontFamily = InterFontFamily, fontSize = 12.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable { onLoopCountChange(trig.loopCount - 1) }, contentAlignment = Alignment.Center) {
                            Box(modifier = Modifier.size(34.dp).background(SurfaceSlateElevated, RoundedCornerShape(8.dp)).border(1.dp, BorderStroke, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Remove, "Decrease loop count", tint = TextPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                        Text("${trig.loopCount}", style = MonoStyles.tableValue)
                        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable { onLoopCountChange(trig.loopCount + 1) }, contentAlignment = Alignment.Center) {
                            Box(modifier = Modifier.size(34.dp).background(SurfaceSlateElevated, RoundedCornerShape(8.dp)).border(1.dp, BorderStroke, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Add, "Increase loop count", tint = TextPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(listOf(CoralStart, CoralEnd)))
                .clickable(onClick = onArmAndCapture)
                .testTag("arm_capture_button"),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text("ARM TRIGGER & CAPTURE", color = Color.White, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, letterSpacing = 0.3.sp)
            }
        }
    }
}
