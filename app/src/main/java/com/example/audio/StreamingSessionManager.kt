package com.example.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Base64
import com.example.data.SettingsRepository
import com.example.model.AppSettings
import com.example.model.AudioSourceType
import com.example.model.ConnectionStatus
import com.example.model.ConnectionTransport
import com.example.model.DiscoveredDesktop
import com.example.model.LatencyPreset
import com.example.model.PairingPayload
import com.example.model.SyncMetrics
import com.example.model.VolumeState
import com.example.model.WaveformSnapshot
import com.example.network.LanDiscoveryManager
import com.example.protocol.FrameCodec
import com.example.protocol.ProtocolConstants
import com.example.protocol.ProtocolCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import javax.crypto.SecretKey

/**
 * Core real-time audio streaming, security pairing, clock synchronization,
 * and automatic reconnection engine shared across UI and ForegroundService.
 */
class StreamingSessionManager private constructor(private val context: Context) {

    val settingsRepository = SettingsRepository(context)
    val discoveryManager = LanDiscoveryManager(context)
    private val micStreamer = AndroidMicStreamer(context)
    private val player = AudioTrackPlayer()
    private val jitterBuffer = AdaptiveJitterBuffer()
    private val clockSync = ClockSynchronizer()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _connectedDesktop = MutableStateFlow<DiscoveredDesktop?>(null)
    val connectedDesktop: StateFlow<DiscoveredDesktop?> = _connectedDesktop.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _activeSource = MutableStateFlow(AudioSourceType.LAPTOP_SYSTEM)
    val activeSource: StateFlow<AudioSourceType> = _activeSource.asStateFlow()

    private val _volumeState = MutableStateFlow(VolumeState())
    val volumeState: StateFlow<VolumeState> = _volumeState.asStateFlow()

    private val _syncMetrics = MutableStateFlow(SyncMetrics())
    val syncMetrics: StateFlow<SyncMetrics> = _syncMetrics.asStateFlow()

    private val _waveform = MutableStateFlow(WaveformSnapshot())
    val waveform: StateFlow<WaveformSnapshot> = _waveform.asStateFlow()

    private val _statusMessage = MutableStateFlow("Ready to pair with a laptop companion")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _androidMicEnabled = MutableStateFlow(false)
    val androidMicEnabled: StateFlow<Boolean> = _androidMicEnabled.asStateFlow()

    @Volatile
    private var sessionKey: SecretKey? = null
    private var controlSocket: Socket? = null
    private var controlOut: DataOutputStream? = null
    private var udpSocket: DatagramSocket? = null
    private var tcpAudioSocket: Socket? = null

    private var connectionJob: Job? = null
    private var playbackJob: Job? = null
    private var manualDisconnect = false

    private var currentHost: String = ""
    private var currentPort: Int = ProtocolConstants.CONTROL_PORT
    private var currentPairingCode: String = ""
    private var currentTransport: ConnectionTransport = ConnectionTransport.WIFI
    private var latestSettings: AppSettings = AppSettings()

    init {
        scope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                latestSettings = settings
                jitterBuffer.setTargetBufferMs(settings.targetBufferMs)
            }
        }
    }

    fun connectWithPayload(payload: PairingPayload, transport: ConnectionTransport) {
        connect(
            host = payload.host,
            port = payload.port,
            pairingCode = payload.pairingCode,
            deviceName = payload.deviceName,
            osPlatform = payload.osPlatform,
            transport = transport
        )
    }

    fun connect(
        host: String,
        port: Int = ProtocolConstants.CONTROL_PORT,
        pairingCode: String,
        deviceName: String = host,
        osPlatform: String = "Desktop",
        transport: ConnectionTransport = ConnectionTransport.WIFI
    ) {
        manualDisconnect = false
        currentHost = host.trim()
        currentPort = port
        currentPairingCode = pairingCode.trim()
        currentTransport = transport
        _lastError.value = null

        connectionJob?.cancel()
        connectionJob = scope.launch {
            settingsRepository.update {
                it.copy(
                    lastHost = currentHost,
                    lastPort = currentPort,
                    lastDeviceName = deviceName,
                    lastPairingCode = currentPairingCode,
                    preferredTransport = transport.name
                )
            }

            var attempt = 0
            while (isActive && !manualDisconnect) {
                try {
                    _connectionStatus.value = if (attempt == 0) ConnectionStatus.PAIRING else ConnectionStatus.RECONNECTING
                    _statusMessage.value = if (attempt == 0) {
                        "Performing ECDH handshake with $currentHost..."
                    } else {
                        "Reconnecting to $currentHost (attempt ${attempt + 1})..."
                    }

                    runSessionLoop(deviceName, osPlatform)

                    if (manualDisconnect || !latestSettings.autoReconnect) break
                } catch (e: SecurityException) {
                    _connectionStatus.value = ConnectionStatus.ERROR
                    _lastError.value = e.message ?: "Authentication failed"
                    _statusMessage.value = "Pairing rejected: verify 6-digit code"
                    break
                } catch (e: Exception) {
                    if (manualDisconnect) break
                    _lastError.value = e.message ?: "Network interruption"
                    if (!latestSettings.autoReconnect) {
                        _connectionStatus.value = ConnectionStatus.ERROR
                        _statusMessage.value = "Connection lost: ${e.message}"
                        break
                    }
                    _connectionStatus.value = ConnectionStatus.RECONNECTING
                    _statusMessage.value = "Connection interrupted, auto-reconnecting..."
                }

                cleanupSockets()
                attempt++
                val backoffMs = (1000L * (1 shl minOf(attempt, 4))).coerceAtMost(10_000L)
                delay(backoffMs)
            }

            if (manualDisconnect) {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
                _statusMessage.value = "Disconnected"
            }
        }
    }

    private suspend fun runSessionLoop(fallbackName: String, fallbackOs: String) {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.soTimeout = 12_000
        socket.connect(InetSocketAddress(currentHost, currentPort), 5_000)
        controlSocket = socket

        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        controlOut = output

        // 1. Ephemeral P-256 ECDH + pairing-code HMAC proof
        val keyPair = ProtocolCrypto.generateEcKeyPair()
        val clientNonce = ProtocolCrypto.randomNonce(16)
        val pubDer = keyPair.public.encoded
        val proof = ProtocolCrypto.computePairingProof(currentPairingCode, clientNonce, pubDer)

        val hello = JSONObject().apply {
            put("type", "hello")
            put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            put("ecPub", Base64.encodeToString(pubDer, Base64.NO_WRAP))
            put("clientNonce", Base64.encodeToString(clientNonce, Base64.NO_WRAP))
            put("proof", Base64.encodeToString(proof, Base64.NO_WRAP))
            put("transport", currentTransport.name.lowercase())
        }
        writeControlFrame(output, null, hello)

        val ackBytes = readControlFrame(input)
        val ack = ProtocolCrypto.decodeControlJson(null, ackBytes)
        if (ack.optString("type") == "error") {
            throw SecurityException(ack.optString("message", "Invalid pairing code"))
        }
        if (ack.optString("type") != "hello_ack") {
            throw IllegalStateException("Unexpected handshake response")
        }

        val serverPub = ack.getString("ecPub")
        val serverNonce = Base64.decode(ack.getString("serverNonce"), Base64.NO_WRAP)
        val sharedSecret = ProtocolCrypto.deriveSharedSecret(keyPair.private, serverPub)
        val derivedKey = ProtocolCrypto.deriveSessionKey(sharedSecret, clientNonce, serverNonce)
        sessionKey = derivedKey

        val desktopName = ack.optString("desktopName", fallbackName)
        val desktopOs = ack.optString("os", fallbackOs)
        val audioPort = ack.optInt("audioPort", ProtocolConstants.AUDIO_PORT)

        _connectedDesktop.value = DiscoveredDesktop(
            id = "$currentHost:$currentPort",
            name = desktopName,
            host = currentHost,
            controlPort = currentPort,
            audioPort = audioPort,
            osPlatform = desktopOs,
            transport = currentTransport,
            signalQualityPercent = if (currentTransport == ConnectionTransport.USB) 100 else discoveryManager.currentWifiSignalPercent(),
            requiresPairing = false
        )

        val initialLaptopVol = ack.optDouble("laptopVolume", 0.85).toFloat().coerceIn(0f, 1f)
        val initialLaptopMute = ack.optBoolean("laptopMuted", false)
        _volumeState.value = _volumeState.value.copy(
            laptopVolume = initialLaptopVol,
            laptopMuted = initialLaptopMute
        )

        _connectionStatus.value = ConnectionStatus.CONNECTED
        _statusMessage.value = "Encrypted session active with $desktopName"
        _lastError.value = null

        val useTcpAudio = currentTransport == ConnectionTransport.USB || latestSettings.useTcpAudioFallback

        // Open UDP socket if Wi-Fi UDP mode
        val localUdpPort = if (!useTcpAudio) {
            val ds = DatagramSocket(0).apply { soTimeout = 1000 }
            udpSocket = ds
            ds.localPort
        } else 0

        // Tell desktop to start streaming
        startPlaybackPipeline(useTcpAudio, audioPort)
        sendEncryptedControl(
            JSONObject().apply {
                put("type", "start_stream")
                put("mode", if (useTcpAudio) "tcp" else "udp")
                put("udpPort", localUdpPort)
                put("encryptAudio", latestSettings.encryptAudioStream)
                put("source", _activeSource.value.wireValue)
            }
        )

        // Start Clock Sync & Telemetry loop
        val syncJob = scope.launch {
            while (isActive && _connectionStatus.value == ConnectionStatus.CONNECTED) {
                val t1Us = System.nanoTime() / 1000L
                sendEncryptedControl(
                    JSONObject().apply {
                        put("type", "sync_ping")
                        put("t1Us", t1Us)
                    }
                )
                updateMetricsSnapshot()
                delay(1500L)
            }
        }

        try {
            // Read control messages until socket closes
            while (!manualDisconnect && !socket.isClosed) {
                val frameBytes = readControlFrame(input)
                val msg = ProtocolCrypto.decodeControlJson(derivedKey, frameBytes)
                when (msg.optString("type")) {
                    "sync_pong" -> {
                        val t4Us = System.nanoTime() / 1000L
                        val t1Us = msg.optLong("t1Us")
                        val t2Us = msg.optLong("t2Us")
                        val t3Us = msg.optLong("t3Us")
                        clockSync.recordSample(t1Us, t2Us, t3Us, t4Us)
                        updateMetricsSnapshot()
                    }
                    "laptop_volume_state" -> {
                        _volumeState.value = _volumeState.value.copy(
                            laptopVolume = msg.optDouble("volume", _volumeState.value.laptopVolume.toDouble()).toFloat(),
                            laptopMuted = msg.optBoolean("muted", _volumeState.value.laptopMuted)
                        )
                    }
                    "source_changed" -> {
                        val wire = msg.optString("source")
                        AudioSourceType.entries.firstOrNull { it.wireValue == wire }?.let {
                            _activeSource.value = it
                        }
                    }
                }
            }
        } finally {
            syncJob.cancel()
        }
    }

    private fun startPlaybackPipeline(useTcpAudio: Boolean, desktopAudioPort: Int) {
        stopPlaybackPipeline()
        jitterBuffer.reset()
        clockSync.reset()

        player.start(lowLatencyMode = !latestSettings.batteryOptimizedBuffer)
        player.setVolume(_volumeState.value.androidVolume, _volumeState.value.androidMuted)
        _isStreaming.value = true
        startForegroundService()

        // Receiver loop
        val receiverJob = scope.launch(Dispatchers.IO) {
            if (useTcpAudio) {
                receiveTcpAudio(desktopAudioPort)
            } else {
                receiveUdpAudio()
            }
        }

        // Playback consumer loop (10ms cadence synchronized via AudioTrack blocking write)
        playbackJob = scope.launch(Dispatchers.IO) {
            try {
                // Wait briefly for initial jitter buffer fill
                var waitChecks = 0
                while (isActive && _isStreaming.value && !jitterBuffer.isReadyToStart() && waitChecks < 30) {
                    delay(10L)
                    waitChecks++
                }

                var frameCounter = 0
                while (isActive && _isStreaming.value) {
                    val pcm = jitterBuffer.popFrame(latestSettings.driftCorrectionEnabled)
                    if (pcm != null) {
                        player.writeFrame(pcm)
                        if (frameCounter++ % 3 == 0) {
                            _waveform.value = player.analyzeWaveform(
                                pcmBytes = pcm,
                                micActive = _androidMicEnabled.value,
                                micRms = micStreamer.latestMicRms
                            )
                        }
                    } else {
                        delay(4L)
                    }
                }
            } finally {
                receiverJob.cancel()
            }
        }
    }

    private suspend fun receiveUdpAudio() {
        val sock = udpSocket ?: return
        val buf = ByteArray(4096)
        while (_isStreaming.value && !sock.isClosed) {
            try {
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                val decoded = FrameCodec.decodeAudioPacket(pkt.data, pkt.length, sessionKey)
                if (decoded != null && !decoded.isAndroidMic) {
                    jitterBuffer.push(decoded)
                }
            } catch (_: java.net.SocketTimeoutException) {
            } catch (_: Exception) {
                if (!_isStreaming.value) break
            }
        }
    }

    private suspend fun receiveTcpAudio(desktopAudioPort: Int) {
        try {
            val sock = Socket()
            sock.tcpNoDelay = true
            sock.soTimeout = 4000
            sock.connect(InetSocketAddress(currentHost, desktopAudioPort), 4000)
            tcpAudioSocket = sock
            val input = DataInputStream(sock.getInputStream())
            while (_isStreaming.value && !sock.isClosed) {
                val len = input.readInt()
                if (len <= 0 || len > 16384) break
                val data = ByteArray(len)
                input.readFully(data)
                val decoded = FrameCodec.decodeAudioPacket(data, data.size, sessionKey)
                if (decoded != null && !decoded.isAndroidMic) {
                    jitterBuffer.push(decoded)
                }
            }
        } catch (_: Exception) {
        }
    }

    fun toggleStreaming() {
        if (_connectionStatus.value != ConnectionStatus.CONNECTED) return
        scope.launch {
            if (_isStreaming.value) {
                sendEncryptedControl(JSONObject().apply { put("type", "stop_stream") })
                stopPlaybackPipeline()
                stopForegroundService()
            } else {
                val useTcpAudio = currentTransport == ConnectionTransport.USB || latestSettings.useTcpAudioFallback
                val localUdpPort = if (!useTcpAudio) {
                    val ds = DatagramSocket(0).apply { soTimeout = 1000 }
                    udpSocket = ds
                    ds.localPort
                } else 0
                startPlaybackPipeline(useTcpAudio, _connectedDesktop.value?.audioPort ?: ProtocolConstants.AUDIO_PORT)
                sendEncryptedControl(
                    JSONObject().apply {
                        put("type", "start_stream")
                        put("mode", if (useTcpAudio) "tcp" else "udp")
                        put("udpPort", localUdpPort)
                        put("encryptAudio", latestSettings.encryptAudioStream)
                        put("source", _activeSource.value.wireValue)
                    }
                )
            }
        }
    }

    fun setAndroidVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _volumeState.value = _volumeState.value.copy(androidVolume = clamped)
        player.setVolume(clamped, _volumeState.value.androidMuted)
    }

    fun toggleAndroidMute() {
        val nextMuted = !_volumeState.value.androidMuted
        _volumeState.value = _volumeState.value.copy(androidMuted = nextMuted)
        player.setVolume(_volumeState.value.androidVolume, nextMuted)
        updateServiceNotification()
    }

    fun setLaptopVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _volumeState.value = _volumeState.value.copy(laptopVolume = clamped)
        scope.launch {
            sendEncryptedControl(
                JSONObject().apply {
                    put("type", "set_laptop_volume")
                    put("volume", clamped.toDouble())
                    put("muted", _volumeState.value.laptopMuted)
                }
            )
        }
    }

    fun toggleLaptopMute() {
        val nextMuted = !_volumeState.value.laptopMuted
        _volumeState.value = _volumeState.value.copy(laptopMuted = nextMuted)
        scope.launch {
            sendEncryptedControl(
                JSONObject().apply {
                    put("type", "set_laptop_volume")
                    put("volume", _volumeState.value.laptopVolume.toDouble())
                    put("muted", nextMuted)
                }
            )
        }
    }

    fun resetVolumes() {
        _volumeState.value = VolumeState(
            laptopVolume = 0.85f,
            androidVolume = 0.85f,
            laptopMuted = false,
            androidMuted = false
        )
        player.setVolume(0.85f, false)
        scope.launch {
            sendEncryptedControl(
                JSONObject().apply {
                    put("type", "set_laptop_volume")
                    put("volume", 0.85)
                    put("muted", false)
                }
            )
        }
        updateServiceNotification()
    }

    fun selectAudioSource(source: AudioSourceType) {
        if (source == AudioSourceType.ANDROID_MIC) {
            toggleAndroidMic(true)
            return
        }
        _activeSource.value = source
        scope.launch {
            sendEncryptedControl(
                JSONObject().apply {
                    put("type", "set_source")
                    put("source", source.wireValue)
                }
            )
        }
    }

    fun toggleAndroidMic(enable: Boolean): Boolean {
        if (!enable) {
            micStreamer.stop()
            _androidMicEnabled.value = false
            return true
        }
        val desktop = _connectedDesktop.value
        val host = desktop?.host ?: currentHost
        val port = desktop?.audioPort ?: ProtocolConstants.AUDIO_PORT
        if (host.isBlank() || _connectionStatus.value != ConnectionStatus.CONNECTED) {
            _lastError.value = "Connect to a desktop companion before enabling Android mic uplink"
            return false
        }
        val started = micStreamer.start(scope, host, port) { sessionKey }
        _androidMicEnabled.value = started
        if (!started) {
            _lastError.value = "Microphone permission is required for Android mic input"
        }
        return started
    }

    fun updateSyncSettings(
        preset: LatencyPreset? = null,
        targetBufferMs: Int? = null,
        calibrationOffsetMs: Int? = null,
        driftCorrectionEnabled: Boolean? = null
    ) {
        scope.launch {
            settingsRepository.update { cur ->
                val newPreset = preset ?: runCatching { LatencyPreset.valueOf(cur.latencyPreset) }.getOrDefault(LatencyPreset.BALANCED)
                val newBuf = targetBufferMs ?: (preset?.bufferMs ?: cur.targetBufferMs)
                cur.copy(
                    latencyPreset = newPreset.name,
                    targetBufferMs = newBuf.coerceIn(15, 220),
                    calibrationOffsetMs = (calibrationOffsetMs ?: cur.calibrationOffsetMs).coerceIn(-150, 150),
                    driftCorrectionEnabled = driftCorrectionEnabled ?: cur.driftCorrectionEnabled
                )
            }
        }
    }

    fun disconnect() {
        manualDisconnect = true
        connectionJob?.cancel()
        connectionJob = null
        scope.launch {
            try {
                sendEncryptedControl(JSONObject().apply { put("type", "stop_stream") })
            } catch (_: Exception) {
            }
            stopPlaybackPipeline()
            cleanupSockets()
            stopForegroundService()
            _connectedDesktop.value = null
            _connectionStatus.value = ConnectionStatus.DISCONNECTED
            _statusMessage.value = "Disconnected"
            _waveform.value = WaveformSnapshot()
        }
    }

    private fun stopPlaybackPipeline() {
        _isStreaming.value = false
        playbackJob?.cancel()
        playbackJob = null
        micStreamer.stop()
        _androidMicEnabled.value = false
        player.stop()
        try {
            udpSocket?.close()
        } catch (_: Exception) {
        }
        udpSocket = null
        try {
            tcpAudioSocket?.close()
        } catch (_: Exception) {
        }
        tcpAudioSocket = null
    }

    private fun cleanupSockets() {
        sessionKey = null
        controlOut = null
        try {
            controlSocket?.close()
        } catch (_: Exception) {
        }
        controlSocket = null
    }

    private fun updateMetricsSnapshot() {
        val effectiveDelay = (jitterBuffer.currentBufferFillMs() +
            (clockSync.roundTripMs / 2.0) +
            latestSettings.calibrationOffsetMs).coerceAtLeast(0.0)
        _syncMetrics.value = SyncMetrics(
            clockOffsetMs = clockSync.offsetUs / 1000.0,
            roundTripMs = clockSync.roundTripMs,
            jitterMs = jitterBuffer.jitterMs(),
            bufferFillMs = jitterBuffer.currentBufferFillMs(),
            packetLossPercent = jitterBuffer.packetLossPercent(),
            driftPpm = clockSync.driftPpm,
            packetsReceived = jitterBuffer.packetsReceived,
            packetsDropped = jitterBuffer.packetsDropped,
            packetsRecovered = jitterBuffer.packetsRecovered,
            effectiveDelayMs = effectiveDelay,
            bitrateKbps = 1536
        )
    }

    @Synchronized
    private fun sendEncryptedControl(json: JSONObject) {
        val out = controlOut ?: return
        try {
            writeControlFrame(out, sessionKey, json)
        } catch (_: Exception) {
        }
    }

    private fun writeControlFrame(output: DataOutputStream, key: SecretKey?, json: JSONObject) {
        val payload = ProtocolCrypto.encodeControlJson(key, json)
        val header = ByteBuffer.allocate(4).putInt(payload.size).array()
        output.write(header)
        output.write(payload)
        output.flush()
    }

    private fun readControlFrame(input: DataInputStream): ByteArray {
        val len = input.readInt()
        if (len <= 0 || len > 1_048_576) {
            throw IllegalStateException("Invalid control frame size: $len")
        }
        val buf = ByteArray(len)
        input.readFully(buf)
        return buf
    }

    private fun startForegroundService() {
        val intent = Intent(context, FamSoundPlaybackService::class.java).apply {
            action = FamSoundPlaybackService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    private fun updateServiceNotification() {
        if (_isStreaming.value) {
            val intent = Intent(context, FamSoundPlaybackService::class.java).apply {
                action = FamSoundPlaybackService.ACTION_REFRESH
            }
            context.startService(intent)
        }
    }

    private fun stopForegroundService() {
        val intent = Intent(context, FamSoundPlaybackService::class.java).apply {
            action = FamSoundPlaybackService.ACTION_STOP
        }
        context.startService(intent)
    }

    companion object {
        @Volatile
        private var INSTANCE: StreamingSessionManager? = null

        fun getInstance(context: Context): StreamingSessionManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: StreamingSessionManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
