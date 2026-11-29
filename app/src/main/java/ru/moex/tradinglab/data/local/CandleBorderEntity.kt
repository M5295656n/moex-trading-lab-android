package ru.moex.tradinglab.data.local

import androidx.room.Entity
import androidx.room.Index

/**
 * Source-reported availability boundary for one MOEX ISS candle interval.
 * This is metadata about endpoint coverage, not proof that every candle exists.
 */
@Entity(
    tableName = "candle_borders",
    primaryKeys = ["instrumentId", "interval"],
    indices = [Index(value = ["instrumentId", "fetchedAtEpochMillis"])]
)
data class CandleBorderEntity(
    val instrumentId: String,
    val interval: Int,
    val begin: String?,
    val end: String?,
    val source: String,
    val endpoint: String,
    val fetchedAtEpochMillis: Long,
    val status: String,
    val skippedRows: Int
)
