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
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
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
import java.util.Collections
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
    private val grid = RecyclerView(context)
    private val adapter = TileAdapter()
    private var folder: FolderItem? = null
    private var apps = ArrayList<AppInfo>()
    private var source = Rect()
    private var editable = true
    private var jiggle = false
    private var jiggleAnim: ValueAnimator? = null
    private var onChanged: (() -> Unit)? = null

    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
        override fun isLongPressDragEnabled() = editable
        override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder): Boolean {
            val from = a.bindingAdapterPosition; val to = b.bindingAdapterPosition
            if (from < 0 || to < 0) return false
            Collections.swap(apps, from, to); adapter.notifyItemMoved(from, to); return true
        }
        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(vh, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) { Haptics.heavy(grid); setJiggle(true); vh?.itemView?.scaleX = 1.12f; vh?.itemView?.scaleY = 1.12f }
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh); vh.itemView.scaleX = 1f; vh.itemView.scaleY = 1f; save()
        }
    })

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
        grid.layoutManager = GridLayoutManager(context, 3)
        grid.adapter = adapter
        grid.overScrollMode = View.OVER_SCROLL_NEVER
        val pad = (host.profile.screenW * 0.04f).toInt()
        grid.setPadding(pad, pad, pad, pad); grid.clipToPadding = false
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() { override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = panel.invalidate() })
        panel.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        touchHelper.attachToRecyclerView(grid)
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
        adapter.notifyDataSetChanged()
        layoutPanel()
        open()
    }

    private fun layoutPanel() {
        val w = host.profile.screenW; val h = host.profile.screenH
        val pw = (w * 0.8f).toInt()
        val cell = (pw - (w * 0.08f)) / 3f
        val rows = ((apps.size + 2) / 3).coerceIn(1, 4)
        val ph = (cell * 1.15f * rows + w * 0.08f).toInt().coerceAtLeast(pw / 2)
        (panel.layoutParams as LayoutParams).apply { width = pw; height = minOf(ph, (h * 0.6f).toInt()); gravity = Gravity.CENTER }
        (title.layoutParams as LayoutParams).apply { gravity = Gravity.TOP; topMargin = (h - minOf(ph, (h * 0.6f).toInt())) / 2 - (w * 0.17f).toInt() }
        adapter.cellH = (cell * 1.15f).toInt()
        panel.requestLayout()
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
        // tiles bloom out of the icon: staggered scale from the panel centre
        val n = grid.childCount
        for (i in 0 until n) {
            val v = grid.getChildAt(i)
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
                    for (i in 0 until grid.childCount) {
                        val v = grid.getChildAt(i)
                        v.rotation = (2.2 * sin(t * 2 * Math.PI / 0.26 + i * 1.7)).toFloat()
                    }
                }
                start()
            }
        }
        for (i in 0 until grid.childCount) (grid.getChildAt(i) as? AppTileView)?.jiggle = on
    }

    private inner class TileAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var cellH = 120
        override fun getItemCount() = apps.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(AppTileView(parent.context).apply { layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH) }) {}
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            val t = h.itemView as AppTileView
            t.layoutParams.height = cellH
            val a = apps[pos]
            t.app = a
            t.badgeCount = com.liquidos.launcher.core.LauncherNotificationService.badgeCounts()[a.packageName] ?: 0
            t.iconFraction = 0.7f
            t.jiggle = jiggle
            t.setOnClickListener { if (!jiggle) { host.launch(a, t); close() } }
            t.onRemoveTap = {
                val idx = apps.indexOf(a)
                if (idx >= 0) {
                    apps.removeAt(idx); adapter.notifyItemRemoved(idx)
                    folder?.let { AppRepository.model.pages.last().add(AppItem(a.key)) }
                    save()
                    if (apps.isEmpty()) close()
                }
            }
        }
    }
}
