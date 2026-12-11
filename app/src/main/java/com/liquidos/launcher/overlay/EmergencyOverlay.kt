package com.liquidos.launcher.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.liquidos.launcher.core.EmergencyNumbers
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Tones
import com.liquidos.launcher.ui.EmergencyDialerView
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.MedicalIdSheet
import com.liquidos.launcher.ui.SlideToView
import com.liquidos.launcher.ui.SosCountdownView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp

/**
 * The iOS emergency surfaces, above everything including the Lock Screen:
 *  • the **Emergency** dialer reached from the passcode screen (only emergency numbers, plus Medical ID),
 *  • the **Emergency SOS** sliders (Medical ID / Emergency SOS) with the siren countdown before the number is dialled.
 *
 * Android doesn't let an app place a call by itself from here, so "dialling" opens the dialer with the number filled in.
 */
class EmergencyOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.NONE
    override val zLevel = 5

    private var page: View? = null
    private var sheet: View? = null
    private var siren: Tones.Playing? = null

    init { setBackgroundColor(0xFF000000.toInt()) }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        alpha = c
        translationY = (1f - c) * dp(36f)
    }

    override fun onBackPressed(): Boolean {
        if (sheet != null) { closeSheet(); return true }
        close(); return true
    }

    override fun onClosed() { stopSiren(); clear() }

    private fun clear() {
        (page as? SosCountdownView)?.stopAll()
        page?.let { removeView(it) }; sheet?.let { removeView(it) }
        page = null; sheet = null
    }

    private fun setPage(v: View) {
        page?.let { (it as? SosCountdownView)?.stopAll(); removeView(it) }
        page = v
        addView(v, 0, LayoutParams(-1, -1))
    }

    private fun dial(number: String) {
        host.startIntentSafely(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
        close()
    }

    // ---------------------------------------------------------------------------------- Emergency dialer
    /** [fromLock]: opened from the passcode screen, so Medical ID is shown only if allowed while locked. */
    fun showDialer(fromLock: Boolean) {
        clear()
        setPage(EmergencyDialerView(context, showMedicalId = !fromLock || Prefs.medicalIdWhenLocked,
            onCancel = { close() }, onMedicalId = { showMedical() }, onDial = { dial(it) }))
        open()
    }

    private fun showMedical() {
        if (sheet != null) return
        val s = MedicalIdSheet(context, onDone = { closeSheet() }, onCall = { dial(it) })
        sheet = s
        addView(s, LayoutParams(-1, -1))
        s.translationY = height.toFloat()
        s.animate().translationY(0f).setDuration(300).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    private fun closeSheet() {
        val s = sheet ?: return
        sheet = null
        s.animate().translationY(height.toFloat()).setDuration(240).withEndAction { removeView(s) }.start()
    }

    // ---------------------------------------------------------------------------------- Emergency SOS
    fun showSos() {
        clear()
        setPage(buildSliders())
        open()
    }

    private fun buildSliders(): View {
        val ctx = context
        val root = FrameLayout(ctx)
        root.isClickable = true
        root.addView(WallpaperView(ctx).apply { blurred = true; dim = 0.6f }, FrameLayout.LayoutParams(-1, -1))
        val w = host.profile.screenW
        val h = host.profile.screenH
        val num = EmergencyNumbers.local(ctx)
        fun add(v: View, topFrac: Float, hPx: Int) = root.addView(v, FrameLayout.LayoutParams((w * 0.88f).toInt(), hPx, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (h * topFrac).toInt() })
        val title = TextView(ctx).apply {
            text = "Emergency SOS"; setTextColor(0xFFFFFFFF.toInt()); typeface = Fonts.medium; gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.06f)
        }
        root.addView(title, FrameLayout.LayoutParams(-1, (w * 0.14f).toInt(), Gravity.TOP).apply { topMargin = (h * 0.1f).toInt() })
        val sliderH = (w * 0.17f).toInt()
        lateinit var sos: SlideToView
        val medical = SlideToView(ctx, "Medical ID", 0xFFFF3B30.toInt(), Glyphs.G.HEART, null) {
            showDialer(fromLock = false); post { showMedical() }
        }
        sos = SlideToView(ctx, "Emergency SOS", 0xFFFF3B30.toInt(), null, "SOS") { startCountdown(num) }
        add(medical, 0.34f, sliderH)
        add(sos, 0.34f + sliderH * 1.35f / h, sliderH)
        root.addView(TextView(ctx).apply {
            text = "Slide Emergency SOS to call $num"; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.036f)
        }, FrameLayout.LayoutParams((w * 0.8f).toInt(), (w * 0.12f).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (h * 0.34f + sliderH * 2.55f).toInt() })
        root.addView(TextView(ctx).apply {
            text = "Cancel"; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; typeface = Fonts.medium
            setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.052f)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = ctx.dp(40f) }
            setOnClickListener { Haptics.tick(this); close() }
        }, FrameLayout.LayoutParams((w * 0.88f).toInt(), (w * 0.15f).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (h * 0.08f).toInt() })
        return root
    }

    private fun startCountdown(number: String) {
        if (Prefs.sosCountdownSound) { stopSiren(); siren = Tones.siren(context) }
        setPage(SosCountdownView(context, number, 5,
            onStop = { stopSiren(); setPage(buildSliders()) },
            onFire = { stopSiren(); dial(number) }))
    }

    private fun stopSiren() { siren?.stop(); siren = null }
}
