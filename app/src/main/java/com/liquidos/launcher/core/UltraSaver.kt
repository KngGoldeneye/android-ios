package com.liquidos.launcher.core

/** When the launcher's own Ultra Saver should switch itself on or off. Plain Kotlin, so it is unit-tested. */
object SaverRule {
    const val ON_AT = 20      // turn on at or below this charge (when not charging)
    const val OFF_AT = 25     // and turn off again above this, so it does not flicker around 20%

    /** true = turn Ultra Saver on, false = turn it off, null = leave it alone. Only a saver that switched itself on is switched off again. */
    fun decide(level: Int, charging: Boolean, active: Boolean, byAuto: Boolean, autoEnabled: Boolean): Boolean? = when {
        level < 0 -> null
        autoEnabled && !active && !charging && level <= ON_AT -> true
        active && byAuto && (!autoEnabled || charging || level >= OFF_AT) -> false
        else -> null
    }
}

/**
 * Ultra Saver: Reduce Transparency and Reduce Motion in one switch (fewer shader draws, no spring animations). It remembers what the two
 * were before, so turning it off puts your own choices back. It can be switched from Control Center, or it turns itself on at 20% and
 * off again once the phone is charging or back above 25%.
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

    /** Called whenever the battery reading changes. */
    fun onBattery(level: Int, charging: Boolean) {
        SaverRule.decide(level, charging, Prefs.saverActive, Prefs.saverByAuto, Prefs.saverAuto)?.let { set(it, auto = true) }
    }
}
