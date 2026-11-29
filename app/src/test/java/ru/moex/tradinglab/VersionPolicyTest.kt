package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointNine() {
        assertEquals(10, BuildConfig.VERSION_CODE)
        assertEquals("1.0.9", BuildConfig.VERSION_NAME)
    }
}
