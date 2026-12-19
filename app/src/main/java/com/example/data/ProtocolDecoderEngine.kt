package com.example.data

import java.util.Locale

data class DecodedResult(
    val i2cBubbles: List<I2cBubble>,
    val packets: List<DecodedPacket>,
    val uartPreview: UartPreview?,
    val spiPreview: SpiPreview?
)

/**
 * Real protocol decoder operating directly on compact `IntArray` hardware samples.
 * Runs off the main thread (`Dispatchers.Default`). Zero fake or hardcoded bytes.
 * Bounded event caps protect phone memory against floating noisy input pins.
 */
object ProtocolDecoderEngine {

    private const val LOG_TAG = "DECODE"
    private const val MAX_PACKETS = 250
    private const val MAX_BUBBLES = 300
    private const val MAX_UART_BYTES = 128
    private const val MAX_SPI_BYTES = 128

    fun decodeAll(
        packedSamples: IntArray,
        sampleRateHz: Long,
        channels: List<LogicChannelMeta>,
        uartBaudRate: Int
    ): DecodedResult {
        if (packedSamples.isEmpty() || sampleRateHz <= 0L) {
            return DecodedResult(emptyList(), emptyList(), null, null)
        }
        val startNanos = System.nanoTime()
        val usPerSample = 1_000_000f / sampleRateHz.toFloat()

        val sclCh = channels.firstOrNull { it.alias.contains("SCL", true) || it.id == 2 }
        val sdaCh = channels.firstOrNull { it.alias.contains("SDA", true) || it.id == 3 }
        val uartCh = channels.firstOrNull { it.alias.contains("UART", true) || it.id == 4 }
        val sckCh = channels.firstOrNull { it.alias.contains("SCK", true) || it.id == 5 }
        val mosiCh = channels.firstOrNull { it.alias.contains("MOSI", true) || it.id == 6 }

        val bubbles = ArrayList<I2cBubble>(64)
        val packets = ArrayList<DecodedPacket>(64)

        if (sclCh != null && sdaCh != null && sclCh.enabled && sdaCh.enabled) {
            decodeI2c(
                samples = packedSamples,
                sclMask = 1 shl sclCh.bitIndex,
                sdaMask = 1 shl sdaCh.bitIndex,
                usPerSample = usPerSample,
                outBubbles = bubbles,
                outPackets = packets
            )
        }

        val uartPreview = if (uartCh != null && uartCh.enabled) {
            decodeUart(
                samples = packedSamples,
                uartMask = 1 shl uartCh.bitIndex,
                pinLabel = uartCh.pinLabel,
                sampleRateHz = sampleRateHz,
                baudRate = uartBaudRate
            )
        } else null

        val spiPreview = if (sckCh != null && mosiCh != null && sckCh.enabled && mosiCh.enabled) {
            decodeSpi(
                samples = packedSamples,
                sckMask = 1 shl sckCh.bitIndex,
                mosiMask = 1 shl mosiCh.bitIndex,
                sckLabel = sckCh.pinLabel,
                mosiLabel = mosiCh.pinLabel
            )
        } else null

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        DiagnosticLogger.i(
            LOG_TAG,
            "Decoded ${packedSamples.size} samples in ${elapsedMs}ms: I2C=${packets.size} events, UART=${uartPreview?.byteCount ?: 0}B, SPI=${spiPreview?.byteCount ?: 0}B"
        )

        return DecodedResult(
            i2cBubbles = bubbles,
            packets = packets,
            uartPreview = uartPreview,
            spiPreview = spiPreview
        )
    }

    private fun decodeI2c(
        samples: IntArray,
        sclMask: Int,
        sdaMask: Int,
        usPerSample: Float,
        outBubbles: MutableList<I2cBubble>,
        outPackets: MutableList<DecodedPacket>
    ) {
        var prevScl = (samples[0] and sclMask) != 0
        var prevSda = (samples[0] and sdaMask) != 0
        var inFrame = false
        var waitingAddr = false
        var frameStartUs = 0f
        var bitIndex = 0
        var currentByte = 0
        var byteStartIdx = 0
        var packetCounter = 0

        for (i in 1 until samples.size) {
            if (outPackets.size >= MAX_PACKETS) break
            val w = samples[i]
            val scl = (w and sclMask) != 0
            val sda = (w and sdaMask) != 0

            // START condition: SDA falling while SCL is high
            if (scl && prevScl && prevSda && !sda) {
                val tUs = i * usPerSample
                if (!inFrame) frameStartUs = tUs
                inFrame = true
                waitingAddr = true
                bitIndex = 0
                currentByte = 0
                byteStartIdx = i
                if (outBubbles.size < MAX_BUBBLES) {
                    outBubbles.add(I2cBubble("b_${outBubbles.size}", tUs, tUs + usPerSample * 10f, "START", BubbleKind.START_STOP))
                }
                val rel = tUs - frameStartUs
                outPackets.add(
                    DecodedPacket(
                        id = "i2c_${packetCounter++}",
                        timestampUs = tUs,
                        timeLabel = formatRelTime(rel),
                        col1Header = "Event",
                        col1Value = "I2C START",
                        col2Header = "State",
                        col2Value = "Addr Next",
                        statusBadge = null,
                        rawHex = "--",
                        protocol = "I2C"
                    )
                )
            }
            // STOP condition: SDA rising while SCL is high
            else if (scl && prevScl && !prevSda && sda && inFrame) {
                val tUs = i * usPerSample
                inFrame = false
                waitingAddr = false
                bitIndex = 0
                if (outBubbles.size < MAX_BUBBLES) {
                    outBubbles.add(I2cBubble("b_${outBubbles.size}", tUs, tUs + usPerSample * 10f, "STOP", BubbleKind.START_STOP))
                }
                outPackets.add(
                    DecodedPacket(
                        id = "i2c_${packetCounter++}",
                        timestampUs = tUs,
                        timeLabel = formatRelTime(tUs - frameStartUs),
                        col1Header = "Event",
                        col1Value = "I2C STOP",
                        col2Header = null,
                        col2Value = null,
                        statusBadge = null,
                        rawHex = "--",
                        protocol = "I2C"
                    )
                )
            }
            // Data bit sampled on SCL rising edge
            else if (inFrame && !prevScl && scl) {
                if (bitIndex < 8) {
                    if (bitIndex == 0) byteStartIdx = i
                    currentByte = (currentByte shl 1) or (if (sda) 1 else 0)
                    bitIndex++
                } else {
                    // 9th clock = ACK (0) / NACK (1)
                    val isAck = !sda
                    val startUs = byteStartIdx * usPerSample
                    val endUs = i * usPerSample
                    val ackStr = if (isAck) "ACK" else "NACK"
                    val relStr = formatRelTime(startUs - frameStartUs)

                    if (waitingAddr) {
                        val addr7 = (currentByte shr 1) and 0x7F
                        val rw = if ((currentByte and 1) == 0) "W" else "R"
                        val addrHex = String.format(Locale.US, "0x%02X", addr7)
                        if (outBubbles.size < MAX_BUBBLES) {
                            outBubbles.add(I2cBubble("b_${outBubbles.size}", startUs, endUs, "$addrHex $rw", BubbleKind.ADDRESS))
                            outBubbles.add(I2cBubble("b_${outBubbles.size}", endUs, endUs + usPerSample * 8f, ackStr, if (isAck) BubbleKind.ACK else BubbleKind.NACK))
                        }
                        outPackets.add(
                            DecodedPacket(
                                id = "i2c_${packetCounter++}",
                                timestampUs = startUs,
                                timeLabel = relStr,
                                col1Header = "Addr",
                                col1Value = "$addrHex [$rw]",
                                col2Header = "Byte",
                                col2Value = String.format(Locale.US, "0x%02X", currentByte),
                                statusBadge = ackStr,
                                rawHex = String.format(Locale.US, "0x%02X", currentByte),
                                protocol = "I2C"
                            )
                        )
                        waitingAddr = false
                    } else {
                        val hex = String.format(Locale.US, "0x%02X", currentByte)
                        if (outBubbles.size < MAX_BUBBLES) {
                            outBubbles.add(I2cBubble("b_${outBubbles.size}", startUs, endUs, hex, BubbleKind.DATA))
                            outBubbles.add(I2cBubble("b_${outBubbles.size}", endUs, endUs + usPerSample * 8f, ackStr, if (isAck) BubbleKind.ACK else BubbleKind.NACK))
                        }
                        outPackets.add(
                            DecodedPacket(
                                id = "i2c_${packetCounter++}",
                                timestampUs = startUs,
                                timeLabel = relStr,
                                col1Header = "Data",
                                col1Value = hex,
                                col2Header = "Dec",
                                col2Value = currentByte.toString(),
                                statusBadge = ackStr,
                                rawHex = hex,
                                protocol = "I2C"
                            )
                        )
                    }
                    bitIndex = 0
                    currentByte = 0
                }
            }

            prevScl = scl
            prevSda = sda
        }
    }

    private fun decodeUart(
        samples: IntArray,
        uartMask: Int,
        pinLabel: String,
        sampleRateHz: Long,
        baudRate: Int
    ): UartPreview? {
        if (baudRate <= 0) return null
        val samplesPerBit = sampleRateHz.toDouble() / baudRate.toDouble()
        if (samplesPerBit < 2.0) {
            DiagnosticLogger.w(LOG_TAG, "UART sample rate too low for $baudRate bps ($samplesPerBit smp/bit)")
            return null
        }

        val bytes = ArrayList<Int>(32)
        var i = 1
        val limit = samples.size
        while (i < limit && bytes.size < MAX_UART_BYTES) {
            val prevHigh = (samples[i - 1] and uartMask) != 0
            val curLow = (samples[i] and uartMask) == 0
            if (prevHigh && curLow) {
                // Verify start bit center is still low
                val startCenter = (i + samplesPerBit * 0.5).toInt()
                if (startCenter >= limit) break
                if ((samples[startCenter] and uartMask) == 0) {
                    var value = 0
                    var valid = true
                    for (bit in 0 until 8) {
                        val idx = (i + samplesPerBit * (1.5 + bit)).toInt()
                        if (idx >= limit) {
                            valid = false
                            break
                        }
                        if ((samples[idx] and uartMask) != 0) {
                            value = value or (1 shl bit)
                        }
                    }
                    val stopIdx = (i + samplesPerBit * 9.5).toInt()
                    if (valid && stopIdx < limit && (samples[stopIdx] and uartMask) != 0) {
                        bytes.add(value)
                        i = stopIdx + 1
                        continue
                    }
                }
            }
            i++
        }

        if (bytes.isEmpty()) return null
        val ascii = buildString(bytes.size) {
            for (b in bytes.take(24)) {
                append(if (b in 32..126) b.toChar() else '.')
            }
        }
        val hex = bytes.take(6).joinToString(", ", prefix = "[", postfix = if (bytes.size > 6) "...]" else "]") {
            String.format(Locale.US, "0x%02X", it)
        }
        return UartPreview(pinLabel, baudRate, ascii, hex, bytes.size)
    }

    private fun decodeSpi(
        samples: IntArray,
        sckMask: Int,
        mosiMask: Int,
        sckLabel: String,
        mosiLabel: String
    ): SpiPreview? {
        val bytes = ArrayList<Int>(32)
        var prevSck = (samples[0] and sckMask) != 0
        var bitCount = 0
        var cur = 0

        for (i in 1 until samples.size) {
            if (bytes.size >= MAX_SPI_BYTES) break
            val w = samples[i]
            val sck = (w and sckMask) != 0
            if (!prevSck && sck) {
                cur = (cur shl 1) or (if ((w and mosiMask) != 0) 1 else 0)
                bitCount++
                if (bitCount == 8) {
                    bytes.add(cur)
                    cur = 0
                    bitCount = 0
                }
            }
            prevSck = sck
        }
        if (bytes.isEmpty()) return null
        val hex = bytes.take(8).joinToString(" ") { String.format(Locale.US, "0x%02X", it) }
        return SpiPreview(sckLabel, mosiLabel, hex + if (bytes.size > 8) "…" else "", bytes.size)
    }

    private fun formatRelTime(us: Float): String =
        if (us <= 0.005f) "0.00 us" else String.format(Locale.US, "+%.1f us", us)
}
