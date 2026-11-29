package ru.moex.tradinglab.data.remote

import com.google.gson.JsonElement
import java.util.LinkedHashMap

enum class MoexMarket(
    val catalogEndpoint: String,
    private val marketPath: String
) {
    SHARES("engines/stock/markets/shares/securities", "engines/stock/markets/shares"),
    FUTURES("engines/futures/markets/forts/securities", "engines/futures/markets/forts"),
    INDICES("engines/stock/markets/index/securities", "engines/stock/markets/index");

    fun candlesEndpoint(secId: String, boardId: String? = null): String {
        require(secId.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid MOEX SECID" }
        val board = boardId?.takeIf(String::isNotBlank)?.let {
            require(it.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid MOEX BOARDID" }
            "/boards/$it"
        }.orEmpty()
        return "$marketPath$board/securities/$secId/candles"
    }

    fun candleBordersEndpoint(secId: String, boardId: String? = null): String =
        candlesEndpoint(secId, boardId).removeSuffix("/candles") + "/candleborders"
}

data class IssInstrument(
    val secId: String,
    val name: String,
    val shortName: String?,
    val isin: String?,
    val boardId: String?,
    val lotSize: Double?,
    val currency: String?,
    val market: MoexMarket,
    val source: String = "MOEX ISS",
    val rawFields: Map<String, String?>
)

data class IssCandle(
    val begin: String,
    val end: String?,
    val open: Double?,
    val high: Double?,
    val low: Double?,
    val close: Double?,
    val value: Double?,
    val volume: Double?
)

enum class HistoryCompleteness {
    COMPLETE,
    PAGE_LIMIT_REACHED,
    PAGINATION_STALLED
}

data class IssCatalogResult(
    val instruments: List<IssInstrument>,
    val source: String,
    val endpoint: String,
    val fetchedAtEpochMillis: Long,
    val pageCount: Int,
    val requestedPageSize: Int,
    val completeness: HistoryCompleteness,
    val skippedRows: Int,
    val pageStarts: List<Int>
) {
    val isComplete: Boolean get() = completeness == HistoryCompleteness.COMPLETE
}

data class IssHistoryResult(
    val candles: List<IssCandle>,
    val source: String,
    val endpoint: String,
    val fetchedAtEpochMillis: Long,
    val pageCount: Int,
    val requestedPageSize: Int,
    val completeness: HistoryCompleteness,
    val skippedRows: Int,
    val pageStarts: List<Int>
) {
    val isComplete: Boolean get() = completeness == HistoryCompleteness.COMPLETE
    val firstBegin: String? get() = candles.firstOrNull()?.begin
    val lastBegin: String? get() = candles.lastOrNull()?.begin
}

/**
 * Read-only catalog and candle-history layer over the low-level ISS client.
 * It never substitutes missing market values with zero.
 */
class MoexIssDataRepository(
    private val client: MoexIssTableClient
) {
    suspend fun loadCatalog(
        market: MoexMarket,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        maxPages: Int = DEFAULT_MAX_PAGES,
        query: Map<String, String> = emptyMap()
    ): IssCatalogResult {
        require(pageSize in 1..MAX_PAGE_SIZE) { "pageSize must be between 1 and $MAX_PAGE_SIZE" }
        require(maxPages > 0) { "maxPages must be positive" }

        val instrumentsById = LinkedHashMap<String, IssInstrument>()
        val starts = mutableListOf<Int>()
        var skippedRows = 0
        var pages = 0
        var fetchedAt = System.currentTimeMillis()
        var completeness = HistoryCompleteness.PAGE_LIMIT_REACHED
        var start = 0

        while (pages < maxPages) {
            starts += start
            val table = client.getTable(
                market.catalogEndpoint,
                query + mapOf("start" to start.toString(), "limit" to pageSize.toString())
            )
            fetchedAt = table.fetchedAtEpochMillis
            pages++
            if (table.rows.isEmpty()) {
                completeness = HistoryCompleteness.COMPLETE
                break
            }
            start += table.rows.size

            var addedOnPage = 0
            table.rows.forEach { row ->
                val instrument = IssRowMapper.instrument(row, market)
                if (instrument == null) {
                    skippedRows++
                } else if (instrumentsById.putIfAbsent(
                    instrument.market.name + ":" + instrument.boardId.orEmpty() + ":" + instrument.secId,
                    instrument
                ) == null) {
                    addedOnPage++
                }
            }

            if (addedOnPage == 0) {
                completeness = HistoryCompleteness.PAGINATION_STALLED
                break
            }
        }

        return IssCatalogResult(
            instruments = instrumentsById.values.toList(),
            source = "MOEX ISS",
            endpoint = market.catalogEndpoint,
            fetchedAtEpochMillis = fetchedAt,
            pageCount = pages,
            requestedPageSize = pageSize,
            completeness = completeness,
            skippedRows = skippedRows,
            pageStarts = starts.toList()
        )
    }

    /**
     * Loads pages from start=0 until ISS returns an empty page, or until
     * maxPages is reached. The next offset advances by the actual number of
     * rows returned, not the requested limit, because ISS may cap page size.
     * A non-empty page with no new candle timestamps is reported as stalled.
     * Repeated timestamps replace earlier row values.
     */
    suspend fun loadCandles(
        endpoint: String,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        maxPages: Int = DEFAULT_MAX_PAGES,
        query: Map<String, String> = emptyMap()
    ): IssHistoryResult {
        require(endpoint.isNotBlank()) { "ISS candles endpoint must not be blank" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "pageSize must be between 1 and $MAX_PAGE_SIZE" }
        require(maxPages > 0) { "maxPages must be positive" }

        val candlesByBegin = LinkedHashMap<String, IssCandle>()
        val starts = mutableListOf<Int>()
        var skippedRows = 0
        var pages = 0
        var completeness = HistoryCompleteness.PAGE_LIMIT_REACHED
        var fetchedAt = System.currentTimeMillis()
        var start = 0

        while (pages < maxPages) {
            starts += start
            val table = client.getTable(
                endpoint,
                query + mapOf("start" to start.toString(), "limit" to pageSize.toString())
            )
            fetchedAt = table.fetchedAtEpochMillis
            pages++
            if (table.rows.isEmpty()) {
                completeness = HistoryCompleteness.COMPLETE
                break
            }
            start += table.rows.size

            var addedOnPage = 0
            table.rows.forEach { row ->
                val candle = IssRowMapper.candle(row)
                if (candle == null) {
                    skippedRows++
                } else {
                    val previous = candlesByBegin.put(candle.begin, candle)
                    if (previous == null) addedOnPage++
                }
            }

            if (addedOnPage == 0) {
                completeness = HistoryCompleteness.PAGINATION_STALLED
                break
            }
        }

        val sortedCandles = candlesByBegin.values.sortedBy(IssCandle::begin)
        return IssHistoryResult(
            candles = sortedCandles,
            source = "MOEX ISS",
            endpoint = endpoint,
            fetchedAtEpochMillis = fetchedAt,
            pageCount = pages,
            requestedPageSize = pageSize,
            completeness = completeness,
            skippedRows = skippedRows,
            pageStarts = starts.toList()
        )
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 500
        const val DEFAULT_MAX_PAGES = 200
        const val MAX_PAGE_SIZE = 500
    }
}

internal object IssRowMapper {
    fun instrument(row: Map<String, JsonElement?>, market: MoexMarket): IssInstrument? {
        val secId = row.string("SECID")?.takeIf(String::isNotBlank) ?: return null
        val shortName = row.string("SHORTNAME")
        val fullName = row.string("SECNAME") ?: row.string("NAME") ?: shortName ?: secId
        val raw = row.mapValues { (_, value) -> value?.takeUnless(JsonElement::isJsonNull)?.asString }
        return IssInstrument(
            secId = secId,
            name = fullName,
            shortName = shortName,
            isin = row.string("ISIN"),
            boardId = row.string("BOARDID"),
            lotSize = row.number("LOTSIZE"),
            currency = row.string("CURRENCYID") ?: row.string("SETTLECURRENCY"),
            market = market,
            rawFields = raw
        )
    }

    fun candle(row: Map<String, JsonElement?>): IssCandle? {
        val begin = row.string("begin")?.takeIf(String::isNotBlank) ?: return null
        return IssCandle(
            begin = begin,
            end = row.string("end"),
            open = row.number("open"),
            high = row.number("high"),
            low = row.number("low"),
            close = row.number("close"),
            value = row.number("value"),
            volume = row.number("volume")
        )
    }

    private fun Map<String, JsonElement?>.string(key: String): String? =
        this[key]?.takeUnless(JsonElement::isJsonNull)?.asString

    private fun Map<String, JsonElement?>.number(key: String): Double? =
        string(key)?.toDoubleOrNull()
}
