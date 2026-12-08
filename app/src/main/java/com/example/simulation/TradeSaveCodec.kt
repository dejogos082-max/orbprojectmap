package com.example.simulation

import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact, defensive JSON codec for Stage 6 TradeState and WorldMarketState.
 * Safely skips unknown commodities/enums and sanitizes missing or non-finite values.
 */
internal object TradeSaveCodec {

    fun serializeWorldMarket(wm: WorldMarketState): JSONObject = JSONObject().apply {
        put("ver", wm.tradeVersion)
        put("last_ym", wm.lastTradeProcessedYearMonth)
        put("vol_val", wm.totalGlobalTradeVolumeValue)
        put("tx_cnt", wm.totalGlobalTransactions)

        val commArr = JSONArray()
        for (c in wm.commodities) {
            commArr.put(JSONObject().apply {
                put("id", c.type.stableId)
                put("ref", c.referencePrice)
                put("prev", c.previousReferencePrice)
                put("sup", c.globalSupply)
                put("dem", c.globalDemand)
                put("trd", c.globalTradedVolume)
                put("cause", c.lastCausePt)
            })
        }
        put("commodities", commArr)

        val histArr = JSONArray()
        for (h in wm.history.takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS)) {
            val pricesObj = JSONObject()
            for ((k, v) in h.referencePrices) {
                pricesObj.put(k.stableId, v)
            }
            histArr.put(JSONObject().apply {
                put("ym", h.yearMonth)
                put("prices", pricesObj)
                put("val", h.totalTradeValue)
                put("cnt", h.transactionCount)
            })
        }
        put("history", histArr)
    }

    fun deserializeWorldMarket(obj: JSONObject, fallbackYearMonth: Int): WorldMarketState {
        val lastYm = obj.optInt("last_ym", fallbackYearMonth)
        val commodities = ArrayList<WorldCommodityState>(NationalResourceType.entries.size)
        val commArr = obj.optJSONArray("commodities")
        if (commArr != null) {
            for (i in 0 until commArr.length()) {
                val c = commArr.optJSONObject(i) ?: continue
                val type = NationalResourceType.fromStableIdOrName(c.optString("id", "")) ?: continue
                commodities.add(
                    WorldCommodityState(
                        type = type,
                        referencePrice = finiteOr(c.optDouble("ref", type.baseUnitValueMillions), type.baseUnitValueMillions),
                        previousReferencePrice = finiteOr(c.optDouble("prev", type.baseUnitValueMillions), type.baseUnitValueMillions),
                        globalSupply = finiteOr(c.optDouble("sup", 0.0), 0.0),
                        globalDemand = finiteOr(c.optDouble("dem", 0.0), 0.0),
                        globalTradedVolume = finiteOr(c.optDouble("trd", 0.0), 0.0),
                        lastCausePt = c.optString("cause", "Mercado mundial equilibrado")
                    )
                )
            }
        }

        val history = ArrayList<WorldMarketHistoryEntry>()
        val histArr = obj.optJSONArray("history")
        if (histArr != null) {
            for (i in 0 until histArr.length()) {
                val h = histArr.optJSONObject(i) ?: continue
                val pricesObj = h.optJSONObject("prices")
                val priceMap = LinkedHashMap<NationalResourceType, Double>()
                if (pricesObj != null) {
                    for (t in NationalResourceType.entries) {
                        if (pricesObj.has(t.stableId)) {
                            priceMap[t] = finiteOr(pricesObj.optDouble(t.stableId, t.baseUnitValueMillions), t.baseUnitValueMillions)
                                .coerceIn(TradeConfig.minWorldPrice(t), TradeConfig.maxWorldPrice(t))
                        }
                    }
                }
                history.add(
                    WorldMarketHistoryEntry(
                        yearMonth = h.optInt("ym", lastYm),
                        referencePrices = priceMap,
                        totalTradeValue = finiteOr(h.optDouble("val", 0.0), 0.0).coerceAtLeast(0.0),
                        transactionCount = h.optInt("cnt", 0).coerceAtLeast(0)
                    )
                )
            }
        }

        val raw = WorldMarketState(
            commodities = commodities,
            totalGlobalTradeVolumeValue = finiteOr(obj.optDouble("vol_val", 0.0), 0.0),
            totalGlobalTransactions = obj.optInt("tx_cnt", 0),
            lastTradeProcessedYearMonth = lastYm,
            history = history,
            tradeVersion = obj.optInt("ver", TradeConfig.TRADE_VERSION)
        )
        return TradeSystem.sanitizeWorldMarket(raw, fallbackYearMonth)
    }

    fun serializeCountryTrade(t: TradeState): JSONObject = JSONObject().apply {
        put("ver", t.tradeVersion)
        put("origin", t.dataOrigin)
        put("last_ym", t.lastTradeProcessedYearMonth)
        put("tariff", t.tariffRate)
        put("lat", t.geoLat)
        put("lon", t.geoLon)
        put("cont", t.continent)
        put("cap", t.monthlyLogisticsCapacity)
        put("used", t.logisticsUsedLastMonth)
        put("exp_val", t.exportsValueLastMonth)
        put("imp_val", t.importsValueLastMonth)
        put("trp_val", t.transportPaidLastMonth)
        put("tar_col", t.tariffCollectedLastMonth)

        val mArr = JSONArray()
        for (m in t.markets) {
            mArr.put(JSONObject().apply {
                put("id", m.type.stableId)
                put("st", m.stance.name)
                put("dp", m.domesticPrice)
                put("pdp", m.previousDomesticPrice)
                put("open", m.openingStock)
                put("close", m.closingStock)
                put("prod", m.productionLastMonth)
                put("dcons", m.desiredConsumptionLastMonth)
                put("acons", m.actualConsumptionLastMonth)
                put("imp", m.importedQty)
                put("exp", m.exportedQty)
                put("shrt", m.shortageQty)
                put("surp", m.surplusQty)
                put("stat", m.supplyStatus.name)
                put("cause", m.lastPriceCausePt)
            })
        }
        put("markets", mArr)

        val pArr = JSONArray()
        for (p in t.topPartners.take(TradeConfig.MAX_TOP_PARTNERS)) {
            pArr.put(JSONObject().apply {
                put("id", p.partnerId)
                put("name", p.partnerName)
                put("exp", p.exportsToPartner)
                put("imp", p.importsFromPartner)
            })
        }
        put("partners", pArr)

        val txArr = JSONArray()
        for (tx in t.recentTransactions.take(TradeConfig.MAX_RECENT_TRANSACTIONS)) {
            txArr.put(JSONObject().apply {
                put("b", tx.buyerId)
                put("s", tx.sellerId)
                put("c", tx.commodity.stableId)
                put("q", tx.quantity)
                put("p", tx.unitPrice)
                put("v", tx.goodsValue)
                put("tr", tx.transportCost)
                put("tf", tx.tariffAmount)
                put("tot", tx.totalPaidByBuyer)
                put("ym", tx.yearMonth)
            })
        }
        put("tx", txArr)

        val phObj = JSONObject()
        for ((type, points) in t.priceHistory) {
            val arr = JSONArray()
            for (pt in points.takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS)) {
                arr.put(JSONObject().apply {
                    put("ym", pt.yearMonth)
                    put("dp", pt.domesticPrice)
                    put("wp", pt.worldPrice)
                    put("c", pt.causePt)
                })
            }
            phObj.put(type.stableId, arr)
        }
        put("ph", phObj)

        val evArr = JSONArray()
        for (ev in t.recentEvents.take(TradeConfig.MAX_TRADE_EVENTS)) {
            evArr.put(JSONObject().apply {
                put("ym", ev.yearMonth)
                put("c", ev.commodity.stableId)
                put("t", ev.titlePt)
                put("cs", ev.causePt)
                put("dp", ev.priceDeltaFraction)
            })
        }
        put("events", evArr)
    }

    fun deserializeCountryTrade(
        countryId: String,
        obj: JSONObject,
        economy: EconomyState,
        government: GovernmentState,
        fallbackLastYm: Int
    ): TradeState {
        val lastYm = obj.optInt("last_ym", fallbackLastYm)

        val markets = ArrayList<CommodityMarketState>(NationalResourceType.entries.size)
        val mArr = obj.optJSONArray("markets")
        if (mArr != null) {
            for (i in 0 until mArr.length()) {
                val m = mArr.optJSONObject(i) ?: continue
                val type = NationalResourceType.fromStableIdOrName(m.optString("id", "")) ?: continue
                markets.add(
                    CommodityMarketState(
                        type = type,
                        stance = TradeStance.fromNameOrDefault(m.optString("st", "")),
                        domesticPrice = finiteOr(m.optDouble("dp", type.baseUnitValueMillions), type.baseUnitValueMillions),
                        previousDomesticPrice = finiteOr(m.optDouble("pdp", type.baseUnitValueMillions), type.baseUnitValueMillions),
                        openingStock = finiteOr(m.optDouble("open", 0.0), 0.0),
                        closingStock = finiteOr(m.optDouble("close", 0.0), 0.0),
                        productionLastMonth = finiteOr(m.optDouble("prod", 0.0), 0.0),
                        desiredConsumptionLastMonth = finiteOr(m.optDouble("dcons", 0.0), 0.0),
                        actualConsumptionLastMonth = finiteOr(m.optDouble("acons", 0.0), 0.0),
                        importedQty = finiteOr(m.optDouble("imp", 0.0), 0.0),
                        exportedQty = finiteOr(m.optDouble("exp", 0.0), 0.0),
                        shortageQty = finiteOr(m.optDouble("shrt", 0.0), 0.0),
                        surplusQty = finiteOr(m.optDouble("surp", 0.0), 0.0),
                        supplyStatus = MarketSupplyStatus.fromNameOrDefault(m.optString("stat", "")),
                        lastPriceCausePt = m.optString("cause", "Equilíbrio oferta e demanda")
                    )
                )
            }
        }

        val partners = ArrayList<TradePartnerSummary>()
        val pArr = obj.optJSONArray("partners")
        if (pArr != null) {
            for (i in 0 until pArr.length()) {
                val p = pArr.optJSONObject(i) ?: continue
                val pid = p.optString("id", "").ifBlank { continue }
                val exp = finiteOr(p.optDouble("exp", 0.0), 0.0).coerceAtLeast(0.0)
                val imp = finiteOr(p.optDouble("imp", 0.0), 0.0).coerceAtLeast(0.0)
                partners.add(
                    TradePartnerSummary(
                        partnerId = pid,
                        partnerName = p.optString("name", pid).ifBlank { pid },
                        exportsToPartner = exp,
                        importsFromPartner = imp,
                        totalVolume = exp + imp,
                        netBalance = exp - imp
                    )
                )
            }
        }

        val transactions = ArrayList<TradeTransaction>()
        val txArr = obj.optJSONArray("tx")
        if (txArr != null) {
            for (i in 0 until txArr.length()) {
                val tx = txArr.optJSONObject(i) ?: continue
                val type = NationalResourceType.fromStableIdOrName(tx.optString("c", "")) ?: continue
                val buyerId = tx.optString("b", "").ifBlank { continue }
                val sellerId = tx.optString("s", "").ifBlank { continue }
                val qty = finiteOr(tx.optDouble("q", 0.0), 0.0).coerceAtLeast(0.0)
                if (qty <= 0.0) continue
                val unitPrice = finiteOr(tx.optDouble("p", type.baseUnitValueMillions), type.baseUnitValueMillions)
                    .coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                val goodsValue = finiteOr(tx.optDouble("v", qty * unitPrice), qty * unitPrice).coerceAtLeast(0.0)
                val trCost = finiteOr(tx.optDouble("tr", 0.0), 0.0).coerceAtLeast(0.0)
                val tfAmt = finiteOr(tx.optDouble("tf", 0.0), 0.0).coerceAtLeast(0.0)
                val totPaid = finiteOr(tx.optDouble("tot", goodsValue + trCost), goodsValue + trCost).coerceAtLeast(0.0)
                transactions.add(
                    TradeTransaction(
                        buyerId = buyerId,
                        sellerId = sellerId,
                        commodity = type,
                        quantity = qty,
                        unitPrice = unitPrice,
                        goodsValue = goodsValue,
                        transportCost = trCost,
                        tariffAmount = tfAmt,
                        totalPaidByBuyer = totPaid,
                        yearMonth = tx.optInt("ym", lastYm)
                    )
                )
            }
        }

        val priceHistory = LinkedHashMap<NationalResourceType, List<CommodityPricePoint>>()
        val phObj = obj.optJSONObject("ph")
        if (phObj != null) {
            for (type in NationalResourceType.entries) {
                val arr = phObj.optJSONArray(type.stableId) ?: continue
                val pts = ArrayList<CommodityPricePoint>(arr.length())
                for (i in 0 until arr.length()) {
                    val pt = arr.optJSONObject(i) ?: continue
                    pts.add(
                        CommodityPricePoint(
                            yearMonth = pt.optInt("ym", lastYm),
                            domesticPrice = finiteOr(pt.optDouble("dp", type.baseUnitValueMillions), type.baseUnitValueMillions),
                            worldPrice = finiteOr(pt.optDouble("wp", type.baseUnitValueMillions), type.baseUnitValueMillions),
                            causePt = pt.optString("c", "Equilíbrio de mercado")
                        )
                    )
                }
                priceHistory[type] = pts
            }
        }

        val events = ArrayList<TradeEventRecord>()
        val evArr = obj.optJSONArray("events")
        if (evArr != null) {
            for (i in 0 until evArr.length()) {
                val ev = evArr.optJSONObject(i) ?: continue
                val type = NationalResourceType.fromStableIdOrName(ev.optString("c", "")) ?: continue
                val title = ev.optString("t", "").ifBlank { continue }
                events.add(
                    TradeEventRecord(
                        yearMonth = ev.optInt("ym", lastYm),
                        commodity = type,
                        titlePt = title,
                        causePt = ev.optString("cs", "Alteração de mercado"),
                        priceDeltaFraction = finiteOr(ev.optDouble("dp", 0.0), 0.0).coerceIn(-1.0, 1.0)
                    )
                )
            }
        }

        val raw = TradeState(
            countryId = countryId,
            tariffRate = finiteOr(obj.optDouble("tariff", TradeConfig.DEFAULT_TARIFF_RATE), TradeConfig.DEFAULT_TARIFF_RATE),
            geoLat = finiteOr(obj.optDouble("lat", 0.0), 0.0),
            geoLon = finiteOr(obj.optDouble("lon", 0.0), 0.0),
            continent = obj.optString("cont", ""),
            monthlyLogisticsCapacity = finiteOr(obj.optDouble("cap", 100.0), 100.0),
            logisticsUsedLastMonth = finiteOr(obj.optDouble("used", 0.0), 0.0),
            exportsValueLastMonth = finiteOr(obj.optDouble("exp_val", 0.0), 0.0),
            importsValueLastMonth = finiteOr(obj.optDouble("imp_val", 0.0), 0.0),
            transportPaidLastMonth = finiteOr(obj.optDouble("trp_val", 0.0), 0.0),
            tariffCollectedLastMonth = finiteOr(obj.optDouble("tar_col", 0.0), 0.0),
            markets = markets,
            topPartners = partners,
            recentTransactions = transactions,
            priceHistory = priceHistory,
            recentEvents = events,
            lastTradeProcessedYearMonth = lastYm,
            tradeVersion = obj.optInt("ver", TradeConfig.TRADE_VERSION),
            dataOrigin = obj.optString("origin", TradeConfig.DATA_ORIGIN)
        )
        return TradeSystem.sanitizeTradeState(raw, economy, government)
    }

    private fun finiteOr(v: Double, fallback: Double): Double = if (v.isFinite()) v else fallback
}
