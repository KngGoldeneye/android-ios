package com.liquidos.launcher.core

import android.content.Context
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Things the Dynamic Island can show besides the idle pill: the launcher's own countdown timer (music comes
 * from [LauncherNotificationService]). The timer runs on wall-clock time, so it stays correct while the launcher
 * is in the background; it rings (alarm sound + vibration) for up to 30 s when it finishes, until [stopTimer].
 */
object LiveActivities {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var app: Context? = null
    private var ringtone: Ringtone? = null

    /** Wall-clock end of the running timer, or 0 when none is set. */
    var timerEnd = 0L; private set
    var timerTotal = 0L; private set
    var timerRinging = false; private set
    val timerRunning: Boolean get() = timerEnd > 0L && !timerRinging
    val timerActive: Boolean get() = timerEnd > 0L

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }
    private fun fire() = listeners.forEach { it() }

    fun timerRemaining(): Long = if (timerEnd == 0L || timerRinging) 0L else (timerEnd - System.currentTimeMillis()).coerceAtLeast(0L)

    fun startTimer(ctx: Context, ms: Long) {
        if (ms <= 0L) return
        app = ctx.applicationContext
        stopAlarm()
        timerTotal = ms; timerEnd = System.currentTimeMillis() + ms; timerRinging = false
        main.removeCallbacks(finish)
        main.postDelayed(finish, ms)
        fire()
    }

    fun stopTimer() {
        main.removeCallbacks(finish); main.removeCallbacks(silence)
        stopAlarm()
        timerEnd = 0L; timerTotal = 0L; timerRinging = false
        fire()
    }

    private val finish = Runnable {
        timerRinging = true
        ring()
        main.postDelayed(silence, 30_000)
        fire()
    }
    private val silence = Runnable { stopTimer() }

    private fun ring() {
        val ctx = app ?: return
        try {
            ringtone = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))?.also { it.isLooping = true; it.play() }
        } catch (_: Throwable) { }
        try {
            (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 400), 0))
        } catch (_: Throwable) { }
    }

    private fun stopAlarm() {
        try { ringtone?.stop() } catch (_: Throwable) { }
        ringtone = null
        try { (app?.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel() } catch (_: Throwable) { }
    }

    fun format(ms: Long): String {
        val s = (ms + 999) / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec)
    }
}
