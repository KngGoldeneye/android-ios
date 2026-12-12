package com.liquidos.launcher.core

/** When the weather may be fetched again. Plain Kotlin, so it is unit-tested. */
object WeatherPolicy {
    const val TTL_MS = 2 * 60 * 60_000L      // a reading is good for two hours

    /**
     * [saving]: battery at or below 20% and not charging, Data Saver on, or Ultra Saver on. While saving, the stored reading is kept
     * (however old) and nothing is fetched in the background; only when there is no reading at all, or [force] (you tapped the widget), does it go online.
     */
    fun shouldFetch(ageMs: Long?, force: Boolean, saving: Boolean): Boolean = when {
        force -> true
        ageMs == null -> true
        saving -> false
        else -> ageMs >= TTL_MS
    }
}
