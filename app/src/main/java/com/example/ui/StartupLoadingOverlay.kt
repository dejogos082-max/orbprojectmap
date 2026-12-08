package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.OrbeColors
import kotlin.math.roundToInt

/**
 * Refined game-style startup preparation overlay shown strictly during cold initialization
 * or cache rebuild. Displays honest stage-by-stage progress driven by real completed work.
 * Warm starts with valid persistent cache bypass this overlay for near-instant map entry.
 */
@Composable
fun StartupLoadingOverlay(
    startupState: StartupState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = startupState.showLoadingOverlay,
        enter = fadeIn(animationSpec = tween(160)),
        exit = fadeOut(animationSpec = tween(320)),
        modifier = modifier
    ) {
        val animatedProgress by animateFloatAsState(
            targetValue = startupState.progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 180),
            label = "startup_progress"
        )
        val pct = (startupState.progress.coerceIn(0f, 1f) * 100f).roundToInt()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF0E2942),
                            Color(0xFF071625),
                            Color(0xFF040D17)
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("startup_loading_overlay"),
            contentAlignment = Alignment.Center
        ) {
            // Subtle cartographic meridian rings behind the loading card
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val baseR = size.minDimension * 0.34f
                val ringColor = Color(0x16E0B15A)
                drawCircle(color = ringColor, radius = baseR, center = center, style = Stroke(width = 1.2f))
                drawCircle(color = ringColor, radius = baseR * 1.48f, center = center, style = Stroke(width = 1f))
                drawLine(
                    color = Color(0x10B2C7BE),
                    start = Offset(0f, center.y),
                    end = Offset(size.width, center.y),
                    strokeWidth = 1f
                )
                drawLine(
                    color = Color(0x10B2C7BE),
                    start = Offset(center.x, 0f),
                    end = Offset(center.x, size.height),
                    strokeWidth = 1f
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = OrbeColors.PanelSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(min = 300.dp, max = 440.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(OrbeColors.AccentGold.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = null,
                                tint = OrbeColors.AccentGold,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 22.sp,
                                    letterSpacing = 2.6.sp
                                ),
                                color = OrbeColors.TextPrimary
                            )
                            Text(
                                text = stringResource(
                                    if (startupState.isUltraTransition) {
                                        R.string.startup_subtitle_ultra
                                    } else {
                                        R.string.startup_subtitle
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    letterSpacing = 1.4.sp
                                ),
                                color = OrbeColors.AccentGold.copy(alpha = 0.88f)
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(startupState.stageResId),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = OrbeColors.TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("startup_stage_label")
                            )
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp
                                ),
                                color = OrbeColors.AccentGold
                            )
                        }

                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag("startup_progress_bar"),
                            color = OrbeColors.AccentGold,
                            trackColor = OrbeColors.InputSurface
                        )

                        if (startupState.detailNote.isNotEmpty()) {
                            Text(
                                text = startupState.detailNote,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = OrbeColors.TextSecondary
                            )
                        }
                    }

                    if (startupState.errorMessage != null) {
                        Text(
                            text = startupState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                            color = Color(0xFFE57373)
                        )
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OrbeColors.AccentGold,
                                contentColor = Color(0xFF071625)
                            ),
                            modifier = Modifier.testTag("startup_retry_button")
                        ) {
                            Text(text = stringResource(R.string.action_retry))
                        }
                    }
                }
            }
        }
    }
}
