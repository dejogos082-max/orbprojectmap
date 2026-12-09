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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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

    BoxWithConstraints(modifier = modifier) {
        val isWide = maxWidth >= 560.dp
        val isUltraCompact = maxWidth < 330.dp

        Surface(
            shape = RoundedCornerShape(if (isUltraCompact) 16.dp else 18.dp),
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
            shadowElevation = 14.dp,
            modifier = Modifier
                .widthIn(max = if (isWide) 740.dp else 440.dp)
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
                if (isWide) {
                    // Fluid single-row Midnight-Glass Presidential Header for tablets & landscape
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        PresidentProfileChip(
                            avatarRes = avatarDrawable,
                            presidentName = presidentName,
                            countryLabel = "$countryCode · ${playerSim.displayName}",
                            compact = false,
                            onClick = onProfileClick,
                            modifier = Modifier.widthIn(max = 195.dp)
                        )

                        HeaderVerticalHairline()

                        HeaderMetricPill(
                            icon = Icons.Filled.ThumbUp,
                            label = stringResource(R.string.header_approval_short),
                            value = "${approval.roundToInt()}%",
                            accent = approvalColor,
                            compact = false,
                            testTag = "header_approval_badge"
                        )

                        HeaderMetricPill(
                            icon = Icons.Filled.AccountBalanceWallet,
                            label = stringResource(R.string.econ_treasury),
                            value = treasuryFormatted,
                            accent = OrbeColors.AccentGold,
                            compact = false,
                            testTag = "header_treasury_badge"
                        )

                        HeaderVerticalHairline()

                        HeaderDateChip(
                            dateText = dateFormatted,
                            autosaveBadge = autosaveBadge,
                            compact = false
                        )

                        HeaderTimeSegmentedControl(
                            isPaused = isPaused,
                            is1x = is1x,
                            is2x = is2x,
                            compact = false,
                            onPause = { onSetPlayMode(true, null) },
                            onPlay1x = { onSetPlayMode(false, SimSpeed.X1) },
                            onPlay2x = { onSetPlayMode(false, SimSpeed.X2) }
                        )
                    }
                } else {
                    // Adaptive 2-row Presidential Header for handheld portrait & ultra-compact phones
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (isUltraCompact) 6.dp else 8.dp,
                                vertical = if (isUltraCompact) 4.dp else 5.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (isUltraCompact) 3.5.dp else 4.5.dp)
                    ) {
                        // Row 1: President Profile + Approval + Treasury (zero clipping on 320-360dp widths)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isUltraCompact) 4.dp else 6.dp)
                        ) {
                            PresidentProfileChip(
                                avatarRes = avatarDrawable,
                                presidentName = presidentName,
                                countryLabel = if (isUltraCompact) countryCode else "$countryCode · ${playerSim.displayName}",
                                compact = isUltraCompact,
                                onClick = onProfileClick,
                                modifier = Modifier.weight(1f)
                            )

                            HeaderMetricPill(
                                icon = Icons.Filled.ThumbUp,
                                label = if (isUltraCompact) null else stringResource(R.string.header_approval_short),
                                value = "${approval.roundToInt()}%",
                                accent = approvalColor,
                                compact = isUltraCompact,
                                testTag = "header_approval_badge"
                            )

                            HeaderMetricPill(
                                icon = Icons.Filled.AccountBalanceWallet,
                                label = null,
                                value = treasuryFormatted,
                                accent = OrbeColors.AccentGold,
                                compact = isUltraCompact,
                                testTag = "header_treasury_badge"
                            )
                        }

                        HorizontalDivider(
                            thickness = 0.6.dp,
                            color = OrbeColors.IosGlassHairline.copy(alpha = 0.35f)
                        )

                        // Row 2: Live Date + Autosave Dot + Pause / 1x / 2x Segmented Pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            HeaderDateChip(
                                dateText = dateFormatted,
                                autosaveBadge = autosaveBadge,
                                compact = isUltraCompact
                            )

                            HeaderTimeSegmentedControl(
                                isPaused = isPaused,
                                is1x = is1x,
                                is2x = is2x,
                                compact = isUltraCompact,
                                onPause = { onSetPlayMode(true, null) },
                                onPlay1x = { onSetPlayMode(false, SimSpeed.X1) },
                                onPlay2x = { onSetPlayMode(false, SimSpeed.X2) }
                            )
                        }
                    }
                }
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
    val cdText = stringResource(R.string.cd_edit_president_profile)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = cdText,
                onClick = onClick
            )
            .semantics { contentDescription = cdText }
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .testTag("presidential_profile_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp)
    ) {
        Image(
            painter = painterResource(id = avatarRes),
            contentDescription = presidentName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(if (compact) 26.dp else 30.dp)
                .clip(CircleShape)
                .border(1.3.dp, OrbeColors.AccentGold, CircleShape)
        )
        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Text(
                text = presidentName,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = if (compact) 11.sp else 11.8.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = countryLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 8.8.sp else 9.2.sp,
                    lineHeight = 10.5.sp,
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
    Surface(
        shape = RoundedCornerShape(if (compact) 9.dp else 10.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.42f)),
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 6.dp,
                vertical = if (compact) 2.5.dp else 3.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(if (compact) 11.dp else 12.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                if (label != null) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.8.sp, lineHeight = 8.5.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (compact) 10.sp else 10.8.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 12.sp
                    ),
                    color = accent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun HeaderDateChip(
    dateText: String,
    autosaveBadge: AutosaveBadgeState,
    compact: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
        modifier = Modifier.padding(start = 2.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.CalendarMonth,
            contentDescription = null,
            tint = OrbeColors.AccentCyan.copy(alpha = 0.92f),
            modifier = Modifier.size(if (compact) 11.5.dp else 12.5.dp)
        )
        Text(
            text = dateText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp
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
                .size(5.dp)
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
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.50f))
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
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
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) activeColor.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(0.9.dp, activeColor.copy(alpha = 0.85f)) else null,
        modifier = Modifier
            .heightIn(min = if (compact) 26.dp else 28.dp)
            .widthIn(min = if (compact) 28.dp else 32.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 4.5.dp else 6.dp,
                vertical = 2.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) activeColor else OrbeColors.TextSecondary,
                modifier = Modifier.size(if (compact) 13.dp else 14.dp)
            )
            if (label != null) {
                Spacer(Modifier.width(1.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (compact) 9.sp else 9.5.sp,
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
            .size(width = 1.dp, height = 20.dp)
            .background(OrbeColors.IosGlassHairline.copy(alpha = 0.42f))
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
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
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
                OutlinedButton(
                    onClick = onCenterCountry,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OrbeColors.AccentEmerald.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbeColors.AccentEmerald),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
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
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbeColors.TextSecondary),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
                        )
                    }
                    Button(
                        onClick = { onSave(draftName, draftAvatarId) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrbeColors.AccentGold,
                            contentColor = Color(0xFF171206)
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .heightIn(min = 48.dp)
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
