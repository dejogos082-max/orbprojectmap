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
 * Atomic, versioned, CRC32-verified private save-game repository (Stage 1 + Stage 2).
 *
 * Storage location: context.filesDir/orbe_saves/ (strictly private, zero permissions,
 * completely separated from graphical texture cache in context.cacheDir/orbe_cache/).
 *
 * Safety guarantees:
 * - Writes to autosave.json.tmp -> fsync -> validates JSON & CRC32 -> copies prior valid
 *   autosave.json to autosave.json.bak -> atomically renames .tmp to autosave.json.
 * - Never overwrites a valid save on failure.
 * - Automatically migrates Stage 1 saves (save_version = 1) into Stage 2 (save_version = 2)
 *   by hydrating missing EconomyState cleanly from EconomySystem without losing match progress.
 * - Rejects unknown future versions safely without crashing or erasing user files.
 */
class SaveGameRepository(private val context: Context) {

    companion object {
        private const val TAG = "SaveGameRepository"
        private const val SAVE_DIR = "orbe_saves"
        private const val PRIMARY_FILE = "autosave.json"
        private const val BACKUP_FILE = "autosave.json.bak"
        private const val TEMP_FILE = "autosave.json.tmp"
    }

    private val ioMutex = Mutex()

    val saveDir: File = File(context.filesDir, SAVE_DIR)
    val primaryFile: File = File(saveDir, PRIMARY_FILE)
    val backupFile: File = File(saveDir, BACKUP_FILE)
    private val tempFile: File = File(saveDir, TEMP_FILE)

    suspend fun saveAtomically(state: GameState): Result<Long> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                if (!saveDir.exists()) saveDir.mkdirs()
                val savedAt = System.currentTimeMillis()
                val stamped = state.copy(
                    saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                    lastSavedAtEpochMs = savedAt
                )
                val envelopeText = serializeEnvelope(stamped)

                // 1) Write staged temp file and fsync
                FileOutputStream(tempFile).use { fos ->
                    fos.write(envelopeText.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }

                // 2) Verify staged temp file integrity before touching active save
                verifyEnvelopeIntegrity(tempFile.readText(Charsets.UTF_8))

                // 3) Preserve previous valid primary save as backup .bak
                if (primaryFile.exists() && primaryFile.length() > 0L) {
                    val prevValid = runCatching { verifyEnvelopeIntegrity(primaryFile.readText(Charsets.UTF_8)) }.isSuccess
                    if (prevValid) {
                        val bakTmp = File(saveDir, "$BACKUP_FILE.tmp")
                        primaryFile.copyTo(bakTmp, overwrite = true)
                        atomicReplace(bakTmp, backupFile)
                    }
                }

                // 4) Atomically promote temp file to primary save
                atomicReplace(tempFile, primaryFile)
                savedAt
            }.onFailure { err ->
                Log.w(TAG, "Atomic save failed; existing valid save preserved", err)
                runCatching { tempFile.delete() }
            }
        }
    }

    suspend fun loadLatest(doc: WorldMapDocument): SaveLoadResult = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!saveDir.exists()) return@withContext SaveLoadResult.NotFound
            runCatching { if (tempFile.exists()) tempFile.delete() }

            val hasPrimary = primaryFile.exists() && primaryFile.length() > 0L
            val hasBackup = backupFile.exists() && backupFile.length() > 0L
            if (!hasPrimary && !hasBackup) {
                return@withContext SaveLoadResult.NotFound
            }

            var primaryError: String? = null
            var primaryTooNew = false
            if (hasPrimary) {
                val parsed = parseAndMigrateFile(primaryFile, doc)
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
                val backupParsed = parseAndMigrateFile(backupFile, doc)
                if (backupParsed is ParsedAttempt.Success) {
                    val reason = primaryError ?: "Save principal indisponível"
                    return@withContext SaveLoadResult.RecoveredFromBackup(
                        state = backupParsed.state,
                        reason = "Backup restaurado automaticamente ($reason)."
                    )
                }
            }

            SaveLoadResult.CorruptedOrIncompatible(
                reason = primaryError ?: "Arquivo de save corrompido ou incompleto.",
                isVersionTooNew = primaryTooNew
            )
        }
    }

    /**
     * Explicit user-approved recovery: moves unreadable primary save to a timestamped
     * quarantine file instead of silently erasing it, so user data is never destroyed.
     */
    suspend fun quarantineCorruptPrimary(): String? = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!primaryFile.exists()) return@withContext null
            val quarantineName = "corrupted_${System.currentTimeMillis()}.json"
            val quarantineFile = File(saveDir, quarantineName)
            val moved = runCatching { primaryFile.renameTo(quarantineFile) }.getOrDefault(false)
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

            // Stage 1/2 -> Stage 3 migration: hydrate GovernmentState cleanly if absent or sanitize v3+
            val govObj = if (saveVersion >= 3) obj.optJSONObject("government") else null
            val government = if (govObj != null) {
                deserializeGovernment(
                    countryId = id,
                    obj = govObj,
                    economy = economy,
                    isPlayer = isPlayer,
                    fallbackLastYm = lastProcessedYm
                )
            } else if (geoCountry != null) {
                GovernmentSystem.createInitialGovernment(
                    country = geoCountry,
                    economy = economy,
                    isPlayer = isPlayer,
                    initialYearMonth = lastProcessedYm
                )
            } else {
                GovernmentSystem.createFallbackGovernment(
                    countryId = id,
                    economy = economy,
                    isPlayer = isPlayer,
                    initialYearMonth = lastProcessedYm
                )
            }

            countriesMap[id] = CountrySimState(
                countryId = id,
                displayName = name,
                isPlayerCountry = isPlayer,
                population = pop,
                initialDataVersion = cDataVer,
                flags = flags,
                economy = economy,
                government = government
            )
        }

        return GameState(
            saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
            matchId = matchId,
            playerCountryId = playerCountryId,
            selectedCountryId = selectedCountryId,
            calendar = calendar,
            isPaused = isPaused,
            speed = speed,
            tickCount = tickCount,
            lastProcessedYearMonth = lastProcessedYm,
            initialDataVersion = dataVersion,
            lastSavedAtEpochMs = lastSavedMs,
            countries = countriesMap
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

        val resources = ArrayList<ResourceState>(3)
        val resArr = obj.optJSONArray("resources")
        if (resArr != null) {
            for (i in 0 until resArr.length()) {
                val r = resArr.optJSONObject(i) ?: continue
                val type = runCatching { NationalResourceType.valueOf(r.optString("type")) }.getOrNull() ?: continue
                resources.add(
                    ResourceState(
                        type = type,
                        stock = finiteOr(r.optDouble("stock", 0.0), 0.0).coerceAtLeast(0.0),
                        monthlyProduction = finiteOr(r.optDouble("prod", 0.0), 0.0).coerceAtLeast(0.0),
                        monthlyConsumption = finiteOr(r.optDouble("cons", 0.0), 0.0).coerceAtLeast(0.0),
                        baseUnitValue = finiteOr(r.optDouble("val", type.baseUnitValueMillions), type.baseUnitValueMillions).coerceAtLeast(0.01)
                    )
                )
            }
        }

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
        isPlayer: Boolean,
        fallbackLastYm: Int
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

        val raw = GovernmentState(
            countryId = countryId,
            governmentType = govType,
            leaderTitle = leaderTitle,
            leaderName = leaderName,
            isSimplifiedScenario = !isPlayer,
            ministries = ministries,
            activePolicies = activePolicies,
            approvalRating = approval,
            stability = stability,
            policyCooldowns = cooldowns,
            flags = flags,
            lastGovernmentProcessedYearMonth = lastGovYm,
            governmentVersion = obj.optInt("ver", GovernmentConfig.GOVERNMENT_VERSION),
            dataOrigin = obj.optString("origin", GovernmentConfig.DATA_ORIGIN)
        )
        return GovernmentSystem.sanitizeGovernment(raw, economy, isPlayer)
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
