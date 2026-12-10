package com.liquidos.launcher.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The launcher's system sounds: the Lock Sound and the keyboard click. Both are synthesised here (no audio assets
 * to ship), written once to the cache folder as tiny WAVs and played through a [SoundPool] for low latency.
 * Like iOS they follow the silent switch: nothing plays while the ringer is on Silent or Vibrate.
 */
object Sounds {
    private const val RATE = 22050
    private var pool: SoundPool? = null
    private var app: Context? = null
    private var lockId = 0
    private var keyId = 0
    private var tockId = 0
    private val ready = HashSet<Int>()

    fun init(ctx: Context) {
        if (pool != null) return
        app = ctx.applicationContext
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val sp = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        sp.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(ready) { ready.add(id) } }
        pool = sp
        Background.io.execute {
            try {
                val dir = File(ctx.cacheDir, "sounds").apply { mkdirs() }
                lockId = sp.load(write(File(dir, "lock.wav"), synthLock()).path, 1)
                keyId = sp.load(write(File(dir, "key.wav"), key(1900.0)).path, 1)
                tockId = sp.load(write(File(dir, "tock.wav"), key(1300.0)).path, 1)
            } catch (_: Throwable) { }
        }
    }

    private fun audible(): Boolean {
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    }

    private fun play(id: Int, volume: Float) {
        if (id == 0) return
        val ok = synchronized(ready) { id in ready }
        if (ok && audible()) pool?.play(id, volume, volume, 1, 0, 1f)
    }

    /** The "thunk" when the screen locks. */
    fun lock() { if (Prefs.lockSound) play(lockId, 0.7f) }

    /** Letter / number key press. */
    fun keyClick() { if (Prefs.keyClicks) play(keyId, 0.5f) }

    /** Delete / shift / return keys sound a little lower, like iOS. */
    fun keyTock() { if (Prefs.keyClicks) play(tockId, 0.5f) }

    // ---- synthesis
    private fun key(freq: Double): ShortArray {
        val n = (RATE * 0.045).toInt()
        return ShortArray(n) { i ->
            val t = i / RATE.toDouble()
            val v = (sin(2 * PI * freq * t) * 0.6 + sin(2 * PI * freq * 0.5 * t) * 0.4) * exp(-t * 170.0)
            (v * 0.55 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun synthLock(): ShortArray {
        val n = (RATE * 0.16).toInt()
        var seed = 12345
        return ShortArray(n) { i ->
            val t = i / RATE.toDouble()
            seed = seed * 1103515245 + 12345
            val noise = ((seed shr 16) and 0x7FFF) / 16384.0 - 1.0
            val thump = sin(2 * PI * 170.0 * t) * exp(-t * 38.0)
            val click = (noise * 0.6 + sin(2 * PI * 1500.0 * t) * 0.4) * exp(-t * 420.0)
            ((thump * 0.8 + click * 0.55) * 0.6 * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun write(f: File, pcm: ShortArray): File {
        val out = ByteArrayOutputStream(44 + pcm.size * 2)
        fun le(v: Int, bytes: Int) { for (b in 0 until bytes) out.write((v shr (8 * b)) and 0xFF) }
        out.write("RIFF".toByteArray()); le(36 + pcm.size * 2, 4)
        out.write("WAVEfmt ".toByteArray()); le(16, 4); le(1, 2); le(1, 2); le(RATE, 4); le(RATE * 2, 4); le(2, 2); le(16, 2)
        out.write("data".toByteArray()); le(pcm.size * 2, 4)
        for (s in pcm) le(s.toInt() and 0xFFFF, 2)
        f.writeBytes(out.toByteArray())
        return f
    }
}
