package ru.moex.tradinglab.data.remote

import java.time.ZoneId

/** MOEX market dates are interpreted in Moscow time regardless of device timezone. */
object MoexMoscowClock {
    val zoneId: ZoneId = ZoneId.of("Europe/Moscow")
}
