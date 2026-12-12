package com.liquidos.launcher.core

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.exp

/**
 * "Siri Suggestions" from the phone's real app usage.
 *
 * Reads Android's usage history (Usage Access, granted once in Android settings) for the last 14 days and scores every
 * app by how recently *and at what time of day* it was opened: apps you usually open around now, on a weekday or at
 * the weekend like today, rank first, the way iOS predicts the next app. Only package names and open times are read,
 * all of it stays on the phone, and nothing is stored beyond the ranked list in memory.
 */
object UsageSuggestions {
    private const val WINDOW_DAYS = 14
    private const val MIN_REFRESH_MS = 5 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private lateinit var app: Context
    @Volatile private var ranked: List<String> = emptyList()
    @Volatile private var refreshedAt = 0L
    @Volatile private var running = false

    fun init(ctx: Context) { app = ctx.applicationContext }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    /** True when the user granted Usage Access to the launcher. */
    fun hasAccess(): Boolean {
        if (!::app.isInitialized) return false
        return try {
            val ops = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName) == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) { false }
    }

    /** Usage-ranked package names, best first. Empty until the first [refresh] finished or when access is missing. */
    fun rankedPackages(): List<String> = ranked

    val active: Boolean get() = Prefs.usageSuggestions && hasAccess()

    /** Recomputes the ranking on the shared background pool (at most every five minutes unless [force]). */
    fun refresh(force: Boolean = false) {
        if (!::app.isInitialized || running || !Prefs.usageSuggestions || !hasAccess()) return
        if (!force && System.currentTimeMillis() - refreshedAt < (if (UltraSaver.active) 6 * MIN_REFRESH_MS else MIN_REFRESH_MS)) return
        running = true
        Background.io.execute {
            val result = try { compute() } catch (_: Throwable) { emptyList() }
            ranked = result; refreshedAt = System.currentTimeMillis(); running = false
            main.post { listeners.forEach { it() } }
        }
    }

    private fun compute(): List<String> {
        val usm = app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - WINDOW_DAYS * 86_400_000L, now) ?: return emptyList()
        val nowCal = Calendar.getInstance().apply { timeInMillis = now }
        val nowHour = nowCal.get(Calendar.HOUR_OF_DAY) + nowCal.get(Calendar.MINUTE) / 60.0
        val nowWeekend = isWeekend(nowCal)
        val scores = HashMap<String, Double>()
        val lastSeen = HashMap<String, Long>()
        val e = UsageEvents.Event()
        val cal = Calendar.getInstance()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType != UsageEvents.Event.MOVE_TO_FOREGROUND) continue
            val pkg = e.packageName ?: continue
            val t = e.timeStamp
            // one open per 30 s per app: flipping between two screens of the same app is a single use
            if (t - (lastSeen[pkg] ?: 0L) < 30_000L) continue
            lastSeen[pkg] = t
            cal.timeInMillis = t
            val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
            var d = abs(hour - nowHour); if (d > 12) d = 24 - d
            val timeOfDay = exp(-(d * d) / (2 * 1.5 * 1.5))               // within ~1.5 h of now counts most
            val dayType = if (isWeekend(cal) == nowWeekend) 1.0 else 0.6   // weekday habits differ from weekend habits
            val ageDays = (now - t) / 86_400_000.0
            val recency = exp(-ageDays / 7.0)
            scores[pkg] = (scores[pkg] ?: 0.0) + recency * (0.3 + 0.7 * timeOfDay) * dayType
        }
        // an app opened in the last 10 minutes is a likely "go back to"; give it a small nudge so it isn't lost
        for ((pkg, t) in lastSeen) if (now - t < 10 * 60_000L) scores[pkg] = (scores[pkg] ?: 0.0) * 1.15
        scores.remove(app.packageName)
        scores.remove("com.android.systemui")
        return scores.entries.sortedByDescending { it.value }.map { it.key }
    }

    private fun isWeekend(c: Calendar): Boolean {
        val d = c.get(Calendar.DAY_OF_WEEK)
        return d == Calendar.SATURDAY || d == Calendar.SUNDAY
    }
}
