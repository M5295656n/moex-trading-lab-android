package ru.moex.tradinglab.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.moex.tradinglab.data.remote.IssCandle

class MoexCandleAggregatorTest {
    @Test
    fun aggregatesThreeContiguousTenMinuteCandlesIntoThirtyMinutes() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "10:10", 10.0, 12.0, 9.0, 11.0, 100.0, 10.0),
                candle("10:10", "10:20", 11.0, 13.0, 10.0, 12.0, 200.0, 20.0),
                candle("10:20", "10:30", 12.0, 14.0, 11.0, 13.0, 300.0, 30.0)
            ),
            sourceIntervalMinutes = 10,
            targetIntervalMinutes = 30
        )

        assertEquals(1, result.size)
        assertEquals("2026-11-27 10:00:00", result.single().begin)
        assertEquals("2026-11-27 10:30:00", result.single().end)
        assertEquals(10.0, result.single().open!!, 0.000001)
        assertEquals(14.0, result.single().high!!, 0.000001)
        assertEquals(9.0, result.single().low!!, 0.000001)
        assertEquals(13.0, result.single().close!!, 0.000001)
        assertEquals(600.0, result.single().value!!, 0.000001)
        assertEquals(60.0, result.single().volume!!, 0.000001)
    }

    @Test
    fun aggregatesFourContiguousHourlyCandlesIntoFourHours() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "11:00", 10.0, 11.0, 9.0, 10.5, 10.0, 1.0),
                candle("11:00", "12:00", 10.5, 12.0, 10.0, 11.5, 20.0, 2.0),
                candle("12:00", "13:00", 11.5, 13.0, 11.0, 12.5, 30.0, 3.0),
                candle("13:00", "14:00", 12.5, 14.0, 12.0, 13.5, 40.0, 4.0)
            ),
            sourceIntervalMinutes = 60,
            targetIntervalMinutes = 240
        )

        assertEquals(1, result.size)
        assertEquals("2026-11-27 10:00:00", result.single().begin)
        assertEquals("2026-11-27 14:00:00", result.single().end)
        assertEquals(14.0, result.single().high!!, 0.000001)
        assertEquals(100.0, result.single().value!!, 0.000001)
    }

    @Test
    fun doesNotAggregateAcrossSessionBreakOrMissingSourceCandle() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "11:00", 10.0, 11.0, 9.0, 10.5, 10.0, 1.0),
                candle("11:00", "12:00", 10.5, 12.0, 10.0, 11.5, 20.0, 2.0),
                candle("13:00", "14:00", 11.5, 13.0, 11.0, 12.5, 30.0, 3.0),
                candle("14:00", "15:00", 12.5, 14.0, 12.0, 13.5, 40.0, 4.0)
            ),
            sourceIntervalMinutes = 60,
            targetIntervalMinutes = 240
        )

        assertEquals(0, result.size)
    }

    @Test
    fun doesNotInventMissingVolumeOrValue() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "11:00", 10.0, 11.0, 9.0, 10.5, null, 1.0),
                candle("11:00", "12:00", 10.5, 12.0, 10.0, 11.5, 20.0, 2.0),
                candle("12:00", "13:00", 11.5, 13.0, 11.0, 12.5, 30.0, 3.0),
                candle("13:00", "14:00", 12.5, 14.0, 12.0, 13.5, 40.0, 4.0)
            ),
            sourceIntervalMinutes = 60,
            targetIntervalMinutes = 240
        )

        assertEquals(1, result.size)
        assertNull(result.single().value)
        assertEquals(10.0, result.single().volume!!, 0.000001)
    }

    @Test
    fun rejectsGroupWhenFinalSourceCandleIsShorterThanItsInterval() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "11:00", 10.0, 11.0, 9.0, 10.5, 10.0, 1.0),
                candle("11:00", "12:00", 10.5, 12.0, 10.0, 11.5, 20.0, 2.0),
                candle("12:00", "13:00", 11.5, 13.0, 11.0, 12.5, 30.0, 3.0),
                candle("13:00", "13:50", 12.5, 14.0, 12.0, 13.5, 40.0, 4.0)
            ),
            sourceIntervalMinutes = 60,
            targetIntervalMinutes = 240
        )

        assertEquals(0, result.size)
    }

    @Test
    fun ignoresIncompleteTrailingGroup() {
        val result = MoexCandleAggregator.aggregate(
            listOf(
                candle("10:00", "11:00", 10.0, 11.0, 9.0, 10.5, 10.0, 1.0),
                candle("11:00", "12:00", 10.5, 12.0, 10.0, 11.5, 20.0, 2.0),
                candle("12:00", "13:00", 11.5, 13.0, 11.0, 12.5, 30.0, 3.0)
            ),
            sourceIntervalMinutes = 60,
            targetIntervalMinutes = 240
        )

        assertEquals(0, result.size)
    }

    private fun candle(
        beginTime: String,
        endTime: String,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        value: Double?,
        volume: Double?
    ) = IssCandle(
        begin = "2026-11-27 $beginTime:00",
        end = "2026-11-27 $endTime:00",
        open = open,
        high = high,
        low = low,
        close = close,
        value = value,
        volume = volume
    )
}
