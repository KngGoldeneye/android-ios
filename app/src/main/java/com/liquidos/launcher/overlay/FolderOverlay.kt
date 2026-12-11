package com.liquidos.launcher.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.view.MotionEvent
import com.liquidos.launcher.ui.HomePagerView
import com.liquidos.launcher.ui.PageDotsView
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppItem
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.FolderItem
import com.liquidos.launcher.ui.AppTileView
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.invalidateGlass
import kotlin.math.sin

/**
 * Liquid Glass folder: springs out of the folder icon, title is editable, apps can be reordered
 * (long-press → jiggle + drag) or removed with the "–" badge. Also used read-only for App Library categories.
 */
class FolderOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.NONE
    override val zLevel = 1

    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.12f }
    private val title = EditText(context)
    private val panel = LiquidGlassView(context)
    private val grid = HomePagerView(context)          // 3×3 pages, swipe sideways when the folder holds more than nine apps
    private val dotsView = PageDotsView(context)
    private var folder: FolderItem? = null
    private var apps = ArrayList<AppInfo>()
    private var source = Rect()
    private var editable = true
    private var jiggle = false
    private var jiggleAnim: ValueAnimator? = null
    private var onChanged: (() -> Unit)? = null

    /** One 3×3 page: tiles in reading order. A long-press (when editable) lifts a tile; dragging over another slot moves it there. */
    private inner class FolderPage(ctx: Context) : ViewGroup(ctx) {
        val tiles = ArrayList<AppTileView>()
        var cellH = 0
        private var dragTile: AppTileView? = null
        private var dragFrom = -1
        private var offX = 0f; private var offY = 0f
        private var downX = 0f; private var downY = 0f
        private val long = Runnable {
            if (!editable) return@Runnable
            val t = tileAt(downX, downY) ?: return@Runnable
            dragTile = t; dragFrom = tiles.indexOf(t)
            offX = downX - t.left; offY = downY - t.top
            Haptics.rigid(this); setJiggle(true)
            t.scaleX = 1.12f; t.scaleY = 1.12f; t.translationZ = 20f; t.bringToFront()
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        private fun cols() = 3
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val cw = (r - l) / cols()
            tiles.forEachIndexed { i, v -> if (v !== dragTile) { val x = (i % cols()) * cw; val y = (i / cols()) * cellH; v.layout(x, y, x + cw, y + cellH) } }
        }
        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
            val cw = measuredWidth / cols()
            for (v in tiles) v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY))
        }
        private fun tileAt(x: Float, y: Float) = tiles.firstOrNull { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; postDelayed(long, android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_MOVE -> {
                    if (dragTile == null && Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > 12 * resources.displayMetrics.density) removeCallbacks(long)
                    if (dragTile != null) return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(long)
            }
            return false
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val t = dragTile ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    t.translationX = e.x - offX - t.left; t.translationY = e.y - offY - t.top
                    val to = tiles.indexOf(tileAt(e.x, e.y) ?: return true)
                    if (to >= 0 && to != tiles.indexOf(t)) {
                        val from = tiles.indexOf(t)
                        val before = tiles.associateWith { Pair(it.left, it.top) }
                        tiles.removeAt(from); tiles.add(to, t)
                        val cw = width / cols()
                        tiles.forEachIndexed { i, v -> if (v !== t) v.layout((i % cols()) * cw, (i / cols()) * cellH, (i % cols() + 1) * cw, (i / cols() + 1) * cellH) }
                        for (v in tiles) if (v !== t) { val (ox, oy) = before[v] ?: continue
                            if (ox != v.left || oy != v.top) { v.translationX = (ox - v.left).toFloat(); v.translationY = (oy - v.top).toFloat(); v.animate().translationX(0f).translationY(0f).setDuration(200).start() } }
                        // the dragged tile keeps following the finger from its new slot
                        t.layout((tiles.indexOf(t) % cols()) * cw, (tiles.indexOf(t) / cols()) * cellH, (tiles.indexOf(t) % cols() + 1) * cw, (tiles.indexOf(t) / cols() + 1) * cellH)
                        t.translationX = e.x - offX - t.left; t.translationY = e.y - offY - t.top
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragTile = null
                    t.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(180).withEndAction { t.translationZ = 0f }.start()
                    // write the new order back into the folder: this page's slice of the list
                    val base = pageIndexOf(this) * PAGE
                    for ((i, v) in tiles.withIndex()) v.app?.let { a -> if (base + i < apps.size) apps[base + i] = a }
                    save(); rebuildPages(keepPage = true)
                }
            }
            return true
        }
    }

    private val PAGE = 9
    private fun pageIndexOf(p: FolderPage): Int { for (i in 0 until grid.pageCount) if (grid.pageAt(i) === p) return i; return 0 }
    private fun allTiles(): List<AppTileView> = (0 until grid.pageCount).flatMap { (grid.pageAt(it) as FolderPage).tiles }

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        title.background = null
        title.setTextColor(0xFFFFFFFF.toInt()); title.textSize = 20f; title.typeface = com.liquidos.launcher.ui.Fonts.bold
        title.gravity = Gravity.CENTER; title.isSingleLine = true
        title.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        title.setShadowLayer(dp(2f), 0f, dp(1f), 0x40000000)
        title.setOnEditorActionListener { _, _, _ -> hideIme(); save(); true }
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panel.cornerRadius = host.profile.folderPanelCorner
        addView(panel, LayoutParams(0, 0))
        val pad = (host.profile.screenW * 0.04f).toInt()
        panel.setPadding(pad, pad, pad, pad)
        panel.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        grid.listener = object : HomePagerView.Listener {
            override fun onPageScrolled(position: Float) { dotsView.pos = position; panel.invalidateGlass() }
            override fun onPageSelected(page: Int) { Haptics.tick(grid) }
            override fun onOverscrollPastEnd() {}
            override fun shouldBlockIntercept(x: Float, y: Float) = false
            override fun onEmptyTap() {}
            override fun onEmptyLongPress() {}
        }
        addView(dotsView, LayoutParams(0, 0)); dotsView.visibility = View.GONE
    }

    fun showFolder(f: FolderItem, from: Rect, changed: () -> Unit) {
        folder = f; editable = true; onChanged = changed
        apps = ArrayList(f.apps.mapNotNull { AppRepository.get(it) })
        title.setText(f.name); title.isEnabled = true
        start(from)
    }

    fun showCategory(name: String, list: List<AppInfo>, from: Rect) {
        folder = null; editable = false; onChanged = null
        apps = ArrayList(list)
        title.setText(name); title.isEnabled = false
        start(from)
    }

    private fun start(from: Rect) {
        source = Rect(from)
        setJiggle(false)
        layoutPanel()
        open()
    }

    private fun layoutPanel() {
        val w = host.profile.screenW; val h = host.profile.screenH
        val pw = (w * 0.8f).toInt()
        val pad = (w * 0.04f).toInt()
        val cell = (pw - 2 * pad) / 3f
        val rows = ((apps.size.coerceAtMost(PAGE) + 2) / 3).coerceIn(1, 3).let { if (apps.size > PAGE) 3 else it }
        val ph = ((cell * 1.15f * rows) + 2 * pad).toInt().coerceAtLeast(pw / 2)
        val pageCount = ((apps.size + PAGE - 1) / PAGE).coerceAtLeast(1)
        (panel.layoutParams as LayoutParams).apply { width = pw; height = ph; gravity = Gravity.CENTER }
        (title.layoutParams as LayoutParams).apply { gravity = Gravity.TOP; topMargin = (h - ph) / 2 - (w * 0.17f).toInt() }
        (dotsView.layoutParams as LayoutParams).apply { width = (w * 0.2f).toInt(); height = (w * 0.016f).toInt().coerceAtLeast(4); gravity = Gravity.TOP or Gravity.START
            leftMargin = (w - width) / 2; topMargin = (h + ph) / 2 + (w * 0.04f).toInt() }
        dotsView.count = pageCount; dotsView.visibility = if (pageCount > 1) View.VISIBLE else View.GONE
        cellH = (cell * 1.15f).toInt()
        rebuildPages(keepPage = false)
        panel.requestLayout()
    }

    private var cellH = 120

    /** Rebuilds the 3×3 pages from [apps]. */
    private fun rebuildPages(keepPage: Boolean) {
        val keep = grid.currentPage
        grid.removeAllViews()
        val n = ((apps.size + PAGE - 1) / PAGE).coerceAtLeast(1)
        for (pg in 0 until n) {
            val page = FolderPage(context); page.cellH = cellH
            for (i in pg * PAGE until minOf(apps.size, (pg + 1) * PAGE)) page.addTile(i)
            grid.addView(page)
        }
        dotsView.count = n; dotsView.visibility = if (n > 1) View.VISIBLE else View.GONE
        grid.snapToPage(if (keepPage) keep.coerceAtMost(n - 1) else 0, animate = false)
        grid.requestLayout()
    }

    private fun FolderPage.addTile(i: Int) {
        val a = apps[i]
        val t = AppTileView(context)
        t.app = a; t.iconFraction = 0.7f; t.jiggle = jiggle
        t.badgeCount = com.liquidos.launcher.core.LauncherNotificationService.badgeCounts()[a.packageName] ?: 0
        t.setOnClickListener { if (!jiggle) { host.launch(a, t); close() } }
        t.onRemoveTap = {
            apps.remove(a)
            folder?.let { AppRepository.model.pages.last().add(AppItem(a.key)) }
            save()
            if (apps.isEmpty()) close() else layoutPanel()
        }
        tiles.add(t); addView(t)
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        title.alpha = ((c - 0.4f) / 0.6f).coerceIn(0f, 1f)
        if (panel.width == 0) return
        // expand from the source icon rect
        val sw = source.width().coerceAtLeast(1).toFloat()
        val startScale = sw / panel.width
        val s = startScale + (1f - startScale) * p
        panel.scaleX = s; panel.scaleY = s
        // morph: starts as the icon's rounded square and settles into the panel's corner radius (visual radius stays constant under the scale)
        val r = panel.width * 0.22f + (host.profile.folderPanelCorner - panel.width * 0.22f) * p.coerceIn(0f, 1f)
        if (kotlin.math.abs(panel.cornerRadius - r) > 0.5f) panel.cornerRadius = r
        val pcx = panel.left + panel.width / 2f; val pcy = panel.top + panel.height / 2f
        panel.translationX = (source.exactCenterX() - pcx) * (1f - p)
        panel.translationY = (source.exactCenterY() - pcy) * (1f - p)
        grid.alpha = ((c - 0.3f) / 0.7f).coerceIn(0f, 1f)
        dotsView.alpha = c
        // tiles bloom out of the icon: staggered scale from the panel centre
        val tl = allTiles()
        val n = tl.size
        for (i in 0 until n) {
            val v = tl[i]
            val lag = 0.35f * i / maxOf(1, n)
            val t = ((p - lag) / (1f - 0.35f)).coerceIn(0f, 1.15f)
            val k = 0.55f + 0.45f * minOf(1f, t) + 0.03f * kotlin.math.sin(minOf(1f, t) * Math.PI).toFloat()
            if (!jiggle) { v.scaleX = k; v.scaleY = k }
        }
        panel.invalidateGlass()
    }

    override fun onBackgroundTap(x: Float, y: Float) {
        if (jiggle) { setJiggle(false); return }
        close()
    }

    override fun onBackPressed(): Boolean { if (jiggle) setJiggle(false) else close(); return true }

    override fun onWillClose() { hideIme(); setJiggle(false); save() }

    private fun hideIme() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        title.clearFocus()
    }

    private fun save() {
        val f = folder ?: return
        f.name = title.text.toString().ifBlank { "Folder" }
        f.apps.clear(); f.apps.addAll(apps.map { it.key })
        if (f.apps.size <= 1) {
            // a folder with one app dissolves back into the app (iOS)
            AppRepository.model.locate(f.id)?.let { (list, i) -> if (f.apps.isEmpty()) list.removeAt(i) else list[i] = AppItem(f.apps[0]) }
            folder = null
        }
        AppRepository.commit()
        onChanged?.invoke()
    }

    private fun setJiggle(on: Boolean) {
        if (!editable && on) return
        jiggle = on
        jiggleAnim?.cancel(); jiggleAnim = null
        if (on) {
            jiggleAnim = ValueAnimator.ofFloat(0f, 1000f).apply {
                duration = 1_000_000L; repeatCount = ValueAnimator.INFINITE
                addUpdateListener { a ->
                    val t = a.currentPlayTime / 1000.0
                    allTiles().forEachIndexed { i, v -> v.rotation = (2.2 * sin(t * 2 * Math.PI / 0.26 + i * 1.7)).toFloat() }
                }
                start()
            }
        }
        allTiles().forEach { it.jiggle = on }
    }
}
