package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.R
import com.liquidos.launcher.core.Prefs

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.dpi(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(v: Float): Float = context.dp(v)
fun View.dpi(v: Float): Int = context.dpi(v)

/** Bundled-free typography: Android's Roboto family, tuned with tabular figures to read like SF Pro. */
/**
 * Inter is bundled as the closest freely licensable match to Apple's SF Pro (which cannot be redistributed).
 * [init] swaps the system fallbacks for the bundled weights at app start.
 */
object Fonts {
    var regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL); private set
    var medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); private set
    var bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD); private set
    var light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); private set
    var thin: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); private set
    var condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); private set

    /** Font file the user supplied (e.g. their own SF Pro); Apple's font can't be bundled, so Inter is the default. */
    fun customFile(ctx: android.content.Context) = java.io.File(ctx.filesDir, "custom_font.ttf")

    fun init(ctx: android.content.Context) {
        try {
            val f = customFile(ctx)
            fun custom(w: Int): Typeface? = if (!f.exists()) null else try {
                Typeface.Builder(f).setWeight(w).setFontVariationSettings("'wght' $w").build()
            } catch (_: Throwable) { null }
            regular = custom(400) ?: ctx.resources.getFont(com.liquidos.launcher.R.font.inter_regular)
            medium = custom(500) ?: ctx.resources.getFont(com.liquidos.launcher.R.font.inter_medium)
            bold = custom(700) ?: ctx.resources.getFont(com.liquidos.launcher.R.font.inter_bold)
            light = custom(300) ?: ctx.resources.getFont(com.liquidos.launcher.R.font.inter_light)
            thin = custom(200) ?: ctx.resources.getFont(com.liquidos.launcher.R.font.inter_thin)
            condensed = bold
        } catch (_: Exception) { /* keep system fonts */ }
    }
}

/**
 * Inter stands in for SF Pro, so text is tracked by size the way SF is set (tight at body size, looser when small).
 * Uses Inter's own dynamic-metrics curve; [sizeSp] is the text size in sp. Result is in em (Paint/TextView.letterSpacing).
 */
object Typo {
    fun tracking(sizeSp: Float): Float = (-0.0223 + 0.185 * Math.exp(-0.1745 * sizeSp)).toFloat()

    /**
     * Sets size-dependent tracking on every TextView in a subtree that has none yet, so screens built from plain
     * TextViews (overlays, sheets, panels) get the same SF-style spacing as the ones that call tracked() themselves.
     * Text that already has its own spacing (clock digits, status bar) is left alone.
     */
    fun applyTree(v: View) {
        if (v is android.widget.TextView && v.letterSpacing == 0f) {
            val sp = v.textSize / v.resources.displayMetrics.scaledDensity
            v.letterSpacing = tracking(sp)
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) applyTree(v.getChildAt(i))
    }

    /** Paint variant for custom-drawn text; [px] is the text size in pixels. */
    fun apply(p: android.graphics.Paint, px: Float, density: Float) {
        p.letterSpacing = tracking(px / density)
    }
}

/** Apply size-dependent tracking to a TextView (call after setting textSize). */
fun android.widget.TextView.tracked(): android.widget.TextView {
    letterSpacing = Typo.tracking(textSize / resources.displayMetrics.scaledDensity); return this
}

/** Light/Dark appearance, cached so every glass panel can ask on each draw without recomputing the clock. */
object Appearance {
    private var stamp = 0L
    private var cached = false
    fun dark(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - stamp > 1000L) { stamp = now; cached = Prefs.isDarkNow() }
        return cached
    }
}

/** Which stream the volume HUD / Control Center slider drives: media while something plays, otherwise the ringer. */
object VolumeControl {
    fun stream(am: android.media.AudioManager): Int =
        if (am.isMusicActive || am.getStreamMaxVolume(android.media.AudioManager.STREAM_RING) <= 0) android.media.AudioManager.STREAM_MUSIC
        else android.media.AudioManager.STREAM_RING

    fun level(am: android.media.AudioManager, stream: Int = stream(am)): Float =
        am.getStreamVolume(stream) / am.getStreamMaxVolume(stream).coerceAtLeast(1).toFloat()

    fun set(am: android.media.AudioManager, stream: Int, v: Float) {
        val max = am.getStreamMaxVolume(stream)
        try { am.setStreamVolume(stream, Math.round(v.coerceIn(0f, 1f) * max), 0) }
        catch (_: SecurityException) { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(v.coerceIn(0f, 1f) * am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)), 0) }
    }
}

object Haptics {
    fun tick(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    fun heavy(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    fun confirm(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

    // ---- Taptic-style patterns. They need a vibrator with amplitude control; without one they fall back to the closest system tick.
    private fun vibrator(v: View): android.os.Vibrator? =
        (v.context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator)?.takeIf { it.hasVibrator() }

    private fun pattern(v: View, timings: LongArray, amps: IntArray, fallback: () -> Unit) {
        if (!Prefs.hapticsEnabled) return
        val vib = vibrator(v)
        if (vib == null || !vib.hasAmplitudeControl()) { fallback(); return }
        try { vib.vibrate(android.os.VibrationEffect.createWaveform(timings, amps, -1)) } catch (_: Exception) { fallback() }
    }

    /** A barely-there detent: slider steps, page changes, picker wheels (iOS "selection"). */
    fun select(v: View) = pattern(v, longArrayOf(0, 7), intArrayOf(0, 55)) { tick(v) }
    /** A soft bump: a toggle, a card landing. */
    fun soft(v: View) = pattern(v, longArrayOf(0, 14), intArrayOf(0, 90)) { tick(v) }
    /** A firm knock: a drag lifting, a long-press recognised. */
    fun rigid(v: View) = pattern(v, longArrayOf(0, 18), intArrayOf(0, 200)) { heavy(v) }
    /** Two rising taps: Face ID / unlock succeeded. */
    fun success(v: View) = pattern(v, longArrayOf(0, 12, 70, 20), intArrayOf(0, 90, 0, 190)) { confirm(v) }
    /** Three quick taps: wrong passcode, refused action. */
    fun error(v: View) = pattern(v, longArrayOf(0, 16, 50, 16, 50, 22), intArrayOf(0, 170, 0, 170, 0, 210)) { heavy(v) }
}

/**
 * Spring tuning shared by every surface. iOS uses "response/damping-fraction" springs: system sheets settle
 * critically damped in ~0.45 s with an imperceptible overshoot, touch feedback (press, lift, drop) is
 * livelier. AndroidX takes stiffness (response = 2π/√stiffness) and a damping ratio.
 */
object Springs {
    /** Overlays and pages: ~0.45 s, ratio 0.88 gives a ~0.3% overshoot that reads as "soft landing". */
    const val OVERLAY_STIFFNESS = 900f
    const val OVERLAY_DAMPING = 0.88f
    /** Pager: a touch stiffer so a flick lands quickly. */
    const val PAGE_STIFFNESS = 1100f
    const val PAGE_DAMPING = 0.9f
    /** Press / lift feedback: fast in, visible bounce back. */
    const val PRESS_STIFFNESS = 1400f
    const val PRESS_DAMPING = 0.5f
    /** Morphs (control expanding into its panel). */
    const val MORPH_STIFFNESS = 700f
    const val MORPH_DAMPING = 0.82f

    /** A named stiffness / damping-ratio pair. Reduce Motion turns every preset into a faster, bounce-free settle. */
    class Preset(val stiffness: Float, val damping: Float) {
        val k: Float get() = if (Prefs.reduceMotion) stiffness * 1.6f else stiffness
        val d: Float get() = if (Prefs.reduceMotion) 1f else damping
    }
    /** App icon zooming open to a full-screen app: a longer, softer travel than a sheet. */
    val APP_OPEN = Preset(520f, 0.86f)
    /** App shrinking back to its icon: lands without a bounce. */
    val APP_CLOSE = Preset(650f, 0.95f)
    val FOLDER = Preset(600f, 0.8f)
    /** An icon dropping into its grid slot after a drag. */
    val DROP = Preset(800f, 0.72f)
    /** An icon lifting under the finger. */
    val LIFT = Preset(1200f, 0.6f)
    /** Action sheets and share sheets rising from the bottom. */
    val SHEET = Preset(750f, 0.9f)
    /** Alerts pop in with a hint of overshoot. */
    val ALERT = Preset(900f, 0.68f)
    val SWITCHER = Preset(700f, 0.85f)
    val KEYBOARD = Preset(900f, 0.95f)
    val OVERLAY = Preset(OVERLAY_STIFFNESS, OVERLAY_DAMPING)
    val PRESS = Preset(PRESS_STIFFNESS, PRESS_DAMPING)
    val MORPH = Preset(MORPH_STIFFNESS, MORPH_DAMPING)

    fun force(p: Preset, final: Float? = null): SpringForce =
        (if (final != null) SpringForce(final) else SpringForce()).setStiffness(p.k).setDampingRatio(p.d)

    /**
     * iOS rubber band: how far the content is shown moved for a finger that went [over] px past the edge, with
     * [dim] the size of the scrolled area. Approaches but never reaches 55% of [dim].
     */
    fun rubber(over: Float, dim: Float): Float {
        if (over <= 0f || dim <= 0f) return 0f
        return (1f - 1f / (over * 0.55f / dim + 1f)) * dim
    }
}

/** iOS-style critically damped spring (AndroidX DynamicAnimation). */
fun View.spring(
    property: DynamicAnimation.ViewProperty,
    target: Float,
    stiffness: Float = SpringForce.STIFFNESS_MEDIUM,
    damping: Float = SpringForce.DAMPING_RATIO_NO_BOUNCY,
    startVelocity: Float = 0f,
    end: (() -> Unit)? = null
): SpringAnimation {
    val key = when (property) {
        DynamicAnimation.TRANSLATION_X -> R.id.spring_tx
        DynamicAnimation.TRANSLATION_Y -> R.id.spring_ty
        DynamicAnimation.SCALE_X -> R.id.spring_sx
        DynamicAnimation.SCALE_Y -> R.id.spring_sy
        DynamicAnimation.ALPHA -> R.id.spring_alpha
        DynamicAnimation.ROTATION -> R.id.spring_rot
        else -> R.id.spring_other
    }
    (getTag(key) as? SpringAnimation)?.cancel()
    val anim = SpringAnimation(this, property, target)
    val calm = Prefs.reduceMotion
    anim.spring.setStiffness(if (calm) stiffness * 1.6f else stiffness)
    anim.spring.setDampingRatio(if (calm) SpringForce.DAMPING_RATIO_NO_BOUNCY else damping)
    anim.setStartVelocity(startVelocity)
    if (end != null) anim.addEndListener { _, canceled, _, _ -> if (!canceled) end() }
    setTag(key, anim)
    anim.start()
    return anim
}

/** [spring] driven by a named [Springs.Preset]. */
fun View.spring(property: DynamicAnimation.ViewProperty, target: Float, preset: Springs.Preset, startVelocity: Float = 0f, end: (() -> Unit)? = null) =
    spring(property, target, preset.k, preset.d, startVelocity, end)

/**
 * Accessibility switches (Settings → Accessibility). Read on every draw / animation start, so they take effect
 * live without restarting anything.
 */
object A11y {
    val reduceTransparency: Boolean get() = Prefs.reduceTransparency
    val reduceMotion: Boolean get() = Prefs.reduceMotion
    val increaseContrast: Boolean get() = Prefs.increaseContrast

    /** Opaque stand-in for a glass body when Reduce Transparency is on (style: 0 light, 1 dark, 2 chrome). */
    fun solid(style: Int): Int = when {
        style == 1 -> 0xFF1C1C1E.toInt()
        Appearance.dark() -> 0xFF2C2C2E.toInt()
        style == 2 -> 0xFFF2F2F7.toInt()
        else -> 0xFFE5E5EA.toInt()
    }

    /** Duration helper: Reduce Motion shortens transitions to a quick fade. */
    fun ms(normal: Long): Long = if (reduceMotion) (normal * 0.5f).toLong().coerceAtLeast(90L) else normal
}

/** Re-sample every LiquidGlassView in a subtree (after a move that did not trigger a redraw). */
fun View.invalidateGlass() {
    if (this is LiquidGlassView) invalidate()
    if (this is GlassSampler) invalidate()
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).invalidateGlass()
}

/** Marker for custom views that sample the glass wallpaper themselves. */
interface GlassSampler
