package ru.moex.tradinglab.data.remote

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoexCandleBordersRepositoryTest {
    @Test
    fun loadsAndSortsIntervalRangesForExactInstrumentBoard() = runBlocking {
        val client = FakeClient(
            rows = listOf(
                row("""{"interval":7,"begin":"2020-01-01","end":"2026-11-28"}"""),
                row("""{"interval":31,"begin":"2010-01-01","end":"2026-11-01"}"""),
                row("""{"interval":7,"begin":"2020-01-01","end":"2026-11-28"}""")
            )
        )
        val result = MoexCandleBordersRepository(client).load(instrument())

        assertEquals(
            "engines/stock/markets/shares/boards/TQBR/securities/SBER/candleborders",
            client.requestedEndpoint
        )
        assertEquals("borders", client.requestedTableName)
        assertEquals(CandleBordersStatus.AVAILABLE, result.status)
        assertEquals(2, result.borders.size)
        assertEquals(listOf(7, 31), result.borders.map { it.interval })
        assertEquals("2010-01-01", result.borders.last().begin)
        assertEquals(0, result.skippedRows)
    }

    @Test
    fun successfulEmptyTableIsNotTreatedAsTransportFailure() = runBlocking {
        val result = MoexCandleBordersRepository(FakeClient(emptyList())).load(instrument())

        assertEquals(CandleBordersStatus.EMPTY, result.status)
        assertEquals(emptyList<IssCandleBorder>(), result.borders)
        assertEquals(0, result.skippedRows)
    }

    @Test
    fun invalidRowsAreReportedSeparatelyFromAnEmptySourceTable() = runBlocking {
        val result = MoexCandleBordersRepository(
            FakeClient(listOf(row("""{"interval":"unknown","begin":null,"end":null}""")))
        ).load(instrument())

        assertEquals(CandleBordersStatus.INVALID_RESPONSE, result.status)
        assertEquals(1, result.skippedRows)
        assertEquals(emptyList<IssCandleBorder>(), result.borders)
    }

    @Test
    fun missingBoundsRemainNullAndUnknownBoardUsesExplicitFallback() = runBlocking {
        val client = FakeClient(listOf(row("""{"interval":60}""")))
        val result = MoexCandleBordersRepository(client).load(instrument(boardId = null))

        assertEquals(
            "engines/stock/markets/shares/securities/SBER/candleborders",
            client.requestedEndpoint
        )
        assertNull(result.borders.single().begin)
        assertNull(result.borders.single().end)
    }

    private fun instrument(boardId: String? = "TQBR") = IssInstrument(
        secId = "SBER",
        name = "Sberbank",
        shortName = "Sber",
        isin = null,
        boardId = boardId,
        lotSize = null,
        currency = "RUB",
        market = MoexMarket.SHARES,
        rawFields = emptyMap()
    )

    private fun row(json: String): Map<String, com.google.gson.JsonElement?> =
        JsonParser.parseString(json).asJsonObject.entrySet().associate { it.key to it.value }

    private class FakeClient(
        private val rows: List<Map<String, com.google.gson.JsonElement?>>
    ) : MoexIssTableClient {
        var requestedEndpoint: String? = null
        var requestedTableName: String? = null

        override suspend fun getTable(
            endpoint: String,
            query: Map<String, String>,
            tableName: String
        ): IssTable {
            requestedEndpoint = endpoint
            requestedTableName = tableName
            return IssTable(
                endpoint = endpoint,
                columns = rows.flatMap { it.keys }.distinct(),
                rows = rows,
                fetchedAtEpochMillis = 1_801_234_567_890L
            )
        }
    }
}
