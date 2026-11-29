package com.example.camera

import android.annotation.SuppressLint
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.network.BluetoothHelper
import com.example.network.BridgePacket
import com.example.network.BridgeProtocol
import com.example.network.HostStatus
import com.example.network.NetworkUtils
import com.example.network.NsdAdvertiserHelper
import com.example.network.PacketIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

enum class TransportType {
    NONE,
    WIFI,
    BLUETOOTH
}

private class ActiveClientSession(
    val initialLabel: String,
    val transport: TransportType,
    val inputStream: InputStream,
    val outputStream: OutputStream,
    val closeAction: () -> Unit
)

data class HostUiState(
    val isRunning: Boolean = false,
    val deviceName: String = NetworkUtils.getDeviceDisplayName(),
    val localIps: List<String> = emptyList(),
    val port: Int = BridgeProtocol.DEFAULT_PORT,
    val isBluetoothSupported: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val hasBluetoothPermission: Boolean = false,
    val isBluetoothServerReady: Boolean = false,
    val bluetoothDeviceName: String = "",
    val activeTransport: TransportType = TransportType.NONE,
    val isClientConnected: Boolean = false,
    val connectedClientName: String? = null,
    val isCameraOpen: Boolean = false,
    val isLocalPreviewOnly: Boolean = false,
    val isFrontCamera: Boolean = false,
    val torchOn: Boolean = false,
    val hasFlash: Boolean = false,
    val streamingFps: Int = 0,
    val photosCapturedCount: Int = 0,
    val errorMessage: String? = null
)

class CameraHostEngine(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val advertiser = NsdAdvertiserHelper(appContext)
    private val analyzerExecutor = Executors.newSingleThreadExecutor()

    private val _uiState = MutableStateFlow(HostUiState())
    val uiState: StateFlow<HostUiState> = _uiState.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var btServerJob: Job? = null

    private var activeSession: ActiveClientSession? = null
    private var activeClientJob: Job? = null

    private val controlChannel = Channel<BridgePacket>(capacity = 32)
    private val frameChannel = Channel<ByteArray>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private val lastFrameSentMs = AtomicLong(0L)
    private val fpsCounter = AtomicInteger(0)
    private var fpsJob: Job? = null

    fun startHosting() {
        refreshNetworkInfo()
        if (_uiState.value.isRunning) {
            startBluetoothServerIfReady()
            return
        }
        val deviceName = NetworkUtils.getDeviceDisplayName()
        _uiState.update {
            it.copy(
                isRunning = true,
                deviceName = deviceName,
                errorMessage = null
            )
        }

        fpsJob?.cancel()
        fpsJob = scope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(1000L)
                val count = fpsCounter.getAndSet(0)
                _uiState.update { it.copy(streamingFps = if (it.isCameraOpen && it.isClientConnected) count else 0) }
            }
        }

        // 1. Start Wi-Fi TCP server
        serverJob?.cancel()
        serverJob = scope.launch {
            try {
                val server = ServerSocket().apply {
                    reuseAddress = true
                    try {
                        bind(InetSocketAddress(BridgeProtocol.DEFAULT_PORT))
                    } catch (_: Exception) {
                        bind(InetSocketAddress(0))
                    }
                }
                serverSocket = server
                val boundPort = server.localPort
                val refreshedIps = NetworkUtils.getLocalIpv4Addresses()
                _uiState.update { it.copy(port = boundPort, localIps = refreshedIps) }
                advertiser.startAdvertising(boundPort, deviceName)

                while (isActive && !server.isClosed) {
                    val client = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    try {
                        client.tcpNoDelay = true
                        client.soTimeout = 0
                    } catch (_: Exception) {
                    }
                    val remoteIp = client.inetAddress?.hostAddress ?: "Wi-Fi Phone"
                    handleNewSession(
                        ActiveClientSession(
                            initialLabel = remoteIp,
                            transport = TransportType.WIFI,
                            inputStream = client.getInputStream(),
                            outputStream = client.getOutputStream(),
                            closeAction = {
                                try {
                                    client.close()
                                } catch (_: Exception) {
                                }
                            }
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e("CameraHostEngine", "Wi-Fi Server error", e)
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = "Could not start Wi-Fi server: ${e.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        }

        // 2. Start Bluetooth RFCOMM server if enabled & permitted
        startBluetoothServerIfReady()
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothServerIfReady() {
        refreshBluetoothState()
        val adapter = BluetoothHelper.getAdapter(appContext) ?: return
        if (!adapter.isEnabled || !BluetoothHelper.hasConnectPermission(appContext)) {
            stopBluetoothServer()
            return
        }
        if (btServerJob?.isActive == true) return

        btServerJob = scope.launch {
            try {
                val btServer = adapter.listenUsingRfcommWithServiceRecord(
                    BluetoothHelper.SERVICE_NAME,
                    BluetoothHelper.SERVICE_UUID
                )
                btServerSocket = btServer
                _uiState.update { it.copy(isBluetoothServerReady = true) }

                while (isActive) {
                    val btSocket = try {
                        btServer.accept()
                    } catch (_: Exception) {
                        break
                    }
                    val btName = try {
                        btSocket.remoteDevice?.name?.takeIf { it.isNotBlank() }
                            ?: btSocket.remoteDevice?.address
                            ?: "Bluetooth Phone"
                    } catch (_: Exception) {
                        "Bluetooth Phone"
                    }
                    handleNewSession(
                        ActiveClientSession(
                            initialLabel = btName,
                            transport = TransportType.BLUETOOTH,
                            inputStream = btSocket.inputStream,
                            outputStream = btSocket.outputStream,
                            closeAction = {
                                try {
                                    btSocket.close()
                                } catch (_: Exception) {
                                }
                            }
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w("CameraHostEngine", "Bluetooth server stopped/unavailable: ${e.message}")
            } finally {
                _uiState.update { it.copy(isBluetoothServerReady = false) }
                try {
                    btServerSocket?.close()
                } catch (_: Exception) {
                }
                btServerSocket = null
            }
        }
    }

    private fun stopBluetoothServer() {
        btServerJob?.cancel()
        btServerJob = null
        try {
            btServerSocket?.close()
        } catch (_: Exception) {
        }
        btServerSocket = null
        _uiState.update { it.copy(isBluetoothServerReady = false) }
    }

    fun refreshNetworkInfo() {
        val ips = NetworkUtils.getLocalIpv4Addresses()
        _uiState.update { it.copy(localIps = ips) }
        refreshBluetoothState()
        if (_uiState.value.isRunning) {
            startBluetoothServerIfReady()
        }
    }

    private fun refreshBluetoothState() {
        val supported = BluetoothHelper.isBluetoothSupported(appContext)
        val enabled = BluetoothHelper.isBluetoothEnabled(appContext)
        val hasPerm = BluetoothHelper.hasConnectPermission(appContext)
        val btName = BluetoothHelper.getAdapterDisplayName(appContext)
        _uiState.update {
            it.copy(
                isBluetoothSupported = supported,
                isBluetoothEnabled = enabled,
                hasBluetoothPermission = hasPerm,
                bluetoothDeviceName = btName
            )
        }
    }

    private fun handleNewSession(session: ActiveClientSession) {
        activeClientJob?.cancel()
        activeSession?.closeAction?.invoke()
        activeSession = session

        while (frameChannel.tryReceive().isSuccess) {
        }
        while (controlChannel.tryReceive().isSuccess) {
        }

        activeClientJob = scope.launch {
            try {
                val input = DataInputStream(session.inputStream)
                val output = DataOutputStream(session.outputStream)

                _uiState.update {
                    it.copy(
                        isClientConnected = true,
                        connectedClientName = session.initialLabel,
                        activeTransport = session.transport,
                        errorMessage = null
                    )
                }
                sendCurrentStatus()

                val writerJob = launch {
                    while (isActive) {
                        val packet = select<BridgePacket> {
                            controlChannel.onReceive { it }
                            frameChannel.onReceive { bytes ->
                                BridgePacket(BridgeProtocol.PKT_VIDEO_FRAME, bytes)
                            }
                        }
                        PacketIO.writePacket(output, packet.type, packet.payload)
                    }
                }

                try {
                    while (isActive) {
                        val packet = PacketIO.readPacket(input)
                        handleIncomingCommand(packet)
                    }
                } finally {
                    writerJob.cancel()
                }
            } catch (e: Exception) {
                Log.d("CameraHostEngine", "Client disconnected: ${e.message}")
            } finally {
                if (activeSession === session) {
                    activeSession = null
                    _uiState.update { state ->
                        state.copy(
                            isClientConnected = false,
                            connectedClientName = null,
                            activeTransport = TransportType.NONE,
                            isCameraOpen = state.isLocalPreviewOnly,
                            torchOn = if (state.isLocalPreviewOnly) state.torchOn else false,
                            streamingFps = 0
                        )
                    }
                }
                session.closeAction()
            }
        }
    }

    private fun handleIncomingCommand(packet: BridgePacket) {
        when (packet.type) {
            BridgeProtocol.CMD_CLIENT_HELLO -> {
                val name = String(packet.payload, StandardCharsets.UTF_8).trim()
                if (name.isNotEmpty()) {
                    _uiState.update { it.copy(connectedClientName = name) }
                }
                sendCurrentStatus()
            }

            BridgeProtocol.CMD_OPEN_CAMERA -> {
                _uiState.update {
                    it.copy(
                        isCameraOpen = true,
                        isLocalPreviewOnly = false,
                        errorMessage = null
                    )
                }
                sendCurrentStatus()
            }

            BridgeProtocol.CMD_CLOSE_CAMERA -> {
                setTorchInternal(false)
                _uiState.update {
                    it.copy(
                        isCameraOpen = false,
                        isLocalPreviewOnly = false,
                        torchOn = false,
                        streamingFps = 0
                    )
                }
                sendCurrentStatus()
            }

            BridgeProtocol.CMD_SWITCH_CAMERA -> {
                setTorchInternal(false)
                _uiState.update {
                    it.copy(
                        isFrontCamera = !it.isFrontCamera,
                        torchOn = false
                    )
                }
                sendCurrentStatus()
            }

            BridgeProtocol.CMD_TOGGLE_TORCH -> {
                val nextTorch = !_uiState.value.torchOn
                setTorchInternal(nextTorch)
                sendCurrentStatus()
            }

            BridgeProtocol.CMD_CAPTURE_PHOTO -> {
                capturePhotoAndSend()
            }

            BridgeProtocol.CMD_PING -> {
                controlChannel.trySend(BridgePacket(BridgeProtocol.PKT_PONG))
            }
        }
    }

    private fun setTorchInternal(enable: Boolean) {
        val cam = boundCamera
        val hasFlash = cam?.cameraInfo?.hasFlashUnit() == true
        val actual = if (hasFlash) enable else false
        try {
            if (hasFlash && cam != null) {
                cam.cameraControl.enableTorch(actual)
            }
        } catch (_: Exception) {
        }
        _uiState.update { it.copy(torchOn = actual, hasFlash = hasFlash) }
    }

    private fun sendCurrentStatus() {
        val state = _uiState.value
        val status = HostStatus(
            cameraOpen = state.isCameraOpen,
            isFrontCamera = state.isFrontCamera,
            torchOn = state.torchOn,
            hasFlash = state.hasFlash,
            deviceName = state.deviceName,
            error = state.errorMessage
        )
        controlChannel.trySend(BridgePacket(BridgeProtocol.PKT_STATUS, status.toJsonBytes()))
    }

    fun toggleLocalPreview() {
        val currentlyOpen = _uiState.value.isCameraOpen
        if (currentlyOpen) {
            closeCameraLocally()
        } else {
            _uiState.update {
                it.copy(
                    isCameraOpen = true,
                    isLocalPreviewOnly = !it.isClientConnected,
                    errorMessage = null
                )
            }
            sendCurrentStatus()
        }
    }

    fun closeCameraLocally() {
        setTorchInternal(false)
        _uiState.update {
            it.copy(
                isCameraOpen = false,
                isLocalPreviewOnly = false,
                torchOn = false,
                streamingFps = 0
            )
        }
        sendCurrentStatus()
    }

    fun switchCameraLocally() {
        setTorchInternal(false)
        _uiState.update {
            it.copy(
                isFrontCamera = !it.isFrontCamera,
                torchOn = false
            )
        }
        sendCurrentStatus()
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val state = _uiState.value
        if (!state.isCameraOpen) {
            unbindCamera()
            return
        }
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                bindUseCases(provider, lifecycleOwner, previewView)
            } catch (e: Exception) {
                Log.e("CameraHostEngine", "Failed to get ProcessCameraProvider", e)
                _uiState.update {
                    it.copy(errorMessage = "Camera unavailable: ${e.localizedMessage ?: "Error"}")
                }
                sendCurrentStatus()
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun bindUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        val state = _uiState.value
        if (!state.isCameraOpen) {
            provider.unbindAll()
            return
        }

        val desiredSelector = if (state.isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val selector = when {
            provider.hasCamera(desiredSelector) -> desiredSelector
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
            else -> {
                _uiState.update {
                    it.copy(
                        isCameraOpen = false,
                        errorMessage = "No camera hardware detected on this phone."
                    )
                }
                sendCurrentStatus()
                return
            }
        }

        val preview = Preview.Builder()
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysisResolution = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(720, 960),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                )
            )
            .build()

        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(analysisResolution)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
            processFrame(imageProxy)
        }

        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        imageCapture = capture

        try {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                preview,
                imageAnalysis,
                capture
            )
            boundCamera = camera
            val hasFlash = camera.cameraInfo.hasFlashUnit()
            val torchActive = hasFlash && _uiState.value.torchOn
            if (hasFlash) {
                camera.cameraControl.enableTorch(torchActive)
            }
            _uiState.update { it.copy(hasFlash = hasFlash, torchOn = torchActive, errorMessage = null) }
            sendCurrentStatus()
        } catch (e: Exception) {
            Log.e("CameraHostEngine", "CameraX bindToLifecycle failed", e)
            _uiState.update {
                it.copy(errorMessage = "Could not open camera: ${e.localizedMessage ?: "Error"}")
            }
            sendCurrentStatus()
        }
    }

    private fun processFrame(imageProxy: ImageProxy) {
        try {
            val state = _uiState.value
            if (!state.isClientConnected || !state.isCameraOpen) {
                return
            }
            val isBluetooth = state.activeTransport == TransportType.BLUETOOTH
            val minIntervalMs = if (isBluetooth) 90L else 50L
            val maxEdgePx = if (isBluetooth) 480 else 720
            val jpegQuality = if (isBluetooth) 48 else 66

            val now = System.currentTimeMillis()
            val prev = lastFrameSentMs.get()
            if (now - prev < minIntervalMs) {
                return
            }
            lastFrameSentMs.set(now)

            val rawBitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            val isFront = state.isFrontCamera

            val maxDim = max(rawBitmap.width, rawBitmap.height)
            val scale = if (maxDim > maxEdgePx) maxEdgePx.toFloat() / maxDim.toFloat() else 1f

            val processedBitmap = if (rotation != 0 || scale < 1f || isFront) {
                val matrix = Matrix()
                if (rotation != 0) {
                    matrix.postRotate(rotation.toFloat())
                }
                if (isFront) {
                    matrix.postScale(-1f, 1f)
                }
                if (scale < 1f) {
                    matrix.postScale(scale, scale)
                }
                Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            } else {
                rawBitmap
            }

            val baos = ByteArrayOutputStream(24 * 1024)
            processedBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
            if (processedBitmap !== rawBitmap) {
                processedBitmap.recycle()
            }
            rawBitmap.recycle()

            val bytes = baos.toByteArray()
            if (frameChannel.trySend(bytes).isSuccess) {
                fpsCounter.incrementAndGet()
            }
        } catch (e: Exception) {
            Log.w("CameraHostEngine", "Frame encode error", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun capturePhotoAndSend() {
        val capture = imageCapture ?: return
        capture.takePicture(
            analyzerExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        controlChannel.trySend(
                            BridgePacket(BridgeProtocol.PKT_CAPTURED_PHOTO, bytes)
                        )
                        _uiState.update { it.copy(photosCapturedCount = it.photosCapturedCount + 1) }
                    } catch (e: Exception) {
                        Log.e("CameraHostEngine", "Error reading captured photo", e)
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("CameraHostEngine", "Capture failed", exception)
                }
            }
        )
    }

    fun unbindCamera() {
        try {
            boundCamera?.cameraControl?.enableTorch(false)
        } catch (_: Exception) {
        }
        boundCamera = null
        imageCapture = null
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
    }

    fun stopHosting() {
        unbindCamera()
        advertiser.stopAdvertising()
        stopBluetoothServer()
        fpsJob?.cancel()
        activeClientJob?.cancel()
        serverJob?.cancel()
        activeSession?.closeAction?.invoke()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        activeSession = null
        serverSocket = null
        _uiState.update {
            HostUiState(deviceName = NetworkUtils.getDeviceDisplayName())
        }
    }

    fun release() {
        stopHosting()
        analyzerExecutor.shutdown()
        scope.cancel()
    }
}
