package com.liquidos.launcher.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.invalidateGlass

/**
 * App Switcher (swipe up and hold on the home indicator). Android 9 doesn't let a launcher read
 * other apps' task snapshots without system permissions, so cards show the app's glass tile;
 * the list is the launcher's own launch history. Swipe a card up to remove it.
 */
class AppSwitcherOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.NONE
    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.4f }
    private val cards = RecyclerView(context)
    private val empty = TextView(context)
    private val adapter = CardAdapter()

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cards.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        cards.adapter = adapter
        cards.clipToPadding = false
        cards.overScrollMode = View.OVER_SCROLL_NEVER
        LinearSnapHelper().attachToRecyclerView(cards)
        cards.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { rv.invalidateGlass(); scaleCards() }
        })
        addView(cards, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.UP) {
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {
                val pos = vh.bindingAdapterPosition
                adapter.items.getOrNull(pos)?.let { AppRepository.removeRecent(it.key) }
                adapter.items = AppRepository.recentApps(); adapter.notifyItemRemoved(pos)
                if (adapter.items.isEmpty()) close()
            }
            override fun onChildDraw(c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, s: Int, a: Boolean) {
                super.onChildDraw(c, rv, vh, dX, dY, s, a); vh.itemView.invalidateGlass()
            }
        }).attachToRecyclerView(cards)
        empty.text = "No Recent Apps"; empty.setTextColor(0xB3FFFFFF.toInt()); empty.textSize = 14f; empty.gravity = Gravity.CENTER
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = (w * 0.2f).toInt()
        cards.setPadding(side, (h * 0.16f).toInt(), side, (h * 0.16f).toInt())
    }

    override fun onWillOpen() {
        adapter.items = AppRepository.recentApps()
        adapter.notifyDataSetChanged()
        empty.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
        cards.scrollToPosition(0)
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        cards.alpha = c
        val s = 0.85f + 0.15f * c
        cards.scaleX = s; cards.scaleY = s
    }

    override fun onBackgroundTap(x: Float, y: Float) = close()

    private fun scaleCards() {
        val mid = width / 2f
        for (i in 0 until cards.childCount) {
            val v = cards.getChildAt(i)
            val d = kotlin.math.abs((v.left + v.right) / 2f - mid) / width
            val s = 1f - (d * 0.18f).coerceAtMost(0.15f)
            v.scaleX = s; v.scaleY = s
        }
    }

    private inner class CardAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<AppInfo> = emptyList()
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val card = CardView(parent.context)
            card.layoutParams = RecyclerView.LayoutParams((parent.width * 0.6f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                leftMargin = (parent.width * 0.02f).toInt(); rightMargin = leftMargin
            }
            return object : RecyclerView.ViewHolder(card) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            val a = items[pos]
            val card = h.itemView as CardView
            card.app = a
            card.setOnClickListener { host.launch(a, card); closeImmediately() }
        }
    }

    private class CardView(ctx: Context) : LiquidGlassView(ctx) {
        var app: AppInfo? = null
            set(v) { field = v; invalidate() }
        private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = Fonts.medium }
        private val m = Matrix()
        init { cornerRadius = dp(26f); isClickable = true; glassStyle = STYLE_LIGHT }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val a = app ?: return
            val small = width * 0.14f
            m.setScale(small / a.icon.width, small / a.icon.height); m.postTranslate(width * 0.06f, -small * 1.25f + 0f)
            // header icon + name above the card (iOS style)
            val big = width * 0.42f
            m.setScale(big / a.icon.width, big / a.icon.height); m.postTranslate((width - big) / 2, (height - big) / 2 - big * 0.2f)
            canvas.drawBitmap(a.icon, m, ip)
            tp.textSize = width * 0.075f; tp.textAlign = Paint.Align.CENTER
            canvas.drawText(a.label, width / 2f, (height + big) / 2 + tp.textSize * 0.6f, tp)
        }
    }
}
