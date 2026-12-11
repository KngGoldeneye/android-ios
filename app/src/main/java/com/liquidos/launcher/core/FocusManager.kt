package com.liquidos.launcher.core

import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Focus modes: Do Not Disturb, Sleep, Personal and Work, each with its own allowed apps, colour and optional schedule.
 *
 * What a Focus really does on Android 9:
 *  • Inside the launcher it hides notifications from apps that aren't allowed (Lock Screen / Notification Center) and
 *    shows the Focus pill on the Lock Screen and its glyph in the status bar.
 *  • If "Do Not Disturb access" has been granted (Settings → Focus), it also switches Android's own interruption
 *    filter to Priority only while a Focus is on, and back to All afterwards. Without that grant Android keeps ringing.
 * Schedules are checked once a minute while the launcher process is alive and whenever the Home screen resumes.
 */
object FocusManager {
    class Schedule(var enabled: Boolean = false, var startMin: Int = 22 * 60, var endMin: Int = 7 * 60, var days: Int = ALL_DAYS)

    class Focus(val id: String, var name: String, val glyph: String, var color: Int, var allowed: MutableSet<String> = HashSet(),
                val schedule: Schedule = Schedule())

    const val ALL_DAYS = 0x7F           // bit 0 = Sunday … bit 6 = Saturday
    const val WEEKDAYS = 0b0111110
    const val WEEKENDS = 0b1000001

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    val list = ArrayList<Focus>()
    /** Id of the Focus that is on right now, or null. */
    var activeId: String? = null; private set
    /** Set when the user turned a Focus on/off by hand; a schedule only takes over again at its next boundary. */
    private var manual = false
    private var appliedFilter = false

    val active: Focus? get() = list.firstOrNull { it.id == activeId }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        load()
        activeId = Prefs.getString("focus_active", null)?.takeIf { id -> list.any { it.id == id } }
        manual = Prefs.getBool("focus_manual", false)
        evaluate()
        main.postDelayed(ticker, 60_000)
    }

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }
    private fun fire() = listeners.forEach { it() }

    private val ticker = object : Runnable { override fun run() { evaluate(); main.postDelayed(this, 60_000) } }

    // ------------------------------------------------------------------ state
    /** Turn a Focus on (or off with null) by hand. [forMinutes] > 0 switches it off again automatically. */
    fun set(id: String?, forMinutes: Int = 0) {
        activeId = id; manual = true
        Prefs.putString("focus_active", id); Prefs.putBool("focus_manual", true)
        main.removeCallbacks(expire)
        if (id != null && forMinutes > 0) main.postDelayed(expire, forMinutes * 60_000L)
        apply(); fire()
    }

    private val expire = Runnable { set(null) }

    /** Toggles the last-used Focus (Do Not Disturb by default): what tapping the Control Center tile does. */
    fun toggle() {
        if (activeId != null) set(null) else set(Prefs.getString("focus_last", "dnd") ?: "dnd")
    }

    private fun scheduledNow(): Focus? {
        val cal = Calendar.getInstance()
        val day = cal.get(Calendar.DAY_OF_WEEK) - 1
        val min = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return list.firstOrNull { f ->
            val s = f.schedule
            if (!s.enabled) return@firstOrNull false
            if (s.startMin <= s.endMin) ((s.days shr day) and 1) == 1 && min >= s.startMin && min < s.endMin
            else {
                // overnight: after start on a selected day, or before end on the day after one
                val prev = (day + 6) % 7
                (((s.days shr day) and 1) == 1 && min >= s.startMin) || (((s.days shr prev) and 1) == 1 && min < s.endMin)
            }
        }
    }

    /** Applies schedules. A manual choice stays until the schedule's state next changes. */
    fun evaluate() {
        val sched = scheduledNow()?.id
        if (manual) {
            if (sched != lastSched) { manual = false; Prefs.putBool("focus_manual", false) }
        }
        lastSched = sched
        if (!manual && activeId != sched) {
            activeId = sched; Prefs.putString("focus_active", sched)
            apply(); fire()
        }
    }
    private var lastSched: String? = null

    /** Critical alerts always show; Time Sensitive ones pass a Focus unless switched off in Settings → Focus; the rest follow the Focus's app list. */
    fun allows(item: LauncherNotificationService.Item): Boolean =
        item.level >= 2 || (item.level == 1 && Prefs.focusTimeSensitive) || allows(item.pkg)

    /** True if a notification from [pkg] may be shown right now. */
    fun allows(pkg: String): Boolean {
        val a = active ?: return true
        return pkg in a.allowed || pkg == app.packageName
    }

    // ------------------------------------------------------------------ Android's own Do Not Disturb
    fun hasPolicyAccess(): Boolean =
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted

    private fun apply() {
        activeId?.let { Prefs.putString("focus_last", it) }
        try {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (!nm.isNotificationPolicyAccessGranted) return
            if (activeId != null) { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); appliedFilter = true }
            else if (appliedFilter) { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL); appliedFilter = false }
        } catch (_: Exception) { }
    }

    // ------------------------------------------------------------------ persistence
    fun save() {
        val arr = JSONArray()
        for (f in list) arr.put(JSONObject().apply {
            put("id", f.id); put("name", f.name); put("glyph", f.glyph); put("color", f.color)
            put("allowed", JSONArray(f.allowed.toList()))
            put("s", JSONObject().apply {
                put("on", f.schedule.enabled); put("start", f.schedule.startMin); put("end", f.schedule.endMin); put("days", f.schedule.days)
            })
        })
        Prefs.putString("focus_json", arr.toString())
        evaluate(); fire()
    }

    private fun load() {
        list.clear()
        val raw = Prefs.getString("focus_json", null)
        if (raw != null) try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val s = o.optJSONObject("s")
                val allowed = HashSet<String>()
                o.optJSONArray("allowed")?.let { a -> for (j in 0 until a.length()) allowed.add(a.getString(j)) }
                list.add(Focus(o.getString("id"), o.getString("name"), o.optString("glyph", "moon"), o.optInt("color", 0xFF5E5CE6.toInt()), allowed,
                    Schedule(s?.optBoolean("on") ?: false, s?.optInt("start", 22 * 60) ?: 22 * 60, s?.optInt("end", 7 * 60) ?: 7 * 60, s?.optInt("days", ALL_DAYS) ?: ALL_DAYS)))
            }
        } catch (_: Exception) { list.clear() }
        if (list.isEmpty()) {
            list += Focus("dnd", "Do Not Disturb", "moon", 0xFF5E5CE6.toInt())
            list += Focus("sleep", "Sleep", "bed", 0xFF30B0C7.toInt(), schedule = Schedule(false, 22 * 60, 7 * 60, ALL_DAYS))
            list += Focus("personal", "Personal", "person", 0xFFBF5AF2.toInt())
            list += Focus("work", "Work", "work", 0xFF0A84FF.toInt(), schedule = Schedule(false, 9 * 60, 17 * 60, WEEKDAYS))
        }
    }

    fun format(min: Int): String {
        val h = min / 60; val m = min % 60
        return String.format("%02d:%02d", h, m)
    }
}
