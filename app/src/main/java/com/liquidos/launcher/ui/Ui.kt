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
object Fonts {
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val thin: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
}

object Haptics {
    fun tick(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    fun heavy(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    fun confirm(v: View) { if (Prefs.hapticsEnabled) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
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
