package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointEight() {
        assertEquals(9, BuildConfig.VERSION_CODE)
        assertEquals("1.0.8", BuildConfig.VERSION_NAME)
    }
}
