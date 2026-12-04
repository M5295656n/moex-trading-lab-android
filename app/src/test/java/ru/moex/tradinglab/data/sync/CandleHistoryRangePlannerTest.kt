package ru.moex.tradinglab.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.moex.tradinglab.data.local.CandleBorderEntity

class CandleHistoryRangePlannerTest {
    private val now = 1_801_234_567_890L

    @Test
    fun firstLoadStartsAtFreshAdvertisedBeginInsteadOfIssDefaultWindow() {
        assertEquals(
            "2011-12-15 10:00:00",
            CandleHistoryRangePlanner.resolveFrom(null, null, border(), 60, now)
        )
    }

    @Test
    fun requestEarlierThanStoredHistoryBackfillsFromRequestedDate() {
        assertEquals(
            "2020-01-01",
            CandleHistoryRangePlanner.resolveFrom("2025-01-01", "2020-01-01", border(), 60, now)
        )
    }

    @Test
    fun advertisedBeginClampsRequestsOutsideAvailableEndpointRange() {
        assertEquals(
            "2021-06-01",
            CandleHistoryRangePlanner.resolveFrom("2020-01-01", null, border(begin = "2021-06-01"), 60, now)
        )
    }

    @Test
    fun freshStoredBoundaryRemainsInclusiveWhenItIsInsideAdvertisedRange() {
        assertEquals(
            "2025-02-03 10:00:00",
            CandleHistoryRangePlanner.resolveFrom("2025-02-03 10:00:00", null, border(), 60, now)
        )
    }

    @Test
    fun emptyInvalidStaleWrongIntervalOrUnknownBoundaryNeverRestrictsRequest() {
        assertEquals(null, CandleHistoryRangePlanner.resolveFrom(null, null, border(status = "EMPTY"), 60, now))
        assertEquals(null, CandleHistoryRangePlanner.resolveFrom(null, null, border(status = "INVALID_RESPONSE"), 60, now))
        assertEquals(null, CandleHistoryRangePlanner.resolveFrom(null, null, border(fetchedAt = now - CandleHistoryRangePlanner.MAX_BORDER_AGE_MILLIS - 1), 60, now))
        assertEquals(null, CandleHistoryRangePlanner.resolveFrom(null, null, border(), 10, now))
        assertEquals(null, CandleHistoryRangePlanner.resolveFrom(null, null, border(begin = null), 60, now))
    }

    @Test
    fun invalidOrMissingBorderPreservesExistingFallbackBehavior() {
        assertEquals(
            "2024-01-01",
            CandleHistoryRangePlanner.resolveFrom("2024-01-01", null, null, 60, now)
        )
    }

    private fun border(
        begin: String? = "2011-12-15 10:00:00",
        status: String = "AVAILABLE",
        fetchedAt: Long = now
    ) = CandleBorderEntity(
        instrumentId = "SHARES:TQBR:SBER",
        interval = 60,
        begin = begin,
        end = "2026-12-04 12:00:00",
        source = "MOEX ISS",
        endpoint = "engines/stock/markets/shares/boards/TQBR/securities/SBER/candleborders",
        fetchedAtEpochMillis = fetchedAt,
        status = status,
        skippedRows = 0
    )
}
