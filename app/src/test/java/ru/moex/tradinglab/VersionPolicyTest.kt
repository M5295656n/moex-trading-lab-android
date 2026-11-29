package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointThree() {
        assertEquals(4, BuildConfig.VERSION_CODE)
        assertEquals("1.0.3", BuildConfig.VERSION_NAME)
    }
}
