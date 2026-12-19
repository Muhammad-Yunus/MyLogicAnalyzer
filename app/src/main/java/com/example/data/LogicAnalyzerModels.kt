package com.example.data

import androidx.compose.ui.graphics.Color

enum class AppTab {
    WAVEFORM,
    DECODER,
    TRIGGER,
    SETTINGS
}

enum class ConnectionState(val badgeLabel: String) {
    DISCONNECTED("Disconnected"),
    PERMISSION_REQUIRED("Grant USB"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected"),
    CAPTURING("Capturing…"),
    TRANSFERRING("Reading…"),
    ERROR("USB Error")
}

/**
 * Native capture width modes in gusmanb/logicanalyzer firmware.
 * Channel selection for 8ch/16ch modes must be contiguous starting from base pin.
 */
enum class CaptureMode(val wireValue: Int, val channelCount: Int, val bytesPerSample: Int, val maxSamples: Int) {
    MODE_8CH(0, 8, 1, 131_071),
    MODE_16CH(1, 16, 2, 65_535),
    MODE_24CH(2, 24, 4, 32_767)
}

enum class TriggerMode(val wireValue: Int, val label: String) {
    EDGE(0, "Edge"),
    PATTERN_COMPLEX(1, "Pattern"),
    PATTERN_FAST(2, "Blast")
}

enum class EdgeType(val label: String, val symbol: String) {
    RISING("Rising", "↗"),
    FALLING("Falling", "↘")
}

enum class PatternBit(val symbol: String) {
    DONT_CARE("X"),
    HIGH("1"),
    LOW("0");

    fun next(): PatternBit = when (this) {
        DONT_CARE -> HIGH
        HIGH -> LOW
        LOW -> DONT_CARE
    }
}

enum class ExportFormat(val extension: String, val label: String) {
    LAC(".lac", "gusmanb (.lac)"),
    SIGROK(".sr", "sigrok (.sr)"),
    CSV(".csv", "CSV (.csv)")
}

enum class BubbleKind {
    START_STOP,
    ADDRESS,
    DATA,
    ACK,
    NACK
}

/**
 * Metadata for a physical GPIO channel mapped to a bit position inside `CaptureBuffer.packedSamples`.
 */
data class LogicChannelMeta(
    val id: Int,          // Physical GPIO pin index (0..23)
    val bitIndex: Int,    // Bit index inside packedSamples Int (0..23)
    val pinLabel: String, // e.g., "GP2"
    val alias: String,    // e.g., "SCL"
    val color: Color,
    val enabled: Boolean = true
)

data class I2cBubble(
    val id: String,
    val startUs: Float,
    val endUs: Float,
    val label: String,
    val kind: BubbleKind
)

data class DecodedPacket(
    val id: String,
    val timestampUs: Float,
    val timeLabel: String,
    val col1Header: String,
    val col1Value: String,
    val col2Header: String?,
    val col2Value: String?,
    val statusBadge: String?,
    val rawHex: String,
    val protocol: String
)

data class UartPreview(
    val pinLabel: String,
    val baudRate: Int,
    val asciiText: String,
    val hexPreview: String,
    val byteCount: Int
)

data class SpiPreview(
    val sckLabel: String,
    val mosiLabel: String,
    val hexPreview: String,
    val byteCount: Int
)

/**
 * Compact, zero-boxing storage for real hardware captures read from Pico 2 (RP2350) SRAM.
 * Every element in `packedSamples` holds up to 24 channels in bits 0..23.
 */
class CaptureBuffer(
    val sampleRateHz: Long,
    val captureMode: CaptureMode,
    val totalPoints: Int,
    val durationUs: Float,
    val bufferSizeBytes: Int,
    val channels: List<LogicChannelMeta>,
    val packedSamples: IntArray,
    val i2cBubbles: List<I2cBubble>,
    val decodedPackets: List<DecodedPacket>,
    val uartPreview: UartPreview?,
    val spiPreview: SpiPreview?,
    val transferTimeMs: Long,
    val transferThroughputKbps: Float,
    val capturedAtMillis: Long
) {
    val isEmpty: Boolean get() = totalPoints <= 0 || packedSamples.isEmpty()
    val sampleRateMsps: Float get() = sampleRateHz / 1_000_000f
    val bufferSizeKb: Int get() = (bufferSizeBytes + 1023) / 1024
    val bufferFillPercent: Int
        get() = if (captureMode.maxSamples > 0 && totalPoints > 0) {
            ((totalPoints.toLong() * 100L) / captureMode.maxSamples).toInt().coerceIn(0, 100)
        } else 0
    val totalPointsLabel: String
        get() = when {
            totalPoints <= 0 -> "0 Pts"
            totalPoints >= 1000 -> String.format("%.1f kPts", totalPoints / 1000f)
            else -> "$totalPoints Pts"
        }

    companion object {
        fun empty(sampleRateHz: Long = 100_000_000L, mode: CaptureMode = CaptureMode.MODE_8CH): CaptureBuffer =
            CaptureBuffer(
                sampleRateHz = sampleRateHz,
                captureMode = mode,
                totalPoints = 0,
                durationUs = 0f,
                bufferSizeBytes = 0,
                channels = defaultChannels(),
                packedSamples = IntArray(0),
                i2cBubbles = emptyList(),
                decodedPackets = emptyList(),
                uartPreview = null,
                spiPreview = null,
                transferTimeMs = 0L,
                transferThroughputKbps = 0f,
                capturedAtMillis = 0L
            )

        fun defaultChannels(): List<LogicChannelMeta> = listOf(
            LogicChannelMeta(2, 0, "GP2", "SCL", com.example.ui.theme.ChannelCyan, true),
            LogicChannelMeta(3, 1, "GP3", "SDA", com.example.ui.theme.ChannelAmber, true),
            LogicChannelMeta(4, 2, "GP4", "UART RX", com.example.ui.theme.ChannelMagenta, true),
            LogicChannelMeta(5, 3, "GP5", "SPI SCK", com.example.ui.theme.ChannelGreen, true),
            LogicChannelMeta(6, 4, "GP6", "SPI MOSI", com.example.ui.theme.ChannelPurple, true),
        )
    }
}

data class DeviceInfo(
    val name: String,
    val firmwareVersion: String,
    val protocolMajorVersion: Int,
    val maxFrequencyHz: Long,
    val blastFrequencyHz: Long,
    val channelCount: Int,
    val maxSamples8Ch: Int,
    val usbVidPid: String
)

data class TriggerConfig(
    val mode: TriggerMode = TriggerMode.EDGE,
    val edgeChannelId: Int = 2,
    val edgeType: EdgeType = EdgeType.RISING,
    val preTriggerPercent: Int = 25,
    val totalSamples: Int = 32_768,
    val captureMode: CaptureMode = CaptureMode.MODE_8CH,
    val patternBits: Map<Int, PatternBit> = mapOf(
        2 to PatternBit.DONT_CARE,
        3 to PatternBit.HIGH,
        4 to PatternBit.LOW,
        5 to PatternBit.DONT_CARE,
    ),
    val inverted: Boolean = false,
    val loopCount: Int = 0
)

/**
 * Decimated channel trace segment bucketed to display pixel columns (O(screenWidth)).
 * Each pixel column records start/end levels plus whether a high/low transition occurred inside it.
 */
class DecimatedChannelTrace(
    val channel: LogicChannelMeta,
    val columnCount: Int,
    val minLevel: ByteArray, // 0 or 1 observed inside column
    val maxLevel: ByteArray, // 0 or 1 observed inside column
    val exitLevel: ByteArray // level at end of column (for step connection)
)

data class LogicAnalyzerUiState(
    val currentTab: AppTab = AppTab.WAVEFORM,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val transferProgress: Float = 0f,
    val transferStatusText: String? = null,
    val isCapturing: Boolean = false,
    val isLiveStreaming: Boolean = false,
    val autoTrigger: Boolean = false,
    val sampleRateMsps: Int = 100,
    val availableSampleRatesMsps: List<Int> = listOf(1, 5, 10, 20, 25, 50, 100, 120),
    val deviceInfo: DeviceInfo? = null,
    val captureBuffer: CaptureBuffer = CaptureBuffer.empty(),
    val decimatedTraces: List<DecimatedChannelTrace> = emptyList(),
    val triggerConfig: TriggerConfig = TriggerConfig(),
    val viewportStartUs: Float = 0f,
    val viewportSpanUs: Float = 250f,
    val cursor1Us: Float = 50.0f,
    val cursor2Us: Float = 200.0f,
    val selectedPacketId: String? = null,
    val statusMessage: String? = null,
    val lastError: String? = null,
    val lastExportPath: String? = null,
    val showSampleRateMenu: Boolean = false,
    val showExportSheet: Boolean = false,
    val enabledChannelMask: Set<Int> = setOf(2, 3, 4, 5, 6),
    val i2cClockKhz: Int = 100,
    val uartBaudRate: Int = 115200,
    val logFilterLevel: LogLevel? = null
) {
    val isHardwareConnected: Boolean
        get() = connectionState == ConnectionState.CONNECTED ||
            connectionState == ConnectionState.CAPTURING ||
            connectionState == ConnectionState.TRANSFERRING

    val deltaTimeUs: Float get() = kotlin.math.abs(cursor2Us - cursor1Us)
    val deltaFreqKhz: Float get() = if (deltaTimeUs > 0.001f) 1000f / deltaTimeUs else 0f
}
