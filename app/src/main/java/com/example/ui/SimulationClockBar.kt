package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SimSpeed
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow

/**
 * Minimalist translucent floating clock & speed pill (Normal / 2x).
 * Collects gameStateFlow & autosaveBadgeFlow locally so daily ticks never recompose the HUD.
 */
@Composable
fun SimulationClockBar(
    gameStateFlow: StateFlow<GameState>,
    autosaveBadgeFlow: StateFlow<AutosaveBadgeState>,
    onTogglePause: () -> Unit,
    onSetSpeed: (SimSpeed) -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val autosaveBadge by autosaveBadgeFlow.collectAsStateWithLifecycle()

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(
            1.dp,
            if (gameState.isPaused) OrbeColors.PanelBorder.copy(alpha = 0.85f)
            else OrbeColors.AccentGold.copy(alpha = 0.62f)
        ),
        shadowElevation = 6.dp,
        modifier = modifier.testTag("sim_clock_bar")
    ) {
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Circular Play / Pause button
            Surface(
                onClick = onTogglePause,
                shape = CircleShape,
                color = if (gameState.isPaused) {
                    OrbeColors.AccentGold.copy(alpha = 0.22f)
                } else {
                    OrbeColors.AccentEmerald.copy(alpha = 0.22f)
                },
                border = BorderStroke(
                    1.dp,
                    if (gameState.isPaused) OrbeColors.AccentGold.copy(alpha = 0.80f)
                    else OrbeColors.AccentEmerald.copy(alpha = 0.80f)
                ),
                modifier = Modifier
                    .size(40.dp)
                    .testTag("sim_play_pause_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (gameState.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = stringResource(
                            if (gameState.isPaused) R.string.cd_sim_play else R.string.cd_sim_pause
                        ),
                        tint = if (gameState.isPaused) OrbeColors.AccentGold else OrbeColors.AccentEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Date + crisp status line
            Column(
                modifier = Modifier.padding(end = 2.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = gameState.calendar.formatPtBr(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.4.sp
                    ),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.testTag("sim_date_label")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (gameState.isPaused) OrbeColors.AccentGold
                                else OrbeColors.AccentEmerald
                            )
                    )
                    Text(
                        text = if (gameState.isPaused) {
                            stringResource(R.string.sim_paused)
                        } else {
                            gameState.speed.label
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1
                    )
                    AutosaveMicroIndicator(autosaveBadge)
                }
            }

            // Clean segmented speed toggle: Normal | 2x
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SimSpeed.entries.forEach { sp ->
                        val selected = gameState.speed == sp
                        val tag = if (sp == SimSpeed.X1) "sim_speed_normal" else "sim_speed_2x"
                        Surface(
                            onClick = { onSetSpeed(sp) },
                            shape = RoundedCornerShape(15.dp),
                            color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.24f) else Color.Transparent,
                            border = if (selected) {
                                BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.78f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag(tag)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = sp.label,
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
                }
            }
        }
    }
}

@Composable
private fun AutosaveMicroIndicator(state: AutosaveBadgeState) {
    when (state) {
        AutosaveBadgeState.IDLE -> Unit
        AutosaveBadgeState.SAVING -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.testTag("sim_autosave_badge")
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(9.dp),
                    strokeWidth = 1.4.dp,
                    color = OrbeColors.AccentGold
                )
                Text(
                    text = stringResource(R.string.sim_autosave_saving),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary
                )
            }
        }
        AutosaveBadgeState.SAVED -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.testTag("sim_autosave_badge")
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = stringResource(R.string.sim_autosave_saved),
                    tint = OrbeColors.AccentEmerald.copy(alpha = 0.85f),
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = stringResource(R.string.sim_autosave_saved),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary.copy(alpha = 0.85f)
                )
            }
        }
        AutosaveBadgeState.ERROR -> {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = stringResource(R.string.sim_autosave_error),
                tint = Color(0xFFE57373),
                modifier = Modifier
                    .size(12.dp)
                    .testTag("sim_autosave_badge")
            )
        }
    }
}

/**
 * Non-blocking save recovery notice shown only when a backup was restored or an unreadable/newer
 * save file was detected on disk (preserving the user's file until they decide).
 */
@Composable
fun SaveRecoveryBanner(
    noticeFlow: StateFlow<SaveRecoveryNotice?>,
    onDismiss: () -> Unit,
    onStartFresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val notice by noticeFlow.collectAsStateWithLifecycle()

    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        notice?.let { n ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.PanelSurface,
                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.7f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .testTag("save_recovery_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = OrbeColors.AccentGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = n.message,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = OrbeColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (n.canStartFreshPreservingCorrupt || n.isFatalToActiveSave) {
                        TextButton(
                            onClick = onStartFresh,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.AccentGold),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("save_recovery_start_fresh_button")
                        ) {
                            Text(
                                text = stringResource(R.string.save_notice_start_fresh),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp)
                            )
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .testTag("save_recovery_dismiss_button")
                    ) {
                        Text(
                            text = stringResource(R.string.save_notice_dismiss),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp)
                        )
                    }
                }
            }
        }
    }
}
