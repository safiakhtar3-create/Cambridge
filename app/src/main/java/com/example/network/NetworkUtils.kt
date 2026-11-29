package com.example.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

data class DiscoveredHost(
    val serviceName: String,
    val displayName: String,
    val hostAddress: String,
    val port: Int
)

object NetworkUtils {
    fun getDeviceDisplayName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isEmpty() -> "Android Phone"
            manufacturer.isEmpty() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        }
    }

    fun getLocalIpv4Addresses(): List<String> {
        val prioritized = mutableListOf<Pair<Int, String>>()
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 1
                    name.startsWith("eth") -> 2
                    else -> 3
                }
                for (addr in Collections.list(intf.inetAddresses)) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("127.")) {
                            prioritized.add(priority to ip)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("NetworkUtils", "Failed to enumerate network interfaces", e)
        }
        return prioritized.sortedBy { it.first }.map { it.second }.distinct()
    }
}

class NsdAdvertiserHelper(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null

    fun startAdvertising(port: Int, displayName: String) {
        stopAdvertising()
        val manager = nsdManager ?: return
        val sanitizedName = "${BridgeProtocol.NSD_SERVICE_NAME_PREFIX}-${displayName.replace(Regex("[^A-Za-z0-9 _-]"), "")}"
            .take(40)
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = sanitizedName
            serviceType = BridgeProtocol.NSD_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.d("NsdAdvertiser", "Registered NSD service: ${info.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w("NsdAdvertiser", "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                Log.d("NsdAdvertiser", "Unregistered NSD service")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w("NsdAdvertiser", "NSD unregistration failed: $errorCode")
            }
        }
        registrationListener = listener
        try {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w("NsdAdvertiser", "Error registering NSD service", e)
            registrationListener = null
        }
    }

    fun stopAdvertising() {
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            nsdManager?.unregisterService(listener)
        } catch (e: Exception) {
            Log.w("NsdAdvertiser", "Error unregistering NSD service", e)
        }
    }
}

class NsdDiscoveryHelper(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)

    private val _discoveredHosts = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val discoveredHosts: StateFlow<List<DiscoveredHost>> = _discoveredHosts.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun startDiscovery() {
        stopDiscovery()
        _discoveredHosts.value = emptyList()
        val manager = nsdManager ?: return

        try {
            multicastLock = wifiManager?.createMulticastLock("CamBridgeNsdLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w("NsdDiscovery", "Could not acquire multicast lock", e)
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_cambridge")) {
                    resolveQueue.add(service)
                    processNextResolve()
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _discoveredHosts.update { current ->
                    current.filterNot { it.serviceName == service.serviceName }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                Log.w("NsdDiscovery", "Start discovery failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
            }
        }

        discoveryListener = listener
        try {
            manager.discoverServices(
                BridgeProtocol.NSD_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        } catch (e: Exception) {
            Log.w("NsdDiscovery", "discoverServices threw", e)
            _isScanning.value = false
            discoveryListener = null
        }
    }

    @Suppress("DEPRECATION")
    private fun processNextResolve() {
        if (!isResolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            isResolving.set(false)
            return
        }
        val manager = nsdManager
        if (manager == null) {
            isResolving.set(false)
            return
        }
        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    isResolving.set(false)
                    processNextResolve()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    val hostAddress = serviceInfo.host?.hostAddress
                    val port = serviceInfo.port
                    if (!hostAddress.isNullOrBlank() && port > 0) {
                        val displayName = serviceInfo.serviceName
                            .removePrefix("${BridgeProtocol.NSD_SERVICE_NAME_PREFIX}-")
                            .ifBlank { serviceInfo.serviceName }
                        val resolved = DiscoveredHost(
                            serviceName = serviceInfo.serviceName,
                            displayName = displayName,
                            hostAddress = hostAddress,
                            port = port
                        )
                        _discoveredHosts.update { list ->
                            (list.filterNot { it.serviceName == resolved.serviceName } + resolved)
                                .distinctBy { "${it.hostAddress}:${it.port}" }
                        }
                    }
                    isResolving.set(false)
                    processNextResolve()
                }
            })
        } catch (e: Exception) {
            isResolving.set(false)
            processNextResolve()
        }
    }

    fun stopDiscovery() {
        resolveQueue.clear()
        isResolving.set(false)
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            try {
                nsdManager?.stopServiceDiscovery(listener)
            } catch (e: Exception) {
                Log.w("NsdDiscovery", "stopServiceDiscovery error", e)
            }
        }
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
        multicastLock = null
        _isScanning.value = false
    }
}
