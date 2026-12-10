package com.example.simulation

import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact, defensive JSON codec for Stage 7 DiplomacyWorldState.
 * Safely handles missing/corrupted values, unknown enums, and legacy saves.
 */
internal object DiplomacySaveCodec {

    fun serializeDiplomacy(d: DiplomacyWorldState): JSONObject = JSONObject().apply {
        put("ver", d.diplomacyVersion)
        put("origin", d.dataOrigin)
        put("last_ym", d.lastDiplomacyProcessedYearMonth)

        val relArr = JSONArray()
        for (rel in d.relations.values) {
            relArr.put(JSONObject().apply {
                put("a", rel.countryA)
                put("b", rel.countryB)
                put("oab", rel.opinionAtoB)
                put("oba", rel.opinionBtoA)
                put("tr", rel.trust)
                put("tn", rel.tension)
                put("emb", rel.embassyEstablished)
                rel.embassyBuiltDate?.let { put("ed", serializeDate(it)) }
                if (rel.embassyUnderConstruction) put("emb_uc", true)
                rel.embassyConstructionStartDate?.let { put("emb_sd", serializeDate(it)) }
                rel.embassyCompletionDate?.let { put("emb_cd", serializeDate(it)) }
                put("st", rel.status.name)
                rel.lastActionDate?.let { put("lad", serializeDate(it)) }
                val fArr = JSONArray()
                for (f in rel.recentFactors.take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)) {
                    fArr.put(f)
                }
                put("fac", fArr)
                if (rel.sanctionsActive) put("sanc", true)
                if (rel.atWar) put("war", true)
                if (rel.fiscalAccordActive) put("fisc", true)
                rel.lastIntelReportPt?.takeIf { it.isNotBlank() }?.let { put("intel", it) }
            })
        }
        put("relations", relArr)

        val propArr = JSONArray()
        for (p in d.proposals.take(DiplomacyConfig.MAX_PROPOSALS_STORED)) {
            propArr.put(JSONObject().apply {
                put("id", p.proposalId)
                put("p", p.proposerId)
                put("t", p.targetId)
                put("type", p.treatyType.stableId)
                put("dur", p.durationMonths)
                put("pay", p.proposedPaymentMillions)
                put("st", p.status.name)
                put("cd", serializeDate(p.createdDate))
                put("dd", serializeDate(p.responseDueDate))
                p.decidedDate?.let { put("dec", serializeDate(it)) }
                put("sum", p.aiEvaluationSummaryPt)
                val rArr = JSONArray()
                for (r in p.aiFactorReasons) rArr.put(r)
                put("rsn", rArr)
                put("pp", p.proposerPowerScore)
                put("tp", p.targetPowerScore)
            })
        }
        put("proposals", propArr)

        val trArr = JSONArray()
        for (tr in d.treaties) {
            trArr.put(JSONObject().apply {
                put("id", tr.treatyId)
                put("a", tr.countryA)
                put("b", tr.countryB)
                put("type", tr.type.stableId)
                put("sd", serializeDate(tr.signedDate))
                put("dur", tr.durationMonths)
                put("rem", tr.remainingMonths)
                put("st", tr.status.name)
                tr.cancellationReasonPt?.let { put("cr", it) }
            })
        }
        put("treaties", trArr)

        val evArr = JSONArray()
        for (ev in d.events.take(DiplomacyConfig.MAX_RECENT_EVENTS)) {
            evArr.put(JSONObject().apply {
                put("dt", serializeDate(ev.date))
                put("a", ev.actorId)
                put("t", ev.targetId)
                put("ttl", ev.titlePt)
                put("det", ev.detailPt)
                put("pos", ev.isPositive)
            })
        }
        put("events", evArr)

        val misArr = JSONArray()
        for (m in d.activeMissions.take(DiplomacyConfig.MAX_ACTIVE_MISSIONS)) {
            misArr.put(JSONObject().apply {
                put("id", m.missionId)
                put("o", m.originId)
                put("t", m.targetId)
                put("k", m.kind.name)
                put("tr", m.transportMode.name)
                put("ph", m.phase.name)
                put("dep", serializeDate(m.departedDate))
                put("oa", serializeDate(m.outboundArrivalDate))
                put("ra", serializeDate(m.returnArrivalDate))
                put("sx", m.startWorldX.toDouble())
                put("sy", m.startWorldY.toDouble())
                put("ex", m.endWorldX.toDouble())
                put("ey", m.endWorldY.toDouble())
                put("arc", m.arcHeightWorld.toDouble())
                m.proposalId?.let { put("pid", it) }
                if (m.proposalAccepted) put("pacc", true)
                if (m.committedCostMillions > 0.0) put("cost", m.committedCostMillions)
                if (m.pendingSummaryPt.isNotBlank()) put("sum", m.pendingSummaryPt)
            })
        }
        put("missions", misArr)
    }

    fun deserializeDiplomacy(
        obj: JSONObject,
        validCountryIds: Set<String>,
        fallbackYearMonth: Int
    ): DiplomacyWorldState {
        val lastYm = obj.optInt("last_ym", fallbackYearMonth)

        val relationsMap = LinkedHashMap<String, BilateralRelation>()
        val relArr = obj.optJSONArray("relations")
        if (relArr != null) {
            for (i in 0 until relArr.length()) {
                val r = relArr.optJSONObject(i) ?: continue
                val rawA = r.optString("a", "").trim()
                val rawB = r.optString("b", "").trim()
                if (rawA.isBlank() || rawB.isBlank() || rawA == rawB) continue
                val fArr = r.optJSONArray("fac")
                val factors = ArrayList<String>()
                if (fArr != null) {
                    for (j in 0 until fArr.length()) {
                        val s = fArr.optString(j, "")
                        if (s.isNotBlank()) factors.add(s)
                    }
                }
                val rel = BilateralRelation(
                    countryA = rawA,
                    countryB = rawB,
                    opinionAtoB = finiteOr(r.optDouble("oab", DiplomacyConfig.DEFAULT_NEUTRAL_OPINION), DiplomacyConfig.DEFAULT_NEUTRAL_OPINION),
                    opinionBtoA = finiteOr(r.optDouble("oba", DiplomacyConfig.DEFAULT_NEUTRAL_OPINION), DiplomacyConfig.DEFAULT_NEUTRAL_OPINION),
                    trust = finiteOr(r.optDouble("tr", DiplomacyConfig.DEFAULT_NEUTRAL_TRUST), DiplomacyConfig.DEFAULT_NEUTRAL_TRUST),
                    tension = finiteOr(r.optDouble("tn", DiplomacyConfig.DEFAULT_NEUTRAL_TENSION), DiplomacyConfig.DEFAULT_NEUTRAL_TENSION),
                    embassyEstablished = r.optBoolean("emb", false),
                    embassyBuiltDate = r.optJSONObject("ed")?.let { deserializeDate(it) },
                    embassyUnderConstruction = r.optBoolean("emb_uc", false),
                    embassyConstructionStartDate = r.optJSONObject("emb_sd")?.let { deserializeDate(it) },
                    embassyCompletionDate = r.optJSONObject("emb_cd")?.let { deserializeDate(it) },
                    status = DiplomaticStatus.fromNameOrDefault(r.optString("st", "")),
                    lastActionDate = r.optJSONObject("lad")?.let { deserializeDate(it) },
                    recentFactors = factors,
                    sanctionsActive = r.optBoolean("sanc", false),
                    atWar = r.optBoolean("war", false),
                    fiscalAccordActive = r.optBoolean("fisc", false),
                    lastIntelReportPt = r.optString("intel", "").ifBlank { null }
                )
                relationsMap[rel.pairKey] = rel
            }
        }

        val proposalsList = ArrayList<DiplomaticProposal>()
        val propArr = obj.optJSONArray("proposals")
        if (propArr != null) {
            for (i in 0 until propArr.length()) {
                val p = propArr.optJSONObject(i) ?: continue
                val id = p.optString("id", "").ifBlank { continue }
                val proposerId = p.optString("p", "").ifBlank { continue }
                val targetId = p.optString("t", "").ifBlank { continue }
                val type = TreatyType.fromStableIdOrName(p.optString("type", "")) ?: continue
                val cd = p.optJSONObject("cd")?.let { deserializeDate(it) } ?: SimCalendarDate.INITIAL
                val dd = p.optJSONObject("dd")?.let { deserializeDate(it) } ?: cd
                val rArr = p.optJSONArray("rsn")
                val reasons = ArrayList<String>()
                if (rArr != null) {
                    for (j in 0 until rArr.length()) {
                        val s = rArr.optString(j, "")
                        if (s.isNotBlank()) reasons.add(s)
                    }
                }
                proposalsList.add(
                    DiplomaticProposal(
                        proposalId = id,
                        proposerId = proposerId,
                        targetId = targetId,
                        treatyType = type,
                        durationMonths = p.optInt("dur", type.defaultDurationMonths),
                        proposedPaymentMillions = finiteOr(p.optDouble("pay", 0.0), 0.0),
                        status = ProposalStatus.fromNameOrDefault(p.optString("st", "")),
                        createdDate = cd,
                        responseDueDate = dd,
                        decidedDate = p.optJSONObject("dec")?.let { deserializeDate(it) },
                        aiEvaluationSummaryPt = p.optString("sum", ""),
                        aiFactorReasons = reasons,
                        proposerPowerScore = finiteOr(p.optDouble("pp", 0.0), 0.0),
                        targetPowerScore = finiteOr(p.optDouble("tp", 0.0), 0.0)
                    )
                )
            }
        }

        val treatiesList = ArrayList<TreatyRecord>()
        val trArr = obj.optJSONArray("treaties")
        if (trArr != null) {
            for (i in 0 until trArr.length()) {
                val tr = trArr.optJSONObject(i) ?: continue
                val id = tr.optString("id", "").ifBlank { continue }
                val a = tr.optString("a", "").ifBlank { continue }
                val b = tr.optString("b", "").ifBlank { continue }
                val type = TreatyType.fromStableIdOrName(tr.optString("type", "")) ?: continue
                val sd = tr.optJSONObject("sd")?.let { deserializeDate(it) } ?: SimCalendarDate.INITIAL
                treatiesList.add(
                    TreatyRecord(
                        treatyId = id,
                        countryA = a,
                        countryB = b,
                        type = type,
                        signedDate = sd,
                        durationMonths = tr.optInt("dur", type.defaultDurationMonths),
                        remainingMonths = tr.optInt("rem", 0),
                        status = TreatyStatus.fromNameOrDefault(tr.optString("st", "")),
                        cancellationReasonPt = tr.optString("cr", "").ifBlank { null }
                    )
                )
            }
        }

        val eventsList = ArrayList<DiplomaticEventRecord>()
        val evArr = obj.optJSONArray("events")
        if (evArr != null) {
            for (i in 0 until evArr.length()) {
                val ev = evArr.optJSONObject(i) ?: continue
                val title = ev.optString("ttl", "").ifBlank { continue }
                eventsList.add(
                    DiplomaticEventRecord(
                        date = ev.optJSONObject("dt")?.let { deserializeDate(it) } ?: SimCalendarDate.INITIAL,
                        actorId = ev.optString("a", ""),
                        targetId = ev.optString("t", ""),
                        titlePt = title,
                        detailPt = ev.optString("det", ""),
                        isPositive = ev.optBoolean("pos", true)
                    )
                )
            }
        }

        val missionsList = ArrayList<DiplomaticMissionRecord>()
        val misArr = obj.optJSONArray("missions")
        if (misArr != null) {
            for (i in 0 until misArr.length()) {
                val m = misArr.optJSONObject(i) ?: continue
                val id = m.optString("id", "").ifBlank { continue }
                val originId = m.optString("o", "").ifBlank { continue }
                val targetId = m.optString("t", "").ifBlank { continue }
                val kind = DiplomaticMissionKind.fromNameOrDefault(m.optString("k", "")) ?: continue
                val dep = m.optJSONObject("dep")?.let { deserializeDate(it) } ?: SimCalendarDate.INITIAL
                val oa = m.optJSONObject("oa")?.let { deserializeDate(it) } ?: dep
                val ra = m.optJSONObject("ra")?.let { deserializeDate(it) } ?: oa
                missionsList.add(
                    DiplomaticMissionRecord(
                        missionId = id,
                        originId = originId,
                        targetId = targetId,
                        kind = kind,
                        transportMode = DiplomaticTransportMode.fromNameOrDefault(m.optString("tr", "")),
                        phase = DiplomaticMissionPhase.fromNameOrDefault(m.optString("ph", "")),
                        departedDate = dep,
                        outboundArrivalDate = oa,
                        returnArrivalDate = ra,
                        startWorldX = finiteOr(m.optDouble("sx", 0.0), 0.0).toFloat(),
                        startWorldY = finiteOr(m.optDouble("sy", 0.0), 0.0).toFloat(),
                        endWorldX = finiteOr(m.optDouble("ex", 0.0), 0.0).toFloat(),
                        endWorldY = finiteOr(m.optDouble("ey", 0.0), 0.0).toFloat(),
                        arcHeightWorld = finiteOr(m.optDouble("arc", 0.0), 0.0).toFloat(),
                        proposalId = m.optString("pid", "").ifBlank { null },
                        proposalAccepted = m.optBoolean("pacc", false),
                        committedCostMillions = finiteOr(m.optDouble("cost", 0.0), 0.0).coerceAtLeast(0.0),
                        pendingSummaryPt = m.optString("sum", "")
                    )
                )
            }
        }

        val raw = DiplomacyWorldState(
            relations = relationsMap,
            proposals = proposalsList,
            treaties = treatiesList,
            events = eventsList,
            activeMissions = missionsList,
            lastDiplomacyProcessedYearMonth = lastYm,
            diplomacyVersion = obj.optInt("ver", DiplomacyConfig.DIPLOMACY_VERSION),
            dataOrigin = obj.optString("origin", DiplomacyConfig.DATA_ORIGIN)
        )
        return DiplomacySystem.sanitizeDiplomacyState(raw, validCountryIds, fallbackYearMonth)
    }

    private fun serializeDate(d: SimCalendarDate): JSONObject = JSONObject().apply {
        put("y", d.year)
        put("m", d.month)
        put("d", d.day)
    }

    private fun deserializeDate(obj: JSONObject): SimCalendarDate? {
        val y = obj.optInt("y", -1)
        val m = obj.optInt("m", -1)
        val d = obj.optInt("d", -1)
        return if (SimCalendarDate.isValid(y, m, d)) SimCalendarDate(y, m, d) else null
    }

    private fun finiteOr(v: Double, fallback: Double): Double = if (v.isFinite()) v else fallback
}
