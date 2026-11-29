package ru.moex.tradinglab.data.sync

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.moex.tradinglab.data.remote.MoexMoscowClock
import java.time.LocalDate

sealed interface SecuritiesListingAutoSyncResult {
    data object AlreadyAttemptedToday : SecuritiesListingAutoSyncResult
    data object CatalogUnavailable : SecuritiesListingAutoSyncResult
    data object InProgress : SecuritiesListingAutoSyncResult
    data class Completed(val result: SecuritiesListingSyncResult) : SecuritiesListingAutoSyncResult
    data class Failed(val message: String) : SecuritiesListingAutoSyncResult
}

/**
 * Runs the public SecuritiesListing snapshot at most once per Moscow calendar day
 * while the app is opened. This is not a background scheduler.
 */
class SecuritiesListingAutoSync(
    context: Context,
    private val sync: SecuritiesListingSync,
    private val todayProvider: () -> LocalDate = { LocalDate.now(MoexMoscowClock.zoneId) }
) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    suspend fun syncIfDue(): SecuritiesListingAutoSyncResult {
        if (!mutex.tryLock()) return SecuritiesListingAutoSyncResult.InProgress
        try {
            return mutex.withLock {
                val today = todayProvider()
                val todayText = today.toString()
                val lastAttempt = preferences.getString(KEY_LAST_ATTEMPT_DATE, null)
                if (!SecuritiesListingAutoSyncPolicy.shouldAttempt(todayText, lastAttempt)) {
                    return@withLock SecuritiesListingAutoSyncResult.AlreadyAttemptedToday
                }

                try {
                    when (val result = sync.syncLatestSnapshot()) {
                        SecuritiesListingSyncResult.NoShareCatalog ->
                            SecuritiesListingAutoSyncResult.CatalogUnavailable
                        is SecuritiesListingSyncResult.Saved -> {
                            preferences.edit().putString(KEY_LAST_ATTEMPT_DATE, todayText).apply()
                            SecuritiesListingAutoSyncResult.Completed(result)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // Avoid retrying on every Activity recreation; the next app day retries.
                    preferences.edit().putString(KEY_LAST_ATTEMPT_DATE, todayText).apply()
                    SecuritiesListingAutoSyncResult.Failed(
                        error.message ?: error.javaClass.simpleName
                    )
                }
            }
        } finally {
            mutex.unlock()
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "securities_listing_auto_sync"
        private const val KEY_LAST_ATTEMPT_DATE = "last_attempt_moscow_date"
        private val mutex = Mutex()
    }
}

object SecuritiesListingAutoSyncPolicy {
    fun shouldAttempt(today: String, lastAttemptDate: String?): Boolean =
        lastAttemptDate != today
}
