package com.liquidos.launcher.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.liquidos.launcher.R
import com.liquidos.launcher.core.AppCategory
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.GlyphDrawable
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import com.liquidos.launcher.ui.invalidateGlass
import java.util.Locale

/**
 * iOS App Library: auto-grouped Liquid Glass category pods (3 large icons + a four-quadrant mini-grid
 * that expands the category) and an alphabetical A–Z list behind the search field.
 */
class AppLibraryOverlay(context: Context, host: OverlayHost, private val folders: () -> FolderOverlay) :
    SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.RIGHT
    override val dismissDistance: Float get() = width * 0.45f

    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.18f }
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val searchField = LiquidGlassView(context)
    private val input = EditText(context)
    private val cancel = TextView(context)
    private val pods = RecyclerView(context)
    private val list = RecyclerView(context)
    private val podAdapter = PodAdapter()
    private val listAdapter = ListAdapter()

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val pr = host.profile
        val W = pr.screenW.toFloat()
        // reference (750px wide): search pill x 56-694, y 62-155; the first tile row starts at y 197
        val side = (W * 0.0753f).toInt()
        column.setPadding(side, (W * 0.0827f).toInt(), side, 0)

        searchField.cornerRadius = W * 0.2f
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding((W * 0.03f).toInt(), 0, (W * 0.03f).toInt(), 0) }
        input.background = null
        input.typeface = Fonts.regular
        input.setHintTextColor(0xE6FFFFFF.toInt()); input.setTextColor(0xFFFFFFFF.toInt())
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, W * 0.0475f)
        input.isSingleLine = true; input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        input.setPadding(0, 0, 0, 0)
        styleField(false)
        input.setOnFocusChangeListener { _, f -> if (f) showList(true) }
        input.setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = listAdapter.filter(s?.toString().orEmpty())
        })
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        row.addView(com.liquidos.launcher.ui.ClearButtonView(context, input, 0x99FFFFFF.toInt()), LinearLayout.LayoutParams((W * 0.045f).toInt(), (W * 0.045f).toInt()))
        searchField.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val searchRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        searchRow.addView(searchField, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        cancel.text = "Cancel"; cancel.textSize = 14f; cancel.setTextColor(0xFFFFFFFF.toInt()); cancel.typeface = Fonts.medium
        cancel.setPadding(dpi(12f), 0, dpi(2f), 0); cancel.gravity = Gravity.CENTER_VERTICAL; cancel.visibility = View.GONE
        cancel.setOnClickListener { showList(false) }
        searchRow.addView(cancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        column.addView(searchRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (W * 0.124f).toInt()))

        pods.layoutManager = GridLayoutManager(context, 2)
        pods.adapter = podAdapter
        pods.overScrollMode = View.OVER_SCROLL_NEVER
        pods.clipToPadding = false
        pods.setPadding(0, 0, 0, dpi(24f))
        pods.addOnScrollListener(object : RecyclerView.OnScrollListener() { override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = rv.invalidateGlass() })
        column.addView(pods, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = (W * 0.056f).toInt() })

        list.layoutManager = LinearLayoutManager(context)
        list.adapter = listAdapter
        list.visibility = View.GONE
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) { if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard() }
        })
        column.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** At rest the magnifier and "App Library" sit centred as one group (a span inside the hint); while searching the magnifier moves to the left edge. */
    private fun styleField(editing: Boolean) {
        val W = host.profile.screenW.toFloat()
        val sz = (W * 0.048f).toInt()
        val icon = GlyphDrawable(Glyphs.G.SEARCH, 0xE6FFFFFF.toInt(), sz).apply { setBounds(0, 0, sz, sz) }
        if (editing) {
            input.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            input.hint = context.getString(R.string.app_library)
            input.setCompoundDrawables(icon, null, null, null)
            input.compoundDrawablePadding = (W * 0.0147f).toInt()
        } else {
            input.gravity = Gravity.CENTER
            input.setCompoundDrawables(null, null, null, null)
            val sp = android.text.SpannableString("\uFFFC " + context.getString(R.string.app_library))
            sp.setSpan(android.text.style.ImageSpan(icon, android.text.style.ImageSpan.ALIGN_BOTTOM), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            input.hint = sp
        }
    }

    private fun showList(on: Boolean) {
        styleField(on)
        list.visibility = if (on) View.VISIBLE else View.GONE
        pods.visibility = if (on) View.GONE else View.VISIBLE
        cancel.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) {
            input.setText(""); input.clearFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        } else listAdapter.filter(input.text.toString())
    }

    private fun hideKeyboard() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        column.translationX = (1f - p) * width
        column.alpha = 0.3f + 0.7f * c
    }

    override fun onWillOpen() { podAdapter.rebuild(); showList(false) }

    override fun onBackPressed(): Boolean { if (list.visibility == View.VISIBLE) showList(false) else close(); return true }

    override fun onBackgroundTap(x: Float, y: Float) { if (list.visibility == View.VISIBLE) showList(false) else close() }

    override fun onWillClose() { hideKeyboard(); showList(false) }
    override fun onClosed() { hideKeyboard(); showList(false) }

    override fun canStartDismiss(x: Float, y: Float) = true

    // ------------------------------------------------------------------ pods
    class Pod(val title: String, val apps: List<AppInfo>)

    private inner class PodAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var data: List<Pod> = emptyList()
        fun rebuild() {
            val visible = AppRepository.visibleApps()
            val out = ArrayList<Pod>()
            out.add(Pod(AppCategory.SUGGESTIONS.title, AppRepository.suggestedApps(4)))
            out.add(Pod(AppCategory.RECENT.title, visible.sortedByDescending { it.installTime }.take(8)))
            for (cat in listOf(AppCategory.UTILITIES, AppCategory.ENTERTAINMENT, AppCategory.SOCIAL, AppCategory.TOOLS, AppCategory.GAMES)) {
                val apps = visible.filter { it.category == cat }
                if (apps.isNotEmpty()) out.add(Pod(cat.title, apps))
            }
            data = out.filter { it.apps.isNotEmpty() }
            notifyDataSetChanged()
        }
        override fun getItemCount() = data.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = PodView(parent.context)
            // row pitch 344px of 750: a 290px tile plus its label
            v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (host.profile.screenW * 0.4587f).toInt())
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) { (h.itemView as PodView).apply { rightColumn = pos % 2 == 1; pod = data[pos] } }
    }

    /** One category pod: glass square, 2x2 quadrants, label underneath (all proportions measured on the 750px reference). */
    private inner class PodView(ctx: Context) : View(ctx), com.liquidos.launcher.ui.GlassSampler {
        var pod: Pod? = null
            set(v) { field = v; invalidate() }
        /** The left tile hugs the left padding and the right tile the right one, leaving a 54px gutter between them. */
        var rightColumn = false
        private val glass = com.liquidos.launcher.ui.GlassPainter(this)
        private val path = android.graphics.Path()
        private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEBFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Fonts.medium }
        private val m = Matrix()
        private fun box(): Float = minOf(width.toFloat(), host.profile.screenW * 0.388f)
        private fun boxLeft(): Float = if (rightColumn) width - box() else 0f

        override fun onDraw(c: Canvas) {
            val p = pod ?: return
            val s = box(); val l = boxLeft(); val t = 0f
            val r = s * 0.185f
            path.reset(); path.addRoundRect(l, t, l + s, t + s, r, r, android.graphics.Path.Direction.CW)
            glass.draw(c, path, s)
            val pad = s * 0.0687f; val q = s * 0.392f; val gap = s * 0.086f
            val big = if (p.apps.size > 4) 3 else p.apps.size.coerceAtMost(4)
            for (i in 0 until big) drawIcon(c, p.apps[i], l + pad + (i % 2) * (q + gap), t + pad + (i / 2) * (q + gap), q)
            if (p.apps.size > 4) {
                // fourth slot: a 2x2 cluster of 44px minis (0.386 of a slot) with an 11px gap, centred in the slot
                val qx = l + pad + q + gap; val qy = t + pad + q + gap
                val mq = q * 0.386f; val mg = q * 0.096f; val off = (q - (mq * 2 + mg)) / 2f
                for (i in 0 until minOf(4, p.apps.size - 3)) drawIcon(c, p.apps[3 + i], qx + off + (i % 2) * (mq + mg), qy + off + (i / 2) * (mq + mg), mq)
            }
            tp.textSize = host.profile.screenW * 0.0313f
            c.drawText(p.title, l + s / 2f, t + s + host.profile.screenW * 0.044f, tp)
        }

        private fun drawIcon(c: Canvas, a: AppInfo, x: Float, y: Float, size: Float) {
            m.setScale(size / a.icon.width, size / a.icon.height); m.postTranslate(x, y)
            c.drawBitmap(a.icon, m, ip)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val p = pod ?: return true
                val s = box(); val l = boxLeft(); val t = 0f
                val col = if (e.x < l + s / 2) 0 else 1; val row = if (e.y < t + s / 2) 0 else 1
                val idx = row * 2 + col
                Haptics.tick(this)
                if (idx == 3 && p.apps.size > 4) {
                    val loc = IntArray(2); getLocationOnScreen(loc)
                    folders().showCategory(p.title, p.apps, Rect(loc[0] + l.toInt(), loc[1] + t.toInt(), loc[0] + (l + s).toInt(), loc[1] + (t + s).toInt()))
                } else p.apps.getOrNull(idx)?.let { host.launch(it, this); close() }
            }
            return true
        }
    }

    // ------------------------------------------------------------------ A–Z list
    private inner class ListAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Any> = emptyList()
        fun filter(q: String) {
            val query = q.trim().lowercase(Locale.getDefault())
            val apps = AppRepository.visibleApps().filter { query.isEmpty() || it.label.lowercase(Locale.getDefault()).contains(query) }
            val out = ArrayList<Any>()
            var last = ""
            for (a in apps) {
                val first = a.label.take(1).uppercase(Locale.getDefault()).let { if (it.isEmpty() || !it[0].isLetter()) "#" else it }
                if (first != last) { out.add(first); last = first }
                out.add(a)
            }
            rows = out; notifyDataSetChanged()
        }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return object : RecyclerView.ViewHolder(inf.inflate(if (viewType == 0) R.layout.item_section_header else R.layout.item_app_row, parent, false)) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            val r = rows[pos]
            if (r is String) { (h.itemView as TextView).text = r; return }
            val a = r as AppInfo
            h.itemView.findViewById<ImageView>(R.id.row_icon).setImageBitmap(a.icon)
            h.itemView.findViewById<TextView>(R.id.row_title).text = a.label
            h.itemView.findViewById<TextView>(R.id.row_subtitle).text = ""
            h.itemView.setOnClickListener { host.launch(a, h.itemView); close() }
            h.itemView.setOnLongClickListener {
                Haptics.heavy(it); AppRepository.addToHome(a.key)
                android.widget.Toast.makeText(context, "Added ${a.label} to Home Screen", android.widget.Toast.LENGTH_SHORT).show(); true
            }
        }
    }
}
