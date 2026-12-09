package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.outlined.DisplaySettings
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.cache.CacheDiagnostics
import com.example.simulation.EconomyConfig
import com.example.simulation.SaveSlotSummary
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SlotConfirmKind {
    OVERWRITE_SAVE,
    NEW_GAME_OVERWRITE,
    DELETE_SLOT
}

private data class PendingSlotConfirmation(
    val slotIndex: Int,
    val kind: SlotConfirmKind
)

/**
 * ZERO-SCROLL iOS frosted-glass Settings & 5-Slot Save Manager modal dialog.
 * - Tab 1: Saves (5 Slots) paginated cleanly across 2 pages (Slots 1–3 | Slots 4–5)
 *   showing each slot's President portrait, President name, Country, Date & Treasury.
 * - Tab 2: Gráficos & Sistema — 4 quality tiers + compact 2×2 diagnostics widgets + Cache Rebuild.
 */
@Composable
fun SettingsAndSavesDialog(
    activeTab: SettingsSheetTab,
    activeSaveSlot: Int,
    hasActivePlayerCountry: Boolean,
    qualityMode: QualityMode,
    cacheDiagnostics: CacheDiagnostics,
    telemetryFlow: StateFlow<PerformanceTelemetry>,
    saveSlotsFlow: StateFlow<List<SaveSlotSummary>>,
    onSelectTab: (SettingsSheetTab) -> Unit,
    onSaveToSlot: (Int) -> Unit,
    onLoadFromSlot: (Int) -> Unit,
    onStartNewGameInSlot: (Int) -> Unit,
    onDeleteSaveSlot: (Int) -> Unit,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit,
    onDismiss: () -> Unit
) {
    val saveSlots by saveSlotsFlow.collectAsStateWithLifecycle()
    val telemetry by telemetryFlow.collectAsStateWithLifecycle()
    var pendingConfirm by remember { mutableStateOf<PendingSlotConfirmation?>(null) }
    var savesPage by remember(activeSaveSlot) {
        mutableIntStateOf(if (activeSaveSlot > 3) 1 else 0)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = OrbeColors.PanelSurfaceSolid,
            border = BorderStroke(1.1.dp, OrbeColors.AccentGold.copy(alpha = 0.70f)),
            shadowElevation = 22.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 540.dp)
                .testTag("settings_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                OrbeColors.AccentGold.copy(alpha = 0.08f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = null,
                                tint = OrbeColors.AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = OrbeColors.TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.settings_subtitle, activeSaveSlot),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = OrbeColors.AccentGold.copy(alpha = 0.9f)
                            )
                        }
                    }

                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("settings_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_close),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp)
                        )
                    }
                }

                // 2-Tab Selector: Saves (5 Slots) | Gráficos & Sistema
                TacticalSubTabStrip(
                    tabs = listOf(
                        stringResource(R.string.settings_tab_saves) to "settings_tab_saves",
                        stringResource(R.string.settings_tab_graphics) to "settings_tab_graphics"
                    ),
                    selectedIndex = if (activeTab == SettingsSheetTab.SAVES) 0 else 1,
                    onSelect = { idx ->
                        pendingConfirm = null
                        onSelectTab(if (idx == 0) SettingsSheetTab.SAVES else SettingsSheetTab.GRAPHICS)
                    }
                )

                if (activeTab == SettingsSheetTab.SAVES) {
                    val displaySlots = if (saveSlots.isNotEmpty()) {
                        saveSlots
                    } else {
                        (1..5).map { idx -> SaveSlotSummary(slotIndex = idx, isOccupied = false) }
                    }
                    val pageSlots = if (savesPage == 0) displaySlots.take(3) else displaySlots.drop(3).take(2)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pageSlots.forEach { summary ->
                            SaveSlotCard(
                                summary = summary,
                                isActiveSlot = summary.slotIndex == activeSaveSlot,
                                hasActivePlayerCountry = hasActivePlayerCountry,
                                pendingConfirm = pendingConfirm?.takeIf { it.slotIndex == summary.slotIndex },
                                onRequestSave = {
                                    if (summary.isOccupied && summary.slotIndex != activeSaveSlot) {
                                        pendingConfirm = PendingSlotConfirmation(
                                            summary.slotIndex,
                                            SlotConfirmKind.OVERWRITE_SAVE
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
                                        pendingConfirm = PendingSlotConfirmation(
                                            summary.slotIndex,
                                            SlotConfirmKind.NEW_GAME_OVERWRITE
                                        )
                                    } else {
                                        pendingConfirm = null
                                        onStartNewGameInSlot(summary.slotIndex)
                                    }
                                },
                                onRequestDelete = {
                                    pendingConfirm = PendingSlotConfirmation(
                                        summary.slotIndex,
                                        SlotConfirmKind.DELETE_SLOT
                                    )
                                },
                                onConfirmPending = { kind ->
                                    pendingConfirm = null
                                    when (kind) {
                                        SlotConfirmKind.OVERWRITE_SAVE -> onSaveToSlot(summary.slotIndex)
                                        SlotConfirmKind.NEW_GAME_OVERWRITE -> onStartNewGameInSlot(summary.slotIndex)
                                        SlotConfirmKind.DELETE_SLOT -> onDeleteSaveSlot(summary.slotIndex)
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
                } else {
                    GraphicsAndSystemTabContent(
                        qualityMode = qualityMode,
                        telemetry = telemetry,
                        cacheDiagnostics = cacheDiagnostics,
                        onQualityModeSelected = onQualityModeSelected,
                        onRebuildCache = {
                            onDismiss()
                            onRebuildCache()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveSlotCard(
    summary: SaveSlotSummary,
    isActiveSlot: Boolean,
    hasActivePlayerCountry: Boolean,
    pendingConfirm: PendingSlotConfirmation?,
    onRequestSave: () -> Unit,
    onLoad: () -> Unit,
    onRequestNewGame: () -> Unit,
    onRequestDelete: () -> Unit,
    onConfirmPending: (SlotConfirmKind) -> Unit,
    onCancelPending: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (isActiveSlot) 1.1.dp else 0.8.dp,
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
                .padding(horizontal = 11.dp, vertical = 9.dp),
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
                    if (summary.isOccupied && !summary.isCorrupted) {
                        Image(
                            painter = painterResource(
                                id = PresidentialAvatarCatalog.drawableFor(summary.presidentAvatarId)
                            ),
                            contentDescription = summary.presidentName ?: summary.countryName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .border(1.2.dp, OrbeColors.AccentGold.copy(alpha = 0.8f), CircleShape)
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isActiveSlot) OrbeColors.AccentGold.copy(alpha = 0.22f)
                                    else OrbeColors.InputSurface
                                )
                        ) {
                            Text(
                                text = "${summary.slotIndex}",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                color = if (isActiveSlot) OrbeColors.AccentGold else OrbeColors.TextSecondary
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                                fontSize = 12.5.sp,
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
                                    val ts = formatSlotTimestamp(summary.lastSavedAtEpochMs)
                                    if (ts.isNotEmpty()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(ts)
                                    }
                                }
                            }
                            if (metaLine.isNotEmpty()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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
                                    SlotConfirmKind.OVERWRITE_SAVE ->
                                        stringResource(R.string.slot_confirm_overwrite, summary.slotIndex)
                                    SlotConfirmKind.NEW_GAME_OVERWRITE ->
                                        stringResource(R.string.slot_confirm_new_game, summary.slotIndex)
                                    SlotConfirmKind.DELETE_SLOT ->
                                        stringResource(R.string.slot_confirm_delete, summary.slotIndex)
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                color = OrbeColors.TextPrimary,
                                maxLines = 2
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = onCancelPending,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.action_cancel),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp)
                                )
                            }
                            Button(
                                onClick = { onConfirmPending(pendingConfirm.kind) },
                                shape = RoundedCornerShape(9.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (pendingConfirm.kind == SlotConfirmKind.DELETE_SLOT) OrbeColors.IosCoral else OrbeColors.AccentGold,
                                    contentColor = Color(0xFF171206)
                                ),
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .testTag("slot_confirm_action_${summary.slotIndex}")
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
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SlotActionButton(
                        label = stringResource(R.string.slot_action_save),
                        icon = Icons.Filled.Save,
                        enabled = hasActivePlayerCountry,
                        accent = OrbeColors.AccentGold,
                        onClick = onRequestSave,
                        testTag = "slot_save_${summary.slotIndex}",
                        modifier = Modifier.weight(1f)
                    )
                    if (summary.isOccupied && !summary.isCorrupted) {
                        SlotActionButton(
                            label = stringResource(R.string.slot_action_load),
                            icon = Icons.Filled.FolderOpen,
                            enabled = true,
                            accent = OrbeColors.AccentEmerald,
                            onClick = onLoad,
                            testTag = "slot_load_${summary.slotIndex}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    SlotActionButton(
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
                                .size(38.dp)
                                .testTag("slot_delete_${summary.slotIndex}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.slot_action_delete),
                                    tint = OrbeColors.IosCoral,
                                    modifier = Modifier.size(16.dp)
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
private fun SlotActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
            .heightIn(min = 38.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) accent else OrbeColors.TextSecondary.copy(alpha = 0.45f),
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 10.8.sp),
                color = if (enabled) OrbeColors.TextPrimary else OrbeColors.TextSecondary.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GraphicsAndSystemTabContent(
    qualityMode: QualityMode,
    telemetry: PerformanceTelemetry,
    cacheDiagnostics: CacheDiagnostics,
    onQualityModeSelected: (QualityMode) -> Unit,
    onRebuildCache: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.DisplaySettings,
                contentDescription = null,
                tint = OrbeColors.AccentGold,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = stringResource(R.string.settings_graphics_quality_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = OrbeColors.TextPrimary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QualityTierChip(
                label = stringResource(R.string.quality_low),
                selected = qualityMode == QualityMode.LOW,
                onClick = { onQualityModeSelected(QualityMode.LOW) },
                testTag = "quality_low_button",
                modifier = Modifier.weight(1f)
            )
            QualityTierChip(
                label = stringResource(R.string.quality_medium),
                selected = qualityMode == QualityMode.MEDIUM,
                onClick = { onQualityModeSelected(QualityMode.MEDIUM) },
                testTag = "quality_medium_button",
                modifier = Modifier.weight(1f)
            )
            QualityTierChip(
                label = stringResource(R.string.quality_high),
                selected = qualityMode == QualityMode.HIGH,
                onClick = { onQualityModeSelected(QualityMode.HIGH) },
                testTag = "quality_high_button",
                modifier = Modifier.weight(1f)
            )
            QualityTierChip(
                label = stringResource(R.string.quality_ultra),
                selected = qualityMode == QualityMode.ULTRA,
                onClick = { onQualityModeSelected(QualityMode.ULTRA) },
                testTag = "quality_ultra_button",
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = stringResource(R.string.settings_ultra_note),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
            color = OrbeColors.TextSecondary
        )

        // 2×2 Live Diagnostics Widget Grid (ZERO vertical scroll)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Desempenho",
                value = "${telemetry.fps} FPS",
                subValue = "${String.format(Locale.US, "%.1f", telemetry.frameMs)}ms · ${telemetry.refreshHz}Hz",
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Textura ativa",
                value = cacheDiagnostics.activeTextureResolution.ifEmpty { "HD" },
                subValue = "${cacheDiagnostics.loadedLandmarks} capitais 3D",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Países validados",
                value = "${cacheDiagnostics.validatedCountries}/${cacheDiagnostics.totalCountries}",
                accent = OrbeColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Cache & RAM",
                value = "${cacheDiagnostics.ramTilesLoaded}/${cacheDiagnostics.ramTilesMax} tiles",
                subValue = "${String.format(Locale.US, "%.1f", cacheDiagnostics.diskBytes / (1024f * 1024f))} MB",
                accent = OrbeColors.TextMeta,
                modifier = Modifier.weight(1f)
            )
        }

        OutlinedButton(
            onClick = onRebuildCache,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.65f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbeColors.AccentGold),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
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
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp)
            )
        }
    }
}

@Composable
private fun QualityTierChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.24f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(
            1.dp,
            if (selected) OrbeColors.AccentGold else OrbeColors.IosGlassHairline.copy(alpha = 0.5f)
        ),
        modifier = modifier
            .heightIn(min = 42.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

private fun formatSlotTimestamp(epochMs: Long): String {
    return runCatching {
        SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(epochMs))
    }.getOrDefault("")
}
