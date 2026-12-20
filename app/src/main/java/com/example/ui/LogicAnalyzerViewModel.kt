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
import com.example.data.I2sFormat
import com.example.data.LogEntry
import com.example.data.LogLevel
import com.example.data.LogicAnalyzerRepository
import com.example.data.LogicAnalyzerUiState
import com.example.data.LogicChannelMeta
import com.example.data.PatternBit
import com.example.data.ProtocolConfig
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

        val enabledChannels = state.activeModeChannels.filter { it.enabled }
        if (enabledChannels.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Enable at least 1 probe channel first") }
            return
        }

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

            val result = repository.captureFromHardware(
                sampleRateMsps = state.sampleRateMsps,
                triggerConfig = state.triggerConfig,
                channels = enabledChannels,
                firmwareMajorVersion = state.deviceInfo.protocolMajorVersion,
                protocolConfig = state.protocolConfig,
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
        val info = _uiState.value.deviceInfo
        val maxStandardMsps = ((info?.maxFrequencyHz ?: 200_000_000L) / 1_000_000L).toInt()
        val maxBlastMsps = ((info?.blastFrequencyHz ?: 400_000_000L) / 1_000_000L).toInt()
        val upperBound = maxOf(maxStandardMsps, maxBlastMsps).coerceAtLeast(200)
        val clamped = msps.coerceIn(1, upperBound)
        val isBlast = clamped > maxStandardMsps
        DiagnosticLogger.i("CFG", "Sample rate set to $clamped MS/s${if (isBlast) " (Blast/OC)" else ""}")
        _uiState.update {
            it.copy(
                sampleRateMsps = clamped,
                showSampleRateMenu = false,
                statusMessage = "Sample rate set to $clamped MS/s${if (isBlast) " (Blast)" else ""}"
            )
        }
    }

    fun toggleSampleRateMenu(show: Boolean) {
        _uiState.update { it.copy(showSampleRateMenu = show) }
    }

    fun setViewport(startUs: Float, spanUs: Float) {
        val buffer = _uiState.value.captureBuffer
        if (buffer.isEmpty) return
        val maxDur = buffer.durationUs.coerceAtLeast(0.1f)
        // Allow deep zoom down to ~32 individual samples across the screen (e.g. 0.16 uS at 200 MS/s)
        val minSpanUs = (32f / buffer.sampleRateMsps.coerceAtLeast(1f)).coerceAtLeast(0.08f)
        val clampedSpan = spanUs.coerceIn(minSpanUs.coerceAtMost(maxDur), maxDur)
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
            DiagnosticLogger.d("CFG", "Pattern bit ${CaptureBuffer.gpioToChannelLabel(pinId)}(GP$pinId) -> ${current[pinId]?.symbol}")
            state.copy(
                triggerConfig = state.triggerConfig.copy(
                    mode = if (state.triggerConfig.mode == TriggerMode.EDGE) TriggerMode.PATTERN_COMPLEX else state.triggerConfig.mode,
                    patternBits = current
                )
            )
        }
    }

    fun clearPatternBits() {
        _uiState.update { state ->
            state.copy(
                triggerConfig = state.triggerConfig.copy(patternBits = emptyMap()),
                statusMessage = "Pattern mask cleared (all X)"
            )
        }
    }

    fun updateTriggerMode(mode: TriggerMode) {
        DiagnosticLogger.i("CFG", "Trigger mode -> ${mode.label}")
        _uiState.update { it.copy(triggerConfig = it.triggerConfig.copy(mode = mode)) }
    }

    fun updateEdgeChannel(pinId: Int) {
        DiagnosticLogger.i("CFG", "Edge trigger -> ${CaptureBuffer.gpioToChannelLabel(pinId)}(GP$pinId)")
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

    fun updateTotalSamples(samples: Int) {
        _uiState.update { state ->
            val clamped = samples.coerceIn(514, state.triggerConfig.captureMode.maxSamples)
            DiagnosticLogger.i("CFG", "Buffer depth -> $clamped samples")
            state.copy(
                triggerConfig = state.triggerConfig.copy(totalSamples = clamped)
            )
        }
    }

    fun updateCaptureMode(mode: CaptureMode) {
        _uiState.update { state ->
            val clampedSamples = state.triggerConfig.totalSamples.coerceIn(514, mode.maxSamples)
            val allowedIds = state.allChannels.take(mode.channelCount).map { it.id }.toSet()
            val safeEdgePin = if (state.triggerConfig.edgeChannelId in allowedIds) {
                state.triggerConfig.edgeChannelId
            } else {
                state.allChannels.first().id
            }

            // Make sure newly revealed channels in wider mode default cleanly to enabled if none were enabled
            val updatedAll = state.allChannels.mapIndexed { idx, ch ->
                if (idx < mode.channelCount && idx >= state.triggerConfig.captureMode.channelCount) {
                    ch.copy(enabled = true)
                } else {
                    ch
                }
            }

            val updatedBuffer = if (state.captureBuffer.isEmpty) {
                CaptureBuffer.empty(
                    sampleRateHz = state.sampleRateMsps * 1_000_000L,
                    mode = mode,
                    channels = updatedAll.take(mode.channelCount)
                )
            } else {
                state.captureBuffer
            }

            state.copy(
                allChannels = updatedAll,
                captureBuffer = updatedBuffer,
                triggerConfig = state.triggerConfig.copy(
                    captureMode = mode,
                    totalSamples = clampedSamples,
                    edgeChannelId = safeEdgePin
                ),
                statusMessage = "Mode ${mode.channelCount} CH (${mode.maxSamples / 1024}k max)"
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

    /** Renames a probe's custom alias and propagates immediately across UI, waveform, decoder, and exports. */
    fun renameChannel(pinId: Int, newAlias: String) {
        val cleaned = newAlias.trim().take(16)
        _uiState.update { state ->
            val updatedAll = state.allChannels.map { ch ->
                if (ch.id == pinId) {
                    val fallback = "D${ch.bitIndex}"
                    ch.copy(alias = cleaned.ifBlank { fallback })
                } else {
                    ch
                }
            }
            val syncedBuffer = syncBufferChannelMeta(state.captureBuffer, updatedAll, state.triggerConfig.captureMode)
            DiagnosticLogger.i("CFG", "Renamed ${CaptureBuffer.gpioToChannelLabel(pinId)}(GP$pinId) -> \"${cleaned.ifBlank { "default" }}\"")
            state.copy(allChannels = updatedAll, captureBuffer = syncedBuffer)
        }
        val buf = _uiState.value.captureBuffer
        if (!buf.isEmpty) {
            scheduleDecimation(buf, _uiState.value.viewportStartUs, _uiState.value.viewportSpanUs)
        }
    }

    fun toggleChannelEnabled(pinId: Int) {
        viewModelScope.launch {
            val state = _uiState.value
            val modeLimit = state.triggerConfig.captureMode.channelCount
            val enabledInModeCount = state.allChannels.take(modeLimit).count { it.enabled }
            val target = state.allChannels.firstOrNull { it.id == pinId } ?: return@launch

            if (target.enabled && enabledInModeCount <= 1) {
                _uiState.update { it.copy(statusMessage = "At least 1 channel must remain enabled") }
                return@launch
            }

            val updatedAll = state.allChannels.map { ch ->
                if (ch.id == pinId) ch.copy(enabled = !ch.enabled) else ch
            }
            val syncedBuffer = syncBufferChannelMeta(state.captureBuffer, updatedAll, state.triggerConfig.captureMode)
            val redecoded = repository.redecodeBuffer(syncedBuffer, state.protocolConfig)
            _uiState.update {
                it.copy(allChannels = updatedAll, captureBuffer = redecoded)
            }
            if (!redecoded.isEmpty) {
                scheduleDecimation(redecoded, state.viewportStartUs, state.viewportSpanUs)
            }
        }
    }

    private fun syncBufferChannelMeta(
        buffer: CaptureBuffer,
        allChannels: List<LogicChannelMeta>,
        captureMode: CaptureMode
    ): CaptureBuffer {
        val byId = allChannels.associateBy { it.id }
        val updatedChannels = if (buffer.isEmpty) {
            allChannels.take(captureMode.channelCount)
        } else {
            buffer.channels.map { existing ->
                val meta = byId[existing.id]
                if (meta != null) {
                    existing.copy(alias = meta.alias, enabled = meta.enabled, color = meta.color)
                } else {
                    existing
                }
            }
        }
        return CaptureBuffer(
            sampleRateHz = buffer.sampleRateHz,
            captureMode = buffer.captureMode,
            totalPoints = buffer.totalPoints,
            durationUs = buffer.durationUs,
            bufferSizeBytes = buffer.bufferSizeBytes,
            channels = updatedChannels,
            packedSamples = buffer.packedSamples,
            i2cBubbles = buffer.i2cBubbles,
            uartBubbles = buffer.uartBubbles,
            spiBubbles = buffer.spiBubbles,
            i2sBubbles = buffer.i2sBubbles,
            i2cPackets = buffer.i2cPackets,
            uartPackets = buffer.uartPackets,
            spiPackets = buffer.spiPackets,
            i2sPackets = buffer.i2sPackets,
            decodedPackets = buffer.decodedPackets,
            uartPreview = buffer.uartPreview,
            spiPreview = buffer.spiPreview,
            i2sPreview = buffer.i2sPreview,
            transferTimeMs = buffer.transferTimeMs,
            transferThroughputKbps = buffer.transferThroughputKbps,
            capturedAtMillis = buffer.capturedAtMillis
        )
    }

    fun updateI2cConfig(
        enabled: Boolean = _uiState.value.protocolConfig.i2c.enabled,
        sclChannelId: Int = _uiState.value.protocolConfig.i2c.sclChannelId,
        sdaChannelId: Int = _uiState.value.protocolConfig.i2c.sdaChannelId,
        clockKhz: Int = _uiState.value.protocolConfig.i2c.clockKhz
    ) {
        updateProtocolConfig { cfg ->
            cfg.copy(
                i2c = cfg.i2c.copy(
                    enabled = enabled,
                    sclChannelId = sclChannelId,
                    sdaChannelId = sdaChannelId,
                    clockKhz = clockKhz
                )
            )
        }
        DiagnosticLogger.i(
            "CFG",
            "I2C: enabled=$enabled SCL=${CaptureBuffer.gpioToChannelLabel(sclChannelId)}(GP$sclChannelId) SDA=${CaptureBuffer.gpioToChannelLabel(sdaChannelId)}(GP$sdaChannelId) ${clockKhz}kHz"
        )
    }

    fun updateUartConfig(
        enabled: Boolean = _uiState.value.protocolConfig.uart.enabled,
        rxChannelId: Int = _uiState.value.protocolConfig.uart.rxChannelId,
        baudRate: Int = _uiState.value.protocolConfig.uart.baudRate
    ) {
        updateProtocolConfig { cfg ->
            cfg.copy(
                uart = cfg.uart.copy(
                    enabled = enabled,
                    rxChannelId = rxChannelId,
                    baudRate = baudRate
                )
            )
        }
        DiagnosticLogger.i(
            "CFG",
            "UART: enabled=$enabled RX=${CaptureBuffer.gpioToChannelLabel(rxChannelId)}(GP$rxChannelId) ${baudRate}bps"
        )
    }

    fun updateSpiConfig(
        enabled: Boolean = _uiState.value.protocolConfig.spi.enabled,
        sckChannelId: Int = _uiState.value.protocolConfig.spi.sckChannelId,
        mosiChannelId: Int = _uiState.value.protocolConfig.spi.mosiChannelId,
        misoChannelId: Int? = _uiState.value.protocolConfig.spi.misoChannelId,
        csChannelId: Int? = _uiState.value.protocolConfig.spi.csChannelId
    ) {
        updateProtocolConfig { cfg ->
            cfg.copy(
                spi = cfg.spi.copy(
                    enabled = enabled,
                    sckChannelId = sckChannelId,
                    mosiChannelId = mosiChannelId,
                    misoChannelId = misoChannelId,
                    csChannelId = csChannelId
                )
            )
        }
        val misoText = misoChannelId?.let { "${CaptureBuffer.gpioToChannelLabel(it)}(GP$it)" } ?: "off"
        val csText = csChannelId?.let { "${CaptureBuffer.gpioToChannelLabel(it)}(GP$it)" } ?: "off"
        DiagnosticLogger.i(
            "CFG",
            "SPI: enabled=$enabled SCK=${CaptureBuffer.gpioToChannelLabel(sckChannelId)}(GP$sckChannelId) MOSI=${CaptureBuffer.gpioToChannelLabel(mosiChannelId)}(GP$mosiChannelId) MISO=$misoText CS=$csText"
        )
    }

    fun updateI2sConfig(
        enabled: Boolean = _uiState.value.protocolConfig.i2s.enabled,
        bclkChannelId: Int = _uiState.value.protocolConfig.i2s.bclkChannelId,
        wsChannelId: Int = _uiState.value.protocolConfig.i2s.wsChannelId,
        sdChannelId: Int = _uiState.value.protocolConfig.i2s.sdChannelId,
        wordBits: Int = _uiState.value.protocolConfig.i2s.wordBits,
        format: I2sFormat = _uiState.value.protocolConfig.i2s.format
    ) {
        updateProtocolConfig { cfg ->
            cfg.copy(
                i2s = cfg.i2s.copy(
                    enabled = enabled,
                    bclkChannelId = bclkChannelId,
                    wsChannelId = wsChannelId,
                    sdChannelId = sdChannelId,
                    wordBits = wordBits,
                    format = format
                )
            )
        }
        DiagnosticLogger.i(
            "CFG",
            "I2S: enabled=$enabled BCLK=${CaptureBuffer.gpioToChannelLabel(bclkChannelId)}(GP$bclkChannelId) WS=${CaptureBuffer.gpioToChannelLabel(wsChannelId)}(GP$wsChannelId) SD=${CaptureBuffer.gpioToChannelLabel(sdChannelId)}(GP$sdChannelId) ${wordBits}b ${format.label}"
        )
    }

    private fun updateProtocolConfig(transform: (ProtocolConfig) -> ProtocolConfig) {
        val nextConfig = transform(_uiState.value.protocolConfig)
        _uiState.update { it.copy(protocolConfig = nextConfig) }
        val buffer = _uiState.value.captureBuffer
        if (!buffer.isEmpty) {
            viewModelScope.launch {
                val redecoded = repository.redecodeBuffer(buffer, nextConfig)
                _uiState.update {
                    it.copy(
                        captureBuffer = redecoded,
                        selectedPacketId = redecoded.decodedPackets.firstOrNull()?.id
                    )
                }
            }
        }
    }

    fun updateI2cClock(khz: Int) = updateI2cConfig(clockKhz = khz)

    fun updateUartBaud(baud: Int) = updateUartConfig(baudRate = baud)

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
