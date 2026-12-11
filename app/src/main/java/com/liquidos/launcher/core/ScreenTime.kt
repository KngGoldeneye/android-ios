package com.liquidos.launcher.core

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar

/**
 * Screen Time from Android's usage stats. Needs the special "Usage access" permission (granted in Android settings,
 * not at runtime); without it every query returns empty and the UI offers a link to that screen.
 */
object ScreenTime {
    class Entry(val pkg: String, val ms: Long)

    fun hasAccess(ctx: Context): Boolean = try {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    private fun startOfDay(daysAgo: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -daysAgo)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Foreground time per app for the day [daysAgo] days back (0 = today so far), longest first. The launcher itself is left out. */
    fun day(ctx: Context, daysAgo: Int): List<Entry> {
        if (!hasAccess(ctx)) return emptyList()
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val from = startOfDay(daysAgo)
        val to = if (daysAgo == 0) System.currentTimeMillis() else startOfDay(daysAgo - 1)
        val stats = try { usm.queryAndAggregateUsageStats(from, to) } catch (_: Exception) { return emptyList() }
        return stats.values.filter { it.totalTimeInForeground > 30_000 && it.packageName != ctx.packageName }
            .map { Entry(it.packageName, it.totalTimeInForeground) }.sortedByDescending { it.ms }
    }

    fun total(list: List<Entry>): Long = list.sumOf { it.ms }

    /** "2h 05m", "37m" or "<1m". */
    fun format(ms: Long): String {
        val m = ms / 60_000
        return when { ms <= 0 -> "0m"; m < 1 -> "<1m"; m < 60 -> "${m}m"; else -> "${m / 60}h ${"%02d".format(m % 60)}m" }
    }

    fun label(ctx: Context, pkg: String): String = AppRepository.apps.values.firstOrNull { it.packageName == pkg }?.label
        ?: try { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
}
