package com.example.simulation

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/**
 * Semantic category for a strategic action notification shown in the ORBE Gazette (Central de Notificações).
 */
enum class NotificationCategory(val labelPt: String) {
    DIPLOMACIA("Diplomacia"),
    CONSTRUCAO("Construção"),
    ACORDO("Acordos"),
    ONU("ONU"),
    ECONOMIA("Economia");

    companion object {
        fun fromNameOrDefault(raw: String?): NotificationCategory =
            entries.firstOrNull { it.name == raw } ?: DIPLOMACIA
    }
}

/**
 * Result severity / status badge for an action notification.
 */
enum class NotificationOutcome(val labelPt: String) {
    CONCLUIDO("Concluído"),
    RECUSADO("Recusado"),
    ALERTA("Alerta"),
    INFO("Em curso");

    companion object {
        fun fromNameOrDefault(raw: String?): NotificationOutcome =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

/**
 * Immutable engine-authored notification record persisted inside [GameState.notifications].
 */
data class ActionNotification(
    val id: String,
    val date: SimCalendarDate,
    val category: NotificationCategory,
    val outcome: NotificationOutcome,
    val titlePt: String,
    val detailPt: String,
    val relatedCountryId: String? = null,
    val isRead: Boolean = false
)

enum class ActiveOperationKind(val labelPt: String) {
    MISSION_TRANSIT("Movimentação"),
    EMBASSY_BUILD("Embaixada"),
    FACTORY_BUILD("Fábrica"),
    POWER_PLANT_BUILD("Usina"),
    INFRASTRUCTURE_BUILD("Infraestrutura")
}

/**
 * Live derived tracker item for ongoing inter-country movements (plane/ship diplomatic missions)
 * and active construction timers (embassies, factories, power plants, infrastructure).
 */
data class ActiveMovementSnapshot(
    val id: String,
    val kind: ActiveOperationKind,
    val titlePt: String,
    val subtitlePt: String,
    val originCountryId: String? = null,
    val targetCountryId: String? = null,
    val transportMode: DiplomaticTransportMode? = null,
    val missionPhase: DiplomaticMissionPhase? = null,
    val remainingDays: Int,
    val totalDays: Int,
    val etaDate: SimCalendarDate? = null,
    val progress: Float
) {
    val isInterCountryTransit: Boolean
        get() = kind == ActiveOperationKind.MISSION_TRANSIT
}

/**
 * Deterministic notification helper & live movement aggregator for the ORBE Gazette (v1.16).
 */
object ActionNotificationSystem {
    const val MAX_NOTIFICATIONS: Int = 64

    fun appendNotification(
        state: GameState,
        id: String,
        date: SimCalendarDate,
        category: NotificationCategory,
        outcome: NotificationOutcome,
        titlePt: String,
        detailPt: String,
        relatedCountryId: String? = null
    ): GameState {
        if (state.notifications.any { it.id == id }) return state
        val item = ActionNotification(
            id = id,
            date = date,
            category = category,
            outcome = outcome,
            titlePt = titlePt,
            detailPt = detailPt,
            relatedCountryId = relatedCountryId,
            isRead = false
        )
        return state.copy(
            notifications = (listOf(item) + state.notifications).take(MAX_NOTIFICATIONS)
        )
    }

    fun markAllRead(state: GameState): GameState {
        if (state.notifications.none { !it.isRead }) return state
        return state.copy(
            notifications = state.notifications.map { if (it.isRead) it else it.copy(isRead = true) }
        )
    }

    fun markRead(state: GameState, notificationId: String): GameState {
        if (state.notifications.none { it.id == notificationId && !it.isRead }) return state
        return state.copy(
            notifications = state.notifications.map {
                if (it.id == notificationId) it.copy(isRead = true) else it
            }
        )
    }

    fun unreadCount(state: GameState): Int = state.notifications.count { !it.isRead }

    /**
     * Collects all real-time inter-country diplomatic transits and active construction timers
     * for the player's nation directly from the deterministic simulation state.
     */
    fun collectActiveMovements(state: GameState): List<ActiveMovementSnapshot> {
        val playerId = state.playerCountryId ?: return emptyList()
        val player = state.countries[playerId] ?: return emptyList()
        val now = state.calendar
        val out = ArrayList<ActiveMovementSnapshot>()

        // 1) Active inter-country diplomatic flights / voyages (7d outbound + 7d return)
        for (mission in state.diplomacy.activeMissions) {
            if (mission.originId != playerId && mission.targetId != playerId) continue
            val originName = state.countries[mission.originId]?.displayName ?: mission.originId
            val targetName = state.countries[mission.targetId]?.displayName ?: mission.targetId
            val isOutbound = mission.phase == DiplomaticMissionPhase.OUTBOUND
            val legRemaining = DiplomacySystem.missionLegRemainingDays(mission, now).coerceAtLeast(1)
            val totalLegDays = if (isOutbound) {
                calendarDaysBetween(mission.departedDate, mission.outboundArrivalDate).coerceAtLeast(1)
            } else {
                calendarDaysBetween(mission.outboundArrivalDate, mission.returnArrivalDate).coerceAtLeast(1)
            }
            val etaDate = if (isOutbound) mission.outboundArrivalDate else mission.returnArrivalDate
            val routeLabel = if (isOutbound) "$originName → $targetName" else "$targetName → $originName"
            val phaseLabel = if (isOutbound) "Em ida" else "Retornando"
            val progress = ((totalLegDays - legRemaining).toFloat() / totalLegDays.toFloat()).coerceIn(0.06f, 0.98f)
            val otherId = if (mission.originId == playerId) mission.targetId else mission.originId

            out.add(
                ActiveMovementSnapshot(
                    id = "mov_mission_${mission.missionId}",
                    kind = ActiveOperationKind.MISSION_TRANSIT,
                    titlePt = routeLabel,
                    subtitlePt = "${mission.transportMode.labelPt} · $phaseLabel · ${mission.kind.labelPt}",
                    originCountryId = if (isOutbound) mission.originId else mission.targetId,
                    targetCountryId = otherId,
                    transportMode = mission.transportMode,
                    missionPhase = mission.phase,
                    remainingDays = legRemaining,
                    totalDays = totalLegDays,
                    etaDate = etaDate,
                    progress = progress
                )
            )
        }

        // 2) Active 30-day embassy constructions for the player
        for (rel in state.diplomacy.relations.values) {
            if (!rel.embassyUnderConstruction) continue
            if (rel.countryA != playerId && rel.countryB != playerId) continue
            val otherId = rel.otherCountry(playerId)
            val otherName = state.countries[otherId]?.displayName ?: otherId
            val due = rel.embassyCompletionDate
            val remDays = if (due != null) {
                calendarDaysBetween(now, due).coerceAtLeast(1)
            } else {
                DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS
            }
            val totalDays = DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS.coerceAtLeast(1)
            val progress = ((totalDays - remDays).toFloat() / totalDays.toFloat()).coerceIn(0.05f, 0.98f)
            out.add(
                ActiveMovementSnapshot(
                    id = "mov_embassy_${rel.pairKey}",
                    kind = ActiveOperationKind.EMBASSY_BUILD,
                    titlePt = "Embaixada · $otherName",
                    subtitlePt = "Obra diplomática em andamento",
                    originCountryId = playerId,
                    targetCountryId = otherId,
                    remainingDays = remDays,
                    totalDays = totalDays,
                    etaDate = due,
                    progress = progress
                )
            )
        }

        // 3) Active national construction queue (factories, power plants, infrastructure)
        for (order in player.development.activeConstructions) {
            val opKind = when (order.category) {
                ConstructionCategory.FACTORY -> ActiveOperationKind.FACTORY_BUILD
                ConstructionCategory.POWER_PLANT -> ActiveOperationKind.POWER_PLANT_BUILD
                ConstructionCategory.INFRASTRUCTURE -> ActiveOperationKind.INFRASTRUCTURE_BUILD
            }
            val total = max(1, order.totalDays)
            val rem = order.remainingDays.coerceAtLeast(1)
            val eta = addCalendarDays(now, rem)
            val progress = ((total - rem).toFloat() / total.toFloat()).coerceIn(0.05f, 0.98f)
            out.add(
                ActiveMovementSnapshot(
                    id = "mov_build_${order.orderId}",
                    kind = opKind,
                    titlePt = order.labelPt,
                    subtitlePt = "${opKind.labelPt} em construção · ${player.displayName}",
                    originCountryId = playerId,
                    targetCountryId = playerId,
                    remainingDays = rem,
                    totalDays = total,
                    etaDate = eta,
                    progress = progress
                )
            )
        }

        return out.sortedWith(
            compareBy<ActiveMovementSnapshot> { if (it.isInterCountryTransit) 0 else 1 }
                .thenBy { it.remainingDays }
        )
    }

    fun calendarDaysBetween(from: SimCalendarDate, to: SimCalendarDate): Int {
        val fromApprox = from.year * 365 + (from.month - 1) * 30 + from.day
        val toApprox = to.year * 365 + (to.month - 1) * 30 + to.day
        return (toApprox - fromApprox).coerceAtLeast(0)
    }

    fun addCalendarDays(start: SimCalendarDate, days: Int): SimCalendarDate {
        var cur = start
        repeat(days.coerceAtLeast(0)) {
            cur = cur.nextDay()
        }
        return cur
    }

    fun serializeNotifications(list: List<ActionNotification>): JSONArray = JSONArray().apply {
        for (n in list.take(MAX_NOTIFICATIONS)) {
            put(
                JSONObject().apply {
                    put("id", n.id)
                    put("y", n.date.year)
                    put("m", n.date.month)
                    put("d", n.date.day)
                    put("cat", n.category.name)
                    put("out", n.outcome.name)
                    put("t", n.titlePt)
                    put("det", n.detailPt)
                    if (n.relatedCountryId != null) put("cid", n.relatedCountryId)
                    put("rd", n.isRead)
                }
            )
        }
    }

    fun deserializeNotifications(arr: JSONArray?): List<ActionNotification> {
        if (arr == null || arr.length() == 0) return emptyList()
        val result = ArrayList<ActionNotification>(arr.length().coerceAtMost(MAX_NOTIFICATIONS))
        for (i in 0 until arr.length().coerceAtMost(MAX_NOTIFICATIONS)) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").takeIf { it.isNotBlank() } ?: continue
            val title = o.optString("t", "").takeIf { it.isNotBlank() } ?: continue
            val y = o.optInt("y", SimulationConfig.INITIAL_YEAR).coerceIn(1900, 2999)
            val m = o.optInt("m", 1).coerceIn(1, 12)
            val d = o.optInt("d", 1).coerceIn(1, SimCalendarDate.daysInMonth(y, m))
            result.add(
                ActionNotification(
                    id = id,
                    date = SimCalendarDate(y, m, d),
                    category = NotificationCategory.fromNameOrDefault(o.optString("cat", "")),
                    outcome = NotificationOutcome.fromNameOrDefault(o.optString("out", "")),
                    titlePt = title,
                    detailPt = o.optString("det", ""),
                    relatedCountryId = o.optString("cid", "").takeIf { it.isNotBlank() },
                    isRead = o.optBoolean("rd", false)
                )
            )
        }
        return result
    }
}
