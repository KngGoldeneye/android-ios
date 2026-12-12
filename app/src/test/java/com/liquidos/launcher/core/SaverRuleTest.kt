package com.liquidos.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaverRuleTest {
    private fun d(level: Int, charging: Boolean = false, active: Boolean = false, byAuto: Boolean = false, auto: Boolean = true, on: Int = 20, off: Int = 25, offCharge: Boolean = true) = SaverRule.decide(level, charging, active, byAuto, auto, on, off, offCharge)

    @Test fun turnsOnAtTwentyPercentWhenNotCharging() { assertEquals(true, d(20)); assertEquals(true, d(8)); assertNull(d(21)) }
    @Test fun doesNotTurnOnWhileChargingOrWhenAutoIsOff() { assertNull(d(10, charging = true)); assertNull(d(10, auto = false)) }
    @Test fun turnsItselfOffWhenChargingOrAboveTwentyFive() { assertEquals(false, d(15, charging = true, active = true, byAuto = true)); assertEquals(false, d(25, active = true, byAuto = true)) }
    @Test fun staysOnBetweenTwentyAndTwentyFive() { assertNull(d(22, active = true, byAuto = true)) }
    @Test fun neverSwitchesOffAsaverYouTurnedOnYourself() { assertNull(d(90, charging = true, active = true, byAuto = false)) }
    @Test fun turningAutoOffReleasesAnAutomaticSaver() { assertEquals(false, d(10, active = true, byAuto = true, auto = false)) }
    @Test fun ignoresAnUnknownBatteryReading() { assertNull(d(-1)) }

    @Test fun youChooseWhereItTurnsOn() { assertNull(d(35, on = 30)); assertEquals(true, d(30, on = 30)); assertNull(d(12, on = 10)); assertEquals(true, d(10, on = 10)) }
    @Test fun youChooseWhereItTurnsOff() { assertNull(d(55, active = true, byAuto = true, off = 60)); assertEquals(false, d(60, active = true, byAuto = true, off = 60)) }
    @Test fun anOffLevelAtOrBelowTheOnLevelIsMovedUp() { assertEquals(25, SaverRule.fixOff(20, 15)); assertEquals(25, SaverRule.fixOff(20, 20)); assertEquals(40, SaverRule.fixOff(30, 30)); assertEquals(100, SaverRule.fixOff(100, 50)); assertEquals(60, SaverRule.fixOff(20, 60)) }
    @Test fun turnOffWhenChargingCanBeSwitchedOff() { assertNull(d(40, charging = true, active = true, byAuto = true, off = 80, offCharge = false)); assertEquals(false, d(80, charging = true, active = true, byAuto = true, off = 80, offCharge = false)) }
    @Test fun cyclingWrapsAround() { assertEquals(10, SaverRule.cycle(SaverRule.ON_CHOICES, 5)); assertEquals(5, SaverRule.cycle(SaverRule.ON_CHOICES, 50)); assertEquals(30, SaverRule.cycle(SaverRule.ON_CHOICES, 25)) }

    @Test fun brightnessAndTimeoutAreOnlyLoweredWhenHigher() {
        assertEquals(89, SaverRule.brightnessTarget(200)); assertNull(SaverRule.brightnessTarget(89)); assertNull(SaverRule.brightnessTarget(40))
        assertEquals(15_000, SaverRule.timeoutTarget(60_000)); assertNull(SaverRule.timeoutTarget(15_000)); assertNull(SaverRule.timeoutTarget(10_000))
    }
    @Test fun systemValuesAreOnlyPutBackIfStillOurs() {
        assertEquals(true, SaverRule.shouldRestore(89, 89)); assertEquals(false, SaverRule.shouldRestore(120, 89)); assertEquals(false, SaverRule.shouldRestore(89, -1))
    }
}
