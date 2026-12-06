package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.model.ConnectionTransport
import com.example.model.DiscoveredDesktop
import com.example.protocol.ProtocolConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Discovers Fam Sound Tracker Desktop companions over:
 * 1. UDP LAN broadcast beacons & active probes (port 49150)
 * 2. Android NSD / mDNS (_famsound._tcp.)
 * 3. USB ADB reverse tunnel (127.0.0.1:49151) or USB tethering interface
 */
class LanDiscoveryManager(private val context: Context) {

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDesktop>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDesktop>> = _discoveredDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val seenMap = LinkedHashMap<String, Pair<DiscoveredDesktop, Long>>()
    private var scanJob: Job? = null
    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun startDiscovery(scope: CoroutineScope) {
        if (_isScanning.value) return
        _isScanning.value = true

        acquireMulticastLock()
        startNsdDiscovery()

        scanJob = scope.launch(Dispatchers.IO) {
            val udpListenerJob = launch { listenUdpBeacons() }
            val probeJob = launch {
                while (isActive) {
                    sendUdpProbe()
                    probeUsbTunnel()
                    pruneStaleDevices()
                    delay(1800L)
                }
            }
            try {
                udpListenerJob.join()
                probeJob.join()
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun stopDiscovery() {
        _isScanning.value = false
        scanJob?.cancel()
        scanJob = null
        stopNsdDiscovery()
        releaseMulticastLock()
    }

    suspend fun refreshOnce() {
        sendUdpProbe()
        probeUsbTunnel()
    }

    private fun acquireMulticastLock() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("FamSoundDiscoveryLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    private fun listenUdpBeacons() {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                soTimeout = 1200
                bind(InetSocketAddress(ProtocolConstants.DISCOVERY_PORT))
            }
            val buf = ByteArray(2048)
            while (_isScanning.value) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val json = JSONObject(msg)
                    if (json.optString("proto") == "FST1") {
                        val host = packet.address.hostAddress ?: continue
                        val name = json.optString("name", host)
                        val os = json.optString("os", "Desktop")
                        val controlPort = json.optInt("controlPort", ProtocolConstants.CONTROL_PORT)
                        val audioPort = json.optInt("audioPort", ProtocolConstants.AUDIO_PORT)
                        val requiresPairing = json.optBoolean("requiresCode", true)
                        val transport = if (isUsbInterfaceHost(host)) {
                            ConnectionTransport.USB
                        } else {
                            ConnectionTransport.WIFI
                        }
                        upsertDevice(
                            DiscoveredDesktop(
                                id = "$host:$controlPort",
                                name = name,
                                host = host,
                                controlPort = controlPort,
                                audioPort = audioPort,
                                osPlatform = os,
                                transport = transport,
                                signalQualityPercent = currentWifiSignalPercent(),
                                requiresPairing = requiresPairing
                            )
                        )
                    }
                } catch (_: java.net.SocketTimeoutException) {
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            socket?.close()
        }
    }

    private fun sendUdpProbe() {
        try {
            val probeBytes = """{"proto":"FST1","type":"discover"}""".toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.send(
                    DatagramPacket(
                        probeBytes,
                        probeBytes.size,
                        InetAddress.getByName("255.255.255.255"),
                        ProtocolConstants.DISCOVERY_PORT
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun probeUsbTunnel() {
        try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", ProtocolConstants.CONTROL_PORT), 220)
                upsertDevice(
                    DiscoveredDesktop(
                        id = "127.0.0.1:${ProtocolConstants.CONTROL_PORT}",
                        name = "USB Connected Laptop",
                        host = "127.0.0.1",
                        controlPort = ProtocolConstants.CONTROL_PORT,
                        audioPort = ProtocolConstants.AUDIO_PORT,
                        osPlatform = "USB Tunnel",
                        transport = ConnectionTransport.USB,
                        signalQualityPercent = 100,
                        estimatedRttMs = 1.0,
                        requiresPairing = true
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun startNsdDiscovery() {
        try {
            val mgr = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
            nsdManager = mgr
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceType.contains("famsound")) {
                        @Suppress("DEPRECATION")
                        mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val host = info.host?.hostAddress ?: return
                                upsertDevice(
                                    DiscoveredDesktop(
                                        id = "$host:${info.port}",
                                        name = info.serviceName,
                                        host = host,
                                        controlPort = info.port,
                                        audioPort = ProtocolConstants.AUDIO_PORT,
                                        osPlatform = "mDNS Desktop",
                                        transport = ConnectionTransport.WIFI,
                                        signalQualityPercent = currentWifiSignalPercent(),
                                        requiresPairing = true
                                    )
                                )
                            }
                        })
                    }
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            discoveryListener = listener
            mgr.discoverServices(ProtocolConstants.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
        }
    }

    private fun stopNsdDiscovery() {
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {
        }
        discoveryListener = null
    }

    private fun isUsbInterfaceHost(host: String): Boolean {
        if (host == "127.0.0.1") return true
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return false
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.name.startsWith("rndis") || iface.name.startsWith("usb")) {
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address) {
                            val prefix = addr.hostAddress?.substringBeforeLast('.') ?: continue
                            if (host.startsWith(prefix)) return true
                        }
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun currentWifiSignalPercent(): Int {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val rssi = wifi?.connectionInfo?.rssi ?: -60
                ((rssi + 100) * 2).coerceIn(25, 100)
            } else if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) {
                100
            } else {
                75
            }
        } catch (_: Exception) {
            80
        }
    }

    @Synchronized
    private fun upsertDevice(device: DiscoveredDesktop) {
        seenMap[device.id] = device to System.currentTimeMillis()
        _discoveredDevices.value = seenMap.values.map { it.first }
    }

    @Synchronized
    private fun pruneStaleDevices() {
        val now = System.currentTimeMillis()
        val iter = seenMap.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now - entry.value.second > 8_000L) {
                iter.remove()
            }
        }
        _discoveredDevices.value = seenMap.values.map { it.first }
    }
}
