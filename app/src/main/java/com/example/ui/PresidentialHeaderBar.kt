package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.geo.WorldMapDocument
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * Unified iOS-style frosted dark-glass Presidential Header Bar (Top-Left / Top).
 * Replaces the old top-left app name pill and side Government button with:
 * - President circular portrait + President Name + Nation badge (tap to edit profile)
 * - Overall Presidential Approval rating (%)
 * - Treasury Money (OB$)
 * - Live Date (DD/MM/YYYY) + discreet autosave indicator dot
 * - Organized iOS segmented time controls: Pause (⏸), Play 1x (▶), Fast 2x (⏩)
 */
@Composable
fun PresidentialHeaderBar(
    gameStateFlow: StateFlow<GameState>,
    autosaveBadgeFlow: StateFlow<AutosaveBadgeState>,
    document: WorldMapDocument?,
    onProfileClick: () -> Unit,
    onSetPlayMode: (paused: Boolean, speed: SimSpeed?) -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val autosaveBadge by autosaveBadgeFlow.collectAsStateWithLifecycle()
    val playerSim = gameState.playerCountry ?: return

    val countryCode = remember(playerSim.countryId, document) {
        document?.countries?.firstOrNull { it.id == playerSim.countryId }?.iso2
            ?.takeIf { it.isNotBlank() }
            ?: playerSim.countryId
    }
    val presidentName = gameState.presidentName.ifBlank {
        playerSim.government.leaderName?.takeIf { it.isNotBlank() } ?: playerSim.government.leaderTitle
    }
    val avatarDrawable = PresidentialAvatarCatalog.drawableFor(gameState.presidentAvatarId)
    val approval = playerSim.government.approvalRating.coerceIn(0.0, 100.0)
    val approvalColor = when {
        approval >= 60.0 -> OrbeColors.AccentEmerald
        approval >= 42.0 -> OrbeColors.AccentGold
        else -> OrbeColors.IosCoral
    }
    val treasuryFormatted = EconomyConfig.formatOrbes(playerSim.economy.treasury)
    val dateFormatted = gameState.calendar.formatPtBr()

    val isPaused = gameState.isPaused
    val is1x = !gameState.isPaused && gameState.speed == SimSpeed.X1
    val is2x = !gameState.isPaused && gameState.speed == SimSpeed.X2

    val metrics = LocalHudMetrics.current
    val compactMode = metrics.isUltraDense || metrics.availableWidth < 760.dp

    Surface(
        shape = RoundedCornerShape(metrics.drawerCornerRadius),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright, intensity = 0.95f)),
        shadowElevation = 10.dp,
        modifier = modifier
            .heightIn(min = metrics.headerHeight)
            .widthIn(max = (metrics.availableWidth - metrics.headerEndClearance - metrics.outerPadH * 2).coerceAtLeast(320.dp))
            .testTag("presidential_header_bar")
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            OrbeColors.AccentCyan.copy(alpha = 0.11f),
                            OrbeColors.AccentGold.copy(alpha = 0.04f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            // Always single-row high-density landscape Presidential Header Bar
            Row(
                modifier = Modifier
                    .padding(
                        horizontal = if (compactMode) 6.dp else 8.dp,
                        vertical = if (compactMode) 2.5.dp else 3.5.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactMode) 4.5.dp else 6.5.dp)
            ) {
                PresidentProfileChip(
                    avatarRes = avatarDrawable,
                    presidentName = presidentName,
                    countryLabel = if (compactMode) countryCode else "$countryCode · ${playerSim.displayName}",
                    compact = compactMode,
                    onClick = onProfileClick,
                    modifier = Modifier.widthIn(max = if (compactMode) 132.dp else 172.dp)
                )

                HeaderVerticalHairline()

                HeaderMetricPill(
                    icon = Icons.Filled.ThumbUp,
                    label = null,
                    value = "${approval.roundToInt()}%",
                    accent = approvalColor,
                    compact = compactMode,
                    testTag = "header_approval_badge"
                )

                HeaderMetricPill(
                    icon = Icons.Filled.AccountBalanceWallet,
                    label = null,
                    value = treasuryFormatted,
                    accent = OrbeColors.AccentGold,
                    compact = compactMode,
                    testTag = "header_treasury_badge"
                )

                HeaderVerticalHairline()

                HeaderDateChip(
                    dateText = dateFormatted,
                    autosaveBadge = autosaveBadge,
                    compact = compactMode
                )

                HeaderTimeSegmentedControl(
                    isPaused = isPaused,
                    is1x = is1x,
                    is2x = is2x,
                    compact = compactMode,
                    onPause = { onSetPlayMode(true, null) },
                    onPlay1x = { onSetPlayMode(false, SimSpeed.X1) },
                    onPlay2x = { onSetPlayMode(false, SimSpeed.X2) }
                )
            }
        }
    }
}

@Composable
private fun PresidentProfileChip(
    avatarRes: Int,
    presidentName: String,
    countryLabel: String,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalHudMetrics.current
    val cdText = stringResource(R.string.cd_edit_president_profile)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .iosPressClickable(pressedScale = 0.96f, onClick = onClick)
            .semantics { contentDescription = cdText }
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .testTag("presidential_profile_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp)
    ) {
        Image(
            painter = painterResource(id = avatarRes),
            contentDescription = presidentName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(metrics.headerAvatarSize)
                .clip(CircleShape)
                .border(1.1.dp, OrbeColors.AccentGold, CircleShape)
        )
        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Text(
                text = presidentName,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = metrics.cardTitleSp,
                    lineHeight = (metrics.cardTitleSp.value + 1.5f).sp,
                    fontWeight = FontWeight.Bold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = countryLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = metrics.microSp,
                    lineHeight = (metrics.microSp.value + 1.2f).sp,
                    fontWeight = FontWeight.Medium
                ),
                color = OrbeColors.AccentCyanBright.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HeaderMetricPill(
    icon: ImageVector,
    label: String?,
    value: String,
    accent: Color,
    compact: Boolean,
    testTag: String
) {
    val metrics = LocalHudMetrics.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.7.dp, accent.copy(alpha = 0.40f)),
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 4.5.dp else 5.5.dp,
                vertical = if (compact) 2.dp else 2.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size((metrics.iconSizeSmall - 2.dp).coerceAtLeast(10.dp))
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (metrics.bodySp.value + 1.5f).sp
                ),
                color = accent,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HeaderDateChip(
    dateText: String,
    autosaveBadge: AutosaveBadgeState,
    compact: Boolean
) {
    val metrics = LocalHudMetrics.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
        modifier = Modifier.padding(start = 1.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.CalendarMonth,
            contentDescription = null,
            tint = OrbeColors.AccentCyan.copy(alpha = 0.90f),
            modifier = Modifier.size((metrics.iconSizeSmall - 2.dp).coerceAtLeast(10.dp))
        )
        Text(
            text = dateText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = metrics.bodySp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.15.sp
            ),
            color = OrbeColors.TextPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("sim_date_label")
        )
        val dotColor = when (autosaveBadge) {
            AutosaveBadgeState.SAVING -> OrbeColors.AccentGold
            AutosaveBadgeState.SAVED -> OrbeColors.AccentEmerald
            AutosaveBadgeState.ERROR -> OrbeColors.IosCoral
            AutosaveBadgeState.IDLE -> OrbeColors.TextSecondary.copy(alpha = 0.35f)
        }
        Box(
            modifier = Modifier
                .size(4.5.dp)
                .clip(CircleShape)
                .background(dotColor)
                .testTag("header_autosave_dot")
        )
    }
}

@Composable
private fun HeaderTimeSegmentedControl(
    isPaused: Boolean,
    is1x: Boolean,
    is2x: Boolean,
    compact: Boolean,
    onPause: () -> Unit,
    onPlay1x: () -> Unit,
    onPlay2x: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(0.7.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.48f))
    ) {
        Row(
            modifier = Modifier.padding(1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.5.dp)
        ) {
            TimeSegmentButton(
                icon = Icons.Filled.Pause,
                label = null,
                contentDescription = stringResource(R.string.cd_sim_pause),
                selected = isPaused,
                activeColor = OrbeColors.AccentGold,
                compact = compact,
                onClick = onPause,
                testTag = "header_btn_pause"
            )
            TimeSegmentButton(
                icon = Icons.Filled.PlayArrow,
                label = "1x",
                contentDescription = stringResource(R.string.cd_sim_speed_1x),
                selected = is1x,
                activeColor = OrbeColors.AccentCyanBright,
                compact = compact,
                onClick = onPlay1x,
                testTag = "header_btn_play_1x"
            )
            TimeSegmentButton(
                icon = Icons.Filled.FastForward,
                label = "2x",
                contentDescription = stringResource(R.string.cd_sim_speed_2x),
                selected = is2x,
                activeColor = OrbeColors.AccentEmerald,
                compact = compact,
                onClick = onPlay2x,
                testTag = "header_btn_play_2x"
            )
        }
    }
}

@Composable
private fun TimeSegmentButton(
    icon: ImageVector,
    label: String?,
    contentDescription: String,
    selected: Boolean,
    activeColor: Color,
    compact: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val metrics = LocalHudMetrics.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (selected) activeColor.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(0.8.dp, activeColor.copy(alpha = 0.85f)) else null,
        modifier = Modifier
            .heightIn(min = (metrics.headerHeight - 10.dp).coerceAtLeast(22.dp))
            .widthIn(min = if (compact) 24.dp else 28.dp)
            .iosPressClickable(pressedScale = 0.92f, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 3.5.dp else 5.dp,
                vertical = 1.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) activeColor else OrbeColors.TextSecondary,
                modifier = Modifier.size((metrics.iconSizeSmall - 1.dp).coerceAtLeast(11.dp))
            )
            if (label != null) {
                Spacer(Modifier.width(1.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.microSp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (selected) activeColor else OrbeColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun HeaderVerticalHairline() {
    Box(
        modifier = Modifier
            .size(width = 0.8.dp, height = 16.dp)
            .background(OrbeColors.IosGlassHairline.copy(alpha = 0.38f))
    )
}

/**
 * Compact zero-scroll iOS frosted-glass dialog to customize the President's portrait and name
 * or recenter the camera on the player's nation.
 */
@Composable
fun PresidentProfileEditorDialog(
    currentName: String,
    currentAvatarId: Int,
    nationName: String,
    onCenterCountry: () -> Unit,
    onSave: (name: String, avatarId: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var draftName by remember(currentName) { mutableStateOf(currentName) }
    var draftAvatarId by remember(currentAvatarId) { mutableIntStateOf(currentAvatarId.coerceIn(1, 4)) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = OrbeColors.PanelSurfaceSolid,
            border = BorderStroke(1.1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)),
            shadowElevation = 22.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .testTag("president_profile_editor_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                OrbeColors.AccentGold.copy(alpha = 0.10f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.profile_editor_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = nationName,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = OrbeColors.AccentGold
                        )
                    }
                    IosTextActionButton(
                        onClick = onDismiss,
                        contentColor = OrbeColors.TextSecondary,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("profile_editor_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 4 Presidential Portraits (single horizontal row, zero scroll)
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
                                .testTag("profile_editor_avatar_${option.id}")
                        ) {
                            Image(
                                painter = painterResource(id = option.drawableRes),
                                contentDescription = option.labelPt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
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

                // Name input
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
                                    .testTag("profile_editor_name_input")
                            )
                        }
                    }
                }

                // Recenter on Player Nation shortcut
                IosGlassButton(
                    onClick = onCenterCountry,
                    accent = OrbeColors.AccentEmerald,
                    contentColor = OrbeColors.AccentEmerald,
                    minHeight = 46.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_editor_center_country_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.profile_editor_center_country),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
                    )
                }

                // Actions: Cancel & Save
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IosGlassButton(
                        onClick = onDismiss,
                        contentColor = OrbeColors.TextSecondary,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
                        )
                    }
                    IosCapsuleButton(
                        onClick = { onSave(draftName, draftAvatarId) },
                        containerColor = OrbeColors.AccentGold,
                        contentColor = Color(0xFF171206),
                        minHeight = 48.dp,
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("profile_editor_save_button")
                    ) {
                        Text(
                            text = stringResource(R.string.slot_action_save),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
    }
}
