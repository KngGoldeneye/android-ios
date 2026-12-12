package com.liquidos.launcher.core

/** When the launcher's own Ultra Saver should switch itself on or off. Plain Kotlin, so it is unit-tested. */
object SaverRule {
    const val DEFAULT_ON_AT = 20     // turn on at or below this charge (when not charging)
    const val DEFAULT_OFF_AT = 25    // and turn off again at or above this, so it does not flicker around the on level
    val ON_CHOICES = listOf(5, 10, 15, 20, 25, 30, 40, 50)
    val OFF_CHOICES = listOf(10, 15, 20, 25, 30, 40, 50, 60, 80, 100)

    /** The next value in [choices] after [cur] (back to the first at the end). */
    fun cycle(choices: List<Int>, cur: Int): Int = choices.firstOrNull { it > cur } ?: choices.first()

    /** The off level must always be above the on level. */
    fun fixOff(onAt: Int, offAt: Int): Int = if (offAt > onAt) offAt else OFF_CHOICES.firstOrNull { it > onAt } ?: 100

    /**
     * true = turn Ultra Saver on, false = turn it off, null = leave it alone. Only a saver that switched itself on is switched off again.
     * [offOnCharge]: also release it as soon as the phone is charging.
     */
    fun decide(level: Int, charging: Boolean, active: Boolean, byAuto: Boolean, autoEnabled: Boolean,
               onAt: Int = DEFAULT_ON_AT, offAt: Int = DEFAULT_OFF_AT, offOnCharge: Boolean = true): Boolean? {
        val off = fixOff(onAt, offAt)
        return when {
            level < 0 -> null
            autoEnabled && !active && !charging && level <= onAt -> true
            active && byAuto && (!autoEnabled || (offOnCharge && charging) || level >= off) -> false
            else -> null
        }
    }
}

/**
 * Ultra Saver: Reduce Transparency and Reduce Motion in one switch (fewer shader draws, no spring animations). It remembers what the two
 * were before, so turning it off puts your own choices back. It can be switched from Control Center, or it turns itself on at a charge you
 * choose (20% by default) and off again at another level (25%) or when the phone is charging.
 */
object UltraSaver {
    val active: Boolean get() = Prefs.saverActive

    fun set(on: Boolean, auto: Boolean = false) {
        if (on == Prefs.saverActive) return
        if (on) {
            Prefs.saverPrevTransparency = Prefs.reduceTransparency; Prefs.saverPrevMotion = Prefs.reduceMotion
            Prefs.reduceTransparency = true; Prefs.reduceMotion = true; Prefs.saverByAuto = auto
        } else {
            Prefs.reduceTransparency = Prefs.saverPrevTransparency; Prefs.reduceMotion = Prefs.saverPrevMotion; Prefs.saverByAuto = false
        }
        Prefs.saverActive = on
        GlassEngine.notifyChanged()
    }

    /** Next "turn on at" level; keeps the off level above it. */
    fun cycleOnAt() { Prefs.saverOnAt = SaverRule.cycle(SaverRule.ON_CHOICES, Prefs.saverOnAt); Prefs.saverOffAt = SaverRule.fixOff(Prefs.saverOnAt, Prefs.saverOffAt); recheck() }
    /** Next "turn off at" level, only levels above the on level. */
    fun cycleOffAt() {
        val choices = SaverRule.OFF_CHOICES.filter { it > Prefs.saverOnAt }
        Prefs.saverOffAt = SaverRule.cycle(choices, Prefs.saverOffAt); recheck()
    }
    fun recheck() { onBattery(SystemStateMonitor.batteryLevel, SystemStateMonitor.charging) }

    /** Called whenever the battery reading changes. */
    fun onBattery(level: Int, charging: Boolean) {
        SaverRule.decide(level, charging, Prefs.saverActive, Prefs.saverByAuto, Prefs.saverAuto, Prefs.saverOnAt, Prefs.saverOffAt, Prefs.saverOffOnCharge)?.let { set(it, auto = true) }
    }
}


