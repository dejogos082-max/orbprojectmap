package com.example.simulation

import org.json.JSONArray
import org.json.JSONObject

object DiplomacySaveCodec {
    fun serialize(state: DiplomacyState): JSONObject = JSONObject().apply {
        put("last_processed_ym", state.lastProcessedYearMonth)
        val relations = JSONArray()
        state.relations.values.sortedWith(compareBy<DiplomacyRelation> { it.countryAId }.thenBy { it.countryBId }).forEach { relation ->
            relations.put(JSONObject().apply {
                put("a", relation.countryAId)
                put("b", relation.countryBId)
                put("score", relation.relationScore)
                put("trust", relation.trust)
                put("tension", relation.tension)
                put("last_ym", relation.lastUpdatedYearMonth)
                val history = JSONArray()
                relation.history.takeLast(DiplomacyConfig.MAX_HISTORY_ENTRIES).forEach { entry ->
                    history.put(JSONObject().apply {
                        put("ym", entry.yearMonth)
                        put("description", entry.descriptionPt)
                        put("delta", entry.scoreDelta)
                    })
                }
                put("history", history)
            })
        }
        put("relations", relations)

        val proposals = JSONArray()
        state.proposals.takeLast(500).forEach { proposal ->
            proposals.put(JSONObject().apply {
                put("id", proposal.id)
                put("from", proposal.fromCountryId)
                put("to", proposal.toCountryId)
                put("type", proposal.type.name)
                put("status", proposal.status.name)
                put("created_ym", proposal.createdYearMonth)
                put("expires_ym", proposal.expiresYearMonth)
                put("created_tick", proposal.createdTickCount)
                put("note", proposal.responseNotePt ?: JSONObject.NULL)
            })
        }
        put("proposals", proposals)

        val treaties = JSONArray()
        state.treaties.takeLast(500).forEach { treaty ->
            treaties.put(JSONObject().apply {
                put("id", treaty.id)
                put("a", treaty.countryAId)
                put("b", treaty.countryBId)
                put("type", treaty.type.name)
                put("signed_ym", treaty.signedYearMonth)
                put("expires_ym", treaty.expiresYearMonth)
                put("active", treaty.isActive)
            })
        }
        put("treaties", treaties)
    }

    fun deserialize(
        obj: JSONObject?,
        validCountryIds: Set<String>,
        fallbackYearMonth: Int
    ): DiplomacyState {
        if (obj == null) return DiplomacyState(lastProcessedYearMonth = fallbackYearMonth)
        val relations = LinkedHashMap<String, DiplomacyRelation>()
        val relationArray = obj.optJSONArray("relations") ?: JSONArray()
        for (i in 0 until relationArray.length()) {
            val item = relationArray.optJSONObject(i) ?: continue
            val a = item.optString("a", "")
            val b = item.optString("b", "")
            if (a !in validCountryIds || b !in validCountryIds || a == b) continue
            val history = ArrayList<DiplomacyHistoryEntry>()
            val historyArray = item.optJSONArray("history") ?: JSONArray()
            for (h in 0 until historyArray.length()) {
                val entry = historyArray.optJSONObject(h) ?: continue
                history.add(DiplomacyHistoryEntry(
                    yearMonth = entry.optInt("ym", fallbackYearMonth),
                    descriptionPt = entry.optString("description", "").take(120),
                    scoreDelta = finite(entry.optDouble("delta", 0.0), 0.0).coerceIn(-100.0, 100.0)
                ))
            }
            val relation = DiplomacyRelation(
                countryAId = minOf(a, b),
                countryBId = maxOf(a, b),
                relationScore = finite(item.optDouble("score", 50.0), 50.0).coerceIn(0.0, 100.0),
                trust = finite(item.optDouble("trust", 50.0), 50.0).coerceIn(0.0, 100.0),
                tension = finite(item.optDouble("tension", 25.0), 25.0).coerceIn(0.0, 100.0),
                lastUpdatedYearMonth = item.optInt("last_ym", fallbackYearMonth),
                history = history.takeLast(DiplomacyConfig.MAX_HISTORY_ENTRIES)
            )
            relations[DiplomacySystem.relationKey(a, b)] = relation
        }

        val proposals = ArrayList<DiplomacyProposal>()
        val proposalArray = obj.optJSONArray("proposals") ?: JSONArray()
        for (i in 0 until proposalArray.length()) {
            val item = proposalArray.optJSONObject(i) ?: continue
            val from = item.optString("from", "")
            val to = item.optString("to", "")
            val type = enumOrNull<DiplomacyAgreementType>(item.optString("type", "")) ?: continue
            val status = enumOrNull<DiplomacyProposalStatus>(item.optString("status", "")) ?: continue
            val id = item.optString("id", "")
            if (id.isBlank() || from !in validCountryIds || to !in validCountryIds || from == to) continue
            proposals.add(DiplomacyProposal(
                id = id,
                fromCountryId = from,
                toCountryId = to,
                type = type,
                status = status,
                createdYearMonth = item.optInt("created_ym", fallbackYearMonth),
                expiresYearMonth = item.optInt("expires_ym", fallbackYearMonth),
                createdTickCount = item.optLong("created_tick", 0L).coerceAtLeast(0L),
                responseNotePt = item.optString("note", "").takeIf { it.isNotBlank() && it != "null" }
            ))
        }

        val treaties = ArrayList<DiplomacyTreaty>()
        val treatyArray = obj.optJSONArray("treaties") ?: JSONArray()
        for (i in 0 until treatyArray.length()) {
            val item = treatyArray.optJSONObject(i) ?: continue
            val a = item.optString("a", "")
            val b = item.optString("b", "")
            val type = enumOrNull<DiplomacyAgreementType>(item.optString("type", "")) ?: continue
            val id = item.optString("id", "")
            if (id.isBlank() || a !in validCountryIds || b !in validCountryIds || a == b) continue
            treaties.add(DiplomacyTreaty(
                id = id,
                countryAId = minOf(a, b),
                countryBId = maxOf(a, b),
                type = type,
                signedYearMonth = item.optInt("signed_ym", fallbackYearMonth),
                expiresYearMonth = item.optInt("expires_ym", fallbackYearMonth),
                isActive = item.optBoolean("active", false)
            ))
        }
        return DiplomacySystem.sanitize(
            DiplomacyState(
                relations = relations,
                proposals = proposals.takeLast(500),
                treaties = treaties.takeLast(500),
                lastProcessedYearMonth = obj.optInt("last_processed_ym", fallbackYearMonth)
            ),
            validCountryIds,
            fallbackYearMonth
        )
    }

    private inline fun <reified T : Enum<T>> enumOrNull(value: String): T? =
        runCatching { enumValueOf<T>(value) }.getOrNull()

    private fun finite(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback
}
