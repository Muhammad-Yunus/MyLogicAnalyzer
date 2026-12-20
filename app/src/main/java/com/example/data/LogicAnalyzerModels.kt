package com.example.data

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.ChannelAmber
import com.example.ui.theme.ChannelCyan
import com.example.ui.theme.ChannelGreen
import com.example.ui.theme.ChannelMagenta
import com.example.ui.theme.ChannelPurple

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
 */
enum class CaptureMode(val wireValue: Int, val channelCount: Int, val bytesPerSample: Int, val maxSamples: Int) {
    MODE_8CH(0, 8, 1, 131_071),
    MODE_16CH(1, 16, 2, 65_535),
    MODE_24CH(2, 24, 4, 32_767)
}

enum class TriggerMode(val wireValue: Int, val label: String) {
    EDGE(0, "Edge"),
    PATTERN_COMPLEX(1, "Pattern"),
    PATTERN_FAST(2, "Fast")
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
    val id: Int,          // Physical GPIO pin number on RP2350 (2..22, 26..28)
    val bitIndex: Int,    // Logical channel index (0..23) & bit index in packedSamples
    val pinLabel: String, // Logical channel name: "CH0".."CH23"
    val alias: String,    // User-editable label, e.g., "SCL"
    val color: Color,
    val enabled: Boolean = true
) {
    /** Physical Raspberry Pi Pico 2 GPIO pin mapped by gusmanb firmware `pinMap[]`. */
    val gpioLabel: String get() = "GP$id"
}

data class I2cConfig(
    val enabled: Boolean = false,
    val sclChannelId: Int = 2,
    val sdaChannelId: Int = 3,
    val clockKhz: Int = 100
)

data class UartConfig(
    val enabled: Boolean = false,
    val rxChannelId: Int = 4,
    val baudRate: Int = 115200
)

data class SpiConfig(
    val enabled: Boolean = false,
    val sckChannelId: Int = 5,
    val mosiChannelId: Int = 6,
    val misoChannelId: Int? = null,
    val csChannelId: Int? = null
)

enum class I2sFormat(val label: String) {
    PHILIPS("Philips I2S"),
    LEFT_JUSTIFIED("Left-Justified")
}

data class I2sConfig(
    val enabled: Boolean = false,
    val bclkChannelId: Int = 2, // CH0 (GP2)
    val wsChannelId: Int = 3,   // CH1 (GP3)
    val sdChannelId: Int = 4,   // CH2 (GP4)
    val wordBits: Int = 16,
    val format: I2sFormat = I2sFormat.PHILIPS
)

data class ProtocolConfig(
    val i2c: I2cConfig = I2cConfig(),
    val uart: UartConfig = UartConfig(),
    val spi: SpiConfig = SpiConfig(),
    val i2s: I2sConfig = I2sConfig()
) {
    fun summarySubtitle(): String {
        val parts = buildList {
            if (i2c.enabled) add("I2C (${CaptureBuffer.gpioToChannelLabel(i2c.sclChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2c.sdaChannelId)})")
            if (uart.enabled) add("UART (${CaptureBuffer.gpioToChannelLabel(uart.rxChannelId)})")
            if (spi.enabled) add("SPI (${CaptureBuffer.gpioToChannelLabel(spi.sckChannelId)}/${CaptureBuffer.gpioToChannelLabel(spi.mosiChannelId)})")
            if (i2s.enabled) add("I2S (${CaptureBuffer.gpioToChannelLabel(i2s.bclkChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.wsChannelId)}/${CaptureBuffer.gpioToChannelLabel(i2s.sdChannelId)})")
        }
        return if (parts.isEmpty()) "All protocol decoders disabled" else parts.joinToString(" • ")
    }
}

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
    val misoLabel: String?,
    val hexPreview: String,
    val misoHexPreview: String?,
    val byteCount: Int
)

data class I2sPreview(
    val bclkLabel: String,
    val wsLabel: String,
    val sdLabel: String,
    val wordBits: Int,
    val formatLabel: String,
    val estimatedFsHz: Float?,
    val hexPreview: String,
    val sampleCount: Int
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
    val uartBubbles: List<I2cBubble> = emptyList(),
    val spiBubbles: List<I2cBubble> = emptyList(),
    val i2sBubbles: List<I2cBubble> = emptyList(),
    val i2cPackets: List<DecodedPacket> = emptyList(),
    val uartPackets: List<DecodedPacket> = emptyList(),
    val spiPackets: List<DecodedPacket> = emptyList(),
    val i2sPackets: List<DecodedPacket> = emptyList(),
    val decodedPackets: List<DecodedPacket>,
    val uartPreview: UartPreview?,
    val spiPreview: SpiPreview?,
    val i2sPreview: I2sPreview? = null,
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
        /** Official RP2350/Pico `pinMap[]` from `gusmanb/logicanalyzer` firmware (24 channels). */
        val PICO2_PIN_MAP: IntArray = intArrayOf(
            2, 3, 4, 5, 6, 7, 8, 9,
            10, 11, 12, 13, 14, 15, 16, 17,
            18, 19, 20, 21, 22, 26, 27, 28
        )

        private val CHANNEL_PALETTE = listOf(
            ChannelCyan,
            ChannelAmber,
            ChannelMagenta,
            ChannelGreen,
            ChannelPurple,
            Color(0xFFFB923C), // Orange
            Color(0xFF2DD4BF), // Teal
            Color(0xFFF472B6), // Rose
            Color(0xFF60A5FA), // Sky Blue
            Color(0xFFA3E635), // Lime
            Color(0xFFC084FC), // Violet
            Color(0xFFFBBF24)  // Gold
        )

        fun gpioToChannelIndex(gpioPin: Int): Int {
            val idx = PICO2_PIN_MAP.indexOf(gpioPin)
            return if (idx >= 0) idx else 0
        }

        fun gpioToChannelLabel(gpioPin: Int): String = "CH${gpioToChannelIndex(gpioPin)}"

        fun allChannels24(): List<LogicChannelMeta> = PICO2_PIN_MAP.mapIndexed { idx, gpio ->
            val defaultAlias = when (gpio) {
                2 -> "SCL"
                3 -> "SDA"
                4 -> "UART RX"
                5 -> "SPI SCK"
                6 -> "SPI MOSI"
                else -> "D$idx"
            }
            LogicChannelMeta(
                id = gpio,
                bitIndex = idx,
                pinLabel = "CH$idx",
                alias = defaultAlias,
                color = CHANNEL_PALETTE[idx % CHANNEL_PALETTE.size],
                enabled = idx < 8 // All 8 channels in default MODE_8CH start enabled
            )
        }

        fun defaultChannelsForMode(mode: CaptureMode): List<LogicChannelMeta> =
            allChannels24().take(mode.channelCount)

        fun empty(
            sampleRateHz: Long = 100_000_000L,
            mode: CaptureMode = CaptureMode.MODE_8CH,
            channels: List<LogicChannelMeta> = defaultChannelsForMode(mode)
        ): CaptureBuffer = CaptureBuffer(
            sampleRateHz = sampleRateHz,
            captureMode = mode,
            totalPoints = 0,
            durationUs = 0f,
            bufferSizeBytes = 0,
            channels = channels,
            packedSamples = IntArray(0),
            i2cBubbles = emptyList(),
            decodedPackets = emptyList(),
            uartPreview = null,
            spiPreview = null,
            transferTimeMs = 0L,
            transferThroughputKbps = 0f,
            capturedAtMillis = 0L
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
    val edgeChannelId: Int = 2, // CH0 (GP2)
    val edgeType: EdgeType = EdgeType.RISING,
    val preTriggerPercent: Int = 25,
    val totalSamples: Int = 32_767, // Exact 32k preset match (safe for 8/16/24 CH modes)
    val captureMode: CaptureMode = CaptureMode.MODE_8CH,
    val patternBits: Map<Int, PatternBit> = emptyMap(),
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
    val availableSampleRatesMsps: List<Int> = listOf(1, 5, 10, 20, 25, 50, 100, 120, 150, 200, 250, 400),
    val deviceInfo: DeviceInfo? = null,
    val allChannels: List<LogicChannelMeta> = CaptureBuffer.allChannels24(),
    val captureBuffer: CaptureBuffer = CaptureBuffer.empty(),
    val decimatedTraces: List<DecimatedChannelTrace> = emptyList(),
    val triggerConfig: TriggerConfig = TriggerConfig(),
    val protocolConfig: ProtocolConfig = ProtocolConfig(),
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
    val logFilterLevel: LogLevel? = null
) {
    /** Channels available in the currently selected capture width mode (8, 16, or 24). */
    val activeModeChannels: List<LogicChannelMeta>
        get() = allChannels.take(triggerConfig.captureMode.channelCount)

    val i2cClockKhz: Int get() = protocolConfig.i2c.clockKhz
    val uartBaudRate: Int get() = protocolConfig.uart.baudRate

    val isHardwareConnected: Boolean
        get() = connectionState == ConnectionState.CONNECTED ||
            connectionState == ConnectionState.CAPTURING ||
            connectionState == ConnectionState.TRANSFERRING

    val deltaTimeUs: Float get() = kotlin.math.abs(cursor2Us - cursor1Us)
    val deltaFreqKhz: Float get() = if (deltaTimeUs > 0.001f) 1000f / deltaTimeUs else 0f

    fun channelById(gpioId: Int): LogicChannelMeta? = allChannels.firstOrNull { it.id == gpioId }
}
