package ru.moex.tradinglab.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.moex.tradinglab.data.remote.MoexSessionPeriod
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class MarketDataFreshnessEvaluatorTest {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val now = LocalDateTime.parse("2026-11-23 18:00:00", formatter)

    @Test fun unknownCalendarDoesNotClaimFreshOrStale() {
        val result = MarketDataFreshnessEvaluator.evaluate(null, listOf("2026-11-23 17:00:00"), 60, now)
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
    }

    @Test fun noCompletedExpectedCandleMeansMarketClosedOrPreSession() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 19:00:00"), emptyList(), 60, now
        )
        assertEquals(MarketDataFreshness.MARKET_CLOSED, result.status)
    }

    @Test fun latestExpectedCompletedCandlePresentMeansFresh() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 16:00:00", "2026-11-23 17:00:00"),
            listOf("2026-11-23 16:00:00", "2026-11-23 17:00:00"),
            60,
            now
        )
        assertEquals(MarketDataFreshness.FRESH, result.status)
    }

    @Test fun missingLatestIntradayCandleWithoutTradeEvidenceIsUnknown() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 16:00:00", "2026-11-23 17:00:00"),
            listOf("2026-11-23 16:00:00"),
            60,
            now
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
        assertEquals("2026-11-23 17:00:00", result.latestExpectedCompletedStart)
    }

    @Test fun missingLatestIntradayCandleWithConfirmedTradeEvidenceIsStale() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 16:00:00", "2026-11-23 17:00:00"),
            listOf("2026-11-23 16:00:00"),
            60,
            now,
            confirmedTradeStarts = setOf("2026-11-23 17:00:00")
        )
        assertEquals(MarketDataFreshness.STALE, result.status)
    }

    @Test fun unexpectedLaterIntradayTimestampDoesNotHideMissingExpectedCandle() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 16:00:00", "2026-11-23 17:00:00"),
            listOf("2026-11-23 16:00:00", "2026-11-23 17:30:00"),
            60,
            now
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
        assertEquals("2026-11-23 17:00:00", result.latestExpectedCompletedStart)
    }

    @Test fun incompleteCurrentCandleIsNotExpectedToBePresentYet() {
        val result = MarketDataFreshnessEvaluator.evaluate(
            listOf("2026-11-23 17:30:00"),
            emptyList(),
            60,
            LocalDateTime.parse("2026-11-23 18:00:00", formatter)
        )
        assertEquals(MarketDataFreshness.WAITING_FOR_CANDLE_CLOSE, result.status)
    }

    @Test fun dailyCandleIsWaitingUntilActualFinalSessionClose() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(
                session("2026-11-23", "10:00:00", "18:50:00"),
                session("2026-11-23", "19:00:00", "23:50:00")
            ),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = emptyList(),
            now = LocalDateTime.parse("2026-11-23 19:30:00", formatter)
        )
        assertEquals(MarketDataFreshness.WAITING_FOR_CANDLE_CLOSE, result.status)
        assertEquals(null, result.latestExpectedCompletedStart)
    }

    @Test fun dailyCandleBecomesFreshAfterFinalSessionClose() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(
                session("2026-11-23", "10:00:00", "18:50:00"),
                session("2026-11-23", "19:00:00", "23:50:00")
            ),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = listOf("2026-11-23 00:00:00"),
            now = LocalDateTime.parse("2026-11-24 00:05:00", formatter)
        )
        assertEquals(MarketDataFreshness.FRESH, result.status)
        assertEquals("2026-11-23 00:00:00", result.latestExpectedCompletedStart)
    }

    @Test fun missingDailyCandleAfterCloseWithoutTradeEvidenceIsUnknown() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(session("2026-11-23", "10:00:00", "18:50:00")),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = listOf("2026-11-20 00:00:00"),
            now = LocalDateTime.parse("2026-11-23 18:51:00", formatter)
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
        assertEquals("2026-11-23 00:00:00", result.latestExpectedCompletedStart)
    }

    @Test fun missingDailyCandleWithConfirmedTradeEvidenceIsStale() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(session("2026-11-23", "10:00:00", "18:50:00")),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = listOf("2026-11-20 00:00:00"),
            now = LocalDateTime.parse("2026-11-23 18:51:00", formatter),
            confirmedTradeDates = setOf(LocalDate.parse("2026-11-23"))
        )
        assertEquals(MarketDataFreshness.STALE, result.status)
    }

    @Test fun unexpectedLaterDailyTimestampDoesNotHideMissingExpectedCandle() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(session("2026-11-23", "10:00:00", "18:50:00")),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = listOf("2026-11-24 00:00:00"),
            now = LocalDateTime.parse("2026-11-23 18:51:00", formatter)
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
    }

    @Test fun scheduleForAnotherInstrumentOrBoardCannotConfirmFreshness() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(session("2026-11-23", "10:00:00", "18:50:00", secId = "GAZP")),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = listOf("2026-11-23 00:00:00"),
            now = LocalDateTime.parse("2026-11-23 19:00:00", formatter)
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
    }

    @Test fun dailySessionBeforeOpenIsMarketClosedNotWaiting() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = listOf(session("2026-11-23", "10:00:00", "18:50:00")),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = emptyList(),
            now = LocalDateTime.parse("2026-11-23 09:00:00", formatter)
        )
        assertEquals(MarketDataFreshness.MARKET_CLOSED, result.status)
    }

    @Test fun emptyDailyScheduleIsUnknown() {
        val result = MarketDataFreshnessEvaluator.evaluateDaily(
            sessions = emptyList(),
            secId = "SBER",
            boardId = "TQBR",
            observedStarts = emptyList(),
            now = now
        )
        assertEquals(MarketDataFreshness.UNKNOWN, result.status)
    }

    private fun session(
        date: String,
        start: String,
        end: String,
        secId: String = "SBER",
        boardId: String = "TQBR"
    ) = MoexSessionPeriod(
        tradeDate = LocalDate.parse(date),
        session = 1,
        boardId = boardId,
        secId = secId,
        type = "main",
        startsAt = LocalDateTime.parse("$date $start", formatter),
        endsAt = LocalDateTime.parse("$date $end", formatter)
    )
}
