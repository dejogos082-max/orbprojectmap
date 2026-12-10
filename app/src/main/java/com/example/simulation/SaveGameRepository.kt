package com.example.simulation

import android.content.Context
import android.util.Log
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.CRC32

sealed class SaveLoadResult {
    data object NotFound : SaveLoadResult()
    data class Loaded(val state: GameState, val migratedFromVersion: Int? = null) : SaveLoadResult()
    data class RecoveredFromBackup(val state: GameState, val reason: String) : SaveLoadResult()
    data class CorruptedOrIncompatible(val reason: String, val isVersionTooNew: Boolean) : SaveLoadResult()
}

/**
 * Lightweight preview metadata for each of ORBE's 5 independent save slots so the Settings
 * save manager renders all 5 slots instantly without full simulation deserialization.
 */
data class SaveSlotSummary(
    val slotIndex: Int,
    val isOccupied: Boolean,
    val isCorrupted: Boolean = false,
    val countryId: String? = null,
    val countryName: String? = null,
    val countryIso2: String? = null,
    val presidentName: String? = null,
    val presidentAvatarId: Int = 1,
    val formattedDate: String? = null,
    val treasuryMillions: Double? = null,
    val gdpMillions: Double? = null,
    val lastSavedAtEpochMs: Long = 0L
)

/**
 * Atomic, versioned, CRC32-verified private 5-slot save-game repository.
 *
 * Storage location: context.filesDir/orbe_saves/ (strictly private, zero permissions,
 * completely separated from graphical texture cache in context.cacheDir/orbe_cache/).
 *
 * Slot mapping (100% lossless migration of legacy saves):
 * - Slot 1 -> autosave.json / autosave.json.bak (preserves existing user saves automatically)
 * - Slots 2..5 -> slot_2.json .. slot_5.json (each with isolated .bak and .tmp files)
 */
class SaveGameRepository(private val context: Context) {

    companion object {
        private const val TAG = "SaveGameRepository"
        const val SAVE_SLOT_COUNT = 5
        private const val SAVE_DIR = "orbe_saves"
        private const val PRIMARY_FILE = "autosave.json"
        private const val BACKUP_FILE = "autosave.json.bak"
        private const val TEMP_FILE = "autosave.json.tmp"

        fun normalizeSlot(slotIndex: Int): Int = slotIndex.coerceIn(1, SAVE_SLOT_COUNT)
    }

    private val ioMutex = Mutex()

    val saveDir: File = File(context.filesDir, SAVE_DIR)
    val primaryFile: File = File(saveDir, PRIMARY_FILE)
    val backupFile: File = File(saveDir, BACKUP_FILE)
    private val tempFile: File = File(saveDir, TEMP_FILE)

    fun normalizeSlot(slotIndex: Int): Int = Companion.normalizeSlot(slotIndex)

    fun slotPrimaryFile(slotIndex: Int): File = when (normalizeSlot(slotIndex)) {
        1 -> primaryFile
        else -> File(saveDir, "slot_${normalizeSlot(slotIndex)}.json")
    }

    fun slotBackupFile(slotIndex: Int): File = when (normalizeSlot(slotIndex)) {
        1 -> backupFile
        else -> File(saveDir, "slot_${normalizeSlot(slotIndex)}.json.bak")
    }

    private fun slotTempFile(slotIndex: Int): File = when (normalizeSlot(slotIndex)) {
        1 -> tempFile
        else -> File(saveDir, "slot_${normalizeSlot(slotIndex)}.json.tmp")
    }

    suspend fun saveAtomically(state: GameState): Result<Long> = saveToSlot(1, state)

    suspend fun saveToSlot(slotIndex: Int, state: GameState): Result<Long> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val slot = normalizeSlot(slotIndex)
            val targetPrimary = slotPrimaryFile(slot)
            val targetBackup = slotBackupFile(slot)
            val targetTemp = slotTempFile(slot)
            runCatching {
                if (!saveDir.exists()) saveDir.mkdirs()
                val savedAt = System.currentTimeMillis()
                val stamped = state.copy(
                    saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                    lastSavedAtEpochMs = savedAt
                )
                val envelopeText = serializeEnvelope(stamped)

                // 1) Write staged temp file and fsync
                FileOutputStream(targetTemp).use { fos ->
                    fos.write(envelopeText.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }

                // 2) Verify staged temp file integrity before touching active save
                verifyEnvelopeIntegrity(targetTemp.readText(Charsets.UTF_8))

                // 3) Preserve previous valid primary save as backup .bak
                if (targetPrimary.exists() && targetPrimary.length() > 0L) {
                    val prevValid = runCatching { verifyEnvelopeIntegrity(targetPrimary.readText(Charsets.UTF_8)) }.isSuccess
                    if (prevValid) {
                        val bakTmp = File(saveDir, "${targetBackup.name}.tmp")
                        targetPrimary.copyTo(bakTmp, overwrite = true)
                        atomicReplace(bakTmp, targetBackup)
                    }
                }

                // 4) Atomically promote temp file to primary save
                atomicReplace(targetTemp, targetPrimary)
                savedAt
            }.onFailure { err ->
                Log.w(TAG, "Atomic save failed for slot $slot; existing valid save preserved", err)
                runCatching { targetTemp.delete() }
            }
        }
    }

    suspend fun loadLatest(doc: WorldMapDocument): SaveLoadResult = loadFromSlot(1, doc)

    suspend fun loadFromSlot(slotIndex: Int, doc: WorldMapDocument): SaveLoadResult = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val slot = normalizeSlot(slotIndex)
            val targetPrimary = slotPrimaryFile(slot)
            val targetBackup = slotBackupFile(slot)
            val targetTemp = slotTempFile(slot)
            if (!saveDir.exists()) return@withContext SaveLoadResult.NotFound
            runCatching { if (targetTemp.exists()) targetTemp.delete() }

            val hasPrimary = targetPrimary.exists() && targetPrimary.length() > 0L
            val hasBackup = targetBackup.exists() && targetBackup.length() > 0L
            if (!hasPrimary && !hasBackup) {
                return@withContext SaveLoadResult.NotFound
            }

            var primaryError: String? = null
            var primaryTooNew = false
            if (hasPrimary) {
                val parsed = parseAndMigrateFile(targetPrimary, doc)
                when (parsed) {
                    is ParsedAttempt.Success -> {
                        return@withContext SaveLoadResult.Loaded(parsed.state, parsed.migratedFrom)
                    }
                    is ParsedAttempt.Failure -> {
                        primaryError = parsed.reason
                        primaryTooNew = parsed.isVersionTooNew
                    }
                }
            }

            if (hasBackup && !primaryTooNew) {
                val backupParsed = parseAndMigrateFile(targetBackup, doc)
                if (backupParsed is ParsedAttempt.Success) {
                    val reason = primaryError ?: "Save principal indisponível"
                    return@withContext SaveLoadResult.RecoveredFromBackup(
                        state = backupParsed.state,
                        reason = "Backup do Slot $slot restaurado automaticamente ($reason)."
                    )
                }
            }

            SaveLoadResult.CorruptedOrIncompatible(
                reason = primaryError ?: "Arquivo do Slot $slot corrompido ou incompleto.",
                isVersionTooNew = primaryTooNew
            )
        }
    }

    suspend fun deleteSlot(slotIndex: Int): Boolean = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val slot = normalizeSlot(slotIndex)
            val targetPrimary = slotPrimaryFile(slot)
            val targetBackup = slotBackupFile(slot)
            val targetTemp = slotTempFile(slot)
            var deletedAny = false
            if (targetPrimary.exists()) deletedAny = targetPrimary.delete() || deletedAny
            if (targetBackup.exists()) deletedAny = targetBackup.delete() || deletedAny
            if (targetTemp.exists()) targetTemp.delete()
            deletedAny
        }
    }

    /**
     * Reads lightweight metadata headers from all 5 save slots (1..5) for the Settings UI.
     */
    suspend fun listSlotSummaries(doc: WorldMapDocument?): List<SaveSlotSummary> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val geoById = doc?.countries?.associateBy { it.id }.orEmpty()
            (1..SAVE_SLOT_COUNT).map { slot ->
                inspectSlotSummaryLocked(slot, geoById)
            }
        }
    }

    private fun inspectSlotSummaryLocked(
        slot: Int,
        geoById: Map<String, com.example.geo.Country>
    ): SaveSlotSummary {
        val primary = slotPrimaryFile(slot)
        val backup = slotBackupFile(slot)
        val hasPrimary = primary.exists() && primary.length() > 0L
        val hasBackup = backup.exists() && backup.length() > 0L
        if (!hasPrimary && !hasBackup) {
            return SaveSlotSummary(slotIndex = slot, isOccupied = false)
        }

        val candidates = listOfNotNull(
            primary.takeIf { hasPrimary },
            backup.takeIf { hasBackup }
        )
        for (file in candidates) {
            val parsed = runCatching {
                val envelope = verifyEnvelopeIntegrity(file.readText(Charsets.UTF_8))
                val payload = envelope.getJSONObject("payload")
                val year = payload.optInt("year", SimulationConfig.INITIAL_YEAR)
                val month = payload.optInt("month", SimulationConfig.INITIAL_MONTH)
                val day = payload.optInt("day", SimulationConfig.INITIAL_DAY)
                val dateStr = if (SimCalendarDate.isValid(year, month, day)) {
                    SimCalendarDate(year, month, day).formatPtBr()
                } else {
                    SimCalendarDate.INITIAL.formatPtBr()
                }
                val playerId = payload.optString("player_country_id", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                val presidentName = payload.optString("president_name", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                val presidentAvatarId = payload.optInt("president_avatar_id", 1).coerceIn(1, 4)
                val lastSaved = payload.optLong("last_saved_at_ms", file.lastModified())

                var countryName: String? = playerId?.let { geoById[it]?.name }
                val countryIso2: String? = playerId?.let { geoById[it]?.iso2?.takeIf { iso -> iso.isNotBlank() } ?: it }
                var treasury: Double? = null
                var gdp: Double? = null

                if (playerId != null) {
                    val countriesArr = payload.optJSONArray("countries")
                    if (countriesArr != null) {
                        for (i in 0 until countriesArr.length()) {
                            val c = countriesArr.optJSONObject(i) ?: continue
                            if (c.optString("id") == playerId) {
                                if (countryName.isNullOrBlank()) {
                                    countryName = c.optString("name", playerId)
                                }
                                val econ = c.optJSONObject("economy")
                                if (econ != null) {
                                    treasury = econ.optDouble("treasury", Double.NaN).takeIf { it.isFinite() }
                                    gdp = econ.optDouble("gdp", Double.NaN).takeIf { it.isFinite() }
                                }
                                break
                            }
                        }
                    }
                }

                SaveSlotSummary(
                    slotIndex = slot,
                    isOccupied = true,
                    isCorrupted = false,
                    countryId = playerId,
                    countryName = countryName,
                    countryIso2 = countryIso2,
                    presidentName = presidentName,
                    presidentAvatarId = presidentAvatarId,
                    formattedDate = dateStr,
                    treasuryMillions = treasury,
                    gdpMillions = gdp,
                    lastSavedAtEpochMs = lastSaved
                )
            }.getOrNull()
            if (parsed != null) return parsed
        }

        return SaveSlotSummary(
            slotIndex = slot,
            isOccupied = true,
            isCorrupted = true,
            lastSavedAtEpochMs = primary.lastModified().takeIf { it > 0L } ?: backup.lastModified()
        )
    }

    /**
     * Explicit user-approved recovery: moves unreadable primary save to a timestamped
     * quarantine file instead of silently erasing it, so user data is never destroyed.
     */
    suspend fun quarantineCorruptPrimary(slotIndex: Int = 1): String? = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val targetPrimary = slotPrimaryFile(slotIndex)
            if (!targetPrimary.exists()) return@withContext null
            val quarantineName = "corrupted_slot${normalizeSlot(slotIndex)}_${System.currentTimeMillis()}.json"
            val quarantineFile = File(saveDir, quarantineName)
            val moved = runCatching { targetPrimary.renameTo(quarantineFile) }.getOrDefault(false)
            if (moved) quarantineName else null
        }
    }

    private sealed class ParsedAttempt {
        data class Success(val state: GameState, val migratedFrom: Int?) : ParsedAttempt()
        data class Failure(val reason: String, val isVersionTooNew: Boolean = false) : ParsedAttempt()
    }

    private fun parseAndMigrateFile(file: File, doc: WorldMapDocument): ParsedAttempt {
        return try {
            val raw = file.readText(Charsets.UTF_8)
            val envelope = verifyEnvelopeIntegrity(raw)
            val version = envelope.optInt("save_version", -1)
            if (version < 1) {
                return ParsedAttempt.Failure("Versão de save inválida ($version)")
            }
            if (version > SimulationConfig.CURRENT_SAVE_VERSION) {
                return ParsedAttempt.Failure(
                    reason = "Save criado por uma versão mais nova do ORBE (v$version).",
                    isVersionTooNew = true
                )
            }
            val payload = envelope.getJSONObject("payload")
            val state = deserializeGameState(payload, version, doc)
            val migratedFrom = if (version < SimulationConfig.CURRENT_SAVE_VERSION) version else null
            ParsedAttempt.Success(state, migratedFrom)
        } catch (err: Throwable) {
            ParsedAttempt.Failure(err.message ?: "Erro de leitura/validação do save")
        }
    }

    private fun verifyEnvelopeIntegrity(raw: String): JSONObject {
        val envelope = JSONObject(raw)
        val expectedCrc = envelope.optLong("checksum_crc32", -1L)
        val payloadStr = envelope.optString("payload_raw", "")
        if (expectedCrc < 0L || payloadStr.isEmpty()) {
            throw IllegalStateException("Envelope de save incompleto")
        }
        val actualCrc = CRC32().apply { update(payloadStr.toByteArray(Charsets.UTF_8)) }.value
        if (actualCrc != expectedCrc) {
            throw IllegalStateException("Checksum CRC32 inválido (save corrompido)")
        }
        val payloadObj = JSONObject(payloadStr)
        envelope.put("payload", payloadObj)
        return envelope
    }

    private fun serializeEnvelope(state: GameState): String {
        val payload = JSONObject().apply {
            put("match_id", state.matchId)
            put("player_country_id", state.playerCountryId ?: JSONObject.NULL)
            put("selected_country_id", state.selectedCountryId ?: JSONObject.NULL)
            put("president_name", state.presidentName)
            put("president_avatar_id", state.presidentAvatarId.coerceIn(1, 4))
            put("year", state.calendar.year)
            put("month", state.calendar.month)
            put("day", state.calendar.day)
            put("is_paused", state.isPaused)
            put("speed", state.speed.name)
            put("tick_count", state.tickCount)
            put("last_processed_ym", state.lastProcessedYearMonth)
            put("initial_data_version", state.initialDataVersion)
            put("last_saved_at_ms", state.lastSavedAtEpochMs)

            val countriesArr = JSONArray()
            for ((_, c) in state.countries) {
                countriesArr.put(serializeCountry(c))
            }
            put("countries", countriesArr)
            put("world_market", TradeSaveCodec.serializeWorldMarket(state.worldMarket))
            put("diplomacy", DiplomacySaveCodec.serializeDiplomacy(state.diplomacy))
            put("united_nations", NationalDevelopmentSaveCodec.serializeUnitedNations(state.unitedNations))
            put("notifications", ActionNotificationSystem.serializeNotifications(state.notifications))
        }
        val payloadRaw = payload.toString()
        val crc = CRC32().apply { update(payloadRaw.toByteArray(Charsets.UTF_8)) }.value

        return JSONObject().apply {
            put("save_version", SimulationConfig.CURRENT_SAVE_VERSION)
            put("checksum_crc32", crc)
            put("payload_raw", payloadRaw)
        }.toString()
    }

    private fun serializeCountry(c: CountrySimState): JSONObject = JSONObject().apply {
        put("id", c.countryId)
        put("name", c.displayName)
        put("is_player", c.isPlayerCountry)
        if (c.population != null) put("pop", c.population) else put("pop", JSONObject.NULL)
        put("data_ver", c.initialDataVersion)
        put("flags", JSONArray(c.flags.toList()))
        put("economy", serializeEconomy(c.economy))
        put("government", serializeGovernment(c.government))
        put("population_state", serializePopulation(c.populationState))
        put("trade", TradeSaveCodec.serializeCountryTrade(c.trade))
        put("development", NationalDevelopmentSaveCodec.serializeDevelopment(c.development))
    }

    private fun serializePopulation(p: PopulationState): JSONObject = JSONObject().apply {
        put("ver", p.populationVersion)
        put("source", p.dataSource)
        put("fallback", p.isScenarioFallbackPopulation)
        put("total", p.totalPopulation)
        put("growth", p.populationGrowthRate)
        put("births", p.birthsPerPeriod)
        put("deaths", p.deathsPerPeriod)
        put("age_0_14", p.ageGroups.age0to14)
        put("age_15_64", p.ageGroups.age15to64)
        put("age_65_plus", p.ageGroups.age65Plus)
        put("part", p.laborParticipationRate)
        put("labor", p.laborForce)
        put("emp", p.employedPopulation)
        put("unemp", p.unemployedPopulation)
        put("health", p.healthIndex)
        put("edu", p.educationIndex)
        put("living", p.livingStandardIndex)
        put("poverty", p.povertyRate)
        put("mig_en", p.migrationEnabled)
        put("mig_bal", p.migrationBalance)
        put("last_pop_ym", p.lastPopulationProcessedYearMonth)

        val histArr = JSONArray()
        val tail = if (p.history.size > PopulationConfig.MAX_HISTORY_MONTHS) {
            p.history.takeLast(PopulationConfig.MAX_HISTORY_MONTHS)
        } else {
            p.history
        }
        for (h in tail) {
            histArr.put(JSONObject().apply {
                put("ym", h.yearMonth)
                put("tot", h.totalPopulation)
                put("b", h.births)
                put("d", h.deaths)
                put("m", h.migrationBalance)
                put("u", h.unemploymentRate)
                put("liv", h.livingStandardIndex)
                put("pov", h.povertyRate)
            })
        }
        put("history", histArr)
    }

    private fun serializeGovernment(g: GovernmentState): JSONObject = JSONObject().apply {
        put("ver", g.governmentVersion)
        put("origin", g.dataOrigin)
        put("type", g.governmentType.name)
        put("leader_title", g.leaderTitle)
        if (g.leaderName != null) put("leader_name", g.leaderName) else put("leader_name", JSONObject.NULL)
        put("simplified", g.isSimplifiedScenario)
        put("approval", g.approvalRating)
        put("stability", g.stability)
        put("last_gov_ym", g.lastGovernmentProcessedYearMonth)
        put("flags", JSONArray(g.flags.toList()))

        val minArr = JSONArray()
        for (m in g.ministries) {
            minArr.put(JSONObject().apply {
                put("id", m.ministryId)
                put("prio", m.priority.name)
                put("budget", m.allocatedBudgetMonthly)
            })
        }
        put("ministries", minArr)

        val polArr = JSONArray()
        for (p in g.activePolicies) {
            polArr.put(JSONObject().apply {
                put("id", p.policyId)
                put("ministry", p.ministryId)
                put("started_ym", p.startedYearMonth)
                if (p.remainingMonths != null) put("rem", p.remainingMonths) else put("rem", JSONObject.NULL)
                put("cost", p.monthlyRecurringCost)
                put("intensity", p.intensity)
            })
        }
        put("active_policies", polArr)

        val cdObj = JSONObject()
        for ((pid, months) in g.policyCooldowns) {
            cdObj.put(pid, months)
        }
        put("cooldowns", cdObj)
        put("political", serializePolitical(g.political))
    }

    private fun serializePolitical(p: PoliticalState): JSONObject = JSONObject().apply {
        put("ver", p.politicalVersion)
        put("origin", p.dataOrigin)
        put("app", p.approvalRating)
        put("stab", p.stability)
        put("trust", p.governmentTrust)
        put("legit", p.institutionalLegitimacy)
        put("last_pol_ym", p.lastPoliticalProcessedYearMonth)
        put("groups", JSONObject().apply {
            put("w", p.groupApprovals.workers)
            put("m", p.groupApprovals.middleClass)
            put("p", p.groupApprovals.productiveSector)
        })
        put("trends", JSONObject().apply {
            put("app", p.trends.approvalDelta)
            put("stab", p.trends.stabilityDelta)
            put("tr", p.trends.trustDelta)
            put("leg", p.trends.legitimacyDelta)
            put("w", p.trends.workersDelta)
            put("m", p.trends.middleClassDelta)
            put("p", p.trends.productiveSectorDelta)
        })
        val facArr = JSONArray()
        for (f in p.recentFactors.take(PoliticalConfig.MAX_RECENT_FACTORS)) {
            facArr.put(JSONObject().apply {
                put("k", f.factorKey)
                put("lbl", f.labelPt)
                put("tgt", f.target.name)
                put("imp", f.impact)
                put("ym", f.yearMonth)
            })
        }
        put("factors", facArr)

        val histArr = JSONArray()
        for (h in p.history.takeLast(PoliticalConfig.MAX_HISTORY_MONTHS)) {
            histArr.put(JSONObject().apply {
                put("ym", h.yearMonth)
                put("app", h.approval)
                put("stab", h.stability)
                put("tr", h.trust)
                put("leg", h.legitimacy)
                put("ad", h.approvalDelta)
                put("sd", h.stabilityDelta)
                put("cause", h.primaryCausePt)
                put("cimp", h.primaryCauseImpact)
            })
        }
        put("history", histArr)
    }

    private fun serializeEconomy(e: EconomyState): JSONObject = JSONObject().apply {
        put("ver", e.economyVersion)
        put("origin", e.dataOrigin)
        put("gdp", e.gdp)
        put("real_gdp", e.realGdp)
        put("treasury", e.treasury)
        put("tax_rate", e.taxRate)
        put("debt", e.publicDebt)
        put("interest", e.debtInterestRate)
        put("inflation", e.inflationRate)
        put("growth", e.economicGrowthRate)
        put("balance", e.budgetBalance)

        put("rev", JSONObject().apply {
            put("act", e.revenue.economicActivity)
            put("cons", e.revenue.consumption)
            put("res", e.revenue.naturalResources)
            put("oth", e.revenue.other)
        })
        put("exp", JSONObject().apply {
            put("adm", e.expenses.publicAdministration)
            put("srv", e.expenses.basicServices)
            put("inf", e.expenses.infrastructureMaintenance)
            put("def", e.expenses.defenseAggregate)
            put("int", e.expenses.debtInterest)
            put("oth", e.expenses.other)
        })
        val resArr = JSONArray()
        for (r in e.resources) {
            resArr.put(JSONObject().apply {
                put("type", r.type.name)
                put("stock", r.stock)
                put("prod", r.monthlyProduction)
                put("cons", r.monthlyConsumption)
                put("val", r.baseUnitValue)
            })
        }
        put("resources", resArr)

        val histArr = JSONArray()
        val tail = if (e.history.size > EconomyConfig.MAX_HISTORY_MONTHS) {
            e.history.takeLast(EconomyConfig.MAX_HISTORY_MONTHS)
        } else {
            e.history
        }
        for (h in tail) {
            histArr.put(JSONObject().apply {
                put("ym", h.yearMonth)
                put("gdp", h.gdp)
                put("rgdp", h.realGdp)
                put("rev", h.revenue)
                put("exp", h.expenses)
                put("bal", h.budgetBalance)
                put("debt", h.publicDebt)
                put("inf", h.inflationRate)
                put("gr", h.growthRate)
            })
        }
        put("history", histArr)
    }

    private fun deserializeGameState(
        payload: JSONObject,
        saveVersion: Int,
        doc: WorldMapDocument
    ): GameState {
        val year = payload.optInt("year", SimulationConfig.INITIAL_YEAR)
        val month = payload.optInt("month", SimulationConfig.INITIAL_MONTH)
        val day = payload.optInt("day", SimulationConfig.INITIAL_DAY)
        if (!SimCalendarDate.isValid(year, month, day)) {
            throw IllegalStateException("Data simulada inválida no save: $year-$month-$day")
        }
        val calendar = SimCalendarDate(year, month, day)
        val matchId = payload.optString("match_id", "").ifEmpty { UUID.randomUUID().toString() }
        val playerCountryId = payload.optString("player_country_id", "").takeIf { it.isNotEmpty() && it != "null" }
        val selectedCountryId = payload.optString("selected_country_id", "").takeIf { it.isNotEmpty() && it != "null" }
        val presidentName = payload.optString("president_name", "").takeIf { it != "null" }.orEmpty().trim().take(32)
        val presidentAvatarId = payload.optInt("president_avatar_id", 1).coerceIn(1, 4)
        val isPaused = payload.optBoolean("is_paused", true)
        val speed = SimSpeed.fromNameOrDefault(payload.optString("speed", SimSpeed.X1.name))
        val tickCount = payload.optLong("tick_count", 0L).coerceAtLeast(0L)
        val lastProcessedYm = payload.optInt("last_processed_ym", calendar.yearMonthKey)
        val dataVersion = payload.optString("initial_data_version", SimulationConfig.INITIAL_DATA_VERSION)
        val lastSavedMs = payload.optLong("last_saved_at_ms", 0L)

        val geoById = doc.countries.associateBy { it.id }
        val countriesMap = LinkedHashMap<String, CountrySimState>()
        val countriesArr = payload.optJSONArray("countries") ?: JSONArray()

        for (i in 0 until countriesArr.length()) {
            val obj = countriesArr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").ifEmpty { continue }
            val geoCountry = geoById[id]
            val name = obj.optString("name", geoCountry?.name ?: id)
            val isPlayer = obj.optBoolean("is_player", id == playerCountryId)
            val pop = if (obj.isNull("pop")) geoCountry?.pop?.takeIf { it > 0L } else obj.optLong("pop", 0L).takeIf { it > 0L }
            val cDataVer = obj.optString("data_ver", dataVersion)
            val flags = HashSet<String>()
            val flagsArr = obj.optJSONArray("flags")
            if (flagsArr != null) {
                for (fi in 0 until flagsArr.length()) {
                    flagsArr.optString(fi).takeIf { it.isNotEmpty() }?.let { flags.add(it) }
                }
            }

            // Stage 1 -> Stage 2 migration: hydrate EconomyState cleanly if absent
            val econObj = if (saveVersion >= 2) obj.optJSONObject("economy") else null
            val economy = if (econObj != null) {
                deserializeEconomy(id, econObj)
            } else if (geoCountry != null) {
                EconomySystem.createInitialEconomy(geoCountry, initialYearMonth = calendar.yearMonthKey)
            } else {
                createMinimalFallbackEconomy(id, calendar.yearMonthKey)
            }

            // Stage 1/2/3 -> Stage 4 migration: hydrate PopulationState first so Stage 5 political migration has full social data
            val popObj = if (saveVersion >= 4) obj.optJSONObject("population_state") else null
            val populationState = if (popObj != null) {
                deserializePopulation(
                    countryId = id,
                    obj = popObj,
                    fallbackTotal = pop ?: geoCountry?.pop?.takeIf { it > 0L } ?: 250_000L,
                    fallbackLastYm = lastProcessedYm
                )
            } else if (geoCountry != null) {
                PopulationSystem.createInitialPopulation(
                    country = geoCountry,
                    economy = economy,
                    initialYearMonth = lastProcessedYm
                )
            } else {
                PopulationSystem.createFallbackPopulation(
                    countryId = id,
                    existingPopulation = pop,
                    economy = economy,
                    initialYearMonth = lastProcessedYm
                )
            }

            // Stage 1/2 -> Stage 3 & Stage 5 migration: hydrate GovernmentState + PoliticalState cleanly
            val govObj = if (saveVersion >= 3) obj.optJSONObject("government") else null
            val government = if (govObj != null) {
                deserializeGovernment(
                    countryId = id,
                    obj = govObj,
                    economy = economy,
                    population = populationState,
                    isPlayer = isPlayer,
                    fallbackLastYm = lastProcessedYm,
                    saveVersion = saveVersion
                )
            } else if (geoCountry != null) {
                GovernmentSystem.createInitialGovernment(
                    country = geoCountry,
                    economy = economy,
                    isPlayer = isPlayer,
                    initialYearMonth = lastProcessedYm,
                    population = populationState
                )
            } else {
                GovernmentSystem.createFallbackGovernment(
                    countryId = id,
                    economy = economy,
                    isPlayer = isPlayer,
                    initialYearMonth = lastProcessedYm,
                    population = populationState
                )
            }

            // Stage 1..5 -> Stage 6 migration: hydrate TradeState cleanly preserving saved economy & geo
            val tradeObj = if (saveVersion >= 6) obj.optJSONObject("trade") else null
            val tradeState = if (tradeObj != null) {
                TradeSaveCodec.deserializeCountryTrade(
                    countryId = id,
                    obj = tradeObj,
                    economy = economy,
                    government = government,
                    fallbackLastYm = lastProcessedYm
                )
            } else if (geoCountry != null) {
                TradeSystem.createInitialTradeState(
                    country = geoCountry,
                    economy = economy,
                    government = government,
                    initialYearMonth = lastProcessedYm
                )
            } else {
                TradeSystem.createFallbackTradeState(
                    countryId = id,
                    economy = economy,
                    government = government,
                    initialYearMonth = lastProcessedYm
                )
            }

            // Stage 1..7 -> Stage 8 migration: hydrate interconnected NationalDevelopmentState cleanly
            val devObj = if (saveVersion >= 8) obj.optJSONObject("development") else null
            val devState = if (devObj != null) {
                NationalDevelopmentSaveCodec.deserializeDevelopment(
                    countryId = id,
                    obj = devObj,
                    economy = economy,
                    government = government,
                    population = populationState,
                    trade = tradeState
                )
            } else {
                NationalDevelopmentSystem.createInitialDevelopmentState(
                    countryId = id,
                    economy = economy,
                    government = government,
                    population = populationState,
                    trade = tradeState
                )
            }

            countriesMap[id] = CountrySimState(
                countryId = id,
                displayName = name,
                isPlayerCountry = isPlayer,
                population = populationState.totalPopulation,
                initialDataVersion = cDataVer,
                flags = flags,
                economy = economy,
                government = government,
                populationState = populationState,
                trade = tradeState,
                development = devState
            )
        }

        val worldMarketObj = if (saveVersion >= 6) payload.optJSONObject("world_market") else null
        val worldMarket = if (worldMarketObj != null) {
            TradeSaveCodec.deserializeWorldMarket(worldMarketObj, fallbackYearMonth = lastProcessedYm)
        } else {
            TradeSystem.createInitialWorldMarket(countriesMap, initialYearMonth = lastProcessedYm)
        }

        // Stage 1..6 -> Stage 7 migration: hydrate clean DiplomacyWorldState when absent
        val diploObj = if (saveVersion >= 7) payload.optJSONObject("diplomacy") else null
        val diplomacy = if (diploObj != null) {
            DiplomacySaveCodec.deserializeDiplomacy(
                obj = diploObj,
                validCountryIds = countriesMap.keys,
                fallbackYearMonth = lastProcessedYm
            )
        } else {
            DiplomacySystem.createInitialDiplomacyState(initialYearMonth = lastProcessedYm)
        }

        // Stage 1..7 -> Stage 8 migration: hydrate clean UnitedNationsState when absent
        val unObj = if (saveVersion >= 8) payload.optJSONObject("united_nations") else null
        val unitedNations = if (unObj != null) {
            NationalDevelopmentSaveCodec.deserializeUnitedNations(unObj, countriesMap)
        } else {
            UnitedNationsSystem.createInitialUnState(countriesMap)
        }

        val notifications = ActionNotificationSystem.deserializeNotifications(
            payload.optJSONArray("notifications")
        )

        return GameState(
            saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
            matchId = matchId,
            playerCountryId = playerCountryId,
            selectedCountryId = selectedCountryId,
            presidentName = presidentName,
            presidentAvatarId = presidentAvatarId,
            calendar = calendar,
            isPaused = isPaused,
            speed = speed,
            tickCount = tickCount,
            lastProcessedYearMonth = lastProcessedYm,
            initialDataVersion = dataVersion,
            lastSavedAtEpochMs = lastSavedMs,
            countries = countriesMap,
            worldMarket = worldMarket,
            diplomacy = diplomacy,
            unitedNations = unitedNations,
            notifications = notifications
        )
    }

    private fun deserializeEconomy(countryId: String, obj: JSONObject): EconomyState {
        val gdp = finiteOr(obj.optDouble("gdp", 1000.0), 1000.0).coerceIn(EconomyConfig.MIN_GDP_MILLIONS, EconomyConfig.MAX_GDP_MILLIONS)
        val realGdp = finiteOr(obj.optDouble("real_gdp", gdp), gdp).coerceIn(EconomyConfig.MIN_GDP_MILLIONS, EconomyConfig.MAX_GDP_MILLIONS)
        val treasury = finiteOr(obj.optDouble("treasury", 0.0), 0.0).coerceAtLeast(0.0)
        val taxRate = finiteOr(obj.optDouble("tax_rate", EconomyConfig.DEFAULT_TAX_RATE), EconomyConfig.DEFAULT_TAX_RATE)
            .coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
        val debt = finiteOr(obj.optDouble("debt", 0.0), 0.0).coerceAtLeast(0.0)
        val interest = finiteOr(obj.optDouble("interest", EconomyConfig.BASE_INTEREST_RATE_ANNUAL), EconomyConfig.BASE_INTEREST_RATE_ANNUAL)
            .coerceIn(EconomyConfig.MIN_INTEREST_RATE_ANNUAL, EconomyConfig.MAX_INTEREST_RATE_ANNUAL)
        val inflation = finiteOr(obj.optDouble("inflation", EconomyConfig.TARGET_INFLATION_ANNUAL), EconomyConfig.TARGET_INFLATION_ANNUAL)
            .coerceIn(EconomyConfig.MIN_INFLATION_ANNUAL, EconomyConfig.MAX_INFLATION_ANNUAL)
        val growth = finiteOr(obj.optDouble("growth", EconomyConfig.BASE_REAL_GROWTH_ANNUAL), EconomyConfig.BASE_REAL_GROWTH_ANNUAL)
            .coerceIn(EconomyConfig.MIN_REAL_GROWTH_ANNUAL, EconomyConfig.MAX_REAL_GROWTH_ANNUAL)

        val revObj = obj.optJSONObject("rev")
        val revenue = if (revObj != null) {
            RevenueBreakdown(
                economicActivity = finiteOr(revObj.optDouble("act", 0.0), 0.0).coerceAtLeast(0.0),
                consumption = finiteOr(revObj.optDouble("cons", 0.0), 0.0).coerceAtLeast(0.0),
                naturalResources = finiteOr(revObj.optDouble("res", 0.0), 0.0).coerceAtLeast(0.0),
                other = finiteOr(revObj.optDouble("oth", 0.0), 0.0).coerceAtLeast(0.0)
            )
        } else RevenueBreakdown()

        val expObj = obj.optJSONObject("exp")
        val expenses = if (expObj != null) {
            ExpenseBreakdown(
                publicAdministration = finiteOr(expObj.optDouble("adm", 0.0), 0.0).coerceAtLeast(0.0),
                basicServices = finiteOr(expObj.optDouble("srv", 0.0), 0.0).coerceAtLeast(0.0),
                infrastructureMaintenance = finiteOr(expObj.optDouble("inf", 0.0), 0.0).coerceAtLeast(0.0),
                defenseAggregate = finiteOr(expObj.optDouble("def", 0.0), 0.0).coerceAtLeast(0.0),
                debtInterest = finiteOr(expObj.optDouble("int", 0.0), 0.0).coerceAtLeast(0.0),
                other = finiteOr(expObj.optDouble("oth", 0.0), 0.0).coerceAtLeast(0.0)
            )
        } else ExpenseBreakdown()

        val resourcesByType = LinkedHashMap<NationalResourceType, ResourceState>(NationalResourceType.entries.size)
        val resArr = obj.optJSONArray("resources")
        if (resArr != null) {
            for (i in 0 until resArr.length()) {
                val r = resArr.optJSONObject(i) ?: continue
                val type = NationalResourceType.fromStableIdOrName(r.optString("type")) ?: continue
                resourcesByType[type] = ResourceState(
                    type = type,
                    stock = finiteOr(r.optDouble("stock", 0.0), 0.0).coerceAtLeast(0.0),
                    monthlyProduction = finiteOr(r.optDouble("prod", 0.0), 0.0).coerceAtLeast(0.0),
                    monthlyConsumption = finiteOr(r.optDouble("cons", 0.0), 0.0).coerceAtLeast(0.0),
                    baseUnitValue = finiteOr(r.optDouble("val", type.baseUnitValueMillions), type.baseUnitValueMillions).coerceAtLeast(0.01)
                )
            }
        }
        // Seamless v2..v5 -> v6 resource completion: preserve existing Energy/Minerals/Food and hydrate missing commodities
        if (resourcesByType.size < NationalResourceType.entries.size) {
            val defaults = EconomySystem.createInitialResources(gdp, areaScale = 4.0, hash = kotlin.math.abs(countryId.hashCode()))
            for (def in defaults) {
                if (!resourcesByType.containsKey(def.type)) {
                    resourcesByType[def.type] = def
                }
            }
        }
        val resources = NationalResourceType.entries.mapNotNull { resourcesByType[it] }

        val history = ArrayList<MonthlyEconomyRecord>()
        val histArr = obj.optJSONArray("history")
        if (histArr != null) {
            for (i in 0 until histArr.length()) {
                val h = histArr.optJSONObject(i) ?: continue
                history.add(
                    MonthlyEconomyRecord(
                        yearMonth = h.optInt("ym", SimCalendarDate.INITIAL.yearMonthKey),
                        gdp = finiteOr(h.optDouble("gdp", gdp), gdp),
                        realGdp = finiteOr(h.optDouble("rgdp", realGdp), realGdp),
                        revenue = finiteOr(h.optDouble("rev", 0.0), 0.0),
                        expenses = finiteOr(h.optDouble("exp", 0.0), 0.0),
                        budgetBalance = finiteOr(h.optDouble("bal", 0.0), 0.0),
                        publicDebt = finiteOr(h.optDouble("debt", 0.0), 0.0),
                        inflationRate = finiteOr(h.optDouble("inf", inflation), inflation),
                        growthRate = finiteOr(h.optDouble("gr", growth), growth)
                    )
                )
            }
        }

        return EconomyState(
            countryId = countryId,
            gdp = gdp,
            realGdp = realGdp,
            treasury = treasury,
            taxRate = taxRate,
            revenue = revenue,
            expenses = expenses,
            budgetBalance = revenue.total - expenses.total,
            publicDebt = debt,
            debtInterestRate = interest,
            inflationRate = inflation,
            economicGrowthRate = growth,
            resources = resources,
            history = history.takeLast(EconomyConfig.MAX_HISTORY_MONTHS),
            economyVersion = obj.optInt("ver", EconomyConfig.ECONOMY_VERSION),
            dataOrigin = obj.optString("origin", EconomyConfig.DATA_ORIGIN)
        )
    }

    private fun deserializeGovernment(
        countryId: String,
        obj: JSONObject,
        economy: EconomyState,
        population: PopulationState,
        isPlayer: Boolean,
        fallbackLastYm: Int,
        saveVersion: Int
    ): GovernmentState {
        val govType = GovernmentType.fromNameOrDefault(obj.optString("type", ""))
        val leaderTitle = obj.optString("leader_title", govType.defaultLeaderTitlePt)
            .ifBlank { govType.defaultLeaderTitlePt }
        val leaderName = if (obj.isNull("leader_name")) {
            null
        } else {
            obj.optString("leader_name", "").takeIf { it.isNotBlank() && it != "null" }
        }
        val approval = finiteOr(obj.optDouble("approval", 56.0), 56.0)
            .coerceIn(GovernmentConfig.APPROVAL_MIN, GovernmentConfig.APPROVAL_MAX)
        val stability = finiteOr(obj.optDouble("stability", 62.0), 62.0)
            .coerceIn(GovernmentConfig.STABILITY_MIN, GovernmentConfig.STABILITY_MAX)
        val lastGovYm = obj.optInt("last_gov_ym", fallbackLastYm)

        val flags = HashSet<String>()
        val flagsArr = obj.optJSONArray("flags")
        if (flagsArr != null) {
            for (i in 0 until flagsArr.length()) {
                flagsArr.optString(i).takeIf { it.isNotBlank() }?.let { flags.add(it) }
            }
        }

        val ministries = ArrayList<MinistryState>(MinistryId.entries.size)
        val minArr = obj.optJSONArray("ministries")
        if (minArr != null) {
            for (i in 0 until minArr.length()) {
                val m = minArr.optJSONObject(i) ?: continue
                val mId = m.optString("id", "").ifBlank { continue }
                val prio = MinistryPriority.fromNameOrDefault(m.optString("prio", ""))
                val budget = finiteOr(m.optDouble("budget", 0.0), 0.0).coerceAtLeast(0.0)
                ministries.add(MinistryState(ministryId = mId, priority = prio, allocatedBudgetMonthly = budget))
            }
        }

        val activePolicies = ArrayList<ActivePolicyState>()
        val polArr = obj.optJSONArray("active_policies")
        if (polArr != null) {
            for (i in 0 until polArr.length()) {
                val p = polArr.optJSONObject(i) ?: continue
                val pid = p.optString("id", "").ifBlank { continue }
                val mid = p.optString("ministry", "")
                val startedYm = p.optInt("started_ym", fallbackLastYm)
                val rem = if (p.isNull("rem")) null else p.optInt("rem", 1)
                val cost = finiteOr(p.optDouble("cost", 0.0), 0.0).coerceAtLeast(0.0)
                val intensity = finiteOr(p.optDouble("intensity", 1.0), 1.0).coerceIn(0.5, 1.5)
                activePolicies.add(
                    ActivePolicyState(
                        policyId = pid,
                        ministryId = mid,
                        startedYearMonth = startedYm,
                        remainingMonths = rem,
                        monthlyRecurringCost = cost,
                        intensity = intensity
                    )
                )
            }
        }

        val cooldowns = LinkedHashMap<String, Int>()
        val cdObj = obj.optJSONObject("cooldowns")
        if (cdObj != null) {
            val keys = cdObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val months = cdObj.optInt(key, 0)
                if (months > 0) cooldowns[key] = months
            }
        }

        val polObj = if (saveVersion >= 5) obj.optJSONObject("political") else null
        val political = if (polObj != null) {
            deserializePolitical(
                countryId = countryId,
                obj = polObj,
                fallbackApproval = approval,
                fallbackStability = stability,
                fallbackLastYm = maxOf(lastGovYm, fallbackLastYm)
            )
        } else {
            // Automatic migration from v3/v4 -> v5: preserve saved approval & stability faithfully
            PoliticalSystem.createInitialPoliticalState(
                countryId = countryId,
                baseApproval = approval,
                baseStability = stability,
                economy = economy,
                population = population,
                initialYearMonth = maxOf(lastGovYm, fallbackLastYm)
            )
        }

        val raw = GovernmentState(
            countryId = countryId,
            governmentType = govType,
            leaderTitle = leaderTitle,
            leaderName = leaderName,
            isSimplifiedScenario = !isPlayer,
            ministries = ministries,
            activePolicies = activePolicies,
            approvalRating = political.approvalRating,
            stability = political.stability,
            political = political,
            policyCooldowns = cooldowns,
            flags = flags,
            lastGovernmentProcessedYearMonth = lastGovYm,
            governmentVersion = obj.optInt("ver", GovernmentConfig.GOVERNMENT_VERSION),
            dataOrigin = obj.optString("origin", GovernmentConfig.DATA_ORIGIN)
        )
        return GovernmentSystem.sanitizeGovernment(raw, economy, isPlayer)
    }

    private fun deserializePolitical(
        countryId: String,
        obj: JSONObject,
        fallbackApproval: Double,
        fallbackStability: Double,
        fallbackLastYm: Int
    ): PoliticalState {
        val app = finiteOr(obj.optDouble("app", fallbackApproval), fallbackApproval)
            .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
        val stab = finiteOr(obj.optDouble("stab", fallbackStability), fallbackStability)
            .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
        val trustDefault = (app * 0.55 + stab * 0.45).coerceIn(0.0, 100.0)
        val trust = finiteOr(obj.optDouble("trust", trustDefault), trustDefault)
            .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
        val legitDefault = (stab * 0.72 + trust * 0.28).coerceIn(0.0, 100.0)
        val legit = finiteOr(obj.optDouble("legit", legitDefault), legitDefault)
            .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
        val lastPolYm = obj.optInt("last_pol_ym", fallbackLastYm)

        val grpObj = obj.optJSONObject("groups")
        val groups = if (grpObj != null) {
            SocialGroupApprovals(
                workers = finiteOr(grpObj.optDouble("w", app), app),
                middleClass = finiteOr(grpObj.optDouble("m", app), app),
                productiveSector = finiteOr(grpObj.optDouble("p", app), app)
            ).sanitized()
        } else {
            SocialGroupApprovals(app, app, app)
        }

        val trObj = obj.optJSONObject("trends")
        val trends = if (trObj != null) {
            PoliticalTrends(
                approvalDelta = finiteOr(trObj.optDouble("app", 0.0), 0.0),
                stabilityDelta = finiteOr(trObj.optDouble("stab", 0.0), 0.0),
                trustDelta = finiteOr(trObj.optDouble("tr", 0.0), 0.0),
                legitimacyDelta = finiteOr(trObj.optDouble("leg", 0.0), 0.0),
                workersDelta = finiteOr(trObj.optDouble("w", 0.0), 0.0),
                middleClassDelta = finiteOr(trObj.optDouble("m", 0.0), 0.0),
                productiveSectorDelta = finiteOr(trObj.optDouble("p", 0.0), 0.0)
            ).sanitized()
        } else {
            PoliticalTrends()
        }

        val factors = ArrayList<PoliticalFactorImpact>()
        val facArr = obj.optJSONArray("factors")
        if (facArr != null) {
            for (i in 0 until facArr.length()) {
                val f = facArr.optJSONObject(i) ?: continue
                val lbl = f.optString("lbl", "").ifBlank { continue }
                val imp = finiteOr(f.optDouble("imp", 0.0), 0.0)
                factors.add(
                    PoliticalFactorImpact(
                        factorKey = f.optString("k", "factor_$i"),
                        labelPt = lbl,
                        target = PoliticalMetricTarget.fromNameOrDefault(f.optString("tgt", "")),
                        impact = imp,
                        yearMonth = f.optInt("ym", lastPolYm)
                    )
                )
            }
        }

        val history = ArrayList<PoliticalHistoryEntry>()
        val histArr = obj.optJSONArray("history")
        if (histArr != null) {
            for (i in 0 until histArr.length()) {
                val h = histArr.optJSONObject(i) ?: continue
                history.add(
                    PoliticalHistoryEntry(
                        yearMonth = h.optInt("ym", lastPolYm),
                        approval = finiteOr(h.optDouble("app", app), app),
                        stability = finiteOr(h.optDouble("stab", stab), stab),
                        trust = finiteOr(h.optDouble("tr", trust), trust),
                        legitimacy = finiteOr(h.optDouble("leg", legit), legit),
                        approvalDelta = finiteOr(h.optDouble("ad", 0.0), 0.0),
                        stabilityDelta = finiteOr(h.optDouble("sd", 0.0), 0.0),
                        primaryCausePt = h.optString("cause", "Cenário político estável"),
                        primaryCauseImpact = finiteOr(h.optDouble("cimp", 0.0), 0.0)
                    )
                )
            }
        }

        val raw = PoliticalState(
            countryId = countryId,
            approvalRating = app,
            stability = stab,
            governmentTrust = trust,
            institutionalLegitimacy = legit,
            groupApprovals = groups,
            trends = trends,
            recentFactors = factors,
            history = history,
            lastPoliticalProcessedYearMonth = lastPolYm,
            politicalVersion = obj.optInt("ver", PoliticalConfig.POLITICAL_VERSION),
            dataOrigin = obj.optString("origin", PoliticalConfig.DATA_ORIGIN)
        )
        return PoliticalSystem.sanitizePolitical(raw, fallbackApproval, fallbackStability)
    }

    private fun deserializePopulation(
        countryId: String,
        obj: JSONObject,
        fallbackTotal: Long,
        fallbackLastYm: Int
    ): PopulationState {
        val total = obj.optLong("total", fallbackTotal).coerceAtLeast(0L)
        val raw0 = obj.optLong("age_0_14", -1L)
        val raw15 = obj.optLong("age_15_64", -1L)
        val raw65 = obj.optLong("age_65_plus", -1L)
        val ageGroups = if (raw0 >= 0L && raw15 >= 0L && raw65 >= 0L) {
            AgeGroupDistribution.reconcile(raw0, raw15, raw65, total)
        } else {
            AgeGroupDistribution.fromShares(total, 0.24, 0.11)
        }

        val participation = finiteOr(obj.optDouble("part", 0.62), 0.62)
            .coerceIn(PopulationConfig.MIN_PARTICIPATION_RATE, PopulationConfig.MAX_PARTICIPATION_RATE)
        val laborForce = obj.optLong("labor", -1L).let { lf ->
            if (lf >= 0L) lf.coerceIn(0L, ageGroups.age15to64)
            else (ageGroups.age15to64 * participation).toLong().coerceIn(0L, ageGroups.age15to64)
        }
        val employed = obj.optLong("emp", -1L).let { e ->
            if (e >= 0L) e.coerceIn(0L, laborForce)
            else (laborForce * 0.92).toLong().coerceIn(0L, laborForce)
        }
        val unemployed = (laborForce - employed).coerceAtLeast(0L)
        val empRate = if (laborForce > 0L) employed.toDouble() / laborForce.toDouble() else 0.0
        val unempRate = if (laborForce > 0L) unemployed.toDouble() / laborForce.toDouble() else 0.0

        val history = ArrayList<MonthlyPopulationRecord>()
        val histArr = obj.optJSONArray("history")
        if (histArr != null) {
            for (i in 0 until histArr.length()) {
                val h = histArr.optJSONObject(i) ?: continue
                history.add(
                    MonthlyPopulationRecord(
                        yearMonth = h.optInt("ym", fallbackLastYm),
                        totalPopulation = h.optLong("tot", total).coerceAtLeast(0L),
                        births = h.optLong("b", 0L).coerceAtLeast(0L),
                        deaths = h.optLong("d", 0L).coerceAtLeast(0L),
                        migrationBalance = h.optLong("m", 0L),
                        unemploymentRate = finiteOr(h.optDouble("u", unempRate), unempRate).coerceIn(0.0, 1.0),
                        livingStandardIndex = finiteOr(h.optDouble("liv", 55.0), 55.0).coerceIn(0.0, 100.0),
                        povertyRate = finiteOr(h.optDouble("pov", 20.0), 20.0).coerceIn(0.0, 100.0)
                    )
                )
            }
        }

        val raw = PopulationState(
            countryId = countryId,
            totalPopulation = total,
            populationGrowthRate = finiteOr(obj.optDouble("growth", 0.0), 0.0),
            birthsPerPeriod = obj.optLong("births", 0L).coerceAtLeast(0L),
            deathsPerPeriod = obj.optLong("deaths", 0L).coerceAtLeast(0L),
            ageGroups = ageGroups,
            laborParticipationRate = participation,
            laborForce = laborForce,
            employedPopulation = employed,
            unemployedPopulation = unemployed,
            employmentRate = empRate,
            unemploymentRate = unempRate,
            healthIndex = finiteOr(obj.optDouble("health", 55.0), 55.0),
            educationIndex = finiteOr(obj.optDouble("edu", 55.0), 55.0),
            livingStandardIndex = finiteOr(obj.optDouble("living", 55.0), 55.0),
            povertyRate = finiteOr(obj.optDouble("poverty", 20.0), 20.0),
            migrationEnabled = obj.optBoolean("mig_en", PopulationConfig.DEFAULT_MIGRATION_ENABLED),
            migrationBalance = obj.optLong("mig_bal", 0L),
            lastPopulationProcessedYearMonth = obj.optInt("last_pop_ym", fallbackLastYm),
            history = history,
            populationVersion = obj.optInt("ver", PopulationConfig.POPULATION_VERSION),
            dataSource = obj.optString("source", PopulationConfig.DATA_SOURCE_NATURAL_EARTH),
            isScenarioFallbackPopulation = obj.optBoolean("fallback", false)
        )
        return PopulationSystem.sanitizePopulation(raw)
    }

    private fun createMinimalFallbackEconomy(countryId: String, ym: Int): EconomyState {
        val gdp = 500.0
        val rev = RevenueBreakdown(economicActivity = 6.0, consumption = 4.0, naturalResources = 0.5, other = 0.3)
        val exp = ExpenseBreakdown(publicAdministration = 2.2, basicServices = 4.1, infrastructureMaintenance = 1.7, defenseAggregate = 1.0, debtInterest = 0.6, other = 0.6)
        return EconomyState(
            countryId = countryId,
            gdp = gdp,
            realGdp = gdp,
            treasury = 25.0,
            taxRate = EconomyConfig.DEFAULT_TAX_RATE,
            revenue = rev,
            expenses = exp,
            budgetBalance = rev.total - exp.total,
            publicDebt = 180.0,
            debtInterestRate = EconomyConfig.BASE_INTEREST_RATE_ANNUAL,
            inflationRate = EconomyConfig.TARGET_INFLATION_ANNUAL,
            economicGrowthRate = EconomyConfig.BASE_REAL_GROWTH_ANNUAL,
            resources = NationalResourceType.entries.map { ResourceState(it, 60.0, 10.0, 9.5) },
            history = listOf(MonthlyEconomyRecord(ym, gdp, gdp, rev.total, exp.total, rev.total - exp.total, 180.0, EconomyConfig.TARGET_INFLATION_ANNUAL, EconomyConfig.BASE_REAL_GROWTH_ANNUAL))
        )
    }

    private fun finiteOr(v: Double, fallback: Double): Double = if (v.isFinite()) v else fallback

    private fun atomicReplace(tmp: File, target: File) {
        if (tmp.renameTo(target)) return
        if (target.exists() && !target.delete()) {
            throw IllegalStateException("Não foi possível substituir ${target.name}")
        }
        if (!tmp.renameTo(target)) {
            throw IllegalStateException("Falha na troca atômica de ${target.name}")
        }
    }
}
