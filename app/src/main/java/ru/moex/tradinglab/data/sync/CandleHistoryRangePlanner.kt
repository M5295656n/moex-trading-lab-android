package ru.moex.tradinglab.data.sync

import ru.moex.tradinglab.data.local.CandleBorderEntity

/**
 * Uses a recent, valid MOEX ISS candleborders snapshot only to constrain the
 * earliest candle request. The reported range is not evidence of continuity.
 */
object CandleHistoryRangePlanner {
    const val MAX_BORDER_AGE_MILLIS = 24L * 60L * 60L * 1000L

    fun resolveFrom(
        lastStoredBegin: String?,
        initialFrom: String?,
        border: CandleBorderEntity?,
        requestedInterval: Int,
        nowEpochMillis: Long,
        maxBorderAgeMillis: Long = MAX_BORDER_AGE_MILLIS
    ): String? {
        val requestedFrom = listOfNotNull(
            lastStoredBegin?.takeIf(String::isNotBlank),
            initialFrom?.takeIf(String::isNotBlank)
        ).minOrNull()

        val advertisedBegin = border
            ?.takeIf { it.status == "AVAILABLE" && it.source == "MOEX ISS" }
            ?.takeIf { it.interval == requestedInterval }
            ?.takeIf { nowEpochMillis - it.fetchedAtEpochMillis in 0..maxBorderAgeMillis }
            ?.begin
            ?.takeIf(::isIssTimestamp)

        if (advertisedBegin == null) return requestedFrom
        if (requestedFrom == null || requestedFrom < advertisedBegin) return advertisedBegin
        return requestedFrom
    }

    private fun isIssTimestamp(value: String): Boolean =
        value.matches(Regex("\\d{4}-\\d{2}-\\d{2}(?:[ T]\\d{2}:\\d{2}(?::\\d{2})?)?"))
}
