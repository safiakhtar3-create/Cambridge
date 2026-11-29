package com.example.viewer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.camera.TransportType
import com.example.network.BluetoothDeviceInfo
import com.example.network.BluetoothDiscoveryHelper
import com.example.network.BluetoothHelper
import com.example.network.BridgePacket
import com.example.network.BridgeProtocol
import com.example.network.DiscoveredHost
import com.example.network.HostStatus
import com.example.network.NetworkUtils
import com.example.network.NsdDiscoveryHelper
import com.example.network.PacketIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class ViewerUiState(
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val isScanning: Boolean = false,
    val pairedBluetoothDevices: List<BluetoothDeviceInfo> = emptyList(),
    val nearbyBluetoothDevices: List<BluetoothDeviceInfo> = emptyList(),
    val isBluetoothScanning: Boolean = false,
    val isBluetoothSupported: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val hasBluetoothPermissions: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val activeTransport: TransportType = TransportType.NONE,
    val connectedHostName: String = "",
    val connectedAddress: String = "",
    val hostStatus: HostStatus = HostStatus(),
    val latestFrame: Bitmap? = null,
    val fps: Int = 0,
    val isCapturing: Boolean = false,
    val shutterFlashTick: Int = 0,
    val capturedPhotos: List<CapturedPhoto> = emptyList(),
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

class RemoteViewerEngine(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsdHelper = NsdDiscoveryHelper(appContext)
    private val btHelper = BluetoothDiscoveryHelper(appContext)

    private val _uiState = MutableStateFlow(
        ViewerUiState(
            isBluetoothSupported = BluetoothHelper.isBluetoothSupported(appContext),
            isBluetoothEnabled = BluetoothHelper.isBluetoothEnabled(appContext),
            hasBluetoothPermissions = BluetoothHelper.hasAllPermissions(appContext)
        )
    )
    val uiState: StateFlow<ViewerUiState> = _uiState.asStateFlow()

    private var closeActiveConnection: (() -> Unit)? = null
    private var connectionJob: Job? = null
    private var fpsJob: Job? = null
    private val outboundCommands = Channel<BridgePacket>(capacity = 32)
    private val isDecodingFrame = AtomicBoolean(false)
    private val frameCounter = AtomicInteger(0)

    init {
        scope.launch {
            nsdHelper.discoveredHosts.collect { hosts ->
                _uiState.update { it.copy(discoveredHosts = hosts) }
            }
        }
        scope.launch {
            nsdHelper.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanning = scanning) }
            }
        }
        scope.launch {
            btHelper.pairedDevices.collect { paired ->
                _uiState.update { it.copy(pairedBluetoothDevices = paired) }
            }
        }
        scope.launch {
            btHelper.nearbyDevices.collect { nearby ->
                _uiState.update { it.copy(nearbyBluetoothDevices = nearby) }
            }
        }
        scope.launch {
            btHelper.isScanning.collect { scanning ->
                _uiState.update { it.copy(isBluetoothScanning = scanning) }
            }
        }
        scope.launch {
            btHelper.isEnabled.collect { enabled ->
                _uiState.update { it.copy(isBluetoothEnabled = enabled) }
            }
        }
    }

    fun startScanning() {
        nsdHelper.startDiscovery()
        refreshBluetoothInfo()
    }

    fun stopScanning() {
        nsdHelper.stopDiscovery()
        btHelper.stopDiscovery()
    }

    fun refreshBluetoothInfo() {
        _uiState.update {
            it.copy(
                isBluetoothSupported = BluetoothHelper.isBluetoothSupported(appContext),
                isBluetoothEnabled = BluetoothHelper.isBluetoothEnabled(appContext),
                hasBluetoothPermissions = BluetoothHelper.hasAllPermissions(appContext)
            )
        }
        btHelper.refreshStateAndPaired()
    }

    fun startBluetoothScan() {
        refreshBluetoothInfo()
        btHelper.startDiscovery()
    }

    fun stopBluetoothScan() {
        btHelper.stopDiscovery()
    }

    fun connectAndOpenCamera(host: String, port: Int, displayName: String? = null) {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please enter the camera phone's IP address.") }
            return
        }
        if (port !in 1..65535) {
            _uiState.update { it.copy(errorMessage = "Port must be between 1 and 65535.") }
            return
        }

        disconnectInternal(keepError = false)
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                activeTransport = TransportType.WIFI,
                connectedHostName = displayName ?: trimmedHost,
                connectedAddress = "$trimmedHost:$port",
                errorMessage = null,
                statusBanner = null
            )
        }

        startFpsMonitor()
        connectionJob = scope.launch {
            var clientSocket: Socket? = null
            try {
                clientSocket = Socket().apply {
                    tcpNoDelay = true
                    connect(InetSocketAddress(trimmedHost, port), 5000)
                }
                closeActiveConnection = {
                    try {
                        clientSocket.close()
                    } catch (_: Exception) {
                    }
                }
                runSessionLoop(
                    inputStream = clientSocket.getInputStream(),
                    outputStream = clientSocket.getOutputStream()
                )
            } catch (e: Exception) {
                Log.w("RemoteViewerEngine", "Wi-Fi connection ended: ${e.message}")
                val wasConnecting = _uiState.value.connectionState == ConnectionState.CONNECTING
                handleSessionError(
                    if (wasConnecting) {
                        "Could not reach $trimmedHost:$port. Make sure both phones are on the same Wi-Fi or Hotspot."
                    } else {
                        "Disconnected from camera phone."
                    }
                )
            } finally {
                try {
                    clientSocket?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectViaBluetooth(deviceAddress: String, deviceName: String) {
        if (!BluetoothHelper.hasConnectPermission(appContext)) {
            _uiState.update { it.copy(errorMessage = "Please allow Bluetooth permissions first.") }
            return
        }
        val adapter = BluetoothHelper.getAdapter(appContext)
        if (adapter == null || !adapter.isEnabled) {
            _uiState.update { it.copy(errorMessage = "Please turn on Bluetooth first.") }
            return
        }

        disconnectInternal(keepError = false)
        btHelper.stopDiscovery()

        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTING,
                activeTransport = TransportType.BLUETOOTH,
                connectedHostName = deviceName,
                connectedAddress = deviceAddress,
                errorMessage = null,
                statusBanner = null
            )
        }

        startFpsMonitor()
        connectionJob = scope.launch {
            var btSocket: BluetoothSocket? = null
            try {
                try {
                    if (adapter.isDiscovering) {
                        adapter.cancelDiscovery()
                    }
                } catch (_: Exception) {
                }

                val device = adapter.getRemoteDevice(deviceAddress)
                btSocket = device.createRfcommSocketToServiceRecord(BluetoothHelper.SERVICE_UUID)
                btSocket.connect()

                closeActiveConnection = {
                    try {
                        btSocket.close()
                    } catch (_: Exception) {
                    }
                }
                runSessionLoop(
                    inputStream = btSocket.inputStream,
                    outputStream = btSocket.outputStream
                )
            } catch (e: Exception) {
                Log.w("RemoteViewerEngine", "Bluetooth connection ended: ${e.message}")
                val wasConnecting = _uiState.value.connectionState == ConnectionState.CONNECTING
                handleSessionError(
                    if (wasConnecting) {
                        "Could not connect to $deviceName over Bluetooth. Make sure CamBridge is open on \"$deviceName\" in Camera Host mode (and pair the phones if needed)."
                    } else {
                        "Bluetooth connection lost."
                    }
                )
            } finally {
                try {
                    btSocket?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun startFpsMonitor() {
        fpsJob?.cancel()
        fpsJob = scope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(1000L)
                val count = frameCounter.getAndSet(0)
                _uiState.update {
                    it.copy(fps = if (it.connectionState == ConnectionState.CONNECTED && it.hostStatus.cameraOpen) count else 0)
                }
            }
        }
    }

    private suspend fun runSessionLoop(inputStream: InputStream, outputStream: OutputStream) {
        val input = DataInputStream(inputStream)
        val output = DataOutputStream(outputStream)

        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                errorMessage = null
            )
        }

        while (outboundCommands.tryReceive().isSuccess) {
        }
        val clientNameBytes = NetworkUtils.getDeviceDisplayName().toByteArray(StandardCharsets.UTF_8)
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_CLIENT_HELLO, clientNameBytes))
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_OPEN_CAMERA))

        val writerJob = scope.launch {
            for (cmd in outboundCommands) {
                PacketIO.writePacket(output, cmd.type, cmd.payload)
            }
        }

        val pingJob = scope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(4000L)
                outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_PING))
            }
        }

        try {
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val packet = PacketIO.readPacket(input)
                handleIncomingPacket(packet)
            }
        } finally {
            pingJob.cancel()
            writerJob.cancel()
        }
    }

    private fun handleSessionError(message: String) {
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                activeTransport = TransportType.NONE,
                hostStatus = HostStatus(),
                latestFrame = null,
                fps = 0,
                isCapturing = false,
                errorMessage = message
            )
        }
    }

    private fun handleIncomingPacket(packet: BridgePacket) {
        when (packet.type) {
            BridgeProtocol.PKT_STATUS -> {
                val status = HostStatus.fromJsonBytes(packet.payload)
                _uiState.update {
                    it.copy(
                        hostStatus = status,
                        connectedHostName = status.deviceName.ifBlank { it.connectedHostName },
                        latestFrame = if (!status.cameraOpen) null else it.latestFrame,
                        errorMessage = status.error
                    )
                }
            }

            BridgeProtocol.PKT_VIDEO_FRAME -> {
                frameCounter.incrementAndGet()
                if (isDecodingFrame.compareAndSet(false, true)) {
                    try {
                        val bitmap = BitmapFactory.decodeByteArray(packet.payload, 0, packet.payload.size)
                        if (bitmap != null) {
                            _uiState.update { it.copy(latestFrame = bitmap) }
                        }
                    } finally {
                        isDecodingFrame.set(false)
                    }
                }
            }

            BridgeProtocol.PKT_CAPTURED_PHOTO -> {
                val saved = PhotoSaver.saveCapturedPhoto(appContext, packet.payload)
                _uiState.update { state ->
                    state.copy(
                        isCapturing = false,
                        shutterFlashTick = state.shutterFlashTick + 1,
                        capturedPhotos = listOf(saved) + state.capturedPhotos,
                        statusBanner = if (saved.gallerySaved) {
                            "Photo saved to Gallery"
                        } else {
                            "Photo saved in CamBridge"
                        }
                    )
                }
            }
        }
    }

    fun openRemoteCamera() {
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_OPEN_CAMERA))
    }

    fun closeRemoteCamera() {
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_CLOSE_CAMERA))
        _uiState.update {
            it.copy(
                hostStatus = it.hostStatus.copy(cameraOpen = false, torchOn = false),
                latestFrame = null,
                fps = 0
            )
        }
    }

    fun captureRemotePhoto() {
        if (_uiState.value.isCapturing) return
        _uiState.update { it.copy(isCapturing = true, statusBanner = null) }
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_CAPTURE_PHOTO))
    }

    fun switchRemoteCamera() {
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_SWITCH_CAMERA))
    }

    fun toggleRemoteTorch() {
        outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_TOGGLE_TORCH))
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun disconnect() {
        if (_uiState.value.connectionState == ConnectionState.CONNECTED) {
            outboundCommands.trySend(BridgePacket(BridgeProtocol.CMD_CLOSE_CAMERA))
        }
        disconnectInternal(keepError = false)
    }

    private fun disconnectInternal(keepError: Boolean) {
        fpsJob?.cancel()
        connectionJob?.cancel()
        closeActiveConnection?.invoke()
        closeActiveConnection = null
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                activeTransport = TransportType.NONE,
                hostStatus = HostStatus(),
                latestFrame = null,
                fps = 0,
                isCapturing = false,
                errorMessage = if (keepError) it.errorMessage else null
            )
        }
    }

    fun release() {
        disconnect()
        stopScanning()
        scope.cancel()
    }
}
