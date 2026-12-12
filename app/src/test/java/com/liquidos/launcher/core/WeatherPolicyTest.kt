package com.liquidos.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherPolicyTest {
    private val h = 60 * 60_000L
    @Test fun aFreshReadingIsKeptForTwoHours() { assertEquals(false, WeatherPolicy.shouldFetch(119 * 60_000L, false, false)); assertEquals(true, WeatherPolicy.shouldFetch(2 * h, false, false)) }
    @Test fun noReadingAtAllAlwaysFetches() { assertEquals(true, WeatherPolicy.shouldFetch(null, false, false)); assertEquals(true, WeatherPolicy.shouldFetch(null, false, true)) }
    @Test fun whileSavingAnOldReadingIsKept() { assertEquals(false, WeatherPolicy.shouldFetch(30 * h, false, true)) }
    @Test fun tappingTheWidgetAlwaysFetches() { assertEquals(true, WeatherPolicy.shouldFetch(1L, true, true)) }
}
