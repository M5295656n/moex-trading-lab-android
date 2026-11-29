package ru.moex.tradinglab.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.moex.tradinglab.data.local.MarketDataDao
import ru.moex.tradinglab.data.local.SecuritiesListingDao
import ru.moex.tradinglab.data.local.SecuritiesListingEntryEntity
import ru.moex.tradinglab.data.local.SecuritiesListingSnapshotEntity
import ru.moex.tradinglab.data.remote.SecuritiesListingArchiveSource
import ru.moex.tradinglab.data.remote.SecuritiesListingDbfParser

sealed interface SecuritiesListingSyncResult {
    data class Saved(
        val tradeDate: String,
        val storedEntries: Int,
        val filteredOutEntries: Int,
        val declaredRecords: Int,
        val status: String
    ) : SecuritiesListingSyncResult

    data object NoShareCatalog : SecuritiesListingSyncResult
}

private data class PreparedSecuritiesListing(
    val parsed: ru.moex.tradinglab.data.remote.ParsedSecuritiesListingSnapshot,
    val entries: List<SecuritiesListingEntryEntity>,
    val status: String,
    val filteredOutEntries: Int
)

/**
 * Stores only stock SECID/BOARDID pairs already present in the local MOEX catalog.
 * The source is a daily permission snapshot, never a candle schedule.
 */
class SecuritiesListingSync(
    private val archiveSource: SecuritiesListingArchiveSource,
    private val marketDataDao: MarketDataDao,
    private val securitiesListingDao: SecuritiesListingDao
) {
    suspend fun syncLatestSnapshot(): SecuritiesListingSyncResult {
        val localKeys = marketDataDao.getShareInstrumentBoardKeys()
            .map { it.secId to it.boardId }
            .toSet()
        if (localKeys.isEmpty()) return SecuritiesListingSyncResult.NoShareCatalog

        // Downloading is already performed on Dispatchers.IO by the archive client.
        // ZIP inflation, DBF parsing and filtering can process hundreds of thousands
        // of rows, so keep all CPU-heavy work off Android's main thread.
        val archive = archiveSource.download()
        val prepared = withContext(Dispatchers.Default) {
            val parsed = SecuritiesListingDbfParser.parseArchive(archive.bytes)
            val selected = parsed.entries.filter { (it.secId to it.boardId) in localKeys }
            val status = when {
                selected.isEmpty() -> "NO_LOCAL_MATCHES"
                parsed.unknownFlagCount > 0 -> "PARTIAL_FLAGS"
                parsed.duplicateRecordCount > 0 -> "COMPLETE_WITH_DUPLICATES"
                else -> "COMPLETE"
            }
            val entries = selected.map { item ->
                SecuritiesListingEntryEntity(
                    snapshotId = archive.sha256,
                    tradeDate = item.tradeDate.toString(),
                    tradeSessionDate = item.tradeSessionDate.toString(),
                    boardId = item.boardId,
                    secId = item.secId,
                    morningSession = item.morningSession,
                    eveningSession = item.eveningSession,
                    weekendSession = item.weekendSession
                )
            }
            PreparedSecuritiesListing(
                parsed = parsed,
                entries = entries,
                status = status,
                filteredOutEntries = parsed.entries.size - selected.size
            )
        }

        val parsed = prepared.parsed
        val snapshot = SecuritiesListingSnapshotEntity(
            snapshotId = archive.sha256,
            tradeDate = parsed.tradeDate.toString(),
            source = "MOEX ISS",
            sourceUrl = archive.sourceUrl,
            archiveMember = parsed.archiveMember,
            sha256 = archive.sha256,
            fetchedAtEpochMillis = archive.fetchedAtEpochMillis,
            declaredRecordCount = parsed.declaredRecordCount,
            activeRecordCount = parsed.activeRecordCount,
            storedEntryCount = prepared.entries.size,
            filteredOutEntryCount = prepared.filteredOutEntries,
            deletedRecordCount = parsed.deletedRecordCount,
            duplicateRecordCount = parsed.duplicateRecordCount,
            unknownFlagCount = parsed.unknownFlagCount,
            status = prepared.status
        )

        // Room suspend DAO calls use Room's query executor; do not block the UI.
        securitiesListingDao.saveSnapshot(snapshot, prepared.entries)
        return SecuritiesListingSyncResult.Saved(
            tradeDate = snapshot.tradeDate,
            storedEntries = snapshot.storedEntryCount,
            filteredOutEntries = snapshot.filteredOutEntryCount,
            declaredRecords = snapshot.declaredRecordCount,
            status = snapshot.status
        )
    }
}
