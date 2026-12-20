package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppTab
import com.example.data.ExportFormat
import com.example.ui.LogicAnalyzerViewModel
import com.example.ui.components.InstrumentBottomNavBar
import com.example.ui.screens.ProtocolDecoderScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TriggerConfigScreen
import com.example.ui.screens.WaveformScreen
import com.example.ui.theme.BackgroundCharcoal
import com.example.ui.theme.BorderStroke
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.MonoStyles
import com.example.ui.theme.MyLogicAnalyzerTheme
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.SurfaceSlateElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: LogicAnalyzerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyLogicAnalyzerTheme {
                MyLogicAnalyzerApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyLogicAnalyzerApp(viewModel: LogicAnalyzerViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(
                message = msg,
                duration = SnackbarDuration.Short
            )
            viewModel.dismissStatusMessage()
        }
    }

    BackHandler(enabled = uiState.currentTab != AppTab.WAVEFORM) {
        viewModel.selectTab(AppTab.WAVEFORM)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundCharcoal),
        containerColor = BackgroundCharcoal,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    containerColor = SurfaceSlateElevated,
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = data.visuals.message,
                        fontFamily = InterFontFamily,
                        fontSize = 12.5.sp,
                        color = TextPrimary
                    )
                }
            }
        },
        bottomBar = {
            InstrumentBottomNavBar(
                currentTab = uiState.currentTab,
                onSelectTab = viewModel::selectTab
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Crossfade(
                targetState = uiState.currentTab,
                animationSpec = tween(durationMillis = 180),
                label = "tabTransition"
            ) { tab ->
                when (tab) {
                    AppTab.WAVEFORM -> WaveformScreen(
                        uiState = uiState,
                        onRunCapture = viewModel::runCapture,
                        onStopCapture = viewModel::stopCapture,
                        onToggleAuto = viewModel::toggleAutoTrigger,
                        onScanUsb = { viewModel.scanUsbHardware(silentIfNone = false) },
                        onOpenTriggerConfig = { viewModel.selectTab(AppTab.TRIGGER) },
                        onOpenDecoderTab = { viewModel.selectTab(AppTab.DECODER) },
                        onToggleSampleRateMenu = viewModel::toggleSampleRateMenu,
                        onSelectSampleRate = viewModel::setSampleRate,
                        onViewportChange = viewModel::setViewport,
                        onMoveCursor1 = viewModel::moveCursor1,
                        onMoveCursor2 = viewModel::moveCursor2,
                        onResetViewport = viewModel::resetViewport
                    )

                    AppTab.DECODER -> ProtocolDecoderScreen(
                        uiState = uiState,
                        onToggleLiveStream = viewModel::toggleLiveStream,
                        onPacketTap = viewModel::selectPacketAndJump,
                        onCyclePatternBit = viewModel::cyclePatternBit,
                        onOpenExportSheet = { viewModel.toggleExportSheet(true) },
                        onUpdateI2c = viewModel::updateI2cConfig,
                        onUpdateUart = viewModel::updateUartConfig,
                        onUpdateSpi = viewModel::updateSpiConfig,
                        onUpdateI2s = viewModel::updateI2sConfig
                    )

                    AppTab.TRIGGER -> TriggerConfigScreen(
                        uiState = uiState,
                        onSelectMode = viewModel::updateTriggerMode,
                        onSelectCaptureMode = viewModel::updateCaptureMode,
                        onSelectTotalSamples = viewModel::updateTotalSamples,
                        onSelectEdgeChannel = viewModel::updateEdgeChannel,
                        onSelectEdgeType = viewModel::updateEdgeType,
                        onPreTriggerChange = viewModel::updatePreTriggerPercent,
                        onToggleInvert = viewModel::toggleTriggerInverted,
                        onCyclePatternBit = viewModel::cyclePatternBit,
                        onClearPatternBits = viewModel::clearPatternBits,
                        onLoopCountChange = viewModel::updateLoopCount,
                        onArmAndCapture = {
                            viewModel.selectTab(AppTab.WAVEFORM)
                            viewModel.runCapture()
                        }
                    )

                    AppTab.SETTINGS -> SettingsScreen(
                        uiState = uiState,
                        logEntries = logEntries,
                        onScanUsb = { viewModel.scanUsbHardware(silentIfNone = false) },
                        onToggleChannel = viewModel::toggleChannelEnabled,
                        onRenameChannel = viewModel::renameChannel,
                        onSelectI2cClock = viewModel::updateI2cClock,
                        onSelectUartBaud = viewModel::updateUartBaud,
                        onExport = viewModel::exportCapture,
                        onSetLogFilter = viewModel::setLogFilter,
                        onClearLogs = viewModel::clearLogs,
                        onExportLogs = viewModel::exportLogs
                    )
                }
            }
        }
    }

    if (uiState.showExportSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.toggleExportSheet(false) },
            sheetState = sheetState,
            containerColor = SurfaceSlate,
            contentColor = TextPrimary,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Export Capture Buffer", color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    text = "${uiState.captureBuffer.bufferSizeKb} KB • ${uiState.captureBuffer.totalPointsLabel} @ ${uiState.sampleRateMsps} MS/s",
                    style = MonoStyles.readout.copy(color = TextSecondary)
                )
                Spacer(modifier = Modifier.height(6.dp))
                ExportFormat.entries.forEach { format ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceSlateElevated)
                            .border(1.dp, BorderStroke, RoundedCornerShape(12.dp))
                            .clickable { viewModel.exportCapture(format) }
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(format.label, color = TextPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = when (format) {
                                    ExportFormat.LAC -> "Native gusmanb/logicanalyzer session"
                                    ExportFormat.SIGROK -> "PulseView / sigrok ZIP archive"
                                    ExportFormat.CSV -> "Raw timestamped logic levels"
                                },
                                color = TextSecondary,
                                fontFamily = InterFontFamily,
                                fontSize = 11.5.sp
                            )
                        }
                        Icon(Icons.Rounded.Download, "Save ${format.label}", tint = CoralPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
