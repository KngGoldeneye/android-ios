package com.liquidos.launcher.games.pvp

import com.liquidos.launcher.games.pvp.PvpDevicePolicy.Tier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PvpDevicePolicyTest {
    private fun tier(mem: Long, cores: Int, lowRam: Boolean = false, lowMem: Boolean = false, save: Boolean = false) = PvpDevicePolicy.tier(mem, lowRam, lowMem, save, cores)

    @Test fun aOneGigabyteAndroidNinePhoneIsLow() { assertEquals(Tier.LOW, tier(1024, 4)); assertEquals(Tier.LOW, tier(1024, 8)) }
    @Test fun theMemoryBoundariesAreExact() {
        assertEquals(Tier.LOW, tier(1600, 8)); assertEquals(Tier.MID, tier(1601, 8)); assertEquals(Tier.MID, tier(4500, 8)); assertEquals(Tier.HIGH, tier(4501, 8))
    }
    @Test fun anyLowResourceSignalForcesLow() {
        assertEquals(Tier.LOW, tier(8000, 8, lowRam = true)); assertEquals(Tier.LOW, tier(8000, 8, lowMem = true)); assertEquals(Tier.LOW, tier(8000, 8, save = true))
        assertEquals(Tier.LOW, tier(8000, 2)); assertEquals(Tier.LOW, tier(8000, 1))
    }
    @Test fun fewCoresOrModerateMemoryGiveMid() { assertEquals(Tier.MID, tier(8000, 4)); assertEquals(Tier.MID, tier(3000, 8)) }
    @Test fun aBigPhoneIsHigh() = assertEquals(Tier.HIGH, tier(8000, 8))
    @Test fun unknownMemoryDoesNotCrashAndFallsBackOnCores() {          // characterisation: Android always reports memory, 0 means "unknown"
        assertEquals(Tier.MID, tier(0, 4)); assertEquals(Tier.LOW, tier(0, 2)); assertEquals(Tier.HIGH, tier(0, 8))
    }

    @Test fun limitsGrowWithTheTierAndLowDisablesTheExtras() {
        val l = PvpDevicePolicy.limits(Tier.LOW); val m = PvpDevicePolicy.limits(Tier.MID); val h = PvpDevicePolicy.limits(Tier.HIGH)
        assertTrue(l.maxParticipants < m.maxParticipants && m.maxParticipants < h.maxParticipants)
        assertEquals(3, l.maxParticipants); assertEquals(30, l.fpsCap); assertFalse(l.effects); assertFalse(l.allowLocalAnalytics); assertTrue(l.intervalMult > m.intervalMult)
        assertTrue(m.effects && h.effects && h.fpsCap == 60)
    }

    @Test fun deviceInfoJsonCarriesOnlyThreeFactsAndNoIdentifiersOrPaths() {
        val o = JSONObject(PvpDevicePolicy.infoJson(1024, true, false))
        assertEquals(setOf("totalMemMb", "lowRamDevice", "lowMemory"), o.keys().asSequence().toSet())
        assertEquals(1024L, o.getLong("totalMemMb")); assertTrue(o.getBoolean("lowRamDevice")); assertFalse(o.getBoolean("lowMemory"))
    }
    @Test fun deviceInfoJsonClampsAbsurdMemoryValues() {
        assertEquals(0L, JSONObject(PvpDevicePolicy.infoJson(-5, false, false)).getLong("totalMemMb"))
        assertEquals(1L shl 20, JSONObject(PvpDevicePolicy.infoJson(Long.MAX_VALUE, false, false)).getLong("totalMemMb"))
    }
}
