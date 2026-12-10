package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Factory
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.ActionNotification
import com.example.simulation.ActiveMovementSnapshot
import com.example.simulation.ActiveOperationKind
import com.example.simulation.DiplomaticMissionPhase
import com.example.simulation.DiplomaticTransportMode
import com.example.simulation.NotificationCategory
import com.example.simulation.NotificationOutcome
import com.example.ui.theme.OrbeColors

/**
 * Top-header Newspaper Notification Center button (ORBE v1.16):
 * Displays a crisp newspaper icon with a live unread badge counter and subtle cyan transit dot.
 */
@Composable
fun GazetteHeaderButton(
    unreadCount: Int,
    activeMovementCount: Int,
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalHudMetrics.current
    val cdText = stringResource(R.string.cd_open_notification_center)
    val accent = when {
        isOpen -> OrbeColors.AccentGold
        unreadCount > 0 -> OrbeColors.AccentGold
        activeMovementCount > 0 -> OrbeColors.AccentCyanBright
        else -> OrbeColors.TextMeta
    }

    val pulseTransition = rememberInfiniteTransition(label = "gazetteTransitPulse")
    val transitAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "transitDotAlpha"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(metrics.settingsTouchSize)
            .iosPressClickable(pressedScale = 0.90f, onClick = onClick)
            .semantics { contentDescription = cdText }
            .testTag("header_newspaper_button")
    ) {
        Surface(
            shape = CircleShape,
            color = if (isOpen) OrbeColors.PanelSurfaceSolid else OrbeColors.IosGlassSurface,
            border = BorderStroke(
                width = if (isOpen || unreadCount > 0) 1.25.dp else 0.85.dp,
                brush = iosLiquidGlassBorder(accent, intensity = if (isOpen) 1.3f else 0.95f)
            ),
            shadowElevation = if (isOpen) 10.dp else 6.dp,
            modifier = Modifier.size(metrics.settingsVisualSize)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.background(
                    if (isOpen) OrbeColors.AccentGold.copy(alpha = 0.16f) else Color.Transparent
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.Newspaper,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size((metrics.iconSizeMedium + 1.dp).coerceAtMost(20.dp))
                )
            }
        }

        // Unread numeric badge (top-right)
        if (unreadCount > 0) {
            val badgeText = if (unreadCount > 99) "99+" else unreadCount.toString()
            Surface(
                shape = CircleShape,
                color = OrbeColors.IosCoral,
                border = BorderStroke(0.8.dp, OrbeColors.PanelSurfaceSolid),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 1.dp, y = (-1).dp)
                    .testTag("header_newspaper_badge")
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 7.8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 9.sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        } else if (activeMovementCount > 0) {
            // Subtle luminous cyan dot when movements/constructions are active
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-1).dp, y = 2.dp)
                    .size(7.dp)
                    .alpha(transitAlpha)
                    .clip(CircleShape)
                    .background(OrbeColors.AccentCyanBright)
                    .border(0.8.dp, OrbeColors.PanelSurfaceSolid, CircleShape)
            )
        }
    }
}

/**
 * Compact top quick-alert banner shown briefly when a new ActionNotification arrives
 * (embassy completed, factory/plant finished, treaty accepted/rejected, UN vote, alert).
 */
@Composable
fun QuickActionAlertBanner(
    notification: ActionNotification?,
    onOpenCenter: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalHudMetrics.current
    AnimatedVisibility(
        visible = notification != null,
        enter = fadeIn(tween(170)) + expandVertically(tween(200)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(170)),
        modifier = modifier
    ) {
        val item = notification ?: return@AnimatedVisibility
        val accent = outcomeAccent(item.outcome)
        Surface(
            shape = RoundedCornerShape(metrics.cardCornerRadius),
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(0.95.dp, iosLiquidGlassBorder(accent, intensity = 1.15f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .widthIn(max = (metrics.sidePanelWidth + 24.dp).coerceAtMost(380.dp))
                .iosPressClickable(pressedScale = 0.97f, onClick = onOpenCenter)
                .testTag("quick_action_alert_banner")
        ) {
            Row(
                modifier = Modifier
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.16f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = outcomeIcon(item.outcome, item.category),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(metrics.iconSizeMedium)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.outcome.labelPt.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 7.4.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = accent
                        )
                        Text(
                            text = item.titlePt,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metrics.bodySp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (item.detailPt.isNotBlank()) {
                        Text(
                            text = item.detailPt,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metrics.microSp,
                                lineHeight = (metrics.microSp.value + 1.8f).sp
                            ),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .iosPressClickable(pressedScale = 0.88f, onClick = onDismiss)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = OrbeColors.TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

/**
 * Ultra-slim live movement quick strip displayed below the top header whenever the player
 * has active inter-country diplomatic transits or constructions running. Tapping opens
 * the Movements tab in the Newspaper Center.
 */
@Composable
fun LiveMovementQuickStrip(
    movements: List<ActiveMovementSnapshot>,
    onOpenMovementsTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalHudMetrics.current
    val lead = movements.firstOrNull()
    AnimatedVisibility(
        visible = lead != null,
        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(160)),
        modifier = modifier
    ) {
        val item = lead ?: return@AnimatedVisibility
        val accent = if (item.isInterCountryTransit) OrbeColors.AccentCyanBright else OrbeColors.AccentGold
        val extraCount = (movements.size - 1).coerceAtLeast(0)
        val etaShort = if (item.remainingDays == 1) "Falta 1d" else "Faltam ${item.remainingDays}d"
        val phaseShort = when (item.missionPhase) {
            DiplomaticMissionPhase.OUTBOUND -> "Ida · "
            DiplomaticMissionPhase.RETURNING -> "Retorno · "
            null -> ""
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(0.8.dp, iosLiquidGlassBorder(accent, intensity = 0.95f)),
            shadowElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = (metrics.sidePanelWidth + 16.dp).coerceAtMost(356.dp))
                .iosPressClickable(pressedScale = 0.97f, onClick = onOpenMovementsTab)
                .testTag("live_movement_quick_strip")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = movementIcon(item),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(metrics.iconSizeSmall)
                )
                Text(
                    text = item.titlePt,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.subtitleSp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "$phaseShort$etaShort",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = accent,
                    maxLines = 1
                )
                Box(modifier = Modifier.width(34.dp)) {
                    IosSlimProgressBar(
                        progress = item.progress,
                        color = accent,
                        height = 3.5.dp
                    )
                }
                if (extraCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.18f),
                        border = BorderStroke(0.6.dp, accent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "+$extraCount",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 7.6.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Right-docked Notification Center & Live Movements Drawer ("Jornal ORBE", v1.16).
 */
@Composable
fun NotificationCenterDrawer(
    notifications: List<ActionNotification>,
    activeMovements: List<ActiveMovementSnapshot>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onMarkAllRead: () -> Unit,
    onFocusCountry: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalHudMetrics.current
    var filterIdx by remember { mutableIntStateOf(0) } // 0=Todas, 1=Concluídos, 2=Recusados, 3=Obras/ONU
    val unreadCount = remember(notifications) { notifications.count { !it.isRead } }

    Surface(
        shape = RoundedCornerShape(metrics.drawerCornerRadius),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(0.85.dp, iosLiquidGlassBorder(OrbeColors.AccentGold, intensity = 1.05f)),
        shadowElevation = 14.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("notification_center_drawer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            OrbeColors.AccentGold.copy(alpha = 0.11f),
                            OrbeColors.AccentCyan.copy(alpha = 0.04f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = metrics.drawerPadH, vertical = metrics.drawerPadV),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
        ) {
            // Drawer Header with custom Nano Banana Gazette Emblem
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size((metrics.actionButtonMinHeight - 2.dp).coerceAtLeast(24.dp))
                            .clip(CircleShape)
                            .border(1.dp, OrbeColors.AccentGold.copy(alpha = 0.78f), CircleShape)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_gazette_newspaper_emblem_1796884373365),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.gazette_center_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = metrics.drawerTitleSp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = (metrics.drawerTitleSp.value + 1.5f).sp
                            ),
                            color = OrbeColors.AccentGold,
                            maxLines = 1
                        )
                        Text(
                            text = "${notifications.size} registros · ${activeMovements.size} em andamento",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metrics.microSp
                            ),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (unreadCount > 0 && selectedTab == 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = OrbeColors.AccentGold.copy(alpha = 0.16f),
                            border = BorderStroke(0.7.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .iosPressClickable(pressedScale = 0.94f, onClick = onMarkAllRead)
                                .testTag("gazette_mark_all_read_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = null,
                                    tint = OrbeColors.AccentGold,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Lidas",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = OrbeColors.AccentGold
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.75.dp, iosLiquidGlassBorder(OrbeColors.AccentGold, 0.8f)),
                        modifier = Modifier
                            .size(metrics.actionButtonMinHeight)
                            .iosPressClickable(pressedScale = 0.90f, onClick = onClose)
                            .testTag("close_notification_center_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = OrbeColors.TextMeta,
                                modifier = Modifier.size(metrics.iconSizeSmall)
                            )
                        }
                    }
                }
            }

            // 2 Main Tabs: Alertas & Notícias | Movimentações ao Vivo
            IosSegmentedControl(
                tabs = listOf(
                    "Notícias (${notifications.size})" to "gazette_tab_alerts",
                    "Movimentações (${activeMovements.size})" to "gazette_tab_movements"
                ),
                selectedIndex = selectedTab,
                onSelect = onSelectTab,
                accent = if (selectedTab == 0) OrbeColors.AccentGold else OrbeColors.AccentCyanBright
            )

            if (selectedTab == 0) {
                // Quick Outcome/Category Filter Chips
                val filterLabels = listOf("Todas", "Concluídos", "Recusados", "Obras & ONU")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    filterLabels.forEachIndexed { idx, label ->
                        val active = filterIdx == idx
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.IosWidgetTile,
                            border = BorderStroke(
                                0.7.dp,
                                if (active) OrbeColors.AccentGold else OrbeColors.IosGlassHairline.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .iosPressClickable(pressedScale = 0.95f) { filterIdx = idx }
                                .testTag("gazette_filter_$idx")
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = metrics.microSp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                val filtered = remember(notifications, filterIdx) {
                    when (filterIdx) {
                        1 -> notifications.filter { it.outcome == NotificationOutcome.CONCLUIDO }
                        2 -> notifications.filter { it.outcome == NotificationOutcome.RECUSADO || it.outcome == NotificationOutcome.ALERTA }
                        3 -> notifications.filter { it.category == NotificationCategory.CONSTRUCAO || it.category == NotificationCategory.ONU }
                        else -> notifications
                    }
                }

                if (filtered.isEmpty()) {
                    GazetteEmptyState(
                        icon = Icons.Filled.NotificationsNone,
                        title = "Sem registros neste filtro",
                        subtitle = "Construções concluídas, embaixadas, acordos aceitos ou recusados e votações da ONU aparecerão aqui automaticamente."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = (metrics.drawerInnerListMaxHeight - 24.dp).coerceAtLeast(86.dp))
                            .testTag("gazette_notifications_list"),
                        verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
                        contentPadding = PaddingValues(bottom = 2.dp)
                    ) {
                        items(filtered, key = { it.id }) { item ->
                            NotificationRecordCard(
                                item = item,
                                onFocusCountry = item.relatedCountryId?.let { cid -> { onFocusCountry(cid) } }
                            )
                        }
                    }
                }
            } else {
                // Tab 1: Live Inter-Country Movements & Active Constructions
                if (activeMovements.isEmpty()) {
                    GazetteEmptyState(
                        icon = Icons.Filled.Flight,
                        title = "Nenhuma movimentação ativa",
                        subtitle = "Ao enviar missões diplomáticas para outros países ou iniciar obras de embaixadas, fábricas e usinas, o tempo restante aparecerá ao vivo aqui."
                    )
                } else {
                    val transits = activeMovements.filter { it.isInterCountryTransit }
                    val builds = activeMovements.filter { !it.isInterCountryTransit }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = metrics.drawerTallListMaxHeight)
                            .testTag("gazette_movements_list"),
                        verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
                        contentPadding = PaddingValues(bottom = 2.dp)
                    ) {
                        if (transits.isNotEmpty()) {
                            item {
                                Text(
                                    text = "EM TRÂNSITO ENTRE PAÍSES (${transits.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.5.sp
                                    ),
                                    color = OrbeColors.AccentCyanBright
                                )
                            }
                            items(transits, key = { it.id }) { mov ->
                                ActiveMovementCard(
                                    movement = mov,
                                    onFocusCountry = mov.targetCountryId?.let { cid -> { onFocusCountry(cid) } }
                                )
                            }
                        }

                        if (builds.isNotEmpty()) {
                            item {
                                Text(
                                    text = "EMBAIXADAS E OBRAS EM ANDAMENTO (${builds.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.microSp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.5.sp
                                    ),
                                    color = OrbeColors.AccentGold,
                                    modifier = Modifier.padding(top = if (transits.isNotEmpty()) 4.dp else 0.dp)
                                )
                            }
                            items(builds, key = { it.id }) { mov ->
                                ActiveMovementCard(
                                    movement = mov,
                                    onFocusCountry = mov.targetCountryId?.let { cid -> { onFocusCountry(cid) } }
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
private fun NotificationRecordCard(
    item: ActionNotification,
    onFocusCountry: (() -> Unit)?
) {
    val metrics = LocalHudMetrics.current
    val accent = outcomeAccent(item.outcome)

    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = if (!item.isRead) accent.copy(alpha = 0.12f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (!item.isRead) 0.95.dp else 0.7.dp,
            brush = iosLiquidGlassBorder(accent, intensity = if (!item.isRead) 1.1f else 0.65f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                if (onFocusCountry != null) mod.iosPressClickable(pressedScale = 0.98f, onClick = onFocusCountry)
                else mod
            }
            .testTag("notification_item_${item.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalArrangement = Arrangement.spacedBy(2.5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = outcomeIcon(item.outcome, item.category),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(metrics.iconSizeSmall)
                    )
                    Text(
                        text = item.titlePt,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = metrics.cardTitleSp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = item.date.formatPtBr(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                    color = OrbeColors.TextSecondary
                )
            }

            if (item.detailPt.isNotBlank()) {
                Text(
                    text = item.detailPt,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.subtitleSp,
                        lineHeight = (metrics.subtitleSp.value + 2.2f).sp
                    ),
                    color = OrbeColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MiniBadgePill(text = item.outcome.labelPt, color = accent)
                    MiniBadgePill(text = item.category.labelPt, color = OrbeColors.TextMeta)
                }
                if (onFocusCountry != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = null,
                            tint = OrbeColors.AccentCyanBright,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = "Ver no mapa",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = OrbeColors.AccentCyanBright
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveMovementCard(
    movement: ActiveMovementSnapshot,
    onFocusCountry: (() -> Unit)?
) {
    val metrics = LocalHudMetrics.current
    val accent = when (movement.kind) {
        ActiveOperationKind.MISSION_TRANSIT -> OrbeColors.AccentCyanBright
        ActiveOperationKind.EMBASSY_BUILD -> OrbeColors.AccentGold
        ActiveOperationKind.FACTORY_BUILD -> Color(0xFFFFB74D)
        ActiveOperationKind.POWER_PLANT_BUILD -> OrbeColors.AccentEmerald
        ActiveOperationKind.INFRASTRUCTURE_BUILD -> Color(0xFF60A5FA)
    }
    val remainingLabel = if (movement.remainingDays == 1) {
        "Falta 1 dia"
    } else {
        "Faltam ${movement.remainingDays} dias"
    }
    val etaLabel = movement.etaDate?.let { " · Chega ${it.formatPtBr()}" }.orEmpty()

    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.8.dp, iosLiquidGlassBorder(accent, intensity = 0.9f)),
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                if (onFocusCountry != null) mod.iosPressClickable(pressedScale = 0.98f, onClick = onFocusCountry)
                else mod
            }
            .testTag("movement_item_${movement.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalArrangement = Arrangement.spacedBy(3.5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = movementIcon(movement),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(metrics.iconSizeMedium)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = movement.titlePt,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = metrics.cardTitleSp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = movement.subtitlePt,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                MiniBadgePill(text = remainingLabel, color = accent)
            }

            IosSlimProgressBar(
                progress = movement.progress,
                color = accent,
                height = 4.5.dp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${(movement.progress * 100).toInt()}% concluído$etaLabel",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                    color = OrbeColors.TextSecondary
                )
                if (onFocusCountry != null) {
                    Text(
                        text = "Focar país →",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = metrics.microSp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accent
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniBadgePill(text: String, color: Color) {
    val metrics = LocalHudMetrics.current
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(0.6.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = (metrics.microSp.value - 0.3f).coerceAtLeast(6.8f).sp,
                fontWeight = FontWeight.Bold
            ),
            color = color,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun GazetteEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val metrics = LocalHudMetrics.current
    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = OrbeColors.AccentGold.copy(alpha = 0.72f),
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = metrics.cardTitleSp,
                    fontWeight = FontWeight.Bold
                ),
                color = OrbeColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = metrics.subtitleSp,
                    lineHeight = (metrics.subtitleSp.value + 2.5f).sp
                ),
                color = OrbeColors.TextSecondary
            )
        }
    }
}

private fun outcomeAccent(outcome: NotificationOutcome): Color = when (outcome) {
    NotificationOutcome.CONCLUIDO -> OrbeColors.AccentEmerald
    NotificationOutcome.RECUSADO -> OrbeColors.IosCoral
    NotificationOutcome.ALERTA -> OrbeColors.AccentGold
    NotificationOutcome.INFO -> OrbeColors.AccentCyanBright
}

private fun outcomeIcon(outcome: NotificationOutcome, category: NotificationCategory): ImageVector = when {
    outcome == NotificationOutcome.RECUSADO -> Icons.Filled.Cancel
    outcome == NotificationOutcome.ALERTA -> Icons.Filled.WarningAmber
    category == NotificationCategory.ONU -> Icons.Filled.Public
    category == NotificationCategory.CONSTRUCAO -> Icons.Filled.Construction
    category == NotificationCategory.ACORDO -> Icons.Filled.Handshake
    category == NotificationCategory.DIPLOMACIA -> Icons.Filled.AccountBalance
    else -> Icons.Filled.CheckCircle
}

private fun movementIcon(movement: ActiveMovementSnapshot): ImageVector = when (movement.kind) {
    ActiveOperationKind.MISSION_TRANSIT -> when (movement.transportMode) {
        DiplomaticTransportMode.SHIP -> Icons.Filled.DirectionsBoat
        else -> Icons.Filled.Flight
    }
    ActiveOperationKind.EMBASSY_BUILD -> Icons.Filled.AccountBalance
    ActiveOperationKind.FACTORY_BUILD -> Icons.Filled.Factory
    ActiveOperationKind.POWER_PLANT_BUILD -> Icons.Filled.Bolt
    ActiveOperationKind.INFRASTRUCTURE_BUILD -> Icons.Filled.Construction
}
