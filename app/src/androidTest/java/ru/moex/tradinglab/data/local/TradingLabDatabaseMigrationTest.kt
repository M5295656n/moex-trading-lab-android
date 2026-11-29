package ru.moex.tradinglab.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TradingLabDatabaseMigrationTest {
    private lateinit var context: Context
    private lateinit var database: TradingLabDatabase
    private val databaseName = "migration-test.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getDatabasePath(databaseName).parentFile?.mkdirs()
        context.deleteDatabase(databaseName)
        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(databaseName), null)
        legacy.execSQL("""
            CREATE TABLE IF NOT EXISTS instruments (
                secId TEXT NOT NULL PRIMARY KEY,
                shortName TEXT NOT NULL,
                instrumentType TEXT NOT NULL,
                engine TEXT NOT NULL,
                market TEXT NOT NULL,
                source TEXT NOT NULL,
                updatedAtEpochMillis INTEGER NOT NULL
            )
        """.trimIndent())
        legacy.execSQL("""
            INSERT INTO instruments VALUES ('SBER', 'Сбербанк', 'SHARES', 'stock', 'shares', 'MOEX ISS', 123)
        """.trimIndent())
        legacy.version = 1
        legacy.close()

        database = Room.databaseBuilder(context, TradingLabDatabase::class.java, databaseName)
            .addMigrations(
                TradingLabDatabase.MIGRATION_1_2,
                TradingLabDatabase.MIGRATION_2_3,
                TradingLabDatabase.MIGRATION_3_4,
                TradingLabDatabase.MIGRATION_4_5
            )
            .build()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migrationPreservesLegacyRowsAndPersistsCatalogDiagnostics() = runBlocking {
        val legacyRows = database.openHelper.readableDatabase.query("SELECT * FROM instruments")
        assertEquals(1, legacyRows.count)
        legacyRows.moveToFirst()
        assertEquals("SBER", legacyRows.getString(0))
        legacyRows.close()

        val instrument = MarketInstrumentEntity(
            instrumentId = "SHARES:TQBR:SBER",
            secId = "SBER",
            name = "Сбербанк",
            shortName = "Сбер",
            isin = null,
            boardId = "TQBR",
            lotSize = 10.0,
            currency = "RUB",
            market = "SHARES",
            source = "MOEX ISS",
            rawFieldsJson = null,
            fetchedAtEpochMillis = 456
        )
        database.marketDataDao().saveCatalog(
            items = listOf(instrument),
            sync = CatalogSyncEntity(
                market = "SHARES",
                source = "MOEX ISS",
                endpoint = "engines/stock/markets/shares/securities",
                fetchedAtEpochMillis = 789,
                instrumentCount = 1,
                pageCount = 1,
                pageSize = 500,
                completeness = "COMPLETE",
                skippedRows = 0
            )
        )
        val catalogRows = database.openHelper.readableDatabase.query(
            "SELECT market, instrumentCount, completeness FROM catalog_sync"
        )
        assertEquals(1, catalogRows.count)
        catalogRows.moveToFirst()
        assertEquals("SHARES", catalogRows.getString(0))
        assertEquals(1, catalogRows.getInt(1))
        assertEquals("COMPLETE", catalogRows.getString(2))
        catalogRows.close()

        database.marketDataDao().replaceCandleBorders(
            instrumentId = instrument.instrumentId,
            items = listOf(
                CandleBorderEntity(
                    instrumentId = instrument.instrumentId,
                    interval = 24,
                    begin = "2010-01-01",
                    end = "2026-11-28",
                    source = "MOEX ISS",
                    endpoint = "engines/stock/markets/shares/boards/TQBR/securities/SBER/candleborders",
                    fetchedAtEpochMillis = 999,
                    status = "AVAILABLE",
                    skippedRows = 0
                )
            )
        )
        val borderRows = database.openHelper.readableDatabase.query(
            "SELECT interval, begin, end, source FROM candle_borders WHERE instrumentId = 'SHARES:TQBR:SBER'"
        )
        assertEquals(1, borderRows.count)
        borderRows.moveToFirst()
        assertEquals(24, borderRows.getInt(0))
        assertEquals("2010-01-01", borderRows.getString(1))
        assertEquals("2026-11-28", borderRows.getString(2))
        assertEquals("MOEX ISS", borderRows.getString(3))
        borderRows.close()

        assertEquals(5, database.openHelper.readableDatabase.version)
    }

    @Test
    fun migrationFromRealRoomVersion3SchemaCreatesListingTablesAndPreservesRows() {
        val fixtureName = "migration-v3-fixture.db"
        context.deleteDatabase(fixtureName)
        val legacy = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(fixtureName), null)
        legacy.execSQL("""
            CREATE TABLE IF NOT EXISTS instruments (
                secId TEXT NOT NULL PRIMARY KEY,
                shortName TEXT NOT NULL,
                instrumentType TEXT NOT NULL,
                engine TEXT NOT NULL,
                market TEXT NOT NULL,
                source TEXT NOT NULL,
                updatedAtEpochMillis INTEGER NOT NULL
            )
        """.trimIndent())
        legacy.execSQL("INSERT INTO instruments VALUES ('GAZP', 'Газпром', 'SHARES', 'stock', 'shares', 'MOEX ISS', 321)")
        legacy.version = 1
        legacy.close()

        val version3 = Room.databaseBuilder(context, RoomV3FixtureDatabase::class.java, fixtureName)
            .addMigrations(TradingLabDatabase.MIGRATION_1_2, TradingLabDatabase.MIGRATION_2_3)
            .build()
        assertEquals(3, version3.openHelper.readableDatabase.version)
        version3.close()

        val version4 = Room.databaseBuilder(context, TradingLabDatabase::class.java, fixtureName)
            .addMigrations(TradingLabDatabase.MIGRATION_3_4, TradingLabDatabase.MIGRATION_4_5)
            .build()
        val db = version4.openHelper.readableDatabase
        assertEquals(5, db.version)

        val legacyRows = db.query("SELECT secId FROM instruments WHERE secId = 'GAZP'")
        assertEquals(1, legacyRows.count)
        legacyRows.close()

        val snapshots = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'securities_listing_snapshots'")
        assertEquals(1, snapshots.count)
        snapshots.close()
        val entries = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'securities_listing_entries'")
        assertEquals(1, entries.count)
        entries.close()
        val borders = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'candle_borders'")
        assertEquals(1, borders.count)
        borders.close()
        version4.close()
        context.deleteDatabase(fixtureName)
    }

}
