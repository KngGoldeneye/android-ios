package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.core.AppItem
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.FolderItem
import com.liquidos.launcher.core.HomeItem
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.core.WidgetType
import com.liquidos.launcher.overlay.ActionSheetOverlay
import com.liquidos.launcher.overlay.FolderOverlay
import com.liquidos.launcher.overlay.OverlayHost
import com.liquidos.launcher.ui.widgets.WidgetConfig
import com.liquidos.launcher.ui.widgets.WidgetHostView
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Home-screen behaviour: launching, jiggle mode (staggered ±2.2° sine wobble), "–" removal,
 * drag-and-drop reordering across pages and the dock, drag-to-merge folders, widget gallery.
 */
class HomeScreenController(
    private val host: OverlayHost,
    private val pager: HomePagerView,
    private val dockGlass: View,
    private val dock: IconGridLayout,
    private val dragLayer: FrameLayout,
    private val indicator: PageIndicatorView,
    private val jiggleBar: View,
    private val folders: () -> FolderOverlay,
    private val sheet: () -> ActionSheetOverlay,
    private val openAppLibrary: () -> Unit
) : IconView.Callback, WidgetHostView.Callback, HomePagerView.Listener, AppRepository.Listener {

    lateinit var adapter: HomePagerAdapter
    var jiggling = false; private set
    /** The edit-mode wobble pauses while the launcher is not on screen. */
    fun setBackground(bg: Boolean) { jiggleAnim?.let { if (bg) it.pause() else if (it.isPaused) it.resume() } }
    private var jiggleAnim: ValueAnimator? = null
    private val main = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- drag state
    private var dragId: String? = null
    private var floating: ImageView? = null
    private var offX = 0f; private var offY = 0f
    private var mergeCandidate: String? = null
    private var mergeTarget: String? = null
    private var pendingReorder: Runnable? = null
    private var edgeFlip: Runnable? = null
    private val tmpLoc = IntArray(2)
    val isDragging: Boolean get() = dragId != null
    /** Called when jiggle mode starts/stops (the status bar hides so "+" and "Done" can sit in its place). */
    var onJiggleChanged: ((Boolean) -> Unit)? = null
    private var sinkDriven = false

    private val mergeArm = Runnable {
        mergeTarget = mergeCandidate
        (mergeTarget?.let { adapter.findView(it) } as? IconView)?.mergeHighlight = true
        floating?.spring(DynamicAnimation.SCALE_X, 0.9f, Springs.DROP); floating?.spring(DynamicAnimation.SCALE_Y, 0.9f, Springs.DROP)
        Haptics.tick(pager)
    }

    // ================================================================ repository
    override fun onAppsLoaded() { adapter.refreshAll() }

    override fun onLayoutChanged() {
        if (isDragging) return
        adapter.bind(AppRepository.model, animate = true)
        adapter.refreshAll()
        indicator.pageCount = adapter.pageCount
        indicator.position = pager.currentPage.toFloat()
        if (jiggling) applyJiggleFlags()
    }

    // ================================================================ icons
    override fun isJiggling() = jiggling

    override fun onIconClick(v: IconView) {
        when (val item = v.item) {
            is AppItem -> if (!jiggling) AppRepository.get(item.key)?.let { host.launch(it, v) }
            is FolderItem -> folders().showFolder(item, iconRect(v)) { adapter.refreshAll() }
            else -> {}
        }
    }

    override fun onIconLongPress(v: IconView, rawX: Float, rawY: Float) { if (!jiggling) enterJiggle() }

    override fun onIconRemove(v: IconView) {
        when (val item = v.item) {
            is AppItem -> {
                val app = AppRepository.get(item.key) ?: return
                sheet().show("Remove “${app.label}”?", listOfNotNull(
                    if (!app.isSystem) ActionSheetOverlay.Action("Delete App", true) { AppRepository.uninstall(pager.context, app) } else null,
                    ActionSheetOverlay.Action("Remove from Home Screen") { removeItem(item) },
                    ActionSheetOverlay.Action("Share App") { sheet().share("https://play.google.com/store/apps/details?id=${app.packageName}", app.label) },
                    ActionSheetOverlay.Action("App Info") { AppRepository.openAppInfo(pager.context, app) }
                ))
            }
            is FolderItem -> sheet().show("Remove “${item.name}”?", listOf(
                ActionSheetOverlay.Action("Remove Folder", true) { removeItem(item) }
            ))
            else -> {}
        }
    }

    private fun removeItem(item: HomeItem) {
        AppRepository.model.locate(item.id)?.let { (list, i) -> list.removeAt(i) }
        AppRepository.commit()
    }

    // ================================================================ widgets
    override fun onWidgetLongPress(host: WidgetHostView) {
        if (jiggling) return
        // iOS: long-press a widget for its menu
        val t = host.item.type
        sheet().show(t.title, listOfNotNull(
            if (WidgetConfig.schema(t).isNotEmpty() || WidgetConfig.textOption(t).isNotEmpty()) ActionSheetOverlay.Action("Edit Widget") { showWidgetEdit(host.item) } else null,
            ActionSheetOverlay.Action("Edit Home Screen") { enterJiggle() },
            ActionSheetOverlay.Action("Remove Widget", true) { removeItem(host.item) }
        ))
    }
    override fun onWidgetEdit(host: WidgetHostView) = showWidgetEdit(host.item)

    /** Each row shows an option and its current value; tapping it steps to the next value and re-opens the sheet. */
    fun showWidgetEdit(item: WidgetItem) {
        val schema = WidgetConfig.schema(item.type)
        val texts = WidgetConfig.textOption(item.type)
        if (schema.isEmpty() && texts.isEmpty()) return
        val actions = schema.map { o ->
            ActionSheetOverlay.Action("${o.title}: ${o.label(item.options[o.key])}") {
                WidgetConfig.cycle(item, o)
                AppRepository.commit()
                showWidgetEdit(item)
            }
        } + texts.map { t ->
            ActionSheetOverlay.Action(t.label) {
                if (t.key == "items") {
                    // Reminders: drop the ticked ones
                    val keep = item.options["items"].orEmpty().split('\n').filter { it.startsWith("o|") }
                    if (keep.isEmpty()) item.options.remove("items") else item.options["items"] = keep.joinToString("\n")
                    AppRepository.commit()
                } else com.liquidos.launcher.core.Prompter.text(t.title, t.hint, item.options[t.key].orEmpty()) { v ->
                    if (v.isBlank()) item.options.remove(t.key) else item.options[t.key] = v.trim()
                    AppRepository.commit()
                }
            }
        }
        sheet().show("Edit “${item.type.title}”", actions)
    }
    override fun onWidgetRemove(host: WidgetHostView) {
        sheet().show("Remove “${host.item.type.title}” widget?", listOf(
            ActionSheetOverlay.Action("Remove Widget", true) { removeItem(host.item) }
        ))
    }

    fun showWidgetGallery() {
        sheet().show("Add Widget", WidgetType.values().map { t ->
            ActionSheetOverlay.Action("${t.title}  (${t.spanX}×${t.spanY})") { AppRepository.addWidget(t, pager.currentPage) }
        })
    }

    // ================================================================ pager
    override fun onPageScrolled(position: Float) { indicator.position = position }
    override fun onPageSelected(page: Int) {}
    override fun onOverscrollPastEnd() { if (!jiggling) openAppLibrary() }
    override fun onEmptyTap() { if (jiggling) exitJiggle() }
    override fun onEmptyLongPress() { if (!jiggling) { Haptics.heavy(pager); enterJiggle() } }

    override fun shouldBlockIntercept(x: Float, y: Float): Boolean {
        if (isDragging) return true
        if (!jiggling) return false
        val g = adapter.pageGrid(pager.currentPage) ?: return false
        for (v in g.allViews()) if (v is IconView && x >= v.left && x <= v.right && y >= v.top && y <= v.bottom) return true
        return false
    }

    // ================================================================ jiggle
    fun enterJiggle() {
        if (jiggling) return
        jiggling = true
        adapter.jiggle = true
        applyJiggleFlags()
        onJiggleChanged?.invoke(true)
        jiggleBar.visibility = View.VISIBLE
        jiggleBar.alpha = 0f; jiggleBar.animate().alpha(1f).setDuration(180).start()
        jiggleAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_000_000L; repeatCount = ValueAnimator.INFINITE
            addUpdateListener { a ->
                val t = a.currentPlayTime / 1000.0
                var i = 0
                adapter.forEachJigglable { v ->
                    if (v.visibility == View.VISIBLE) {
                        val period = if (i % 2 == 0) 0.26 else 0.28
                        v.rotation = (2.2 * sin(t * 2 * Math.PI / period + i * 1.37)).toFloat() * (if (v is WidgetHostView) 0.45f else 1f)
                    }
                    i++
                }
            }
            start()
        }
    }

    fun exitJiggle() {
        if (!jiggling) return
        jiggling = false
        jiggleAnim?.cancel(); jiggleAnim = null
        adapter.jiggle = false
        applyJiggleFlags()
        adapter.forEachJigglable { it.rotation = 0f }
        onJiggleChanged?.invoke(false)
        jiggleBar.animate().alpha(0f).setDuration(150).withEndAction { jiggleBar.visibility = View.GONE }.start()
        AppRepository.commit()
    }

    private fun applyJiggleFlags() {
        adapter.forEachJigglable { v ->
            if (v is IconView) v.jiggle = jiggling
            if (v is WidgetHostView) v.jiggle = jiggling
        }
    }

    // ================================================================ drag & drop
    override fun onIconDragStart(v: IconView, rawX: Float, rawY: Float): Boolean {
        val item = v.item ?: return false
        if (item is WidgetItem || isDragging) return false
        if (!jiggling) enterJiggle()
        dragId = item.id
        val bmp = v.renderIconBitmap()
        val iv = ImageView(v.context)
        iv.setImageBitmap(bmp)
        dragLayer.getLocationOnScreen(tmpLoc)
        val layerX = tmpLoc[0]; val layerY = tmpLoc[1]
        v.getLocationOnScreen(tmpLoc)
        val ix = tmpLoc[0] + v.iconLeft(); val iy = tmpLoc[1] + v.iconTop()
        offX = rawX - ix; offY = rawY - iy
        dragLayer.addView(iv, FrameLayout.LayoutParams(v.iconSize, v.iconSize))
        iv.translationX = ix - layerX; iv.translationY = iy - layerY
        iv.elevation = v.dp(8f)
        iv.spring(DynamicAnimation.SCALE_X, 1.15f, Springs.LIFT); iv.spring(DynamicAnimation.SCALE_Y, 1.15f, Springs.LIFT)
        floating = iv
        adapter.hiddenId = item.id
        v.visibility = View.INVISIBLE
        v.rotation = 0f
        Haptics.heavy(v)
        // route the rest of the gesture through the root so moving between dock and pages can't cancel it
        (dragLayer.parent as? GestureRootLayout)?.let { root ->
            sinkDriven = true
            root.dragSink = { e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> onIconDragMove(e.rawX, e.rawY)
                    MotionEvent.ACTION_UP -> finishSink(e.rawX, e.rawY, false)
                    MotionEvent.ACTION_CANCEL -> finishSink(e.rawX, e.rawY, true)
                }
            }
        }
        return true
    }

    private fun finishSink(x: Float, y: Float, cancelled: Boolean) {
        (dragLayer.parent as? GestureRootLayout)?.dragSink = null
        sinkDriven = false
        finishDrag(x, y, cancelled)
    }

    override fun onIconDragMove(rawX: Float, rawY: Float) {
        val iv = floating ?: return
        dragLayer.getLocationOnScreen(tmpLoc)
        iv.translationX = rawX - offX - tmpLoc[0]
        iv.translationY = rawY - offY - tmpLoc[1]
        evaluate(rawX, rawY)
    }

    private fun evaluate(rawX: Float, rawY: Float) {
        val id = dragId ?: return
        dockGlass.getLocationOnScreen(tmpLoc)
        val inDock = rawY >= tmpLoc[1] - dockGlass.height * 0.15f
        val grid = if (inDock) dock else adapter.pageGrid(pager.currentPage) ?: return
        val pageIndex = pager.currentPage

        // edge paging
        val w = pager.width
        if (!inDock && (rawX < w * 0.06f || rawX > w * 0.94f)) {
            if (edgeFlip == null) {
                val dir = if (rawX < w * 0.5f) -1 else 1
                edgeFlip = Runnable { edgeFlip = null; flipPage(dir) }
                main.postDelayed(edgeFlip!!, 550)
            }
        } else edgeFlip?.let { main.removeCallbacks(it); edgeFlip = null }

        grid.getLocationOnScreen(tmpLoc)
        val lx = rawX - tmpLoc[0]; val ly = rawY - tmpLoc[1]
        // clamp into the grid so dragging above/below/between grids still targets the nearest cell
        val gw = grid.cols * grid.cellW; val gh = grid.cellH * grid.rows
        val cell = grid.cellAt(lx.coerceIn(grid.originX() + 1f, (grid.originX() + gw - 1).toFloat()), ly.coerceIn(1f, gh - 1f))
        if (cell == null) { clearMerge(); return }
        val occupant = grid.itemAtCell(cell.first, cell.second)?.item
        val dragged = AppRepository.model.locate(id)?.let { it.first[it.second] }
        if (occupant != null && occupant.id != id && dragged is AppItem && (occupant is AppItem || occupant is FolderItem)) {
            val ov = grid.viewFor(occupant.id) as? IconView
            if (ov != null) {
                val cx = ov.left + ov.translationX + ov.width / 2f
                val cy = ov.top + ov.translationY + ov.iconTop() + ov.iconSize / 2f
                if (hypot(lx - cx, ly - cy) < ov.iconSize * 0.36f) {
                    if (mergeCandidate != occupant.id) { clearMerge(); mergeCandidate = occupant.id; main.postDelayed(mergeArm, 300) }
                    pendingReorder?.let { main.removeCallbacks(it) }
                    return
                }
            }
        }
        clearMerge()
        val target = grid.insertionIndex(cell.first, cell.second)
        val emptyCell = occupant == null
        pendingReorder?.let { main.removeCallbacks(it) }
        pendingReorder = Runnable { reorder(inDock, pageIndex, target, emptyCell) }
        main.postDelayed(pendingReorder!!, 110)
    }

    private fun clearMerge() {
        main.removeCallbacks(mergeArm)
        mergeTarget?.let { (adapter.findView(it) as? IconView)?.mergeHighlight = false }
        if (mergeTarget != null) { floating?.spring(DynamicAnimation.SCALE_X, 1.15f, Springs.LIFT); floating?.spring(DynamicAnimation.SCALE_Y, 1.15f, Springs.LIFT) }
        mergeCandidate = null; mergeTarget = null
    }

    private fun reorder(toDock: Boolean, pageIndex: Int, targetIndex: Int, emptyCell: Boolean) {
        val id = dragId ?: return
        val model = AppRepository.model
        val (src, srcIdx) = model.locate(id) ?: return
        val dst = if (toDock) model.dock else model.pages.getOrNull(pageIndex) ?: return
        val item = src[srcIdx]
        if (toDock && item is WidgetItem) return
        // dock full: swap with the dock icon at the drop position so the dragged icon takes its place
        if (toDock && dst !== src && dst.size >= 4) {
            val at = targetIndex.coerceIn(0, dst.size - 1)
            val displaced = dst[at]
            if (displaced is WidgetItem) return
            src[srcIdx] = displaced
            dst[at] = item
            AppRepository.commit(notify = false, keepEmptyPages = true)
            adapter.bind(model, animate = true)
            applyJiggleFlags()
            return
        }
        var idx = targetIndex
        if (src === dst) {
            if (idx == srcIdx) return
            src.removeAt(srcIdx)
            if (emptyCell && idx > srcIdx) idx--
        } else src.removeAt(srcIdx)
        dst.add(idx.coerceIn(0, dst.size), item)
        AppRepository.commit(notify = false, keepEmptyPages = true)
        adapter.bind(model, animate = true)
        applyJiggleFlags()
    }

    private fun flipPage(dir: Int) {
        val id = dragId ?: return
        val model = AppRepository.model
        var target = pager.currentPage + dir
        if (target < 0) return
        if (target >= model.pages.size) {
            val cur = model.pages[pager.currentPage]
            if (cur.size <= 1 && cur.any { it.id == id }) return // no point creating another empty page
            model.pages.add(mutableListOf())
            adapter.bind(model, animate = false)
            indicator.pageCount = adapter.pageCount
            target = model.pages.size - 1
        }
        pager.snapToPage(target)
        // move the dragged item to the end of the new page
        main.postDelayed({ if (dragId == id) reorder(false, target, model.pages[target].size, true) }, 200)
    }

    override fun onIconDragEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
        // when the root owns the gesture, ignore the (cancel) the original icon view reports after it was moved
        if (sinkDriven) return
        finishDrag(rawX, rawY, cancelled)
    }

    private fun finishDrag(rawX: Float, rawY: Float, cancelled: Boolean) {
        val id = dragId ?: return
        pendingReorder?.let { main.removeCallbacks(it) }; pendingReorder = null
        edgeFlip?.let { main.removeCallbacks(it) }; edgeFlip = null
        main.removeCallbacks(mergeArm)
        var finalId = id
        val merged = mergeTarget
        if (!cancelled && merged != null) finalId = merge(id, merged) ?: id
        mergeTarget?.let { (adapter.findView(it) as? IconView)?.mergeHighlight = false }
        mergeTarget = null; mergeCandidate = null

        AppRepository.commit(notify = false)
        adapter.hiddenId = finalId
        adapter.bind(AppRepository.model, animate = true)
        indicator.pageCount = adapter.pageCount
        applyJiggleFlags()
        dragId = null

        val iv = floating ?: return
        floating = null
        pager.post {
            val target = adapter.findView(finalId) as? IconView
            if (target == null) { dragLayer.removeView(iv); adapter.hiddenId = null; return@post }
            dragLayer.getLocationOnScreen(tmpLoc); val lx = tmpLoc[0]; val ly = tmpLoc[1]
            target.getLocationOnScreen(tmpLoc)
            val tx = tmpLoc[0] + target.iconLeft() - target.translationX - lx
            val ty = tmpLoc[1] + target.iconTop() - target.translationY - ly
            val finish = {
                dragLayer.removeView(iv)
                adapter.hiddenId = null
                target.visibility = View.VISIBLE
                target.invalidate()
            }
            val scale = target.iconSize / iv.width.toFloat()
            val isMerge = finalId != id
            iv.spring(DynamicAnimation.TRANSLATION_X, tx, SpringForce.STIFFNESS_MEDIUM)
            iv.spring(DynamicAnimation.SCALE_X, if (isMerge) 0.35f else scale)
            iv.spring(DynamicAnimation.SCALE_Y, if (isMerge) 0.35f else scale)
            iv.pivotX = 0f; iv.pivotY = 0f
            iv.spring(DynamicAnimation.TRANSLATION_Y, ty + (if (isMerge) target.iconSize * 0.3f else 0f), SpringForce.STIFFNESS_MEDIUM) { finish() }
            // safety: never leave a ghost behind
            main.postDelayed({ if (iv.parent != null) finish() }, 900)
        }
    }

    /** @return id of the resulting folder */
    private fun merge(dragIdent: String, targetId: String): String? {
        val model = AppRepository.model
        val (src, si) = model.locate(dragIdent) ?: return null
        val dragged = src[si] as? AppItem ?: return null
        src.removeAt(si)
        val (tl, ti) = model.locate(targetId) ?: run { src.add(si, dragged); return null }
        return when (val t = tl[ti]) {
            is AppItem -> {
                val a = AppRepository.get(t.key); val b = AppRepository.get(dragged.key)
                val name = if (a != null && b != null && a.category == b.category) a.category.title else "Folder"
                val f = FolderItem(name = name, apps = mutableListOf(t.key, dragged.key))
                tl[ti] = f
                Haptics.confirm(pager)
                f.id
            }
            is FolderItem -> { t.apps.add(dragged.key); t.id }
            else -> { src.add(si, dragged); null }
        }
    }

    private fun iconRect(v: IconView): Rect {
        v.getLocationOnScreen(tmpLoc)
        val l = (tmpLoc[0] + v.iconLeft()).toInt(); val t = (tmpLoc[1] + v.iconTop()).toInt()
        return Rect(l, t, l + v.iconSize, t + v.iconSize)
    }
}
