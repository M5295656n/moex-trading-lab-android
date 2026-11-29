package ru.moex.tradinglab.data.remote

import com.google.gson.JsonElement

/**
 * One interval-specific history boundary returned by MOEX ISS candleborders.
 * Bounds are kept nullable because the source response, not the client, owns
 * whether a particular edge is supplied.
 */
data class IssCandleBorder(
    val interval: Int,
    val begin: String?,
    val end: String?
)

enum class CandleBordersStatus {
    AVAILABLE,
    EMPTY,
    INVALID_RESPONSE
}

data class IssCandleBordersResult(
    val borders: List<IssCandleBorder>,
    val source: String,
    val endpoint: String,
    val fetchedAtEpochMillis: Long,
    val status: CandleBordersStatus,
    val skippedRows: Int
)

/**
 * Reads public MOEX ISS candleborders for the exact instrument trading board.
 * An empty successful table is reported as EMPTY; transport/HTTP/decoder
 * failures are allowed to propagate and are never disguised as no history.
 */
class MoexCandleBordersRepository(
    private val client: MoexIssTableClient
) {
    suspend fun load(instrument: IssInstrument): IssCandleBordersResult {
        val endpoint = instrument.market.candleBordersEndpoint(
            instrument.secId,
            instrument.boardId
        )
        val table = client.getTable(endpoint = endpoint, tableName = "borders")
        var skippedRows = 0
        val borders = table.rows.mapNotNull { row ->
            val interval = row.intValue("interval")
            if (interval == null || interval <= 0) {
                skippedRows++
                null
            } else {
                IssCandleBorder(
                    interval = interval,
                    begin = row.stringValue("begin"),
                    end = row.stringValue("end")
                )
            }
        }.distinctBy { Triple(it.interval, it.begin, it.end) }
            .sortedWith(compareBy(IssCandleBorder::interval, IssCandleBorder::begin))

        val status = when {
            table.rows.isEmpty() -> CandleBordersStatus.EMPTY
            borders.isEmpty() -> CandleBordersStatus.INVALID_RESPONSE
            else -> CandleBordersStatus.AVAILABLE
        }
        return IssCandleBordersResult(
            borders = borders,
            source = "MOEX ISS",
            endpoint = endpoint,
            fetchedAtEpochMillis = table.fetchedAtEpochMillis,
            status = status,
            skippedRows = skippedRows
        )
    }

    private fun Map<String, JsonElement?>.stringValue(key: String): String? =
        this[key]?.takeUnless(JsonElement::isJsonNull)?.asString

    private fun Map<String, JsonElement?>.intValue(key: String): Int? =
        stringValue(key)?.toIntOrNull()
}
