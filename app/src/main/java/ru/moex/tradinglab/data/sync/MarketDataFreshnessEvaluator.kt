package ru.moex.tradinglab.data.sync

import ru.moex.tradinglab.data.remote.MoexSessionPeriod
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Freshness is evaluated against calendar-provided candle boundaries, never
 * against a fixed wall-clock age. The calendar must exclude non-trading periods.
 */
enum class MarketDataFreshness {
    FRESH,
    STALE,
    MARKET_CLOSED,
    WAITING_FOR_CANDLE_CLOSE,
    UNKNOWN
}

data class FreshnessReport(
    val status: MarketDataFreshness,
    val latestExpectedCompletedStart: String?,
    val latestObservedStart: String?,
    val evaluatedAt: String
)

object MarketDataFreshnessEvaluator {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * Evaluates fixed-duration intraday candles. Do not pass MOEX's daily
     * interval code (24), or a guessed 1440-minute duration, for daily candles:
     * their completion is determined by the actual instrument/board session
     * schedule and must be evaluated with [evaluateDaily].
     *
     * expectedStarts must contain only candle starts for the exact
     * instrument/board/timeframe and cover the relevant recent sessions.
     */
    fun evaluate(
        expectedStarts: List<String>?,
        observedStarts: List<String>,
        intervalMinutes: Int,
        now: LocalDateTime,
        confirmedTradeStarts: Set<String> = emptySet()
    ): FreshnessReport {
        require(intervalMinutes > 0) { "intervalMinutes must be positive" }
        val nowText = now.format(formatter)
        if (expectedStarts == null || expectedStarts.isEmpty()) {
            return FreshnessReport(MarketDataFreshness.UNKNOWN, null, observedStarts.maxOrNull(), nowText)
        }

        val parsedExpected = expectedStarts.distinct().mapNotNull { value ->
            runCatching { value to LocalDateTime.parse(value, formatter) }.getOrNull()
        }.sortedBy { it.second }
        if (parsedExpected.isEmpty()) {
            return FreshnessReport(MarketDataFreshness.UNKNOWN, null, observedStarts.maxOrNull(), nowText)
        }

        val latestCompleted = parsedExpected.lastOrNull { (_, start) ->
            !start.plus(Duration.ofMinutes(intervalMinutes.toLong())).isAfter(now)
        }
        val latestObserved = observedStarts.maxOrNull()

        if (latestCompleted == null) {
            val currentCandle = parsedExpected.lastOrNull { (_, start) -> !start.isAfter(now) }
            val status = if (currentCandle != null) {
                MarketDataFreshness.WAITING_FOR_CANDLE_CLOSE
            } else {
                MarketDataFreshness.MARKET_CLOSED
            }
            return FreshnessReport(status, null, latestObserved, nowText)
        }

        // A session schedule and candle boundary do not prove that this
        // instrument traded in the interval. Missing candles are STALE only
        // when an independent source confirms trading for this exact interval.
        val status = when {
            observedStarts.contains(latestCompleted.first) -> MarketDataFreshness.FRESH
            latestCompleted.first in confirmedTradeStarts -> MarketDataFreshness.STALE
            else -> MarketDataFreshness.UNKNOWN
        }
        return FreshnessReport(status, latestCompleted.first, latestObserved, nowText)
    }

    /**
     * Evaluates a daily share candle against the actual close of the final
     * scheduled session for each trade date. MOEX daily candle timestamps are
     * normalized to 00:00:00 of the trade date, but the candle is not considered
     * complete at midnight or after an arbitrary 24-hour duration.
     *
     * [sessions] must be a complete, successfully loaded schedule for the
     * requested range and exact instrument/board. Null/empty or non-matching
     * schedules yield UNKNOWN. [now] must be Moscow local time.
     */
    fun evaluateDaily(
        sessions: List<MoexSessionPeriod>?,
        secId: String,
        boardId: String,
        observedStarts: List<String>,
        now: LocalDateTime,
        confirmedTradeDates: Set<LocalDate> = emptySet()
    ): FreshnessReport {
        val nowText = now.format(formatter)
        val latestObserved = observedStarts.maxOrNull()
        if (sessions.isNullOrEmpty() || secId.isBlank() || boardId.isBlank()) {
            return FreshnessReport(MarketDataFreshness.UNKNOWN, null, latestObserved, nowText)
        }

        val matchingSessions = sessions.filter {
            it.secId == secId && it.boardId == boardId && it.endsAt.isAfter(it.startsAt)
        }
        if (matchingSessions.isEmpty()) {
            return FreshnessReport(MarketDataFreshness.UNKNOWN, null, latestObserved, nowText)
        }

        // A daily candle is complete only after the final scheduled period
        // (including later sessions) for that trade date has ended.
        val sessionCloses = matchingSessions
            .groupBy(MoexSessionPeriod::tradeDate)
            .mapValues { (_, periods) -> periods.maxOf(MoexSessionPeriod::endsAt) }
            .toSortedMap()

        val latestCompletedDate = sessionCloses.entries
            .lastOrNull { (_, closeAt) -> !closeAt.isAfter(now) }
            ?.key

        if (latestCompletedDate == null) {
            val activeSession = matchingSessions.any {
                !it.startsAt.isAfter(now) && it.endsAt.isAfter(now)
            }
            val status = if (activeSession) {
                MarketDataFreshness.WAITING_FOR_CANDLE_CLOSE
            } else {
                MarketDataFreshness.MARKET_CLOSED
            }
            return FreshnessReport(status, null, latestObserved, nowText)
        }

        val expectedStart = latestCompletedDate.atStartOfDay().format(formatter)
        val observedDates = observedStarts.mapNotNull { value ->
            runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
        }.toSet()
        // A session schedule proves that trading was scheduled, not that this
        // instrument actually traded. Missing candles are STALE only when an
        // independent source confirms at least one trade on the completed date.
        val status = when {
            latestCompletedDate in observedDates -> MarketDataFreshness.FRESH
            latestCompletedDate in confirmedTradeDates -> MarketDataFreshness.STALE
            else -> MarketDataFreshness.UNKNOWN
        }
        return FreshnessReport(status, expectedStart, latestObserved, nowText)
    }
}
