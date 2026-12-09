package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.geo.Country
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.CountrySimState
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomaticStatus
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.GovernmentConfig
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SaveSlotSummary
import com.example.simulation.SimSpeed
import com.example.simulation.TreatyType
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CountryCardTab {
    GENERAL,
    ECONOMY,
    DIPLOMACY,
    RELIEF
}

/**
 * Floating iOS-style frosted dark-glass Presidential Simulator HUD for ORBE (v1.8):
 * - Onboarding (playerCountryId == null): Mandatory 2-step Nation + Presidential Portrait & Name flow
 *   over the live interactive world map, with discreet top-right Settings & Saves access.
 * - Active Campaign (playerCountryId != null):
 *   - Top-Left / Top: Unified iOS PresidentialHeaderBar (Portrait, Name, Approval, Treasury, Date, Pause/1x/2x).
 *     No side Government button — all government controls are cleanly organized inside the 5 bottom buttons.
 *   - Top-Right: Discreet circular Settings button (5 Save Slots + Graphics & System).
 *   - Bottom-Center: 5-button floating iOS command dock (Governo, Recursos, Segurança, Finanças, Defesa Nacional)
 *     with zero-scroll widget panels and horizontal pagination.
 *   - Bottom-Left (above dock): Geo coordinates + circular Zoom (+ / −) & World Reset (🌐) controls.
 *   - Bottom-Right (above dock): Compact zero-scroll Foreign Nation Dossier card when tapping a nation on the map.
 */
@Composable
fun MapHudOverlay(
    uiState: MapUiState,
    geoFlow: StateFlow<GeoReadout>,
    telemetryFlow: StateFlow<PerformanceTelemetry>,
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
    onOpenSettings: (SettingsSheetTab) -> Unit,
    onCloseSettings: () -> Unit,
    onSelectSettingsTab: (SettingsSheetTab) -> Unit,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onStartNewGameInSlot: (Int) -> Unit,
    onDeleteSaveSlot: (Int) -> Unit,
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
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit,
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
        enabled = uiState.isPresidentProfileEditorOpen ||
            uiState.isSettingsOpen ||
            uiState.activeHudModule != null ||
            uiState.selectedCountry != null
    ) {
        when {
            uiState.isPresidentProfileEditorOpen -> onClosePresidentProfileEditor()
            uiState.isSettingsOpen -> onCloseSettings()
            uiState.activeHudModule != null -> onSelectHudModule(null)
            uiState.selectedCountry != null -> onCloseCard()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // TOP-LEFT / TOP: Presidential Header Bar when playing (or compact ORBE brand badge during onboarding)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(end = 56.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    border = BorderStroke(1.dp, OrbeColors.IosGlassHairline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.6.dp,
                            color = OrbeColors.AccentGold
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
                    border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
                    modifier = Modifier.testTag("quality_switch_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.6.dp,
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

        // TOP-RIGHT: Discreet circular Settings button (Saves 5 slots + Graphics/System)
        SettingsCornerButton(
            isOpen = uiState.isSettingsOpen,
            onClick = { onOpenSettings(SettingsSheetTab.SAVES) },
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
                onOpenLoadSaves = { onOpenSettings(SettingsSheetTab.SAVES) }
            )
        } else if (gameState.playerCountryId != null) {
            // BOTTOM-LEFT (above dock): Geo Coordinates + floating circular Zoom (+ / −) & World Reset (🌐)
            AnimatedVisibility(
                visible = uiState.activeHudModule == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 78.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    GeoCoordsPill(geoFlow = geoFlow)

                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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

            // BOTTOM-RIGHT (above dock): Zero-scroll Foreign Nation Dossier Card when tapping a country
            AnimatedVisibility(
                visible = uiState.selectedCountry != null && uiState.activeHudModule == null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 78.dp)
                    .widthIn(min = 290.dp, max = 410.dp)
            ) {
                uiState.selectedCountry?.let { country ->
                    ForeignCountryDossierCard(
                        country = country,
                        gameStateFlow = gameStateFlow,
                        reliefAtlasRevisionFlow = reliefAtlasRevisionFlow,
                        getReliefProfile = getReliefProfile,
                        onAssumeGovernment = { onAssumeGovernment(country.id) },
                        onSelectCountry = onSelectCountry,
                        onExecutePresidentialDecision = onExecutePresidentialDecision,
                        onClose = onCloseCard
                    )
                }
            }

            // BOTTOM-CENTER: 5-Button iOS Frosted-Glass Command Dock + Zero-Scroll Widget Drawers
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

    if (uiState.isPresidentProfileEditorOpen) {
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

    if (uiState.isSettingsOpen) {
        SettingsAndSavesDialog(
            activeTab = uiState.settingsTab,
            activeSaveSlot = uiState.activeSaveSlot,
            hasActivePlayerCountry = gameState.playerCountryId != null,
            qualityMode = uiState.qualityMode,
            cacheDiagnostics = uiState.cacheDiagnostics,
            telemetryFlow = telemetryFlow,
            saveSlotsFlow = saveSlotsFlow,
            onSelectTab = onSelectSettingsTab,
            onSaveToSlot = onSaveToSlot,
            onLoadFromSlot = onLoadFromSlot,
            onStartNewGameInSlot = onStartNewGameInSlot,
            onDeleteSaveSlot = onDeleteSaveSlot,
            onQualityModeSelected = onQualityModeSelected,
            onRebuildCache = onRebuildCache,
            onDismiss = onCloseSettings
        )
    }
}

@Composable
private fun SettingsCornerButton(
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isOpen) OrbeColors.PanelSurfaceSolid else OrbeColors.IosGlassSurface,
        border = BorderStroke(
            1.dp,
            if (isOpen) OrbeColors.AccentGold.copy(alpha = 0.85f)
            else OrbeColors.IosGlassHairline
        ),
        shadowElevation = if (isOpen) 10.dp else 6.dp,
        modifier = modifier
            .size(48.dp)
            .testTag("settings_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.cd_open_settings),
                tint = if (isOpen) OrbeColors.AccentGold else OrbeColors.TextMeta,
                modifier = Modifier.size(21.dp)
            )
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
        border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline)
    ) {
        Text(
            text = geoText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = OrbeColors.TextSecondary,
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
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
        shadowElevation = 6.dp,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Compact ZERO-SCROLL iOS frosted-glass Nation Dossier Card displayed when tapping any country
 * on the live world map. Uses 4 evenly spaced tabs (Geral | Economia | Diplomacia | Relevo)
 * and horizontal pagination inside Diplomacia so the user never scrolls vertically.
 */
@Composable
private fun ForeignCountryDossierCard(
    country: Country,
    gameStateFlow: StateFlow<GameState>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onAssumeGovernment: () -> Unit,
    onSelectCountry: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onClose: () -> Unit
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val reliefRevision by reliefAtlasRevisionFlow.collectAsStateWithLifecycle()
    val countrySim = gameState.countries[country.id]
    val isPlayer = countrySim?.isPlayerCountry == true
    var activeTab by remember(country.id) { mutableStateOf(CountryCardTab.GENERAL) }
    var showSwitchGovConfirm by remember(country.id) { mutableStateOf(false) }
    val reliefProfile = remember(country.id, reliefRevision) { getReliefProfile(country.id) }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(
            1.dp,
            if (isPlayer) OrbeColors.AccentGold.copy(alpha = 0.78f) else OrbeColors.IosGlassHairline
        ),
        shadowElevation = 14.dp,
        modifier = Modifier.testTag("country_info_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            OrbeColors.AccentGold.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val code = country.iso2.ifEmpty { country.id }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.20f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = OrbeColors.AccentGold
                        )
                    }
                    Column {
                        Text(
                            text = country.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (country.capital.isNotEmpty()) {
                            Text(
                                text = "${country.capital} · ${country.continent}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("close_country_card_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // 4-Tab iOS Segmented Strip (fits cleanly without horizontal or vertical scroll)
            TacticalSubTabStrip(
                tabs = listOf(
                    stringResource(R.string.tab_country_general) to "tab_country_general",
                    stringResource(R.string.tab_country_economy) to "tab_country_economy",
                    stringResource(R.string.tab_country_diplomacy) to "tab_country_diplomacy",
                    stringResource(R.string.tab_country_relief) to "tab_country_relief"
                ),
                selectedIndex = activeTab.ordinal,
                onSelect = { idx -> activeTab = CountryCardTab.entries[idx] }
            )

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = { fadeIn(tween(150)).togetherWith(fadeOut(tween(120))) },
                label = "foreign_card_tab"
            ) { tab ->
                when (tab) {
                    CountryCardTab.GENERAL -> ForeignGeneralZeroScrollView(
                        country = country,
                        countrySim = countrySim,
                        isPlayer = isPlayer,
                        onAssumeClick = {
                            if (gameState.playerCountryId != null || gameState.tickCount > 0L) {
                                showSwitchGovConfirm = true
                            } else {
                                onAssumeGovernment()
                            }
                        }
                    )
                    CountryCardTab.ECONOMY -> ForeignEconomyZeroScrollView(countrySim = countrySim)
                    CountryCardTab.DIPLOMACY -> ForeignDiplomacyZeroScrollView(
                        countrySim = countrySim,
                        gameState = gameState,
                        onExecuteDecision = onExecutePresidentialDecision,
                        onSelectCountry = onSelectCountry
                    )
                    CountryCardTab.RELIEF -> ForeignReliefZeroScrollView(profile = reliefProfile)
                }
            }
        }
    }

    if (showSwitchGovConfirm) {
        SwitchGovernmentConfirmDialog(
            targetCountryName = country.name,
            currentCountryName = gameState.playerCountry?.displayName,
            onDismiss = { showSwitchGovConfirm = false },
            onConfirm = {
                showSwitchGovConfirm = false
                onAssumeGovernment()
            }
        )
    }
}

@Composable
private fun ForeignGeneralZeroScrollView(
    country: Country,
    countrySim: CountrySimState?,
    isPlayer: Boolean,
    onAssumeClick: () -> Unit
) {
    val livePop = countrySim?.populationState?.totalPopulation ?: country.pop
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = stringResource(R.string.label_population),
                value = GeoMath.formatPopulation(livePop),
                accent = OrbeColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.label_area),
                value = if (country.areaKm > 0L) "${GeoMath.formatAreaKm(country.areaKm)} km²" else "—",
                accent = OrbeColors.TextMeta,
                modifier = Modifier.weight(1f)
            )
        }
        if (countrySim != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.onboarding_metric_regime),
                    value = countrySim.government.governmentType.labelPt,
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1.3f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.gov_approval),
                    value = GovernmentConfig.formatIndex(countrySim.government.approvalRating),
                    accent = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(0.7f)
                )
            }
        }

        if (isPlayer) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OrbeColors.AccentEmerald.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, OrbeColors.AccentEmerald.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("player_government_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = null,
                        tint = OrbeColors.AccentEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.badge_your_government),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = OrbeColors.AccentEmerald
                    )
                }
            }
        } else {
            Surface(
                onClick = onAssumeClick,
                shape = RoundedCornerShape(12.dp),
                color = OrbeColors.ButtonSurface,
                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .testTag("assume_government_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalance,
                        contentDescription = null,
                        tint = OrbeColors.AccentGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_assume_government),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = OrbeColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ForeignEconomyZeroScrollView(countrySim: CountrySimState?) {
    if (countrySim == null) return
    val econ = countrySim.economy
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = stringResource(R.string.econ_gdp),
                value = EconomyConfig.formatOrbes(econ.gdp),
                subValue = EconomyConfig.formatPercent(econ.economicGrowthRate, signed = true),
                accent = if (econ.economicGrowthRate >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.econ_treasury),
                value = EconomyConfig.formatOrbes(econ.treasury),
                subValue = "${EconomyConfig.formatOrbes(econ.budgetBalance, signed = true)}/m",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = stringResource(R.string.econ_public_debt),
                value = EconomyConfig.formatOrbes(econ.publicDebt),
                subValue = String.format(Locale.US, "%.0f%% PIB", econ.debtToGdpRatio * 100.0),
                accent = if (econ.debtToGdpRatio <= 0.85) OrbeColors.TextPrimary else OrbeColors.IosCoral,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.econ_inflation),
                value = EconomyConfig.formatPercent(econ.inflationRate),
                subValue = "Imp. ${EconomyConfig.formatPercent(econ.taxRate)}",
                accent = if (econ.inflationRate <= 0.06) OrbeColors.TextPrimary else OrbeColors.IosCoral,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ForeignDiplomacyZeroScrollView(
    countrySim: CountrySimState?,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onSelectCountry: (String) -> Unit
) {
    if (countrySim == null) return
    val player = gameState.playerCountry
    val isBilateral = player != null && player.countryId != countrySim.countryId

    if (!isBilateral) {
        val treatiesCount = gameState.diplomacy.activeTreatiesFor(countrySim.countryId).size
        val embassiesCount = gameState.diplomacy.relations.values.count {
            it.involves(countrySim.countryId) && it.embassyEstablished
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = "Embaixadas",
                    value = "$embassiesCount",
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.diplo_active_treaties_title),
                    value = "$treatiesCount",
                    accent = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = stringResource(R.string.diplo_tap_foreign_hint),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                color = OrbeColors.TextSecondary
            )
        }
        return
    }

    var page by remember(countrySim.countryId) { mutableIntStateOf(0) }
    val rel = DiplomacySystem.getRelation(gameState.diplomacy, player!!.countryId, countrySim.countryId)
    val quotes = DiplomacySystem.computeActionQuotes(player, rel, gameState.calendar)
    val activeTreaties = gameState.diplomacy.activeTreatiesBetween(player.countryId, countrySim.countryId)
    val openProposals = gameState.diplomacy.openProposalsBetween(player.countryId, countrySim.countryId)
    val treatyOptions = remember { TreatyType.entries.toList() }
    val totalPages = 1 + ((treatyOptions.size + 1) / 2)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (page == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = "Status",
                    value = rel.status.labelPt,
                    subValue = if (rel.embassyEstablished) "Embaixada ativa" else "Sem embaixada",
                    accent = when (rel.status) {
                        DiplomaticStatus.ALLY, DiplomaticStatus.CORDIAL -> OrbeColors.AccentEmerald
                        DiplomaticStatus.HOSTILE, DiplomaticStatus.TENSE -> OrbeColors.IosCoral
                        else -> OrbeColors.AccentGold
                    },
                    modifier = Modifier.weight(1.2f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.diplo_their_view),
                    value = DiplomacyConfig.formatOpinion(rel.opinionToward(player.countryId)),
                    subValue = "Tensão ${rel.tension.roundToInt()}",
                    accent = OrbeColors.TextPrimary,
                    modifier = Modifier.weight(0.8f)
                )
            }

            if (!rel.embassyEstablished) {
                val canAfford = player.economy.treasury >= quotes.embassyCostMillions && rel.tension <= 85.0
                Surface(
                    onClick = {
                        if (canAfford) {
                            onExecuteDecision(
                                PresidentialDecisionRequest.BuildEmbassy(
                                    targetCountryId = countrySim.countryId,
                                    decisionKey = "emb_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                                )
                            )
                        }
                    },
                    enabled = canAfford,
                    shape = RoundedCornerShape(10.dp),
                    color = if (canAfford) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.IosWidgetTile,
                    border = BorderStroke(
                        1.dp,
                        if (canAfford) OrbeColors.AccentGold else OrbeColors.IosGlassHairline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .testTag("diplo_build_embassy_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text(
                            text = "${stringResource(R.string.diplo_build_embassy)} · ${EconomyConfig.formatOrbes(quotes.embassyCostMillions)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                            color = if (canAfford) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val canImprove = quotes.cooldownRemainingDays == 0 && player.economy.treasury >= quotes.improveRelationsCostMillions
                val canEase = quotes.cooldownRemainingDays == 0 && rel.tension > 1.0 && player.economy.treasury >= quotes.reduceTensionCostMillions
                Surface(
                    onClick = {
                        if (canImprove) {
                            onExecuteDecision(
                                PresidentialDecisionRequest.ImproveRelations(
                                    targetCountryId = countrySim.countryId,
                                    decisionKey = "imp_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                                )
                            )
                        }
                    },
                    enabled = canImprove,
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(1.dp, if (canImprove) OrbeColors.AccentEmerald.copy(alpha = 0.6f) else OrbeColors.IosGlassHairline),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("diplo_improve_relations_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                        Text(
                            text = stringResource(R.string.diplo_improve_relations),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = if (canImprove) OrbeColors.AccentEmerald else OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    onClick = {
                        if (canEase) {
                            onExecuteDecision(
                                PresidentialDecisionRequest.ReduceTension(
                                    targetCountryId = countrySim.countryId,
                                    decisionKey = "ten_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                                )
                            )
                        }
                    },
                    enabled = canEase,
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(1.dp, if (canEase) OrbeColors.AccentGold.copy(alpha = 0.6f) else OrbeColors.IosGlassHairline),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .testTag("diplo_reduce_tension_button")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                        Text(
                            text = stringResource(R.string.diplo_reduce_tension),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = if (canEase) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            val startIdx = (page - 1) * 2
            val pageTreaties = treatyOptions.drop(startIdx).take(2)
            pageTreaties.forEach { type ->
                val isActive = activeTreaties.any { it.type == type }
                val isOpen = openProposals.any { it.treatyType == type }
                val canPropose = rel.embassyEstablished && !isActive && !isOpen && rel.status != DiplomaticStatus.HOSTILE
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(
                        1.dp,
                        if (isActive) OrbeColors.AccentEmerald.copy(alpha = 0.65f) else OrbeColors.IosGlassHairline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = type.labelPt,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                color = if (isActive) OrbeColors.AccentEmerald else OrbeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (!rel.embassyEstablished) "Requer embaixada" else "${type.defaultDurationMonths} meses",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = OrbeColors.TextSecondary
                            )
                        }
                        Surface(
                            onClick = {
                                if (canPropose) {
                                    onExecuteDecision(
                                        PresidentialDecisionRequest.ProposeTreaty(
                                            targetCountryId = countrySim.countryId,
                                            treatyType = type,
                                            durationMonths = type.defaultDurationMonths,
                                            proposedPaymentMillions = 0.0,
                                            decisionKey = "prop_${player.countryId}_${countrySim.countryId}_${type.name}_${UUID.randomUUID().toString().take(6)}"
                                        )
                                    )
                                }
                            },
                            enabled = canPropose,
                            shape = RoundedCornerShape(8.dp),
                            color = if (canPropose) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (canPropose) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)) {
                                Text(
                                    text = when {
                                        isActive -> "Ativo"
                                        isOpen -> "Pendente"
                                        else -> "Propor"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = when {
                                        isActive -> OrbeColors.AccentEmerald
                                        canPropose -> OrbeColors.AccentGold
                                        else -> OrbeColors.TextSecondary
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        IosPagerBar(
            currentPage = page,
            totalPages = totalPages,
            onPageChange = { page = it },
            testTagPrefix = "foreign_diplo"
        )
    }
}

@Composable
private fun ForeignReliefZeroScrollView(profile: CountryReliefProfile?) {
    if (profile == null) {
        Text(
            text = stringResource(R.string.relief_loading),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
            color = OrbeColors.TextSecondary
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = stringResource(R.string.relief_min_alt),
                value = formatElevationCompact(profile.minElevationMeters),
                accent = OrbeColors.TextMeta,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.relief_mean_alt),
                value = formatElevationCompact(profile.meanElevationMeters),
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.relief_max_alt),
                value = formatElevationCompact(profile.maxElevationMeters),
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            IosCompactKpiTile(
                label = stringResource(R.string.relief_plains),
                value = "${profile.plainsPct}%",
                accent = OrbeColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.relief_plateaus),
                value = "${profile.plateausPct}%",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = stringResource(R.string.relief_mountains),
                value = "${profile.mountainsPct}%",
                accent = OrbeColors.TextMeta,
                modifier = Modifier.weight(1f)
            )
        }
        profile.highestPointLabel?.let { peak ->
            Text(
                text = "${stringResource(R.string.relief_highest_point)}: $peak",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
        border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subValue != null) {
                Text(
                    text = subValue,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatElevationCompact(meters: Int): String {
    val absM = abs(meters)
    val base = if (absM >= 1000) {
        "${absM / 1000}.${(absM % 1000).toString().padStart(3, '0')}m"
    } else {
        "${absM}m"
    }
    return if (meters < 0) "-$base" else base
}
