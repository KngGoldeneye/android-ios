package com.liquidos.launcher.core

import java.security.MessageDigest

/**
 * A hashed numeric passcode with iOS-style throttling. Two live in the launcher: the Digital-Detox passcode
 * (4 digits, key "pin", hashed exactly as before so existing passcodes keep working) and the Lock Screen passcode
 * (4 or 6 digits, key "lock_pin").
 *
 * After five wrong tries the pad locks for a growing time, like iOS ("Try Again in 1 minute"). The failure count and the
 * wall-clock end of the lock are persisted, so restarting the launcher does not reset them.
 */
class PinStore(private val key: String, private val salt: String, private val defaultLength: Int) {

    val has: Boolean get() = Prefs.getString(key, null) != null
    val length: Int get() = Prefs.getInt(key + "_len", defaultLength).let { if (it == 6) 6 else 4 }

    fun set(pin: String?) {
        Prefs.putString(key, pin?.let(::hash))
        if (pin != null) Prefs.putInt(key + "_len", if (pin.length == 6) 6 else 4)
        resetFailures()
    }

    fun check(pin: String): Boolean = Prefs.getString(key, null) == hash(pin)

    // ---- throttling
    var failures: Int
        get() = Prefs.getInt(key + "_fails", 0)
        private set(v) = Prefs.putInt(key + "_fails", v)
    private var lockedUntilWall: Long
        get() = (Prefs.getString(key + "_until", null) ?: "0").toLongOrNull() ?: 0L
        set(v) = Prefs.putString(key + "_until", v.toString())

    /** Milliseconds until another try is allowed (0 = allowed now). */
    fun lockRemainingMs(): Long = (lockedUntilWall - System.currentTimeMillis()).coerceAtLeast(0L).coerceAtMost(MAX_LOCK_MS)

    /** Records a wrong entry and starts the lock-out that iOS would apply. Returns the new failure count. */
    fun registerFailure(): Int {
        val n = failures + 1
        failures = n
        val minutes = when (n) { 5 -> 1; 6 -> 5; 7 -> 15; 8, 9 -> 60; else -> if (n >= 10) 60 else 0 }
        if (minutes > 0) lockedUntilWall = System.currentTimeMillis() + minutes * 60_000L
        return n
    }

    fun resetFailures() { failures = 0; lockedUntilWall = 0L }

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest((salt + s).toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    companion object { private const val MAX_LOCK_MS = 60L * 60_000L

        /** "1 minute", "5 minutes", "an hour" for the lock-out notice. */
        fun describe(ms: Long): String {
            val min = ((ms + 59_999L) / 60_000L).coerceAtLeast(1L)
            return when {
                min >= 60 -> "1 hour"
                min == 1L -> "1 minute"
                else -> "$min minutes"
            }
        }
    }
}

/** The launcher's two passcodes. */
object Passcodes {
    /** Digital Detox / hidden apps (unchanged key and hash so existing passcodes still work). */
    val detox = PinStore("pin", "liquid$", 4)
    /** Lock Screen keypad unlock. */
    val lock = PinStore("lock_pin", "liquid\$lock$", 4)

}
