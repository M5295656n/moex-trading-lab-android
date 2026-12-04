package ru.moex.tradinglab

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionPolicyTest {
    @Test
    fun currentReleaseVersionIsOnePointZeroPointTwelve() {
        assertEquals(13, BuildConfig.VERSION_CODE)
        assertEquals("1.0.12", BuildConfig.VERSION_NAME)
    }
}
