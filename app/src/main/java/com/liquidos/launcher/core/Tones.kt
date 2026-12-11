package com.liquidos.launcher.core

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ringtones and alert tones.
 *
 * Two sources, the way iOS lists "Alert Tones" and "Classic":
 *  • **Launcher tones** — short melodies synthesised here (no audio files shipped, nothing taken from anyone else). They play
 *    for what the launcher itself rings: the Timer, and are what the picker previews.
 *  • **Android tones** — the system ringtone, notification and alarm sounds. Choosing one sets Android's default for that
 *    kind (needs "Modify System Settings", which the launcher already asks for).
 *
 * A tone is referred to by a string: `""` = the system default, `builtin:<id>` = a launcher tone, anything else = a content URI.
 */
object Tones {
    private const val RATE = 22050

    class Builtin(val id: String, val name: String, val loops: Boolean, internal val build: () -> ShortArray)

    // ---------------------------------------------------------------------------------------------- synthesis
    private class N(val at: Double, val midi: Double, val dur: Double, val amp: Double = 1.0, val decay: Double = 4.0)

    private fun hz(midi: Double) = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

    private fun render(notes: List<N>, seconds: Double): ShortArray {
        val total = (RATE * seconds).toInt()
        val buf = DoubleArray(total)
        for (nt in notes) {
            val f = hz(nt.midi)
            val start = (nt.at * RATE).toInt()
            val len = (nt.dur * RATE).toInt()
            for (i in 0 until len) {
                val idx = start + i; if (idx >= total) break
                val t = i / RATE.toDouble()
                val env = min(1.0, t / 0.004) * exp(-t * nt.decay)
                val v = sin(2 * PI * f * t) + 0.35 * sin(2 * PI * f * 2.01 * t) * exp(-t * nt.decay * 0.6) +
                    0.12 * sin(2 * PI * f * 3.98 * t) * exp(-t * nt.decay * 1.4)
                buf[idx] += v * env * nt.amp
            }
        }
        val peak = buf.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-6)
        return ShortArray(total) { (buf[it] / peak * 0.8 * Short.MAX_VALUE).toInt().toShort() }
    }

    private fun seq(first: Double, step: Double, dur: Double, decay: Double, vararg midi: Double) =
        midi.mapIndexed { i, m -> N(first + i * step, m, dur, 1.0, decay) }

    private fun repeatPattern(pattern: List<N>, period: Double, times: Int) =
        (0 until times).flatMap { k -> pattern.map { N(it.at + k * period, it.midi, it.dur, it.amp, it.decay) } }

    val builtins: List<Builtin> = listOf(
        // short alert tones
        Builtin("droplet", "Droplet", false) { render(seq(0.0, 0.14, 0.9, 6.0, 88.0, 95.0), 1.1) },
        Builtin("lantern", "Lantern", false) { render(seq(0.0, 0.16, 1.0, 5.0, 79.0, 84.0, 88.0), 1.3) },
        Builtin("cascade", "Cascade", false) { render(seq(0.0, 0.11, 0.8, 7.0, 88.0, 84.0, 81.0, 76.0), 1.2) },
        Builtin("tidal", "Tidal", false) { render(seq(0.0, 0.2, 1.4, 3.0, 72.0, 76.0, 79.0, 84.0), 2.0) },
        Builtin("spark", "Spark", false) { render(seq(0.0, 0.07, 0.5, 10.0, 96.0, 96.0, 103.0), 0.8) },
        Builtin("willow", "Willow", false) { render(seq(0.0, 0.18, 1.6, 2.6, 74.0, 79.0, 83.0, 86.0), 2.2) },
        Builtin("ember", "Ember", false) { render(seq(0.0, 0.22, 1.0, 4.5, 67.0, 71.0, 74.0), 1.6) },
        Builtin("pebble", "Pebble", false) { render(seq(0.0, 0.12, 0.9, 7.5, 60.0, 67.0), 1.0) },
        // longer tones that loop for the timer
        Builtin("daybreak", "Daybreak", true) {
            render(repeatPattern(seq(0.0, 0.18, 1.0, 5.0, 72.0, 76.0, 79.0, 84.0, 79.0, 76.0), 1.5, 2), 3.0)
        },
        Builtin("beacon", "Beacon", true) {
            render(repeatPattern(listOf(N(0.0, 81.0, 0.25, 1.0, 9.0), N(0.3, 81.0, 0.25, 1.0, 9.0), N(0.6, 81.0, 0.25, 1.0, 9.0)), 1.4, 2), 2.8)
        },
        Builtin("radar", "Radar", true) { render(listOf(N(0.0, 86.0, 1.6, 1.0, 3.2), N(0.0, 74.0, 1.6, 0.4, 3.2)), 1.8) },
        Builtin("chimes", "Wind Chimes", true) {
            render(listOf(88.0, 83.0, 91.0, 79.0, 86.0, 95.0, 81.0).mapIndexed { i, m -> N(i * 0.23, m, 1.4, 1.0, 3.4) }, 2.6)
        },
        Builtin("pulse", "Slow Pulse", true) {
            render(repeatPattern(listOf(N(0.0, 64.0, 0.9, 1.0, 3.5), N(0.0, 71.0, 0.9, 0.6, 3.5)), 1.2, 2), 2.4)
        }
    )

    fun builtin(id: String): Builtin? = builtins.firstOrNull { it.id == id }
    fun refOf(b: Builtin) = "builtin:" + b.id

    /** Emergency countdown: a rising two-tone siren, one cycle per second. */
    private fun sirenPcm(): ShortArray {
        // frequency sweeps 780 → 1340 Hz → 780 Hz in one second; the phase is integrated so the loop point is seamless
        return ShortArray(RATE) { i ->
            val t = i / RATE.toDouble()
            val cycles = if (t < 0.5) 780.0 * t + 560.0 * t * t
            else { val u = t - 0.5; 530.0 + 1340.0 * u - 560.0 * u * u }
            val ph = 2 * PI * cycles
            ((sin(ph) * 0.7 + sin(ph * 2) * 0.12) * Short.MAX_VALUE * 0.85).toInt().toShort()
        }
    }

    private fun wavFile(ctx: Context, name: String, pcm: () -> ShortArray): File {
        val f = File(File(ctx.cacheDir, "tones").apply { mkdirs() }, "$name.wav")
        if (f.exists() && f.length() > 44) return f
        val data = pcm()
        val out = ByteArrayOutputStream(44 + data.size * 2)
        fun le(v: Int, bytes: Int) { for (b in 0 until bytes) out.write((v shr (8 * b)) and 0xFF) }
        out.write("RIFF".toByteArray()); le(36 + data.size * 2, 4)
        out.write("WAVEfmt ".toByteArray()); le(16, 4); le(1, 2); le(1, 2); le(RATE, 4); le(RATE * 2, 4); le(2, 2); le(16, 2)
        out.write("data".toByteArray()); le(data.size * 2, 4)
        for (s in data) le(s.toInt() and 0xFFFF, 2)
        f.writeBytes(out.toByteArray())
        return f
    }

    // ---------------------------------------------------------------------------------------------- system tones
    class SystemTone(val title: String, val uri: Uri)

    /** [type] is a RingtoneManager.TYPE_* constant. Reads the media database, so call off the main thread. */
    fun systemTones(ctx: Context, type: Int): List<SystemTone> {
        val out = ArrayList<SystemTone>()
        try {
            val rm = RingtoneManager(ctx).apply { setType(type) }
            rm.cursor?.use { c ->
                while (c.moveToNext()) {
                    out.add(SystemTone(c.getString(RingtoneManager.TITLE_COLUMN_INDEX) ?: "Tone",
                        rm.getRingtoneUri(c.position)))
                }
            }
        } catch (_: Throwable) { }
        return out
    }

    fun currentSystem(ctx: Context, type: Int): Uri? = try { RingtoneManager.getActualDefaultRingtoneUri(ctx, type) } catch (_: Throwable) { null }

    /** Sets Android's default tone of this kind. False when "Modify System Settings" isn't granted. */
    fun setSystem(ctx: Context, type: Int, uri: Uri): Boolean {
        if (!Settings.System.canWrite(ctx)) return false
        return try { RingtoneManager.setActualDefaultRingtoneUri(ctx, type, uri); true } catch (_: Throwable) { false }
    }

    fun systemTitle(ctx: Context, type: Int): String {
        val u = currentSystem(ctx, type) ?: return "None"
        return try { RingtoneManager.getRingtone(ctx, u)?.getTitle(ctx) ?: "Default" } catch (_: Throwable) { "Default" }
    }

    // ---------------------------------------------------------------------------------------------- the launcher's own choices
    /** What the Timer rings with when it finishes. */
    var timerRef: String
        get() = Prefs.getString("tone_timer", "builtin:daybreak") ?: "builtin:daybreak"
        set(v) = Prefs.putString("tone_timer", v)

    fun nameOf(ctx: Context, ref: String): String = when {
        ref.startsWith("builtin:") -> builtin(ref.removePrefix("builtin:"))?.name ?: "Default"
        ref.isEmpty() -> "Default"
        else -> try { RingtoneManager.getRingtone(ctx, Uri.parse(ref))?.getTitle(ctx) ?: "Default" } catch (_: Throwable) { "Default" }
    }

    // ---------------------------------------------------------------------------------------------- playback
    /** Something playing that can be stopped. */
    class Playing(private val stopper: () -> Unit) { fun stop() { try { stopper() } catch (_: Throwable) { } } }

    private var previewing: Playing? = null

    /** Plays [ref] once (and only once, even for the looping tones) for the picker. */
    fun preview(ctx: Context, ref: String) {
        stopPreview()
        previewing = play(ctx.applicationContext, ref, loop = false, usage = AudioAttributes.USAGE_MEDIA)
    }

    fun stopPreview() { previewing?.stop(); previewing = null }

    /** Loops [ref] as an alarm until stopped (Timer finished). */
    fun ringAlarm(ctx: Context, ref: String = timerRef): Playing? =
        play(ctx.applicationContext, ref, loop = true, usage = AudioAttributes.USAGE_ALARM)

    /** Loud rising siren for the Emergency SOS countdown. */
    fun siren(ctx: Context): Playing? {
        val f = wavFile(ctx, "siren", ::sirenPcm)
        return playFile(f.path, loop = true, usage = AudioAttributes.USAGE_ALARM)
    }

    private fun play(ctx: Context, ref: String, loop: Boolean, usage: Int): Playing? {
        return try {
            when {
                ref.startsWith("builtin:") -> {
                    val b = builtin(ref.removePrefix("builtin:")) ?: return play(ctx, "", loop, usage)
                    playFile(wavFile(ctx, b.id, b.build).path, loop && b.loops, usage)
                }
                else -> {
                    val uri = if (ref.isEmpty()) RingtoneManager.getDefaultUri(
                        if (usage == AudioAttributes.USAGE_ALARM) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION)
                    else Uri.parse(ref)
                    val r: Ringtone = RingtoneManager.getRingtone(ctx, uri) ?: return null
                    r.audioAttributes = AudioAttributes.Builder().setUsage(usage).build()
                    r.isLooping = loop
                    r.play()
                    Playing { r.stop() }
                }
            }
        } catch (_: Throwable) { null }
    }

    private fun playFile(path: String, loop: Boolean, usage: Int): Playing? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            mp.setDataSource(path)
            mp.isLooping = loop
            mp.setOnCompletionListener { if (!loop) { try { it.release() } catch (_: Throwable) { } } }
            mp.prepare(); mp.start()
            Playing { try { if (mp.isPlaying) mp.stop() } catch (_: Throwable) { }; try { mp.release() } catch (_: Throwable) { } }
        } catch (_: Throwable) { try { mp.release() } catch (_: Throwable) { }; null }
    }
}
