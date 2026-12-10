package com.liquidos.launcher.ui

import android.content.Context
import android.view.View
import com.liquidos.launcher.core.AppItem
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.core.FolderItem
import com.liquidos.launcher.core.HomeItem
import com.liquidos.launcher.core.HomeModel
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.ui.widgets.WidgetActions
import com.liquidos.launcher.ui.widgets.WidgetFactory
import com.liquidos.launcher.ui.widgets.WidgetHostView

/**
 * Binds [HomeModel] pages to [IconGridLayout]s inside the [HomePagerView], and the dock row.
 * Views are recycled per item id, so a re-bind after a drag only moves views (and springs them).
 */
class HomePagerAdapter(
    private val ctx: Context,
    private val pager: HomePagerView,
    private val dock: IconGridLayout,
    private val iconCallback: IconView.Callback,
    private val widgetCallback: WidgetHostView.Callback,
    private val widgetActions: WidgetActions
) {
    lateinit var profile: DeviceProfile
    /** Item currently being dragged: its view stays invisible wherever it is bound. */
    var hiddenId: String? = null
    var jiggle = false

    private val pages = ArrayList<IconGridLayout>()

    fun pageGrid(i: Int): IconGridLayout? = pages.getOrNull(i)
    val pageCount: Int get() = pages.size

    fun applyProfile(p: DeviceProfile) {
        profile = p
        pages.forEach { configure(it) }
        configureDock()
    }

    private fun configure(g: IconGridLayout) {
        g.profile = profile
        g.cols = profile.cols; g.rows = profile.rows
        g.cellW = profile.cellW; g.cellH = profile.cellH
        g.topInset = profile.iconHeadroom
        g.clipChildren = false; g.clipToPadding = false
        g.factory = ::createView
        g.binder = ::bindView
    }

    private fun configureDock() {
        dock.profile = profile
        dock.cols = 4; dock.rows = 1
        dock.cellW = profile.cellW
        dock.cellH = profile.dockH
        dock.centerRow = true
        dock.clipChildren = false
        dock.factory = ::createView
        dock.binder = ::bindView
    }

    fun bind(model: HomeModel, animate: Boolean) {
        while (pages.size < model.pages.size) {
            val g = IconGridLayout(ctx)
            configure(g)
            pages.add(g)
            pager.addView(g)
        }
        while (pages.size > model.pages.size) {
            val g = pages.removeAt(pages.lastIndex)
            pager.removeView(g)
        }
        for ((i, items) in model.pages.withIndex()) pages[i].setItems(items, animate)
        dock.setItems(model.dock, animate)
        if (pager.currentPage >= pages.size) pager.snapToPage(pages.size - 1, animate = false)
    }

    /** Refresh labels/icons/badges in place (no re-layout). */
    fun refreshAll() {
        val counts = HashMap<String, Int>()
        LauncherNotificationService.notifications.forEach { counts[it.pkg] = (counts[it.pkg] ?: 0) + 1 }
        fun refresh(v: View) {
            if (v is IconView) {
                v.refresh()
                v.badgeCount = when (val i = v.item) {
                    is AppItem -> AppRepository.get(i.key)?.let { counts[it.packageName] } ?: 0
                    is FolderItem -> i.apps.sumOf { k -> AppRepository.get(k)?.let { counts[it.packageName] } ?: 0 }
                    else -> 0
                }
            }
        }
        pages.forEach { g -> g.allViews().forEach(::refresh) }
        dock.allViews().forEach(::refresh)
    }

    fun findView(id: String): View? {
        dock.viewFor(id)?.let { return it }
        for (g in pages) g.viewFor(id)?.let { return it }
        return null
    }

    fun forEachJigglable(f: (View) -> Unit) {
        pages.forEach { it.forEachJigglable(f) }
        dock.forEachJigglable(f)
    }

    private fun createView(item: HomeItem): View = when (item) {
        is WidgetItem -> WidgetHostView(ctx, item, WidgetFactory.create(ctx, item, widgetActions)).also { it.callback = widgetCallback }
        else -> IconView(ctx).also { it.callback = iconCallback }
    }

    private fun bindView(v: View, item: HomeItem) {
        if (v is IconView) {
            val inDock = v.parent === dock || (dock.viewFor(item.id) === v)
            v.iconSize = if (inDock) profile.dockIconSize else profile.iconSize
            v.labelSizePx = profile.labelSize
            v.labelBaselinePx = profile.labelBaseline.toFloat()
            v.topInsetPx = if (inDock) 0f else profile.iconHeadroom.toFloat()
            v.showLabel = !inDock && com.liquidos.launcher.core.Prefs.showLabels
            v.item = item
            v.jiggle = jiggle
        }
        if (v is WidgetHostView) v.jiggle = jiggle
        v.visibility = if (item.id == hiddenId) View.INVISIBLE else View.VISIBLE
    }

    /** Dock icons never show labels (iOS). Call after bind. */
    fun fixDockLabels() {
        dock.allViews().forEach { if (it is IconView) { it.showLabel = false; it.iconSize = profile.dockIconSize; it.invalidate() } }
    }
}
