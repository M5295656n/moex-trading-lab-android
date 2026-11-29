package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointFour() {
        assertEquals(5, BuildConfig.VERSION_CODE)
        assertEquals("1.0.4", BuildConfig.VERSION_NAME)
    }
}
