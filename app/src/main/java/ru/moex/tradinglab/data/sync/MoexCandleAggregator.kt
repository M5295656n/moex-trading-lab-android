package ru.moex.tradinglab.data.sync

import ru.moex.tradinglab.data.remote.IssCandle
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Builds larger chart candles only from complete, contiguous source candles.
 * A missing source interval or a session break ends the current segment; no
 * synthetic OHLC or zero-volume candle is created to fill it.
 */
internal object MoexCandleAggregator {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun aggregate(
        sourceCandles: List<IssCandle>,
        sourceIntervalMinutes: Int,
        targetIntervalMinutes: Int
    ): List<IssCandle> {
        require(sourceIntervalMinutes > 0) { "Source interval must be positive" }
        require(targetIntervalMinutes > sourceIntervalMinutes &&
            targetIntervalMinutes % sourceIntervalMinutes == 0
        ) { "Target interval must be an integer multiple of source interval" }

        val groupSize = targetIntervalMinutes / sourceIntervalMinutes
        val sorted = sourceCandles.sortedBy { parse(it.begin) }
        val segments = mutableListOf<MutableList<IssCandle>>()

        sorted.forEach { candle ->
            val begin = parse(candle.begin)
            val end = candle.end?.let(::parse)
            val duration = end?.let { Duration.between(begin, it).seconds }
            val isCompleteSourceCandle = duration != null &&
                duration in (sourceIntervalMinutes * 60L - 1)..(sourceIntervalMinutes * 60L)
            if (!isCompleteSourceCandle) {
                segments.add(mutableListOf())
                return@forEach
            }

            val previous = segments.lastOrNull()?.lastOrNull()
            val contiguous = previous?.let { prior ->
                val priorEnd = prior.end?.let(::parse)
                val gap = priorEnd?.let { Duration.between(it, begin).seconds }
                gap != null && gap in 0L..1L
            } ?: false

            if (!contiguous) segments.add(mutableListOf())
            segments.last().add(candle)
        }

        return segments.flatMap { segment ->
            segment.windowed(size = groupSize, step = groupSize, partialWindows = false)
                .mapNotNull(::toAggregate)
        }
    }

    private fun toAggregate(group: List<IssCandle>): IssCandle? {
        if (group.isEmpty()) return null
        val opens = group.map { it.open }
        val highs = group.map { it.high }
        val lows = group.map { it.low }
        val closes = group.map { it.close }
        if (group.any { candle ->
                listOf(candle.open, candle.high, candle.low, candle.close)
                    .any { it == null || !it.isFinite() }
            }
        ) return null

        val open = opens.first()!!
        val close = closes.last()!!
        val high = highs.maxOf { it!! }
        val low = lows.minOf { it!! }
        if (high < maxOf(open, close) || low > minOf(open, close) || high < low) return null

        return IssCandle(
            begin = group.first().begin,
            end = group.last().end,
            open = open,
            high = high,
            low = low,
            close = close,
            value = sumIfComplete(group.map { it.value }),
            volume = sumIfComplete(group.map { it.volume })
        )
    }

    private fun sumIfComplete(values: List<Double?>): Double? =
        if (values.all { it != null && it.isFinite() }) values.sumOf { it!! } else null

    private fun parse(value: String): LocalDateTime =
        LocalDateTime.parse(value, formatter)
}
