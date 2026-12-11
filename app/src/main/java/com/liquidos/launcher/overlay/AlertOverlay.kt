package com.liquidos.launcher.overlay

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.IosKeyboardView
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.Springs
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi

/**
 * iOS alert: centred glass card with title, message, optional text field and Cancel | Done buttons.
 * With the iOS keyboard enabled it docks its own keyboard at the bottom instead of showing Android's.
 */
class AlertOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {
    override val dismissDirection = Dismiss.NONE
    override val zLevel = 5

    private val scrim = View(context).apply { setBackgroundColor(0x80000000.toInt()) }
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val card = LiquidGlassView(context).apply { glassStyle = LiquidGlassView.STYLE_CHROME; cornerRadius = dp(20f) }
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val titleV = TextView(context)
    private val msgV = TextView(context)
    private val input = EditText(context)
    private val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val keyboard = IosKeyboardView(context)
    private var onDone: ((String) -> Unit)? = null

    init {
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val top = View(context); column.addView(top, LinearLayout.LayoutParams(1, 0, 1f))
        column.addView(card, LinearLayout.LayoutParams((host.profile.screenW * 0.74f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        column.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
        column.addView(keyboard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, keyboard.desiredHeight(host.profile.screenW)))
        card.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val p = dpi(14f)
        titleV.apply { textSize = 15f; typeface = Fonts.bold; setTextColor(0xFF000000.toInt()); gravity = Gravity.CENTER; setPadding(p, p, p, dpi(2f)) }
        msgV.apply { textSize = 12f; typeface = Fonts.regular; setTextColor(0xFF3C3C43.toInt()); gravity = Gravity.CENTER; setPadding(p, 0, p, dpi(8f)) }
        input.apply {
            textSize = 13f; setTextColor(0xFF000000.toInt()); setBackgroundColor(0x1A000000); setPadding(dpi(8f), dpi(6f), dpi(8f), dpi(6f))
            isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ -> finish(true); true }
        }
        body.addView(titleV); body.addView(msgV)
        body.addView(input, LinearLayout.LayoutParams(-1, -2).apply { setMargins(p, 0, p, p) })
        body.addView(View(context).apply { setBackgroundColor(0x33000000) }, LinearLayout.LayoutParams(-1, maxOf(1, dpi(0.5f))))
        body.addView(buttons)
        buttons.addView(button("Cancel", false) { finish(false) }, LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(View(context).apply { setBackgroundColor(0x33000000) }, LinearLayout.LayoutParams(maxOf(1, dpi(0.5f)), dpi(44f)))
        buttons.addView(button("Done", true) { finish(true) }, LinearLayout.LayoutParams(0, -2, 1f))
        keyboard.returnLabel = "done"
        keyboard.onText = { t -> input.text.insert(input.selectionStart.coerceAtLeast(0), t) }
        keyboard.onBackspace = {
            val s = input.selectionStart; val e = input.selectionEnd
            if (e > s) input.text.delete(s, e) else if (s > 0) input.text.delete(s - 1, s)
        }
        keyboard.onReturn = { finish(true) }
        keyboard.bindDictation(host) { t -> input.text.insert(input.selectionStart.coerceAtLeast(0), t) }
        keyboard.onGlobe = {
            Prefs.iosKeyboard = false
            keyboard.visibility = View.GONE; input.showSoftInputOnFocus = true; input.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun button(label: String, bold: Boolean, click: () -> Unit) = TextView(context).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER; typeface = if (bold) Fonts.bold else Fonts.regular
        setTextColor(0xFF0A84FF.toInt()); minHeight = dpi(44f); setOnClickListener { click() }
    }

    /** Shows the alert with a text field pre-filled with [initial]; [done] gets the text when Done is pressed. */
    fun showText(title: String, message: String?, initial: String, done: (String) -> Unit) {
        titleV.text = title
        msgV.text = message.orEmpty(); msgV.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
        input.setText(initial); input.setSelection(initial.length)
        onDone = done
        val own = Prefs.iosKeyboard
        keyboard.reset()
        keyboard.visibility = if (own) View.VISIBLE else View.GONE
        input.showSoftInputOnFocus = !own
        open()
    }

    private fun finish(ok: Boolean) {
        val cb = onDone; onDone = null
        val text = input.text.toString()
        close()
        if (ok) cb?.invoke(text)
    }

    override fun onOpened() {
        input.requestFocus()
        if (!Prefs.iosKeyboard) (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun onWillClose() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        input.clearFocus()
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        scrim.alpha = c
        card.alpha = c
        val s = 1.12f - 0.12f * c
        card.scaleX = s; card.scaleY = s
        keyboard.translationY = (1f - c) * keyboard.height
    }

    override fun onBackPressed(): Boolean { finish(false); return true }
    override fun onBackgroundTap(x: Float, y: Float) {}
}
