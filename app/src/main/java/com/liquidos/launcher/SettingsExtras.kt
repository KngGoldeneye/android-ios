package com.liquidos.launcher

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.IosSlider
import com.liquidos.launcher.ui.dpi

/** Settings pages added after the first release, kept out of IosSettingsActivity so that file stays readable. */

/** A titled slider row (value 0..1 mapped onto [lo]..[hi]). */
internal fun LinearLayout.settingsSlider(title: String, get: () -> Float, set: (Float) -> Unit, lo: Float, hi: Float) {
    val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(10f), dpi(16f), dpi(10f)) }
    box.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(0xFF000000.toInt()) })
    box.addView(IosSlider(context).apply { value = ((get() - lo) / (hi - lo)).coerceIn(0f, 1f); onChange = { v -> set(lo + v * (hi - lo)) } })
    addView(box)
}

internal fun IosSettingsActivity.buildAccessibility(): View = scrollPage {
    section("Display", "Reduce Transparency swaps the blurred glass for solid materials. Increase Contrast adds definite edges and a stronger tint to every panel.") {
        switchRow("Reduce Transparency", Glyphs.G.DROP, 0xFF007AFF.toInt(), Prefs.reduceTransparency) { Prefs.reduceTransparency = it; com.liquidos.launcher.core.GlassEngine.notifyChanged() }
        switchRow("Increase Contrast", Glyphs.G.HALF, 0xFF007AFF.toInt(), Prefs.increaseContrast) { Prefs.increaseContrast = it; com.liquidos.launcher.core.GlassEngine.notifyChanged() }
    }
    section("Motion", "Reduce Motion removes bounce from every spring, turns off wallpaper parallax and shortens transitions.") {
        switchRow("Reduce Motion", Glyphs.G.HAND, 0xFF007AFF.toInt(), Prefs.reduceMotion) { Prefs.reduceMotion = it }
    }
    section("Battery", "Ultra Saver turns on Reduce Transparency and Reduce Motion together to cut shader work and animations. Tap Turn on at and Turn off at to choose the charge levels (20% and 25% to start with). Your own choices are put back when it turns off.") {
        switchRow("Ultra Saver", Glyphs.G.BATTERY, 0xFF30D158.toInt(), com.liquidos.launcher.core.UltraSaver.active) { com.liquidos.launcher.core.UltraSaver.set(it) }
        switchRow("Turn on automatically", Glyphs.G.BATTERY, 0xFF30D158.toInt(), Prefs.saverAuto) { Prefs.saverAuto = it; com.liquidos.launcher.core.UltraSaver.recheck() }
        row("Turn on at", value = "${Prefs.saverOnAt}%", chevron = false, onClick = { com.liquidos.launcher.core.UltraSaver.cycleOnAt(); rebuildTop { buildAccessibility() } })
        row("Turn off at", value = "${Prefs.saverOffAt}%", chevron = false, onClick = { com.liquidos.launcher.core.UltraSaver.cycleOffAt(); rebuildTop { buildAccessibility() } })
        switchRow("Turn off when charging", Glyphs.G.BATTERY, 0xFF30D158.toInt(), Prefs.saverOffOnCharge) { Prefs.saverOffOnCharge = it; com.liquidos.launcher.core.UltraSaver.recheck() }
    }
    section("Ultra Saver also", if (Settings.System.canWrite(this@buildAccessibility)) "Brightness is only lowered if it is above 35%, and the screen timeout only if it is longer than 15 seconds. Both go back to what they were when Ultra Saver turns off, unless you changed them meanwhile." else "These need Modify System Settings (Settings → Display → Modify System Settings). Until then Ultra Saver only reduces transparency and motion.") {
        switchRow("Lower brightness to 35%", Glyphs.G.SUN, 0xFFFF9500.toInt(), Prefs.saverDimScreen) { Prefs.saverDimScreen = it }
        switchRow("Screen timeout 15 seconds", Glyphs.G.SUN, 0xFFFF9500.toInt(), Prefs.saverShortTimeout) { Prefs.saverShortTimeout = it }
    }
    section {
        row("More Accessibility Settings", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
    }
}

/** Parallax / dim / blur options on the Wallpaper page. */
internal fun IosSettingsActivity.wallpaperBehaviour(col: LinearLayout) {
    col.section("Behaviour", "Parallax moves the wallpaper slightly as you tilt the phone. Dimming and blur apply to the Home Screen and Lock Screen.") {
        switchRow("Parallax", null, 0, Prefs.parallax) { Prefs.parallax = it }
        switchRow("Blur Home Screen", null, 0, Prefs.homeBlur) { Prefs.homeBlur = it }
        settingsSlider("Dim Home Screen", { Prefs.homeDim }, { Prefs.homeDim = it }, 0f, 0.6f)
        settingsSlider("Dim Lock Screen", { Prefs.lockDim }, { Prefs.lockDim = it }, 0f, 0.6f)
        switchRow("Dim sooner on battery", null, 0, Prefs.lockDimSooner) { Prefs.lockDimSooner = it }
    }
}

// ---------------------------------------------------------------------------------------------- Focus

internal fun IosSettingsActivity.buildFocusList(): View = scrollPage {
    section(footer = "A Focus hides notifications from apps you haven't allowed, shows a pill on the Lock Screen and, with Do Not Disturb access, also silences Android itself. Schedules turn a Focus on and off by themselves.") {
        for (f in com.liquidos.launcher.core.FocusManager.list) {
            val status = when {
                com.liquidos.launcher.core.FocusManager.activeId == f.id -> "On"
                f.schedule.enabled -> com.liquidos.launcher.core.FocusManager.format(f.schedule.startMin) + "–" + com.liquidos.launcher.core.FocusManager.format(f.schedule.endMin)
                else -> "Off"
            }
            row(f.name, com.liquidos.launcher.ui.focusGlyph(f.glyph), f.color, value = status, onClick = { push(f.name, buildFocusDetail(f)) })
        }
    }
    section(footer = "Time Sensitive notifications (reminders, events and high-priority alerts) can still appear while a Focus is on. Critical alerts such as alarms and calls always do.") {
        switchRow("Time Sensitive Notifications", Glyphs.G.BELL, 0xFFFF9F0A.toInt(), Prefs.focusTimeSensitive) { Prefs.focusTimeSensitive = it }
    }
    section(footer = "Hold notifications from chosen apps and get them together at set times.") {
        row("Notification Summary", Glyphs.G.CALENDAR, 0xFF5E5CE6.toInt(), value = if (com.liquidos.launcher.core.NotificationSummary.enabled) "On" else "Off",
            onClick = { push("Notification Summary", buildNotificationSummary()) })
    }
    section(footer = "Allows the launcher to switch Android's Do Not Disturb together with a Focus. Without it, Focus only filters inside the launcher.") {
        row("Do Not Disturb Access", Glyphs.G.BELL, 0xFFFF3B30.toInt(),
            value = if (com.liquidos.launcher.core.FocusManager.hasPolicyAccess()) "On" else "Off",
            onClick = { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })
    }
}

internal fun IosSettingsActivity.buildFocusDetail(f: com.liquidos.launcher.core.FocusManager.Focus): View = scrollPage {
    val fm = com.liquidos.launcher.core.FocusManager
    section {
        switchRow("On", com.liquidos.launcher.ui.focusGlyph(f.glyph), f.color, fm.activeId == f.id) { on -> fm.set(if (on) f.id else null) }
    }
    section("Allowed Notifications", "Apps you allow can still show notifications on the Lock Screen while this Focus is on.") {
        row("Apps", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), value = if (f.allowed.isEmpty()) "None" else f.allowed.size.toString(),
            onClick = { push("Allowed Apps", buildFocusApps(f)) })
    }
    section("Schedule", "The Focus turns on at the start time and off at the end time on the chosen days. Checked once a minute while the launcher is running.") {
        switchRow("Schedule", Glyphs.G.ALARM, 0xFFFF9F0A.toInt(), f.schedule.enabled) { f.schedule.enabled = it; fm.save() }
        val startV = row("Starts", value = fm.format(f.schedule.startMin), chevron = false, onClick = null)
        val endV = row("Ends", value = fm.format(f.schedule.endMin), chevron = false, onClick = null)
        fun pick(isStart: Boolean, v: TextView) {
            val cur = if (isStart) f.schedule.startMin else f.schedule.endMin
            android.app.TimePickerDialog(this@buildFocusDetail, { _, h, m ->
                if (isStart) f.schedule.startMin = h * 60 + m else f.schedule.endMin = h * 60 + m
                v.text = fm.format(h * 60 + m); fm.save()
            }, cur / 60, cur % 60, true).show()
        }
        (startV.parent as View).setOnClickListener { pick(true, startV) }
        (endV.parent as View).setOnClickListener { pick(false, endV) }
        val daysV = row("Repeat", value = daysName(f.schedule.days), chevron = false, onClick = null)
        (daysV.parent as View).setOnClickListener {
            f.schedule.days = when (f.schedule.days) { fm.ALL_DAYS -> fm.WEEKDAYS; fm.WEEKDAYS -> fm.WEEKENDS; else -> fm.ALL_DAYS }
            daysV.text = daysName(f.schedule.days); fm.save()
        }
    }
    section("Colour") {
        addView(swatchRow(intArrayOf(0xFF5E5CE6.toInt(), 0xFF30B0C7.toInt(), 0xFFBF5AF2.toInt(), 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt()),
            { f.color }) { f.color = it; fm.save() })
    }
}

private fun daysName(d: Int) = when (d) {
    com.liquidos.launcher.core.FocusManager.WEEKDAYS -> "Weekdays"
    com.liquidos.launcher.core.FocusManager.WEEKENDS -> "Weekends"
    else -> "Every Day"
}

internal fun IosSettingsActivity.buildFocusApps(f: com.liquidos.launcher.core.FocusManager.Focus): View = scrollPage {
    section {
        for (app in com.liquidos.launcher.core.AppRepository.visibleApps()) {
            val sw = com.liquidos.launcher.ui.IosSwitch(context).apply {
                setCheckedImmediate(app.packageName in f.allowed)
                onChange = { on -> if (on) f.allowed.add(app.packageName) else f.allowed.remove(app.packageName); com.liquidos.launcher.core.FocusManager.save() }
            }
            row(app.label, bitmap = app.icon, chevron = false, accessory = sw)
        }
    }
}

// ---------------------------------------------------------------------------------------------- StandBy

internal fun IosSettingsActivity.buildStandBy(): View = scrollPage {
    section(footer = "While charging, turn the phone on its side to show a big clock. In a dark room, Night Mode turns it red so it doesn't light up the room. Needs the launcher to be running.") {
        switchRow("StandBy", Glyphs.G.ISLAND, 0xFF1C1C1E.toInt(), Prefs.standBy) { Prefs.standBy = it }
        switchRow("Night Mode", Glyphs.G.MOON, 0xFFFF3B30.toInt(), Prefs.standByNight) { Prefs.standByNight = it }
    }
    val all = ArrayList<View>()
    section("Style") {
        listOf("Digital", "Analog", "Large Numerals").forEachIndexed { i, n ->
            row(n, accessory = checkAccessory { Prefs.standByStyle == i }.also { all.add(it) }, chevron = false, onClick = { Prefs.standByStyle = i; all.forEach { v -> v.invalidate() } })
        }
    }
}

// ---------------------------------------------------------------------------------------------- Medical ID

internal fun LinearLayout.textFieldRow(label: String, value: String, multiline: Boolean = false, onChange: (String) -> Unit) {
    val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), dpi(8f)) }
    box.addView(TextView(context).apply { text = label; textSize = 12f; setTextColor(0xFF8A8A8E.toInt()) })
    box.addView(android.widget.EditText(context).apply {
        setText(value); textSize = 17f; setTextColor(0xFF000000.toInt()); background = null; setPadding(0, dpi(2f), 0, dpi(2f))
        if (multiline) { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE; maxLines = 4 } else isSingleLine = true
        addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { onChange(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    })
    addView(box)
}

// ---------------------------------------------------------------------------------------------- Screen Time

/** Seven bars, today highlighted, with weekday letters under each. */
internal class WeekChartView(context: android.content.Context, private val minutes: List<Long>, private val labels: List<String>) : View(context) {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(View.MeasureSpec.getSize(w), dpi(150f))
    override fun onDraw(c: android.graphics.Canvas) {
        val max = (minutes.maxOrNull() ?: 0L).coerceAtLeast(60L * 60_000L).toFloat()
        val n = minutes.size; val w = width.toFloat(); val top = dpi(8f).toFloat(); val bottom = height - dpi(22f).toFloat()
        val slot = w / n; val bw = slot * 0.46f
        p.textAlign = android.graphics.Paint.Align.CENTER; p.textSize = dpi(11f).toFloat()
        for (i in 0 until n) {
            val cx = slot * (i + 0.5f); val bh = (bottom - top) * (minutes[i] / max)
            p.color = if (i == n - 1) 0xFF007AFF.toInt() else 0xFFA9CBF7.toInt()
            c.drawRoundRect(cx - bw / 2, bottom - bh.coerceAtLeast(dpi(3f).toFloat()), cx + bw / 2, bottom, bw / 3, bw / 3, p)
            p.color = 0xFF8A8A8E.toInt(); c.drawText(labels[i], cx, height - dpi(5f).toFloat(), p)
        }
    }
}

internal fun IosSettingsActivity.buildScreenTime(): View {
    val ctx = this
    return scrollPage {
        if (!com.liquidos.launcher.core.ScreenTime.hasAccess(ctx)) {
            section(footer = "Screen Time reads how long each app was in the foreground. Android keeps that behind \"Usage access\": turn it on for Liquid Home, then come back.") {
                row("Allow Usage Access", Glyphs.G.HAND, 0xFF5E5CE6.toInt(), titleColor = 0xFF007AFF.toInt(), chevron = false,
                    onClick = { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
            }
            return@scrollPage
        }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(ctx).apply { text = "Loading…"; textSize = 15f; setTextColor(0xFF8A8A8E.toInt()); setPadding(dpi(18f), dpi(24f), 0, 0) })
        addView(body)
        io.execute {
            val days = (6 downTo 0).map { com.liquidos.launcher.core.ScreenTime.day(ctx, it) }
            main.post {
                body.removeAllViews()
                val today = days.last()
                val cal = java.util.Calendar.getInstance()
                val labels = (6 downTo 0).map { d -> java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -d) }.getDisplayName(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.SHORT, java.util.Locale.getDefault())!!.take(1) }
                cal.time = java.util.Date()
                val totals = days.map { com.liquidos.launcher.core.ScreenTime.total(it) }
                val avg = totals.dropLast(1).filter { it > 0 }.let { if (it.isEmpty()) 0L else it.sum() / it.size }
                body.section("Today") {
                    val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(8f)) }
                    card.addView(TextView(ctx).apply { text = com.liquidos.launcher.core.ScreenTime.format(totals.last()); textSize = 34f; typeface = com.liquidos.launcher.ui.Fonts.bold; setTextColor(0xFF000000.toInt()) })
                    card.addView(TextView(ctx).apply { text = "Daily average " + com.liquidos.launcher.core.ScreenTime.format(avg); textSize = 13f; setTextColor(0xFF8A8A8E.toInt()) })
                    card.addView(WeekChartView(ctx, totals, labels), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })
                    addView(card)
                }
                body.section("Most Used") {
                    if (today.isEmpty()) row("No usage recorded yet today", chevron = false)
                    for (e in today.take(10)) {
                        val app = com.liquidos.launcher.core.AppRepository.apps.values.firstOrNull { it.packageName == e.pkg }
                        row(com.liquidos.launcher.core.ScreenTime.label(ctx, e.pkg), bitmap = app?.icon, value = com.liquidos.launcher.core.ScreenTime.format(e.ms), chevron = false)
                    }
                }
            }
        }
    }
}


// ---------------------------------------------------------------------------------------------- Notification Summary

internal fun IosSettingsActivity.buildNotificationSummary(): View = scrollPage {
    val ns = com.liquidos.launcher.core.NotificationSummary
    section(footer = "Notifications from the apps below wait for the next delivery time and then show together on the Lock Screen. Time Sensitive and Critical notifications are never held.") {
        switchRow("Scheduled Summary", Glyphs.G.CALENDAR, 0xFF5E5CE6.toInt(), ns.enabled) { ns.enabled = it }
    }
    section("Delivery Times") {
        for (i in 0 until 2) {
            val v = row(if (i == 0) "First Summary" else "Second Summary", value = com.liquidos.launcher.core.FocusManager.format(ns.times.getOrElse(i) { if (i == 0) 480 else 1080 }), chevron = false, onClick = null)
            (v.parent as View).setOnClickListener {
                val cur = ns.times.getOrElse(i) { if (i == 0) 480 else 1080 }
                android.app.TimePickerDialog(this@buildNotificationSummary, { _, h, m ->
                    val t = ns.times.toMutableList(); while (t.size < 2) t.add(if (t.size == 0) 480 else 1080); t[i] = h * 60 + m
                    ns.times = t; v.text = com.liquidos.launcher.core.FocusManager.format(h * 60 + m)
                }, cur / 60, cur % 60, true).show()
            }
        }
    }
    section("Apps in Summary") {
        for (app in com.liquidos.launcher.core.AppRepository.visibleApps()) {
            val sw = com.liquidos.launcher.ui.IosSwitch(context).apply {
                setCheckedImmediate(app.packageName in ns.apps)
                onChange = { on -> ns.apps = if (on) ns.apps + app.packageName else ns.apps - app.packageName }
            }
            row(app.label, bitmap = app.icon, chevron = false, accessory = sw)
        }
    }
}
