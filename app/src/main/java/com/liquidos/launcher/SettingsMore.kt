package com.liquidos.launcher

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.media.RingtoneManager
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.EmergencyContact
import com.liquidos.launcher.core.EmergencyNumbers
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.MedicalId
import com.liquidos.launcher.core.Passcodes
import com.liquidos.launcher.core.PinStore
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.Tones
import com.liquidos.launcher.core.UsageSuggestions
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.IosSwitch
import com.liquidos.launcher.ui.PinPadView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi

/** Notifications, Siri & Search, Passcode, Emergency SOS, Medical ID and the tone pickers: Settings pages kept out of IosSettingsActivity. */

private const val BLUE = 0xFF007AFF.toInt()
private const val RED = 0xFFFF3B30.toInt()

// ---------------------------------------------------------------------------------------------- a text prompt in iOS style
/** An iOS-style alert with a text field, shown over the Settings pages. */
internal fun IosSettingsActivity.promptText(title: String, message: String?, initial: String, multiline: Boolean = false, done: (String) -> Unit) {
    val root = findViewById<FrameLayout>(R.id.settings_root)
    val overlay = FrameLayout(this).apply { setBackgroundColor(0x66000000); isClickable = true }
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(0xFAF2F2F7.toInt()); cornerRadius = dp(14f) }
    }
    card.addView(TextView(this).apply { text = title; textSize = 17f; typeface = Fonts.medium; setTextColor(0xFF000000.toInt()); gravity = Gravity.CENTER; setPadding(dpi(16f), dpi(16f), dpi(16f), dpi(4f)) })
    if (message != null) card.addView(TextView(this).apply { text = message; textSize = 13f; setTextColor(0xFF3C3C43.toInt()); gravity = Gravity.CENTER; setPadding(dpi(16f), 0, dpi(16f), dpi(4f)) })
    val input = EditText(this).apply {
        setText(initial); setSelection(text.length); textSize = 16f; setTextColor(0xFF000000.toInt()); typeface = Fonts.regular
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (multiline) { minLines = 3; maxLines = 5; gravity = Gravity.TOP } else isSingleLine = true
        background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(8f); setStroke(1, 0xFFC6C6C8.toInt()) }
        setPadding(dpi(10f), dpi(8f), dpi(10f), dpi(8f))
    }
    card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dpi(14f), dpi(8f), dpi(14f), dpi(14f)) })
    val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
    fun dismiss() { imm.hideSoftInputFromWindow(input.windowToken, 0); root.removeView(overlay); immersive() }
    val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun button(label: String, bold: Boolean, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 17f; gravity = Gravity.CENTER; setTextColor(BLUE); typeface = if (bold) Fonts.medium else Fonts.regular
        setPadding(0, dpi(12f), 0, dpi(12f)); setOnClickListener { click() }
    }
    card.addView(View(this).apply { setBackgroundColor(0xFFC6C6C8.toInt()) }, LinearLayout.LayoutParams(-1, 1))
    buttons.addView(button("Cancel", false) { dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
    buttons.addView(View(this).apply { setBackgroundColor(0xFFC6C6C8.toInt()) }, LinearLayout.LayoutParams(1, -1))
    buttons.addView(button("Save", true) { val v = input.text.toString().trim(); dismiss(); done(v) }, LinearLayout.LayoutParams(0, -2, 1f))
    card.addView(buttons, LinearLayout.LayoutParams(-1, -2))
    overlay.addView(card, FrameLayout.LayoutParams(dpi(290f), -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dpi(90f) })
    root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    input.requestFocus()
    input.post { imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
}

// ---------------------------------------------------------------------------------------------- Notifications
internal fun IosSettingsActivity.buildNotifications(): View = scrollPage("Notifications") {
    val styles = listOf("Numbers", "Dots", "Off")
    val all = ArrayList<View>()
    section("Home Screen Badges", "Numbers shows how many notifications an app has. Dots shows a small red dot. Apps silenced by a Focus never show a badge.") {
        styles.forEachIndexed { i, n ->
            row(n, accessory = checkAccessory { Prefs.badgeStyle == i }.also { all.add(it) }, chevron = false,
                onClick = { Prefs.badgeStyle = i; Haptics.tick(all.first()); all.forEach { v -> v.invalidate() } })
        }
    }
    section("Lock Screen", "Stack puts an app's notifications under its newest one with layers peeking out. Tap the stack to fan it out, swipe it to clear the whole group.") {
        switchRow("Stack by App", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), Prefs.notifGrouping == 0) { Prefs.notifGrouping = if (it) 0 else 1 }
    }
    if (!LauncherNotificationService.isEnabled(context)) {
        section(footer = "Notification Access lets the launcher read notifications for the Lock Screen and badges.") {
            row("Allow Notification Access", titleColor = BLUE, chevron = false, onClick = { open(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) })
        }
    }
    val off = Prefs.badgeOffApps
    section("Allow Badges") {
        val seen = HashSet<String>()
        for (a in AppRepository.visibleApps()) {
            if (a.packageName == packageName || !seen.add(a.packageName)) continue
            val sw = IosSwitch(context).apply {
                setCheckedImmediate(a.packageName !in off)
                onChange = { on -> Prefs.badgeOffApps = if (on) Prefs.badgeOffApps - a.packageName else Prefs.badgeOffApps + a.packageName }
            }
            row(a.label, bitmap = a.icon, chevron = false, accessory = sw)
        }
    }
}

// ---------------------------------------------------------------------------------------------- Siri & Search
internal fun IosSettingsActivity.buildSiriSearch(): View = scrollPage("Siri & Search") {
    section("Siri Suggestions", "Suggestions show the apps you're most likely to open next, based on the apps you open at this time of day.") {
        switchRow("Suggestions in Search", Glyphs.G.SEARCH, 0xFF8E8E93.toInt(), Prefs.suggestInSearch) { Prefs.suggestInSearch = it }
        switchRow("Suggestions in App Library", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), Prefs.suggestInLibrary) { Prefs.suggestInLibrary = it }
    }
    section("App Usage", "Usage Access lets the launcher read which app was opened and when (never what you did inside it). It never leaves the phone.") {
        switchRow("Learn from App Usage", Glyphs.G.STOPWATCH, 0xFF34C759.toInt(), Prefs.usageSuggestions) { Prefs.usageSuggestions = it; if (it) UsageSuggestions.refresh(true) }
        row("Usage Access", value = if (UsageSuggestions.hasAccess()) "On" else "Off",
            onClick = { open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
    }
    section("Search", "Web Suggestions sends what you type in Search to DuckDuckGo to offer completions. Turn it off to keep every search on the phone.") {
        switchRow("Web Suggestions", Glyphs.G.SEARCH, 0xFF8E8E93.toInt(), Prefs.webSuggestions) { Prefs.webSuggestions = it }
        row("Clear Recent Searches", titleColor = RED, chevron = false, onClick = { Prefs.recentSearches = emptyList(); Toast.makeText(context, "Recent searches cleared", Toast.LENGTH_SHORT).show() })
    }
}

// ---------------------------------------------------------------------------------------------- Passcode
/** Puts a passcode pad over the Settings pages. */
internal fun IosSettingsActivity.showPad(mode: PinPadView.Mode, store: PinStore, newLength: Int = 4, then: (Boolean) -> Unit) {
    val root = findViewById<FrameLayout>(R.id.settings_root)
    lateinit var pad: PinPadView
    pad = PinPadView(this, mode) { ok -> root.removeView(pad); immersive(); then(ok) }
    pad.store = store; pad.newLength = newLength; pad.tag = "pin"
    root.addView(pad, FrameLayout.LayoutParams(-1, -1))
}

internal fun IosSettingsActivity.buildLockPasscode(): View = scrollPage("Passcode") {
    val lock = Passcodes.lock
    if (!lock.has) {
        section(footer = "Swipe up on the Lock Screen and enter this passcode to unlock, with the same keypad as iOS.") {
            row("Turn Passcode On", titleColor = BLUE, chevron = false, onClick = { push("Passcode Options", buildPasscodeOptions()) })
        }
    } else {
        section {
            row("Change Passcode", titleColor = BLUE, chevron = false, onClick = {
                showPad(PinPadView.Mode.VERIFY, lock) { ok -> if (ok) push("Passcode Options", buildPasscodeOptions()) }
            })
            row("Turn Passcode Off", titleColor = RED, chevron = false, onClick = {
                showPad(PinPadView.Mode.VERIFY, lock) { ok ->
                    if (ok) { lock.set(null); Toast.makeText(context, "Passcode turned off", Toast.LENGTH_SHORT).show(); rebuildTop { buildLockPasscode() } }
                }
            })
        }
        section(footer = "After 5 wrong tries the keypad locks for a minute, then for longer with each further mistake.") {
            row("Passcode Length", value = "${lock.length}-Digit", chevron = false)
        }
    }
    section(footer = "If your phone also has an Android PIN or pattern, Android still asks for it after this passcode. This passcode protects the launcher's Lock Screen: anyone who can switch to another launcher can bypass it, so keep Android's own screen lock on for real security.") {}
}

internal fun IosSettingsActivity.buildPasscodeOptions(): View = scrollPage {
    section("Passcode Options") {
        for ((len, label) in listOf(6 to "6-Digit Numeric Code", 4 to "4-Digit Numeric Code")) {
            row(label, chevron = false, onClick = {
                showPad(PinPadView.Mode.SET, Passcodes.lock, len) { ok ->
                    if (ok) { Toast.makeText(context, "Passcode on", Toast.LENGTH_SHORT).show(); pop(); rebuildTop { buildLockPasscode() } }
                }
            })
        }
    }
}

// ---------------------------------------------------------------------------------------------- Emergency SOS
internal fun IosSettingsActivity.buildEmergencySos(): View = scrollPage("Emergency SOS") {
    section("Emergency Screens") {
        row("Emergency Number", Glyphs.G.INFO, RED, value = EmergencyNumbers.local(context), chevron = false, onClick = {
            promptText("Emergency Number", "Leave empty to use your region's number.", Prefs.emergencyNumber) { Prefs.emergencyNumber = it; rebuildTop { buildEmergencySos() } }
        })
        row("Medical ID", Glyphs.G.HEART, RED, onClick = { push("Medical ID", buildMedicalId()) })
        switchRow("Medical ID When Locked", Glyphs.G.LOCK, 0xFF8E8E93.toInt(), Prefs.medicalIdWhenLocked) { Prefs.medicalIdWhenLocked = it }
        switchRow("Emergency Button on Lock Screen", Glyphs.G.PLUS, RED, Prefs.emergencyButton) { Prefs.emergencyButton = it }
    }
    section("Emergency SOS", "Hold Volume Up and Volume Down together for two seconds on the Home Screen to open Emergency SOS. Slide it to start a five-second countdown, then the dialer opens with the emergency number ready.") {
        switchRow("Hold Both Volume Buttons", Glyphs.G.HAPTICS, RED, Prefs.sosHoldVolume) { Prefs.sosHoldVolume = it }
        switchRow("Countdown Sound", Glyphs.G.SPEAKER, RED, Prefs.sosCountdownSound) { Prefs.sosCountdownSound = it }
    }
    section("Try It", "Android doesn't let an app place a call by itself, so the launcher opens the dialer with the number filled in and you press call. Android's own Lock Screen controls emergency calls when the phone is locked with a PIN or pattern.") {
        row("Open Emergency SOS", titleColor = BLUE, chevron = false, onClick = { launchOverlay("sos") })
        row("Open Emergency Screen", titleColor = BLUE, chevron = false, onClick = { launchOverlay("emergency") })
    }
}

private fun IosSettingsActivity.launchOverlay(kind: String) {
    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("open_overlay", kind))
}

// ---------------------------------------------------------------------------------------------- Medical ID
internal fun IosSettingsActivity.buildMedicalId(): View = scrollPage("Medical ID") {
    val m = MedicalId.load()
    fun edit(label: String, current: String, multiline: Boolean = false, hint: String? = null, set: (String) -> Unit) {
        val v = row(label, value = current.lineSequence().firstOrNull().orEmpty(), chevron = false, onClick = {
            promptText(label, hint, current, multiline) { t -> set(t); MedicalId.save(m); rebuildTop { buildMedicalId() } }
        })
        v.maxWidth = dpi(150f); v.ellipsize = android.text.TextUtils.TruncateAt.END
    }
    section(footer = "Medical ID is shown on the Emergency screen so first responders can see it without your passcode. It is stored only on this phone.") {
        edit("Name", m.name) { m.name = it }
        edit("Date of Birth", m.birthday, hint = "For example 14 Mar 1990") { m.birthday = it }
    }
    section("Health") {
        edit("Medical Conditions", m.conditions, multiline = true) { m.conditions = it }
        edit("Allergies & Reactions", m.allergies, multiline = true) { m.allergies = it }
        edit("Medications", m.medications, multiline = true) { m.medications = it }
        edit("Medical Notes", m.notes, multiline = true) { m.notes = it }
        row("Blood Type", value = m.bloodType.ifEmpty { "Not Set" }, onClick = { push("Blood Type", buildBloodType()) })
        switchRow("Organ Donor", Glyphs.G.HEART, RED, m.organDonor) { m.organDonor = it; MedicalId.save(m) }
    }
    section("Emergency Contacts") {
        m.contacts.forEachIndexed { i, c ->
            row(c.name, value = c.relation.ifEmpty { c.phone }, onClick = { push(c.name, buildContactDetail(i)) })
        }
        if (m.contacts.size < 5) row("Add Emergency Contact", titleColor = BLUE, chevron = false, onClick = {
            try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), 44) }
            catch (_: Exception) { Toast.makeText(context, "No contacts app found", Toast.LENGTH_SHORT).show() }
        })
    }
}

private fun IosSettingsActivity.buildBloodType(): View = scrollPage {
    val all = ArrayList<View>()
    section {
        for (t in MedicalId.BLOOD_TYPES) {
            row(t.ifEmpty { "Not Set" }, accessory = checkAccessory { MedicalId.load().bloodType == t }.also { all.add(it) }, chevron = false, onClick = {
                val m = MedicalId.load(); m.bloodType = t; MedicalId.save(m)
                all.forEach { v -> v.invalidate() }
                pop(); rebuildTop { buildMedicalId() }
            })
        }
    }
}

private fun IosSettingsActivity.buildContactDetail(index: Int): View = scrollPage {
    val c = MedicalId.load().contacts.getOrNull(index)
    if (c != null) {
        section {
            row("Name", value = c.name, chevron = false)
            row("Phone", value = c.phone, chevron = false)
            if (c.relation.isNotEmpty()) row("Relationship", value = c.relation, chevron = false)
        }
        section {
            row("Remove Emergency Contact", titleColor = RED, chevron = false, onClick = {
                val m = MedicalId.load(); if (index < m.contacts.size) m.contacts.removeAt(index); MedicalId.save(m)
                pop(); rebuildTop { buildMedicalId() }
            })
        }
    }
}

/** Result of the Android contact picker: ask how this person is related, then add them. */
internal fun IosSettingsActivity.handleContactPicked(uri: Uri) {
    var name = ""; var phone = ""
    try {
        contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            if (it.moveToFirst()) { name = it.getString(0) ?: ""; phone = it.getString(1) ?: "" }
        }
    } catch (_: Exception) { }
    if (name.isEmpty() && phone.isEmpty()) { Toast.makeText(this, "Couldn't read that contact", Toast.LENGTH_SHORT).show(); return }
    promptText("Relationship", "How is $name related to you? (optional)", "") { rel ->
        val m = MedicalId.load()
        m.contacts.add(EmergencyContact(name.ifEmpty { phone }, phone, rel)); MedicalId.save(m)
        rebuildTop { buildMedicalId() }
    }
}

// ---------------------------------------------------------------------------------------------- Ringtones and alert tones
enum class TonePage { RINGTONE, TEXT, TIMER }

/**
 * Tone picker: tap a tone to hear it and choose it. Ringtone and Text Tone list Android's own tones (choosing one sets
 * Android's default). Timer lists the launcher's own Alert Tones plus Android's alarm sounds.
 */
internal fun IosSettingsActivity.buildTonePicker(kind: TonePage): View = scrollPage {
    val all = ArrayList<View>()
    val type = when (kind) { TonePage.RINGTONE -> RingtoneManager.TYPE_RINGTONE; TonePage.TEXT -> RingtoneManager.TYPE_NOTIFICATION; TonePage.TIMER -> RingtoneManager.TYPE_ALARM }
    if (kind == TonePage.TIMER) {
        section("Alert Tones", "The Timer rings with this tone when it finishes, even in Silent Mode.") {
            for (b in Tones.builtins) {
                val ref = Tones.refOf(b)
                row(b.name, accessory = checkAccessory { Tones.timerRef == ref }.also { all.add(it) }, chevron = false, onClick = {
                    Tones.timerRef = ref; Tones.preview(context, ref); Haptics.tick(all.first()); all.forEach { v -> v.invalidate() }
                })
            }
        }
    }
    val system = Tones.systemTones(context, type)
    var chosen = Tones.currentSystem(context, type)?.toString()
    val needWrite = kind != TonePage.TIMER
    section(if (kind == TonePage.TIMER) "Classic" else "Tones",
        if (needWrite) "Choosing a tone sets Android's default for ${if (kind == TonePage.RINGTONE) "calls" else "notifications"}. This needs “Modify System Settings”, which you can allow in Settings ▸ Modify System Settings." else null) {
        if (system.isEmpty()) row("No tones found", chevron = false)
        for (t in system) {
            val ref = t.uri.toString()
            row(t.title, accessory = checkAccessory { if (kind == TonePage.TIMER) Tones.timerRef == ref else chosen == ref }.also { all.add(it) }, chevron = false, onClick = {
                Tones.preview(context, ref)
                if (kind == TonePage.TIMER) { Tones.timerRef = ref; all.forEach { v -> v.invalidate() } }
                else if (Tones.setSystem(context, type, t.uri)) { Haptics.tick(all.first()); chosen = ref; all.forEach { v -> v.invalidate() } }
                else {
                    Toast.makeText(context, "Allow “Modify System Settings” to change this", Toast.LENGTH_LONG).show()
                    open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                }
            })
        }
    }
}
