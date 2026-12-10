package com.example

import android.content.ComponentCallbacks2
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.LocalHudMetrics
import com.example.ui.MapHudOverlay
import com.example.ui.MapViewModel
import com.example.ui.SettingsScreen
import com.example.ui.StartupLoadingOverlay
import com.example.ui.WorldMapCanvas
import com.example.ui.rememberOrbeHudMetrics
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
        applyImmersiveLandscapeMode()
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveLandscapeMode()
        }
    }

    private fun applyImmersiveLandscapeMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onPause() {
        super.onPause()
        if (::mapViewModel.isInitialized) {
            mapViewModel.onAppBackgrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveLandscapeMode()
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
     * Unlocks maximum native hardware refresh rate (90/120/144/165/240+ Hz) so Android does not
     * lock ORBE at 60 FPS on high-refresh-rate phones, tablets, or displays.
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
        val sameResBest = currentDisplay.supportedModes
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
        val overallBest = currentDisplay.supportedModes.maxByOrNull { it.refreshRate }
        val bestMode = when {
            sameResBest != null && overallBest != null && overallBest.refreshRate > sameResBest.refreshRate + 1f ->
                overallBest
            sameResBest != null -> sameResBest
            else -> currentMode
        }

        val attrs = window.attributes
        attrs.preferredDisplayModeId = bestMode.modeId
        attrs.preferredRefreshRate = bestMode.refreshRate
        window.attributes = attrs
        if (Build.VERSION.SDK_INT >= 35) {
            runCatching {
                window.javaClass
                    .getMethod("setFrameRateBoostOnTouchEnabled", Boolean::class.javaPrimitiveType)
                    .invoke(window, true)
            }
        }
        return bestMode.refreshRate.coerceAtLeast(60f)
    }
}

@Composable
private fun OrbeApp(
    displayRefreshHz: Float,
    viewModel: MapViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val hudMetrics = rememberOrbeHudMetrics(
            availableWidth = maxWidth,
            availableHeight = maxHeight,
            scaleMode = uiState.hudScaleMode
        )

        WorldMapCanvas(
            document = uiState.document,
            baseTextures = uiState.baseTextures,
            bakedTextures = uiState.bakedTextures,
            regionalTileManager = viewModel.regionalTileManager,
            tileRevisionFlow = viewModel.regionalTileManager.tileRevision,
            capitalLandmarkRepository = viewModel.capitalLandmarkRepository,
            landmarksLoadedFlow = viewModel.capitalLandmarkRepository.isLoaded,
            diplomaticVehicleRepository = viewModel.diplomaticVehicleRepository,
            gameStateFlow = viewModel.gameState,
            dayProgressFlow = viewModel.dayProgress,
            selectedCountryId = uiState.selectedCountry?.id ?: uiState.onboardingCandidateCountry?.id,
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

        CompositionLocalProvider(LocalHudMetrics provides hudMetrics) {
            MapHudOverlay(
                uiState = uiState,
                geoFlow = viewModel.geoFlow,
                gameStateFlow = viewModel.gameState,
                autosaveBadgeFlow = viewModel.autosaveBadge,
                saveRecoveryNoticeFlow = viewModel.saveRecoveryNotice,
                saveSlotsFlow = viewModel.saveSlots,
                decisionFeedbackFlow = viewModel.decisionFeedback,
                reliefAtlasRevisionFlow = viewModel.reliefAtlasRevision,
                getReliefProfile = viewModel::getReliefProfile,
                onWorldReset = viewModel::onWorldReset,
                onZoomIn = viewModel::onZoomIn,
                onZoomOut = viewModel::onZoomOut,
                onCloseCard = viewModel::onClearSelection,
                onSelectHudModule = viewModel::onSelectHudModule,
                onToggleNotificationCenter = viewModel::onToggleNotificationCenter,
                onOpenNotificationCenter = viewModel::onOpenNotificationCenter,
                onSelectNotificationCenterTab = viewModel::onSelectNotificationCenterTab,
                onCloseNotificationCenter = viewModel::onCloseNotificationCenter,
                onMarkAllNotificationsRead = viewModel::onMarkAllNotificationsRead,
                onOpenSettings = viewModel::onOpenSettings,
                onOnboardingSearchChanged = viewModel::onSearchQueryChanged,
                onOnboardingPickCountry = viewModel::onOnboardingPickCountry,
                onOnboardingPresidentNameChanged = viewModel::onOnboardingPresidentNameChanged,
                onOnboardingAvatarSelected = viewModel::onOnboardingAvatarSelected,
                onOnboardingBackToPick = viewModel::onOnboardingBackToPick,
                onOnboardingConfirmAssume = viewModel::onOnboardingConfirmAssume,
                onOpenPresidentProfileEditor = viewModel::onOpenPresidentProfileEditor,
                onClosePresidentProfileEditor = viewModel::onClosePresidentProfileEditor,
                onUpdatePresidentProfile = viewModel::onUpdatePresidentProfile,
                onCenterOnPlayerCountry = viewModel::onCenterOnPlayerCountry,
                onSetPlayMode = viewModel::onSetPlayMode,
                onAssumeGovernment = viewModel::onAssumeGovernment,
                onSelectCountry = viewModel::onSearchResultPicked,
                onExecutePresidentialDecision = viewModel::onExecutePresidentialDecision,
                onDismissDecisionFeedback = viewModel::onDismissDecisionFeedback,
                onSetPlayerTaxRate = viewModel::onSetPlayerTaxRate,
                onDismissSaveNotice = viewModel::onDismissSaveNotice,
                onStartFreshPreservingCorruptSave = viewModel::onStartFreshPreservingCorruptSave
            )

            AnimatedVisibility(
                visible = uiState.isSettingsOpen,
                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 16 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 16 }
            ) {
                SettingsScreen(
                    activeSection = uiState.settingsSection,
                    activeSaveSlot = uiState.activeSaveSlot,
                    qualityMode = uiState.qualityMode,
                    hudScaleMode = uiState.hudScaleMode,
                    cacheDiagnostics = uiState.cacheDiagnostics,
                    gameStateFlow = viewModel.gameState,
                    telemetryFlow = viewModel.telemetryFlow,
                    saveSlotsFlow = viewModel.saveSlots,
                    onSelectSection = viewModel::onSelectSettingsSection,
                    onSaveToSlot = viewModel::onSaveToSlot,
                    onLoadFromSlot = viewModel::onLoadFromSlot,
                    onStartNewGameInSlot = viewModel::onStartNewGameInSlot,
                    onDeleteSaveSlot = viewModel::onDeleteSaveSlot,
                    onQualityModeSelected = viewModel::onQualityModeSelected,
                    onHudScaleModeSelected = viewModel::onHudScaleModeSelected,
                    onRebuildCache = viewModel::onRebuildCache,
                    onUpdatePresidentProfile = viewModel::onUpdatePresidentProfile,
                    onCenterOnPlayerCountry = viewModel::onCenterOnPlayerCountry,
                    onClose = viewModel::onCloseSettings
                )
            }
        }

        StartupLoadingOverlay(
            startupState = uiState.startupState,
            onRetry = { viewModel.initializeOrbe(forceRebuild = false) }
        )
    }
}
