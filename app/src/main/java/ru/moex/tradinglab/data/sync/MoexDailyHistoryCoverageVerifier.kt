package ru.moex.tradinglab.data.sync

import com.google.gson.Gson
import ru.moex.tradinglab.data.local.MarketDataDao
import ru.moex.tradinglab.data.remote.CalendarMarket
import ru.moex.tradinglab.data.remote.HistoryCompleteness
import ru.moex.tradinglab.data.remote.MoexCalendarRepository
import ru.moex.tradinglab.data.remote.MoexSessionPeriod
import java.time.LocalDate

sealed interface HistoryVerificationResult {
    data class Verified(val expectedCandles: Int, val observedCandles: Int) : HistoryVerificationResult
    data class GapsDetected(
        val missingStarts: List<String>,
        val unexpectedStarts: List<String>
    ) : HistoryVerificationResult
    data class Unknown(val reason: String) : HistoryVerificationResult
}

/**
 * Verifies daily share candles against MOEX's instrument+board session schedule.
 * A session alone does not prove that a security had trades on that date.
 */
class MoexDailyHistoryCoverageVerifier(
    private val dao: MarketDataDao,
    private val calendar: MoexCalendarRepository
) {
    suspend fun verify(
        instrumentId: String,
        intervalMinutes: Int,
        from: String,
        till: String
    ): HistoryVerificationResult {
        if (intervalMinutes != DAILY_INTERVAL_MINUTES) {
            return HistoryVerificationResult.Unknown("Проверка расписания пока поддерживает только дневные свечи")
        }
        val instrument = dao.getInstrument(instrumentId)
            ?: return HistoryVerificationResult.Unknown("Инструмент отсутствует в локальном каталоге")
        if (instrument.market != "SHARES") {
            return HistoryVerificationResult.Unknown("Проверка календаря пока доступна только для акций")
        }
        val boardId = instrument.boardId?.takeIf(String::isNotBlank)
            ?: return HistoryVerificationResult.Unknown("У инструмента не указан борд MOEX")
        val fromDate = parseDate(from) ?: return HistoryVerificationResult.Unknown("Некорректная дата начала")
        val tillDate = parseDate(till) ?: return HistoryVerificationResult.Unknown("Некорректная дата окончания")
        if (tillDate.isBefore(fromDate)) {
            return HistoryVerificationResult.Unknown("Дата окончания раньше даты начала")
        }

        val coverage = dao.getCoverageForRange(instrumentId, intervalMinutes, from, till)
            ?: return HistoryVerificationResult.Unknown("Нет записи покрытия для выбранного диапазона")
        if (coverage.paginationStatus != HistoryCompleteness.COMPLETE.name) {
            return HistoryVerificationResult.Unknown("Загрузка свечей не подтверждена как полная")
        }
        if (coverage.skippedRows != 0) {
            return HistoryVerificationResult.Unknown("При загрузке свечей были пропущены строки ISS")
        }
        // Daily ISS candle timestamps are stored as "yyyy-MM-dd 00:00:00".
        // Expand date-only inputs to inclusive full-day bounds; otherwise the
        // final trading date is excluded by SQLite's lexical timestamp comparison.
        val (candlesFrom, candlesTill) = dailyCandleQueryRange(fromDate, tillDate)
        val candles = dao.getCandles(instrumentId, intervalMinutes, candlesFrom, candlesTill)
        val sessions = runCatching {
            calendar.loadSessionPeriods(
                market = CalendarMarket.SHARES,
                from = fromDate,
                till = tillDate,
                secId = instrument.secId,
                boardId = boardId
            )
        }.getOrElse {
            return HistoryVerificationResult.Unknown("Не удалось получить расписание MOEX: ${it.message ?: "ошибка запроса"}")
        }

        val expected = expectedDailyStarts(sessions, instrument.secId, boardId)
        if (expected.isEmpty()) {
            return HistoryVerificationResult.Unknown("MOEX не вернула применимое расписание инструмента и борда")
        }
        val report = CandleGapAnalyzer.analyze(candles.map { it.begin }, expected)
        val classification = classifyGapReport(report)
        if (classification is HistoryVerificationResult.Unknown) {
            // Remove any stale gap count written by an older, less conservative
            // verifier so an unclassified no-trade date is never shown as a gap.
            val cleared = dao.clearCoverageQuality(coverage.coverageId)
            return if (cleared == 1) classification else {
                HistoryVerificationResult.Unknown("Не удалось сбросить неподтверждённую оценку пропусков")
            }
        }

        // Only confirmed unexpected timestamps are persisted as quality issues.
        // Missing daily candles remain UNKNOWN until a source can prove whether
        // the security traded on that date or the candle data was lost.
        val discrepancies = report.unexpectedStarts.map { "UNEXPECTED:$it" }
        val updated = dao.updateCoverageQuality(
            coverageId = coverage.coverageId,
            gapCount = discrepancies.size,
            gapsJson = Gson().toJson(discrepancies)
        )
        if (updated != 1) {
            return HistoryVerificationResult.Unknown("Не удалось сохранить результат проверки покрытия")
        }
        return classification
    }

    companion object {
        const val DAILY_INTERVAL_MINUTES = 24

        internal fun classifyGapReport(report: CandleGapReport): HistoryVerificationResult {
            if (!report.evaluated || report.expectedCount == null || report.observedExpectedCount == null) {
                return HistoryVerificationResult.Unknown("Расписание не удалось проверить")
            }
            if (report.missingStarts.isNotEmpty()) {
                return HistoryVerificationResult.Unknown(
                    "Нет дневной свечи за ${report.missingStarts.size} торговых дат. По одному расписанию нельзя отличить отсутствие сделок от пропуска данных MOEX ISS."
                )
            }
            if (report.unexpectedStarts.isNotEmpty()) {
                return HistoryVerificationResult.GapsDetected(
                    missingStarts = emptyList(),
                    unexpectedStarts = report.unexpectedStarts
                )
            }
            return HistoryVerificationResult.Verified(
                expectedCandles = report.expectedCount,
                observedCandles = report.observedExpectedCount
            )
        }

        /** Convert inclusive calendar dates to inclusive daily-candle timestamp bounds. */
        internal fun dailyCandleQueryRange(from: LocalDate, till: LocalDate): Pair<String, String> =
            "${from} 00:00:00" to "${till} 23:59:59"

        /** Daily ISS candle timestamps are normalized to midnight on the trading date. */
        internal fun expectedDailyStarts(
            sessions: List<MoexSessionPeriod>,
            secId: String,
            boardId: String
        ): List<String> = sessions.asSequence()
            .filter { it.secId == secId && it.boardId == boardId }
            .map { "${it.tradeDate} 00:00:00" }
            .distinct()
            .sorted()
            .toList()

        private fun parseDate(value: String): LocalDate? =
            runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
    }
}
