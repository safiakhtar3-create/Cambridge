package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppScreen
import com.example.ui.BridgeViewModel
import com.example.ui.HomeScreen
import com.example.ui.HostScreen
import com.example.ui.ViewerScreen
import com.example.ui.theme.CamBridgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CamBridgeTheme {
                val viewModel: BridgeViewModel = viewModel()
                val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
                val hostState by viewModel.hostUiState.collectAsStateWithLifecycle()
                val viewerState by viewModel.viewerUiState.collectAsStateWithLifecycle()

                Crossfade(
                    targetState = currentScreen,
                    animationSpec = tween(220),
                    modifier = Modifier.fillMaxSize(),
                    label = "screenTransition"
                ) { screen ->
                    when (screen) {
                        AppScreen.HOME -> {
                            HomeScreen(
                                onSelectCameraHost = { viewModel.openHostMode() },
                                onSelectRemoteViewer = { viewModel.openViewerMode() }
                            )
                        }

                        AppScreen.HOST -> {
                            HostScreen(
                                hostEngine = viewModel.hostEngine,
                                uiState = hostState,
                                onBackHome = { viewModel.navigateHome() }
                            )
                        }

                        AppScreen.VIEWER -> {
                            ViewerScreen(
                                viewerEngine = viewModel.viewerEngine,
                                uiState = viewerState,
                                onBackHome = { viewModel.navigateHome() }
                            )
                        }
                    }
                }
            }
        }
    }
}
