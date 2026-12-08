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
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.cache.CacheDiagnostics
import com.example.geo.Country
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class CountryCardTab {
    GENERAL,
    ECONOMY,
    GOVERNMENT,
    SOCIETY,
    TRADE,
    DIPLOMACY,
    RELIEF
}

/**
 * Minimalist translucent HUD for ORBE (no country search bar):
 * - Top-Left: sleek floating ORBE · Mundo pill + subtle background loading chip
 * - Top-Center: floating SimulationClockBar (Play/Pause · Date · Normal | 2x)
 * - Top-Right: discreet circular diagnostics/quality trigger (collapsed by default)
 * - Bottom-Left: isolated geo coordinates pill + floating circular zoom buttons (+ / −)
 * - Bottom-Right: compact 3-tab country card (Geral | Economia | Relevo)
 */
@Composable
fun MapHudOverlay(
    uiState: MapUiState,
    geoFlow: StateFlow<GeoReadout>,
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    gameStateFlow: StateFlow<GameState>,
    autosaveBadgeFlow: StateFlow<AutosaveBadgeState>,
    saveRecoveryNoticeFlow: StateFlow<SaveRecoveryNotice?>,
    decisionFeedbackFlow: StateFlow<PresidentialDecisionFeedback?>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onWorldReset: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCloseCard: () -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit,
    onDiagnosticsOpened: () -> Unit,
    onTogglePause: () -> Unit,
    onSetSpeed: (SimSpeed) -> Unit,
    onAssumeGovernment: (String) -> Unit,
    onOpenPlayerGovernment: () -> Unit,
    onSelectCountry: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onDismissDecisionFeedback: () -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    onDismissSaveNotice: () -> Unit,
    onStartFreshPreservingCorruptSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    var diagnosticsExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = uiState.selectedCountry != null || diagnosticsExpanded) {
        when {
            diagnosticsExpanded -> diagnosticsExpanded = false
            uiState.selectedCountry != null -> onCloseCard()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // TOP-LEFT: Minimalist floating ORBE · Mundo pill (no search bar clutter)
        Column(
            modifier = Modifier.align(Alignment.TopStart),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                onClick = onWorldReset,
                shape = RoundedCornerShape(24.dp),
                color = OrbeColors.PanelSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.85f)),
                shadowElevation = 5.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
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
                    Box(
                        modifier = Modifier
                            .size(width = 1.dp, height = 14.dp)
                            .background(OrbeColors.PanelBorder.copy(alpha = 0.7f))
                    )
                    Text(
                        text = stringResource(R.string.action_world),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1
                    )
                }
            }

            PlayerQuickGovernmentSlot(
                gameStateFlow = gameStateFlow,
                document = uiState.document,
                onClick = onOpenPlayerGovernment
            )

            AnimatedVisibility(
                visible = uiState.isLoadingFullMap,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = OrbeColors.PanelSurfaceSubtle,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.55f))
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
                    shape = RoundedCornerShape(18.dp),
                    color = OrbeColors.PanelSurfaceSubtle,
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
        }

        // TOP-CENTER: Floating sleek clock pill (Normal | 2x) + optional save recovery / decision feedback
        Column(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SimulationClockBar(
                gameStateFlow = gameStateFlow,
                autosaveBadgeFlow = autosaveBadgeFlow,
                onTogglePause = onTogglePause,
                onSetSpeed = onSetSpeed
            )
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

        // TOP-RIGHT: Discreet circular diagnostics/quality button (expands on tap)
        DiagnosticsControl(
            telemetryFlow = telemetryFlow,
            qualityMode = uiState.qualityMode,
            cacheDiagnostics = uiState.cacheDiagnostics,
            expanded = diagnosticsExpanded,
            onToggleExpanded = {
                val next = !diagnosticsExpanded
                diagnosticsExpanded = next
                if (next) onDiagnosticsOpened()
            },
            onQualityModeSelected = onQualityModeSelected,
            onRebuildCache = onRebuildCache,
            modifier = Modifier.align(Alignment.TopEnd)
        )

        // BOTTOM-LEFT: Isolated Geo Coordinates + floating circular Zoom controls (+ / −)
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GeoCoordsPill(geoFlow = geoFlow)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZoomControlButton(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.action_zoom_in),
                    onClick = onZoomIn,
                    testTag = "zoom_in_button"
                )
                ZoomControlButton(
                    icon = Icons.Filled.Remove,
                    contentDescription = stringResource(R.string.action_zoom_out),
                    onClick = onZoomOut,
                    testTag = "zoom_out_button"
                )
            }
        }

        // BOTTOM-RIGHT: Selected Country Info Card (Geral | Economia | Governo | Sociedade | Relevo)
        AnimatedVisibility(
            visible = uiState.selectedCountry != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .widthIn(min = 280.dp, max = 400.dp)
        ) {
            uiState.selectedCountry?.let { country ->
                CountryInfoCard(
                    country = country,
                    gameStateFlow = gameStateFlow,
                    reliefAtlasRevisionFlow = reliefAtlasRevisionFlow,
                    openGovernmentTabToken = uiState.openGovernmentTabToken,
                    getReliefProfile = getReliefProfile,
                    onAssumeGovernment = { onAssumeGovernment(country.id) },
                    onSelectCountry = onSelectCountry,
                    onExecutePresidentialDecision = onExecutePresidentialDecision,
                    onSetPlayerTaxRate = onSetPlayerTaxRate,
                    onClose = onCloseCard
                )
            }
        }

        // BOTTOM CENTER HINT (ultra-subtle, visible only when card is closed)
        AnimatedVisibility(
            visible = uiState.selectedCountry == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OrbeColors.PanelSurfaceSubtle.copy(alpha = 0.55f)
            ) {
                Text(
                    text = stringResource(R.string.map_hint),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                    color = OrbeColors.TextSecondary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PlayerQuickGovernmentSlot(
    gameStateFlow: StateFlow<GameState>,
    document: com.example.geo.WorldMapDocument?,
    onClick: () -> Unit
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val playerSim = gameState.playerCountry ?: return
    val code = remember(playerSim.countryId, document) {
        document?.countries?.firstOrNull { it.id == playerSim.countryId }?.iso2
            ?.takeIf { it.isNotBlank() }
            ?: playerSim.countryId
    }
    QuickGovernmentHudButton(
        countryCode = code,
        approvalRating = playerSim.government.approvalRating,
        activePoliciesCount = playerSim.government.activePolicies.size,
        onClick = onClick
    )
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
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.PanelSurfaceSubtle,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.55f))
    ) {
        Text(
            text = geoText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = OrbeColors.TextSecondary,
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 5.dp)
                .testTag("geo_coords_label")
        )
    }
}

@Composable
private fun DiagnosticsControl(
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    qualityMode: QualityMode,
    cacheDiagnostics: CacheDiagnostics,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            onClick = onToggleExpanded,
            shape = CircleShape,
            color = if (expanded) OrbeColors.PanelSurface else OrbeColors.PanelSurfaceSubtle,
            border = BorderStroke(
                1.dp,
                if (expanded) OrbeColors.AccentGold.copy(alpha = 0.78f)
                else OrbeColors.PanelBorder.copy(alpha = 0.72f)
            ),
            shadowElevation = if (expanded) 6.dp else 4.dp,
            modifier = Modifier
                .size(48.dp)
                .testTag("fps_telemetry_pill")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = stringResource(R.string.cd_toggle_fps),
                    tint = if (expanded) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            ExpandedDiagnosticsCard(
                telemetryFlow = telemetryFlow,
                qualityMode = qualityMode,
                cacheDiagnostics = cacheDiagnostics,
                onQualityModeSelected = onQualityModeSelected,
                onRebuildCache = onRebuildCache
            )
        }
    }
}

@Composable
private fun ExpandedDiagnosticsCard(
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    qualityMode: QualityMode,
    cacheDiagnostics: CacheDiagnostics,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit
) {
    val telemetry by telemetryFlow.collectAsStateWithLifecycle()
    val ratio = telemetry.fps.toFloat() / telemetry.refreshHz.coerceAtLeast(60).toFloat()
    val dotColor = when {
        ratio >= 0.88f -> OrbeColors.AccentEmerald
        ratio >= 0.60f -> OrbeColors.AccentGold
        else -> Color(0xFFE57373)
    }
    val activeProfileTag = when (telemetry.activeQualityLevel) {
        3 -> stringResource(R.string.quality_ultra)
        2 -> stringResource(R.string.quality_high)
        1 -> stringResource(R.string.quality_medium)
        else -> stringResource(R.string.quality_low)
    }
    val msText = String.format(Locale.US, "%.1f ms", telemetry.frameMs).replace(".", ",")
    val cacheMb = String.format(Locale.US, "%.1f MB", cacheDiagnostics.diskBytes / (1024f * 1024f)).replace(".", ",")
    val cacheStateLabel = stringResource(
        if (cacheDiagnostics.isWarmHit) R.string.cache_status_warm else R.string.cache_status_cold
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = "${telemetry.fps} FPS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = "· $msText · ${telemetry.refreshHz}Hz · $activeProfileTag",
                    style = MaterialTheme.typography.labelSmall,
                    color = OrbeColors.TextSecondary
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QualityChip(
                    label = stringResource(R.string.quality_low),
                    selected = qualityMode == QualityMode.LOW,
                    onClick = { onQualityModeSelected(QualityMode.LOW) },
                    testTag = "quality_mode_low"
                )
                QualityChip(
                    label = stringResource(R.string.quality_medium),
                    selected = qualityMode == QualityMode.MEDIUM,
                    onClick = { onQualityModeSelected(QualityMode.MEDIUM) },
                    testTag = "quality_mode_medium"
                )
                QualityChip(
                    label = stringResource(R.string.quality_high),
                    selected = qualityMode == QualityMode.HIGH,
                    onClick = { onQualityModeSelected(QualityMode.HIGH) },
                    testTag = "quality_mode_high"
                )
                QualityChip(
                    label = stringResource(R.string.quality_ultra),
                    selected = qualityMode == QualityMode.ULTRA,
                    onClick = { onQualityModeSelected(QualityMode.ULTRA) },
                    testTag = "quality_mode_ultra"
                )
            }

            if (cacheDiagnostics.activeTextureResolution.isNotEmpty() || cacheDiagnostics.totalCountries > 0) {
                val resPart = cacheDiagnostics.activeTextureResolution.ifEmpty { "—" }
                val sdfPart = if (cacheDiagnostics.coastSdfWidth > 0) " · SDF ${cacheDiagnostics.coastSdfWidth}" else ""
                val countriesPart = if (cacheDiagnostics.totalCountries > 0) {
                    " · ${cacheDiagnostics.validatedCountries}/${cacheDiagnostics.totalCountries} países"
                } else {
                    ""
                }
                val satPart = if (cacheDiagnostics.cachedSatelliteCapitals > 0) {
                    " · Satélite ${cacheDiagnostics.cachedSatelliteCapitals}"
                } else {
                    ""
                }
                val fallbackPart = if (cacheDiagnostics.fallbackActive) " · fallback" else ""
                Text(
                    text = "Textura $resPart$sdfPart$countriesPart$satPart$fallbackPart",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = if (cacheDiagnostics.fallbackActive) OrbeColors.AccentGold else OrbeColors.TextSecondary
                )
            }

            HorizontalDivider(
                modifier = Modifier.width(248.dp),
                color = OrbeColors.PanelBorder.copy(alpha = 0.45f)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "$cacheStateLabel · $cacheMb · HD ${cacheDiagnostics.ramTilesLoaded}/${cacheDiagnostics.ramTilesMax}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = OrbeColors.TextSecondary
                )
                Surface(
                    onClick = onRebuildCache,
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.InputSurface,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .testTag("rebuild_cache_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_rebuild_cache),
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(R.string.action_rebuild_cache),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = OrbeColors.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.InputSurface,
        border = BorderStroke(
            1.dp,
            if (selected) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.65f)
        ),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextPrimary
            )
        }
    }
}

@Composable
private fun ZoomControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.85f)),
        shadowElevation = 5.dp,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = OrbeColors.TextPrimary,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun CountryInfoCard(
    country: Country,
    gameStateFlow: StateFlow<GameState>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    openGovernmentTabToken: Long,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onAssumeGovernment: () -> Unit,
    onSelectCountry: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    onClose: () -> Unit
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val reliefRevision by reliefAtlasRevisionFlow.collectAsStateWithLifecycle()
    val countrySim = gameState.countries[country.id]
    val isPlayer = countrySim?.isPlayerCountry == true
    var activeTab by remember(country.id) { mutableStateOf(CountryCardTab.GENERAL) }
    var lastHandledGovToken by remember { mutableStateOf(0L) }
    var showSwitchGovConfirm by remember(country.id) { mutableStateOf(false) }

    LaunchedEffect(openGovernmentTabToken, isPlayer) {
        if (openGovernmentTabToken > lastHandledGovToken && isPlayer) {
            lastHandledGovToken = openGovernmentTabToken
            activeTab = CountryCardTab.GOVERNMENT
        }
    }
    val reliefProfile = remember(country.id, reliefRevision) { getReliefProfile(country.id) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(
            1.dp,
            if (isPlayer) OrbeColors.AccentGold.copy(alpha = 0.78f)
            else OrbeColors.PanelBorder.copy(alpha = 0.85f)
        ),
        shadowElevation = 10.dp,
        modifier = Modifier.testTag("country_info_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val code = country.iso2.ifEmpty { country.id }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = OrbeColors.AccentGold
                        )
                    }
                    Text(
                        text = country.name,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 18.sp, lineHeight = 22.sp),
                        color = OrbeColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("close_country_card_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
                    )
                }
            }

            // Sleek scrollable 5-tab selector: Geral | Economia | Governo | Sociedade | Relevo
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_general),
                        selected = activeTab == CountryCardTab.GENERAL,
                        onClick = { activeTab = CountryCardTab.GENERAL },
                        testTag = "tab_country_general",
                        modifier = Modifier.widthIn(min = 58.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_economy),
                        selected = activeTab == CountryCardTab.ECONOMY,
                        onClick = { activeTab = CountryCardTab.ECONOMY },
                        testTag = "tab_country_economy",
                        modifier = Modifier.widthIn(min = 72.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_government),
                        selected = activeTab == CountryCardTab.GOVERNMENT,
                        onClick = { activeTab = CountryCardTab.GOVERNMENT },
                        testTag = "tab_country_government",
                        modifier = Modifier.widthIn(min = 68.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_society),
                        selected = activeTab == CountryCardTab.SOCIETY,
                        onClick = { activeTab = CountryCardTab.SOCIETY },
                        testTag = "tab_country_society",
                        modifier = Modifier.widthIn(min = 76.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_trade),
                        selected = activeTab == CountryCardTab.TRADE,
                        onClick = { activeTab = CountryCardTab.TRADE },
                        testTag = "tab_country_trade",
                        modifier = Modifier.widthIn(min = 74.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_diplomacy),
                        selected = activeTab == CountryCardTab.DIPLOMACY,
                        onClick = { activeTab = CountryCardTab.DIPLOMACY },
                        testTag = "tab_country_diplomacy",
                        modifier = Modifier.widthIn(min = 82.dp)
                    )
                    CountryTabChip(
                        label = stringResource(R.string.tab_country_relief),
                        selected = activeTab == CountryCardTab.RELIEF,
                        onClick = { activeTab = CountryCardTab.RELIEF },
                        testTag = "tab_country_relief",
                        modifier = Modifier.widthIn(min = 60.dp)
                    )
                }
            }

            when (activeTab) {
                CountryCardTab.GENERAL -> {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (country.continent.isNotEmpty()) {
                            MetaRow(
                                icon = Icons.Outlined.Explore,
                                label = null,
                                value = country.continent
                            )
                        }
                        if (country.capital.isNotEmpty()) {
                            MetaRow(
                                icon = Icons.Outlined.LocationCity,
                                label = stringResource(R.string.label_capital),
                                value = country.capital
                            )
                        }
                        val livePopulation = countrySim?.populationState?.totalPopulation ?: country.pop
                        MetaRow(
                            icon = Icons.Outlined.Groups,
                            label = stringResource(R.string.label_population),
                            value = GeoMath.formatPopulation(livePopulation)
                        )
                        if (country.areaKm > 0L) {
                            MetaRow(
                                icon = Icons.Outlined.Straighten,
                                label = stringResource(R.string.label_area),
                                value = "${GeoMath.formatAreaKm(country.areaKm)} km²"
                            )
                        }

                        if (isPlayer) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = OrbeColors.AccentGold.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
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
                                        tint = OrbeColors.AccentGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.badge_your_government),
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                        color = OrbeColors.AccentGold
                                    )
                                }
                            }
                        } else {
                            Surface(
                                onClick = {
                                    if (gameState.playerCountryId != null || gameState.tickCount > 0L) {
                                        showSwitchGovConfirm = true
                                    } else {
                                        onAssumeGovernment()
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = OrbeColors.ButtonSurface,
                                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("assume_government_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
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
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                        color = OrbeColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
                CountryCardTab.ECONOMY -> {
                    if (countrySim != null) {
                        CountryEconomyTab(
                            countrySim = countrySim,
                            onSetPlayerTaxRate = onSetPlayerTaxRate
                        )
                    }
                }
                CountryCardTab.GOVERNMENT -> {
                    if (countrySim != null) {
                        CountryGovernmentTab(
                            countrySim = countrySim,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                }
                CountryCardTab.SOCIETY -> {
                    if (countrySim != null) {
                        CountrySocietyTab(countrySim = countrySim)
                    }
                }
                CountryCardTab.TRADE -> {
                    if (countrySim != null) {
                        CountryTradeTab(
                            countrySim = countrySim,
                            worldMarket = gameState.worldMarket,
                            countriesById = gameState.countries,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                }
                CountryCardTab.DIPLOMACY -> {
                    if (countrySim != null) {
                        CountryDiplomacyTab(
                            countrySim = countrySim,
                            playerCountry = gameState.playerCountry,
                            diplomacy = gameState.diplomacy,
                            countriesById = gameState.countries,
                            currentDate = gameState.calendar,
                            onExecuteDecision = onExecutePresidentialDecision,
                            onSelectCountryOnMap = onSelectCountry
                        )
                    }
                }
                CountryCardTab.RELIEF -> {
                    CountryReliefTab(profile = reliefProfile)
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
private fun CountryTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) {
            BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.78f))
        } else {
            null
        },
        modifier = modifier
            .heightIn(min = 34.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MetaRow(
    icon: ImageVector,
    label: String?,
    value: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = OrbeColors.AccentGold.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
        val line = if (label != null) "$label  $value" else value
        Text(
            text = line,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = OrbeColors.TextMeta
        )
    }
}
