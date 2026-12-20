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
 * - Exact `gusmanb` ARM-aligned `CAPTURE_REQUEST` binary layout + `0xF0` byte stuffing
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
        private const val CAPTURE_ACK_TIMEOUT_MS = 4000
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
    private val deviceNeedsAbort = AtomicBoolean(false)

    @Volatile private var connection: UsbDeviceConnection? = null
    @Volatile private var commInterface: UsbInterface? = null
    @Volatile private var dataInterface: UsbInterface? = null
    @Volatile private var readEndpoint: UsbEndpoint? = null
    @Volatile private var writeEndpoint: UsbEndpoint? = null
    @Volatile private var activeDevice: UsbDevice? = null
    @Volatile private var lastFirmwareVersion: String = "unknown"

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

            val line = readAsciiLineLocked(timeoutMs = CMD_READ_TIMEOUT_MS, skipBlankLines = true)
            if (line.isBlank()) {
                DiagnosticLogger.e(LOG_PROTO, "Empty response to DEVICE_INFO (firmware may not be gusmanb/logicanalyzer)")
                return@withContext Result.failure(IllegalStateException("No firmware ID response from device"))
            }

            DiagnosticLogger.i(LOG_PROTO, "RX DEVICE_INFO: \"$line\"")
            lastFirmwareVersion = line
            val dev = activeDevice
            val major = parseMajorVersion(line)
            val isPico2 = line.contains("V6", true) || line.contains("RP2350", true) || line.contains("PICO2", true)

            val info = DeviceInfo(
                name = if (isPico2) "Pico 2 (RP2350)" else (connectedDeviceName() ?: "Pico Logic Analyzer"),
                firmwareVersion = line,
                protocolMajorVersion = major,
                maxFrequencyHz = if (isPico2) 200_000_000L else 100_000_000L,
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
            val isBlastRate = sampleRateHz > 200_000_000L
            if (isBlastRate && triggerConfig.mode != TriggerMode.EDGE) {
                val msg = "Blast mode (${sampleRateHz / 1_000_000} MS/s) supports Edge trigger only — switch Trigger Mode to Edge or lower rate to ≤ 200 MS/s."
                DiagnosticLogger.w(LOG_PROTO, "Blast validation failed: $msg")
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            val loops = if (isBlastRate) 0 else triggerConfig.loopCount.coerceIn(0, 255)
            // Keep pre + post * (loopCount + 1) strictly below hardware maxSamples
            val maxSingleTotal = ((mode.maxSamples - 1) / (loops + 1)).coerceAtLeast(514)
            val requestedTotal = triggerConfig.totalSamples.coerceIn(514, maxSingleTotal)
            val preSamples = if (isBlastRate) {
                0
            } else {
                ((requestedTotal.toLong() * triggerConfig.preTriggerPercent) / 100L)
                    .toInt()
                    .coerceIn(2, requestedTotal - 512)
            }
            val postSamples = if (isBlastRate) {
                requestedTotal.coerceAtLeast(512)
            } else {
                (requestedTotal - preSamples).coerceAtLeast(512)
            }

            // Guard JVM heap before allocating IntArray
            val estimatedIntBytes = (preSamples + postSamples * (loops + 1)).toLong() * 4L
            val freeHeap = Runtime.getRuntime().maxMemory() -
                (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
            if (estimatedIntBytes + MIN_HEADROOM_BYTES > freeHeap) {
                val msg = "Insufficient heap for ${preSamples + postSamples} samples (need ${estimatedIntBytes / 1024} KB)"
                DiagnosticLogger.e(LOG_PROTO, msg)
                return@withContext Result.failure(OutOfMemoryError(msg))
            }

            // If a prior capture timed out or was cancelled, explicitly abort the RP2350 trigger loop
            // before sending a new framed CAPTURE_REQUEST so the first frame bytes aren't swallowed.
            if (deviceNeedsAbort.getAndSet(false)) {
                abortAndDrainLocked("Pre-capture recovery abort")
            }

            // Validate trigger parameters against gusmanb firmware limits before sending
            val maxAllowedCh = when (mode) {
                CaptureMode.MODE_8CH -> 7
                CaptureMode.MODE_16CH -> 15
                CaptureMode.MODE_24CH -> 23
            }
            val trigSummary = validateAndDescribeTrigger(triggerConfig, maxAllowedCh)
            if (trigSummary.errorMessage != null) {
                DiagnosticLogger.w(LOG_PROTO, "Trigger validation failed: ${trigSummary.errorMessage}")
                return@withContext Result.failure(IllegalArgumentException(trigSummary.errorMessage))
            }
            if (trigSummary.warningMessage != null) {
                DiagnosticLogger.w(LOG_PROTO, trigSummary.warningMessage)
            }

            if (!isBlastRate && sampleRateHz > 120_000_000L && triggerConfig.mode == TriggerMode.PATTERN_COMPLEX) {
                DiagnosticLogger.w(
                    LOG_PROTO,
                    "Complex Pattern trigger at ${sampleRateHz / 1_000_000} MS/s may be rejected by RP2350 firmware — prefer Fast (5-bit) or Edge trigger."
                )
            }

            val requestPayload = buildCaptureRequestPayload(
                sampleRateHz = sampleRateHz,
                preSamples = preSamples,
                postSamples = postSamples,
                triggerConfig = triggerConfig,
                channels = channels,
                mode = mode,
                firmwareMajorVersion = firmwareMajorVersion,
                loopCountOverride = loops
            )
            val frame = buildEscapedFrame(requestPayload)
            val fwChannels = channels.joinToString(",") { "CH${gpioToFirmwareChannel(it.id)}(GP${it.id})" }
            val blastPrefix = if (isBlastRate) "[BLAST] " else ""
            DiagnosticLogger.i(
                LOG_PROTO,
                "${blastPrefix}TX CAPTURE_REQUEST: fw=\"$lastFirmwareVersion\"(v$firmwareMajorVersion) mode=${mode.name} freq=${sampleRateHz}Hz pre=$preSamples post=$postSamples loop=$loops ${trigSummary.logDetail} [$fwChannels]",
                "payload=${requestPayload.size}B frame=${frame.size}B hex=${DiagnosticLogger.hexPreview(frame, maxBytes = frame.size)}"
            )

            drainInputBufferLocked()
            if (!writeAllLocked(frame)) {
                return@withContext Result.failure(IllegalStateException("USB bulk write failed sending CAPTURE_REQUEST"))
            }

            // Step 1: Read firmware acknowledgment line (CAPTURE_STARTED or CAPTURE_ERROR)
            val ack = readCaptureAckLocked(timeoutMs = CAPTURE_ACK_TIMEOUT_MS)
            DiagnosticLogger.i(LOG_PROTO, "RX CAPTURE_ACK: \"$ack\"")
            if (ack.contains("ERROR", ignoreCase = true) || ack.isBlank()) {
                val detail = if (ack.isBlank()) {
                    // Attempt non-destructive abort + DEVICE_INFO probe to distinguish stuck trigger vs hung firmware
                    abortAndDrainLocked("Ack-timeout recovery abort")
                    val probeReply = probeDeviceAliveLocked()
                    DiagnosticLogger.w(
                        LOG_PROTO,
                        "Post-timeout DEVICE_INFO probe: ${if (probeReply.isBlank()) "NO RESPONSE (device likely hung)" else "\"$probeReply\""}"
                    )
                    when {
                        probeReply.isBlank() && sampleRateHz > 120_000_000L ->
                            "No CAPTURE_STARTED ack and Pico 2 stopped responding at ${sampleRateHz / 1_000_000} MS/s (fw=$lastFirmwareVersion). Replug USB OTG and try 120 MS/s or 100 MS/s."
                        probeReply.isBlank() ->
                            "Timeout waiting for CAPTURE_STARTED ack — Pico 2 stopped responding (fw=$lastFirmwareVersion). Try replugging USB OTG."
                        sampleRateHz > 120_000_000L ->
                            "Timeout waiting for CAPTURE_STARTED ack (device alive after reset). ${sampleRateHz / 1_000_000} MS/s may not be supported for ${triggerConfig.mode.label} mode on \"$lastFirmwareVersion\" — try 120 MS/s."
                        else ->
                            "Timeout waiting for CAPTURE_STARTED ack (device recovered after reset; fw=$lastFirmwareVersion). Retry capture or check trigger settings."
                    }
                } else if (sampleRateHz > 120_000_000L) {
                    "Firmware \"$lastFirmwareVersion\" rejected ${sampleRateHz / 1_000_000} MS/s ($ack). Verify Pico 2 firmware supports 200/400 MHz OC or try 120 MS/s."
                } else {
                    "Firmware \"$lastFirmwareVersion\" rejected capture: $ack"
                }
                return@withContext Result.failure(IllegalStateException(detail))
            }

            deviceNeedsAbort.set(true)
            onStageChanged(ConnectionState.CAPTURING, "Armed • waiting for RP2350 trigger…")

            // Step 2: Wait for first 4-byte LE sample count header (hardware holds until trigger fires)
            val countHeader = ByteArray(4)
            val headerOk = readExactBytesLocked(
                dest = countHeader,
                offset = 0,
                length = 4,
                totalTimeoutMs = TRIGGER_WAIT_TIMEOUT_MS,
                sendAbortOnExit = true
            )
            if (!headerOk) {
                if (captureCancelled.get()) {
                    deviceNeedsAbort.set(false)
                    DiagnosticLogger.w(LOG_PROTO, "Capture cancelled while waiting for trigger")
                    return@withContext Result.failure(IllegalStateException("Capture cancelled"))
                }
                // Always send abort + drain after trigger timeout so RP2350 doesn't stay stuck armed
                abortAndDrainLocked("Trigger timeout abort")
                deviceNeedsAbort.set(false)
                val hint = if (triggerConfig.mode == TriggerMode.EDGE) {
                    "Check edge pin CH${gpioToFirmwareChannel(triggerConfig.edgeChannelId)}(GP${triggerConfig.edgeChannelId}) has transitions."
                } else {
                    "Check pattern matches active pins (interior X bits are treated as 0 by hardware)."
                }
                return@withContext Result.failure(
                    IllegalStateException("Trigger wait timeout (${TRIGGER_WAIT_TIMEOUT_MS / 1000}s). $hint")
                )
            }

            val sampleCount = ByteBuffer.wrap(countHeader).order(ByteOrder.LITTLE_ENDIAN).int
            if (sampleCount <= 0 || sampleCount > mode.maxSamples + 4096) {
                abortAndDrainLocked("Invalid sample count recovery")
                deviceNeedsAbort.set(false)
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
            deviceNeedsAbort.set(false)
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
        deviceNeedsAbort.set(true)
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
     * Maps a physical RP2350 GPIO pin number (GP2..GP22, GP26..GP28) to the 0-based
     * logical channel index expected by `gusmanb/logicanalyzer` `pinMap[]`.
     *   pinMap[] = {2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,26,27,28}
     */
    internal fun gpioToFirmwareChannel(gpioPin: Int): Int = when (gpioPin) {
        in 2..22 -> gpioPin - 2
        in 26..28 -> gpioPin - 5 // GP26 -> 21, GP27 -> 22, GP28 -> 23
        else -> gpioPin.coerceIn(0, 23)
    }

    /**
     * Builds the exact ARM Cortex-M33 naturally aligned little-endian `CAPTURE_REQUEST` struct
     * matching `LogicAnalyzer_Structs.h` (no `#pragma pack`) and the C# host driver's
     * `[StructLayout(LayoutKind.Sequential)]` layout:
     *   payload[0]      uint8_t  cmd = 0x01
     *   struct +0       uint8_t  triggerType;       // 0=edge, 1=complex pattern, 2=fast pattern
     *   struct +1       uint8_t  trigger;           // 0-based logical channel index
     *   struct +2       uint8_t  invertedOrCount;   // edge inverted (0/1) OR pattern pin count
     *   struct +3       uint8_t  _pad0 = 0;         // alignment pad before uint16_t triggerValue
     *   struct +4..5    uint16_t triggerValue;      // pattern bit value (LE)
     *   struct +6..29   uint8_t  channels[24];      // 0-based logical channel indices
     *   struct +30      uint8_t  channelCount;      // count of enabled channels (1..24)
     *   struct +31      uint8_t  _pad1 = 0;         // alignment pad before uint32_t frequency
     *   struct +32..35  uint32_t frequency;         // Hz (LE)
     *   struct +36..39  uint32_t preSamples;        // min 2 (LE)
     *   struct +40..43  uint32_t postSamples;       // min 512 (LE)
     *   struct +44..47  [v4: captureMode, 0, 0, 0]
     *                   [v5: loopCount, captureMode, 0, 0]
     *                   [v6: loopCount, measureBursts, captureMode, 0]
     * Total: 1 (cmd) + 48 (sizeof(CAPTURE_REQUEST)) = 49 bytes.
     */
    private data class TriggerValidationResult(
        val logDetail: String,
        val warningMessage: String? = null,
        val errorMessage: String? = null
    )

    private fun validateAndDescribeTrigger(
        triggerConfig: TriggerConfig,
        maxAllowedCh: Int
    ): TriggerValidationResult {
        if (triggerConfig.mode == TriggerMode.EDGE) {
            val trigCh = gpioToFirmwareChannel(triggerConfig.edgeChannelId)
            if (trigCh !in 0..maxAllowedCh) {
                return TriggerValidationResult(
                    logDetail = "trig=EDGE ch=$trigCh(out-of-range)",
                    errorMessage = "Edge trigger CH$trigCh is outside current mode (CH0–CH$maxAllowedCh)."
                )
            }
            val inv = (triggerConfig.edgeType == EdgeType.FALLING) xor triggerConfig.inverted
            return TriggerValidationResult(
                logDetail = "trig=EDGE ch=$trigCh(GP${triggerConfig.edgeChannelId}) inv=${if (inv) 1 else 0}"
            )
        }

        val activePins = triggerConfig.patternBits
            .filter { (gpio, bit) -> bit != PatternBit.DONT_CARE && gpioToFirmwareChannel(gpio) in 0..maxAllowedCh }
            .keys
            .sortedBy { gpioToFirmwareChannel(it) }

        if (activePins.isEmpty()) {
            return TriggerValidationResult(
                logDetail = "trig=${triggerConfig.mode.name} empty",
                errorMessage = "Set at least one probe to 1 or 0 in Pattern Mask (or switch to Edge trigger)."
            )
        }

        val baseCh = gpioToFirmwareChannel(activePins.first())
        val maxCh = gpioToFirmwareChannel(activePins.last())
        val spanCount = maxCh - baseCh + 1

        if (triggerConfig.mode == TriggerMode.PATTERN_FAST && spanCount > 5) {
            return TriggerValidationResult(
                logDetail = "trig=PATTERN_FAST base=CH$baseCh count=$spanCount",
                errorMessage = "Fast pattern trigger supports max 5 contiguous channels (CH$baseCh–CH$maxCh spans $spanCount). Narrow the pins or switch to Pattern mode."
            )
        }
        if (spanCount > 16) {
            return TriggerValidationResult(
                logDetail = "trig=${triggerConfig.mode.name} base=CH$baseCh count=$spanCount",
                errorMessage = "Pattern trigger spans $spanCount channels (CH$baseCh–CH$maxCh), max is 16 contiguous channels."
            )
        }

        var value = 0
        var hasGap = false
        val patternStr = buildString {
            for (i in 0 until spanCount) {
                val targetCh = baseCh + i
                val gpio = CaptureBuffer.PICO2_PIN_MAP.getOrNull(targetCh)
                val bit = if (gpio != null) triggerConfig.patternBits[gpio] ?: PatternBit.DONT_CARE else PatternBit.DONT_CARE
                if (bit == PatternBit.DONT_CARE) hasGap = true
                if (bit == PatternBit.HIGH) value = value or (1 shl i)
                append(if (bit == PatternBit.HIGH) '1' else '0')
            }
        }
        val warning = if (hasGap) {
            "Pattern CH$baseCh..CH$maxCh has interior X pin(s); hardware treats them as 0 (effective bits LSB->MSB: $patternStr)."
        } else null
        return TriggerValidationResult(
            logDetail = "trig=${triggerConfig.mode.name} base=CH$baseCh count=$spanCount val=0x${value.toString(16)}(lsb:$patternStr)",
            warningMessage = warning
        )
    }

    internal fun buildCaptureRequestPayload(
        sampleRateHz: Long,
        preSamples: Int,
        postSamples: Int,
        triggerConfig: TriggerConfig,
        channels: List<LogicChannelMeta>,
        mode: CaptureMode,
        firmwareMajorVersion: Int,
        loopCountOverride: Int = triggerConfig.loopCount
    ): ByteArray {
        val out = ByteArrayOutputStream(49)
        out.write(CMD_CAPTURE_REQUEST)
        out.write(triggerConfig.mode.wireValue and 0xFF) // +0 triggerType

        val maxAllowedChForTrig = when (mode) {
            CaptureMode.MODE_8CH -> 7
            CaptureMode.MODE_16CH -> 15
            CaptureMode.MODE_24CH -> 23
        }

        if (triggerConfig.mode == TriggerMode.EDGE) {
            val ch = gpioToFirmwareChannel(triggerConfig.edgeChannelId).coerceIn(0, maxAllowedChForTrig)
            out.write(ch and 0xFF)            // +1 trigger
            val inverted = (triggerConfig.edgeType == EdgeType.FALLING) xor triggerConfig.inverted
            out.write(if (inverted) 1 else 0) // +2 inverted
            out.write(0)                      // +3 alignment pad for uint16_t
            writeShortLE(out, 0)              // +4..5 triggerValue
        } else {
            // Pattern trigger: derive base logical channel, contiguous count, and target bitmask
            // strictly from active pins within the current capture mode.
            val activePins = triggerConfig.patternBits
                .filter { (gpio, bit) -> bit != PatternBit.DONT_CARE && gpioToFirmwareChannel(gpio) in 0..maxAllowedChForTrig }
                .keys
                .sortedBy { gpioToFirmwareChannel(it) }
            val baseGpio = activePins.firstOrNull() ?: triggerConfig.edgeChannelId
            val baseChannel = gpioToFirmwareChannel(baseGpio).coerceIn(0, maxAllowedChForTrig)
            val maxCount = if (triggerConfig.mode == TriggerMode.PATTERN_FAST) 5 else 16
            val count = if (activePins.isEmpty()) {
                1
            } else {
                val maxCh = gpioToFirmwareChannel(activePins.last())
                (maxCh - baseChannel + 1).coerceIn(1, maxCount)
            }
            var value = 0
            for (i in 0 until count) {
                val targetCh = baseChannel + i
                val gpio = CaptureBuffer.PICO2_PIN_MAP.getOrNull(targetCh) ?: continue
                if (triggerConfig.patternBits[gpio] == PatternBit.HIGH) {
                    value = value or (1 shl i)
                }
            }
            out.write(baseChannel and 0xFF) // +1 trigger base channel
            out.write(count and 0xFF)       // +2 count
            out.write(0)                    // +3 alignment pad for uint16_t
            writeShortLE(out, value)        // +4..5 triggerValue
        }

        // +6..29 Fixed 24-byte logical channel index array
        val maxAllowedCh = when (mode) {
            CaptureMode.MODE_8CH -> 7
            CaptureMode.MODE_16CH -> 15
            CaptureMode.MODE_24CH -> 23
        }
        val channelCount = channels.size.coerceIn(1, minOf(24, mode.channelCount))
        for (i in 0 until 24) {
            if (i < channelCount) {
                val logicalCh = gpioToFirmwareChannel(channels[i].id).coerceIn(0, maxAllowedCh)
                out.write(logicalCh and 0xFF)
            } else {
                out.write(0)
            }
        }
        out.write(channelCount) // +30 channelCount
        out.write(0)            // +31 alignment pad for uint32_t

        writeIntLE(out, sampleRateHz.coerceIn(1_000L, 400_000_000L).toInt()) // +32..35 frequency
        writeIntLE(out, preSamples)                                          // +36..39 preSamples
        writeIntLE(out, postSamples)                                         // +40..43 postSamples

        val isBlast = sampleRateHz > 200_000_000L
        val loops = if (isBlast) 0 else loopCountOverride.coerceIn(0, 255)
        if (firmwareMajorVersion >= 5) {
            out.write(loops) // +44 loopCount
        }
        if (firmwareMajorVersion >= 6) {
            out.write(if (!isBlast && loops > 0) 1 else 0) // +45 measureBursts
        }
        out.write(mode.wireValue and 0xFF) // +44 (v4) / +45 (v5) / +46 (v6) captureMode

        // Pad struct tail to 4-byte ARM alignment (sizeof(CAPTURE_REQUEST) == 48 -> payload == 49B)
        while (out.size() < 49) {
            out.write(0)
        }
        return out.toByteArray()
    }

    /**
     * Wraps payload with `0x55 0xAA` header, `0xF0` XOR `0xF0` escaping, and `0xAA 0x55` footer.
     */
    internal fun buildEscapedFrame(payload: ByteArray): ByteArray {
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
        val maxPkt = epOut.maxPacketSize.coerceAtLeast(64)
        var offset = 0
        while (offset < data.size) {
            val chunk = minOf(data.size - offset, maxPkt)
            val slice = if (offset == 0 && chunk == data.size) data else data.copyOfRange(offset, offset + chunk)
            val written = conn.bulkTransfer(epOut, slice, slice.size, WRITE_TIMEOUT_MS)
            if (written <= 0) {
                DiagnosticLogger.e(LOG_USB, "bulkTransfer OUT failed at offset $offset/${data.size} (rc=$written)")
                return false
            }
            offset += written
        }
        // Send zero-length packet if transfer lands on exact USB FS bulk packet boundary
        if (data.isNotEmpty() && data.size % maxPkt == 0) {
            conn.bulkTransfer(epOut, ByteArray(0), 0, 200)
        }
        return true
    }

    private fun sendRawByteLocked(value: Byte) {
        val conn = connection ?: return
        val epOut = writeEndpoint ?: return
        conn.bulkTransfer(epOut, byteArrayOf(value), 1, 200)
    }

    private fun abortAndDrainLocked(reason: String) {
        DiagnosticLogger.w(LOG_PROTO, "$reason: sending 0xFF abort and draining FIFO")
        sendRawByteLocked(CMD_STOP_CAPTURE.toByte())
        try {
            Thread.sleep(100L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        drainInputBufferLocked()
    }

    private fun probeDeviceAliveLocked(): String {
        val frame = buildEscapedFrame(byteArrayOf(CMD_DEVICE_INFO.toByte()))
        if (!writeAllLocked(frame)) return ""
        return readAsciiLineLocked(timeoutMs = 800, skipBlankLines = true)
    }

    private fun readCaptureAckLocked(timeoutMs: Int): String {
        val conn = connection ?: return ""
        val epIn = readEndpoint ?: return ""
        val lineBuf = ByteArrayOutputStream(64)
        val buf = ByteArray(256)
        val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
        var lastNonEmpty = ""

        while (System.nanoTime() < deadlineNanos) {
            val n = conn.bulkTransfer(epIn, buf, buf.size, 250)
            if (n > 0) {
                for (i in 0 until n) {
                    val b = buf[i].toInt() and 0xFF
                    if (b == '\n'.code) {
                        val line = lineBuf.toString("US-ASCII").trim()
                        lineBuf.reset()
                        if (line.isNotEmpty()) {
                            lastNonEmpty = line
                            DiagnosticLogger.d(LOG_PROTO, "RX ack candidate: \"$line\"")
                            if (line.contains("STARTED", ignoreCase = true) ||
                                line.contains("ERROR", ignoreCase = true)
                            ) {
                                return line
                            }
                        }
                    } else if (b != '\r'.code && lineBuf.size() < MAX_HEADER_LINE_BYTES) {
                        lineBuf.write(b)
                    }
                }
            } else if (!isOpen()) {
                break
            }
        }
        val tail = lineBuf.toString("US-ASCII").trim()
        return tail.ifEmpty { lastNonEmpty }
    }

    private fun readAsciiLineLocked(timeoutMs: Int, skipBlankLines: Boolean = false): String {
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
                        val line = out.toString("US-ASCII").trim()
                        out.reset()
                        if (!skipBlankLines || line.isNotEmpty()) {
                            return line
                        }
                    } else if (b != '\r'.code) {
                        out.write(b)
                    }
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
        sendAbortOnExit: Boolean
    ): Boolean {
        val conn = connection ?: return false
        val epIn = readEndpoint ?: return false
        val tmp = ByteArray(length)
        var read = 0
        val deadlineNanos = System.nanoTime() + totalTimeoutMs * 1_000_000L

        while (read < length && System.nanoTime() < deadlineNanos && currentCoroutineContext().isActive) {
            if (captureCancelled.get()) {
                if (sendAbortOnExit) sendRawByteLocked(CMD_STOP_CAPTURE.toByte())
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
        if (read < length && sendAbortOnExit) {
            sendRawByteLocked(CMD_STOP_CAPTURE.toByte())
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
            lastFirmwareVersion = "unknown"
            deviceNeedsAbort.set(false)
        }
    }
}
