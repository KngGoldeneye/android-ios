package com.liquidos.launcher.core

import org.json.JSONObject

/** Medical ID shown from the Emergency screen without unlocking. Stored in the launcher's private preferences. */
object MedicalId {
    val fields = listOf("name" to "Name", "born" to "Date of Birth", "conditions" to "Medical Conditions", "allergies" to "Allergies & Reactions",
        "meds" to "Medications", "blood" to "Blood Type", "contact" to "Emergency Contact", "phone" to "Contact Phone")

    private fun read(): JSONObject = try { JSONObject(Prefs.getString("medical_id", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
    fun get(key: String): String = read().optString(key, "")
    fun set(key: String, value: String) { val o = read(); o.put(key, value.trim()); Prefs.putString("medical_id", o.toString()) }
    val isEmpty: Boolean get() = fields.all { get(it.first).isEmpty() }

    /** The local emergency number: 911 in the US and Canada, 112 elsewhere. */
    fun emergencyNumber(): String {
        val c = java.util.Locale.getDefault().country
        return if (c == "US" || c == "CA") "911" else if (c == "GB") "999" else "112"
    }
}
