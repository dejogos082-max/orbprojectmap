package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.cache.CacheDiagnostics
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.SaveSlotSummary
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SettingsSky = Color(0xFF7AB8F5)
private val SettingsAmber = Color(0xFFE6A24C)

private enum class SettingsSlotConfirmKind {
    OVERWRITE_SAVE,
    NEW_GAME_OVERWRITE,
    DELETE_SLOT
}

private data class SettingsPendingSlotConfirmation(
    val slotIndex: Int,
    val kind: SettingsSlotConfirmKind
)

/**
 * Dedicated full-screen iOS-style Settings Page (v1.9) — replaces the old floating modal dialog.
 * - Zero vertical scrolling across every view.
 * - Compact phones (< 640dp): Organized 2×2 iOS Widget Menu Hub transitioning smoothly into
 *   each subcategory (Saves & Campanhas, Gráficos & Mapa 4K, Desempenho & Motor, Perfil & Partida).
 * - Tablets / Landscape (>= 640dp): Canonical List-Detail layout with left category widget sidebar
 *   and right subcategory detail pane.
 * - Mounted over the live WorldMapCanvas so returning to the map is instant with zero camera loss.
 */
@Composable
fun SettingsScreen(
    activeSection: SettingsSection,
    activeSaveSlot: Int,
    qualityMode: QualityMode,
    hudScaleMode: HudScaleMode = HudScaleMode.AUTO,
    cacheDiagnostics: CacheDiagnostics,
    gameStateFlow: StateFlow<GameState>,
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    saveSlotsFlow: StateFlow<List<SaveSlotSummary>>,
    onSelectSection: (SettingsSection) -> Unit,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onStartNewGameInSlot: (Int) -> Unit,
    onDeleteSaveSlot: (Int) -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onHudScaleModeSelected: (HudScaleMode) -> Unit = {},
    onRebuildCache: () -> Unit,
    onUpdatePresidentProfile: (String, Int) -> Unit,
    onCenterOnPlayerCountry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val telemetry by telemetryFlow.collectAsStateWithLifecycle()
    val saveSlots by saveSlotsFlow.collectAsStateWithLifecycle()

    val occupiedSlotsCount = remember(saveSlots) {
        saveSlots.count { it.isOccupied && !it.isCorrupted }
    }
    val qualityLabel = when (qualityMode) {
        QualityMode.LOW -> stringResource(R.string.quality_low)
        QualityMode.MEDIUM -> stringResource(R.string.quality_medium)
        QualityMode.HIGH -> stringResource(R.string.quality_high)
        QualityMode.ULTRA -> stringResource(R.string.settings_quality_ultra_4k)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(OrbeColors.OceanClear)
            .background(
                Brush.verticalGradient(
                    listOf(
                        OrbeColors.PanelSurfaceSolid,
                        OrbeColors.OceanClear,
                        Color(0xFF06111F)
                    )
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("settings_full_screen")
    ) {
        val isWide = maxWidth >= 640.dp

        BackHandler(enabled = true) {
            if (!isWide && activeSection != SettingsSection.HUB) {
                onSelectSection(SettingsSection.HUB)
            } else {
                onClose()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .widthIn(max = 980.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Navigation Bar
            SettingsTopBar(
                activeSection = activeSection,
                isWide = isWide,
                activeSaveSlot = activeSaveSlot,
                qualityLabel = qualityLabel,
                onBackClick = {
                    if (!isWide && activeSection != SettingsSection.HUB) {
                        onSelectSection(SettingsSection.HUB)
                    } else {
                        onClose()
                    }
                }
            )

            if (isWide) {
                // Canonical List-Detail layout for Landscape Phones & Tablets
                val resolvedSection = if (activeSection == SettingsSection.HUB) {
                    SettingsSection.SAVES
                } else {
                    activeSection
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsSidebarMenu(
                        selectedSection = resolvedSection,
                        occupiedSlotsCount = occupiedSlotsCount,
                        activeSaveSlot = activeSaveSlot,
                        qualityLabel = qualityLabel,
                        telemetry = telemetry,
                        gameState = gameState,
                        onSelectSection = onSelectSection,
                        modifier = Modifier
                            .width(232.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                    )

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = OrbeColors.PanelSurface,
                        border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            SettingsSectionDetailContent(
                                section = resolvedSection,
                                activeSaveSlot = activeSaveSlot,
                                qualityMode = qualityMode,
                                hudScaleMode = hudScaleMode,
                                cacheDiagnostics = cacheDiagnostics,
                                gameState = gameState,
                                telemetry = telemetry,
                                saveSlots = saveSlots,
                                onSaveToSlot = onSaveToSlot,
                                onLoadFromSlot = onLoadFromSlot,
                                onStartNewGameInSlot = onStartNewGameInSlot,
                                onDeleteSaveSlot = onDeleteSaveSlot,
                                onQualityModeSelected = onQualityModeSelected,
                                onHudScaleModeSelected = onHudScaleModeSelected,
                                onRebuildCache = {
                                    onClose()
                                    onRebuildCache()
                                },
                                onUpdatePresidentProfile = onUpdatePresidentProfile,
                                onCenterOnPlayerCountry = {
                                    onClose()
                                    onCenterOnPlayerCountry()
                                },
                                onClose = onClose
                            )
                        }
                    }
                }
            } else {
                // Compact Handheld Layout: 2×2 Widget Hub -> Animated Subcategory Pages (ZERO scroll)
                AnimatedContent(
                    targetState = activeSection,
                    transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(130))) },
                    label = "settings_section_transition",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { section ->
                    if (section == SettingsSection.HUB) {
                        SettingsCompactHubGrid(
                            activeSaveSlot = activeSaveSlot,
                            occupiedSlotsCount = occupiedSlotsCount,
                            qualityLabel = qualityLabel,
                            cacheDiagnostics = cacheDiagnostics,
                            telemetry = telemetry,
                            gameState = gameState,
                            onSelectSection = onSelectSection
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            SettingsSectionDetailContent(
                                section = section,
                                activeSaveSlot = activeSaveSlot,
                                qualityMode = qualityMode,
                                hudScaleMode = hudScaleMode,
                                cacheDiagnostics = cacheDiagnostics,
                                gameState = gameState,
                                telemetry = telemetry,
                                saveSlots = saveSlots,
                                onSaveToSlot = onSaveToSlot,
                                onLoadFromSlot = onLoadFromSlot,
                                onStartNewGameInSlot = onStartNewGameInSlot,
                                onDeleteSaveSlot = onDeleteSaveSlot,
                                onQualityModeSelected = onQualityModeSelected,
                                onHudScaleModeSelected = onHudScaleModeSelected,
                                onRebuildCache = {
                                    onClose()
                                    onRebuildCache()
                                },
                                onUpdatePresidentProfile = onUpdatePresidentProfile,
                                onCenterOnPlayerCountry = {
                                    onClose()
                                    onCenterOnPlayerCountry()
                                },
                                onClose = onClose
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTopBar(
    activeSection: SettingsSection,
    isWide: Boolean,
    activeSaveSlot: Int,
    qualityLabel: String,
    onBackClick: () -> Unit
) {
    val isInSubSection = !isWide && activeSection != SettingsSection.HUB
    val titleText = if (isInSubSection) {
        sectionTitle(activeSection)
    } else {
        stringResource(R.string.settings_title)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            onClick = onBackClick,
            shape = RoundedCornerShape(14.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.60f)),
            modifier = Modifier
                .heightIn(min = 44.dp)
                .testTag(if (isInSubSection) "settings_back_to_menu_button" else "settings_back_to_map_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back_to_map),
                    tint = OrbeColors.AccentGold,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = if (isInSubSection) {
                        stringResource(R.string.settings_back_to_menu)
                    } else {
                        stringResource(R.string.settings_back_to_map)
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = OrbeColors.AccentGold
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${stringResource(R.string.slot_badge_short, activeSaveSlot)} · $qualityLabel",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.AccentGold.copy(alpha = 0.9f),
                maxLines = 1
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(OrbeColors.IosWidgetTile)
                .border(0.9.dp, OrbeColors.IosGlassHairline, CircleShape)
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = null,
                tint = OrbeColors.AccentGold,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun SettingsCompactHubGrid(
    activeSaveSlot: Int,
    occupiedSlotsCount: Int,
    qualityLabel: String,
    cacheDiagnostics: CacheDiagnostics,
    telemetry: PerformanceTelemetry,
    gameState: GameState,
    onSelectSection: (SettingsSection) -> Unit
) {
    val playerSim = gameState.playerCountry
    val presName = gameState.presidentName.ifBlank {
        playerSim?.government?.leaderName?.takeIf { it.isNotBlank() } ?: "Presidente"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_hub_grid"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Executive active-campaign summary widget
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(OrbeColors.AccentGold.copy(alpha = 0.12f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                if (playerSim != null) {
                    Image(
                        painter = painterResource(
                            id = PresidentialAvatarCatalog.drawableFor(gameState.presidentAvatarId)
                        ),
                        contentDescription = presName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(1.6.dp, OrbeColors.AccentGold, CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "$presName · ${playerSim.displayName}",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${gameState.calendar.formatPtBr()} · ${EconomyConfig.formatOrbes(playerSim.economy.treasury)} · ${stringResource(R.string.slot_badge_short, activeSaveSlot)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = OrbeColors.AccentGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = null,
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.settings_no_active_campaign_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.settings_no_active_campaign_desc),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Row 1: Saves & Campanhas | Gráficos & Mapa 4K
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsMenuWidgetCard(
                title = stringResource(R.string.settings_cat_saves),
                primaryValue = "$occupiedSlotsCount/5",
                subtitle = stringResource(R.string.settings_subtitle, activeSaveSlot),
                icon = Icons.Filled.Save,
                accent = OrbeColors.AccentGold,
                onClick = { onSelectSection(SettingsSection.SAVES) },
                testTag = "settings_widget_saves",
                modifier = Modifier.weight(1f)
            )
            SettingsMenuWidgetCard(
                title = stringResource(R.string.settings_cat_graphics),
                primaryValue = qualityLabel,
                subtitle = cacheDiagnostics.activeTextureResolution.ifEmpty { "Mapa HD" },
                icon = Icons.Filled.DisplaySettings,
                accent = OrbeColors.AccentEmerald,
                onClick = { onSelectSection(SettingsSection.GRAPHICS) },
                testTag = "settings_widget_graphics",
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Desempenho & Motor | Perfil & Partida
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsMenuWidgetCard(
                title = stringResource(R.string.settings_cat_performance),
                primaryValue = "${telemetry.fps} FPS",
                subtitle = "${cacheDiagnostics.loadedLandmarks} capitais 3D",
                icon = Icons.Filled.Speed,
                accent = SettingsSky,
                onClick = { onSelectSection(SettingsSection.PERFORMANCE) },
                testTag = "settings_widget_performance",
                modifier = Modifier.weight(1f)
            )
            SettingsMenuWidgetCard(
                title = stringResource(R.string.settings_cat_profile),
                primaryValue = if (playerSim != null) presName else "—",
                subtitle = playerSim?.displayName ?: stringResource(R.string.slot_no_country_selected),
                icon = Icons.Filled.Person,
                accent = SettingsAmber,
                onClick = { onSelectSection(SettingsSection.PROFILE) },
                testTag = "settings_widget_profile",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SettingsSidebarMenu(
    selectedSection: SettingsSection,
    occupiedSlotsCount: Int,
    activeSaveSlot: Int,
    qualityLabel: String,
    telemetry: PerformanceTelemetry,
    gameState: GameState,
    onSelectSection: (SettingsSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val playerSim = gameState.playerCountry
    Column(
        modifier = modifier.testTag("settings_sidebar_menu"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsSidebarTile(
            title = stringResource(R.string.settings_cat_saves),
            subtitle = "$occupiedSlotsCount/5 slots · Slot $activeSaveSlot",
            icon = Icons.Filled.Save,
            accent = OrbeColors.AccentGold,
            selected = selectedSection == SettingsSection.SAVES,
            onClick = { onSelectSection(SettingsSection.SAVES) },
            testTag = "settings_widget_saves"
        )
        SettingsSidebarTile(
            title = stringResource(R.string.settings_cat_graphics),
            subtitle = qualityLabel,
            icon = Icons.Filled.DisplaySettings,
            accent = OrbeColors.AccentEmerald,
            selected = selectedSection == SettingsSection.GRAPHICS,
            onClick = { onSelectSection(SettingsSection.GRAPHICS) },
            testTag = "settings_widget_graphics"
        )
        SettingsSidebarTile(
            title = stringResource(R.string.settings_cat_performance),
            subtitle = "${telemetry.fps} FPS · ${telemetry.refreshHz}Hz",
            icon = Icons.Filled.Speed,
            accent = SettingsSky,
            selected = selectedSection == SettingsSection.PERFORMANCE,
            onClick = { onSelectSection(SettingsSection.PERFORMANCE) },
            testTag = "settings_widget_performance"
        )
        SettingsSidebarTile(
            title = stringResource(R.string.settings_cat_profile),
            subtitle = playerSim?.displayName ?: stringResource(R.string.slot_no_country_selected),
            icon = Icons.Filled.Person,
            accent = SettingsAmber,
            selected = selectedSection == SettingsSection.PROFILE,
            onClick = { onSelectSection(SettingsSection.PROFILE) },
            testTag = "settings_widget_profile"
        )
    }
}

@Composable
private fun SettingsMenuWidgetCard(
    title: String,
    primaryValue: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shadowElevation = 5.dp,
        modifier = modifier
            .heightIn(min = 128.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.20f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = OrbeColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = primaryValue,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSidebarTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (selected) 1.2.dp else 0.85.dp,
            color = if (selected) accent.copy(alpha = 0.85f) else OrbeColors.IosGlassHairline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.22f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = if (selected) OrbeColors.TextPrimary else OrbeColors.TextMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (selected) accent else OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionDetailContent(
    section: SettingsSection,
    activeSaveSlot: Int,
    qualityMode: QualityMode,
    hudScaleMode: HudScaleMode,
    cacheDiagnostics: CacheDiagnostics,
    gameState: GameState,
    telemetry: PerformanceTelemetry,
    saveSlots: List<SaveSlotSummary>,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onStartNewGameInSlot: (Int) -> Unit,
    onDeleteSaveSlot: (Int) -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onHudScaleModeSelected: (HudScaleMode) -> Unit,
    onRebuildCache: () -> Unit,
    onUpdatePresidentProfile: (String, Int) -> Unit,
    onCenterOnPlayerCountry: () -> Unit,
    onClose: () -> Unit
) {
    when (section) {
        SettingsSection.SAVES, SettingsSection.HUB -> SettingsSavesSubcategory(
            activeSaveSlot = activeSaveSlot,
            hasActivePlayerCountry = gameState.playerCountryId != null,
            saveSlots = saveSlots,
            onSaveToSlot = onSaveToSlot,
            onLoadFromSlot = onLoadFromSlot,
            onStartNewGameInSlot = onStartNewGameInSlot,
            onDeleteSaveSlot = onDeleteSaveSlot
        )
        SettingsSection.GRAPHICS -> SettingsGraphicsSubcategory(
            qualityMode = qualityMode,
            hudScaleMode = hudScaleMode,
            cacheDiagnostics = cacheDiagnostics,
            onQualityModeSelected = onQualityModeSelected,
            onHudScaleModeSelected = onHudScaleModeSelected,
            onRebuildCache = onRebuildCache
        )
        SettingsSection.PERFORMANCE -> SettingsPerformanceSubcategory(
            telemetry = telemetry,
            cacheDiagnostics = cacheDiagnostics
        )
        SettingsSection.PROFILE -> SettingsProfileSubcategory(
            gameState = gameState,
            activeSaveSlot = activeSaveSlot,
            onUpdatePresidentProfile = onUpdatePresidentProfile,
            onCenterOnPlayerCountry = onCenterOnPlayerCountry,
            onBackToMap = onClose
        )
    }
}

// ---- Subcategory 1: Saves & Campanhas (5 Slots paginated 3 + 2, ZERO vertical scroll) ----

@Composable
private fun SettingsSavesSubcategory(
    activeSaveSlot: Int,
    hasActivePlayerCountry: Boolean,
    saveSlots: List<SaveSlotSummary>,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onStartNewGameInSlot: (Int) -> Unit,
    onDeleteSaveSlot: (Int) -> Unit
) {
    var pendingConfirm by remember { mutableStateOf<SettingsPendingSlotConfirmation?>(null) }
    var savesPage by remember(activeSaveSlot) {
        mutableIntStateOf(if (activeSaveSlot > 3) 1 else 0)
    }
    val displaySlots = if (saveSlots.isNotEmpty()) {
        saveSlots
    } else {
        (1..5).map { idx -> SaveSlotSummary(slotIndex = idx, isOccupied = false) }
    }
    val pageSlots = if (savesPage == 0) displaySlots.take(3) else displaySlots.drop(3).take(2)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_saves"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        pageSlots.forEach { summary ->
            SettingsSaveSlotCard(
                summary = summary,
                isActiveSlot = summary.slotIndex == activeSaveSlot,
                hasActivePlayerCountry = hasActivePlayerCountry,
                pendingConfirm = pendingConfirm?.takeIf { it.slotIndex == summary.slotIndex },
                onRequestSave = {
                    if (summary.isOccupied && summary.slotIndex != activeSaveSlot) {
                        pendingConfirm = SettingsPendingSlotConfirmation(
                            summary.slotIndex,
                            SettingsSlotConfirmKind.OVERWRITE_SAVE
                        )
                    } else {
                        pendingConfirm = null
                        onSaveToSlot(summary.slotIndex)
                    }
                },
                onLoad = {
                    pendingConfirm = null
                    onLoadFromSlot(summary.slotIndex)
                },
                onRequestNewGame = {
                    if (summary.isOccupied) {
                        pendingConfirm = SettingsPendingSlotConfirmation(
                            summary.slotIndex,
                            SettingsSlotConfirmKind.NEW_GAME_OVERWRITE
                        )
                    } else {
                        pendingConfirm = null
                        onStartNewGameInSlot(summary.slotIndex)
                    }
                },
                onRequestDelete = {
                    pendingConfirm = SettingsPendingSlotConfirmation(
                        summary.slotIndex,
                        SettingsSlotConfirmKind.DELETE_SLOT
                    )
                },
                onConfirmPending = { kind ->
                    pendingConfirm = null
                    when (kind) {
                        SettingsSlotConfirmKind.OVERWRITE_SAVE -> onSaveToSlot(summary.slotIndex)
                        SettingsSlotConfirmKind.NEW_GAME_OVERWRITE -> onStartNewGameInSlot(summary.slotIndex)
                        SettingsSlotConfirmKind.DELETE_SLOT -> onDeleteSaveSlot(summary.slotIndex)
                    }
                },
                onCancelPending = { pendingConfirm = null }
            )
        }

        IosPagerBar(
            currentPage = savesPage,
            totalPages = 2,
            onPageChange = {
                pendingConfirm = null
                savesPage = it
            },
            testTagPrefix = "settings_saves"
        )
    }
}

@Composable
private fun SettingsSaveSlotCard(
    summary: SaveSlotSummary,
    isActiveSlot: Boolean,
    hasActivePlayerCountry: Boolean,
    pendingConfirm: SettingsPendingSlotConfirmation?,
    onRequestSave: () -> Unit,
    onLoad: () -> Unit,
    onRequestNewGame: () -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmPending: (SettingsSlotConfirmKind) -> Unit,
    onCancelPending: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (isActiveSlot) 1.15.dp else 0.85.dp,
            color = when {
                summary.isCorrupted -> OrbeColors.IosCoral.copy(alpha = 0.7f)
                isActiveSlot -> OrbeColors.AccentGold.copy(alpha = 0.85f)
                else -> OrbeColors.IosGlassHairline.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("save_slot_card_${summary.slotIndex}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (summary.isOccupied && !summary.isCorrupted) {
                    Image(
                        painter = painterResource(
                            id = PresidentialAvatarCatalog.drawableFor(summary.presidentAvatarId)
                        ),
                        contentDescription = summary.presidentName ?: summary.countryName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .border(1.3.dp, OrbeColors.AccentGold.copy(alpha = 0.85f), CircleShape)
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                if (isActiveSlot) OrbeColors.AccentGold.copy(alpha = 0.22f)
                                else OrbeColors.InputSurface
                            )
                    ) {
                        Text(
                            text = "${summary.slotIndex}",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = if (isActiveSlot) OrbeColors.AccentGold else OrbeColors.TextSecondary
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.slot_label_numbered, summary.slotIndex),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (isActiveSlot) OrbeColors.AccentGold else OrbeColors.TextSecondary
                        )
                        if (isActiveSlot) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(OrbeColors.AccentEmerald.copy(alpha = 0.20f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.slot_active_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.AccentEmerald
                                )
                            }
                        }
                    }

                    val titleText = when {
                        summary.isCorrupted -> stringResource(R.string.slot_corrupted_label)
                        summary.isOccupied -> {
                            val pres = summary.presidentName?.takeIf { it.isNotBlank() }
                            val nation = summary.countryName ?: stringResource(R.string.slot_no_country_selected)
                            if (pres != null) "$pres · $nation" else nation
                        }
                        else -> stringResource(R.string.slot_empty_label)
                    }
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = when {
                            summary.isCorrupted -> OrbeColors.IosCoral
                            summary.isOccupied -> OrbeColors.TextPrimary
                            else -> OrbeColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (summary.isOccupied && !summary.isCorrupted) {
                        val metaLine = buildString {
                            summary.formattedDate?.let { append(it) }
                            summary.treasuryMillions?.let {
                                if (isNotEmpty()) append(" · ")
                                append(EconomyConfig.formatOrbes(it))
                            }
                            if (summary.lastSavedAtEpochMs > 0L) {
                                val ts = formatSettingsSlotTimestamp(summary.lastSavedAtEpochMs)
                                if (ts.isNotEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(ts)
                                }
                            }
                        }
                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (pendingConfirm != null) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = OrbeColors.IosCoral.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, OrbeColors.IosCoral.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = OrbeColors.IosCoral,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = when (pendingConfirm.kind) {
                                    SettingsSlotConfirmKind.OVERWRITE_SAVE ->
                                        stringResource(R.string.slot_confirm_overwrite, summary.slotIndex)
                                    SettingsSlotConfirmKind.NEW_GAME_OVERWRITE ->
                                        stringResource(R.string.slot_confirm_new_game, summary.slotIndex)
                                    SettingsSlotConfirmKind.DELETE_SLOT ->
                                        stringResource(R.string.slot_confirm_delete, summary.slotIndex)
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                color = OrbeColors.TextPrimary,
                                maxLines = 2
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IosTextActionButton(
                                onClick = onCancelPending,
                                contentColor = OrbeColors.TextSecondary,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 38.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.action_cancel),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp)
                                )
                            }
                            IosCapsuleButton(
                                onClick = { onConfirmPending(pendingConfirm.kind) },
                                shape = RoundedCornerShape(10.dp),
                                containerColor = if (pendingConfirm.kind == SettingsSlotConfirmKind.DELETE_SLOT) OrbeColors.IosCoral else OrbeColors.AccentGold,
                                contentColor = Color(0xFF171206),
                                minHeight = 36.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("slot_confirm_action_${summary.slotIndex}")
                            ) {
                                Text(
                                    text = stringResource(R.string.gov_decision_confirm),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsSlotActionButton(
                        label = stringResource(R.string.slot_action_save),
                        icon = Icons.Filled.Save,
                        enabled = hasActivePlayerCountry,
                        accent = OrbeColors.AccentGold,
                        onClick = onRequestSave,
                        testTag = "slot_save_${summary.slotIndex}",
                        modifier = Modifier.weight(1f)
                    )
                    if (summary.isOccupied && !summary.isCorrupted) {
                        SettingsSlotActionButton(
                            label = stringResource(R.string.slot_action_load),
                            icon = Icons.Filled.FolderOpen,
                            enabled = true,
                            accent = OrbeColors.AccentEmerald,
                            onClick = onLoad,
                            testTag = "slot_load_${summary.slotIndex}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    SettingsSlotActionButton(
                        label = stringResource(R.string.slot_action_new_game),
                        icon = Icons.Filled.AddCircleOutline,
                        enabled = true,
                        accent = OrbeColors.TextPrimary,
                        onClick = onRequestNewGame,
                        testTag = "slot_new_${summary.slotIndex}",
                        modifier = Modifier.weight(1f)
                    )
                    if (summary.isOccupied || summary.isCorrupted) {
                        Surface(
                            onClick = onRequestDelete,
                            shape = RoundedCornerShape(10.dp),
                            color = OrbeColors.IosCoral.copy(alpha = 0.14f),
                            border = BorderStroke(0.9.dp, OrbeColors.IosCoral.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("slot_delete_${summary.slotIndex}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.slot_action_delete),
                                    tint = OrbeColors.IosCoral,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSlotActionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) OrbeColors.InputSurface else OrbeColors.InputSurface.copy(alpha = 0.45f),
        border = BorderStroke(
            0.9.dp,
            if (enabled) accent.copy(alpha = 0.55f) else OrbeColors.PanelBorder.copy(alpha = 0.3f)
        ),
        modifier = modifier
            .heightIn(min = 40.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) accent else OrbeColors.TextSecondary.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                color = if (enabled) OrbeColors.TextPrimary else OrbeColors.TextSecondary.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---- Subcategory 2: Gráficos & Mapa 4K (2×2 visual quality widget cards + Cache Rebuild) ----

@Composable
private fun SettingsGraphicsSubcategory(
    qualityMode: QualityMode,
    hudScaleMode: HudScaleMode,
    cacheDiagnostics: CacheDiagnostics,
    onQualityModeSelected: (QualityMode) -> Unit,
    onHudScaleModeSelected: (HudScaleMode) -> Unit,
    onRebuildCache: () -> Unit
) {
    val metrics = LocalHudMetrics.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_graphics"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // ---- v1.15: Adaptive Landscape HUD Scale Selector ----
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.85.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright, 0.9f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_hud_scale_card")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DisplaySettings,
                            contentDescription = null,
                            tint = OrbeColors.AccentCyanBright,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_hud_scale_title),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary
                        )
                    }
                    Text(
                        text = "${metrics.availableWidth.value.toInt()}×${metrics.availableHeight.value.toInt()}dp · ${(metrics.scaleFactor * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = OrbeColors.AccentCyanBright
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HudScaleMode.entries.forEach { preset ->
                        val selected = preset == hudScaleMode
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) OrbeColors.AccentCyanBright.copy(alpha = 0.22f) else OrbeColors.OceanClear.copy(alpha = 0.55f),
                            border = BorderStroke(
                                width = if (selected) 1.25.dp else 0.75.dp,
                                color = if (selected) OrbeColors.AccentCyanBright else OrbeColors.IosGlassHairline.copy(alpha = 0.42f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .iosPressClickable(pressedScale = 0.96f) {
                                    onHudScaleModeSelected(preset)
                                }
                                .testTag("hud_scale_${preset.prefKey}_button")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = preset.labelPt,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) OrbeColors.AccentCyanBright else OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Text(
                    text = hudScaleMode.subtitlePt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.6.sp),
                    color = OrbeColors.TextSecondary
                )
            }
        }

        Text(
            text = stringResource(R.string.settings_graphics_quality_title),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.2.sp, fontWeight = FontWeight.Bold),
            color = OrbeColors.TextPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QualityWidgetCard(
                title = stringResource(R.string.quality_low),
                description = stringResource(R.string.settings_quality_low_desc),
                selected = qualityMode == QualityMode.LOW,
                accent = SettingsSky,
                onClick = { onQualityModeSelected(QualityMode.LOW) },
                testTag = "quality_low_button",
                modifier = Modifier.weight(1f)
            )
            QualityWidgetCard(
                title = stringResource(R.string.quality_medium),
                description = stringResource(R.string.settings_quality_medium_desc),
                selected = qualityMode == QualityMode.MEDIUM,
                accent = SettingsAmber,
                onClick = { onQualityModeSelected(QualityMode.MEDIUM) },
                testTag = "quality_medium_button",
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QualityWidgetCard(
                title = stringResource(R.string.quality_high),
                description = stringResource(R.string.settings_quality_high_desc),
                selected = qualityMode == QualityMode.HIGH,
                accent = OrbeColors.AccentEmerald,
                onClick = { onQualityModeSelected(QualityMode.HIGH) },
                testTag = "quality_high_button",
                modifier = Modifier.weight(1f)
            )
            QualityWidgetCard(
                title = stringResource(R.string.settings_quality_ultra_4k),
                description = stringResource(R.string.settings_quality_ultra_desc),
                selected = qualityMode == QualityMode.ULTRA,
                accent = OrbeColors.AccentGold,
                onClick = { onQualityModeSelected(QualityMode.ULTRA) },
                testTag = "quality_ultra_button",
                modifier = Modifier.weight(1f)
            )
        }

        Surface(
            shape = RoundedCornerShape(13.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.85.dp, OrbeColors.AccentGold.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_ultra_note),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.6.sp, lineHeight = 14.sp),
                    color = OrbeColors.TextMeta
                )
                Text(
                    text = "Textura ativa: ${cacheDiagnostics.activeTextureResolution.ifEmpty { "HD" }} · ${cacheDiagnostics.loadedLandmarks} capitais 3D",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                    color = OrbeColors.AccentGold
                )
            }
        }

        IosGlassButton(
            onClick = onRebuildCache,
            accent = OrbeColors.AccentGold,
            contentColor = OrbeColors.AccentGold,
            minHeight = 42.dp,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rebuild_cache_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.action_rebuild_cache),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.8.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun QualityWidgetCard(
    title: String,
    description: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (selected) 1.4.dp else 0.85.dp,
            color = if (selected) accent else OrbeColors.IosGlassHairline.copy(alpha = 0.48f)
        ),
        modifier = modifier
            .heightIn(min = 90.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = if (selected) accent else OrbeColors.TextPrimary
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.8.sp, lineHeight = 14.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---- Subcategory 3: Desempenho & Motor (2×2 live telemetry widgets) ----

@Composable
private fun SettingsPerformanceSubcategory(
    telemetry: PerformanceTelemetry,
    cacheDiagnostics: CacheDiagnostics
) {
    val diskMb = String.format(Locale.US, "%.1f MB", cacheDiagnostics.diskBytes / (1024f * 1024f))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_performance"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            SettingsMetricWidget(
                label = stringResource(R.string.settings_perf_framerate),
                value = "${telemetry.fps} FPS",
                subValue = "${String.format(Locale.US, "%.1f", telemetry.frameMs)} ms · ${telemetry.refreshHz} Hz",
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            SettingsMetricWidget(
                label = stringResource(R.string.settings_perf_texture),
                value = cacheDiagnostics.activeTextureResolution.ifEmpty { "HD" },
                subValue = "${cacheDiagnostics.loadedLandmarks} capitais 3D",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            SettingsMetricWidget(
                label = stringResource(R.string.settings_perf_countries),
                value = "${cacheDiagnostics.validatedCountries}/${cacheDiagnostics.totalCountries}",
                subValue = if (cacheDiagnostics.isWarmHit) {
                    stringResource(R.string.cache_status_warm)
                } else {
                    stringResource(R.string.cache_status_cold)
                },
                accent = SettingsSky,
                modifier = Modifier.weight(1f)
            )
            SettingsMetricWidget(
                label = stringResource(R.string.settings_perf_cache_ram),
                value = "${cacheDiagnostics.ramTilesLoaded}/${cacheDiagnostics.ramTilesMax} tiles",
                subValue = "$diskMb · ${cacheDiagnostics.lastInitMs} ms",
                accent = SettingsAmber,
                modifier = Modifier.weight(1f)
            )
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.85.dp, OrbeColors.AccentEmerald.copy(alpha = 0.40f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = OrbeColors.AccentEmerald,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_perf_engine_ready),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = "Coast SDF: ${cacheDiagnostics.coastSdfWidth}px · Pipeline gráfico 60–240 Hz ativo",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsMetricWidget(
    label: String,
    value: String,
    subValue: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.9.dp, accent.copy(alpha = 0.40f)),
        modifier = modifier.heightIn(min = 96.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.11f), Color.Transparent)
                    )
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextMeta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---- Subcategory 4: Perfil & Partida Atual (Portrait + Name Editor + Center on Country) ----

@Composable
private fun SettingsProfileSubcategory(
    gameState: GameState,
    activeSaveSlot: Int,
    onUpdatePresidentProfile: (String, Int) -> Unit,
    onCenterOnPlayerCountry: () -> Unit,
    onBackToMap: () -> Unit
) {
    val playerSim = gameState.playerCountry
    if (playerSim == null) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.9.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_section_profile")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.settings_no_active_campaign_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = stringResource(R.string.settings_profile_pick_country_hint),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = OrbeColors.TextSecondary
                )
                IosCapsuleButton(
                    onClick = onBackToMap,
                    containerColor = OrbeColors.AccentGold,
                    contentColor = Color(0xFF171206),
                    minHeight = 48.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.settings_back_to_map),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
        return
    }

    val currentName = gameState.presidentName.ifBlank { playerSim.government.leaderName ?: "" }
    var draftName by remember(currentName) { mutableStateOf(currentName) }
    var draftAvatarId by remember(gameState.presidentAvatarId) {
        mutableIntStateOf(gameState.presidentAvatarId.coerceIn(1, 4))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_profile"),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        // Active nation & date summary banner
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.9.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = PresidentialAvatarCatalog.drawableFor(draftAvatarId)),
                    contentDescription = draftName.ifBlank { playerSim.displayName },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, OrbeColors.AccentGold, CircleShape)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = playerSim.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = "${gameState.calendar.formatPtBr()} · ${EconomyConfig.formatOrbes(playerSim.economy.treasury)} · ${stringResource(R.string.slot_badge_short, activeSaveSlot)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = OrbeColors.AccentGold
                    )
                }
            }
        }

        // 4 Portraits horizontal selector
        Text(
            text = stringResource(R.string.onboarding_choose_portrait),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
            color = OrbeColors.TextMeta
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            PresidentialAvatarCatalog.options.forEach { option ->
                val selected = option.id == draftAvatarId
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { draftAvatarId = option.id }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("settings_profile_avatar_${option.id}")
                ) {
                    Image(
                        painter = painterResource(id = option.drawableRes),
                        contentDescription = option.labelPt,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) OrbeColors.AccentGold else OrbeColors.IosGlassHairline,
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = option.labelPt,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary
                    )
                }
            }
        }

        // President Name Input
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Badge,
                    contentDescription = null,
                    tint = OrbeColors.AccentGold,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (draftName.isEmpty()) {
                        Text(
                            text = stringResource(R.string.onboarding_president_name_hint),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                    BasicTextField(
                        value = draftName,
                        onValueChange = { if (it.length <= 28) draftName = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = OrbeColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(OrbeColors.AccentGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_profile_name_input")
                    )
                }
            }
        }

        // Actions: Center on Nation + Save Profile
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IosGlassButton(
                onClick = onCenterOnPlayerCountry,
                accent = OrbeColors.AccentEmerald,
                contentColor = OrbeColors.AccentEmerald,
                minHeight = 48.dp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_profile_center_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.settings_center_short),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                    maxLines = 1
                )
            }

            IosCapsuleButton(
                onClick = { onUpdatePresidentProfile(draftName, draftAvatarId) },
                containerColor = OrbeColors.AccentGold,
                contentColor = Color(0xFF171206),
                minHeight = 48.dp,
                modifier = Modifier
                    .weight(1.2f)
                    .testTag("settings_profile_save_button")
            ) {
                Text(
                    text = stringResource(R.string.settings_save_profile),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun sectionTitle(section: SettingsSection): String = when (section) {
    SettingsSection.HUB -> stringResource(R.string.settings_title)
    SettingsSection.SAVES -> stringResource(R.string.settings_cat_saves)
    SettingsSection.GRAPHICS -> stringResource(R.string.settings_cat_graphics)
    SettingsSection.PERFORMANCE -> stringResource(R.string.settings_cat_performance)
    SettingsSection.PROFILE -> stringResource(R.string.settings_cat_profile)
}

private fun formatSettingsSlotTimestamp(epochMs: Long): String {
    return runCatching {
        SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(epochMs))
    }.getOrDefault("")
}
