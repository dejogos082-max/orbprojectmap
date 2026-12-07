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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.cache.CacheDiagnostics
import com.example.geo.CatalogRow
import com.example.geo.Country
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class CountryCardTab {
    GENERAL,
    ECONOMY,
    RELIEF
}

/**
 * Refined premium translucent HUD for ORBE in landscape mode:
 * - Compact top-left translucent command bar (ORBE, search, Mundo)
 * - Discreet top-center simulation clock & speed pill (Stage 1)
 * - Discreet collapsed diagnostics/quality icon button in top-right by default
 * - Isolated geoFlow, telemetryFlow & gameStateFlow collection so dragging/FPS/ticks never recompose the HUD
 */
@Composable
fun MapHudOverlay(
    uiState: MapUiState,
    geoFlow: StateFlow<GeoReadout>,
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    gameStateFlow: StateFlow<GameState>,
    autosaveBadgeFlow: StateFlow<AutosaveBadgeState>,
    saveRecoveryNoticeFlow: StateFlow<SaveRecoveryNotice?>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onSearchQueryChanged: (String) -> Unit,
    onSearchResultPicked: (String) -> Unit,
    onWorldReset: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCloseCard: () -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit,
    onTogglePause: () -> Unit,
    onSetSpeed: (SimSpeed) -> Unit,
    onAssumeGovernment: (String) -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    onDismissSaveNotice: () -> Unit,
    onStartFreshPreservingCorruptSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var diagnosticsExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = uiState.searchQuery.isNotEmpty() || uiState.selectedCountry != null || diagnosticsExpanded) {
        when {
            uiState.searchQuery.isNotEmpty() -> {
                onSearchQueryChanged("")
                focusManager.clearFocus()
            }
            diagnosticsExpanded -> diagnosticsExpanded = false
            uiState.selectedCountry != null -> onCloseCard()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // TOP ROW: Non-overlapping adaptive layout (Command Bar | Clock Pill | Diagnostics)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            // TOP-LEFT: Compact translucent command bar + dropdown + subtle loading indicator
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(min = 240.dp, max = 380.dp)
            ) {
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = OrbeColors.PanelSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 17.sp,
                            letterSpacing = 1.6.sp
                        ),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 2.dp, end = 2.dp)
                    )

                    // Compact Search field (48dp touch height)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = OrbeColors.InputSurface,
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.cd_search_icon),
                                tint = OrbeColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (uiState.searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_placeholder),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                        color = OrbeColors.TextSecondary.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = uiState.searchQuery,
                                    onValueChange = onSearchQueryChanged,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.sp,
                                        color = OrbeColors.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(OrbeColors.AccentGold),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("search_input")
                                )
                            }
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        onSearchQueryChanged("")
                                        focusManager.clearFocus()
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .testTag("clear_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.action_clear_search),
                                        tint = OrbeColors.TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Mundo (World Reset) Button
                    Surface(
                        onClick = {
                            focusManager.clearFocus()
                            onWorldReset()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = OrbeColors.ButtonSurface,
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .testTag("world_reset_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = stringResource(R.string.cd_world_reset),
                                tint = OrbeColors.AccentGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.action_world),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                color = OrbeColors.TextPrimary
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.searchQuery.trim().isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                SearchResultsPanel(
                    results = uiState.searchResults,
                    onPick = { id ->
                        focusManager.clearFocus()
                        onSearchResultPicked(id)
                    },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .widthIn(min = 260.dp, max = 360.dp)
                )
            }

            AnimatedVisibility(
                visible = uiState.isLoadingFullMap && uiState.searchQuery.isEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    modifier = Modifier.padding(top = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = OrbeColors.PanelSurfaceSubtle,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = OrbeColors.AccentGold
                        )
                        Text(
                            text = stringResource(R.string.status_loading_natural_earth),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                }
            }
            }

            Spacer(Modifier.width(8.dp))

            // TOP-CENTER: Discreet Stage 1 Simulation Clock & Speed Pill + Save Recovery Notice
            Column(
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
            }

            Spacer(Modifier.width(8.dp))

            // TOP-RIGHT: Discreet collapsed FPS/Quality diagnostic button (expands on tap)
            DiagnosticsControl(
                telemetryFlow = telemetryFlow,
                qualityMode = uiState.qualityMode,
                cacheDiagnostics = uiState.cacheDiagnostics,
                expanded = diagnosticsExpanded,
                onToggleExpanded = { diagnosticsExpanded = !diagnosticsExpanded },
                onQualityModeSelected = onQualityModeSelected,
                onRebuildCache = onRebuildCache
            )
        }

        // BOTTOM-LEFT: Isolated Geo Coordinates + Zoom controls (+ / −)
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(7.dp)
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

        // BOTTOM-RIGHT: Selected Country Info Card with Geral | Economia | Relevo tabs
        AnimatedVisibility(
            visible = uiState.selectedCountry != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .widthIn(min = 280.dp, max = 385.dp)
        ) {
            uiState.selectedCountry?.let { country ->
                CountryInfoCard(
                    country = country,
                    gameStateFlow = gameStateFlow,
                    reliefAtlasRevisionFlow = reliefAtlasRevisionFlow,
                    getReliefProfile = getReliefProfile,
                    onAssumeGovernment = { onAssumeGovernment(country.id) },
                    onSetPlayerTaxRate = onSetPlayerTaxRate,
                    onClose = onCloseCard
                )
            }
        }

        // BOTTOM CENTER HINT (subtle, visible only when card is closed)
        AnimatedVisibility(
            visible = uiState.selectedCountry == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Text(
                text = stringResource(R.string.map_hint),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                color = OrbeColors.TextSecondary.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
        shape = RoundedCornerShape(9.dp),
        color = OrbeColors.PanelSurfaceSubtle,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.6f))
    ) {
        Text(
            text = geoText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = OrbeColors.TextSecondary,
            modifier = Modifier
                .padding(horizontal = 9.dp, vertical = 5.dp)
                .testTag("geo_coords_label")
        )
    }
}

/**
 * Discreet collapsed diagnostic icon by default so debug telemetry never dominates the map.
 * Tapping reveals real measured FPS, frame time (ms), refresh Hz, and quality profile controls.
 */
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
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            onClick = onToggleExpanded,
            shape = RoundedCornerShape(12.dp),
            color = if (expanded) OrbeColors.PanelSurface else OrbeColors.PanelSurfaceSubtle,
            border = BorderStroke(
                1.dp,
                if (expanded) OrbeColors.AccentGold.copy(alpha = 0.75f) else OrbeColors.PanelBorder.copy(alpha = 0.65f)
            ),
            shadowElevation = if (expanded) 5.dp else 2.dp,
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
        2 -> stringResource(R.string.quality_ultra)
        1 -> stringResource(R.string.quality_high)
        else -> stringResource(R.string.quality_performance)
    }
    val msText = String.format(Locale.US, "%.1f ms", telemetry.frameMs).replace(".", ",")
    val cacheMb = String.format(Locale.US, "%.1f MB", cacheDiagnostics.diskBytes / (1024f * 1024f)).replace(".", ",")
    val cacheStateLabel = stringResource(
        if (cacheDiagnostics.isWarmHit) R.string.cache_status_warm else R.string.cache_status_cold
    )

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                    label = stringResource(R.string.quality_auto),
                    selected = qualityMode == QualityMode.AUTO,
                    onClick = { onQualityModeSelected(QualityMode.AUTO) },
                    testTag = "quality_mode_auto"
                )
                QualityChip(
                    label = stringResource(R.string.quality_ultra),
                    selected = qualityMode == QualityMode.ULTRA,
                    onClick = { onQualityModeSelected(QualityMode.ULTRA) },
                    testTag = "quality_mode_ultra"
                )
                QualityChip(
                    label = stringResource(R.string.quality_high),
                    selected = qualityMode == QualityMode.HIGH,
                    onClick = { onQualityModeSelected(QualityMode.HIGH) },
                    testTag = "quality_mode_high"
                )
                QualityChip(
                    label = stringResource(R.string.quality_performance),
                    selected = qualityMode == QualityMode.PERFORMANCE,
                    onClick = { onQualityModeSelected(QualityMode.PERFORMANCE) },
                    testTag = "quality_mode_performance"
                )
            }

            HorizontalDivider(
                modifier = Modifier.width(236.dp),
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
                    shape = RoundedCornerShape(8.dp),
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
        shape = RoundedCornerShape(9.dp),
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
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 4.dp,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = OrbeColors.TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SearchResultsPanel(
    results: List<CatalogRow>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            if (results.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OrbeColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            } else {
                results.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPick(row.id) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("search_result_${row.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val badge = row.iso2.ifEmpty { row.id }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(OrbeColors.ButtonSurface)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = OrbeColors.AccentGold
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = OrbeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (row.continent.isNotEmpty()) {
                                Text(
                                    text = row.continent,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (idx < results.lastIndex) {
                        HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CountryInfoCard(
    country: Country,
    gameStateFlow: StateFlow<GameState>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onAssumeGovernment: () -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    onClose: () -> Unit
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val reliefRevision by reliefAtlasRevisionFlow.collectAsStateWithLifecycle()
    val countrySim = gameState.countries[country.id]
    val isPlayer = countrySim?.isPlayerCountry == true
    var activeTab by remember(country.id) { mutableStateOf(CountryCardTab.GENERAL) }
    val reliefProfile = remember(country.id, reliefRevision) { getReliefProfile(country.id) }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(
            1.dp,
            if (isPlayer) OrbeColors.AccentGold.copy(alpha = 0.75f) else OrbeColors.PanelBorder
        ),
        shadowElevation = 8.dp,
        modifier = Modifier.testTag("country_info_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            .clip(RoundedCornerShape(7.dp))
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
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                    )
                }
            }

            // Compact 3-tab selector: Geral | Economia | Relevo
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                CountryTabChip(
                    label = stringResource(R.string.tab_country_general),
                    selected = activeTab == CountryCardTab.GENERAL,
                    onClick = { activeTab = CountryCardTab.GENERAL },
                    testTag = "tab_country_general",
                    modifier = Modifier.weight(1f)
                )
                CountryTabChip(
                    label = stringResource(R.string.tab_country_economy),
                    selected = activeTab == CountryCardTab.ECONOMY,
                    onClick = { activeTab = CountryCardTab.ECONOMY },
                    testTag = "tab_country_economy",
                    modifier = Modifier.weight(1f)
                )
                CountryTabChip(
                    label = stringResource(R.string.tab_country_relief),
                    selected = activeTab == CountryCardTab.RELIEF,
                    onClick = { activeTab = CountryCardTab.RELIEF },
                    testTag = "tab_country_relief",
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.45f))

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
                        MetaRow(
                            icon = Icons.Outlined.Groups,
                            label = stringResource(R.string.label_population),
                            value = GeoMath.formatPopulation(country.pop)
                        )
                        if (country.areaKm > 0L) {
                            MetaRow(
                                icon = Icons.Outlined.Straighten,
                                label = stringResource(R.string.label_area),
                                value = "${GeoMath.formatAreaKm(country.areaKm)} km²"
                            )
                        }

                        // Stage 1: Neutral start -> player explicitly assumes government when ready
                        if (isPlayer) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OrbeColors.AccentGold.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .testTag("player_government_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                                onClick = onAssumeGovernment,
                                shape = RoundedCornerShape(10.dp),
                                color = OrbeColors.ButtonSurface,
                                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .heightIn(min = 44.dp)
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
                CountryCardTab.RELIEF -> {
                    CountryReliefTab(profile = reliefProfile)
                }
            }
        }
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
        shape = RoundedCornerShape(8.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.InputSurface,
        border = BorderStroke(
            1.dp,
            if (selected) OrbeColors.AccentGold.copy(alpha = 0.85f) else OrbeColors.PanelBorder.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .heightIn(min = 36.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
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
