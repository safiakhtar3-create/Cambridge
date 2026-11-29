package com.example.network

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class BluetoothDeviceInfo(
    val name: String,
    val address: String,
    val isPaired: Boolean
)

object BluetoothHelper {
    val SERVICE_UUID: UUID = UUID.fromString("8a9e3b20-5f4c-4c3e-9a1d-7b6e2f8d1c40")
    const val SERVICE_NAME = "CamBridge"

    fun getAdapter(context: Context): BluetoothAdapter? {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    fun isBluetoothSupported(context: Context): Boolean = getAdapter(context) != null

    fun isBluetoothEnabled(context: Context): Boolean = getAdapter(context)?.isEnabled == true

    fun hasConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasAllPermissions(context: Context): Boolean {
        return hasConnectPermission(context) && hasScanPermission(context)
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    @SuppressLint("MissingPermission")
    fun getAdapterDisplayName(context: Context): String {
        val adapter = getAdapter(context) ?: return NetworkUtils.getDeviceDisplayName()
        if (!hasConnectPermission(context)) return NetworkUtils.getDeviceDisplayName()
        return try {
            adapter.name?.takeIf { it.isNotBlank() } ?: NetworkUtils.getDeviceDisplayName()
        } catch (_: Exception) {
            NetworkUtils.getDeviceDisplayName()
        }
    }

    @SuppressLint("MissingPermission")
    fun getBondedDevices(context: Context): List<BluetoothDeviceInfo> {
        val adapter = getAdapter(context) ?: return emptyList()
        if (!adapter.isEnabled || !hasConnectPermission(context)) return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().map { device ->
                BluetoothDeviceInfo(
                    name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
                    address = device.address,
                    isPaired = true
                )
            }.sortedBy { it.name.lowercase() }
        } catch (e: Exception) {
            Log.w("BluetoothHelper", "Failed reading bonded devices", e)
            emptyList()
        }
    }
}

class BluetoothDiscoveryHelper(context: Context) {
    private val appContext = context.applicationContext
    private var receiverRegistered = false

    private val _pairedDevices = MutableStateFlow<List<BluetoothDeviceInfo>>(emptyList())
    val pairedDevices: StateFlow<List<BluetoothDeviceInfo>> = _pairedDevices.asStateFlow()

    private val _nearbyDevices = MutableStateFlow<List<BluetoothDeviceInfo>>(emptyList())
    val nearbyDevices: StateFlow<List<BluetoothDeviceInfo>> = _nearbyDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isEnabled = MutableStateFlow(BluetoothHelper.isBluetoothEnabled(appContext))
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    _isEnabled.value = (state == BluetoothAdapter.STATE_ON)
                    refreshPairedDevices()
                }

                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _isScanning.value = true
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                }

                BluetoothDevice.ACTION_FOUND -> {
                    if (!BluetoothHelper.hasConnectPermission(appContext)) return
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java
                    ) ?: return
                    val address = device.address ?: return
                    val name = try {
                        device.name?.takeIf { it.isNotBlank() }
                    } catch (_: Exception) {
                        null
                    } ?: return
                    val isPaired = try {
                        device.bondState == BluetoothDevice.BOND_BONDED
                    } catch (_: Exception) {
                        false
                    }
                    if (!isPaired) {
                        val info = BluetoothDeviceInfo(
                            name = name,
                            address = address,
                            isPaired = false
                        )
                        _nearbyDevices.update { current ->
                            (current.filterNot { it.address == address } + info)
                        }
                    }
                }
            }
        }
    }

    fun refreshStateAndPaired() {
        _isEnabled.value = BluetoothHelper.isBluetoothEnabled(appContext)
        refreshPairedDevices()
    }

    fun refreshPairedDevices() {
        _pairedDevices.value = BluetoothHelper.getBondedDevices(appContext)
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        refreshStateAndPaired()
        val adapter = BluetoothHelper.getAdapter(appContext) ?: return
        if (!adapter.isEnabled || !BluetoothHelper.hasScanPermission(appContext)) return

        registerReceiverIfNeeded()
        _nearbyDevices.value = emptyList()
        try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            val started = adapter.startDiscovery()
            _isScanning.value = started
        } catch (e: Exception) {
            Log.w("BluetoothDiscovery", "startDiscovery failed", e)
            _isScanning.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val adapter = BluetoothHelper.getAdapter(appContext)
        if (adapter != null && BluetoothHelper.hasScanPermission(appContext)) {
            try {
                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
            } catch (_: Exception) {
            }
        }
        _isScanning.value = false
        unregisterReceiverIfNeeded()
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        } catch (e: Exception) {
            Log.w("BluetoothDiscovery", "Failed registering receiver", e)
        }
    }

    private fun unregisterReceiverIfNeeded() {
        if (!receiverRegistered) return
        receiverRegistered = false
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
    }
}
