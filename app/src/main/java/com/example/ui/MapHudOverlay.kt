package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SaveSlotSummary
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow

/**
 * Adaptive Midnight-Sapphire, Soft-Gold & Luminous-Cyan Presidential HUD for ORBE (v1.12):
 * - Responsive across narrow phones (320dp–400dp), standard handsets, foldables, and tablets.
 * - Top-Left / Top: Responsive PresidentialHeaderBar (Portrait, Name, Approval, Treasury, Date, Time).
 * - Top-Right: Discreet circular Settings button opening the full-screen Settings Hub.
 * - Bottom-Center: 5 separated 3D metallic circular command medallions with floating drawers.
 * - Bottom-Left (above medallions): Geo coordinates + circular Zoom (+ / −) & World Reset controls
 *   (automatically hidden on compact screens while the Country Quick Panel is open to eliminate overlap).
 * - Country Quick Panel: Compact 4-page horizontally swipeable widget card floating cleanly above
 *   the circular medallions on compact screens (or bottom-right on wide screens) while keeping the
 *   interactive world map open and visible above.
 */
@Composable
fun MapHudOverlay(
    uiState: MapUiState,
    geoFlow: StateFlow<GeoReadout>,
    gameStateFlow: StateFlow<GameState>,
    autosaveBadgeFlow: StateFlow<AutosaveBadgeState>,
    saveRecoveryNoticeFlow: StateFlow<SaveRecoveryNotice?>,
    saveSlotsFlow: StateFlow<List<SaveSlotSummary>>,
    decisionFeedbackFlow: StateFlow<PresidentialDecisionFeedback?>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onWorldReset: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCloseCard: () -> Unit,
    onSelectHudModule: (HudCommandModule?) -> Unit,
    onOpenSettings: (SettingsSection) -> Unit,
    onOnboardingSearchChanged: (String) -> Unit,
    onOnboardingPickCountry: (String) -> Unit,
    onOnboardingPresidentNameChanged: (String) -> Unit,
    onOnboardingAvatarSelected: (Int) -> Unit,
    onOnboardingBackToPick: () -> Unit,
    onOnboardingConfirmAssume: (String) -> Unit,
    onOpenPresidentProfileEditor: () -> Unit,
    onClosePresidentProfileEditor: () -> Unit,
    onUpdatePresidentProfile: (String, Int) -> Unit,
    onCenterOnPlayerCountry: () -> Unit,
    onSetPlayMode: (Boolean, SimSpeed?) -> Unit,
    onAssumeGovernment: (String) -> Unit,
    onSelectCountry: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onDismissDecisionFeedback: () -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    onDismissSaveNotice: () -> Unit,
    onStartFreshPreservingCorruptSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val saveSlots by saveSlotsFlow.collectAsStateWithLifecycle()
    val isOnboardingActive = gameState.playerCountryId == null && uiState.startupState.isReady
    val hasOtherOccupiedSlots = remember(saveSlots) {
        saveSlots.any { it.isOccupied && !it.isCorrupted }
    }

    BackHandler(
        enabled = !uiState.isSettingsOpen && (
            uiState.isPresidentProfileEditorOpen ||
                uiState.activeHudModule != null ||
                uiState.selectedCountry != null
            )
    ) {
        when {
            uiState.isPresidentProfileEditorOpen -> onClosePresidentProfileEditor()
            uiState.activeHudModule != null -> onSelectHudModule(null)
            uiState.selectedCountry != null -> onCloseCard()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val isCompactScreen = maxWidth < 600.dp
        val isVeryNarrow = maxWidth < 360.dp
        val outerHorizontalPad = if (isVeryNarrow) 6.dp else 10.dp
        val headerEndClearance = if (isVeryNarrow) 46.dp else 50.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = outerHorizontalPad, vertical = 8.dp)
        ) {
            // TOP-LEFT / TOP: Responsive Presidential Header Bar when playing (or compact ORBE brand badge during onboarding)
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(end = headerEndClearance),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (!isOnboardingActive && gameState.playerCountryId != null) {
                    PresidentialHeaderBar(
                        gameStateFlow = gameStateFlow,
                        autosaveBadgeFlow = autosaveBadgeFlow,
                        document = uiState.document,
                        onProfileClick = onOpenPresidentProfileEditor,
                        onSetPlayMode = onSetPlayMode
                    )
                } else {
                    Surface(
                        onClick = onWorldReset,
                        shape = RoundedCornerShape(22.dp),
                        color = OrbeColors.IosGlassSurface,
                        border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .heightIn(min = 46.dp)
                            .testTag("world_reset_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = stringResource(R.string.cd_world_reset),
                                tint = OrbeColors.AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 15.sp,
                                    letterSpacing = 1.8.sp
                                ),
                                color = OrbeColors.TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = uiState.isLoadingFullMap,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OrbeColors.IosGlassSurface,
                        border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            IosActivityIndicator(
                                size = 12.dp,
                                color = OrbeColors.AccentCyanBright
                            )
                            Text(
                                text = stringResource(R.string.status_loading_natural_earth),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = OrbeColors.TextSecondary
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = uiState.isSwitchingQuality,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OrbeColors.IosGlassSurface,
                        border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.AccentGold)),
                        modifier = Modifier.testTag("quality_switch_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            IosActivityIndicator(
                                size = 12.dp,
                                color = OrbeColors.AccentGold
                            )
                            Text(
                                text = uiState.qualitySwitchNote.ifEmpty { stringResource(R.string.status_baking_ultra_4k) },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = OrbeColors.TextPrimary
                            )
                        }
                    }
                }

                SaveRecoveryBanner(
                    noticeFlow = saveRecoveryNoticeFlow,
                    onDismiss = onDismissSaveNotice,
                    onStartFresh = onStartFreshPreservingCorruptSave
                )

                DecisionFeedbackSlot(
                    feedbackFlow = decisionFeedbackFlow,
                    onDismiss = onDismissDecisionFeedback
                )
            }

            // TOP-RIGHT: Ultra-compact circular Settings button (opens dedicated full-screen Settings Hub)
            SettingsCornerButton(
                isOpen = uiState.isSettingsOpen,
                onClick = { onOpenSettings(SettingsSection.HUB) },
                modifier = Modifier.align(Alignment.TopEnd)
            )

            if (isOnboardingActive) {
                // MANDATORY 2-STEP NATION & PRESIDENTIAL PROFILE ONBOARDING
                NationOnboardingOverlay(
                    document = uiState.document,
                    gameState = gameState,
                    candidateCountry = uiState.onboardingCandidateCountry,
                    presidentName = uiState.onboardingPresidentName,
                    selectedAvatarId = uiState.onboardingAvatarId,
                    activeSaveSlot = uiState.activeSaveSlot,
                    hasOtherOccupiedSlots = hasOtherOccupiedSlots,
                    searchQuery = uiState.searchQuery,
                    searchResults = uiState.searchResults,
                    onSearchQueryChanged = onOnboardingSearchChanged,
                    onPickCountry = onOnboardingPickCountry,
                    onPresidentNameChanged = onOnboardingPresidentNameChanged,
                    onAvatarSelected = onOnboardingAvatarSelected,
                    onBackToPick = onOnboardingBackToPick,
                    onConfirmAssume = onOnboardingConfirmAssume,
                    onOpenLoadSaves = { onOpenSettings(SettingsSection.SAVES) }
                )
            } else if (gameState.playerCountryId != null) {
                // BOTTOM-LEFT (tucked above separated medallions): Geo Coordinates + Zoom & World Reset.
                // On compact phones (< 600.dp), automatically hides while a Country Card is open to prevent overlap.
                AnimatedVisibility(
                    visible = uiState.activeHudModule == null && (!isCompactScreen || uiState.selectedCountry == null),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = 58.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        GeoCoordsPill(geoFlow = geoFlow)

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            MapCircleControlButton(
                                icon = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.action_zoom_in),
                                onClick = onZoomIn,
                                testTag = "zoom_in_button"
                            )
                            MapCircleControlButton(
                                icon = Icons.Filled.Remove,
                                contentDescription = stringResource(R.string.action_zoom_out),
                                onClick = onZoomOut,
                                testTag = "zoom_out_button"
                            )
                            MapCircleControlButton(
                                icon = Icons.Filled.Public,
                                contentDescription = stringResource(R.string.cd_world_reset),
                                tint = OrbeColors.AccentGold,
                                onClick = onWorldReset,
                                testTag = "world_reset_button"
                            )
                        }
                    }
                }

                // COUNTRY QUICK SWIPE PANEL:
                // - Compact screens (< 600.dp): Compact floating card centered cleanly above the 5 bottom medallions
                //   while keeping the interactive world map open and visible above.
                // - Wide screens (>= 600.dp): Docked cleanly at BottomEnd beside the bottom-left map controls.
                val countryCardModifier = if (isCompactScreen) {
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 58.dp)
                        .fillMaxWidth()
                        .widthIn(max = 430.dp)
                } else {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 58.dp)
                        .widthIn(min = 310.dp, max = 390.dp)
                }

                AnimatedVisibility(
                    visible = uiState.selectedCountry != null && uiState.activeHudModule == null,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier = countryCardModifier
                ) {
                    uiState.selectedCountry?.let { country ->
                        CountryQuickSwipePanel(
                            country = country,
                            gameStateFlow = gameStateFlow,
                            reliefAtlasRevisionFlow = reliefAtlasRevisionFlow,
                            getReliefProfile = getReliefProfile,
                            onAssumeGovernment = { onAssumeGovernment(country.id) },
                            onExecutePresidentialDecision = onExecutePresidentialDecision,
                            onClose = onCloseCard
                        )
                    }
                }

                // BOTTOM-CENTER: 5 Separated Circular 3D Metallic Medallion Buttons + Compact Floating Drawer
                TacticalBottomHudDock(
                    gameState = gameState,
                    activeModule = uiState.activeHudModule,
                    onSelectModule = onSelectHudModule,
                    onSelectCountryOnMap = onSelectCountry,
                    onExecutePresidentialDecision = onExecutePresidentialDecision,
                    onSetPlayerTaxRate = onSetPlayerTaxRate,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }

    if (uiState.isPresidentProfileEditorOpen && !uiState.isSettingsOpen) {
        val playerSim = gameState.playerCountry
        if (playerSim != null) {
            PresidentProfileEditorDialog(
                currentName = gameState.presidentName.ifBlank { playerSim.government.leaderName ?: "" },
                currentAvatarId = gameState.presidentAvatarId,
                nationName = playerSim.displayName,
                onCenterCountry = onCenterOnPlayerCountry,
                onSave = onUpdatePresidentProfile,
                onDismiss = onClosePresidentProfileEditor
            )
        }
    }
}

@Composable
private fun SettingsCornerButton(
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(48.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (isOpen) OrbeColors.PanelSurfaceSolid else OrbeColors.IosGlassSurface,
            border = BorderStroke(
                0.95.dp,
                iosLiquidGlassBorder(
                    accent = if (isOpen) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                    intensity = if (isOpen) 1.25f else 0.95f
                )
            ),
            shadowElevation = if (isOpen) 10.dp else 6.dp,
            modifier = Modifier
                .size(40.dp)
                .iosPressClickable(pressedScale = 0.92f, onClick = onClick)
                .testTag("settings_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_open_settings),
                    tint = if (isOpen) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun DecisionFeedbackSlot(
    feedbackFlow: StateFlow<PresidentialDecisionFeedback?>,
    onDismiss: () -> Unit
) {
    val feedback by feedbackFlow.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = feedback != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        feedback?.let { fb ->
            DecisionFeedbackPill(
                title = fb.title,
                message = fb.message,
                success = fb.success,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun GeoCoordsPill(geoFlow: StateFlow<GeoReadout>) {
    val geo by geoFlow.collectAsStateWithLifecycle()
    if (!geo.hasReading) return

    val geoText = if (geo.lat.isNaN() || geo.lon.isNaN()) {
        stringResource(R.string.geo_outside_map)
    } else {
        GeoMath.formatGeo(geo.lon, geo.lat)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(0.85.dp, OrbeColors.AccentCyan.copy(alpha = 0.36f))
    ) {
        Text(
            text = geoText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = OrbeColors.TextMeta,
            modifier = Modifier
                .padding(horizontal = 9.dp, vertical = 4.dp)
                .testTag("geo_coords_label")
        )
    }
}

@Composable
private fun MapCircleControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String,
    tint: Color = OrbeColors.TextPrimary
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright, intensity = 0.9f)),
            shadowElevation = 5.dp,
            modifier = Modifier
                .size(38.dp)
                .iosPressClickable(pressedScale = 0.92f, onClick = onClick)
                .testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun IosCompactKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    subValue: String? = null
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = 0.8.dp,
            brush = Brush.linearGradient(
                listOf(
                    OrbeColors.AccentCyan.copy(alpha = 0.34f),
                    OrbeColors.IosGlassHairline.copy(alpha = 0.32f)
                )
            )
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.2.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subValue != null) {
                Text(
                    text = subValue,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
