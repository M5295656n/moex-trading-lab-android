package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointSix() {
        assertEquals(7, BuildConfig.VERSION_CODE)
        assertEquals("1.0.6", BuildConfig.VERSION_NAME)
    }
}
