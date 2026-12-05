package ru.moex.tradinglab.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class BacktestHistoryRepositoryRangeTest {
    @Test
    fun dateOnlyRangeIncludesTheEntireFinalTradingDay() {
        assertEquals(
            "2026-01-05 00:00:00" to "2026-01-06 23:59:59",
            BacktestHistoryRepository.dailyCandleQueryRange("2026-01-05", "2026-01-06")
        )
    }

    @Test
    fun explicitTimestampBoundsArePreservedAndIsoSeparatorIsNormalized() {
        assertEquals(
            "2026-01-05 09:00:00" to "2026-01-06 23:59:59",
            BacktestHistoryRepository.dailyCandleQueryRange(
                "2026-01-05T09:00:00",
                "2026-01-06T23:59:59"
            )
        )
    }
}
