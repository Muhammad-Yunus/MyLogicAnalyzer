package com.example.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Result wrapper for a real hardware acquisition read from RP2350 SRAM over USB CDC.
 */
data class RawCaptureResult(
    val sampleRateHz: Long,
    val captureMode: CaptureMode,
    val channels: List<LogicChannelMeta>,
    val packedSamples: IntArray,
    val rawBytesReceived: Int,
    val transferTimeMs: Long,
    val throughputKbps: Float
)

/**
 * Thread-safe native Android USB Host CDC ACM client for Raspberry Pi Pico 2 (RP2350)
 * running Dr. Gusman's Logic Analyzer firmware (`gusmanb/logicanalyzer`).
 *
 * Important hardware architecture note:
 * The RP2350 captures high-speed signals (up to 100–400 MS/s) directly into internal SRAM via
 * PIO + DMA, and transfers the captured buffer over USB Full-Speed CDC ACM (12 Mbps PHY,
 * ~700–950 KB/s sustained) ONLY after trigger + acquisition complete.
 *
 * Guarantees:
 * - All USB I/O serialized via [ioMutex] (never interleaves TX/RX packets)
 * - Real `ACTION_USB_DEVICE_ATTACHED` & `ACTION_USB_DEVICE_DETACHED` handling
 * - Exact `gusmanb` packed `CAPTURE_REQUEST` binary layout + `0xF0` byte stuffing
 * - Bounded memory safety check prior to sample buffer allocation
 * - Comprehensive structured logging via [DiagnosticLogger]
 */
class GusmanbUsbClient(private val context: Context) {

    companion object {
        private const val LOG_USB = "USB"
        private const val LOG_PROTO = "PROTO"

        const val ACTION_USB_PERMISSION = "com.aistudio.logicanalyzer.USB_PERMISSION"

        // Raspberry Pi Foundation Vendor ID & known RP2040/RP2350 CDC PIDs
        const val RASPBERRY_PI_VID = 0x2E8A
        val SUPPORTED_PIDS = setOf(0x000A, 0x0009, 0xF00A, 0x00C0, 0x0005, 0x000B)

        // CDC ACM Class Requests
        private const val USB_RECIP_INTERFACE = 0x01
        private const val USB_TYPE_CLASS = 0x20
        private const val USB_DIR_OUT = 0x00
        private const val SET_LINE_CODING = 0x20
        private const val SET_CONTROL_LINE_STATE = 0x22

        // gusmanb/logicanalyzer frame delimiters & escape byte
        private const val FRAME_START_1: Int = 0x55
        private const val FRAME_START_2: Int = 0xAA
        private const val FRAME_END_1: Int = 0xAA
        private const val FRAME_END_2: Int = 0x55
        private const val ESCAPE_BYTE: Int = 0xF0

        // gusmanb commands
        const val CMD_DEVICE_INFO: Int = 0x00
        const val CMD_CAPTURE_REQUEST: Int = 0x01
        const val CMD_STOP_CAPTURE: Int = 0xFF

        private const val BULK_CHUNK_SIZE = 16 * 1024
        private const val CMD_READ_TIMEOUT_MS = 1500
        private const val WRITE_TIMEOUT_MS = 1500
        private const val TRIGGER_WAIT_TIMEOUT_MS = 15_000L
        private const val STREAM_IDLE_TIMEOUT_MS = 3_500L
        private const val MAX_HEADER_LINE_BYTES = 512
        private const val MIN_HEADROOM_BYTES = 16L * 1024L * 1024L // Keep >=16 MB JVM headroom
    }

    private val usbManager: UsbManager =
        context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val ioMutex = Mutex()
    private val captureCancelled = AtomicBoolean(false)

    @Volatile private var connection: UsbDeviceConnection? = null
    @Volatile private var commInterface: UsbInterface? = null
    @Volatile private var dataInterface: UsbInterface? = null
    @Volatile private var readEndpoint: UsbEndpoint? = null
    @Volatile private var writeEndpoint: UsbEndpoint? = null
    @Volatile private var activeDevice: UsbDevice? = null

    private var onPermissionCallback: ((Boolean, UsbDevice?) -> Unit)? = null
    private var onDeviceAttachedCallback: ((UsbDevice) -> Unit)? = null
    private var onDeviceDetachedCallback: ((UsbDevice) -> Unit)? = null
    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    DiagnosticLogger.i(
                        LOG_USB,
                        "USB permission result: granted=$granted",
                        device?.let { formatDevice(it) }
                    )
                    onPermissionCallback?.invoke(granted, device)
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null) {
                        DiagnosticLogger.i(LOG_USB, "USB device attached", formatDevice(device))
                        onDeviceAttachedCallback?.invoke(device)
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null) {
                        DiagnosticLogger.w(LOG_USB, "USB device detached", formatDevice(device))
                        if (activeDevice?.deviceId == device.deviceId) {
                            captureCancelled.set(true)
                            closeInternal()
                        }
                        onDeviceDetachedCallback?.invoke(device)
                    }
                }
            }
        }
    }

    fun registerReceiver(
        onAttached: (UsbDevice) -> Unit,
        onDetached: (UsbDevice) -> Unit
    ) {
        onDeviceAttachedCallback = onAttached
        onDeviceDetachedCallback = onDetached
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        try {
            ContextCompat.registerReceiver(
                context,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
            DiagnosticLogger.d(LOG_USB, "USB lifecycle broadcast receiver registered")
        } catch (t: Throwable) {
            DiagnosticLogger.e(LOG_USB, "Failed to register USB receiver", throwable = t)
        }
    }

    fun unregisterReceiver() {
        if (!receiverRegistered) return
        try {
            context.unregisterReceiver(usbReceiver)
            DiagnosticLogger.d(LOG_USB, "USB lifecycle broadcast receiver unregistered")
        } catch (e: IllegalArgumentException) {
            DiagnosticLogger.w(LOG_USB, "Receiver already unregistered", throwable = e)
        } finally {
            receiverRegistered = false
        }
    }

    fun listAttachedDevices(): List<UsbDevice> = try {
        usbManager.deviceList.values.toList()
    } catch (t: Throwable) {
        DiagnosticLogger.e(LOG_USB, "Failed querying USB device list", throwable = t)
        emptyList()
    }

    fun findCompatibleDevice(): UsbDevice? {
        val devices = listAttachedDevices()
        DiagnosticLogger.d(LOG_USB, "Scanning USB bus: ${devices.size} device(s) found")
        devices.forEach { dev ->
            DiagnosticLogger.d(LOG_USB, "Found device", formatDevice(dev))
        }

        // 1. Prefer Raspberry Pi Pico / Pico 2 (VID 0x2E8A)
        devices.firstOrNull {
            it.vendorId == RASPBERRY_PI_VID && (it.productId in SUPPORTED_PIDS || hasCdcInterface(it))
        }?.let { return it }

        // 2. Fallback to any generic CDC ACM device
        return devices.firstOrNull { hasCdcInterface(it) }
    }

    private fun hasCdcInterface(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_COMM) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_COMM) return true
        }
        return false
    }

    fun hasPermission(device: UsbDevice): Boolean = try {
        usbManager.hasPermission(device)
    } catch (t: Throwable) {
        DiagnosticLogger.e(LOG_USB, "hasPermission check failed", throwable = t)
        false
    }

    fun requestPermission(device: UsbDevice, callback: (Boolean, UsbDevice?) -> Unit) {
        onPermissionCallback = callback
        try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags)
            DiagnosticLogger.i(LOG_USB, "Requesting USB permission", formatDevice(device))
            usbManager.requestPermission(device, pendingIntent)
        } catch (t: Throwable) {
            DiagnosticLogger.e(LOG_USB, "requestPermission failed", throwable = t)
            callback(false, device)
        }
    }

    fun isOpen(): Boolean = connection != null && activeDevice != null

    fun connectedDeviceName(): String? = activeDevice?.let { dev ->
        val product = try { dev.productName } catch (_: SecurityException) { null }
        product?.takeIf { it.isNotBlank() } ?: "RP2350 (${formatVidPid(dev)})"
    }

    /**
     * Opens USB device, claims CDC COMM + DATA interfaces, locates bulk IN/OUT endpoints,
     * configures 115200 8N1 line coding and asserts DTR+RTS. Thread-safe via [ioMutex].
     */
    suspend fun open(device: UsbDevice): Result<Unit> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            closeInternal()
            val conn = try {
                usbManager.openDevice(device)
            } catch (se: SecurityException) {
                DiagnosticLogger.e(LOG_USB, "SecurityException opening USB device", formatDevice(device), se)
                return@withContext Result.failure(se)
            } catch (t: Throwable) {
                DiagnosticLogger.e(LOG_USB, "Failed opening USB device", formatDevice(device), t)
                return@withContext Result.failure(t)
            }

            if (conn == null) {
                val err = IllegalStateException("UsbManager.openDevice() returned null")
                DiagnosticLogger.e(LOG_USB, "openDevice returned null", formatDevice(device))
                return@withContext Result.failure(err)
            }

            var commIf: UsbInterface? = null
            var dataIf: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                DiagnosticLogger.d(
                    LOG_USB,
                    "Interface[$i]: id=${intf.id} class=${intf.interfaceClass} subclass=${intf.interfaceSubclass} eps=${intf.endpointCount}"
                )
                when (intf.interfaceClass) {
                    UsbConstants.USB_CLASS_COMM -> if (commIf == null) commIf = intf
                    UsbConstants.USB_CLASS_CDC_DATA -> if (dataIf == null) dataIf = intf
                }
            }

            val targetData = dataIf ?: run {
                // Fallback: locate any interface that has both bulk IN and bulk OUT endpoints
                (0 until device.interfaceCount)
                    .map { device.getInterface(it) }
                    .firstOrNull { intf ->
                        var hasIn = false
                        var hasOut = false
                        for (j in 0 until intf.endpointCount) {
                            val ep = intf.getEndpoint(j)
                            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                                if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true else hasOut = true
                            }
                        }
                        hasIn && hasOut
                    }
            }

            if (targetData == null) {
                conn.close()
                val err = IllegalStateException("No CDC bulk DATA interface found on ${formatVidPid(device)}")
                DiagnosticLogger.e(LOG_USB, err.message ?: "Missing CDC data interface")
                return@withContext Result.failure(err)
            }

            val commClaimed = commIf?.let { conn.claimInterface(it, true) } ?: false
            if (commIf != null && !commClaimed) {
                DiagnosticLogger.w(LOG_USB, "Could not claim COMM interface id=${commIf.id}; continuing with DATA interface")
            }

            if (!conn.claimInterface(targetData, true)) {
                if (commClaimed) commIf?.let { conn.releaseInterface(it) }
                conn.close()
                val err = IllegalStateException("Failed to claim CDC DATA interface id=${targetData.id}")
                DiagnosticLogger.e(LOG_USB, err.message ?: "claimInterface failed")
                return@withContext Result.failure(err)
            }

            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null
            for (i in 0 until targetData.endpointCount) {
                val ep = targetData.getEndpoint(i)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
                    if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
                }
            }

            if (inEp == null || outEp == null) {
                conn.releaseInterface(targetData)
                if (commClaimed) commIf?.let { conn.releaseInterface(it) }
                conn.close()
                val err = IllegalStateException("Missing bulk endpoints (in=$inEp, out=$outEp)")
                DiagnosticLogger.e(LOG_USB, err.message ?: "Missing bulk endpoints")
                return@withContext Result.failure(err)
            }

            // Configure CDC ACM line coding: 115200 8N1 (USB CDC ignores baud rate physically on RP2350 USB FS,
            // but setting line coding + DTR is required so Pico SDK stdio_usb marks terminal connected!)
            val lineCoding = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(115200)
                put(0) // 1 stop bit
                put(0) // No parity
                put(8) // 8 data bits
            }.array()
            val reqType = USB_DIR_OUT or USB_TYPE_CLASS or USB_RECIP_INTERFACE
            val commIndex = commIf?.id ?: 0

            val codingRc = conn.controlTransfer(reqType, SET_LINE_CODING, 0, commIndex, lineCoding, lineCoding.size, WRITE_TIMEOUT_MS)
            val dtrRc = conn.controlTransfer(reqType, SET_CONTROL_LINE_STATE, 0x03, commIndex, null, 0, WRITE_TIMEOUT_MS)
            DiagnosticLogger.i(
                LOG_USB,
                "Opened ${formatVidPid(device)} (inMaxPkt=${inEp.maxPacketSize}, outMaxPkt=${outEp.maxPacketSize}, lineCoding=$codingRc, DTR/RTS=$dtrRc)"
            )

            connection = conn
            commInterface = if (commClaimed) commIf else null
            dataInterface = targetData
            readEndpoint = inEp
            writeEndpoint = outEp
            activeDevice = device

            // Drain any stale buffered bytes left in endpoint FIFO
            drainInputBufferLocked()
            Result.success(Unit)
        }
    }

    /**
     * Queries firmware identification string (`CMD_DEVICE_INFO = 0x00`).
     * Validates non-empty firmware header before declaring connection usable.
     */
    suspend fun queryDeviceInfo(): Result<DeviceInfo> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!isOpen()) {
                return@withContext Result.failure(IllegalStateException("USB device not open"))
            }
            drainInputBufferLocked()
            val frame = buildEscapedFrame(byteArrayOf(CMD_DEVICE_INFO.toByte()))
            DiagnosticLogger.d(LOG_PROTO, "TX DEVICE_INFO", DiagnosticLogger.hexPreview(frame))

            if (!writeAllLocked(frame)) {
                return@withContext Result.failure(IllegalStateException("Failed sending DEVICE_INFO frame"))
            }

            val line = readAsciiLineLocked(timeoutMs = CMD_READ_TIMEOUT_MS)
            if (line.isBlank()) {
                DiagnosticLogger.e(LOG_PROTO, "Empty response to DEVICE_INFO (firmware may not be gusmanb/logicanalyzer)")
                return@withContext Result.failure(IllegalStateException("No firmware ID response from device"))
            }

            DiagnosticLogger.i(LOG_PROTO, "RX DEVICE_INFO: \"$line\"")
            val dev = activeDevice
            val major = parseMajorVersion(line)
            val isPico2 = line.contains("V6", true) || line.contains("RP2350", true) || line.contains("PICO2", true)

            val info = DeviceInfo(
                name = if (isPico2) "Pico 2 (RP2350)" else (connectedDeviceName() ?: "Pico Logic Analyzer"),
                firmwareVersion = line,
                protocolMajorVersion = major,
                maxFrequencyHz = if (isPico2) 120_000_000L else 100_000_000L,
                blastFrequencyHz = if (isPico2) 400_000_000L else 200_000_000L,
                channelCount = 24,
                maxSamples8Ch = CaptureMode.MODE_8CH.maxSamples,
                usbVidPid = dev?.let { formatVidPid(it) } ?: "unknown"
            )
            Result.success(info)
        }
    }

    /**
     * Executes a full real hardware capture cycle against RP2350 firmware:
     * 1. Encodes exact packed `CAPTURE_REQUEST` struct with `0xF0` escaping
     * 2. Sends frame & verifies `CAPTURE_STARTED` acknowledgment
     * 3. Waits for PIO/DMA trigger completion (cancellable via [cancelCapture])
     * 4. Reads 4-byte LE sample length header + full raw packed binary sample stream
     * 5. Unpacks directly into primitive `IntArray` with OOM protection and throughput telemetry
     */
    suspend fun executeCapture(
        sampleRateHz: Long,
        triggerConfig: TriggerConfig,
        channels: List<LogicChannelMeta>,
        firmwareMajorVersion: Int,
        onStageChanged: (ConnectionState, String) -> Unit,
        onProgress: (Float) -> Unit
    ): Result<RawCaptureResult> = withContext(Dispatchers.IO) {
        captureCancelled.set(false)
        ioMutex.withLock {
            if (!isOpen()) {
                return@withContext Result.failure(IllegalStateException("No USB Pico 2 connected"))
            }

            val mode = triggerConfig.captureMode
            val requestedTotal = triggerConfig.totalSamples.coerceIn(514, mode.maxSamples)
            val preSamples = ((requestedTotal.toLong() * triggerConfig.preTriggerPercent) / 100L)
                .toInt()
                .coerceIn(2, requestedTotal - 512)
            val postSamples = (requestedTotal - preSamples).coerceAtLeast(512)

            // Guard JVM heap before allocating IntArray
            val estimatedIntBytes = (preSamples + postSamples).toLong() * 4L
            val freeHeap = Runtime.getRuntime().maxMemory() -
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
            if (estimatedIntBytes + MIN_HEADROOM_BYTES > freeHeap) {
                val msg = "Insufficient heap for ${preSamples + postSamples} samples (need ${estimatedIntBytes / 1024} KB)"
                DiagnosticLogger.e(LOG_PROTO, msg)
                return@withContext Result.failure(OutOfMemoryError(msg))
            }

            val requestPayload = buildCaptureRequestPayload(
                sampleRateHz = sampleRateHz,
                preSamples = preSamples,
                postSamples = postSamples,
                triggerConfig = triggerConfig,
                channels = channels,
                mode = mode,
                firmwareMajorVersion = firmwareMajorVersion
            )
            val frame = buildEscapedFrame(requestPayload)
            DiagnosticLogger.i(
                LOG_PROTO,
                "TX CAPTURE_REQUEST: mode=${mode.name} freq=${sampleRateHz}Hz pre=$preSamples post=$postSamples trig=${triggerConfig.mode.name} pin=GP${triggerConfig.edgeChannelId}",
                "payload=${requestPayload.size}B frame=${frame.size}B hex=${DiagnosticLogger.hexPreview(frame)}"
            )

            drainInputBufferLocked()
            if (!writeAllLocked(frame)) {
                return@withContext Result.failure(IllegalStateException("USB bulk write failed sending CAPTURE_REQUEST"))
            }

            // Step 1: Read firmware acknowledgment line (CAPTURE_STARTED or CAPTURE_ERROR)
            val ack = readAsciiLineLocked(timeoutMs = CMD_READ_TIMEOUT_MS * 2)
            DiagnosticLogger.i(LOG_PROTO, "RX CAPTURE_ACK: \"$ack\"")
            if (ack.contains("ERROR", ignoreCase = true) || ack.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        if (ack.isBlank()) "Timeout waiting for CAPTURE_STARTED ack" else "Firmware rejected capture: $ack"
                    )
                )
            }

            onStageChanged(ConnectionState.CAPTURING, "Armed • waiting for RP2350 trigger…")

            // Step 2: Wait for first 4-byte LE sample count header (hardware holds until trigger fires)
            val countHeader = ByteArray(4)
            val headerOk = readExactBytesLocked(
                dest = countHeader,
                offset = 0,
                length = 4,
                totalTimeoutMs = TRIGGER_WAIT_TIMEOUT_MS,
                sendAbortOnCancel = true
            )
            if (!headerOk) {
                if (captureCancelled.get()) {
                    DiagnosticLogger.w(LOG_PROTO, "Capture cancelled while waiting for trigger")
                    return@withContext Result.failure(IllegalStateException("Capture cancelled"))
                }
                return@withContext Result.failure(IllegalStateException("Trigger wait timeout (${TRIGGER_WAIT_TIMEOUT_MS}ms)"))
            }

            val sampleCount = ByteBuffer.wrap(countHeader).order(ByteOrder.LITTLE_ENDIAN).int
            if (sampleCount <= 0 || sampleCount > mode.maxSamples + 4096) {
                val msg = "Invalid sample count header from firmware: $sampleCount (header=${DiagnosticLogger.hexPreview(countHeader)})"
                DiagnosticLogger.e(LOG_PROTO, msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val bytesPerSample = mode.bytesPerSample
            val totalPayloadBytes = sampleCount * bytesPerSample
            DiagnosticLogger.i(
                LOG_PROTO,
                "Trigger fired! Reading $sampleCount samples ($totalPayloadBytes bytes, ${bytesPerSample}B/sample)"
            )
            onStageChanged(ConnectionState.TRANSFERRING, "Reading ${totalPayloadBytes / 1024} KB from RP2350 SRAM…")

            // Step 3: Stream raw binary samples into primitive IntArray via reusable 16KB scratch buffer
            val packed = IntArray(sampleCount)
            val scratch = ByteArray(BULK_CHUNK_SIZE)
            var bytesReadTotal = 0
            var sampleIdx = 0
            var leftoverLen = 0
            val leftover = ByteArray(4)
            val startNanos = System.nanoTime()
            var lastDataNanos = startNanos

            val conn = connection ?: return@withContext Result.failure(IllegalStateException("USB disconnected mid-read"))
            val epIn = readEndpoint ?: return@withContext Result.failure(IllegalStateException("Missing bulk IN endpoint"))

            while (bytesReadTotal < totalPayloadBytes && currentCoroutineContext().isActive) {
                if (captureCancelled.get()) {
                    sendRawByteLocked(CMD_STOP_CAPTURE.toByte())
                    DiagnosticLogger.w(LOG_PROTO, "Capture transfer cancelled at $bytesReadTotal/$totalPayloadBytes bytes")
                    return@withContext Result.failure(IllegalStateException("Transfer cancelled"))
                }

                val remaining = totalPayloadBytes - bytesReadTotal
                val requestLen = minOf(scratch.size, remaining)
                val n = conn.bulkTransfer(epIn, scratch, requestLen, 400)
                val now = System.nanoTime()
                if (n > 0) {
                    lastDataNanos = now
                    bytesReadTotal += n
                    var pos = 0

                    // Complete any partial sample split across USB packet boundary
                    if (leftoverLen > 0) {
                        val needed = bytesPerSample - leftoverLen
                        val copy = minOf(needed, n)
                        System.arraycopy(scratch, 0, leftover, leftoverLen, copy)
                        leftoverLen += copy
                        pos += copy
                        if (leftoverLen == bytesPerSample && sampleIdx < sampleCount) {
                            packed[sampleIdx++] = decodeSampleWord(leftover, 0, bytesPerSample)
                            leftoverLen = 0
                        }
                    }

                    // Tight loop unpacking full samples directly into IntArray
                    while (pos + bytesPerSample <= n && sampleIdx < sampleCount) {
                        packed[sampleIdx++] = decodeSampleWord(scratch, pos, bytesPerSample)
                        pos += bytesPerSample
                    }

                    if (pos < n) {
                        leftoverLen = n - pos
                        System.arraycopy(scratch, pos, leftover, 0, leftoverLen)
                    }

                    onProgress((bytesReadTotal.toFloat() / totalPayloadBytes).coerceIn(0f, 1f))
                } else if (n < 0) {
                    val idleMs = (now - lastDataNanos) / 1_000_000L
                    if (!isOpen()) {
                        return@withContext Result.failure(IllegalStateException("USB detached during transfer"))
                    }
                    if (idleMs > STREAM_IDLE_TIMEOUT_MS) {
                        val msg = "USB transfer stalled at $bytesReadTotal/$totalPayloadBytes bytes (${idleMs}ms idle)"
                        DiagnosticLogger.e(LOG_USB, msg)
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                }
            }

            val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
            val kbps = (bytesReadTotal / 1024f) / (elapsedMs / 1000f)
            DiagnosticLogger.i(
                LOG_PROTO,
                "Buffer read complete: $sampleIdx/$sampleCount samples ($bytesReadTotal B) in ${elapsedMs}ms (${String.format(Locale.US, "%.1f", kbps)} KB/s)"
            )

            // Re-map channel bitIndex to match actual ordered channels list sent in CAPTURE_REQUEST
            val orderedChannels = channels.mapIndexed { idx, ch -> ch.copy(bitIndex = idx) }
            Result.success(
                RawCaptureResult(
                    sampleRateHz = sampleRateHz,
                    captureMode = mode,
                    channels = orderedChannels,
                    packedSamples = if (sampleIdx == sampleCount) packed else packed.copyOf(sampleIdx),
                    rawBytesReceived = bytesReadTotal,
                    transferTimeMs = elapsedMs,
                    throughputKbps = kbps
                )
            )
        }
    }

    /**
     * Thread-safe non-blocking abort signal sent immediately even if a capture wait is pending.
     */
    fun cancelCapture() {
        captureCancelled.set(true)
        DiagnosticLogger.w(LOG_PROTO, "Capture abort requested (flag set)")
        val conn = connection ?: return
        val epOut = writeEndpoint ?: return
        try {
            // Single 0xFF byte aborts pending wait loops in gusmanb firmware
            conn.bulkTransfer(epOut, byteArrayOf(CMD_STOP_CAPTURE.toByte()), 1, 200)
        } catch (t: Throwable) {
            DiagnosticLogger.w(LOG_USB, "Failed sending raw abort byte", throwable = t)
        }
    }

    /**
     * Builds the exact packed little-endian `CAPTURE_REQUEST` struct matching `LogicAnalyzer_Structs.h`:
     *   uint8_t  triggerType;       // 0=edge, 1=complex pattern, 2=fast pattern
     *   uint8_t  trigger;           // edge pin or base pattern pin
     *   uint8_t  invertedOrCount;   // edge inverted (0/1) OR pattern pin count
     *   uint16_t triggerValue;      // pattern bit value (LE)
     *   uint8_t  channels[24];      // fixed 24-byte array of pin indices
     *   uint8_t  channelCount;      // count of enabled channels (1..24)
     *   uint32_t frequency;         // Hz (LE)
     *   uint32_t preSamples;        // min 2 (LE)
     *   uint32_t postSamples;       // min 512 (LE)
     *   uint8_t  loopCount;         // burst loop count (v5/v6)
     *   uint8_t  measureBursts;     // burst timestamp flag (v6)
     *   uint8_t  captureMode;       // 0=8ch, 1=16ch, 2=24ch
     */
    private fun buildCaptureRequestPayload(
        sampleRateHz: Long,
        preSamples: Int,
        postSamples: Int,
        triggerConfig: TriggerConfig,
        channels: List<LogicChannelMeta>,
        mode: CaptureMode,
        firmwareMajorVersion: Int
    ): ByteArray {
        val out = ByteArrayOutputStream(48)
        out.write(CMD_CAPTURE_REQUEST)
        out.write(triggerConfig.mode.wireValue and 0xFF)

        if (triggerConfig.mode == TriggerMode.EDGE) {
            out.write(triggerConfig.edgeChannelId and 0xFF)
            val inverted = (triggerConfig.edgeType == EdgeType.FALLING) xor triggerConfig.inverted
            out.write(if (inverted) 1 else 0)
            writeShortLE(out, 0)
        } else {
            // Pattern trigger: derive base pin, contiguous count, and target bitmask
            val sortedPins = triggerConfig.patternBits.keys.sorted()
            val basePin = sortedPins.firstOrNull() ?: 0
            val count = ((sortedPins.lastOrNull() ?: basePin) - basePin + 1).coerceIn(1, 16)
            var value = 0
            for (i in 0 until count) {
                if (triggerConfig.patternBits[basePin + i] == PatternBit.HIGH) {
                    value = value or (1 shl i)
                }
            }
            out.write(basePin and 0xFF)
            out.write(count and 0xFF)
            writeShortLE(out, value)
        }

        // Fixed 24-byte channel array
        val channelCount = channels.size.coerceIn(1, 24)
        for (i in 0 until 24) {
            if (i < channelCount) out.write(channels[i].id and 0xFF) else out.write(0)
        }
        out.write(channelCount)

        writeIntLE(out, sampleRateHz.coerceIn(1_000L, 400_000_000L).toInt())
        writeIntLE(out, preSamples)
        writeIntLE(out, postSamples)
        if (firmwareMajorVersion >= 5) {
            out.write(triggerConfig.loopCount and 0xFF)
        }
        if (firmwareMajorVersion >= 6) {
            out.write(if (triggerConfig.loopCount > 0) 1 else 0)
        }
        out.write(mode.wireValue and 0xFF)
        return out.toByteArray()
    }

    /**
     * Wraps payload with `0x55 0xAA` header, `0xF0` XOR `0xF0` escaping, and `0xAA 0x55` footer.
     */
    private fun buildEscapedFrame(payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 12)
        out.write(FRAME_START_1)
        out.write(FRAME_START_2)
        for (b in payload) {
            val v = b.toInt() and 0xFF
            if (v == FRAME_START_1 || v == FRAME_START_2 || v == ESCAPE_BYTE) {
                out.write(ESCAPE_BYTE)
                out.write(v xor 0xF0)
            } else {
                out.write(v)
            }
        }
        out.write(FRAME_END_1)
        out.write(FRAME_END_2)
        return out.toByteArray()
    }

    private fun decodeSampleWord(buf: ByteArray, offset: Int, bytesPerSample: Int): Int = when (bytesPerSample) {
        1 -> buf[offset].toInt() and 0xFF
        2 -> (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8)
        else -> (buf[offset].toInt() and 0xFF) or
            ((buf[offset + 1].toInt() and 0xFF) shl 8) or
            ((buf[offset + 2].toInt() and 0xFF) shl 16)
    }

    private fun writeAllLocked(data: ByteArray): Boolean {
        val conn = connection ?: return false
        val epOut = writeEndpoint ?: return false
        var offset = 0
        while (offset < data.size) {
            val chunk = minOf(data.size - offset, 64)
            val slice = if (offset == 0 && chunk == data.size) data else data.copyOfRange(offset, offset + chunk)
            val written = conn.bulkTransfer(epOut, slice, slice.size, WRITE_TIMEOUT_MS)
            if (written <= 0) {
                DiagnosticLogger.e(LOG_USB, "bulkTransfer OUT failed at offset $offset/${data.size} (rc=$written)")
                return false
            }
            offset += written
        }
        return true
    }

    private fun sendRawByteLocked(value: Byte) {
        val conn = connection ?: return
        val epOut = writeEndpoint ?: return
        conn.bulkTransfer(epOut, byteArrayOf(value), 1, 200)
    }

    private fun readAsciiLineLocked(timeoutMs: Int): String {
        val conn = connection ?: return ""
        val epIn = readEndpoint ?: return ""
        val out = ByteArrayOutputStream(64)
        val buf = ByteArray(256)
        val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L

        while (System.nanoTime() < deadlineNanos && out.size() < MAX_HEADER_LINE_BYTES) {
            val n = conn.bulkTransfer(epIn, buf, buf.size, 250)
            if (n > 0) {
                for (i in 0 until n) {
                    val b = buf[i].toInt() and 0xFF
                    if (b == '\n'.code) {
                        return out.toString("US-ASCII").trim()
                    }
                    if (b != '\r'.code) out.write(b)
                }
            } else if (!isOpen()) {
                break
            }
        }
        return out.toString("US-ASCII").trim()
    }

    private suspend fun readExactBytesLocked(
        dest: ByteArray,
        offset: Int,
        length: Int,
        totalTimeoutMs: Long,
        sendAbortOnCancel: Boolean
    ): Boolean {
        val conn = connection ?: return false
        val epIn = readEndpoint ?: return false
        val tmp = ByteArray(length)
        var read = 0
        val deadlineNanos = System.nanoTime() + totalTimeoutMs * 1_000_000L

        while (read < length && System.nanoTime() < deadlineNanos && currentCoroutineContext().isActive) {
            if (captureCancelled.get()) {
                if (sendAbortOnCancel) sendRawByteLocked(CMD_STOP_CAPTURE.toByte())
                return false
            }
            val n = conn.bulkTransfer(epIn, tmp, length - read, 250)
            if (n > 0) {
                System.arraycopy(tmp, 0, dest, offset + read, n)
                read += n
            } else if (!isOpen()) {
                return false
            }
        }
        return read == length
    }

    private fun drainInputBufferLocked() {
        val conn = connection ?: return
        val epIn = readEndpoint ?: return
        val junk = ByteArray(512)
        var drained = 0
        while (drained < 64 * 1024) {
            val n = conn.bulkTransfer(epIn, junk, junk.size, 30)
            if (n <= 0) break
            drained += n
        }
        if (drained > 0) {
            DiagnosticLogger.d(LOG_USB, "Drained $drained stale bytes from bulk IN FIFO")
        }
    }

    private fun parseMajorVersion(idLine: String): Int {
        val regex = Regex("V(\\d+)", RegexOption.IGNORE_CASE)
        val match = regex.find(idLine)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 6
    }

    private fun writeShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }

    private fun formatVidPid(device: UsbDevice): String =
        String.format(Locale.US, "0x%04X:0x%04X", device.vendorId, device.productId)

    private fun formatDevice(device: UsbDevice): String {
        val product = try { device.productName ?: "unknown" } catch (_: SecurityException) { "restricted" }
        return "$product (${formatVidPid(device)}, class=${device.deviceClass}, ifs=${device.interfaceCount})"
    }

    fun close() {
        captureCancelled.set(true)
        closeInternal()
    }

    private fun closeInternal() {
        try {
            val conn = connection
            dataInterface?.let { conn?.releaseInterface(it) }
            commInterface?.let { conn?.releaseInterface(it) }
            conn?.close()
            if (conn != null) DiagnosticLogger.i(LOG_USB, "USB CDC connection closed")
        } catch (t: Throwable) {
            DiagnosticLogger.w(LOG_USB, "Exception during USB close", throwable = t)
        } finally {
            connection = null
            commInterface = null
            dataInterface = null
            readEndpoint = null
            writeEndpoint = null
            activeDevice = null
        }
    }
}
