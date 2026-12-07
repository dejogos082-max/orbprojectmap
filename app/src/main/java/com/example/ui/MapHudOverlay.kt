package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationCity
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.geo.CatalogRow
import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.ui.theme.OrbeColors

/**
 * Port of scripts/map_hud.gd:
 * - Top floating bar: ORBE brand, Buscar país input, Mundo reset button
 * - Search autocomplete dropdown (max 6 results, accent-folded pt-BR & EN matching)
 * - Bottom-left live geographic coordinates + zoom (+/-) controls
 * - Bottom-right / bottom country information card with Fechar button
 */
@Composable
fun MapHudOverlay(
    uiState: MapUiState,
    onSearchQueryChanged: (String) -> Unit,
    onSearchResultPicked: (String) -> Unit,
    onWorldReset: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCloseCard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    BackHandler(enabled = uiState.searchQuery.isNotEmpty() || uiState.selectedCountry != null) {
        if (uiState.searchQuery.isNotEmpty()) {
            onSearchQueryChanged("")
            focusManager.clearFocus()
        } else if (uiState.selectedCountry != null) {
            onCloseCard()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // TOP: Floating Search & Command Bar + Dropdown + Loading status pill
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .widthIn(max = 760.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OrbeColors.PanelSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.padding(end = 2.dp)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = OrbeColors.TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = stringResource(R.string.map_subtitle),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1
                        )
                    }

                    // Search box
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = OrbeColors.InputSurface,
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.7f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.cd_search_icon),
                                tint = OrbeColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (uiState.searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_placeholder),
                                        style = MaterialTheme.typography.bodyMedium,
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
                                        .size(36.dp)
                                        .testTag("clear_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.action_clear_search),
                                        tint = OrbeColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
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
                        shape = RoundedCornerShape(12.dp),
                        color = OrbeColors.ButtonSurface,
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("world_reset_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = stringResource(R.string.cd_world_reset),
                                tint = OrbeColors.AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.action_world),
                                style = MaterialTheme.typography.labelLarge,
                                color = OrbeColors.TextPrimary
                            )
                        }
                    }
                }
            }

            // Search Results Dropdown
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
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                )
            }

            // Subtle loading status while Natural Earth 1:110m upgrades in background
            AnimatedVisibility(
                visible = uiState.isLoadingFullMap && uiState.searchQuery.isEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = OrbeColors.PanelSurface,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = OrbeColors.AccentGold
                        )
                        Text(
                            text = stringResource(R.string.status_loading_natural_earth),
                            style = MaterialTheme.typography.labelSmall,
                            color = OrbeColors.TextSecondary
                        )
                    }
                }
            }
        }

        // BOTTOM-LEFT: Coordinates readout + Zoom controls (+ / −)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = if (uiState.selectedCountry != null) 210.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.hasGeoReading) {
                val geoText = if (uiState.geoLat.isNaN() || uiState.geoLon.isNaN()) {
                    stringResource(R.string.geo_outside_map)
                } else {
                    GeoMath.formatGeo(uiState.geoLon, uiState.geoLat)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.PanelSurface,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = geoText,
                        style = MaterialTheme.typography.labelSmall,
                        color = OrbeColors.TextSecondary,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("geo_coords_label")
                    )
                }
            }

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

        // BOTTOM-RIGHT: Selected Country Info Card
        AnimatedVisibility(
            visible = uiState.selectedCountry != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .fillMaxWidth()
                .widthIn(max = 360.dp)
        ) {
            uiState.selectedCountry?.let { country ->
                CountryInfoCard(
                    country = country,
                    onClose = onCloseCard
                )
            }
        }

        // BOTTOM CENTER HINT (visible when card is closed)
        AnimatedVisibility(
            visible = uiState.selectedCountry == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Text(
                text = stringResource(R.string.map_hint),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = OrbeColors.TextSecondary.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            if (results.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OrbeColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            } else {
                results.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPick(row.id) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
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
    onClose: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder),
        shadowElevation = 10.dp,
        modifier = Modifier.testTag("country_info_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = OrbeColors.AccentGold
                        )
                    }
                    Text(
                        text = country.name,
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 22.sp),
                        color = OrbeColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("close_country_card_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.55f))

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
            modifier = Modifier.size(16.dp)
        )
        val line = if (label != null) "$label  $value" else value
        Text(
            text = line,
            style = MaterialTheme.typography.bodyMedium,
            color = OrbeColors.TextMeta
        )
    }
}
