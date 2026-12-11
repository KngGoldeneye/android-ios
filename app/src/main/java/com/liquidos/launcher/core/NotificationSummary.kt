package com.liquidos.launcher.core

import java.util.Calendar

/**
 * Scheduled Notification Summary, like iOS: notifications from the chosen apps are held back and delivered together at the
 * set times (default 08:00 and 18:00). Time Sensitive and Critical ones are never held. While held they show on the Lock Screen
 * as one "Notification Summary" row with the next delivery time; tap it to peek.
 */
object NotificationSummary {
    var enabled: Boolean
        get() = Prefs.getBool("sum_on", false)
        set(v) = Prefs.putBool("sum_on", v)

    /** Minutes after midnight, sorted. */
    var times: List<Int>
        get() = (Prefs.getString("sum_times", "480,1080") ?: "480,1080").split(",").mapNotNull { it.toIntOrNull() }.sorted().ifEmpty { listOf(480, 1080) }
        set(v) = Prefs.putString("sum_times", v.sorted().joinToString(","))

    var apps: Set<String>
        get() = (Prefs.getString("sum_apps", "") ?: "").split(",").filter { it.isNotEmpty() }.toSet()
        set(v) = Prefs.putString("sum_apps", v.joinToString(","))

    private fun at(day: Int, min: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, day); set(Calendar.HOUR_OF_DAY, min / 60); set(Calendar.MINUTE, min % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** The most recent delivery time that is already past. Notifications older than this were delivered then. */
    fun lastDelivery(now: Long = System.currentTimeMillis()): Long =
        (times.map { at(0, it) } + times.map { at(-1, it) }).filter { it <= now }.maxOrNull() ?: 0L

    fun nextDelivery(now: Long = System.currentTimeMillis()): Long =
        (times.map { at(0, it) } + times.map { at(1, it) }).filter { it > now }.minOrNull() ?: now

    fun nextText(): String { val c = Calendar.getInstance().apply { timeInMillis = nextDelivery() }; return String.format("%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) }

    /** True if [item] is waiting for the next summary. */
    fun held(item: LauncherNotificationService.Item): Boolean =
        enabled && item.level == 0 && item.pkg in apps && item.time > lastDelivery()
}
