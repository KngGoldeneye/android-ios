package com.liquidos.launcher.games.pvp

import org.json.JSONObject

/** Device tiers for PvP matches. Mirrors the tiers in the game's store.js; the page may only lower what Android reports, never raise it. */
object PvpDevicePolicy {
    enum class Tier { LOW, MID, HIGH }
    data class Limits(val maxParticipants: Int, val intervalMult: Int, val fpsCap: Int, val effects: Boolean, val allowLocalAnalytics: Boolean)

    fun tier(totalMemMb: Long, lowRamDevice: Boolean, lowMemory: Boolean, powerSave: Boolean, cores: Int): Tier = when {
        (totalMemMb in 1..1600) || lowRamDevice || lowMemory || powerSave || (cores in 1..2) -> Tier.LOW
        totalMemMb in 1..4500 || cores in 1..4 -> Tier.MID
        else -> Tier.HIGH
    }
    fun limits(t: Tier) = when (t) {
        Tier.LOW -> Limits(3, 2, 30, false, false)
        Tier.MID -> Limits(5, 1, 60, true, true)
        Tier.HIGH -> Limits(8, 1, 60, true, true)
    }
    /** The bounded JSON the page reads through LiquidHost.deviceInfo(): three plain facts, no paths, no identifiers. */
    fun infoJson(totalMemMb: Long, lowRamDevice: Boolean, lowMemory: Boolean): String =
        JSONObject().put("totalMemMb", totalMemMb.coerceIn(0L, 1L shl 20)).put("lowRamDevice", lowRamDevice).put("lowMemory", lowMemory).toString()
}
