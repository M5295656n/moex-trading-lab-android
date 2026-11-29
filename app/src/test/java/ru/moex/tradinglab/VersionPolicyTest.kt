package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointSeven() {
        assertEquals(8, BuildConfig.VERSION_CODE)
        assertEquals("1.0.7", BuildConfig.VERSION_NAME)
    }
}
