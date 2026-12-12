package com.liquidos.launcher.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.core.GridFlow
import com.liquidos.launcher.core.HomeItem
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.ui.widgets.WidgetHostView

/**
 * A page of the home screen (or the dock row). Positions children with [GridFlow] and, when items
 * move, springs each view from its old cell to the new one (iOS reflow).
 */
class IconGridLayout(context: Context, val isDock: Boolean = false) : ViewGroup(context) {

    var profile: DeviceProfile? = null
    var cols = 4
    var rows = 4
    var cellW = 100
    var cellH = 120
    var centerRow = false
    var factory: ((HomeItem) -> View)? = null
    var binder: ((View, HomeItem) -> Unit)? = null

    private val views = LinkedHashMap<String, View>()
    var cells: List<GridFlow.Cell> = emptyList(); private set
    private var items: List<HomeItem> = emptyList()
    private var animateNext = false
    private val lastPos = HashMap<View, IntArray>()

    fun setItems(list: List<HomeItem>, animate: Boolean) {
        items = list.toList()
        animateNext = animate && isLaidOut
        val keep = HashSet<String>()
        for (it in items) {
            keep.add(it.id)
            val v = views[it.id] ?: factory!!.invoke(it).also { nv -> views[it.id] = nv; addView(nv) }
            binder?.invoke(v, it)
        }
        val gone = views.keys.filter { it !in keep }
        gone.forEach { id -> views.remove(id)?.let { v -> lastPos.remove(v); removeView(v) } }
        cells = GridFlow.place(items, cols, rows).first
        requestLayout()
    }

    fun viewFor(id: String): View? = views[id]
    fun allViews(): Collection<View> = views.values

    /** The cell (col,row) under a local point, or null. */
    fun cellAt(x: Float, y: Float): Pair<Int, Int>? {
        val ox = originX()
        val c = ((x - ox) / cellW).toInt(); val r = (y / cellH).toInt()
        if (x < ox || c !in 0 until cols || r !in 0 until rows || y < 0) return null
        return c to r
    }

    fun itemAtCell(c: Int, r: Int): GridFlow.Cell? = cells.firstOrNull { c >= it.x && c < it.x + it.sx && r >= it.y && r < it.y + it.sy }

    /** Index in the item list that a drop at (c,r) should take. */
    fun insertionIndex(c: Int, r: Int): Int {
        itemAtCell(c, r)?.let { cell -> return items.indexOf(cell.item) }
        // empty cell: after the last item placed before this cell in reading order
        val linear = r * cols + c
        var idx = 0
        for ((i, cell) in cells.withIndex()) if (cell.y * cols + cell.x < linear) idx = i + 1
        return idx
    }

    fun originX(): Int = if (centerRow && items.size < cols) (width - items.size * cellW) / 2 else (width - cols * cellW) / 2

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cellH * rows else MeasureSpec.getSize(heightMeasureSpec)
        for (cell in cells) {
            val v = views[cell.item.id] ?: continue
            v.measure(
                MeasureSpec.makeMeasureSpec(cell.sx * cellW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cell.sy * cellH, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val ox = originX()
        val placed = HashSet<View>()
        for (cell in cells) {
            val v = views[cell.item.id] ?: continue
            placed.add(v)
            var x = ox + cell.x * cellW
            var y = cell.y * cellH
            if (cell.item is WidgetItem) {
                // widgets get an inset so they line up with icon edges
                val inset = ((cellW - (profile?.iconSize ?: cellW)) / 2)
                // top edge level with the icons' top, bottom edge level with the last icon row's bottom (as on iOS)
                val ic = profile?.iconSize ?: cellW
                val iv = views.values.firstOrNull { it is IconView } as? IconView
                val top = if (iv == null || iv.showLabel) maxOf(0, ((cellH - ic - (iv?.labelSizePx ?: 24f) * 1.6f) / 2f).toInt()) else (cellH - ic) / 2
                v.layout(x + inset, y + top, x + cell.sx * cellW - inset, y + (cell.sy - 1) * cellH + top + ic)
            } else v.layout(x, y, x + cell.sx * cellW, y + cell.sy * cellH)
            val old = lastPos[v]
            if (animateNext && old != null && (old[0] != v.left || old[1] != v.top)) {
                v.translationX = (old[0] - v.left).toFloat() + v.translationX
                v.translationY = (old[1] - v.top).toFloat() + v.translationY
                v.spring(DynamicAnimation.TRANSLATION_X, 0f, Springs.FOLDER)
                v.spring(DynamicAnimation.TRANSLATION_Y, 0f, Springs.FOLDER)
            }
            lastPos[v] = intArrayOf(v.left, v.top)
        }
        // views that did not fit (shouldn't happen after normalize) are parked off-screen
        for (v in views.values) if (v !in placed) v.layout(-10000, 0, -10000 + 1, 1)
        animateNext = false
    }

    fun forEachJigglable(f: (View) -> Unit) { views.values.forEach { if (it is IconView || it is WidgetHostView) f(it) } }
}
