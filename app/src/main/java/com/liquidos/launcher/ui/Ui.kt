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
    anim.spring.setStiffness(stiffness)
    anim.spring.setDampingRatio(damping)
    anim.setStartVelocity(startVelocity)
    if (end != null) anim.addEndListener { _, canceled, _, _ -> if (!canceled) end() }
    setTag(key, anim)
    anim.start()
    return anim
}

/** Re-sample every LiquidGlassView in a subtree (after a move that did not trigger a redraw). */
fun View.invalidateGlass() {
    if (this is LiquidGlassView) invalidate()
    if (this is GlassSampler) invalidate()
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).invalidateGlass()
}

/** Marker for custom views that sample the glass wallpaper themselves. */
interface GlassSampler
