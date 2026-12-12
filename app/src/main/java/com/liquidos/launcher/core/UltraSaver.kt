package com.liquidos.launcher.core

import android.provider.Settings

/** When the launcher's own Ultra Saver should switch itself on or off. Plain Kotlin, so it is unit-tested. */
object SaverRule {
    const val DEFAULT_ON_AT = 20     // turn on at or below this charge (when not charging)
    const val DEFAULT_OFF_AT = 25    // and turn off again at or above this, so it does not flicker around the on level
    val ON_CHOICES = listOf(5, 10, 15, 20, 25, 30, 40, 50)
    val OFF_CHOICES = listOf(10, 15, 20, 25, 30, 40, 50, 60, 80, 100)

    /** The next value in [choices] after [cur] (back to the first at the end). */
    fun cycle(choices: List<Int>, cur: Int): Int = choices.firstOrNull { it > cur } ?: choices.first()

    const val BRIGHTNESS_CAP = 89        // 35% of 255
    const val TIMEOUT_MS = 15_000

    /** The brightness to set while saving: the cap, or null when the screen is already at or below it. */
    fun brightnessTarget(current: Int, cap: Int = BRIGHTNESS_CAP): Int? = if (current > cap) cap else null
    /** The screen timeout to set while saving, or null when it is already that short. */
    fun timeoutTarget(currentMs: Int, wantMs: Int = TIMEOUT_MS): Int? = if (currentMs > wantMs) wantMs else null
    /** Put a system value back only if it is still the one Ultra Saver set (you may have changed it since). */
    fun shouldRestore(current: Int, setByUs: Int): Boolean = setByUs >= 0 && current == setByUs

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
        applySystem(on)
        GlassEngine.notifyChanged()
    }

    /** Lowers the system brightness and screen timeout while Ultra Saver is on, and puts them back. Needs Modify System Settings; does nothing without it. */
    private fun applySystem(on: Boolean) {
        val ctx = Prefs.context() ?: return
        try {
            if (!Settings.System.canWrite(ctx)) return
            val cr = ctx.contentResolver
            if (on) {
                Prefs.saverSetBrightness = -1; Prefs.saverSetTimeout = -1
                if (Prefs.saverDimScreen) {
                    val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                    SaverRule.brightnessTarget(cur)?.let {
                        Prefs.saverPrevBrightness = cur; Prefs.saverPrevBrightMode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, it); Prefs.saverSetBrightness = it
                    }
                }
                if (Prefs.saverShortTimeout) {
                    val cur = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 30000)
                    SaverRule.timeoutTarget(cur)?.let { Prefs.saverPrevTimeout = cur; Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, it); Prefs.saverSetTimeout = it }
                }
            } else {
                if (SaverRule.shouldRestore(Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, -2), Prefs.saverSetBrightness)) {
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, Prefs.saverPrevBrightness)
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Prefs.saverPrevBrightMode)
                }
                if (SaverRule.shouldRestore(Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, -2), Prefs.saverSetTimeout)) Settings.System.putInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, Prefs.saverPrevTimeout)
                Prefs.saverSetBrightness = -1; Prefs.saverSetTimeout = -1
            }
        } catch (_: Exception) {}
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


