package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointThirteen() {
        assertEquals(14, BuildConfig.VERSION_CODE)
        assertEquals("1.0.13", BuildConfig.VERSION_NAME)
    }
}
