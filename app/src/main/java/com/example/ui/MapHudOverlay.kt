package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.simulation.ActionNotification
import com.example.simulation.ActionNotificationSystem
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SaveSlotSummary
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * High-Density Landscape-First Adaptive HUD Overlay for ORBE (v1.15):
 * - Consumes live [LocalHudMetrics] computed from real landscape viewport height/width × user scale.
 * - Top-Left: Ultra-slim single-row PresidentialHeaderBar.
 * - Top-Right: Matching compact circular Settings corner button.
 * - Right Floating Side Slot: All 7 Command Drawers (Governo, Fábricas, Energia, Impostos, ONU,
 *   Infraestrutura, Orçamentos) AND CountryQuickSwipePanel dock cleanly along the right edge
 *   strictly bounded between header and bottom medallions — keeping 60%+ of the interactive map free!
 * - Bottom-Center: 5 compact separated circular 3D metallic medallions.
 * - Bottom-Left: Scaled curved RadialQuickToolbar (Hold-Drag OR Tap) + discreet GeoCoordsPill.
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
    onToggleNotificationCenter: () -> Unit = {},
    onOpenNotificationCenter: (Int) -> Unit = {},
    onSelectNotificationCenterTab: (Int) -> Unit = {},
    onCloseNotificationCenter: () -> Unit = {},
    onMarkAllNotificationsRead: () -> Unit = {},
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
    val metrics = LocalHudMetrics.current
    val isOnboardingActive = gameState.playerCountryId == null && uiState.startupState.isReady
    val hasOtherOccupiedSlots = remember(saveSlots) {
        saveSlots.any { it.isOccupied && !it.isCorrupted }
    }
    val unreadNotifications = remember(gameState.notifications) {
        ActionNotificationSystem.unreadCount(gameState)
    }
    val activeMovements = remember(
        gameState.playerCountryId,
        gameState.calendar,
        gameState.diplomacy.activeMissions,
        gameState.diplomacy.relations,
        gameState.playerCountry?.development?.activeConstructions
    ) {
        ActionNotificationSystem.collectActiveMovements(gameState)
    }

    // Auto-pop sleek quick alert banner whenever a brand-new ActionNotification arrives
    var lastSeenTopNotifId by remember(gameState.matchId) {
        mutableStateOf(gameState.notifications.firstOrNull()?.id)
    }
    var quickAlertBanner by remember(gameState.matchId) {
        mutableStateOf<ActionNotification?>(null)
    }
    val newestNotif = gameState.notifications.firstOrNull()
    LaunchedEffect(newestNotif?.id) {
        val newest = newestNotif ?: return@LaunchedEffect
        if (newest.id != lastSeenTopNotifId) {
            lastSeenTopNotifId = newest.id
            if (!newest.isRead) {
                quickAlertBanner = newest
                delay(4600L)
                if (quickAlertBanner?.id == newest.id) {
                    quickAlertBanner = null
                }
            }
        }
    }

    BackHandler(
        enabled = !uiState.isSettingsOpen && (
            uiState.isPresidentProfileEditorOpen ||
                uiState.isNotificationCenterOpen ||
                uiState.activeHudModule != null ||
                uiState.selectedCountry != null
            )
    ) {
        when {
            uiState.isPresidentProfileEditorOpen -> onClosePresidentProfileEditor()
            uiState.isNotificationCenterOpen -> onCloseNotificationCenter()
            uiState.activeHudModule != null -> onSelectHudModule(null)
            uiState.selectedCountry != null -> onCloseCard()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = metrics.outerPadH, vertical = metrics.outerPadV)
        ) {
            // TOP-LEFT: Ultra-slim single-row Presidential Header Bar + Newspaper Button + Quick Alerts & Live Movements
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(end = metrics.headerEndClearance),
                verticalArrangement = Arrangement.spacedBy(3.5.dp)
            ) {
                if (!isOnboardingActive && gameState.playerCountryId != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        PresidentialHeaderBar(
                            gameStateFlow = gameStateFlow,
                            autosaveBadgeFlow = autosaveBadgeFlow,
                            document = uiState.document,
                            onProfileClick = onOpenPresidentProfileEditor,
                            onSetPlayMode = onSetPlayMode,
                            modifier = Modifier.widthIn(
                                max = (metrics.availableWidth - metrics.headerEndClearance - metrics.settingsTouchSize - 16.dp)
                                    .coerceAtLeast(280.dp)
                            )
                        )
                        GazetteHeaderButton(
                            unreadCount = unreadNotifications,
                            activeMovementCount = activeMovements.size,
                            isOpen = uiState.isNotificationCenterOpen,
                            onClick = onToggleNotificationCenter
                        )
                    }

                    QuickActionAlertBanner(
                        notification = quickAlertBanner,
                        onOpenCenter = {
                            quickAlertBanner = null
                            onOpenNotificationCenter(0)
                        },
                        onDismiss = { quickAlertBanner = null }
                    )

                    LiveMovementQuickStrip(
                        movements = activeMovements,
                        onOpenMovementsTab = { onOpenNotificationCenter(1) }
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(metrics.drawerCornerRadius),
                        color = OrbeColors.IosGlassSurface,
                        border = BorderStroke(0.9.dp, OrbeColors.IosGlassHairline),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .heightIn(min = metrics.headerHeight)
                            .iosPressClickable(pressedScale = 0.96f, onClick = onWorldReset)
                            .testTag("world_reset_button")
                    ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = stringResource(R.string.cd_world_reset),
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(metrics.iconSizeMedium)
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = metrics.drawerTitleSp,
                                letterSpacing = 1.6.sp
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
                    shape = RoundedCornerShape(12.dp),
                    color = OrbeColors.IosGlassSurface,
                    border = BorderStroke(0.8.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IosActivityIndicator(size = 11.dp, color = OrbeColors.AccentCyanBright)
                        Text(
                            text = stringResource(R.string.status_loading_natural_earth),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp),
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
                    shape = RoundedCornerShape(12.dp),
                    color = OrbeColors.IosGlassSurface,
                    border = BorderStroke(0.8.dp, iosLiquidGlassBorder(OrbeColors.AccentGold)),
                    modifier = Modifier.testTag("quality_switch_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IosActivityIndicator(size = 11.dp, color = OrbeColors.AccentGold)
                        Text(
                            text = uiState.qualitySwitchNote.ifEmpty { stringResource(R.string.status_baking_ultra_4k) },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp),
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

            Box(modifier = Modifier.widthIn(max = 310.dp)) {
                DecisionFeedbackSlot(
                    feedbackFlow = decisionFeedbackFlow,
                    onDismiss = onDismissDecisionFeedback
                )
            }
        }

        // TOP-RIGHT: Compact circular Settings button matching the landscape header height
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
            val playerSim = gameState.playerCountry

            // Discreet Geo Coordinates readout tucked cleanly above the bottom-left quarter-circle
            AnimatedVisibility(
                visible = uiState.activeHudModule == null && !uiState.isNotificationCenterOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = (metrics.quickAnchorVisualSize * 1.72f).coerceIn(54.dp, 74.dp) + 2.dp)
            ) {
                GeoCoordsPill(geoFlow = geoFlow)
            }

            // RIGHT FLOATING SIDE SLOT — COMMAND DRAWER (All 7 modules)
            AnimatedVisibility(
                visible = uiState.activeHudModule != null && !uiState.isNotificationCenterOpen && playerSim != null,
                enter = fadeIn(tween(150)) + slideInHorizontally(tween(190)) { it / 2 },
                exit = fadeOut(tween(130)) + slideOutHorizontally(tween(160)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        top = metrics.panelTopClearance,
                        bottom = metrics.panelBottomClearance
                    )
                    .width(metrics.sidePanelWidth)
                    .heightIn(max = metrics.sidePanelMaxHeight)
            ) {
                if (uiState.activeHudModule != null && playerSim != null) {
                    TacticalCommandDrawer(
                        module = uiState.activeHudModule,
                        playerSim = playerSim,
                        gameState = gameState,
                        onClose = { onSelectHudModule(null) },
                        onExecutePresidentialDecision = onExecutePresidentialDecision
                    )
                }
            }

            // RIGHT FLOATING SIDE SLOT — NOTIFICATION CENTER & LIVE MOVEMENTS ("JORNAL ORBE")
            AnimatedVisibility(
                visible = uiState.isNotificationCenterOpen && playerSim != null,
                enter = fadeIn(tween(150)) + slideInHorizontally(tween(190)) { it / 2 },
                exit = fadeOut(tween(130)) + slideOutHorizontally(tween(160)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        top = metrics.panelTopClearance,
                        bottom = metrics.panelBottomClearance
                    )
                    .width(metrics.sidePanelWidth)
                    .heightIn(max = metrics.sidePanelMaxHeight)
            ) {
                NotificationCenterDrawer(
                    notifications = gameState.notifications,
                    activeMovements = activeMovements,
                    selectedTab = uiState.notificationCenterTab,
                    onSelectTab = onSelectNotificationCenterTab,
                    onMarkAllRead = onMarkAllNotificationsRead,
                    onFocusCountry = { cid ->
                        onCloseNotificationCenter()
                        onSelectCountry(cid)
                    },
                    onClose = onCloseNotificationCenter
                )
            }

            // RIGHT FLOATING SIDE SLOT — COUNTRY QUICK SWIPE PANEL
            AnimatedVisibility(
                visible = uiState.selectedCountry != null && uiState.activeHudModule == null && !uiState.isNotificationCenterOpen,
                enter = fadeIn(tween(150)) + slideInHorizontally(tween(190)) { it / 2 },
                exit = fadeOut(tween(130)) + slideOutHorizontally(tween(160)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        top = metrics.panelTopClearance,
                        bottom = metrics.panelBottomClearance
                    )
                    .width(metrics.countryPanelWidth)
                    .heightIn(max = metrics.sidePanelMaxHeight)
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

            // BOTTOM-CENTER: 5 Compact Separated Circular 3D Metallic Medallions
            TacticalBottomMedallionRow(
                activeModule = uiState.activeHudModule,
                onSelectModule = onSelectHudModule,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

        // FLUSH BOTTOM-LEFT SCREEN CORNER: 90° Quarter-Circle Quick Access Menu (zero left/bottom gap!)
        if (!isOnboardingActive && gameState.playerCountryId != null) {
            RadialQuickToolbar(
                activeModule = uiState.activeHudModule,
                onSelectModule = { chosen ->
                    if (uiState.activeHudModule == chosen) {
                        onSelectHudModule(null)
                    } else {
                        onSelectHudModule(chosen)
                    }
                },
                modifier = Modifier.align(Alignment.BottomStart)
            )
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
    val metrics = LocalHudMetrics.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(metrics.settingsTouchSize)
    ) {
        Surface(
            shape = CircleShape,
            color = if (isOpen) OrbeColors.PanelSurfaceSolid else OrbeColors.IosGlassSurface,
            border = BorderStroke(
                0.9.dp,
                iosLiquidGlassBorder(
                    accent = if (isOpen) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                    intensity = if (isOpen) 1.25f else 0.95f
                )
            ),
            shadowElevation = if (isOpen) 10.dp else 5.dp,
            modifier = Modifier
                .size(metrics.settingsVisualSize)
                .iosPressClickable(pressedScale = 0.92f, onClick = onClick)
                .testTag("settings_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_open_settings),
                    tint = if (isOpen) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                    modifier = Modifier.size(metrics.iconSizeMedium)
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
    val metrics = LocalHudMetrics.current

    val geoText = if (geo.lat.isNaN() || geo.lon.isNaN()) {
        stringResource(R.string.geo_outside_map)
    } else {
        GeoMath.formatGeo(geo.lon, geo.lat)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(0.75.dp, OrbeColors.AccentCyan.copy(alpha = 0.34f))
    ) {
        Text(
            text = geoText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
            color = OrbeColors.TextMeta,
            modifier = Modifier
                .padding(horizontal = 7.dp, vertical = 2.5.dp)
                .testTag("geo_coords_label")
        )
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
    val metrics = LocalHudMetrics.current
    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = 0.75.dp,
            brush = Brush.linearGradient(
                listOf(
                    OrbeColors.AccentCyan.copy(alpha = 0.34f),
                    OrbeColors.IosGlassHairline.copy(alpha = 0.30f)
                )
            )
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalArrangement = Arrangement.spacedBy(0.5.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = metrics.kpiLabelSp,
                    lineHeight = (metrics.kpiLabelSp.value + 1.5f).sp
                ),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = metrics.kpiValueSp,
                    lineHeight = (metrics.kpiValueSp.value + 1.8f).sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subValue != null) {
                Text(
                    text = subValue,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.microSp,
                        lineHeight = (metrics.microSp.value + 1.2f).sp
                    ),
                    color = OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
