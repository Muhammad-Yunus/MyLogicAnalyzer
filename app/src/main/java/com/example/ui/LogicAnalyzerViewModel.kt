package com.example.ui

import android.app.Application
import android.hardware.usb.UsbDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppTab
import com.example.data.CaptureBuffer
import com.example.data.CaptureMode
import com.example.data.ConnectionState
import com.example.data.DecodedPacket
import com.example.data.DiagnosticLogger
import com.example.data.EdgeType
import com.example.data.ExportFormat
import com.example.data.LogEntry
import com.example.data.LogLevel
import com.example.data.LogicAnalyzerRepository
import com.example.data.LogicAnalyzerUiState
import com.example.data.PatternBit
import com.example.data.TriggerMode
import com.example.data.WaveformDecimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LogicAnalyzerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = LogicAnalyzerRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(LogicAnalyzerUiState())
    val uiState: StateFlow<LogicAnalyzerUiState> = _uiState.asStateFlow()

    val logEntries: StateFlow<List<LogEntry>> = DiagnosticLogger.entries

    private var captureJob: Job? = null
    private var liveStreamJob: Job? = null
    private var decimateJob: Job? = null

    init {
        DiagnosticLogger.i("SYS", "My Logic Analyzer initialized (hardware-only mode, zero mock data)")
        repository.usbClient.registerReceiver(
            onAttached = ::onUsbAttached,
            onDetached = ::onUsbDetached
        )
        scanUsbHardware(silentIfNone = true)
    }

    private fun onUsbAttached(device: UsbDevice) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "USB device attached — probing…") }
            connectToDevice(device)
        }
    }

    private fun onUsbDetached(device: UsbDevice) {
        captureJob?.cancel()
        liveStreamJob?.cancel()
        liveStreamJob = null
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                isCapturing = false,
                isLiveStreaming = false,
                autoTrigger = false,
                transferProgress = 0f,
                transferStatusText = null,
                deviceInfo = null,
                lastError = "Pico 2 USB OTG detached",
                statusMessage = "USB device detached"
            )
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(currentTab = tab) }
    }

    fun scanUsbHardware(silentIfNone: Boolean = false) {
        viewModelScope.launch {
            val device = repository.usbClient.findCompatibleDevice()
            if (device == null) {
                DiagnosticLogger.i("USB", "No compatible RP2350 / CDC ACM device found on USB bus")
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.DISCONNECTED,
                        deviceInfo = null,
                        statusMessage = if (silentIfNone) null else "No Pico 2 USB OTG device detected"
                    )
                }
                return@launch
            }
            connectToDevice(device)
        }
    }

    private fun connectToDevice(device: UsbDevice) {
        if (!repository.usbClient.hasPermission(device)) {
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.PERMISSION_REQUIRED,
                    statusMessage = "USB permission required for Pico 2"
                )
            }
            repository.usbClient.requestPermission(device) { granted, dev ->
                if (granted && dev != null) {
                    viewModelScope.launch { openAndIdentify(dev) }
                } else {
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.ERROR,
                            lastError = "USB permission denied by user",
                            statusMessage = "USB permission denied"
                        )
                    }
                }
            }
        } else {
            viewModelScope.launch { openAndIdentify(device) }
        }
    }

    private suspend fun openAndIdentify(device: UsbDevice) {
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                lastError = null,
                statusMessage = "Opening USB CDC interface…"
            )
        }
        val openRes = repository.usbClient.open(device)
        if (openRes.isFailure) {
            val msg = openRes.exceptionOrNull()?.message ?: "Failed opening USB interface"
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.ERROR,
                    lastError = msg,
                    statusMessage = msg
                )
            }
            return
        }

        val infoRes = repository.usbClient.queryDeviceInfo()
        if (infoRes.isFailure) {
            val msg = infoRes.exceptionOrNull()?.message ?: "Firmware handshake failed"
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.ERROR,
                    deviceInfo = null,
                    lastError = msg,
                    statusMessage = msg
                )
            }
            return
        }

        val info = infoRes.getOrThrow()
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                deviceInfo = info,
                lastError = null,
                statusMessage = "Connected: ${info.name} (${info.firmwareVersion})"
            )
        }
    }

    fun runCapture() {
        val state = _uiState.value
        if (!state.isHardwareConnected || state.deviceInfo == null) {
            DiagnosticLogger.w("CAPTURE", "RUN ignored: no Pico 2 USB hardware connected")
            _uiState.update {
                it.copy(statusMessage = "Connect Pico 2 via USB OTG first")
            }
            return
        }
        if (state.isCapturing) return

        captureJob?.cancel()
        captureJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCapturing = true,
                    transferProgress = 0f,
                    transferStatusText = "Sending CAPTURE_REQUEST…",
                    lastError = null
                )
            }

            val channels = state.captureBuffer.channels.filter { it.enabled }
            val result = repository.captureFromHardware(
                sampleRateMsps = state.sampleRateMsps,
                triggerConfig = state.triggerConfig,
                channels = channels,
                firmwareMajorVersion = state.deviceInfo.protocolMajorVersion,
                uartBaudRate = state.uartBaudRate,
                onStageChanged = { stage, text ->
                    _uiState.update { s ->
                        s.copy(connectionState = stage, transferStatusText = text)
                    }
                },
                onProgress = { prog ->
                    _uiState.update { s -> s.copy(transferProgress = prog) }
                }
            )

            result.fold(
                onSuccess = { newBuffer ->
                    val span = newBuffer.durationUs.coerceIn(20f, newBuffer.durationUs.coerceAtLeast(20f))
                    val c1 = (span * 0.2f).coerceIn(0f, span)
                    val c2 = (span * 0.8f).coerceIn(c1, span)
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.CONNECTED,
                            isCapturing = false,
                            transferProgress = 1f,
                            transferStatusText = null,
                            captureBuffer = newBuffer,
                            viewportStartUs = 0f,
                            viewportSpanUs = span,
                            cursor1Us = c1,
                            cursor2Us = c2,
                            selectedPacketId = newBuffer.decodedPackets.firstOrNull()?.id,
                            statusMessage = "Captured ${newBuffer.totalPointsLabel} (${String.format("%.0f", newBuffer.transferThroughputKbps)} KB/s)"
                        )
                    }
                    scheduleDecimation(newBuffer, 0f, span)
                },
                onFailure = { err ->
                    val nextConn = if (repository.usbClient.isOpen()) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
                    val msg = err.message ?: "Capture failed"
                    DiagnosticLogger.e("CAPTURE", msg, throwable = err)
                    _uiState.update {
                        it.copy(
                            connectionState = nextConn,
                            isCapturing = false,
                            isLiveStreaming = false,
                            autoTrigger = false,
                            transferProgress = 0f,
                            transferStatusText = null,
                            lastError = msg,
                            statusMessage = msg
                        )
                    }
                }
            )
        }
    }

    fun stopCapture() {
        repository.cancelCapture()
        captureJob?.cancel()
        liveStreamJob?.cancel()
        liveStreamJob = null
        val nextConn = if (repository.usbClient.isOpen()) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
        _uiState.update {
            it.copy(
                connectionState = nextConn,
                isCapturing = false,
                isLiveStreaming = false,
                autoTrigger = false,
                transferProgress = 0f,
                transferStatusText = null,
                statusMessage = "Capture aborted"
            )
        }
    }

    fun toggleAutoTrigger() {
        val state = _uiState.value
        if (!state.isHardwareConnected && !state.autoTrigger) {
            _uiState.update { it.copy(statusMessage = "Connect Pico 2 via USB OTG to enable Auto") }
            return
        }
        val next = !state.autoTrigger
        _uiState.update { it.copy(autoTrigger = next, isLiveStreaming = next) }
        if (next) startRepeatLoop() else stopRepeatLoop()
    }

    fun toggleLiveStream() {
        val state = _uiState.value
        if (!state.isHardwareConnected && !state.isLiveStreaming) {
            _uiState.update { it.copy(statusMessage = "Connect Pico 2 via USB OTG to stream") }
            return
        }
        val next = !state.isLiveStreaming
        _uiState.update { it.copy(isLiveStreaming = next, autoTrigger = next) }
        if (next) startRepeatLoop() else stopRepeatLoop()
    }

    private fun startRepeatLoop() {
        liveStreamJob?.cancel()
        liveStreamJob = viewModelScope.launch {
            while (isActive && _uiState.value.isLiveStreaming && _uiState.value.isHardwareConnected) {
                if (!_uiState.value.isCapturing) {
                    runCapture()
                }
                delay(500)
            }
        }
    }

    private fun stopRepeatLoop() {
        liveStreamJob?.cancel()
        liveStreamJob = null
    }

    fun setSampleRate(msps: Int) {
        val maxMsps = ((_uiState.value.deviceInfo?.maxFrequencyHz ?: 120_000_000L) / 1_000_000L).toInt()
        val clamped = msps.coerceIn(1, maxMsps.coerceAtLeast(100))
        DiagnosticLogger.i("CFG", "Sample rate set to $clamped MS/s")
        _uiState.update {
            it.copy(
                sampleRateMsps = clamped,
                showSampleRateMenu = false,
                statusMessage = "Sample rate set to $clamped MS/s"
            )
        }
    }

    fun toggleSampleRateMenu(show: Boolean) {
        _uiState.update { it.copy(showSampleRateMenu = show) }
    }

    fun setViewport(startUs: Float, spanUs: Float) {
        val buffer = _uiState.value.captureBuffer
        if (buffer.isEmpty) return
        val maxDur = buffer.durationUs.coerceAtLeast(1f)
        val clampedSpan = spanUs.coerceIn((maxDur / 500f).coerceAtLeast(0.5f), maxDur)
        val clampedStart = startUs.coerceIn(0f, (maxDur - clampedSpan).coerceAtLeast(0f))
        _uiState.update {
            it.copy(viewportStartUs = clampedStart, viewportSpanUs = clampedSpan)
        }
        scheduleDecimation(buffer, clampedStart, clampedSpan)
    }

    fun resetViewport() {
        val buffer = _uiState.value.captureBuffer
        if (buffer.isEmpty) return
        val span = buffer.durationUs.coerceAtLeast(1f)
        _uiState.update {
            it.copy(
                viewportStartUs = 0f,
                viewportSpanUs = span,
                cursor1Us = span * 0.2f,
                cursor2Us = span * 0.8f
            )
        }
        scheduleDecimation(buffer, 0f, span)
    }

    private fun scheduleDecimation(buffer: CaptureBuffer, startUs: Float, spanUs: Float) {
        decimateJob?.cancel()
        decimateJob = viewModelScope.launch {
            val traces = withContext(Dispatchers.Default) {
                WaveformDecimator.decimateViewport(buffer, startUs, spanUs, maxColumns = 680)
            }
            _uiState.update { it.copy(decimatedTraces = traces) }
        }
    }

    fun moveCursor1(us: Float) {
        val maxDur = _uiState.value.captureBuffer.durationUs.coerceAtLeast(250f)
        _uiState.update { it.copy(cursor1Us = us.coerceIn(0f, maxDur)) }
    }

    fun moveCursor2(us: Float) {
        val maxDur = _uiState.value.captureBuffer.durationUs.coerceAtLeast(250f)
        _uiState.update { it.copy(cursor2Us = us.coerceIn(0f, maxDur)) }
    }

    fun selectPacketAndJump(packet: DecodedPacket) {
        val buffer = _uiState.value.captureBuffer
        if (buffer.isEmpty) return
        val span = _uiState.value.viewportSpanUs
        val start = (packet.timestampUs - span * 0.35f)
            .coerceIn(0f, (buffer.durationUs - span).coerceAtLeast(0f))
        _uiState.update {
            it.copy(
                selectedPacketId = packet.id,
                viewportStartUs = start,
                cursor1Us = packet.timestampUs,
                currentTab = AppTab.WAVEFORM,
                statusMessage = "Jumped to ${packet.col1Value} (${packet.timeLabel})"
            )
        }
        scheduleDecimation(buffer, start, span)
    }

    fun cyclePatternBit(pinId: Int) {
        _uiState.update { state ->
            val current = state.triggerConfig.patternBits.toMutableMap()
            val prev = current[pinId] ?: PatternBit.DONT_CARE
            current[pinId] = prev.next()
            DiagnosticLogger.d("CFG", "Pattern bit GP$pinId -> ${current[pinId]?.symbol}")
            state.copy(
                triggerConfig = state.triggerConfig.copy(
                    mode = TriggerMode.PATTERN_COMPLEX,
                    patternBits = current
                )
            )
        }
    }

    fun updateTriggerMode(mode: TriggerMode) {
        DiagnosticLogger.i("CFG", "Trigger mode -> ${mode.label}")
        _uiState.update { it.copy(triggerConfig = it.triggerConfig.copy(mode = mode)) }
    }

    fun updateEdgeChannel(pinId: Int) {
        _uiState.update { it.copy(triggerConfig = it.triggerConfig.copy(edgeChannelId = pinId)) }
    }

    fun updateEdgeType(edgeType: EdgeType) {
        _uiState.update { it.copy(triggerConfig = it.triggerConfig.copy(edgeType = edgeType)) }
    }

    fun updatePreTriggerPercent(percent: Int) {
        _uiState.update {
            it.copy(triggerConfig = it.triggerConfig.copy(preTriggerPercent = percent.coerceIn(5, 95)))
        }
    }

    fun updateCaptureMode(mode: CaptureMode) {
        _uiState.update {
            val clampedSamples = it.triggerConfig.totalSamples.coerceIn(514, mode.maxSamples)
            it.copy(
                triggerConfig = it.triggerConfig.copy(
                    captureMode = mode,
                    totalSamples = clampedSamples
                )
            )
        }
        DiagnosticLogger.i("CFG", "Capture mode -> ${mode.name} (max=${mode.maxSamples} samples)")
    }

    fun toggleTriggerInverted() {
        _uiState.update {
            it.copy(triggerConfig = it.triggerConfig.copy(inverted = !it.triggerConfig.inverted))
        }
    }

    fun updateLoopCount(count: Int) {
        _uiState.update {
            it.copy(triggerConfig = it.triggerConfig.copy(loopCount = count.coerceIn(0, 255)))
        }
    }

    fun toggleChannelEnabled(pinId: Int) {
        viewModelScope.launch {
            val state = _uiState.value
            val updatedMask = state.enabledChannelMask.toMutableSet()
            if (updatedMask.contains(pinId) && updatedMask.size > 1) {
                updatedMask.remove(pinId)
            } else {
                updatedMask.add(pinId)
            }
            val updatedChannels = state.captureBuffer.channels.map { ch ->
                ch.copy(enabled = updatedMask.contains(ch.id))
            }
            val updatedBuffer = CaptureBuffer(
                sampleRateHz = state.captureBuffer.sampleRateHz,
                captureMode = state.captureBuffer.captureMode,
                totalPoints = state.captureBuffer.totalPoints,
                durationUs = state.captureBuffer.durationUs,
                bufferSizeBytes = state.captureBuffer.bufferSizeBytes,
                channels = updatedChannels,
                packedSamples = state.captureBuffer.packedSamples,
                i2cBubbles = state.captureBuffer.i2cBubbles,
                decodedPackets = state.captureBuffer.decodedPackets,
                uartPreview = state.captureBuffer.uartPreview,
                spiPreview = state.captureBuffer.spiPreview,
                transferTimeMs = state.captureBuffer.transferTimeMs,
                transferThroughputKbps = state.captureBuffer.transferThroughputKbps,
                capturedAtMillis = state.captureBuffer.capturedAtMillis
            )
            val redecoded = repository.redecodeBuffer(updatedBuffer, state.uartBaudRate)
            _uiState.update {
                it.copy(enabledChannelMask = updatedMask, captureBuffer = redecoded)
            }
            scheduleDecimation(redecoded, state.viewportStartUs, state.viewportSpanUs)
        }
    }

    fun updateI2cClock(khz: Int) {
        _uiState.update { it.copy(i2cClockKhz = khz) }
    }

    fun updateUartBaud(baud: Int) {
        viewModelScope.launch {
            val state = _uiState.value
            val redecoded = repository.redecodeBuffer(state.captureBuffer, baud)
            _uiState.update { it.copy(uartBaudRate = baud, captureBuffer = redecoded) }
        }
    }

    fun toggleExportSheet(show: Boolean) {
        _uiState.update { it.copy(showExportSheet = show) }
    }

    fun exportCapture(format: ExportFormat) {
        viewModelScope.launch {
            val state = _uiState.value
            val res = repository.exportCapture(state.captureBuffer, state.triggerConfig, format)
            res.fold(
                onSuccess = { file ->
                    _uiState.update {
                        it.copy(
                            lastExportPath = file.absolutePath,
                            showExportSheet = false,
                            statusMessage = "Saved ${file.name} (${file.length() / 1024 + 1} KB)"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            showExportSheet = false,
                            lastError = err.message,
                            statusMessage = err.message ?: "Export failed"
                        )
                    }
                }
            )
        }
    }

    fun setLogFilter(level: LogLevel?) {
        _uiState.update { it.copy(logFilterLevel = level) }
    }

    fun clearLogs() {
        DiagnosticLogger.clear()
        _uiState.update { it.copy(statusMessage = "Logs cleared") }
    }

    fun exportLogs() {
        viewModelScope.launch {
            val res = repository.exportDiagnosticLog()
            res.fold(
                onSuccess = { file ->
                    _uiState.update {
                        it.copy(
                            lastExportPath = file.absolutePath,
                            statusMessage = "Log saved: ${file.name}"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusMessage = err.message ?: "Log export failed") }
                }
            )
        }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        captureJob?.cancel()
        liveStreamJob?.cancel()
        decimateJob?.cancel()
        repository.release()
    }
}
