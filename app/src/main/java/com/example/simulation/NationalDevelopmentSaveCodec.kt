package com.example.simulation

import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact JSON codec for ORBE Save v8:
 * Persists per-country [NationalDevelopmentState] (11 factories, 6 power plant types,
 * 5 infrastructure pillars, granular tax profile, up to 3 active Presidential Assistants,
 * simulated-day construction queue, ecology) and world-level [UnitedNationsState] (P5,
 * rotating seats, resolution history, influence, and inter-session cooldowns).
 */
object NationalDevelopmentSaveCodec {

    fun serializeDevelopment(dev: NationalDevelopmentState): JSONObject = JSONObject().apply {
        put("eco", dev.ecologyIndex)

        val facArr = JSONArray()
        for (u in dev.factories) {
            facArr.put(JSONObject().apply {
                put("id", u.type.stableId)
                put("lvl", u.level)
                put("act", u.isActive)
            })
        }
        put("fac", facArr)

        val pwrArr = JSONArray()
        for (p in dev.powerPlants) {
            pwrArr.put(JSONObject().apply {
                put("id", p.type.stableId)
                put("cnt", p.count)
            })
        }
        put("pwr", pwrArr)

        val infArr = JSONArray()
        for (i in dev.infrastructure) {
            infArr.put(JSONObject().apply {
                put("id", i.sector.stableId)
                put("lvl", i.level)
            })
        }
        put("inf", infArr)

        put("tax", JSONObject().apply {
            put("irpf", dev.taxProfile.irpfRate)
            put("irpj", dev.taxProfile.irpjRate)
            put("eco", dev.taxProfile.ecoTaxRate)
            put("imp", dev.taxProfile.importTariffRate)
            put("exp", dev.taxProfile.exportTariffRate)
            put("vat", dev.taxProfile.consumptionTaxRate)
            put("wlth", dev.taxProfile.wealthTaxRate)
        })

        put("asst", JSONArray(dev.activeAssistantIds))

        val ordArr = JSONArray()
        for (o in dev.activeConstructions) {
            ordArr.put(JSONObject().apply {
                put("id", o.orderId)
                put("cat", o.category.name)
                put("tgt", o.targetStableId)
                put("lbl", o.labelPt)
                put("tot", o.totalDays)
                put("rem", o.remainingDays)
                put("sy", o.startedDate.year)
                put("sm", o.startedDate.month)
                put("sd", o.startedDate.day)
            })
        }
        put("ord", ordArr)
    }

    fun deserializeDevelopment(
        countryId: String,
        obj: JSONObject,
        economy: EconomyState,
        government: GovernmentState,
        population: PopulationState,
        trade: TradeState
    ): NationalDevelopmentState {
        val factories = ArrayList<FactoryUnitState>()
        val facArr = obj.optJSONArray("fac")
        if (facArr != null) {
            for (i in 0 until facArr.length()) {
                val f = facArr.optJSONObject(i) ?: continue
                val type = FactoryType.fromStableId(f.optString("id", "")) ?: continue
                factories.add(
                    FactoryUnitState(
                        type = type,
                        level = f.optInt("lvl", 0),
                        isActive = f.optBoolean("act", true)
                    )
                )
            }
        }

        val plants = ArrayList<PowerPlantUnitState>()
        val pwrArr = obj.optJSONArray("pwr")
        if (pwrArr != null) {
            for (i in 0 until pwrArr.length()) {
                val p = pwrArr.optJSONObject(i) ?: continue
                val type = PowerPlantType.fromStableId(p.optString("id", "")) ?: continue
                plants.add(
                    PowerPlantUnitState(
                        type = type,
                        count = p.optInt("cnt", 0)
                    )
                )
            }
        }

        val infra = ArrayList<InfrastructureLevelState>()
        val infArr = obj.optJSONArray("inf")
        if (infArr != null) {
            for (i in 0 until infArr.length()) {
                val infObj = infArr.optJSONObject(i) ?: continue
                val sec = InfrastructureSector.fromStableId(infObj.optString("id", "")) ?: continue
                infra.add(
                    InfrastructureLevelState(
                        sector = sec,
                        level = infObj.optInt("lvl", 1)
                    )
                )
            }
        }

        val taxObj = obj.optJSONObject("tax")
        val taxProfile = if (taxObj != null) {
            GranularTaxProfile(
                irpfRate = finiteOr(taxObj.optDouble("irpf", 0.22), 0.22),
                irpjRate = finiteOr(taxObj.optDouble("irpj", 0.24), 0.24),
                ecoTaxRate = finiteOr(taxObj.optDouble("eco", 0.05), 0.05),
                importTariffRate = finiteOr(taxObj.optDouble("imp", trade.tariffRate), trade.tariffRate),
                exportTariffRate = finiteOr(taxObj.optDouble("exp", 0.04), 0.04),
                consumptionTaxRate = finiteOr(taxObj.optDouble("vat", 0.14), 0.14),
                wealthTaxRate = finiteOr(taxObj.optDouble("wlth", 0.03), 0.03)
            ).sanitized()
        } else {
            GranularTaxProfile.fromLegacyTaxRate(economy.taxRate, trade.tariffRate)
        }

        val assistants = ArrayList<String>()
        val asstArr = obj.optJSONArray("asst")
        if (asstArr != null) {
            for (i in 0 until asstArr.length()) {
                asstArr.optString(i).takeIf { it.isNotBlank() }?.let { assistants.add(it) }
            }
        }

        val orders = ArrayList<ConstructionOrder>()
        val ordArr = obj.optJSONArray("ord")
        if (ordArr != null) {
            for (i in 0 until ordArr.length()) {
                val o = ordArr.optJSONObject(i) ?: continue
                val cat = runCatching { ConstructionCategory.valueOf(o.optString("cat", "")) }.getOrNull() ?: continue
                val id = o.optString("id", "").ifBlank { continue }
                val tgt = o.optString("tgt", "").ifBlank { continue }
                val lbl = o.optString("lbl", tgt)
                val tot = o.optInt("tot", 15).coerceAtLeast(1)
                val rem = o.optInt("rem", 1).coerceIn(1, tot)
                val sy = o.optInt("sy", SimulationConfig.INITIAL_YEAR)
                val sm = o.optInt("sm", SimulationConfig.INITIAL_MONTH)
                val sd = o.optInt("sd", SimulationConfig.INITIAL_DAY)
                val startDate = if (SimCalendarDate.isValid(sy, sm, sd)) SimCalendarDate(sy, sm, sd) else SimCalendarDate.INITIAL
                orders.add(
                    ConstructionOrder(
                        orderId = id,
                        category = cat,
                        targetStableId = tgt,
                        labelPt = lbl,
                        totalDays = tot,
                        remainingDays = rem,
                        startedDate = startDate
                    )
                )
            }
        }

        val raw = NationalDevelopmentState(
            countryId = countryId,
            factories = factories,
            powerPlants = plants,
            infrastructure = infra,
            taxProfile = taxProfile,
            activeAssistantIds = assistants,
            activeConstructions = orders,
            ecologyIndex = finiteOr(obj.optDouble("eco", 62.0), 62.0)
        )
        return NationalDevelopmentSystem.sanitizeDevelopmentState(
            raw = raw,
            countryId = countryId,
            economy = economy,
            government = government,
            population = population,
            trade = trade
        )
    }

    fun serializeUnitedNations(un: UnitedNationsState): JSONObject = JSONObject().apply {
        put("p5", JSONArray(un.permanentP5Ids))
        put("rot", JSONArray(un.rotatingCouncilIds))
        put("rot_yr", un.lastCouncilRotationYear)
        put("inf", un.playerInfluenceScore)
        put("contrib", un.totalContributionsMillions)
        putDate(this, "next_sc", un.nextSecurityCouncilDate)
        putDate(this, "next_ga", un.nextGeneralAssemblyDate)
        putDate(this, "next_aid", un.nextAidRequestDate)

        val resArr = JSONArray()
        for (r in un.resolutions.take(UnitedNationsConfig.MAX_HISTORY_RECORDS)) {
            resArr.put(JSONObject().apply {
                put("id", r.resolutionId)
                put("type", r.type.stableId)
                put("prop", r.proposerId)
                if (r.targetCountryId != null) put("tgt", r.targetCountryId) else put("tgt", JSONObject.NULL)
                putDate(this, "date", r.votedDate)
                put("out", r.outcome.name)
                put("yes", r.yesVotes)
                put("no", r.noVotes)
                put("abs", r.abstentions)
                if (r.vetoedByCountryId != null) put("veto", r.vetoedByCountryId) else put("veto", JSONObject.NULL)
                put("rem_m", r.remainingMonths)
                put("sum", r.summaryPt)
                val p5Arr = JSONArray()
                for (pv in r.p5Votes) {
                    p5Arr.put(JSONObject().apply {
                        put("cid", pv.countryId)
                        put("v", pv.vote.name)
                    })
                }
                put("p5v", p5Arr)
            })
        }
        put("res", resArr)
    }

    fun deserializeUnitedNations(
        obj: JSONObject,
        countries: Map<String, CountrySimState>
    ): UnitedNationsState {
        val p5 = ArrayList<String>()
        obj.optJSONArray("p5")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { p5.add(it) }
        }
        val rot = ArrayList<String>()
        obj.optJSONArray("rot")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { rot.add(it) }
        }

        val resolutions = ArrayList<UnResolutionRecord>()
        val resArr = obj.optJSONArray("res")
        if (resArr != null) {
            for (i in 0 until resArr.length()) {
                val r = resArr.optJSONObject(i) ?: continue
                val type = UnResolutionType.fromStableId(r.optString("type", "")) ?: continue
                val outcome = runCatching { UnResolutionOutcome.valueOf(r.optString("out", "")) }.getOrNull() ?: continue
                val p5Votes = ArrayList<UnP5VoteBreakdown>()
                r.optJSONArray("p5v")?.let { pvArr ->
                    for (j in 0 until pvArr.length()) {
                        val pv = pvArr.optJSONObject(j) ?: continue
                        val cid = pv.optString("cid", "").ifBlank { continue }
                        val v = runCatching { UnVoteChoice.valueOf(pv.optString("v", "")) }.getOrNull() ?: continue
                        p5Votes.add(UnP5VoteBreakdown(cid, v))
                    }
                }
                resolutions.add(
                    UnResolutionRecord(
                        resolutionId = r.optString("id", "un_$i"),
                        type = type,
                        proposerId = r.optString("prop", ""),
                        targetCountryId = if (r.isNull("tgt")) null else r.optString("tgt", "").takeIf { it.isNotBlank() && it != "null" },
                        votedDate = readDate(r, "date") ?: SimCalendarDate.INITIAL,
                        outcome = outcome,
                        yesVotes = r.optInt("yes", 0),
                        noVotes = r.optInt("no", 0),
                        abstentions = r.optInt("abs", 0),
                        vetoedByCountryId = if (r.isNull("veto")) null else r.optString("veto", "").takeIf { it.isNotBlank() && it != "null" },
                        p5Votes = p5Votes,
                        remainingMonths = r.optInt("rem_m", 0).coerceAtLeast(0),
                        summaryPt = r.optString("sum", "")
                    )
                )
            }
        }

        val raw = UnitedNationsState(
            permanentP5Ids = p5,
            rotatingCouncilIds = rot,
            lastCouncilRotationYear = obj.optInt("rot_yr", SimulationConfig.INITIAL_YEAR),
            resolutions = resolutions,
            playerInfluenceScore = finiteOr(obj.optDouble("inf", 54.0), 54.0),
            totalContributionsMillions = finiteOr(obj.optDouble("contrib", 0.0), 0.0),
            nextSecurityCouncilDate = readDate(obj, "next_sc"),
            nextGeneralAssemblyDate = readDate(obj, "next_ga"),
            nextAidRequestDate = readDate(obj, "next_aid")
        )
        return UnitedNationsSystem.sanitizeUnState(raw, countries)
    }

    private fun putDate(target: JSONObject, key: String, date: SimCalendarDate?) {
        if (date == null) {
            target.put(key, JSONObject.NULL)
        } else {
            target.put(key, JSONObject().apply {
                put("y", date.year)
                put("m", date.month)
                put("d", date.day)
            })
        }
    }

    private fun readDate(source: JSONObject, key: String): SimCalendarDate? {
        if (source.isNull(key)) return null
        val o = source.optJSONObject(key) ?: return null
        val y = o.optInt("y", 0)
        val m = o.optInt("m", 0)
        val d = o.optInt("d", 0)
        return if (SimCalendarDate.isValid(y, m, d)) SimCalendarDate(y, m, d) else null
    }

    private fun finiteOr(v: Double, fallback: Double): Double = if (v.isFinite()) v else fallback
}
