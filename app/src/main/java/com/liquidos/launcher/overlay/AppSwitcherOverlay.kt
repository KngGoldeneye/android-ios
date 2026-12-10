package com.liquidos.launcher.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.dpi
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.SwitcherSnapshots
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.invalidateGlass

/**
 * App Switcher (swipe up and hold on the home indicator). Android 9 doesn't let a launcher read
 * other apps' task snapshots without system permissions, so each card shows the last picture the
 * launcher took of its *own* screen when that app was opened ([SwitcherSnapshots]), falling back to
 * the app's icon when there is none yet. The list is the launcher's own launch history. Swipe a card
 * up to remove it.
 *
 * Card size follows the window's aspect ratio (so the thumbnail is not stretched) rather than fixed
 * fractions, which keeps it right from a 3" 480x854 phone to a tall modern phone or a tablet.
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
        // "Clear All": a round glass trash button at the bottom
        val clearAll = com.liquidos.launcher.ui.CcButton(context, Glyphs.G.TRASH).apply { circle = true; glyphScale = 0.46f }
        clearAll.setOnClickListener { AppRepository.clearRecents(); close() }
        val cs = dpi(38f)
        addView(clearAll, FrameLayout.LayoutParams(cs, cs, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dpi(28f) })
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val vPad = (h * 0.14f).toInt()
        cardW = cardWidth(w, h - 2 * vPad)
        val side = ((w - cardW) / 2f).toInt().coerceAtLeast(0)
        cards.setPadding(side, vPad, side, vPad)
        adapter.notifyDataSetChanged()
    }

    private var cardW = 0

    /** Width of a card whose thumbnail area has the window's aspect ratio (see [CardView] proportions). */
    private fun cardWidth(w: Int, cardH: Int): Int {
        val a = w.toFloat() / (cardH / 0.72f)               // window aspect (cards are 72% of the height)
        val cw = a * cardH / (CardView.THUMB_W + CardView.THUMB_PAD_H * a)
        return cw.coerceIn(w * 0.4f, w * 0.72f).toInt()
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
            card.layoutParams = RecyclerView.LayoutParams(cardW, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                leftMargin = (parent.width * 0.02f).toInt(); rightMargin = leftMargin
            }
            return object : RecyclerView.ViewHolder(card) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            val a = items[pos]
            val card = h.itemView as CardView
            (card.layoutParams as RecyclerView.LayoutParams).width = cardW
            card.app = a
            card.setOnClickListener { host.launch(a, card); closeImmediately() }
        }
    }

    private class CardView(ctx: Context) : LiquidGlassView(ctx) {
        companion object {
            // Proportions as fractions of the card width.
            const val PAD = 0.04f
            const val HEADER = 0.2f
            /** Thumbnail width = card width * THUMB_W; its height = card height - (HEADER + PAD) * card width. */
            const val THUMB_W = 1f - 2 * PAD
            const val THUMB_PAD_H = HEADER + PAD
        }

        var app: AppInfo? = null
            set(v) { field = v; thumb = null; invalidate() }
        private var thumb: android.graphics.Bitmap? = null
        private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = Fonts.medium }
        private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }
        private val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x12000000 }
        private val m = Matrix()
        private val rect = RectF()
        private val clip = Path()
        init { isClickable = true; glassStyle = STYLE_LIGHT; cornerRadius = dp(26f) }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            cornerRadius = w * 0.09f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val a = app ?: return
            val w = width.toFloat(); val h = height.toFloat()
            val pad = w * PAD; val header = w * HEADER

            // Header: app icon and name (iOS style), above the picture.
            val icon = header * 0.62f
            m.setScale(icon / a.icon.width, icon / a.icon.height); m.postTranslate(pad * 1.5f, (header - icon) / 2f + pad * 0.3f)
            canvas.drawBitmap(a.icon, m, ip)
            tp.textSize = header * 0.3f
            val tx = pad * 1.5f + icon + pad
            canvas.drawText(TextUtils.ellipsize(a.label, tp, w - tx - pad * 1.5f, TextUtils.TruncateAt.END).toString(),
                tx, header / 2f + tp.textSize * 0.35f + pad * 0.3f, tp)

            // Body: the launcher screen seen when the app was opened, else the app icon on a dark tile.
            rect.set(pad, header, w - pad, h - pad)
            val r = (cornerRadius - pad).coerceAtLeast(w * 0.02f)
            val t = thumb ?: SwitcherSnapshots.get(a.key) { thumb = null; invalidate() }?.also { thumb = it }
            if (t == null) {
                canvas.drawRoundRect(rect, r, r, body)
                val big = rect.width() * 0.42f
                m.setScale(big / a.icon.width, big / a.icon.height)
                m.postTranslate(rect.centerX() - big / 2f, rect.centerY() - big / 2f)
                canvas.drawBitmap(a.icon, m, ip)
            } else {
                clip.reset(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
                canvas.save(); canvas.clipPath(clip)
                val s = maxOf(rect.width() / t.width, rect.height() / t.height)   // centre-crop, never stretch
                m.setScale(s, s)
                m.postTranslate(rect.left + (rect.width() - t.width * s) / 2f, rect.top + (rect.height() - t.height * s) / 2f)
                canvas.drawBitmap(t, m, ip)
                canvas.drawRect(rect, scrim)
                canvas.restore()
            }
        }
    }
}
