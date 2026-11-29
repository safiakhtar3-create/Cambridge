package com.example.ui

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.camera.TransportType
import com.example.network.BluetoothDeviceInfo
import com.example.network.BluetoothHelper
import com.example.network.BridgeProtocol
import com.example.network.DiscoveredHost
import com.example.ui.theme.LensBlue
import com.example.ui.theme.LensBlueContainer
import com.example.ui.theme.LiveCoral
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.StandbyAmber
import com.example.ui.theme.StudioBackground
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewer.ConnectionState
import com.example.viewer.RemoteViewerEngine
import com.example.viewer.ViewerUiState
import kotlinx.coroutines.delay

enum class ViewerConnectTab {
    WIFI,
    BLUETOOTH
}

@Composable
fun ViewerScreen(
    viewerEngine: RemoteViewerEngine,
    uiState: ViewerUiState,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showGallery by remember { mutableStateOf(false) }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewerEngine.refreshBluetoothInfo()
    }

    val btEnableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewerEngine.refreshBluetoothInfo()
    }

    BackHandler {
        when {
            showGallery -> showGallery = false
            uiState.connectionState == ConnectionState.CONNECTED && uiState.hostStatus.cameraOpen -> {
                viewerEngine.closeRemoteCamera()
            }
            uiState.connectionState != ConnectionState.DISCONNECTED -> {
                viewerEngine.disconnect()
            }
            else -> {
                viewerEngine.stopScanning()
                onBackHome()
            }
        }
    }

    DisposableEffect(uiState.connectionState) {
        val window = (context as? Activity)?.window
        if (uiState.connectionState == ConnectionState.CONNECTED) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        if (uiState.statusBanner != null) {
            delay(2500L)
            viewerEngine.clearStatusBanner()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioBackground)
    ) {
        when {
            uiState.connectionState == ConnectionState.CONNECTED && uiState.hostStatus.cameraOpen -> {
                RemoteViewfinderView(
                    uiState = uiState,
                    onPauseCamera = { viewerEngine.closeRemoteCamera() },
                    onDisconnect = { viewerEngine.disconnect() },
                    onCapture = { viewerEngine.captureRemotePhoto() },
                    onSwitchCamera = { viewerEngine.switchRemoteCamera() },
                    onToggleTorch = { viewerEngine.toggleRemoteTorch() },
                    onOpenGallery = { showGallery = true }
                )
            }

            uiState.connectionState == ConnectionState.CONNECTED && !uiState.hostStatus.cameraOpen -> {
                RemoteCameraStandbyView(
                    uiState = uiState,
                    onOpenCamera = { viewerEngine.openRemoteCamera() },
                    onDisconnect = { viewerEngine.disconnect() },
                    onOpenGallery = { showGallery = true }
                )
            }

            else -> {
                DiscoverAndConnectView(
                    uiState = uiState,
                    onRefreshWifi = { viewerEngine.startScanning() },
                    onSelectWifiHost = { host ->
                        viewerEngine.connectAndOpenCamera(
                            host = host.hostAddress,
                            port = host.port,
                            displayName = host.displayName
                        )
                    },
                    onManualWifiConnect = { ip, port ->
                        viewerEngine.connectAndOpenCamera(ip, port, null)
                    },
                    onRequestBtPermissions = {
                        btPermissionLauncher.launch(BluetoothHelper.requiredPermissions())
                    },
                    onEnableBluetooth = {
                        btEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    },
                    onScanBluetooth = { viewerEngine.startBluetoothScan() },
                    onSelectBluetoothDevice = { device ->
                        viewerEngine.connectViaBluetooth(device.address, device.name)
                    },
                    onClearError = { viewerEngine.clearError() },
                    onBackHome = {
                        viewerEngine.stopScanning()
                        onBackHome()
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = showGallery,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            PhotoGalleryOverlay(
                photos = uiState.capturedPhotos,
                onDismiss = { showGallery = false }
            )
        }
    }
}

@Composable
private fun DiscoverAndConnectView(
    uiState: ViewerUiState,
    onRefreshWifi: () -> Unit,
    onSelectWifiHost: (DiscoveredHost) -> Unit,
    onManualWifiConnect: (String, Int) -> Unit,
    onRequestBtPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onScanBluetooth: () -> Unit,
    onSelectBluetoothDevice: (BluetoothDeviceInfo) -> Unit,
    onClearError: () -> Unit,
    onBackHome: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var selectedTab by rememberSaveable { mutableStateOf(ViewerConnectTab.WIFI) }
    var manualIp by rememberSaveable { mutableStateOf("") }
    var manualPort by rememberSaveable { mutableStateOf(BridgeProtocol.DEFAULT_PORT.toString()) }
    val isConnecting = uiState.connectionState == ConnectionState.CONNECTING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackHome,
                modifier = Modifier.testTag("viewer_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Open Remote Camera",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Text(
                    text = "Connect via Wi-Fi or Bluetooth",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            IconButton(
                onClick = {
                    if (selectedTab == ViewerConnectTab.WIFI) onRefreshWifi() else onScanBluetooth()
                },
                modifier = Modifier.testTag("refresh_hosts_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.cd_refresh_devices),
                    tint = LensBlue
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Segmented Wi-Fi | Bluetooth switcher
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConnectionModeTabButton(
                    label = "Wi-Fi / Hotspot",
                    icon = Icons.Rounded.Wifi,
                    selected = selectedTab == ViewerConnectTab.WIFI,
                    accent = SignalCyan,
                    onClick = { selectedTab = ViewerConnectTab.WIFI },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tab_wifi")
                )
                ConnectionModeTabButton(
                    label = "Bluetooth",
                    icon = Icons.Rounded.Bluetooth,
                    selected = selectedTab == ViewerConnectTab.BLUETOOTH,
                    accent = LensBlue,
                    onClick = { selectedTab = ViewerConnectTab.BLUETOOTH },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tab_bluetooth")
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (uiState.errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LiveCoral.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, LiveCoral.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFFFB4BA),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClearError) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss error",
                                tint = Color(0xFFFFB4BA)
                            )
                        }
                    }
                }
            }

            if (isConnecting) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioSurfaceElevated,
                    border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = SignalCyan
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(
                            text = "Connecting to ${uiState.connectedHostName} and opening camera...",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                }
            }

            if (selectedTab == ViewerConnectTab.WIFI) {
                WifiConnectTabContent(
                    uiState = uiState,
                    isConnecting = isConnecting,
                    manualIp = manualIp,
                    manualPort = manualPort,
                    onManualIpChange = { manualIp = it },
                    onManualPortChange = { manualPort = it },
                    onSelectHost = onSelectWifiHost,
                    onManualConnect = {
                        focusManager.clearFocus()
                        val portInt = manualPort.toIntOrNull() ?: BridgeProtocol.DEFAULT_PORT
                        onManualWifiConnect(manualIp, portInt)
                    },
                    onUseHotspotIp = { manualIp = "192.168.43.1" }
                )
            } else {
                BluetoothConnectTabContent(
                    uiState = uiState,
                    isConnecting = isConnecting,
                    onRequestBtPermissions = onRequestBtPermissions,
                    onEnableBluetooth = onEnableBluetooth,
                    onScanBluetooth = onScanBluetooth,
                    onSelectDevice = onSelectBluetoothDevice
                )
            }
        }
    }
}

@Composable
private fun ConnectionModeTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.55f)) else null,
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) accent else TextSecondary
            )
        }
    }
}

@Composable
private fun WifiConnectTabContent(
    uiState: ViewerUiState,
    isConnecting: Boolean,
    manualIp: String,
    manualPort: String,
    onManualIpChange: (String) -> Unit,
    onManualPortChange: (String) -> Unit,
    onSelectHost: (DiscoveredHost) -> Unit,
    onManualConnect: () -> Unit,
    onUseHotspotIp: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "NEARBY WI-FI CAMERA PHONES",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )
        if (uiState.isScanning) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = SignalCyan
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Scanning...",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalCyan
                )
            }
        }
    }

    if (uiState.discoveredHosts.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiFind,
                    contentDescription = null,
                    tint = SignalCyan,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Searching on Wi-Fi...",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Keep the camera phone on \"This Phone Has Camera\" on the same Wi-Fi or Hotspot, or enter its IP below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
    } else {
        uiState.discoveredHosts.forEach { host ->
            Card(
                onClick = { if (!isConnecting) onSelectHost(host) },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
                border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("discovered_host_${host.hostAddress}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = LensBlueContainer,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = SignalCyan,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = host.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "${host.hostAddress}:${host.port}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SignalCyan
                    ) {
                        Text(
                            text = "Open Camera",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF00201A),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioOutline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "OR CONNECT BY IP ADDRESS",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = manualIp,
                    onValueChange = onManualIpChange,
                    label = { Text("IP Address") },
                    placeholder = { Text("192.168.1.24") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { onManualConnect() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalCyan,
                        unfocusedBorderColor = StudioOutline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1.7f)
                        .testTag("manual_ip_input")
                )

                OutlinedTextField(
                    value = manualPort,
                    onValueChange = { onManualPortChange(it.filter { ch -> ch.isDigit() }) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalCyan,
                        unfocusedBorderColor = StudioOutline,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("manual_port_input")
                )
            }

            AssistChip(
                onClick = onUseHotspotIp,
                label = { Text("Hotspot IP: 192.168.43.1") },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = StudioSurfaceElevated,
                    labelColor = TextSecondary
                ),
                border = BorderStroke(1.dp, StudioOutline)
            )

            Button(
                onClick = onManualConnect,
                enabled = !isConnecting && manualIp.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCyan,
                    contentColor = Color(0xFF00201A)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("manual_connect_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Connect & Open Camera", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun BluetoothConnectTabContent(
    uiState: ViewerUiState,
    isConnecting: Boolean,
    onRequestBtPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onScanBluetooth: () -> Unit,
    onSelectDevice: (BluetoothDeviceInfo) -> Unit
) {
    when {
        !uiState.isBluetoothSupported -> {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Bluetooth hardware is not available on this device. Please use Wi-Fi / Hotspot.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(22.dp)
                )
            }
        }

        !uiState.hasBluetoothPermissions -> {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StudioSurfaceElevated,
                border = BorderStroke(1.dp, LensBlue.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = LensBlue,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Allow Bluetooth Access",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Grant Bluetooth permission to find and connect to your camera phone without Wi-Fi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onRequestBtPermissions,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LensBlue,
                            contentColor = Color(0xFF001F2E)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("viewer_allow_bluetooth_button")
                    ) {
                        Text("Allow Bluetooth", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        !uiState.isBluetoothEnabled -> {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StudioSurfaceElevated,
                border = BorderStroke(1.dp, LensBlue.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = LensBlue,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Bluetooth Is Off",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Turn on Bluetooth on both phones to connect wirelessly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onEnableBluetooth,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LensBlue,
                            contentColor = Color(0xFF001F2E)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("viewer_enable_bluetooth_button")
                    ) {
                        Text("Turn On Bluetooth", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PAIRED PHONES",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                OutlinedButton(
                    onClick = onScanBluetooth,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, LensBlue.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("scan_bluetooth_button")
                ) {
                    if (uiState.isBluetoothScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = LensBlue
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scanning...", color = LensBlue)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.BluetoothSearching,
                            contentDescription = null,
                            tint = LensBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Nearby", color = LensBlue)
                    }
                }
            }

            if (uiState.pairedBluetoothDevices.isEmpty() && uiState.nearbyBluetoothDevices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.BluetoothSearching,
                            contentDescription = null,
                            tint = LensBlue,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Bluetooth Devices Found",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Tap \"Make Phone Discoverable\" on the camera phone, then tap Scan Nearby.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            uiState.pairedBluetoothDevices.forEach { device ->
                BluetoothDeviceCard(
                    device = device,
                    isConnecting = isConnecting,
                    onClick = { onSelectDevice(device) }
                )
            }

            if (uiState.nearbyBluetoothDevices.isNotEmpty()) {
                Text(
                    text = "NEARBY BLUETOOTH DEVICES",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 6.dp)
                )
                uiState.nearbyBluetoothDevices.forEach { device ->
                    BluetoothDeviceCard(
                        device = device,
                        isConnecting = isConnecting,
                        onClick = { onSelectDevice(device) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BluetoothDeviceCard(
    device: BluetoothDeviceInfo,
    isConnecting: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = { if (!isConnecting) onClick() },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
        border = BorderStroke(1.dp, LensBlue.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("bt_device_${device.address}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = LensBlueContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = LensBlue,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = if (device.isPaired) "Paired • ${device.address}" else device.address,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = LensBlue
            ) {
                Text(
                    text = "Open Camera",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF001F2E),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun RemoteCameraStandbyView(
    uiState: ViewerUiState,
    onOpenCamera: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenGallery: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDisconnect,
                modifier = Modifier.testTag("standby_disconnect_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }
            if (uiState.capturedPhotos.isNotEmpty()) {
                IconButton(
                    onClick = onOpenGallery,
                    modifier = Modifier.testTag("standby_gallery_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = stringResource(R.string.cd_last_photo),
                        tint = SignalCyan
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurfaceElevated,
            border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = SignalCyan.copy(alpha = 0.14f),
                    modifier = Modifier.size(80.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = SignalCyan,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "Paired with ${uiState.connectedHostName}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Camera is paused on the other phone. Tap below to open the camera on ${uiState.connectedHostName} and start viewing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(26.dp))

                Button(
                    onClick = onOpenCamera,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalCyan,
                        contentColor = Color(0xFF00201A)
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("open_remote_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = stringResource(R.string.cd_open_camera),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Open Camera", style = MaterialTheme.typography.titleMedium)
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onDisconnect,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, StudioOutline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("disconnect_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Disconnect", color = TextSecondary)
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RemoteViewfinderView(
    uiState: ViewerUiState,
    onPauseCamera: () -> Unit,
    onDisconnect: () -> Unit,
    onCapture: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleTorch: () -> Unit,
    onOpenGallery: () -> Unit
) {
    var flashAlphaTarget by remember { mutableStateOf(0f) }
    val flashAlpha by animateFloatAsState(
        targetValue = flashAlphaTarget,
        animationSpec = tween(160),
        label = "shutterFlash"
    )

    LaunchedEffect(uiState.shutterFlashTick) {
        if (uiState.shutterFlashTick > 0) {
            flashAlphaTarget = 0.7f
            delay(90L)
            flashAlphaTarget = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val frame = uiState.latestFrame
        if (frame != null) {
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = "Live remote camera feed",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = SignalCyan)
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "Opening camera on ${uiState.connectedHostName}...",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            }
        }

        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(flashAlpha)
                    .background(Color.White)
            )
        }

        // Top floating HUD
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f)
            ) {
                IconButton(
                    onClick = onPauseCamera,
                    modifier = Modifier.testTag("pause_remote_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_camera),
                        tint = Color.White
                    )
                }
            }

            val transportTag = when (uiState.activeTransport) {
                TransportType.BLUETOOTH -> "BT"
                TransportType.WIFI -> "WI-FI"
                TransportType.NONE -> ""
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(LiveCoral)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${uiState.connectedHostName} • $transportTag • ${uiState.fps} FPS",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f)
            ) {
                IconButton(
                    onClick = onDisconnect,
                    modifier = Modifier.testTag("viewfinder_disconnect_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = "Disconnect",
                        tint = Color.White
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.statusBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 128.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = SignalCyan
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Color(0xFF00201A),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = uiState.statusBanner ?: "",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF00201A)
                    )
                }
            }
        }

        // Bottom Camera Control Dock
        Surface(
            color = Color.Black.copy(alpha = 0.74f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val lastPhoto = uiState.capturedPhotos.firstOrNull()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StudioSurfaceElevated)
                        .border(
                            1.5.dp,
                            if (lastPhoto != null) SignalCyan else StudioOutline,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = lastPhoto != null, onClick = onOpenGallery)
                        .testTag("viewer_gallery_button")
                ) {
                    if (lastPhoto != null) {
                        Image(
                            bitmap = lastPhoto.thumbnail.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_last_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = stringResource(R.string.cd_last_photo),
                            tint = TextSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (uiState.isCapturing) SignalCyan else Color.White)
                        .clickable(enabled = !uiState.isCapturing, onClick = onCapture)
                        .testTag("remote_shutter_button")
                ) {
                    if (uiState.isCapturing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                            color = Color(0xFF00201A)
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (uiState.hostStatus.torchOn) StandbyAmber else StudioSurfaceElevated,
                        modifier = Modifier.size(48.dp)
                    ) {
                        IconButton(
                            onClick = onToggleTorch,
                            enabled = uiState.hostStatus.hasFlash && !uiState.hostStatus.isFrontCamera,
                            modifier = Modifier.testTag("remote_flash_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.hostStatus.torchOn) {
                                    Icons.Rounded.FlashOn
                                } else {
                                    Icons.Rounded.FlashOff
                                },
                                contentDescription = stringResource(R.string.cd_toggle_flash),
                                tint = when {
                                    uiState.hostStatus.torchOn -> Color(0xFF291800)
                                    uiState.hostStatus.hasFlash && !uiState.hostStatus.isFrontCamera -> Color.White
                                    else -> TextSecondary.copy(alpha = 0.4f)
                                }
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = StudioSurfaceElevated,
                        modifier = Modifier.size(48.dp)
                    ) {
                        IconButton(
                            onClick = onSwitchCamera,
                            modifier = Modifier.testTag("remote_switch_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = stringResource(R.string.cd_switch_camera),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
