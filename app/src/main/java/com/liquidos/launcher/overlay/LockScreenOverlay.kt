package com.liquidos.launcher.overlay

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.provider.MediaStore
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import kotlin.math.abs
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.liquidos.launcher.R
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.LockScreens
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.ui.CcButton
import com.liquidos.launcher.ui.FaceIdPillView
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.GlassClockView
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.HomeIndicatorView
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.LockWidgetRow
import com.liquidos.launcher.ui.StatusBarView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import com.liquidos.launcher.ui.invalidateGlass

/**
 * iOS 27 Lock Screen / Notification Center cover.
 *  • opened by the top-left/centre swipe → "cover" mode (just slides away again)
 *  • shown after the screen turns off → "locked" mode: swiping up asks Android to dismiss the keyguard
 *    (KeyguardManager.requestDismissKeyguard → your PIN/pattern if one is set) and plays the Face ID pill.
 */
class LockScreenOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.UP
    override val zLevel = 2

    var locked = false; private set

    private val wallpaper = WallpaperView(context)
    private val content = android.widget.FrameLayout(context)
    private val depthView = com.liquidos.launcher.ui.DepthOverlayView(context)
    private val status = StatusBarView(context).apply { showClock = false }
    private val padlock = object : View(context) {
        var open = false
        override fun onDraw(c: android.graphics.Canvas) {
            Glyphs.draw(c, if (open) Glyphs.G.UNLOCK else Glyphs.G.LOCK, width / 2f, height / 2f, height * 0.9f, 0xFFFFFFFF.toInt())
        }
    }
    private val clock = GlassClockView(context)
    private val activity = com.liquidos.launcher.ui.LockActivityView(context)
    private val editor = com.liquidos.launcher.ui.LockEditorView(context).apply { visibility = View.GONE }
    /** iOS flow: long-press → chooser (carousel) → Customize (Cancel/Done + outlines) → tap the clock for Font & Color. */
    private val chooserBackdrop = WallpaperView(context).apply { blurred = true; dim = 0.5f; visibility = View.GONE }
    private val chooser = com.liquidos.launcher.ui.LockChooserView(context).apply { visibility = View.GONE }
    private val chrome = com.liquidos.launcher.ui.LockEditChrome(context).apply { visibility = View.GONE }
    private enum class Mode { NORMAL, CHOOSER, EDIT }
    private var mode = Mode.NORMAL
    private var snapshot: Map<String, Any?> = emptyMap()
    private val focusPill = com.liquidos.launcher.ui.FocusPillView(context)
    private val widgets = LockWidgetRow(context)
    private val list = RecyclerView(context)
    private val emptyHint = TextView(context)
    private val summary = TextView(context)
    private val torch = CcButton(context, Glyphs.G.FLASHLIGHT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val camera = CcButton(context, Glyphs.G.CAMERA)
    private val indicator = HomeIndicatorView(context).apply { forceDark = false }
    private val hint = TextView(context)
    private val faceId = FaceIdPillView(context)
    private val adapter = NotifAdapter()
    private val screensListener: () -> Unit = { applyScreen(animatedDir = 0); editor.invalidate() }
    private var dimAmt = 0f
    private var dimAnim: android.animation.ValueAnimator? = null
    private var swallow = false
    private var swipeX = 0f; private var swipeY = 0f; private var swipeOnList = false
    private val dimRun = Runnable { setDim(true, 700) }
    private val notifListener: () -> Unit = { adapter.submit(LauncherNotificationService.notifications); updateEmpty() }
    private val stateListener = object : SystemStateMonitor.Listener {
        override fun onSystemStateChanged() { torch.active = SystemStateMonitor.torchOn }
    }

    init {
        // Opaque, full-screen, above the home layer: nothing from the Home Screen can bleed through.
        setBackgroundColor(0xFF10131C.toInt())
        elevation = 32f * context.resources.displayMetrics.density
        translationZ = 32f * context.resources.displayMetrics.density
        hint.gravity = Gravity.CENTER
        hint.visibility = View.GONE        // shown only as the "Emergency" label while locked
        widgets.visibility = View.GONE
        padlock.visibility = View.GONE
        torch.glyphScale = 0.5f; camera.glyphScale = 0.5f
        addView(wallpaper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listOf(status, padlock, clock, depthView, widgets, summary, list, emptyHint, torch, camera, hint, indicator).forEach { content.addView(it, LayoutParams(0, 0)) }
        content.addView(focusPill, LayoutParams(0, 0))
        content.addView(activity, LayoutParams(0, 0))
        activity.onHeightChanged = { if (width > 0) onSizeChanged(width, height, width, height) }
        addView(chooserBackdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(chooser, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(chrome, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(editor, LayoutParams(0, 0))
        chooser.onChoose = { id -> LockScreens.select(id); hideChooser() }
        chooser.onCustomize = { id -> LockScreens.select(id); hideChooser(); enterEdit() }
        chooser.onAdd = { val sc = LockScreens.create(); chooser.show(sc.id); hideChooser(); enterEdit() }
        chooser.onDelete = { id -> LockScreens.delete(id); chooser.show(LockScreens.activeId) }
        chooser.onFocus = { id -> LockScreens.get(id)?.let { LockScreens.cycleFocus(it) }; chooser.invalidate() }
        chrome.onCancel = { cancelEdit() }
        chrome.onDone = { finishEdit() }
        chrome.onClock = { openEditor() }
        chrome.onDate = { Prefs.putInt("lock_date_style", (Prefs.getInt("lock_date_style", 0) + 1) % 3); clock.invalidate() }
        chrome.onSwipe = { dir -> LockScreens.stepWallpaper(LockScreens.active, dir) }
        editor.onChange = { applyDim(dimAmt); clock.invalidate(); widgets.invalidate(); if (width > 0) { onSizeChanged(width, height, width, height); if (mode == Mode.EDIT) setEditUi(true) } }
        editor.onDone = { closeEditor() }
        addView(faceId, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        torch.circle = true; camera.circle = true
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.overScrollMode = View.OVER_SCROLL_NEVER
        list.clipToPadding = false
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = rv.invalidateGlass()
        })
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {
                adapter.items.getOrNull(vh.bindingAdapterPosition)?.let { LauncherNotificationService.dismiss(it) }
            }
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
                if (adapter.items.getOrNull(vh.bindingAdapterPosition)?.clearable == true) super.getSwipeDirs(rv, vh) else 0
            override fun onChildDraw(c: android.graphics.Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
                super.onChildDraw(c, rv, vh, dX, dY, state, active); vh.itemView.invalidateGlass()
            }
        }).attachToRecyclerView(list)

        summary.setTextColor(0xE6FFFFFF.toInt()); summary.textSize = 11f; summary.typeface = Fonts.medium
        summary.setPadding(dpi(6f), 0, dpi(6f), 0); summary.gravity = Gravity.CENTER_VERTICAL
        summary.setOnClickListener {
            val n = LauncherNotificationService.notifications.count { it.clearable }
            if (n > 0) { LauncherNotificationService.dismissAll(); Haptics.tick(this) }
        }
        emptyHint.setTextColor(0xB3FFFFFF.toInt()); emptyHint.textSize = 11f; emptyHint.gravity = Gravity.CENTER
        hint.setTextColor(0xCCFFFFFF.toInt()); hint.textSize = 11f; hint.typeface = Fonts.medium
        hint.setOnClickListener { showEmergency() }
        torch.setOnClickListener { toggleTorch() }
        camera.setOnClickListener { openCamera() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pr = host.profile
        val d = context.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        fun lp(v: View, l: Int, t: Int, ww: Int, hh: Int) {
            (v.layoutParams as LayoutParams).apply { leftMargin = l; topMargin = t; width = ww; height = hh; gravity = Gravity.TOP or Gravity.START }
            v.requestLayout()
        }
        // TOP: status bar → date + huge glass clock (no padlock: Face ID plays in the island)
        lp(status, 0, 0, w, pr.statusBarH)
        lp(padlock, 0, 0, 1, 1)
        val pillH = dp(22f)
        val pillW = focusPill.desiredWidth(pillH)
        val pillSpace = if (pillW > 0) pillH + dp(4f) else 0
        lp(focusPill, (w - pillW) / 2, pr.statusBarH + dp(2f), pillW, pillH)
        val clockTop = pr.statusBarH + pillSpace
        val clockH = clock.desiredHeight(w)
        lp(clock, 0, clockTop, w, clockH)
        lp(depthView, 0, 0, w, (h * 0.45f).toInt())
        // The stock iOS 27 Lock Screen has no widget strip unless the user adds one: keep it out of the layout.
        val wTop = clockTop + clockH
        lp(widgets, 0, 0, 1, 1)
        // BOTTOM: flashlight and camera circles inset 13% from the edges, ~12% of the width above the bottom edge
        val btn = maxOf(dp(46f), (w * 0.135f).toInt())
        val side = (w * 0.13f).toInt()
        val bottomBtnTop = h - maxOf((w * 0.118f).toInt(), dp(24f)) - btn
        lp(torch, side, bottomBtnTop, btn, btn)
        lp(camera, w - side - btn, bottomBtnTop, btn, btn)
        val hintW = w - 2 * (side + btn + dp(8f))
        lp(hint, side + btn + dp(8f), bottomBtnTop, hintW, btn)
        hint.text = if (locked && Prefs.emergencyButton) "Emergency" else ""
        hint.visibility = if (locked && Prefs.emergencyButton) View.VISIBLE else View.GONE
        // MIDDLE: empty wallpaper, or notification cards between widgets and buttons
        val actH = activity.desiredHeight(w - dp(24f))
        lp(activity, dp(12f), wTop + dp(10f), w - dp(24f), actH)
        val listTop = wTop + dp(12f) + (if (actH > 0) actH + dp(10f) else 0)
        val sumH = dp(22f)
        lp(summary, margin0(w), listTop, w - margin0(w) * 2, sumH)
        val listTop2 = listTop + sumH
        val listH = (bottomBtnTop - dp(12f) - listTop2).coerceAtLeast(0)
        val margin = dp(12f)
        lp(list, margin, listTop2, w - margin * 2, listH)
        lp(emptyHint, 0, listTop + dp(8f), w, dp(24f))
        lp(indicator, 0, h - pr.homeIndicatorZone, w, pr.homeIndicatorZone)
        indicator.pillWidth = pr.homeIndicatorW.toFloat(); indicator.pillHeight = pr.homeIndicatorH.toFloat(); indicator.bottomGap = pr.homeIndicatorBottom.toFloat()
        (faceId.layoutParams as LayoutParams).height = (pr.statusBarH + w * 0.2f).toInt()
        faceId.requestLayout()
    }

    private fun margin0(w: Int) = (12 * resources.displayMetrics.density).toInt()

    override fun onBackPressed(): Boolean {
        if (editor.visibility == View.VISIBLE) { closeEditor(); return true }
        when (mode) { Mode.EDIT -> { cancelEdit(); return true }; Mode.CHOOSER -> { hideChooser(); return true }; else -> {} }
        if (!locked) close(); return true
    }

    /** Long-press the Lock Screen to open the chooser (only when unlocked, like iOS asks for Face ID first). */
    override fun onBackgroundLongPress(x: Float, y: Float) {
        if (mode != Mode.NORMAL) return
        if (locked) { host.requestUnlock { ok -> if (ok) { locked = false; showChooser() } }; return }
        showChooser()
    }

    // ---- chooser
    private fun showChooser() {
        if (mode != Mode.NORMAL) return
        mode = Mode.CHOOSER
        Haptics.rigid(this); removeCallbacks(dimRun)
        chooser.show(LockScreens.activeId)
        for (v in listOf<View>(chooserBackdrop, chooser)) { v.visibility = View.VISIBLE; v.alpha = 0f; v.animate().alpha(1f).setDuration(if (com.liquidos.launcher.ui.A11y.reduceMotion) 0 else 240).start() }
        content.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(240).start()
    }

    private fun hideChooser() {
        if (mode != Mode.CHOOSER) return
        mode = Mode.NORMAL
        for (v in listOf<View>(chooserBackdrop, chooser)) v.animate().alpha(0f).setDuration(200).withEndAction { if (mode != Mode.CHOOSER) v.visibility = View.GONE }.start()
        content.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).start()
        scheduleDim()
    }

    // ---- edit mode (Customize)
    private fun enterEdit() {
        mode = Mode.EDIT
        snapshot = mapOf("w" to Prefs.clockWeight, "t" to Prefs.clockTall, "c" to Prefs.clockColor, "o" to Prefs.clockOpacity, "d" to Prefs.getInt("lock_date_style", 0),
            "f" to Prefs.getBool("clock_focus", false), "wp" to LockScreens.active.wallpaper)
        setEditUi(true)
    }

    private val savedVis = HashMap<View, Int>()

    private fun setEditUi(on: Boolean) {
        val hide = listOf<View>(list, summary, emptyHint, hint, activity, focusPill, widgets)
        if (on) { if (savedVis.isEmpty()) hide.forEach { savedVis[it] = it.visibility }; hide.forEach { it.visibility = View.INVISIBLE } }
        else { savedVis.forEach { (v, vis) -> v.visibility = vis }; savedVis.clear() }
        chrome.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            chrome.bringToFront()
            val cl = clock
            chrome.dateBox.set(cl.left + cl.dateRect().left, cl.top + cl.dateRect().top, cl.left + cl.dateRect().right, cl.top + cl.dateRect().bottom)
            chrome.clockBox.set(cl.left + cl.digitsRect().left, cl.top + cl.digitsRect().top, cl.left + cl.digitsRect().right, cl.top + cl.digitsRect().bottom)
            chrome.invalidate()
        } else { clock.invalidate(); if (width > 0) onSizeChanged(width, height, width, height) }
    }

    private fun cancelEdit() {
        if (mode != Mode.EDIT) return
        if (editor.visibility == View.VISIBLE) editor.visibility = View.GONE
        val sn = snapshot
        Prefs.clockWeight = sn["w"] as Int; Prefs.clockTall = sn["t"] as Boolean; Prefs.clockColor = sn["c"] as Int; Prefs.clockOpacity = sn["o"] as Float
        Prefs.putInt("lock_date_style", sn["d"] as Int); Prefs.putBool("clock_focus", sn["f"] as Boolean)
        LockScreens.active.wallpaper = sn["wp"] as Int; LockScreens.save(); applyScreen(animatedDir = 0)
        endEdit()
    }

    private fun finishEdit() { if (editor.visibility == View.VISIBLE) closeEditor(); endEdit() }

    private fun endEdit() { mode = Mode.NORMAL; setEditUi(false); applyDim(dimAmt); scheduleDim() }

    private fun openEditor() {
        if (editor.visibility == View.VISIBLE) return
        Haptics.confirm(this)
        val h = editor.desiredHeight()
        (editor.layoutParams as LayoutParams).apply { width = this@LockScreenOverlay.width; height = h; leftMargin = 0; topMargin = this@LockScreenOverlay.height - h; gravity = Gravity.TOP or Gravity.START }
        editor.visibility = View.VISIBLE; editor.alpha = 0f; editor.translationY = h * 0.3f
        editor.requestLayout()
        removeCallbacks(dimRun)
        editor.animate().alpha(1f).translationY(0f).setDuration(if (com.liquidos.launcher.ui.A11y.reduceMotion) 0 else 280).start()
    }

    private fun closeEditor() {
        editor.animate().alpha(0f).translationY(editor.height * 0.3f).setDuration(if (com.liquidos.launcher.ui.A11y.reduceMotion) 0 else 200).withEndAction { editor.visibility = View.GONE }.start()
    }

    /** Called when the screen turns off. */
    fun lock() {
        locked = true
        padlock.open = false; padlock.invalidate()
        openImmediately()
        if (width > 0) onSizeChanged(width, height, width, height)
        // the screen is off now: start in the dimmed state so it wakes with a transition when the user presses power
        if (Prefs.lockAod) setDim(true, 0)
    }

    /** Screen turned back on while locked: brighten the dimmed Lock Screen, then start the idle timer again. */
    fun onScreenOn() {
        if (!locked) return
        setDim(false, 450)
        scheduleDim()
    }

    private fun scheduleDim() {
        removeCallbacks(dimRun)
        if (locked && Prefs.lockAod && editor.visibility != View.VISIBLE && mode == Mode.NORMAL) postDelayed(dimRun, 9000)
    }

    /** Always-On style dim: notifications, buttons and indicators fade out, the clock stays at half strength, the wallpaper darkens and the panel brightness drops. */
    private fun setDim(on: Boolean, ms: Int) {
        if (on && !locked) return
        val to = if (on) 1f else 0f
        dimAnim?.cancel()
        if (ms <= 0 || com.liquidos.launcher.ui.A11y.reduceMotion) { applyDim(to); return }
        dimAnim = android.animation.ValueAnimator.ofFloat(dimAmt, to).apply {
            duration = ms.toLong(); addUpdateListener { applyDim(it.animatedValue as Float) }; start()
        }
    }

    private fun applyDim(a: Float) {
        dimAmt = a
        val rest = 1f - a
        for (v in listOf(list, summary, emptyHint, torch, camera, hint, indicator, widgets, activity, focusPill, status)) v.alpha = rest
        clock.alpha = (1f - 0.45f * a) * Prefs.clockOpacity
        wallpaper.dim = maxOf(Prefs.lockDim, 0.6f * a)
        host.setWindowBrightness(if (a > 0.95f) 0.02f else -1f)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(dimRun)
                swipeX = ev.x; swipeY = ev.y
                swipeOnList = ev.y > list.top && ev.y < list.bottom && list.visibility == View.VISIBLE
                if (dimAmt > 0.3f) { swallow = true; setDim(false, 280); scheduleDim(); return true }   // first touch only wakes
                swallow = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { scheduleDim(); if (swallow) { swallow = false; return true } }
        }
        if (swallow) return true
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP && !swipeOnList && editor.visibility != View.VISIBLE && mode == Mode.NORMAL && LockScreens.list.size > 1) {
            val dx = ev.x - swipeX; val dy = ev.y - swipeY
            if (abs(dx) > width * 0.28f && abs(dx) > abs(dy) * 2f) stepScreen(if (dx < 0) 1 else -1)
        }
        return handled
    }

    private fun stepScreen(dir: Int) {
        val l = LockScreens.list
        val i = l.indexOfFirst { it.id == LockScreens.activeId }.coerceAtLeast(0)
        val next = l[(i + dir + l.size) % l.size]
        pendingDir = dir
        LockScreens.select(next.id)
    }
    private var pendingDir = 0

    /** Shows the active Lock Screen's wallpaper; slides the content in from the side when swiped to (like the iOS carousel). */
    private fun applyScreen(animatedDir: Int) {
        val dir = if (pendingDir != 0) pendingDir else animatedDir
        pendingDir = 0
        val s = LockScreens.active
        LockScreens.wallpaperFor(s, host.profile.screenW, host.profile.screenH) { b ->
            wallpaper.source = b
            depthView.visibility = if (b == null) View.VISIBLE else View.INVISIBLE
        }
        if (dir != 0 && width > 0 && !com.liquidos.launcher.ui.A11y.reduceMotion) {
            content.translationX = dir * width * 0.35f; content.alpha = 0.2f
            content.animate().translationX(0f).alpha(1f).setDuration(260).start()
        }
    }

    private fun showEmergency() {
        lateinit var v: com.liquidos.launcher.ui.EmergencyView
        v = com.liquidos.launcher.ui.EmergencyView(context, { n ->
            host.startIntentSafely(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:$n")))
        }, { removeView(v) })
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun applyProgress(p: Float) {
        // slides down from the top edge like iOS
        val c = p.coerceIn(0f, 1f)
        translationY = -(1f - c) * (if (height > 0) height else host.profile.screenH)
        // content stays fully opaque while locked; on unlock it gently scales/fades as the cover slides up
        content.alpha = if (c >= 1f) 1f else 0.5f + 0.5f * c
        val sc = 0.96f + 0.04f * c
        content.scaleX = sc; content.scaleY = sc
    }

    private val focusListener: () -> Unit = {
        if (width > 0) onSizeChanged(width, height, width, height)
        adapter.submit(LauncherNotificationService.notifications); updateEmpty()
    }

    override fun onWillOpen() {
        com.liquidos.launcher.core.FocusManager.add(focusListener)
        LockScreens.add(screensListener)
        applyScreen(animatedDir = 0)
        wallpaper.parallax = true
        wallpaper.dim = com.liquidos.launcher.core.Prefs.lockDim
        if (width > 0) onSizeChanged(width, height, width, height)   // clock style / size may have changed in Settings
        LauncherNotificationService.add(notifListener)
        SystemStateMonitor.add(stateListener)
        torch.active = SystemStateMonitor.torchOn
        adapter.submit(LauncherNotificationService.notifications)
        updateEmpty()
        if (!locked) { hint.text = ""; hint.visibility = View.GONE }
        scheduleDim()
    }

    override fun onClosed() {
        removeCallbacks(dimRun); dimAnim?.cancel(); applyDim(0f); content.animate().cancel(); content.translationX = 0f
        LockScreens.remove(screensListener)
        editor.visibility = View.GONE; list.visibility = View.VISIBLE
        mode = Mode.NORMAL; chooser.visibility = View.GONE; chooserBackdrop.visibility = View.GONE; chrome.visibility = View.GONE
        content.alpha = 1f; content.scaleX = 1f; content.scaleY = 1f
        com.liquidos.launcher.core.FocusManager.remove(focusListener)
        LauncherNotificationService.remove(notifListener)
        SystemStateMonitor.remove(stateListener)
        locked = false
    }

    private fun updateEmpty() {
        val shown = adapter.rows.count { it.item != null }
        val total = LauncherNotificationService.notifications.size - adapter.silenced
        summary.visibility = if (total > 0) View.VISIBLE else View.GONE
        summary.text = if (total > 0) "$total Notification${if (total == 1) "" else "s"}   ·   Clear All" else ""
        if (shown < 0) return
        emptyHint.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
        val hidden = adapter.silenced
        emptyHint.text = when {
            !LauncherNotificationService.isEnabled(context) -> ""
            hidden > 0 -> "$hidden silenced by ${com.liquidos.launcher.core.FocusManager.active?.name ?: "Focus"}"
            else -> "No Older Notifications"
        }
    }

    override fun canStartDismiss(x: Float, y: Float): Boolean {
        if (mode != Mode.NORMAL || editor.visibility == View.VISIBLE) return false
        // drags that begin inside a scrollable notification list belong to the list
        if (y > list.top && y < list.bottom && list.canScrollVertically(1)) return false
        return true
    }

    /** Intercept the release of the dismiss drag: when locked, unlock instead of just closing. */
    private var unlocking = false

    /**
     * Swiping the locked cover up must NOT reveal the Home Screen: it springs back to fully covering the screen,
     * Android's authentication runs over it, and only after success (and the Face ID animation) does it slide away.
     */
    override fun onCloseRequested(): Boolean {
        if (!locked) return false
        if (unlocking) { open(); return true }
        unlocking = true
        open()
        faceId.startScan()                       // scan starts the instant the swipe is released
        host.requestUnlock { ok ->
            unlocking = false
            if (ok) locked = false
            if (ok) Haptics.success(this)
            faceId.finish(ok) { if (ok && !locked) close() }   // check → collapse → then slide the cover away
        }
        return true
    }

    /** Face ID animation when the device wakes (tied to ACTION_USER_PRESENT / keyguard result). */
    fun playFaceId(success: Boolean) {
        if (faceId.scanning) return              // the swipe-release scan already owns the animation
        faceId.playUnlock(success) {}
        if (success) postDelayed({ padlock.open = true; padlock.invalidate() }, 1000)
    }

    private fun toggleTorch() {
        val id = SystemStateMonitor.torchCameraId ?: return
        try { (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, !SystemStateMonitor.torchOn); Haptics.heavy(torch) } catch (_: Exception) { }
    }

    private fun openCamera() {
        Haptics.heavy(camera)
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val action = if (km.isKeyguardLocked) MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        host.startIntentSafely(Intent(action))
    }

    private fun openNotification(item: LauncherNotificationService.Item) {
        val go = {
            try { item.contentIntent?.send() } catch (_: PendingIntent.CanceledException) { }
            if (item.clearable) LauncherNotificationService.dismiss(item)
            closeImmediately()
        }
        if (locked) host.requestUnlock { ok -> if (ok) { locked = false; go() } } else go()
    }

    // ------------------------------------------------------------------ notification cards
    private val SUMMARY_PKG = "__summary__"

    private inner class NotifAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        /** One list row: a notification card, or a "N more from App" stack footer. */
        inner class Row(val item: LauncherNotificationService.Item?, val pkg: String, val more: Int = 0, val stacked: Boolean = false)

        var rows: List<Row> = emptyList()
        /** The notification cards currently shown (swipe handling / empty check). */
        val items: List<LauncherNotificationService.Item?> get() = rows.map { it.item }
        var silenced = 0
        private var all: List<LauncherNotificationService.Item> = emptyList()
        private var held: List<LauncherNotificationService.Item> = emptyList()
        private var summaryOpen = false
        private val openGroups = HashSet<String>()
        private var expandedAll = false
        private val COLLAPSED = 4

        fun submit(list: List<LauncherNotificationService.Item>) {
            val allowed = list.filter { com.liquidos.launcher.core.FocusManager.allows(it) }
            silenced = list.size - allowed.size
            val NS = com.liquidos.launcher.core.NotificationSummary
            held = allowed.filter { NS.held(it) }
            val shown = if (summaryOpen) allowed else allowed.filter { !NS.held(it) }
            // Critical first, then Time Sensitive, then by time (the service already sorts by time)
            all = shown.sortedByDescending { it.level }
            openGroups.retainAll(shown.map { it.pkg }.toSet())
            refresh()
        }

        private fun refresh() {
            val groups = LinkedHashMap<String, MutableList<LauncherNotificationService.Item>>()
            for (i in all) groups.getOrPut(i.pkg) { ArrayList() }.add(i)
            val out = ArrayList<Row>()
            if (held.isNotEmpty()) out.add(Row(null, SUMMARY_PKG, more = held.size))
            for ((pkg, g) in groups) {
                if (g.size == 1 || pkg in openGroups) g.forEach { out.add(Row(it, pkg)) }
                else { out.add(Row(g[0], pkg, stacked = true)); out.add(Row(null, pkg, more = g.size - 1)) }
            }
            rows = if (expandedAll || out.size <= COLLAPSED) out else out.take(COLLAPSED)
            hiddenRows = out.size - rows.size
            notifyDataSetChanged()
        }
        private var hiddenRows = 0
        private fun hasFooter() = hiddenRows > 0

        inner class FooterVH(v: View) : RecyclerView.ViewHolder(v) { val label: TextView = v.findViewWithTag("label") }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.notif_icon)
            val app: TextView = v.findViewById(R.id.notif_app)
            val time: TextView = v.findViewById(R.id.notif_time)
            val title: TextView = v.findViewById(R.id.notif_title)
            val text: TextView = v.findViewById(R.id.notif_text)
        }

        override fun getItemViewType(position: Int) = when {
            position >= rows.size -> 1
            rows[position].item == null -> 1
            else -> 0
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 1) {
                val ctx = parent.context
                val glass = LiquidGlassView(ctx).apply { cornerRadius = ctx.dp(16f); glassStyle = LiquidGlassView.STYLE_DARK }
                glass.addView(TextView(ctx).apply {
                    tag = "label"; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); textSize = 11f; typeface = Fonts.medium
                }, android.widget.FrameLayout.LayoutParams(-1, -1))
                glass.layoutParams = RecyclerView.LayoutParams(-1, ctx.dpi(32f)).apply { topMargin = ctx.dpi(4f); leftMargin = ctx.dpi(8f); rightMargin = ctx.dpi(8f) }
                return FooterVH(glass)
            }
            return VH(LayoutInflater.from(parent.context).inflate(R.layout.item_notification, parent, false))
        }

        override fun getItemCount() = rows.size + if (hasFooter()) 1 else 0

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
            if (holder is FooterVH) {
                val r = rows.getOrNull(pos)
                val ctx = holder.itemView.context
                if (r != null && r.pkg == SUMMARY_PKG) {   // Notification Summary: held until the next scheduled delivery
                    val names = held.map { h -> AppRepository.apps.values.firstOrNull { a -> a.packageName == h.pkg }?.label ?: h.pkg }.distinct().take(3).joinToString(", ")
                    holder.label.text = if (summaryOpen) "Summary · ${r.more} held · hide" else "Notification Summary · ${r.more} from $names · next ${com.liquidos.launcher.core.NotificationSummary.nextText()}"
                    holder.itemView.setOnClickListener { summaryOpen = !summaryOpen; submit(LauncherNotificationService.notifications) }
                } else if (r != null) {   // stack footer: "N more from App"
                    val name = AppRepository.apps.values.firstOrNull { a -> a.packageName == r.pkg }?.label ?: r.pkg
                    holder.label.text = "${r.more} more from $name"
                    holder.itemView.setOnClickListener { openGroups.add(r.pkg); refresh() }
                } else {
                    holder.label.text = "Show $hiddenRows more"
                    holder.itemView.setOnClickListener { expandedAll = true; refresh() }
                }
                holder.label.setCompoundDrawablesWithIntrinsicBounds(null, null, com.liquidos.launcher.ui.GlyphDrawable(com.liquidos.launcher.ui.Glyphs.G.CHEVRON_DOWN, 0xFFFFFFFF.toInt(), ctx.dpi(14f)), null)
                holder.label.compoundDrawablePadding = ctx.dpi(2f)
                return
            }
            val h = holder as VH
            val row = rows[pos]
            val it = row.item!!
            val app = AppRepository.apps.values.firstOrNull { a -> a.packageName == it.pkg }
            h.icon.setImageBitmap(app?.icon)
            h.app.text = ((app?.label ?: it.pkg) + when (it.level) { 2 -> " · CRITICAL"; 1 -> " · TIME SENSITIVE"; else -> "" }).uppercase()
            h.app.setTextColor(when (it.level) { 2 -> 0xFFFF453A.toInt(); 1 -> 0xFFFF9F0A.toInt(); else -> 0x80000000.toInt() })
            h.time.text = DateUtils.getRelativeTimeSpanString(it.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
            h.title.text = it.title
            h.text.text = it.text
            h.itemView.setOnClickListener { _ -> openNotification(it) }
            h.itemView.setOnLongClickListener { _ -> showQuickActions(it, row.pkg); true }
        }
    }

    /** Long-press quick actions: Open / Clear / Clear All from this app. */
    private fun showQuickActions(item: LauncherNotificationService.Item, pkg: String) {
        Haptics.confirm(this)
        val name = AppRepository.apps.values.firstOrNull { a -> a.packageName == pkg }?.label ?: pkg
        val acts = ArrayList<ActionSheetOverlay.Action>()
        acts.add(ActionSheetOverlay.Action("Open") { openNotification(item) })
        if (item.clearable) acts.add(ActionSheetOverlay.Action("Clear") { LauncherNotificationService.dismiss(item) })
        acts.add(ActionSheetOverlay.Action("Clear All from $name", true) {
            LauncherNotificationService.notifications.filter { it.pkg == pkg && it.clearable }.forEach { LauncherNotificationService.dismiss(it) }
        })
        host.showActionSheet(name, acts)
    }
}
