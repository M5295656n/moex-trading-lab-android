package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointEleven() {
        assertEquals(12, BuildConfig.VERSION_CODE)
        assertEquals("1.0.11", BuildConfig.VERSION_NAME)
    }
}
