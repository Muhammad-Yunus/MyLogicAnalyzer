package com.example.data

import java.util.Locale

data class DecodedResult(
    val i2cBubbles: List<I2cBubble>,
    val uartBubbles: List<I2cBubble>,
    val spiBubbles: List<I2cBubble>,
    val i2sBubbles: List<I2cBubble>,
    val i2cPackets: List<DecodedPacket>,
    val uartPackets: List<DecodedPacket>,
    val spiPackets: List<DecodedPacket>,
    val i2sPackets: List<DecodedPacket>,
    val packets: List<DecodedPacket>,
    val uartPreview: UartPreview?,
    val spiPreview: SpiPreview?,
    val i2sPreview: I2sPreview?
)

/**
 * Real protocol decoder operating directly on compact `IntArray` hardware samples.
 * Uses user-selected [ProtocolConfig] (enable toggles + explicit probe pin assignments).
 * Runs off the main thread (`Dispatchers.Default`). Zero fake or hardcoded bytes.
 */
object ProtocolDecoderEngine {

    private const val LOG_TAG = "DECODE"
    private const val MAX_PACKETS = 250
    private const val MAX_BUBBLES = 300
    private const val MAX_UART_BYTES = 250
    private const val MAX_SPI_BYTES = 250
    private const val MAX_I2S_WORDS = 250

    fun decodeAll(
        packedSamples: IntArray,
        sampleRateHz: Long,
        channels: List<LogicChannelMeta>,
        protocolConfig: ProtocolConfig
    ): DecodedResult {
        if (packedSamples.isEmpty() || sampleRateHz <= 0L) {
            return DecodedResult(
                emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), null, null, null
            )
        }
        val startNanos = System.nanoTime()
        val usPerSample = 1_000_000f / sampleRateHz.toFloat()

        val i2cBubbles = ArrayList<I2cBubble>(64)
        val i2cPackets = ArrayList<DecodedPacket>(64)
        val uartBubbles = ArrayList<I2cBubble>(64)
        val uartPackets = ArrayList<DecodedPacket>(64)
        val spiBubbles = ArrayList<I2cBubble>(64)
        val spiPackets = ArrayList<DecodedPacket>(64)
        val i2sBubbles = ArrayList<I2cBubble>(64)
        val i2sPackets = ArrayList<DecodedPacket>(64)

        // I2C Decoder — strictly uses user's enabled flag and assigned SCL/SDA probes
        val i2cCfg = protocolConfig.i2c
        if (i2cCfg.enabled) {
            val sclCh = channels.firstOrNull { it.id == i2cCfg.sclChannelId }
            val sdaCh = channels.firstOrNull { it.id == i2cCfg.sdaChannelId }
            if (sclCh != null && sdaCh != null && sclCh.id != sdaCh.id) {
                decodeI2c(
                    samples = packedSamples,
                    sclMask = 1 shl sclCh.bitIndex,
                    sdaMask = 1 shl sdaCh.bitIndex,
                    usPerSample = usPerSample,
                    outBubbles = i2cBubbles,
                    outPackets = i2cPackets
                )
            }
        }

        // UART Decoder — strictly uses user's enabled flag, assigned RX probe, and baud rate
        val uartCfg = protocolConfig.uart
        val uartPreview = if (uartCfg.enabled) {
            val uartCh = channels.firstOrNull { it.id == uartCfg.rxChannelId }
            if (uartCh != null) {
                decodeUart(
                    samples = packedSamples,
                    uartMask = 1 shl uartCh.bitIndex,
                    pinLabel = uartCh.pinLabel,
                    sampleRateHz = sampleRateHz,
                    usPerSample = usPerSample,
                    baudRate = uartCfg.baudRate,
                    outBubbles = uartBubbles,
                    outPackets = uartPackets
                )
            } else null
        } else null

        // SPI Decoder — strictly uses user's enabled flag and assigned SCK/MOSI (+ optional MISO/CS)
        val spiCfg = protocolConfig.spi
        val spiPreview = if (spiCfg.enabled) {
            val sckCh = channels.firstOrNull { it.id == spiCfg.sckChannelId }
            val mosiCh = channels.firstOrNull { it.id == spiCfg.mosiChannelId }
            val misoCh = spiCfg.misoChannelId?.let { id -> channels.firstOrNull { it.id == id } }
            val csCh = spiCfg.csChannelId?.let { id -> channels.firstOrNull { it.id == id } }
            if (sckCh != null && mosiCh != null && sckCh.id != mosiCh.id) {
                decodeSpi(
                    samples = packedSamples,
                    sckMask = 1 shl sckCh.bitIndex,
                    mosiMask = 1 shl mosiCh.bitIndex,
                    misoMask = misoCh?.let { 1 shl it.bitIndex },
                    csMask = csCh?.let { 1 shl it.bitIndex },
                    sckLabel = sckCh.pinLabel,
                    mosiLabel = mosiCh.pinLabel,
                    misoLabel = misoCh?.pinLabel,
                    usPerSample = usPerSample,
                    outBubbles = spiBubbles,
                    outPackets = spiPackets
                )
            } else null
        } else null

        // I2S Decoder — strictly uses user's enabled flag, assigned BCLK/WS/SD probes, word width, and format
        val i2sCfg = protocolConfig.i2s
        val i2sPreview = if (i2sCfg.enabled) {
            val bclkCh = channels.firstOrNull { it.id == i2sCfg.bclkChannelId }
            val wsCh = channels.firstOrNull { it.id == i2sCfg.wsChannelId }
            val sdCh = channels.firstOrNull { it.id == i2sCfg.sdChannelId }
            if (bclkCh != null && wsCh != null && sdCh != null &&
                bclkCh.id != wsCh.id && bclkCh.id != sdCh.id && wsCh.id != sdCh.id
            ) {
                decodeI2s(
                    samples = packedSamples,
                    bclkMask = 1 shl bclkCh.bitIndex,
                    wsMask = 1 shl wsCh.bitIndex,
                    sdMask = 1 shl sdCh.bitIndex,
                    bclkLabel = bclkCh.pinLabel,
                    wsLabel = wsCh.pinLabel,
                    sdLabel = sdCh.pinLabel,
                    wordBits = i2sCfg.wordBits,
                    format = i2sCfg.format,
                    usPerSample = usPerSample,
                    outBubbles = i2sBubbles,
                    outPackets = i2sPackets
                )
            } else null
        } else null

        val allPackets = buildList(i2cPackets.size + uartPackets.size + spiPackets.size + i2sPackets.size) {
            addAll(i2cPackets)
            addAll(uartPackets)
            addAll(spiPackets)
            addAll(i2sPackets)
        }.sortedBy { it.timestampUs }

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        DiagnosticLogger.i(
            LOG_TAG,
            "Decoded ${packedSamples.size} samples in ${elapsedMs}ms: I2C=${if (i2cCfg.enabled) i2cPackets.size else "off"}, UART=${if (uartCfg.enabled) "${uartPreview?.byteCount ?: 0}B" else "off"}, SPI=${if (spiCfg.enabled) "${spiPreview?.byteCount ?: 0}B" else "off"}, I2S=${if (i2sCfg.enabled) "${i2sPreview?.sampleCount ?: 0}W" else "off"}"
        )

        return DecodedResult(
            i2cBubbles = i2cBubbles,
            uartBubbles = uartBubbles,
            spiBubbles = spiBubbles,
            i2sBubbles = i2sBubbles,
            i2cPackets = i2cPackets,
            uartPackets = uartPackets,
            spiPackets = spiPackets,
            i2sPackets = i2sPackets,
            packets = allPackets,
            uartPreview = uartPreview,
            spiPreview = spiPreview,
            i2sPreview = i2sPreview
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
        usPerSample: Float,
        baudRate: Int,
        outBubbles: MutableList<I2cBubble>,
        outPackets: MutableList<DecodedPacket>
    ): UartPreview? {
        if (baudRate <= 0) return null
        val samplesPerBit = sampleRateHz.toDouble() / baudRate.toDouble()
        if (samplesPerBit < 2.0) {
            DiagnosticLogger.w(LOG_TAG, "UART sample rate too low for $baudRate bps ($samplesPerBit smp/bit)")
            return null
        }

        val bytes = ArrayList<Int>(32)
        var i = 1
        var packetCounter = 0
        val limit = samples.size
        while (i < limit && bytes.size < MAX_UART_BYTES) {
            val prevHigh = (samples[i - 1] and uartMask) != 0
            val curLow = (samples[i] and uartMask) == 0
            if (prevHigh && curLow) {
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
                        val startUs = i * usPerSample
                        val endUs = (i + samplesPerBit * 10.0).toFloat() * usPerSample
                        val hex = String.format(Locale.US, "0x%02X", value)
                        val asciiChar = if (value in 32..126) "'${value.toChar()}'" else "."
                        if (outBubbles.size < MAX_BUBBLES) {
                            val bubbleLabel = if (value in 32..126) "${value.toChar()} $hex" else hex
                            outBubbles.add(I2cBubble("ub_${outBubbles.size}", startUs, endUs, bubbleLabel, BubbleKind.DATA))
                        }
                        if (outPackets.size < MAX_PACKETS) {
                            outPackets.add(
                                DecodedPacket(
                                    id = "uart_${packetCounter++}",
                                    timestampUs = startUs,
                                    timeLabel = formatAbsTime(startUs),
                                    col1Header = "Hex",
                                    col1Value = hex,
                                    col2Header = "ASCII",
                                    col2Value = asciiChar,
                                    statusBadge = "8N1",
                                    rawHex = hex,
                                    protocol = "UART"
                                )
                            )
                        }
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
        misoMask: Int?,
        csMask: Int?,
        sckLabel: String,
        mosiLabel: String,
        misoLabel: String?,
        usPerSample: Float,
        outBubbles: MutableList<I2cBubble>,
        outPackets: MutableList<DecodedPacket>
    ): SpiPreview? {
        val mosiBytes = ArrayList<Int>(32)
        val misoBytes = if (misoMask != null) ArrayList<Int>(32) else null
        var prevSck = (samples[0] and sckMask) != 0
        var bitCount = 0
        var curMosi = 0
        var curMiso = 0
        var byteStartIdx = 0
        var packetCounter = 0
        var sawCsLow = csMask == null
        var sawClockEdge = false

        for (i in 1 until samples.size) {
            if (mosiBytes.size >= MAX_SPI_BYTES) break
            val w = samples[i]
            val csActive = csMask == null || (w and csMask) == 0 // Active-low CS gating when assigned
            if (csActive) sawCsLow = true
            val sck = (w and sckMask) != 0
            if (!csActive) {
                bitCount = 0
                curMosi = 0
                curMiso = 0
                prevSck = sck
                continue
            }
            if (!prevSck && sck) {
                sawClockEdge = true
                if (bitCount == 0) byteStartIdx = i
                curMosi = (curMosi shl 1) or (if ((w and mosiMask) != 0) 1 else 0)
                if (misoMask != null) {
                    curMiso = (curMiso shl 1) or (if ((w and misoMask) != 0) 1 else 0)
                }
                bitCount++
                if (bitCount == 8) {
                    mosiBytes.add(curMosi)
                    misoBytes?.add(curMiso)
                    val startUs = byteStartIdx * usPerSample
                    val endUs = (i + 1) * usPerSample
                    val mosiHex = String.format(Locale.US, "0x%02X", curMosi)
                    val misoHex = if (misoMask != null) String.format(Locale.US, "0x%02X", curMiso) else null
                    if (outBubbles.size < MAX_BUBBLES) {
                        outBubbles.add(I2cBubble("sb_${outBubbles.size}", startUs, endUs, mosiHex, BubbleKind.DATA))
                    }
                    if (outPackets.size < MAX_PACKETS) {
                        outPackets.add(
                            DecodedPacket(
                                id = "spi_${packetCounter++}",
                                timestampUs = startUs,
                                timeLabel = formatAbsTime(startUs),
                                col1Header = "MOSI",
                                col1Value = mosiHex,
                                col2Header = if (misoHex != null) "MISO" else "Dec",
                                col2Value = misoHex ?: curMosi.toString(),
                                statusBadge = if (csMask != null) "CS" else null,
                                rawHex = mosiHex,
                                protocol = "SPI"
                            )
                        )
                    }
                    curMosi = 0
                    curMiso = 0
                    bitCount = 0
                }
            }
            prevSck = sck
        }
        if (mosiBytes.isEmpty()) {
            if (!sawCsLow) {
                DiagnosticLogger.w(LOG_TAG, "SPI decoder: CS pin stayed HIGH for entire capture — no active-low frames decoded")
            } else if (!sawClockEdge) {
                DiagnosticLogger.d(LOG_TAG, "SPI decoder: no rising clock edges detected on $sckLabel")
            }
            return null
        }
        val mosiHex = mosiBytes.take(8).joinToString(" ") { String.format(Locale.US, "0x%02X", it) } +
            if (mosiBytes.size > 8) "…" else ""
        val misoHex = misoBytes?.take(8)?.joinToString(" ") { String.format(Locale.US, "0x%02X", it) }
            ?.plus(if ((misoBytes.size) > 8) "…" else "")
        return SpiPreview(sckLabel, mosiLabel, misoLabel, mosiHex, misoHex, mosiBytes.size)
    }

    private fun decodeI2s(
        samples: IntArray,
        bclkMask: Int,
        wsMask: Int,
        sdMask: Int,
        bclkLabel: String,
        wsLabel: String,
        sdLabel: String,
        wordBits: Int,
        format: I2sFormat,
        usPerSample: Float,
        outBubbles: MutableList<I2cBubble>,
        outPackets: MutableList<DecodedPacket>
    ): I2sPreview? {
        val bits = wordBits.coerceIn(8, 32)
        val hexDigits = (bits + 3) / 4
        val hexFmt = "0x%0${hexDigits}X"
        val maskUnsigned = if (bits == 32) -1L else (1L shl bits) - 1L
        val signBit = 1L shl (bits - 1)
        val isPhilips = format == I2sFormat.PHILIPS

        var prevBclk = (samples[0] and bclkMask) != 0
        var prevWsAtBclk = (samples[0] and wsMask) != 0
        var synced = false
        var slotIsRight = false
        var bitCount = 0
        var shiftReg = 0L
        var wordStartIdx = 0
        var packetCounter = 0
        var sawBclkEdge = false
        var sawWsEdge = false
        val previewHexList = ArrayList<String>(8)
        val wsPeriodUsList = ArrayList<Float>(32)
        var lastFrameStartUs: Float? = null

        fun emitWord(endSampleIdx: Int, isRight: Boolean, rawValue: Long) {
            val unsignedVal = rawValue and maskUnsigned
            val signedVal = if ((unsignedVal and signBit) != 0L) {
                unsignedVal - (1L shl bits)
            } else {
                unsignedVal
            }
            val startUs = wordStartIdx * usPerSample
            val endUs = (endSampleIdx + 1) * usPerSample
            val chBadge = if (isRight) "R" else "L"
            val hexStr = String.format(Locale.US, hexFmt, unsignedVal)
            if (previewHexList.size < 6) {
                previewHexList.add("$chBadge:$hexStr")
            }
            if (outBubbles.size < MAX_BUBBLES) {
                outBubbles.add(
                    I2cBubble(
                        id = "i2sb_${outBubbles.size}",
                        startUs = startUs,
                        endUs = endUs,
                        label = "$chBadge $hexStr",
                        kind = if (isRight) BubbleKind.ADDRESS else BubbleKind.DATA
                    )
                )
            }
            if (outPackets.size < MAX_PACKETS) {
                outPackets.add(
                    DecodedPacket(
                        id = "i2s_${packetCounter++}",
                        timestampUs = startUs,
                        timeLabel = formatAbsTime(startUs),
                        col1Header = "Sample",
                        col1Value = hexStr,
                        col2Header = "PCM",
                        col2Value = signedVal.toString(),
                        statusBadge = chBadge,
                        rawHex = hexStr,
                        protocol = "I2S"
                    )
                )
            }
        }

        for (i in 1 until samples.size) {
            if (packetCounter >= MAX_I2S_WORDS) break
            val w = samples[i]
            val bclk = (w and bclkMask) != 0
            if (!prevBclk && bclk) {
                sawBclkEdge = true
                val ws = (w and wsMask) != 0
                val sdBit = if ((w and sdMask) != 0) 1L else 0L

                if (ws != prevWsAtBclk) {
                    sawWsEdge = true
                    val tUs = i * usPerSample
                    val newSlotIsRight = if (isPhilips) ws else !ws

                    // Track full stereo frame period (L -> L) to estimate Fs
                    if (!newSlotIsRight) {
                        val prevStart = lastFrameStartUs
                        if (prevStart != null && tUs > prevStart && wsPeriodUsList.size < 32) {
                            wsPeriodUsList.add(tUs - prevStart)
                        }
                        lastFrameStartUs = tUs
                    }

                    // In Philips I2S (1-BCLK delay), when slot width == wordBits,
                    // the previous channel's LSB arrives on the very rising edge where WS changed.
                    if (isPhilips && synced && bitCount == bits - 1) {
                        shiftReg = (shiftReg shl 1) or sdBit
                        bitCount++
                        emitWord(i, slotIsRight, shiftReg)
                    }

                    synced = true
                    slotIsRight = newSlotIsRight
                    bitCount = 0
                    shiftReg = 0L
                    wordStartIdx = i

                    // Left-Justified has 0-BCLK delay: sample MSB on this exact edge.
                    if (!isPhilips) {
                        shiftReg = sdBit
                        bitCount = 1
                        if (bitCount == bits) {
                            emitWord(i, slotIsRight, shiftReg)
                        }
                    }
                    prevWsAtBclk = ws
                } else if (synced && bitCount < bits) {
                    if (bitCount == 0) wordStartIdx = i
                    shiftReg = (shiftReg shl 1) or sdBit
                    bitCount++
                    if (bitCount == bits) {
                        emitWord(i, slotIsRight, shiftReg)
                    }
                }
            }
            prevBclk = bclk
        }

        if (packetCounter == 0) {
            if (!sawBclkEdge) {
                DiagnosticLogger.d(LOG_TAG, "I2S decoder: no rising BCLK edges detected on $bclkLabel")
            } else if (!sawWsEdge) {
                DiagnosticLogger.w(LOG_TAG, "I2S decoder: no WS/LRCLK transitions detected on $wsLabel")
            } else {
                DiagnosticLogger.d(LOG_TAG, "I2S decoder: WS active, but fewer than $bits BCLK edges per slot")
            }
            return null
        }

        val estimatedFsHz = if (wsPeriodUsList.isNotEmpty()) {
            val sorted = wsPeriodUsList.sorted()
            val medianPeriodUs = sorted[sorted.size / 2]
            if (medianPeriodUs > 0.1f) 1_000_000f / medianPeriodUs else null
        } else null

        val hexPreview = previewHexList.joinToString(" ") + if (packetCounter > previewHexList.size) "…" else ""
        return I2sPreview(
            bclkLabel = bclkLabel,
            wsLabel = wsLabel,
            sdLabel = sdLabel,
            wordBits = bits,
            formatLabel = format.label,
            estimatedFsHz = estimatedFsHz,
            hexPreview = hexPreview,
            sampleCount = packetCounter
        )
    }

    private fun formatRelTime(us: Float): String =
        if (us <= 0.005f) "0.00 us" else String.format(Locale.US, "+%.1f us", us)

    private fun formatAbsTime(us: Float): String = when {
        us < 10f -> String.format(Locale.US, "%.2f us", us)
        us < 100f -> String.format(Locale.US, "%.1f us", us)
        else -> String.format(Locale.US, "%.0f us", us)
    }
}
