package com.example.data

/**
 * High-performance O(screenPixels) waveform decimator.
 * Compresses up to 131k+ RP2350 samples into pixel-column min/max envelopes so Compose Canvas
 * never allocates or draws hundreds of thousands of off-screen/sub-pixel Path vertices.
 */
object WaveformDecimator {

    fun decimateViewport(
        buffer: CaptureBuffer,
        viewStartUs: Float,
        viewSpanUs: Float,
        maxColumns: Int = 720
    ): List<DecimatedChannelTrace> {
        val samples = buffer.packedSamples
        if (samples.isEmpty() || buffer.durationUs <= 0f) return emptyList()

        val cols = maxColumns.coerceIn(64, 1200)
        val enabled = buffer.channels.filter { it.enabled }
        if (enabled.isEmpty()) return emptyList()

        val totalSamples = samples.size
        val fullDuration = buffer.durationUs
        val startFrac = (viewStartUs / fullDuration).coerceIn(0f, 1f)
        val endFrac = ((viewStartUs + viewSpanUs) / fullDuration).coerceIn(startFrac, 1f)

        val startIdx = (startFrac * (totalSamples - 1)).toInt().coerceIn(0, totalSamples - 1)
        val endIdx = (endFrac * (totalSamples - 1)).toInt().coerceIn(startIdx, totalSamples - 1)
        val rangeLen = (endIdx - startIdx + 1).coerceAtLeast(1)

        val traces = enabled.map { ch ->
            val minArr = ByteArray(cols)
            val maxArr = ByteArray(cols)
            val exitArr = ByteArray(cols)
            val mask = 1 shl ch.bitIndex

            for (c in 0 until cols) {
                val cStart = startIdx + ((c.toLong() * rangeLen) / cols).toInt()
                val cEnd = (startIdx + (((c + 1).toLong() * rangeLen) / cols).toInt() - 1)
                    .coerceIn(cStart, endIdx)

                var seen0 = false
                var seen1 = false
                var last = 0
                for (i in cStart..cEnd) {
                    val v = if ((samples[i] and mask) != 0) 1 else 0
                    if (v == 1) seen1 = true else seen0 = true
                    last = v
                    if (seen0 && seen1) {
                        // Early exit optimization: transition already detected; just sample exit bit
                        last = if ((samples[cEnd] and mask) != 0) 1 else 0
                        break
                    }
                }
                minArr[c] = if (seen0) 0 else 1
                maxArr[c] = if (seen1) 1 else 0
                exitArr[c] = last.toByte()
            }

            DecimatedChannelTrace(
                channel = ch,
                columnCount = cols,
                minLevel = minArr,
                maxLevel = maxArr,
                exitLevel = exitArr
            )
        }
        return traces
    }
}
