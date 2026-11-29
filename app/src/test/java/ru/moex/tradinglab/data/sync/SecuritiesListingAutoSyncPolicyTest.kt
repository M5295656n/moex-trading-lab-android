package ru.moex.tradinglab.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecuritiesListingAutoSyncPolicyTest {
    @Test
    fun skipsSecondAttemptOnSameMoscowDate() {
        assertFalse(SecuritiesListingAutoSyncPolicy.shouldAttempt("2026-11-29", "2026-11-29"))
    }

    @Test
    fun retriesOnNextMoscowDate() {
        assertTrue(SecuritiesListingAutoSyncPolicy.shouldAttempt("2026-11-30", "2026-11-29"))
    }

    @Test
    fun attemptsWhenThereWasNoPreviousSuccessfulOrFailedAttempt() {
        assertTrue(SecuritiesListingAutoSyncPolicy.shouldAttempt("2026-11-29", null))
    }

    @Test
    fun retriesWhenStoredDateIsInvalid() {
        assertTrue(SecuritiesListingAutoSyncPolicy.shouldAttempt("2026-11-29", "not-a-date"))
    }
}
