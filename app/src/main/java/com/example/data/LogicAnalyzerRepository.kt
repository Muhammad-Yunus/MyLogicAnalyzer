package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Hardware-only repository bridging [GusmanbUsbClient], [ProtocolDecoderEngine],
 * and streaming file exporters (.lac, sigrok .sr, .csv, diagnostic log .txt).
 * Contains zero mock/dummy data generators.
 */
class LogicAnalyzerRepository(private val context: Context) {

    val usbClient = GusmanbUsbClient(context)

    fun emptyCapture(sampleRateMsps: Int = 100, mode: CaptureMode = CaptureMode.MODE_8CH): CaptureBuffer =
        CaptureBuffer.empty(sampleRateHz = sampleRateMsps * 1_000_000L, mode = mode)

    /**
     * Performs a real hardware acquisition against the connected Pico 2 (RP2350),
     * then decodes I2C, UART, and SPI on [Dispatchers.Default].
     */
    suspend fun captureFromHardware(
        sampleRateMsps: Int,
        triggerConfig: TriggerConfig,
        channels: List<LogicChannelMeta>,
        firmwareMajorVersion: Int,
        protocolConfig: ProtocolConfig,
        onStageChanged: (ConnectionState, String) -> Unit,
        onProgress: (Float) -> Unit
    ): Result<CaptureBuffer> {
        val rawResult = usbClient.executeCapture(
            sampleRateHz = sampleRateMsps * 1_000_000L,
            triggerConfig = triggerConfig,
            channels = channels,
            firmwareMajorVersion = firmwareMajorVersion,
            onStageChanged = onStageChanged,
            onProgress = onProgress
        ).getOrElse { err ->
            return Result.failure(err)
        }

        val buffer = withContext(Dispatchers.Default) {
            val decoded = ProtocolDecoderEngine.decodeAll(
                packedSamples = rawResult.packedSamples,
                sampleRateHz = rawResult.sampleRateHz,
                channels = rawResult.channels,
                protocolConfig = protocolConfig
            )
            val durationUs = if (rawResult.sampleRateHz > 0L) {
                (rawResult.packedSamples.size.toFloat() / rawResult.sampleRateHz.toFloat()) * 1_000_000f
            } else 0f

            CaptureBuffer(
                sampleRateHz = rawResult.sampleRateHz,
                captureMode = rawResult.captureMode,
                totalPoints = rawResult.packedSamples.size,
                durationUs = durationUs,
                bufferSizeBytes = rawResult.rawBytesReceived,
                channels = rawResult.channels,
                packedSamples = rawResult.packedSamples,
                i2cBubbles = decoded.i2cBubbles,
                uartBubbles = decoded.uartBubbles,
                spiBubbles = decoded.spiBubbles,
                i2sBubbles = decoded.i2sBubbles,
                i2cPackets = decoded.i2cPackets,
                uartPackets = decoded.uartPackets,
                spiPackets = decoded.spiPackets,
                i2sPackets = decoded.i2sPackets,
                decodedPackets = decoded.packets,
                uartPreview = decoded.uartPreview,
                spiPreview = decoded.spiPreview,
                i2sPreview = decoded.i2sPreview,
                transferTimeMs = rawResult.transferTimeMs,
                transferThroughputKbps = rawResult.throughputKbps,
                capturedAtMillis = System.currentTimeMillis()
            )
        }
        return Result.success(buffer)
    }

    /**
     * Re-runs real protocol decoders on the existing in-memory hardware buffer
     * when the user toggles protocols, reassigns pins, renames probes, or adjusts baud rate.
     */
    suspend fun redecodeBuffer(buffer: CaptureBuffer, protocolConfig: ProtocolConfig): CaptureBuffer =
        withContext(Dispatchers.Default) {
            if (buffer.isEmpty) return@withContext buffer
            val decoded = ProtocolDecoderEngine.decodeAll(
                packedSamples = buffer.packedSamples,
                sampleRateHz = buffer.sampleRateHz,
                channels = buffer.channels,
                protocolConfig = protocolConfig
            )
            CaptureBuffer(
                sampleRateHz = buffer.sampleRateHz,
                captureMode = buffer.captureMode,
                totalPoints = buffer.totalPoints,
                durationUs = buffer.durationUs,
                bufferSizeBytes = buffer.bufferSizeBytes,
                channels = buffer.channels,
                packedSamples = buffer.packedSamples,
                i2cBubbles = decoded.i2cBubbles,
                uartBubbles = decoded.uartBubbles,
                spiBubbles = decoded.spiBubbles,
                i2sBubbles = decoded.i2sBubbles,
                i2cPackets = decoded.i2cPackets,
                uartPackets = decoded.uartPackets,
                spiPackets = decoded.spiPackets,
                i2sPackets = decoded.i2sPackets,
                decodedPackets = decoded.packets,
                uartPreview = decoded.uartPreview,
                spiPreview = decoded.spiPreview,
                i2sPreview = decoded.i2sPreview,
                transferTimeMs = buffer.transferTimeMs,
                transferThroughputKbps = buffer.transferThroughputKbps,
                capturedAtMillis = buffer.capturedAtMillis
            )
        }

    fun cancelCapture() {
        usbClient.cancelCapture()
    }

    /**
     * Streams capture buffer directly to disk without building massive intermediate Strings/JSONObjects.
     */
    suspend fun exportCapture(
        buffer: CaptureBuffer,
        triggerConfig: TriggerConfig,
        format: ExportFormat
    ): Result<File> = withContext(Dispatchers.IO) {
        if (buffer.isEmpty) {
            return@withContext Result.failure(IllegalStateException("Capture buffer is empty — nothing to export"))
        }
        try {
            val exportDir = File(context.cacheDir, "captures").apply { mkdirs() }
            val rateLabel = String.format(Locale.US, "%.0fMSps", buffer.sampleRateMsps)
            val fileName = "pico2_${rateLabel}_${System.currentTimeMillis()}${format.extension}"
            val outFile = File(exportDir, fileName)

            when (format) {
                ExportFormat.LAC -> writeLacStream(outFile, buffer, triggerConfig)
                ExportFormat.SIGROK -> writeSigrokStream(outFile, buffer)
                ExportFormat.CSV -> writeCsvStream(outFile, buffer)
            }
            DiagnosticLogger.i("EXPORT", "Exported ${outFile.name} (${outFile.length()} bytes)")
            Result.success(outFile)
        } catch (t: Throwable) {
            DiagnosticLogger.e("EXPORT", "Failed exporting ${format.label}", throwable = t)
            Result.failure(t)
        }
    }

    suspend fun exportDiagnosticLog(): Result<File> = withContext(Dispatchers.IO) {
        try {
            val exportDir = File(context.cacheDir, "logs").apply { mkdirs() }
            val file = File(exportDir, "pico2_diag_${System.currentTimeMillis()}.txt")
            file.writeText(DiagnosticLogger.exportAsText())
            DiagnosticLogger.i("EXPORT", "Saved diagnostic log: ${file.name}")
            Result.success(file)
        } catch (t: Throwable) {
            DiagnosticLogger.e("EXPORT", "Failed saving diagnostic log", throwable = t)
            Result.failure(t)
        }
    }

    private fun writeLacStream(file: File, buffer: CaptureBuffer, triggerConfig: TriggerConfig) {
        val preSamples = (buffer.totalPoints.toLong() * triggerConfig.preTriggerPercent / 100L).toInt()
        val postSamples = (buffer.totalPoints - preSamples).coerceAtLeast(0)
        BufferedWriter(OutputStreamWriter(FileOutputStream(file), Charsets.UTF_8), 32 * 1024).use { w ->
            w.write("{\"Format\":\"gusmanb-logicanalyzer-v6\",")
            w.write("\"Frequency\":${buffer.sampleRateHz},")
            w.write("\"PreSamples\":$preSamples,")
            w.write("\"PostSamples\":$postSamples,")
            w.write("\"LoopCount\":${triggerConfig.loopCount},")
            w.write("\"CaptureMode\":${buffer.captureMode.wireValue},")
            w.write("\"Channels\":[")
            buffer.channels.forEachIndexed { idx, ch ->
                if (idx > 0) w.write(",")
                val safeName = "${ch.pinLabel} (${ch.alias})".replace("\\", "\\\\").replace("\"", "\\\"")
                w.write("{\"ChannelNumber\":${ch.id},\"ChannelName\":\"$safeName\",\"Enabled\":${ch.enabled}}")
            }
            w.write("],\"Samples\":[")
            val samples = buffer.packedSamples
            for (i in samples.indices) {
                if (i > 0) w.write(",")
                w.write(samples[i].toString())
            }
            w.write("]}")
        }
    }

    private fun writeSigrokStream(file: File, buffer: CaptureBuffer) {
        val unitSize = buffer.captureMode.bytesPerSample
        val metadata = buildString {
            appendLine("[global]")
            appendLine("sigrok version=0.5.2")
            appendLine()
            appendLine("[device 1]")
            appendLine("capturefile=logic-1")
            appendLine("total probes=${buffer.channels.size}")
            appendLine("samplerate=${buffer.sampleRateHz} Hz")
            appendLine("total analog=0")
            buffer.channels.forEachIndexed { idx, ch ->
                appendLine("probe${idx + 1}=${ch.pinLabel}_${ch.alias}")
            }
            appendLine("unitsize=$unitSize")
        }

        ZipOutputStream(BufferedOutputStream(FileOutputStream(file), 32 * 1024)).use { zip ->
            zip.putNextEntry(ZipEntry("version"))
            zip.write("2".toByteArray(Charsets.US_ASCII))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("metadata"))
            zip.write(metadata.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("logic-1-1"))
            val chunk = ByteArray(16 * 1024)
            var outPos = 0
            val samples = buffer.packedSamples
            for (s in samples) {
                if (outPos + unitSize > chunk.size) {
                    zip.write(chunk, 0, outPos)
                    outPos = 0
                }
                chunk[outPos++] = (s and 0xFF).toByte()
                if (unitSize >= 2) chunk[outPos++] = ((s shr 8) and 0xFF).toByte()
                if (unitSize >= 4) {
                    chunk[outPos++] = ((s shr 16) and 0xFF).toByte()
                    chunk[outPos++] = 0
                }
            }
            if (outPos > 0) zip.write(chunk, 0, outPos)
            zip.closeEntry()
        }
    }

    private fun writeCsvStream(file: File, buffer: CaptureBuffer) {
        val usPerSample = if (buffer.sampleRateHz > 0L) 1_000_000.0 / buffer.sampleRateHz.toDouble() else 0.0
        BufferedWriter(OutputStreamWriter(FileOutputStream(file), Charsets.UTF_8), 32 * 1024).use { w ->
            w.write("time_us")
            buffer.channels.forEach {
                val safeAlias = it.alias.replace(",", "_").replace("\n", "")
                w.write(",${it.pinLabel}_$safeAlias")
            }
            w.newLine()
            val samples = buffer.packedSamples
            val masks = IntArray(buffer.channels.size) { idx -> 1 shl buffer.channels[idx].bitIndex }
            for (i in samples.indices) {
                val word = samples[i]
                w.write(String.format(Locale.US, "%.4f", i * usPerSample))
                for (m in masks) {
                    w.write(if ((word and m) != 0) ",1" else ",0")
                }
                w.newLine()
            }
        }
    }

    fun release() {
        usbClient.unregisterReceiver()
        usbClient.close()
    }
}
