package com.example.ui.screens

import androidx.compose.foundation.BorderStroke as ComposeBorderStroke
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CaptureMode
import com.example.data.EdgeType
import com.example.data.LogicAnalyzerUiState
import com.example.data.PatternBit
import com.example.data.TriggerMode
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.ChannelGreen
import com.example.ui.theme.ChannelMagenta
import com.example.ui.theme.ChannelPurple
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

@Composable
fun TriggerConfigScreen(
    uiState: LogicAnalyzerUiState,
    onSelectMode: (TriggerMode) -> Unit,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onSelectEdgeChannel: (Int) -> Unit,
    onSelectEdgeType: (EdgeType) -> Unit,
    onPreTriggerChange: (Int) -> Unit,
    onToggleInvert: () -> Unit,
    onCyclePatternBit: (Int) -> Unit,
    onLoopCountChange: (Int) -> Unit,
    onArmAndCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trig = uiState.triggerConfig
    val pinColors = mapOf(
        2 to ChannelCyan,
        3 to ChannelAmber,
        4 to ChannelMagenta,
        5 to ChannelGreen,
        6 to ChannelPurple
    )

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
            Text(stringResource(R.string.subtitle_trigger_config), color = TextSecondary, fontFamily = InterFontFamily, fontSize = 13.sp)
        }

        // RP2350 Capture Width Mode Card (8 / 16 / 24 channels)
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
            }
        }

        // Trigger Mode Card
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
            }
        }

        // Edge Channel & Polarity
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Channel & Edge Polarity", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4, 5, 6).forEach { pin ->
                        val color = pinColors[pin] ?: ChannelCyan
                        val active = trig.edgeChannelId == pin
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) color.copy(alpha = 0.22f) else SurfaceSlateElevated)
                                .border(1.dp, if (active) color else BorderStroke, RoundedCornerShape(8.dp))
                                .clickable { onSelectEdgeChannel(pin) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("GP$pin", style = MonoStyles.readout.copy(color = if (active) color else TextSecondary, fontWeight = FontWeight.SemiBold))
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
            }
        }

        // Pattern Mask Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Pattern Mask (0 / 1 / X)", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Tap to cycle", color = TextMuted, fontFamily = InterFontFamily, fontSize = 11.5.sp)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 4, 5).forEach { pin ->
                        val color = pinColors[pin] ?: ChannelCyan
                        val bit = trig.patternBits[pin] ?: PatternBit.DONT_CARE
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(color.copy(alpha = 0.16f))
                                .border(1.dp, color.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                                .clickable { onCyclePatternBit(pin) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("GP$pin: ${bit.symbol}", style = MonoStyles.readout.copy(color = color, fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
            }
        }

        // Buffer Split & Options
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = SurfaceSlate,
            border = ComposeBorderStroke(1.dp, BorderStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Pre-Trigger Buffer", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("${trig.preTriggerPercent}% / ${100 - trig.preTriggerPercent}%", style = MonoStyles.readout.copy(color = CoralPrimary))
                }
                Slider(
                    value = trig.preTriggerPercent.toFloat(),
                    onValueChange = { onPreTriggerChange(it.toInt()) },
                    valueRange = 5f..95f,
                    colors = SliderDefaults.colors(thumbColor = CoralPrimary, activeTrackColor = CoralPrimary, inactiveTrackColor = BorderStroke),
                    modifier = Modifier.testTag("pre_trigger_slider")
                )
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
