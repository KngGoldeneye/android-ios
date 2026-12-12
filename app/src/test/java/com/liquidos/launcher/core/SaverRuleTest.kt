package com.liquidos.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaverRuleTest {
    private fun d(level: Int, charging: Boolean = false, active: Boolean = false, byAuto: Boolean = false, auto: Boolean = true) = SaverRule.decide(level, charging, active, byAuto, auto)

    @Test fun turnsOnAtTwentyPercentWhenNotCharging() { assertEquals(true, d(20)); assertEquals(true, d(8)); assertNull(d(21)) }
    @Test fun doesNotTurnOnWhileChargingOrWhenAutoIsOff() { assertNull(d(10, charging = true)); assertNull(d(10, auto = false)) }
    @Test fun turnsItselfOffWhenChargingOrAboveTwentyFive() { assertEquals(false, d(15, charging = true, active = true, byAuto = true)); assertEquals(false, d(25, active = true, byAuto = true)) }
    @Test fun staysOnBetweenTwentyAndTwentyFive() { assertNull(d(22, active = true, byAuto = true)) }
    @Test fun neverSwitchesOffAsaverYouTurnedOnYourself() { assertNull(d(90, charging = true, active = true, byAuto = false)) }
    @Test fun turningAutoOffReleasesAnAutomaticSaver() { assertEquals(false, d(10, active = true, byAuto = true, auto = false)) }
    @Test fun ignoresAnUnknownBatteryReading() { assertNull(d(-1)) }
}
