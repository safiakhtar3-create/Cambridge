package com.example.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.camera.CameraHostEngine
import com.example.camera.HostUiState
import com.example.camera.TransportType
import com.example.network.BluetoothHelper
import com.example.ui.theme.LensBlue
import com.example.ui.theme.LensBlueContainer
import com.example.ui.theme.LiveCoral
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalCyanContainer
import com.example.ui.theme.StandbyAmber
import com.example.ui.theme.StudioBackground
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun HostScreen(
    hostEngine: CameraHostEngine,
    uiState: HostUiState,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hostEngine.refreshNetworkInfo()
    }

    val btEnableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hostEngine.refreshNetworkInfo()
    }

    BackHandler {
        hostEngine.stopHosting()
        onBackHome()
    }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            hostEngine.startHosting()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioBackground)
    ) {
        if (!hasCameraPermission) {
            PermissionRequiredView(
                onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onBackHome = {
                    hostEngine.stopHosting()
                    onBackHome()
                }
            )
        } else if (uiState.isCameraOpen) {
            ActiveCameraHostView(
                hostEngine = hostEngine,
                uiState = uiState,
                lifecycleOwner = lifecycleOwner,
                onBackHome = {
                    hostEngine.stopHosting()
                    onBackHome()
                }
            )
        } else {
            StandbyHostView(
                uiState = uiState,
                onRefreshIp = { hostEngine.refreshNetworkInfo() },
                onRequestBtPermissions = {
                    btPermissionLauncher.launch(BluetoothHelper.requiredPermissions())
                },
                onEnableBluetooth = {
                    btEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                },
                onMakeBtDiscoverable = {
                    val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                        putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
                    }
                    btEnableLauncher.launch(intent)
                },
                onPreviewLocally = { hostEngine.toggleLocalPreview() },
                onBackHome = {
                    hostEngine.stopHosting()
                    onBackHome()
                }
            )
        }
    }
}

@Composable
private fun PermissionRequiredView(
    onRequestPermission: () -> Unit,
    onBackHome: () -> Unit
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
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackHome,
                modifier = Modifier.testTag("host_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }
            Text(
                text = "Camera Host",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = StudioSurfaceElevated,
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = SignalCyanContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = null,
                            tint = SignalCyan,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Camera Permission Needed",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "This phone will open its camera whenever your other phone requests it. Grant camera access to continue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onRequestPermission,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalCyan,
                        contentColor = Color(0xFF00201A)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("grant_camera_permission_button")
                ) {
                    Text("Allow Camera Access", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun StandbyHostView(
    uiState: HostUiState,
    onRefreshIp: () -> Unit,
    onRequestBtPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onMakeBtDiscoverable: () -> Unit,
    onPreviewLocally: () -> Unit,
    onBackHome: () -> Unit
) {
    val context = LocalContext.current
    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val ringScale by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringScale"
    )
    val ringAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringAlpha"
    )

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
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackHome,
                modifier = Modifier.testTag("host_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "Camera Host Mode",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Text(
                    text = uiState.deviceName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Animated standby beacon
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(144.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(126.dp)
                    .scale(ringScale)
                    .alpha(ringAlpha)
                    .clip(CircleShape)
                    .background(if (uiState.isClientConnected) SignalCyan else StandbyAmber)
            )
            Surface(
                shape = CircleShape,
                color = StudioSurfaceElevated,
                border = BorderStroke(
                    2.dp,
                    if (uiState.isClientConnected) SignalCyan else StandbyAmber.copy(alpha = 0.7f)
                ),
                modifier = Modifier.size(94.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = if (uiState.isClientConnected) SignalCyan else StandbyAmber,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (uiState.isClientConnected) SignalCyanContainer else StandbyAmber.copy(alpha = 0.14f)
        ) {
            Text(
                text = if (uiState.isClientConnected) {
                    "PAIRED (${uiState.activeTransport.name}) • CAMERA PAUSED"
                } else {
                    "STANDBY • WAITING FOR OTHER PHONE"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (uiState.isClientConnected) SignalCyan else StandbyAmber,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = if (uiState.isClientConnected) {
                "Connected to ${uiState.connectedClientName ?: "Viewer Phone"}. Tap Open Camera on the other phone to start streaming."
            } else {
                "Connect from your other phone via Wi-Fi or Bluetooth. This phone's camera opens automatically when requested."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 440.dp)
        )

        Spacer(modifier = Modifier.height(22.dp))

        // Card 1: Wi-Fi / Hotspot details
        val primaryIp = uiState.localIps.firstOrNull()
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = StudioSurface,
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = SignalCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "WI-FI / HOTSPOT",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onRefreshIp,
                        modifier = Modifier.testTag("host_refresh_ip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh connection info",
                            tint = SignalCyan
                        )
                    }
                }

                if (primaryIp != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "$primaryIp : ${uiState.port}",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            if (uiState.localIps.size > 1) {
                                Text(
                                    text = "Other IPs: ${uiState.localIps.drop(1).joinToString(", ")}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val clipboard =
                                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("CamBridge IP", primaryIp)
                                )
                                Toast.makeText(context, "IP copied: $primaryIp", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_ip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy IP address",
                                tint = SignalCyan
                            )
                        }
                    }
                } else {
                    Text(
                        text = "No Wi-Fi or Hotspot active. Use Bluetooth below or turn on Wi-Fi/Hotspot.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Card 2: Bluetooth status & controls
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = StudioSurface,
            border = BorderStroke(
                1.dp,
                if (uiState.isBluetoothServerReady) LensBlue.copy(alpha = 0.45f) else StudioOutline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            tint = LensBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "BLUETOOTH",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                    if (uiState.isBluetoothServerReady) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = LensBlueContainer
                        ) {
                            Text(
                                text = "READY",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = LensBlue,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                when {
                    !uiState.isBluetoothSupported -> {
                        Text(
                            text = "Bluetooth hardware is not available on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }

                    !uiState.hasBluetoothPermission -> {
                        Text(
                            text = "Allow Bluetooth permission so the other phone can connect without Wi-Fi.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Button(
                            onClick = onRequestBtPermissions,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LensBlue,
                                contentColor = Color(0xFF001F2E)
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("host_allow_bluetooth_button")
                        ) {
                            Text("Allow Bluetooth", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    !uiState.isBluetoothEnabled -> {
                        Text(
                            text = "Turn on Bluetooth to accept camera connections over Bluetooth.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Button(
                            onClick = onEnableBluetooth,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LensBlue,
                                contentColor = Color(0xFF001F2E)
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("host_enable_bluetooth_button")
                        ) {
                            Text("Turn On Bluetooth", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    else -> {
                        Text(
                            text = "Listening as \"${uiState.bluetoothDeviceName.ifBlank { uiState.deviceName }}\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        OutlinedButton(
                            onClick = onMakeBtDiscoverable,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, LensBlue.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("host_bt_discoverable_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bluetooth,
                                contentDescription = null,
                                tint = LensBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Make Phone Discoverable", color = LensBlue)
                        }
                    }
                }
            }
        }

        if (uiState.errorMessage != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = uiState.errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = LiveCoral,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        OutlinedButton(
            onClick = onPreviewLocally,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, StudioOutline),
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .height(50.dp)
                .testTag("host_test_camera_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = null,
                tint = SignalCyan,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Test Camera Locally", color = TextPrimary)
        }
    }
}

@Composable
private fun ActiveCameraHostView(
    hostEngine: CameraHostEngine,
    uiState: HostUiState,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onBackHome: () -> Unit
) {
    val context = LocalContext.current
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    LaunchedEffect(uiState.isCameraOpen, uiState.isFrontCamera, lifecycleOwner) {
        if (uiState.isCameraOpen) {
            hostEngine.bindCamera(lifecycleOwner, previewView)
        } else {
            hostEngine.unbindCamera()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            hostEngine.unbindCamera()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Top live streaming status HUD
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
                color = Color.Black.copy(alpha = 0.6f)
            ) {
                IconButton(
                    onClick = onBackHome,
                    modifier = Modifier.testTag("host_active_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = Color.White
                    )
                }
            }

            val transportLabel = when (uiState.activeTransport) {
                TransportType.BLUETOOTH -> "BT"
                TransportType.WIFI -> "WI-FI"
                TransportType.NONE -> ""
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(
                    1.dp,
                    if (uiState.isClientConnected) LiveCoral.copy(alpha = 0.8f) else SignalCyan.copy(alpha = 0.6f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (uiState.isClientConnected) LiveCoral else SignalCyan)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isClientConnected) {
                            "LIVE ($transportLabel) • ${uiState.streamingFps} FPS"
                        } else {
                            "LOCAL PREVIEW"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f)
            ) {
                IconButton(
                    onClick = { hostEngine.switchCameraLocally() },
                    modifier = Modifier.testTag("host_switch_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = stringResource(R.string.cd_switch_camera),
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom control bar
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = StudioBackground.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.isClientConnected) {
                            "Controlled by ${uiState.connectedClientName ?: "Viewer Phone"}"
                        } else {
                            "Camera active locally"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (uiState.isFrontCamera) "Front Lens" else "Back Lens",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        if (uiState.torchOn) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.FlashOn,
                                contentDescription = null,
                                tint = StandbyAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Flash On",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StandbyAmber
                            )
                        }
                    }
                }

                Button(
                    onClick = { hostEngine.closeCameraLocally() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LiveCoral,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("host_close_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Close Camera")
                }
            }
        }
    }
}
