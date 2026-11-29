package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointTwo() {
        assertEquals(3, BuildConfig.VERSION_CODE)
        assertEquals("1.0.2", BuildConfig.VERSION_NAME)
    }
}
