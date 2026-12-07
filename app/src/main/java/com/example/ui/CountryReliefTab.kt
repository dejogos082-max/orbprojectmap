package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.R
import com.example.geo.CountryReliefProfile
import com.example.geo.ReliefDataConfidence
import com.example.ui.theme.OrbeColors
import java.util.Locale
import kotlin.math.abs

/**
 * Compact scrollable Stage 2.5 Physical Relief Atlas tab inside the selected country card.
 * Displays hypsometric statistics, 7-band altitude distribution, physical subregions,
 * transboundary landform continuity, and honest source/limitation metadata.
 */
@Composable
fun CountryReliefTab(
    profile: CountryReliefProfile?,
    modifier: Modifier = Modifier
) {
    if (profile == null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.relief_loading),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = OrbeColors.TextSecondary
            )
        }
        return
    }

    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 265.dp)
            .verticalScroll(scrollState)
            .testTag("country_relief_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Confidence & coordinate system badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val badgeBg = if (profile.confidence == ReliefDataConfidence.CURATED_REGIONAL) {
                OrbeColors.AccentEmerald.copy(alpha = 0.18f)
            } else {
                OrbeColors.AccentGold.copy(alpha = 0.16f)
            }
            val badgeText = if (profile.confidence == ReliefDataConfidence.CURATED_REGIONAL) {
                OrbeColors.AccentEmerald
            } else {
                OrbeColors.AccentGold
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeBg)
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = profile.confidence.badgePt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = badgeText
                )
            }
            Text(
                text = "WGS84 · 1:110m",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary
            )
        }

        // Elevation summary row (Min / Mean / Max)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AltitudeStatChip(
                label = stringResource(R.string.relief_min_alt),
                value = formatElevation(profile.minElevationMeters),
                modifier = Modifier.weight(1f)
            )
            AltitudeStatChip(
                label = stringResource(R.string.relief_mean_alt),
                value = formatElevation(profile.meanElevationMeters),
                modifier = Modifier.weight(1f)
            )
            AltitudeStatChip(
                label = stringResource(R.string.relief_max_alt),
                value = formatElevation(profile.maxElevationMeters),
                modifier = Modifier.weight(1f)
            )
        }

        profile.highestPointLabel?.let { peak ->
            Text(
                text = "${stringResource(R.string.relief_highest_point)}: $peak",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                color = OrbeColors.TextMeta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Macro landform shares (Plains / Plateaus / Mountains / Glacial)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            MacroFormBadge(stringResource(R.string.relief_plains), "${profile.plainsPct}%", Modifier.weight(1f))
            MacroFormBadge(stringResource(R.string.relief_plateaus), "${profile.plateausPct}%", Modifier.weight(1f))
            MacroFormBadge(stringResource(R.string.relief_mountains), "${profile.mountainsPct}%", Modifier.weight(1f))
            if (profile.glacialPct > 0) {
                MacroFormBadge(stringResource(R.string.relief_glacial), "${profile.glacialPct}%", Modifier.weight(1f))
            }
        }

        // 7-band hypsometric distribution bars
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.relief_bands_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    color = OrbeColors.TextPrimary
                )
                profile.altitudeBands.forEachIndexed { idx, band ->
                    val frac = (band.percentage / 100f).coerceIn(0f, 1f)
                    val barColor = hypsometricBarColor(idx)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = band.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextSecondary,
                            modifier = Modifier.width(66.dp)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(OrbeColors.PanelBorder.copy(alpha = 0.3f))
                        ) {
                            if (frac > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac.coerceAtLeast(0.03f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(barColor)
                                )
                            }
                        }
                        Text(
                            text = String.format(Locale.US, "%4.0f%%", band.percentage),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextMeta,
                            modifier = Modifier.width(34.dp)
                        )
                    }
                }
            }
        }

        // Physical Subregions
        if (profile.subregions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.relief_subregions_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    profile.subregions.forEachIndexed { idx, sub ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = sub.name,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                    color = OrbeColors.AccentGold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = sub.elevationBandLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = OrbeColors.TextSecondary
                                )
                            }
                            Text(
                                text = "${sub.relativeLocation} · ${sub.dominantForm.labelPt}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary
                            )
                            Text(
                                text = sub.description,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp, lineHeight = 14.5.sp),
                                color = OrbeColors.TextMeta
                            )
                        }
                        if (idx < profile.subregions.lastIndex) {
                            HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }

        // Transboundary Global Landforms
        if (profile.linkedLandforms.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.relief_landforms_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    profile.linkedLandforms.forEach { lf ->
                        Text(
                            text = "• ${lf.name} (${lf.orientation}) — ${lf.continuityNote}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.8.sp, lineHeight = 14.5.sp),
                            color = OrbeColors.TextMeta
                        )
                    }
                }
            }
        }

        // Transparent data source & limitations note
        Text(
            text = "${profile.dataSource}. ${profile.limitationsNote}",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp, lineHeight = 13.5.sp),
            color = OrbeColors.TextSecondary.copy(alpha = 0.78f)
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun AltitudeStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = OrbeColors.TextSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                color = OrbeColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MacroFormBadge(label: String, pct: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = OrbeColors.ButtonSurface.copy(alpha = 0.7f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = pct,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = OrbeColors.AccentGold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun hypsometricBarColor(bandIndex: Int): Color = when (bandIndex) {
    0 -> Color(0xFF4F93A8) // < 0 m depression
    1 -> Color(0xFF66A66D) // 0-200 m lowland
    2 -> Color(0xFF8DB368) // 200-500 m hills
    3 -> Color(0xFFC2B26B) // 500-1000 m plateau
    4 -> Color(0xFFC99159) // 1000-2000 m highland
    5 -> Color(0xFFB3745B) // 2000-3000 m alpine
    else -> Color(0xFFD6E2EA) // > 3000 m high peaks/snow
}

private fun formatElevation(meters: Int): String {
    val absM = abs(meters)
    val base = if (absM >= 1000) {
        "${absM / 1000}.${(absM % 1000).toString().padStart(3, '0')} m"
    } else {
        "$absM m"
    }
    return if (meters < 0) "-$base" else base
}
