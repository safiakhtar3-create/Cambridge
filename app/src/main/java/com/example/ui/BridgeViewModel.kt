package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.camera.CameraHostEngine
import com.example.camera.HostUiState
import com.example.viewer.RemoteViewerEngine
import com.example.viewer.ViewerUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppScreen {
    HOME,
    HOST,
    VIEWER
}

class BridgeViewModel(application: Application) : AndroidViewModel(application) {
    val hostEngine = CameraHostEngine(application)
    val viewerEngine = RemoteViewerEngine(application)

    private val _currentScreen = MutableStateFlow(AppScreen.HOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    val hostUiState: StateFlow<HostUiState> = hostEngine.uiState
    val viewerUiState: StateFlow<ViewerUiState> = viewerEngine.uiState

    fun openHostMode() {
        viewerEngine.stopScanning()
        viewerEngine.disconnect()
        _currentScreen.value = AppScreen.HOST
    }

    fun openViewerMode() {
        hostEngine.stopHosting()
        _currentScreen.value = AppScreen.VIEWER
        viewerEngine.startScanning()
    }

    fun navigateHome() {
        hostEngine.stopHosting()
        viewerEngine.disconnect()
        viewerEngine.stopScanning()
        _currentScreen.value = AppScreen.HOME
    }

    override fun onCleared() {
        super.onCleared()
        hostEngine.release()
        viewerEngine.release()
    }
}
