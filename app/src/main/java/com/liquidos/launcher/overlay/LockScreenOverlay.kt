package com.liquidos.launcher.overlay

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.provider.MediaStore
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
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
    private val widgets = LockWidgetRow(context)
    private val list = RecyclerView(context)
    private val emptyHint = TextView(context)
    private val torch = CcButton(context, Glyphs.G.FLASHLIGHT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val camera = CcButton(context, Glyphs.G.CAMERA)
    private val indicator = HomeIndicatorView(context).apply { forceDark = false }
    private val hint = TextView(context)
    private val faceId = FaceIdPillView(context)
    private val adapter = NotifAdapter()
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
        padlock.visibility = View.GONE
        torch.glyphScale = 0.5f; camera.glyphScale = 0.5f
        addView(wallpaper, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        listOf(status, padlock, clock, depthView, widgets, list, emptyHint, torch, camera, hint, indicator).forEach { content.addView(it, LayoutParams(0, 0)) }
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

        emptyHint.setTextColor(0xB3FFFFFF.toInt()); emptyHint.textSize = 11f; emptyHint.gravity = Gravity.CENTER
        hint.setTextColor(0xCCFFFFFF.toInt()); hint.textSize = 10f; hint.typeface = Fonts.medium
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
        val clockTop = pr.statusBarH + dp(2f)
        val clockH = clock.desiredHeight(w)
        lp(clock, 0, clockTop, w, clockH)
        lp(depthView, 0, 0, w, (h * 0.45f).toInt())
        // BELOW CLOCK: compact single-row glass widget strip
        val wTop = clockTop + clockH + dp(12f)
        val wH = dp(44f)
        val wW = minOf(w - dp(32f), dp(220f))
        lp(widgets, (w - wW) / 2, wTop, wW, wH)
        // BOTTOM: flashlight 40dp left, camera 40dp right, hint between, home indicator pinned
        val btn = maxOf(dp(46f), (w * 0.135f).toInt())
        val side = (w * 0.075f).toInt()
        val bottomBtnTop = h - pr.homeIndicatorZone - btn - dp(10f)
        lp(torch, side, bottomBtnTop, btn, btn)
        lp(camera, w - side - btn, bottomBtnTop, btn, btn)
        val hintW = w - 2 * (side + btn + dp(8f))
        lp(hint, side + btn + dp(8f), bottomBtnTop, hintW, btn)
        // MIDDLE: empty wallpaper, or notification cards between widgets and buttons
        val listTop = wTop + wH + dp(12f)
        val listH = (bottomBtnTop - dp(12f) - listTop).coerceAtLeast(0)
        val margin = dp(12f)
        lp(list, margin, listTop, w - margin * 2, listH)
        lp(emptyHint, 0, listTop + dp(8f), w, dp(24f))
        lp(indicator, 0, h - pr.homeIndicatorZone, w, pr.homeIndicatorZone)
        indicator.pillWidth = pr.homeIndicatorW.toFloat(); indicator.pillHeight = pr.homeIndicatorH.toFloat(); indicator.bottomGap = pr.homeIndicatorBottom.toFloat()
        (faceId.layoutParams as LayoutParams).height = (pr.statusBarH + w * 0.2f).toInt()
        faceId.requestLayout()
    }

    override fun onBackPressed(): Boolean { if (!locked) close(); return true }

    /** Called when the screen turns off. */
    fun lock() {
        locked = true
        padlock.open = false; padlock.invalidate()
        hint.text = "Swipe up to open"
        openImmediately()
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

    override fun onWillOpen() {
        wallpaper.parallax = true
        wallpaper.dim = com.liquidos.launcher.core.Prefs.lockDim
        if (width > 0) onSizeChanged(width, height, width, height)   // clock style / size may have changed in Settings
        LauncherNotificationService.add(notifListener)
        SystemStateMonitor.add(stateListener)
        torch.active = SystemStateMonitor.torchOn
        adapter.submit(LauncherNotificationService.notifications)
        updateEmpty()
        if (!locked) hint.text = ""
    }

    override fun onClosed() {
        LauncherNotificationService.remove(notifListener)
        SystemStateMonitor.remove(stateListener)
        locked = false
    }

    private fun updateEmpty() {
        emptyHint.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
        emptyHint.text = if (LauncherNotificationService.isEnabled(context)) "No Older Notifications" else ""
    }

    override fun canStartDismiss(x: Float, y: Float): Boolean {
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
            if (ok) Haptics.confirm(this)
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
    private inner class NotifAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        /** The cards currently shown (at most [COLLAPSED] until the user taps "Show more"). */
        var items: List<LauncherNotificationService.Item> = emptyList()
        private var all: List<LauncherNotificationService.Item> = emptyList()
        private var expanded = false
        private val COLLAPSED = 3

        fun submit(list: List<LauncherNotificationService.Item>) {
            all = list
            if (list.size <= COLLAPSED) expanded = false
            refresh()
        }
        private fun refresh() { items = if (expanded || all.size <= COLLAPSED) all else all.take(COLLAPSED); notifyDataSetChanged() }
        private fun hasFooter() = !expanded && all.size > COLLAPSED

        inner class FooterVH(v: View) : RecyclerView.ViewHolder(v) { val label: TextView = v.findViewWithTag("label") }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.notif_icon)
            val app: TextView = v.findViewById(R.id.notif_app)
            val time: TextView = v.findViewById(R.id.notif_time)
            val title: TextView = v.findViewById(R.id.notif_title)
            val text: TextView = v.findViewById(R.id.notif_text)
        }

        override fun getItemViewType(position: Int) = if (hasFooter() && position == items.size) 1 else 0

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

        override fun getItemCount() = items.size + if (hasFooter()) 1 else 0

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
            if (holder is FooterVH) {
                holder.label.text = "Show ${all.size - items.size} more"
                holder.label.setCompoundDrawablesWithIntrinsicBounds(null, null, com.liquidos.launcher.ui.GlyphDrawable(com.liquidos.launcher.ui.Glyphs.G.CHEVRON_DOWN, 0xFFFFFFFF.toInt(), holder.itemView.context.dpi(14f)), null)
                holder.label.compoundDrawablePadding = holder.itemView.context.dpi(2f)
                holder.itemView.setOnClickListener { expanded = true; refresh() }
                return
            }
            val h = holder as VH
            val it = items[pos]
            val app = AppRepository.apps.values.firstOrNull { a -> a.packageName == it.pkg }
            h.icon.setImageBitmap(app?.icon)
            h.app.text = (app?.label ?: it.pkg).uppercase()
            h.time.text = DateUtils.getRelativeTimeSpanString(it.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
            h.title.text = it.title
            h.text.text = it.text
            h.itemView.setOnClickListener { _ -> openNotification(it) }
        }
    }
}
