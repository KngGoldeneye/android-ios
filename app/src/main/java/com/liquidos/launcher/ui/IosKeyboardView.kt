package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import com.liquidos.launcher.core.Predictor
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Sounds

/**
 * iOS 27-style dark keyboard drawn on a Canvas: QWERTY / 123 / #+= / emoji pages, shift (tap = once, double-tap = caps lock),
 * backspace with auto-repeat, space, dictation, and a return key labelled "search" / "done" / "return".
 * Above the keys sits the QuickType bar: word completions, or — new in iOS 27 — a one-tap Paste chip while the clipboard
 * holds text. Auto-capitalisation and double-space-to-period follow iOS. It only produces text: [onText] gets characters,
 * [onBackspace] and [onReturn] the special keys.
 */
class IosKeyboardView(context: Context) : View(context), GlassSampler {
    var onText: (String) -> Unit = {}
    var onBackspace: () -> Unit = {}
    var onReturn: () -> Unit = {}
    /** The mic key: callers start [com.liquidos.launcher.core.Dictation] and insert the result with their own [onText]. */
    var onDictate: () -> Unit = {}
    /** Long-press on the emoji key (iOS: the globe menu): switch to Android's own keyboard. */
    var onGlobe: () -> Unit = {}
    var dictating = false
        set(v) { field = v; invalidate() }
    var returnLabel = "search"
        set(v) { field = v; invalidate() }

    private val glass = GlassPainter(this)
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private enum class Page { LETTERS, NUMBERS, SYMBOLS, EMOJI }
    private var page = Page.LETTERS
    private var shift = 0              // 0 off, 1 once, 2 caps lock
    private var lastShiftTap = 0L

    private class Key(val label: String, val r: RectF, val kind: Kind, val special: Boolean = false)
    private enum class Kind { CHAR, SHIFT, BACK, PAGE, SPACE, RETURN, EMOJI_KEY, MIC, CAT, GLOBE }
    private val keys = ArrayList<Key>()
    private var pressed: Key? = null

    // QuickType state
    private var word = ""                       // letters typed since the last space
    private var prevWord: String? = null
    private var lastWasSpace = false
    private var charBeforeSpace = ' '
    private var clip: String? = null
    private var clipSig = 0
    private var pastedSig = 0
    private var suggestions: List<String> = emptyList()
    private val sugRects = ArrayList<RectF>()
    private val chipRect = RectF()
    private var emojiCat = 0
    private var longFired = false
    private val globeLong = Runnable { longFired = true; pressed = null; onGlobe(); invalidate() }

    private val EMOJI = listOf(
        "😂😭🥺😍🥰😘😊😁😅🤣😎🤔🙄😴😡😱👍👎👏🙏💪🔥✨💯❤️💔🎉🎂🍕🍔☕🌈",
        "😀😃😄😁😆😅😂🤣😊😇🙂😉😍🥰😘😋😎🤩🥳😏😒😞😔😢😭😤😡🤯😱😴🤔🙄",
        "🐶🐱🐭🐹🐰🦊🐻🐼🐨🐯🦁🐮🐷🐸🐵🐔🐧🐦🦆🦉🐺🐴🦄🐝🦋🐢🐍🐙🐬🐳🌸🌻",
        "🍎🍊🍋🍌🍉🍇🍓🍒🥭🍍🥑🍅🥕🌽🍞🧀🍗🍔🍟🍕🌮🍣🍜🍩🍪🎂🍫🍿☕🍺🍷🥤",
        "⚽🏀🏈⚾🎾🏐🏓🎱🥊🎯🎳⛳🏹🎣🎮🎲🎸🎹🥁🎤🎧🎬🎨🏆🥇🏅🧩♟️🪁🛹🏄🚴",
        "🚗🚕🚌🚓🚑🚒🚜🏍️🚲🚂✈️🚀🛸🚁⛵🚢🏠🏢🏰🗼🗽⛰️🌋🏖️🏝️🌃🌉🎡🎢⛺🌍🗺️",
        "⌚📱💻⌨️📷🎥📺📻⏰💡🔦🔋🔌💰💳🔑🔨🔧🧲💊🧴🧻🎁📦✉️📌📎✂️🔒📚✏️",
        "❤️🧡💛💚💙💜🖤💔💯✔️❌⭕❗❓➕➖➡️⬅️⬆️⬇️🔄♻️⚠️🚫✅💲♾️🔔🎵💬💭🔥",
        "🏁🚩🎌🏴🏳️🏳️‍🌈🇺🇸🇬🇧🇨🇦🇦🇺🇩🇪🇫🇷🇪🇸🇮🇹🇯🇵🇰🇷🇨🇳🇮🇳🇧🇷🇲🇽🇷🇺🇹🇷🇸🇦🇦🇪🇪🇬🇿🇦🇳🇬🇰🇪🇳🇱🇸🇪"
    ).map { it.codePointsList().take(32) }
    private fun String.codePointsList(): List<String> {
        val out = ArrayList<String>(); var i = 0
        while (i < length) {
            var cp = codePointAt(i); var j = i + Character.charCount(cp)
            if (cp in 0x1F1E6..0x1F1FF && j < length) j += Character.charCount(codePointAt(j))      // flag = two regional indicators
            while (j < length && (codePointAt(j) == 0xFE0F || codePointAt(j) == 0x200D)) {
                val zwj = codePointAt(j) == 0x200D; j += Character.charCount(codePointAt(j))
                if (zwj && j < length) j += Character.charCount(codePointAt(j))                          // joiner pulls in the next emoji
            }
            out.add(substring(i, j)); i = j
        }
        return out
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { readClip(); invalidate() }
    private val clipboard get() = context.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager

    override fun onAttachedToWindow() { super.onAttachedToWindow(); try { clipboard.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) { }; readClip(); reset() }
    override fun onDetachedFromWindow() { try { clipboard.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) { }; super.onDetachedFromWindow() }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (hasWindowFocus) { readClip(); invalidate() } }

    private fun readClip() {
        val t = try { clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() } catch (_: Exception) { null }
        clip = t?.takeIf { it.isNotEmpty() && it.length <= 2000 }
        clipSig = clip?.hashCode() ?: 0
    }

    /** Called when the field is (re)opened: empty field, so the first letter is capital and nothing is half-typed. */
    fun reset() {
        word = ""; prevWord = null; lastWasSpace = false; page = Page.LETTERS
        shift = if (Prefs.predictiveText) 1 else 0
        updateSuggestions(); layoutKeys(); invalidate()
    }

    private fun barH() = width * 0.115f
    private val rowsLetters = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowsNumbers = listOf("1234567890", "-/:;()$&@\"", ".,?!'")
    private val rowsSymbols = listOf("[]{}#%^*+=", "_\\|~<>€£¥•", ".,?!'")

    private fun footH() = width * 0.085f
    fun desiredHeight(width: Int) = (width * 0.60f + 10 * d + width * 0.115f + width * 0.085f).toInt()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutKeys(); super.onSizeChanged(w, h, ow, oh) }

    private fun layoutKeys() {
        keys.clear()
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val top = barH()
        val pad = 4 * d; val gap = 6 * d
        val foot = footH(); val rowH = (h - top - foot - 2 * pad - 3 * gap) / 4f
        val kw = (w - 2 * pad - 9 * gap) / 10f
        if (page == Page.EMOJI) {
            val cols = 8; val ew = (w - 2 * pad) / cols
            val avail = h - top - foot - pad; val strip = avail * 0.17f; val er = (avail - strip) / 4f
            for ((n, e) in EMOJI[emojiCat].withIndex()) {
                val r = n / cols; val cc = n % cols
                keys.add(Key(e, RectF(pad + cc * ew, top + r * er, pad + (cc + 1) * ew, top + (r + 1) * er), Kind.CHAR))
            }
            val y4 = top + 4 * er + 2 * d; val sw = (w - 2 * pad) / 10f
            for (n in 0 until 9) keys.add(Key("c$n", RectF(pad + n * sw, y4, pad + (n + 1) * sw, y4 + strip - 2 * d), Kind.CAT, true))
            keys.add(Key("back", RectF(pad + 9 * sw, y4, w - pad, y4 + strip - 2 * d), Kind.BACK, true))
            addFooter(w, h)
            return
        }
        val rows = when (page) { Page.LETTERS -> rowsLetters; Page.NUMBERS -> rowsNumbers; else -> rowsSymbols }
        for (ri in 0..1) {
            val row = rows[ri]; val y = top + pad + ri * (rowH + gap)
            val total = row.length * kw + (row.length - 1) * gap
            var x = (w - total) / 2f
            for (ch in row) { keys.add(Key(ch.toString(), RectF(x, y, x + kw, y + rowH), Kind.CHAR)); x += kw + gap }
        }
        val y3 = top + pad + 2 * (rowH + gap)
        val row3 = rows[2]
        val sideW = kw * 1.4f
        keys.add(Key(if (page == Page.LETTERS) "shift" else if (page == Page.NUMBERS) "#+=" else "123", RectF(pad, y3, pad + sideW, y3 + rowH),
            if (page == Page.LETTERS) Kind.SHIFT else Kind.PAGE, true))
        val midW = w - 2 * pad - 2 * sideW - 2 * gap * 1.5f
        val kw3 = (midW - (row3.length - 1) * gap) / row3.length
        var x = pad + sideW + gap * 1.5f
        for (ch in row3) { keys.add(Key(ch.toString(), RectF(x, y3, x + kw3, y3 + rowH), Kind.CHAR)); x += kw3 + gap }
        keys.add(Key("back", RectF(w - pad - sideW, y3, w - pad, y3 + rowH), Kind.BACK, true))
        // row 4: 123 | emoji | space | return; globe and mic sit in a strip underneath (iOS 27)
        val y4 = top + pad + 3 * (rowH + gap)
        val b123 = kw * 1.5f; val bem = kw * 1.2f; val bret = kw * 2.0f
        var xx = pad
        keys.add(Key(if (page == Page.LETTERS) "123" else "ABC", RectF(xx, y4, xx + b123, y4 + rowH), Kind.PAGE, true)); xx += b123 + gap
        keys.add(Key("emoji", RectF(xx, y4, xx + bem, y4 + rowH), Kind.EMOJI_KEY, true)); xx += bem + gap
        val spaceR = w - pad - bret - gap
        keys.add(Key("space", RectF(xx, y4, spaceR, y4 + rowH), Kind.SPACE))
        keys.add(Key("return", RectF(w - pad - bret, y4, w - pad, y4 + rowH), Kind.RETURN, true))
        addFooter(w, h)
    }

    private fun addFooter(w: Float, h: Float) {
        val fh = footH(); val y = h - fh - 2 * d; val s = fh * 1.1f
        if (page == Page.EMOJI) keys.add(Key("ABC", RectF(14 * d, y, 14 * d + s * 1.6f, y + fh), Kind.PAGE, true))
        else keys.add(Key("globe", RectF(18 * d, y, 18 * d + s, y + fh), Kind.GLOBE, true))
        keys.add(Key("mic", RectF(w - 18 * d - s, y, w - 18 * d, y + fh), Kind.MIC, true))
    }

    override fun onDraw(c: Canvas) {
        if (keys.isEmpty()) layoutKeys()
        path.reset(); val cr = 22 * d
        path.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat() + cr), cr, cr, Path.Direction.CW)
        glass.draw(c, path, height.toFloat(), dark = true, extraTint = 0.35f)
        p.style = Paint.Style.FILL; p.color = 0xEB1C1C1E.toInt(); c.drawPath(path, p)
        drawBar(c)
        for (k in keys) drawKey(c, k)
    }

    // ---- QuickType bar: Paste chip (iOS 27) or word suggestions
    private fun pasteVisible() = Prefs.pasteChip && clip != null && clipSig != pastedSig && word.isEmpty() && page != Page.EMOJI
    private fun clipPreview(t: String): String {
        val m = Regex("^(?:https?://)?(?:www\\.)?([^/\\s?#]+)").find(t)
        val oneLine = t.replace(Regex("\\s+"), " ")
        return if (t.startsWith("http") && m != null) m.groupValues[1] else if (oneLine.length > 34) oneLine.take(33) + "…" else oneLine
    }

    private fun drawBar(c: Canvas) {
        val w = width.toFloat(); val bh = barH()
        sugRects.clear(); chipRect.setEmpty()
        if (page == Page.EMOJI) {
            val r = RectF(8 * d, 4 * d, w - 8 * d, bh - 3 * d)
            p.style = Paint.Style.FILL; p.color = 0xFF2C2C2E.toInt(); c.drawRoundRect(r, 10 * d, 10 * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = 0x80FFFFFF.toInt()
            val mx = r.left + 14 * d; val my = r.centerY() - 1 * d; val mr = r.height() * 0.2f
            c.drawCircle(mx, my, mr, p); c.drawLine(mx + mr * 0.7f, my + mr * 0.7f, mx + mr * 1.5f, my + mr * 1.5f, p)
            p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT; p.typeface = Fonts.regular; p.textSize = r.height() * 0.46f
            c.drawText("Search Emoji", mx + mr * 2.6f, r.centerY() + p.textSize * 0.35f, p)
            return
        }
        if (pasteVisible()) {
            val m = 8 * d
            chipRect.set(m, 3 * d, w - m, bh - 2 * d)
            if (pressedChip) { p.style = Paint.Style.FILL; p.color = 0x33FFFFFF; c.drawRoundRect(chipRect, 10 * d, 10 * d, p) }
            val isz = chipRect.height() * 0.78f; val ix = chipRect.left + 6 * d; val iy = chipRect.centerY() - isz / 2f
            p.style = Paint.Style.FILL; p.color = 0xFF6A7BFF.toInt(); c.drawRoundRect(RectF(ix, iy, ix + isz, iy + isz), 6 * d, 6 * d, p)
            p.color = 0xFFFFFFFF.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d
            c.drawRoundRect(RectF(ix + isz * 0.27f, iy + isz * 0.22f, ix + isz * 0.73f, iy + isz * 0.8f), 3 * d, 3 * d, p)
            c.drawLine(ix + isz * 0.4f, iy + isz * 0.22f, ix + isz * 0.6f, iy + isz * 0.22f, p)
            c.drawLine(ix + isz * 0.4f, iy + isz * 0.5f, ix + isz * 0.6f, iy + isz * 0.5f, p)
            c.drawLine(ix + isz * 0.4f, iy + isz * 0.64f, ix + isz * 0.55f, iy + isz * 0.64f, p); p.style = Paint.Style.FILL
            val tx = ix + isz + 10 * d
            p.textAlign = Paint.Align.LEFT; p.color = 0xFFFFFFFF.toInt(); p.textSize = chipRect.height() * 0.36f
            c.drawText(android.text.TextUtils.ellipsize(clipPreview(clip!!), android.text.TextPaint(p), chipRect.right - tx - 8 * d, android.text.TextUtils.TruncateAt.END).toString(), tx, chipRect.top + chipRect.height() * 0.45f, p)
            p.typeface = Fonts.regular; p.color = 0x8CFFFFFF.toInt(); p.textSize = chipRect.height() * 0.28f
            c.drawText("Paste from Clipboard", tx, chipRect.top + chipRect.height() * 0.82f, p)
            return
        }
        if (!Prefs.predictiveText) return
        val n = 3; val sw = w / n
        p.textAlign = Paint.Align.CENTER
        for (i in 0 until n) {
            val r = RectF(i * sw, 0f, (i + 1) * sw, bh); sugRects.add(r)
            val t = suggestions.getOrNull(i) ?: continue
            if (i == pressedSug) { p.style = Paint.Style.FILL; p.color = 0x33FFFFFF; c.drawRoundRect(RectF(r.left + 3 * d, 3 * d, r.right - 3 * d, bh - 2 * d), 8 * d, 8 * d, p) }
            p.color = 0xFFFFFFFF.toInt(); p.typeface = if (i == 1 && word.isNotEmpty()) Fonts.bold else Fonts.regular; p.textSize = bh * 0.38f
            c.drawText(android.text.TextUtils.ellipsize(t, android.text.TextPaint(p), sw - 12 * d, android.text.TextUtils.TruncateAt.END).toString(), r.centerX(), bh * 0.64f, p)
            if (i > 0) { p.color = 0x33FFFFFF; c.drawRect(r.left, bh * 0.22f, r.left + 1f, bh * 0.78f, p) }
        }
    }
    private var pressedChip = false
    private var pressedSug = -1

    private fun updateSuggestions() {
        suggestions = if (!Prefs.predictiveText) emptyList() else if (word.isNotEmpty()) {
            val comp = Predictor.complete(word).map { Predictor.matchCase(word, it) }
            listOf("\u201C$word\u201D") + comp
        } else Predictor.after(prevWord).map { if (shift > 0) it.replaceFirstChar { c -> c.uppercase() } else it }
    }

    private fun drawKey(c: Canvas, k: Key) {
        val isP = k === pressed
        val rr = 9 * d
        val special = k.special || k.kind == Kind.SPACE && false
        p.style = Paint.Style.FILL
        p.color = when {
            k.kind == Kind.GLOBE || k.kind == Kind.MIC -> 0x00000000
            page == Page.EMOJI && (k.kind == Kind.CAT || k.kind == Kind.BACK || k.kind == Kind.PAGE) -> 0x00000000
            page == Page.EMOJI && k.kind == Kind.CHAR -> if (isP) 0x44FFFFFF else 0x00FFFFFF
            k.kind == Kind.RETURN -> if (isP) 0xFF0A6FE0.toInt() else 0xFF0A84FF.toInt()
            k.kind == Kind.SHIFT && shift > 0 -> 0xFFFFFFFF.toInt()
            isP -> 0xFF636366.toInt()
            special -> 0xFF2C2C2E.toInt()
            else -> 0xFF3A3A3C.toInt()
        }
        c.drawRoundRect(k.r, rr, rr, p)
        val cx = k.r.centerX(); val cy = k.r.centerY()
        p.textAlign = Paint.Align.CENTER
        val fg = if (k.kind == Kind.SHIFT && shift > 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        when (k.kind) {
            Kind.CHAR -> {
                val t = if (page == Page.LETTERS && shift > 0) k.label.uppercase() else k.label
                p.typeface = if (page == Page.EMOJI) android.graphics.Typeface.DEFAULT else Fonts.regular; p.color = fg; p.textSize = k.r.height() * (if (page == Page.EMOJI) 0.55f else 0.5f)
                c.drawText(t, cx, cy + p.textSize * 0.35f, p)
                if (isP && k.kind == Kind.CHAR && page != Page.EMOJI) drawPopup(c, k, t)
            }
            Kind.SPACE -> { p.typeface = Fonts.regular; p.color = fg; p.textSize = k.r.height() * 0.3f; c.drawText("space", cx, cy + p.textSize * 0.35f, p)
                p.textAlign = Paint.Align.RIGHT; p.textSize = k.r.height() * 0.18f; p.color = 0x99FFFFFF.toInt(); c.drawText("EN", k.r.right - 7 * d, k.r.bottom - 5 * d, p); p.textAlign = Paint.Align.CENTER }
            Kind.RETURN -> { p.typeface = Fonts.medium; p.color = 0xFFFFFFFF.toInt(); p.textSize = k.r.height() * 0.32f; c.drawText(returnLabel, cx, cy + p.textSize * 0.35f, p) }
            Kind.PAGE -> { p.typeface = Fonts.regular; p.color = fg; p.textSize = k.r.height() * 0.32f; c.drawText(k.label, cx, cy + p.textSize * 0.35f, p) }
            Kind.SHIFT -> drawShift(c, cx, cy, k.r.height() * 0.42f, fg)
            Kind.BACK -> drawBack(c, cx, cy, k.r.height() * 0.46f, fg)
            Kind.EMOJI_KEY -> drawSmiley(c, cx, cy, k.r.height() * 0.27f, fg, true)
            Kind.CAT -> { val i = k.label.substring(1).toInt(); val on = i == emojiCat; val col = if (on) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt(); val sz = k.r.height() * 0.27f
                if (on) { p.style = Paint.Style.FILL; p.color = 0x2EFFFFFF; c.drawRoundRect(RectF(k.r.centerX() - k.r.height() * 0.62f, k.r.top, k.r.centerX() + k.r.height() * 0.62f, k.r.bottom), k.r.height() / 2f, k.r.height() / 2f, p) }
                drawCat(c, i, cx, cy, sz, col) }
            Kind.GLOBE -> drawGlobe(c, cx, cy, k.r.height() * 0.5f, if (isP) 0xB3FFFFFF.toInt() else fg)
            Kind.MIC -> Glyphs.draw(c, Glyphs.G.MIC, cx, cy, k.r.height() * 0.5f, if (dictating) 0xFFFF453A.toInt() else fg)
        }
    }

    private fun drawSmiley(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, filledEyes: Boolean) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeCap = Paint.Cap.ROUND
        c.drawCircle(cx, cy, r, p)
        c.drawArc(RectF(cx - r * 0.55f, cy - r * 0.45f, cx + r * 0.55f, cy + r * 0.6f), 20f, 140f, false, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx - r * 0.35f, cy - r * 0.3f, r * 0.12f, p); c.drawCircle(cx + r * 0.35f, cy - r * 0.3f, r * 0.12f, p)
        p.strokeCap = Paint.Cap.BUTT
    }
    private fun drawCat(c: Canvas, i: Int, cx: Float, cy: Float, r: Float, color: Int) {
        when (i) {
            1 -> drawSmiley(c, cx, cy, r, color, false)
            7 -> drawHeart(c, cx, cy, r, color)
            else -> {
                p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                when (i) {
                    0 -> { c.drawCircle(cx, cy, r, p); c.drawLine(cx, cy - r * 0.55f, cx, cy, p); c.drawLine(cx, cy, cx + r * 0.4f, cy + r * 0.3f, p) }
                    2 -> { c.drawOval(RectF(cx - r * 0.85f, cy - r * 0.6f, cx + r * 0.85f, cy + r * 0.95f), p)
                        c.drawLine(cx - r * 0.85f, cy - r * 0.2f, cx - r * 0.7f, cy - r * 1.0f, p); c.drawLine(cx + r * 0.85f, cy - r * 0.2f, cx + r * 0.7f, cy - r * 1.0f, p)
                        p.style = Paint.Style.FILL; c.drawCircle(cx - r * 0.3f, cy + r * 0.05f, r * 0.1f, p); c.drawCircle(cx + r * 0.3f, cy + r * 0.05f, r * 0.1f, p) }
                    3 -> { c.drawOval(RectF(cx - r * 0.9f, cy - r * 0.55f, cx + r * 0.9f, cy + r * 0.95f), p); c.drawLine(cx, cy - r * 0.5f, cx + r * 0.3f, cy - r * 1.1f, p) }
                    4 -> { c.drawCircle(cx, cy, r, p); c.drawLine(cx, cy - r, cx, cy + r, p); c.drawLine(cx - r, cy, cx + r, cy, p) }
                    5 -> { c.drawRoundRect(RectF(cx - r * 1.05f, cy - r * 0.35f, cx + r * 1.05f, cy + r * 0.5f), r * 0.3f, r * 0.3f, p)
                        c.drawLine(cx - r * 0.6f, cy - r * 0.35f, cx - r * 0.35f, cy - r * 0.85f, p); c.drawLine(cx - r * 0.35f, cy - r * 0.85f, cx + r * 0.4f, cy - r * 0.85f, p); c.drawLine(cx + r * 0.4f, cy - r * 0.85f, cx + r * 0.65f, cy - r * 0.35f, p)
                        p.style = Paint.Style.FILL; c.drawCircle(cx - r * 0.55f, cy + r * 0.55f, r * 0.18f, p); c.drawCircle(cx + r * 0.55f, cy + r * 0.55f, r * 0.18f, p) }
                    6 -> { c.drawCircle(cx, cy - r * 0.2f, r * 0.7f, p); c.drawLine(cx - r * 0.35f, cy + r * 0.75f, cx + r * 0.35f, cy + r * 0.75f, p); c.drawLine(cx - r * 0.25f, cy + r * 1.0f, cx + r * 0.25f, cy + r * 1.0f, p) }
                    else -> { c.drawLine(cx - r * 0.8f, cy + r, cx - r * 0.8f, cy - r, p)
                        path.reset(); path.moveTo(cx - r * 0.8f, cy - r); path.lineTo(cx + r * 0.9f, cy - r); path.lineTo(cx + r * 0.45f, cy - r * 0.45f); path.lineTo(cx + r * 0.9f, cy + r * 0.1f); path.lineTo(cx - r * 0.8f, cy + r * 0.1f); c.drawPath(path, p) }
                }
                p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
            }
        }
    }

    private fun drawHeart(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(cx, cy + r * 0.9f)
        path.cubicTo(cx - r * 1.6f, cy - r * 0.1f, cx - r * 0.7f, cy - r * 1.1f, cx, cy - r * 0.35f)
        path.cubicTo(cx + r * 0.7f, cy - r * 1.1f, cx + r * 1.6f, cy - r * 0.1f, cx, cy + r * 0.9f)
        c.drawPath(path, p); p.style = Paint.Style.FILL
    }
    private fun drawStar(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        for (i in 0 until 10) { val a = Math.PI / 5 * i - Math.PI / 2; val rr = if (i % 2 == 0) r * 1.05f else r * 0.45f
            val x = cx + (Math.cos(a) * rr).toFloat(); val y = cy + (Math.sin(a) * rr).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close(); c.drawPath(path, p); p.style = Paint.Style.FILL
    }

    private fun drawGlobe(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
        c.drawCircle(cx, cy, s * 0.9f, p)
        c.drawOval(RectF(cx - s * 0.38f, cy - s * 0.9f, cx + s * 0.38f, cy + s * 0.9f), p)
        c.drawLine(cx - s * 0.9f, cy, cx + s * 0.9f, cy, p)
        c.drawLine(cx - s * 0.78f, cy - s * 0.45f, cx + s * 0.78f, cy - s * 0.45f, p)
        c.drawLine(cx - s * 0.78f, cy + s * 0.45f, cx + s * 0.78f, cy + s * 0.45f, p)
        p.style = Paint.Style.FILL
    }

    private fun drawPopup(c: Canvas, k: Key, t: String) {
        val r = RectF(k.r.left - k.r.width() * 0.25f, k.r.top - k.r.height() * 1.15f, k.r.right + k.r.width() * 0.25f, k.r.top - 2 * d)
        if (r.top < 0) { val dy = -r.top; r.offset(0f, dy) }
        p.color = 0xFF6B6B6F.toInt(); c.drawRoundRect(r, 8 * d, 8 * d, p)
        p.color = 0xFFFFFFFF.toInt(); p.textSize = k.r.height() * 0.75f; p.typeface = Fonts.regular
        c.drawText(t, r.centerX(), r.centerY() + p.textSize * 0.35f, p)
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        p.color = color; p.style = if (shift > 0) Paint.Style.FILL else Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(cx, cy - s * 0.5f); path.lineTo(cx + s * 0.55f, cy + s * 0.05f); path.lineTo(cx + s * 0.22f, cy + s * 0.05f)
        path.lineTo(cx + s * 0.22f, cy + s * 0.5f); path.lineTo(cx - s * 0.22f, cy + s * 0.5f); path.lineTo(cx - s * 0.22f, cy + s * 0.05f)
        path.lineTo(cx - s * 0.55f, cy + s * 0.05f); path.close()
        c.drawPath(path, p)
        if (shift == 2) { p.style = Paint.Style.FILL; p.color = 0xFF000000.toInt(); c.drawRect(cx - s * 0.18f, cy + s * 0.28f, cx + s * 0.18f, cy + s * 0.36f, p) }
        p.style = Paint.Style.FILL
    }

    private fun drawBack(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(cx - s * 0.6f, cy); path.lineTo(cx - s * 0.2f, cy - s * 0.4f); path.lineTo(cx + s * 0.6f, cy - s * 0.4f)
        path.lineTo(cx + s * 0.6f, cy + s * 0.4f); path.lineTo(cx - s * 0.2f, cy + s * 0.4f); path.close()
        c.drawPath(path, p)
        c.drawLine(cx + s * 0.05f, cy - s * 0.15f, cx + s * 0.35f, cy + s * 0.15f, p)
        c.drawLine(cx + s * 0.35f, cy - s * 0.15f, cx + s * 0.05f, cy + s * 0.15f, p)
        p.style = Paint.Style.FILL
    }

    private val repeat = object : Runnable { override fun run() { if (pressed?.kind == Kind.BACK) { onBackspace(); backspaceWord(); Sounds.keyTock(); postDelayed(this, 60) } } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.y < barH()) {
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        pressedChip = pasteVisible() && chipRect.contains(e.x, e.y)
                        pressedSug = if (pressedChip) -1 else sugRects.indexOfFirst { it.contains(e.x, e.y) && suggestions.getOrNull(sugRects.indexOf(it)) != null }
                        invalidate()
                    }
                    return true
                }
                val k = keys.firstOrNull { it.r.contains(e.x, e.y) }
                if (k !== pressed) {
                    removeCallbacks(repeat); removeCallbacks(globeLong); longFired = false
                    pressed = k; invalidate()
                    if (k != null) {
                        if (k.kind == Kind.CHAR || k.kind == Kind.SPACE) Sounds.keyClick() else Sounds.keyTock()
                        if (Prefs.keyHaptics) Haptics.tick(this)
                        if (k.kind == Kind.BACK) { onBackspace(); backspaceWord(); postDelayed(repeat, 400) }
                        if (k.kind == Kind.EMOJI_KEY) postDelayed(globeLong, 550)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(repeat); removeCallbacks(globeLong)
                if (e.y < barH()) {
                    if (pressedChip && chipRect.contains(e.x, e.y)) pasteClip()
                    else if (pressedSug >= 0 && sugRects.getOrNull(pressedSug)?.contains(e.x, e.y) == true) pickSuggestion(pressedSug)
                    pressedChip = false; pressedSug = -1; invalidate(); return true
                }
                val k = pressed; pressed = null
                if (k != null && !longFired) commit(k)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(repeat); removeCallbacks(globeLong); pressed = null; pressedChip = false; pressedSug = -1; invalidate() }
        }
        return true
    }

    // ---- text bookkeeping for QuickType
    private fun backspaceWord() { if (word.isNotEmpty()) word = word.dropLast(1); lastWasSpace = false; updateSuggestions() }

    private fun pasteClip() {
        val t = clip ?: return
        onText(t); pastedSig = clipSig; word = ""; lastWasSpace = false
        Sounds.keyClick(); Haptics.confirm(this)
        if (shift == 1) shift = 0
        updateSuggestions()
    }

    private fun pickSuggestion(i: Int) {
        val t = suggestions.getOrNull(i) ?: return
        if (word.isNotEmpty()) {
            repeat(word.length) { onBackspace() }
            val text = if (i == 0) word else t           // the quoted literal keeps what was typed
            onText("$text "); prevWord = text
        } else { onText("$t "); prevWord = t }
        word = ""; lastWasSpace = true; charBeforeSpace = 'a'
        if (shift == 1) shift = 0
        Sounds.keyClick(); if (Prefs.keyHaptics) Haptics.tick(this)
        updateSuggestions()
    }

    private fun commit(k: Key) {
        when (k.kind) {
            Kind.CHAR -> {
                val up = page == Page.LETTERS && shift > 0
                val ch = if (up) k.label.uppercase() else k.label
                onText(ch)
                if (shift == 1) { shift = 0 }
                if (page == Page.EMOJI) { lastWasSpace = false }
                else if (ch.length == 1 && (ch[0].isLetter() || ch[0] == '\'')) { word += ch; lastWasSpace = false }
                else { if (word.isNotEmpty()) prevWord = word; word = ""; lastWasSpace = false }
                updateSuggestions()
            }
            Kind.SPACE -> {
                if (Prefs.predictiveText && lastWasSpace && charBeforeSpace.isLetterOrDigit()) {
                    // iOS: two spaces after a word become ". " and the next letter is a capital
                    onBackspace(); onText(". "); shift = 1; lastWasSpace = false; word = ""; prevWord = null
                } else {
                    val typed = word
                    onText(" "); lastWasSpace = true; charBeforeSpace = if (typed.isNotEmpty()) typed.last() else charBeforeSpace
                    if (typed.isNotEmpty()) prevWord = typed
                    word = ""
                    if (Prefs.predictiveText && charBeforeSpace in ".?!") shift = 1
                }
                updateSuggestions()
            }
            Kind.RETURN -> { onReturn(); word = ""; prevWord = null; lastWasSpace = false; updateSuggestions() }
            Kind.SHIFT -> {
                val now = System.currentTimeMillis()
                shift = if (shift == 2) 0 else if (shift == 1 && now - lastShiftTap < 400) 2 else if (shift == 1) 0 else 1
                lastShiftTap = now; updateSuggestions()
            }
            Kind.PAGE -> {
                page = when {
                    k.label == "ABC" -> Page.LETTERS
                    k.label == "123" -> Page.NUMBERS
                    k.label == "#+=" -> Page.SYMBOLS
                    else -> Page.NUMBERS
                }
                layoutKeys(); updateSuggestions()
            }
            Kind.EMOJI_KEY -> { page = Page.EMOJI; layoutKeys(); updateSuggestions() }
            Kind.CAT -> { emojiCat = k.label.substring(1).toInt(); layoutKeys() }
            Kind.MIC -> onDictate()
            Kind.GLOBE -> onGlobe()
            Kind.BACK -> {}
        }
    }
}
