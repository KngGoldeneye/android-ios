package com.liquidos.launcher.core

import android.content.Context
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** One emergency contact on the Medical ID. */
class EmergencyContact(val name: String, val phone: String, val relation: String = "")

/**
 * The iOS Medical ID: what first responders see from the Emergency screen without unlocking. Stored only in the launcher's
 * private preferences (never sent anywhere). Edited in Settings → Medical ID.
 */
class MedicalId(
    var name: String = "",
    var birthday: String = "",
    var conditions: String = "",
    var allergies: String = "",
    var medications: String = "",
    var notes: String = "",
    var bloodType: String = "",
    var organDonor: Boolean = false,
    val contacts: MutableList<EmergencyContact> = ArrayList()
) {
    val isEmpty: Boolean get() = name.isBlank() && birthday.isBlank() && conditions.isBlank() && allergies.isBlank() &&
        medications.isBlank() && notes.isBlank() && bloodType.isBlank() && !organDonor && contacts.isEmpty()

    fun toJson(): String = JSONObject().apply {
        put("name", name); put("birthday", birthday); put("conditions", conditions); put("allergies", allergies)
        put("medications", medications); put("notes", notes); put("blood", bloodType); put("donor", organDonor)
        put("contacts", JSONArray().also { a -> contacts.forEach { c -> a.put(JSONObject().put("n", c.name).put("p", c.phone).put("r", c.relation)) } })
    }.toString()

    companion object {
        private const val KEY = "medical_id"
        val BLOOD_TYPES = listOf("", "A+", "A−", "B+", "B−", "AB+", "AB−", "O+", "O−")

        fun load(): MedicalId = try {
            val o = JSONObject(Prefs.getString(KEY, null) ?: "{}")
            // older builds stored flat keys (born, meds, one contact + phone); read those too so nothing entered there is lost
            fun first(vararg k: String) = k.firstNotNullOfOrNull { o.optString(it).takeIf { v -> v.isNotEmpty() } } ?: ""
            MedicalId(first("name"), first("birthday", "born"), first("conditions"), first("allergies"),
                first("medications", "meds"), first("notes"), first("blood"), o.optBoolean("donor")).also { m ->
                o.optJSONArray("contacts")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { c -> m.contacts.add(EmergencyContact(c.optString("n"), c.optString("p"), c.optString("r"))) } }
                if (m.contacts.isEmpty() && o.optString("phone").isNotEmpty()) m.contacts.add(EmergencyContact(o.optString("contact").ifEmpty { "Emergency Contact" }, o.optString("phone")))
            }
        } catch (_: Exception) { MedicalId() }

        fun save(m: MedicalId) = Prefs.putString(KEY, m.toJson())
    }
}

/** Which number the Emergency screens suggest, and whether a typed number may be dialled from them. */
object EmergencyNumbers {
    /** The number for the current region (override in Settings → Emergency SOS); 112 where nothing better is known. */
    fun local(ctx: Context): String {
        Prefs.emergencyNumber.takeIf { it.isNotEmpty() }?.let { return it }
        val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val iso = (tm?.networkCountryIso?.takeIf { it.isNotEmpty() } ?: tm?.simCountryIso?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().country)
            .uppercase(Locale.ROOT)
        return when (iso) {
            "US", "CA", "MX", "PH", "PR" -> "911"
            "GB", "HK", "SG", "MY" -> "999"
            "AU" -> "000"
            "NZ" -> "111"
            "JP", "KR" -> "119"
            "CN" -> "120"
            "BR" -> "192"
            "ZA" -> "10111"
            "AR", "CL" -> "133"
            "TH" -> "191"
            else -> "112"
        }
    }

    /** Only genuine emergency numbers may be dialled from the locked Emergency screen. */
    fun isDialable(ctx: Context, number: String): Boolean {
        if (number.isEmpty() || number.any { !it.isDigit() }) return false
        if (number == local(ctx)) return true
        @Suppress("DEPRECATION")
        return try { PhoneNumberUtils.isEmergencyNumber(number) } catch (_: Throwable) { number == "112" || number == "911" }
    }
}
