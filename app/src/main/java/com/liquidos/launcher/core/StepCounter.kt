package com.liquidos.launcher.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Steps for the Activity widget, from the phone's step-counter sensor (no permission needed on Android 9).
 * The sensor counts since boot, so "today" is the count minus the reading the launcher first saw today; the counter
 * only runs while a widget is on screen, so steps taken before that first reading aren't included.
 */
object StepCounter : SensorEventListener {
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var sm: SensorManager? = null
    private var registered = false
    var available = true; private set
    var today = 0; private set

    fun add(ctx: Context, l: () -> Unit) {
        listeners.add(l)
        if (!registered) {
            val m = ctx.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val s = m?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (m == null || s == null) { available = false; return }
            sm = m
            registered = m.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL)
        }
        today = Prefs.getInt("steps_today", 0)
    }

    fun remove(l: () -> Unit) {
        listeners.remove(l)
        if (listeners.isEmpty() && registered) { sm?.unregisterListener(this); registered = false }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        val total = e.values[0].toInt()
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()).toInt()
        var base = Prefs.getInt("steps_base", -1)
        if (Prefs.getInt("steps_day", 0) != day || base < 0 || total < base) {
            base = total; Prefs.putInt("steps_base", base); Prefs.putInt("steps_day", day)
        }
        today = total - base
        Prefs.putInt("steps_today", today)
        listeners.forEach { it() }
    }
}
