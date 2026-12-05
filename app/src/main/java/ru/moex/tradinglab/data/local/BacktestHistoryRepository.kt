package ru.moex.tradinglab.data.local

import ru.moex.tradinglab.analysis.BacktestCandle
import ru.moex.tradinglab.analysis.BacktestHistoryGate
import java.time.LocalDate

sealed interface BacktestHistoryResult {
    data class Ready(
        val instrument: MarketInstrumentEntity,
        val intervalMinutes: Int,
        val from: String,
        val till: String,
        val candles: List<BacktestCandle>,
        val source: String,
        val fetchedAtEpochMillis: Long,
        val freshnessStatus: String,
        val coverageId: String
    ) : BacktestHistoryResult

    data class Rejected(val reason: String) : BacktestHistoryResult
}

/**
 * Read-only bridge from existing Room history into the backtest engine.
 * A single completed coverage record must certify the whole requested range.
 */
class BacktestHistoryRepository(
    private val dao: MarketDataDao
) : BacktestHistorySource {
    override suspend fun load(
        instrumentId: String,
        intervalMinutes: Int,
        from: String,
        till: String
    ): BacktestHistoryResult {
        require(instrumentId.isNotBlank()) { "instrumentId must not be blank" }
        require(intervalMinutes > 0) { "intervalMinutes must be positive" }
        require(from.isNotBlank() && till.isNotBlank() && from <= till) {
            "Invalid backtest date range"
        }

        val instrument = dao.getInstrument(instrumentId)
            ?: return BacktestHistoryResult.Rejected("Инструмент отсутствует в локальном каталоге MOEX")
        if (instrument.market != "SHARES") {
            return BacktestHistoryResult.Rejected("Бэктестинг пока поддерживает только акции рынка SHARES")
        }
        if (intervalMinutes != BacktestHistoryGate.SUPPORTED_INTERVAL_MINUTES) {
            return BacktestHistoryResult.Rejected("Бэктестинг пока поддерживает только дневные свечи")
        }
        val coverage = dao.getCoverageForRange(instrumentId, intervalMinutes, from, till)
        // Room stores daily candle begins as yyyy-MM-dd 00:00:00. Date-only
        // upper bounds must include the entire final day, not stop at midnight.
        val (candlesFrom, candlesTill) = dailyCandleQueryRange(from, till)
        val stored = dao.getCandles(instrumentId, intervalMinutes, candlesFrom, candlesTill)

        val rejection = BacktestHistoryGate.rejectionReason(
            coverage = coverage,
            candles = stored,
            instrumentId = instrumentId,
            intervalMinutes = intervalMinutes,
            from = from,
            till = till
        )
        if (rejection != null) return BacktestHistoryResult.Rejected(rejection)

        val verifiedCoverage = requireNotNull(coverage)
        return BacktestHistoryResult.Ready(
            instrument = instrument,
            intervalMinutes = intervalMinutes,
            from = from,
            till = till,
            candles = stored.map {
                BacktestCandle(
                    timestamp = it.begin,
                    open = it.open,
                    high = it.high,
                    low = it.low,
                    close = it.close,
                    volume = it.volume
                )
            },
            source = verifiedCoverage.source,
            fetchedAtEpochMillis = verifiedCoverage.fetchedAtEpochMillis,
            freshnessStatus = verifiedCoverage.freshnessStatus,
            coverageId = verifiedCoverage.coverageId
        )
    }

    companion object {
        /** Date-only bounds are expanded to an inclusive full-day timestamp range. */
        internal fun dailyCandleQueryRange(from: String, till: String): Pair<String, String> {
            val fromDate = LocalDate.parse(from.take(10))
            val tillDate = LocalDate.parse(till.take(10))
            val lower = if (from.length <= 10) "$fromDate 00:00:00" else from.replace('T', ' ')
            val upper = if (till.length <= 10) "$tillDate 23:59:59" else till.replace('T', ' ')
            return lower to upper
        }
    }
}
