package ru.moex.tradinglab.data.sync

import ru.moex.tradinglab.data.local.MarketDataEntityMapper
import ru.moex.tradinglab.data.local.MarketDataStorage
import ru.moex.tradinglab.data.remote.IssCatalogResult
import ru.moex.tradinglab.data.remote.IssHistoryResult
import ru.moex.tradinglab.data.remote.IssInstrument
import ru.moex.tradinglab.data.remote.IssCandleBordersResult
import ru.moex.tradinglab.data.remote.MoexCandleBordersRepository
import ru.moex.tradinglab.data.remote.MoexIssDataRepository
import ru.moex.tradinglab.data.remote.MoexMarket

/**
 * Coordinates read-only MOEX ISS requests and durable Room persistence.
 * No broker APIs or order-submission capabilities are exposed here.
 */
class MoexMarketDataSync(
    private val remote: MoexIssDataRepository,
    private val storage: MarketDataStorage,
    private val candleBordersRemote: MoexCandleBordersRepository
) {
    suspend fun syncInstrumentCandleBorders(
        instrument: IssInstrument
    ): IssCandleBordersResult {
        val instrumentId = MarketDataEntityMapper.instrumentId(
            instrument.secId, instrument.market.name, instrument.boardId
        )
        storage.saveInstrument(instrument)
        val result = candleBordersRemote.load(instrument)
        storage.saveCandleBorders(instrumentId, result)
        return result
    }

    suspend fun syncCatalog(
        market: MoexMarket,
        pageSize: Int = MoexIssDataRepository.DEFAULT_PAGE_SIZE,
        maxPages: Int = MoexIssDataRepository.DEFAULT_MAX_PAGES
    ): IssCatalogResult {
        val result = remote.loadCatalog(market, pageSize, maxPages)
        storage.saveCatalog(result)
        return result
    }

    suspend fun syncInstrumentHistory(
        instrument: IssInstrument,
        intervalMinutes: Int,
        from: String? = null,
        till: String? = null,
        pageSize: Int = MoexIssDataRepository.DEFAULT_PAGE_SIZE,
        maxPages: Int = MoexIssDataRepository.DEFAULT_MAX_PAGES
    ): IssHistoryResult {
        require(intervalMinutes in SUPPORTED_INTERVALS) { "Unsupported MOEX candle interval: " + intervalMinutes }
        require(from == null || from.isNotBlank()) { "from must not be blank" }
        require(till == null || till.isNotBlank()) { "till must not be blank" }

        val instrumentId = MarketDataEntityMapper.instrumentId(
            instrument.secId, instrument.market.name, instrument.boardId
        )
        storage.saveInstrument(instrument)

        val query = buildMap {
            put("interval", intervalMinutes.toString())
            from?.let { put("from", it) }
            till?.let { put("till", it) }
        }
        val result = remote.loadCandles(
            endpoint = instrument.market.candlesEndpoint(instrument.secId, instrument.boardId),
            pageSize = pageSize,
            maxPages = maxPages,
            query = query
        )
        storage.saveHistory(
            instrumentId = instrumentId,
            intervalMinutes = intervalMinutes,
            result = result,
            requestedFrom = from,
            requestedTill = till
        )
        return result
    }

    /**
     * Loads one of the chart's six supported timeframes. MOEX ISS has native
     * intervals for month/week/day/hour; 30-minute and 4-hour series are
     * conservatively derived from complete contiguous 10-minute and hourly
     * candles respectively.
     */
    suspend fun syncChartTimeframe(
        instrument: IssInstrument,
        timeframeCode: Int,
        initialFrom: String? = null,
        till: String? = null,
        pageSize: Int = MoexIssDataRepository.DEFAULT_PAGE_SIZE,
        maxPages: Int = MoexIssDataRepository.DEFAULT_MAX_PAGES
    ): IssHistoryResult {
        require(timeframeCode in CHART_TIMEFRAMES) { "Unsupported chart timeframe: " + timeframeCode }
        if (timeframeCode in SUPPORTED_INTERVALS) {
            return syncInstrumentHistoryIncrementally(
                instrument, timeframeCode, initialFrom, till, pageSize, maxPages
            )
        }

        val sourceInterval = when (timeframeCode) {
            30 -> 10
            240 -> 60
            else -> error("No source interval configured for timeframe $timeframeCode")
        }
        val baseResult = syncInstrumentHistoryIncrementally(
            instrument = instrument,
            intervalMinutes = sourceInterval,
            initialFrom = initialFrom,
            till = till,
            pageSize = pageSize,
            maxPages = maxPages
        )
        val instrumentId = MarketDataEntityMapper.instrumentId(
            instrument.secId, instrument.market.name, instrument.boardId
        )
        val baseCandles = storage.storedCandles(instrumentId, sourceInterval)
        val aggregated = MoexCandleAggregator.aggregate(
            sourceCandles = baseCandles,
            sourceIntervalMinutes = sourceInterval,
            targetIntervalMinutes = timeframeCode
        )
        val derivedResult = baseResult.copy(
            candles = aggregated,
            source = "MOEX ISS (агрегация из ${sourceInterval} мин)",
            endpoint = baseResult.endpoint + "?interval=${sourceInterval} (derived ${timeframeCode}m)"
        )
        storage.replaceHistory(
            instrumentId = instrumentId,
            intervalMinutes = timeframeCode,
            result = derivedResult,
            requestedFrom = initialFrom,
            requestedTill = till
        )
        return derivedResult
    }

    /**
     * Refreshes an existing series from its last stored candle, inclusive.
     * Re-fetching that boundary candle lets ISS correct a still-forming candle;
     * Room's composite key replaces it without duplicating history. For an empty
     * local series, the explicit initialFrom is honored; otherwise a fresh
     * candleborders begin is used when available, falling back to ISS defaults.
     */
    suspend fun syncInstrumentHistoryIncrementally(
        instrument: IssInstrument,
        intervalMinutes: Int,
        initialFrom: String? = null,
        till: String? = null,
        pageSize: Int = MoexIssDataRepository.DEFAULT_PAGE_SIZE,
        maxPages: Int = MoexIssDataRepository.DEFAULT_MAX_PAGES
    ): IssHistoryResult {
        require(intervalMinutes in SUPPORTED_INTERVALS) { "Unsupported MOEX candle interval: " + intervalMinutes }
        val instrumentId = MarketDataEntityMapper.instrumentId(
            instrument.secId, instrument.market.name, instrument.boardId
        )
        val lastStoredBegin = storage.latestCandleBegin(instrumentId, intervalMinutes)
        val now = System.currentTimeMillis()
        var border = storage.candleBorder(instrumentId, intervalMinutes)
        val bordersFetchedAt = storage.latestCandleBordersFetchedAt(instrumentId)
        if (bordersFetchedAt == null ||
            now - bordersFetchedAt !in 0..CandleHistoryRangePlanner.MAX_BORDER_AGE_MILLIS
        ) {
            // Refresh the instrument-level snapshot, including EMPTY/INVALID_RESPONSE
            // sentinels, at most once per 24 hours. Never make candle loading depend
            // on this optional endpoint being available.
            border = runCatching {
                syncInstrumentCandleBorders(instrument)
                storage.candleBorder(instrumentId, intervalMinutes)
            }.getOrNull()
        }
        val from = CandleHistoryRangePlanner.resolveFrom(
            lastStoredBegin = lastStoredBegin,
            initialFrom = initialFrom,
            border = border,
            requestedInterval = intervalMinutes,
            nowEpochMillis = now
        )
        return syncInstrumentHistory(
            instrument = instrument,
            intervalMinutes = intervalMinutes,
            from = from,
            till = till,
            pageSize = pageSize,
            maxPages = maxPages
        )
    }

    companion object {
        /** Native MOEX ISS candle codes: 1/10/60 minutes, 24 day, 7 week, 31 month. */
        val SUPPORTED_INTERVALS = setOf(1, 10, 60, 24, 7, 31)
        /** Chart keys additionally include derived 30-minute and 4-hour series. */
        val CHART_TIMEFRAMES = setOf(31, 7, 24, 240, 60, 30)
    }
}

/** Pure boundary selection, intentionally inclusive to refresh the last stored candle. */
object IncrementalHistoryPlanner {
    fun nextFrom(lastStoredBegin: String?, initialFrom: String?): String? =
        lastStoredBegin?.takeIf(String::isNotBlank) ?: initialFrom?.takeIf(String::isNotBlank)
}
