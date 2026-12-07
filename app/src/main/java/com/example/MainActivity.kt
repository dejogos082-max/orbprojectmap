package com.example

import android.content.ComponentCallbacks2
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MapHudOverlay
import com.example.ui.MapViewModel
import com.example.ui.StartupLoadingOverlay
import com.example.ui.WorldMapCanvas
import com.example.ui.theme.OrbeTheme

class MainActivity : ComponentActivity() {

    private var targetRefreshHz: Float = 60f
    private lateinit var mapViewModel: MapViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        targetRefreshHz = requestHighestDisplayRefreshRate()
        mapViewModel = ViewModelProvider(this)[MapViewModel::class.java]

        setContent {
            OrbeTheme {
                OrbeApp(
                    displayRefreshHz = targetRefreshHz,
                    viewModel = mapViewModel
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::mapViewModel.isInitialized) {
            mapViewModel.onAppBackgrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::mapViewModel.isInitialized) {
            mapViewModel.onAppResumed()
        }
    }

    @Deprecated("Required for API 24-33 memory trim callbacks")
    override fun onTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        super.onTrimMemory(level)
        if (::mapViewModel.isInitialized) {
            mapViewModel.onTrimMemory(level)
        }
    }

    @Deprecated("Required for API 24-33 low memory callbacks")
    override fun onLowMemory() {
        @Suppress("DEPRECATION")
        super.onLowMemory()
        if (::mapViewModel.isInitialized) {
            mapViewModel.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
    }

    /**
     * Unlocks native 90 Hz / 120 Hz display modes at the screen's native resolution so
     * Android does not cap ORBE at 60 FPS on high-refresh-rate phones and tablets.
     */
    private fun requestHighestDisplayRefreshRate(): Float {
        val currentDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        if (currentDisplay == null) return 60f

        val currentMode = currentDisplay.mode
        val bestMode = currentDisplay.supportedModes
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: currentMode

        val attrs = window.attributes
        attrs.preferredDisplayModeId = bestMode.modeId
        attrs.preferredRefreshRate = bestMode.refreshRate
        window.attributes = attrs
        return bestMode.refreshRate.coerceAtLeast(60f)
    }
}

@Composable
private fun OrbeApp(
    displayRefreshHz: Float,
    viewModel: MapViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        WorldMapCanvas(
            document = uiState.document,
            baseTextures = uiState.baseTextures,
            bakedTextures = uiState.bakedTextures,
            regionalTileManager = viewModel.regionalTileManager,
            tileRevisionFlow = viewModel.regionalTileManager.tileRevision,
            selectedCountryId = uiState.selectedCountry?.id,
            qualityMode = uiState.qualityMode,
            displayRefreshHz = displayRefreshHz,
            flyToRequest = uiState.flyToRequest,
            resetViewToken = uiState.resetViewToken,
            zoomStepRequest = uiState.zoomStepRequest,
            onMapTapped = viewModel::onMapTapped,
            onGeoMoved = viewModel::onGeoMoved,
            onCameraMovingChanged = viewModel::onCameraMovingChanged,
            onViewportChanged = viewModel::onViewportChanged,
            onTelemetryUpdated = viewModel::onTelemetryUpdated
        )

        MapHudOverlay(
            uiState = uiState,
            geoFlow = viewModel.geoFlow,
            telemetryFlow = viewModel.telemetryFlow,
            gameStateFlow = viewModel.gameState,
            autosaveBadgeFlow = viewModel.autosaveBadge,
            saveRecoveryNoticeFlow = viewModel.saveRecoveryNotice,
            decisionFeedbackFlow = viewModel.decisionFeedback,
            reliefAtlasRevisionFlow = viewModel.reliefAtlasRevision,
            getReliefProfile = viewModel::getReliefProfile,
            onWorldReset = viewModel::onWorldReset,
            onZoomIn = viewModel::onZoomIn,
            onZoomOut = viewModel::onZoomOut,
            onCloseCard = viewModel::onClearSelection,
            onQualityModeSelected = viewModel::onQualityModeSelected,
            onRebuildCache = viewModel::onRebuildCache,
            onDiagnosticsOpened = viewModel::onDiagnosticsPanelOpened,
            onTogglePause = viewModel::onTogglePause,
            onSetSpeed = viewModel::onSetSpeed,
            onAssumeGovernment = viewModel::onAssumeGovernment,
            onOpenPlayerGovernment = viewModel::onOpenPlayerGovernment,
            onExecutePresidentialDecision = viewModel::onExecutePresidentialDecision,
            onDismissDecisionFeedback = viewModel::onDismissDecisionFeedback,
            onSetPlayerTaxRate = viewModel::onSetPlayerTaxRate,
            onDismissSaveNotice = viewModel::onDismissSaveNotice,
            onStartFreshPreservingCorruptSave = viewModel::onStartFreshPreservingCorruptSave
        )

        StartupLoadingOverlay(
            startupState = uiState.startupState,
            onRetry = { viewModel.initializeOrbe(forceRebuild = false) }
        )
    }
}
