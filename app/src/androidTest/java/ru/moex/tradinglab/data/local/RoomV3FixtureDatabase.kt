package ru.moex.tradinglab.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Test-only Room schema pinned to database version 3.
 * It creates a genuine v3 database before the production v3→v4 migration test.
 */
@Database(
    entities = [
        InstrumentEntity::class,
        MarketInstrumentEntity::class,
        CandleEntity::class,
        HistoryCoverageEntity::class,
        CatalogSyncEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class RoomV3FixtureDatabase : RoomDatabase()
