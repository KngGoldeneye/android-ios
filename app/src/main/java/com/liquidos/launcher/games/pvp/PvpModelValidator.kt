package com.liquidos.launcher.games.pvp

import org.json.JSONArray
import org.json.JSONObject

/**
 * Kotlin mirror of the strict model validator in models/models.js. A model is numbers in a fixed JSON shape and is never executed.
 * Limits: 256 KB of text, 1-4 layers, each size 1-64, <= 20,000 parameters, finite numbers with |x| <= 100, known activations, no unknown fields.
 */
object PvpModelValidator {
    const val N_OBS = 27; const val N_ACT = 20; const val OBS_SPEC = "obs-v1-27"; const val ACT_SPEC = "act-v1-20"; const val ENGINE = 1
    const val MAX_BYTES = 256 * 1024; const val MAX_LAYERS = 4; const val MAX_DIM = 64; const val MAX_PARAMS = 20000; const val MAX_W = 100.0; const val MAX_MACS = 20000
    private val TOP = setOf("pvpModel", "format", "name", "engine", "obsSpec", "actSpec", "layers", "meta")
    private val LAYER = setOf("in", "out", "act", "w", "b")
    private val ACTS = setOf("tanh", "relu", "linear")
    private val META_TEXT = mapOf("trainer" to 40, "baseline" to 40, "scenarios" to 40, "note" to 80)
    private val META_NUM = setOf("seed", "generations", "winRate", "games", "engine", "trainedAt")

    data class Verdict(val ok: Boolean, val error: String? = null, val params: Int = 0, val sha256: String = "")

    fun validateText(text: String): Verdict {
        if (text.length > MAX_BYTES) return Verdict(false, "file is larger than ${MAX_BYTES / 1024} KB")
        val o = try { JSONObject(text) } catch (_: Exception) { return Verdict(false, "not valid JSON") }
        val v = validate(o); return if (v.ok) v.copy(sha256 = AtomicFiles.sha256(text.toByteArray())) else v
    }

    private fun isInt(o: JSONObject, k: String): Int? { if (!o.has(k)) return null; val v = o.opt(k); return if (v is Int) v else if (v is Long && v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else if (v is Double && v == Math.floor(v) && !v.isInfinite()) v.toInt() else null }
    private fun fail(m: String) = Verdict(false, m)

    fun validate(o: JSONObject): Verdict {
        try {
            for (k in o.keys()) if (k !in TOP) return fail("model has an unknown field")
            if (isInt(o, "pvpModel") != 1) return fail("unsupported model version")
            if (o.opt("format") != "mlp-v1") return fail("unsupported model format")
            if (isInt(o, "engine") != ENGINE) return fail("made for a different engine version")
            if (o.opt("obsSpec") != OBS_SPEC || o.opt("actSpec") != ACT_SPEC) return fail("observation or action layout does not match")
            val name = o.opt("name") as? String ?: return fail("name must be text"); if (name.trim().length !in 1..40) return fail("name must be 1 to 40 characters")
            val layers = o.opt("layers") as? JSONArray ?: return fail("layers must be a list"); if (layers.length() !in 1..MAX_LAYERS) return fail("1 to $MAX_LAYERS layers are allowed")
            var prev = N_OBS; var params = 0; var macs = 0
            for (i in 0 until layers.length()) {
                val l = layers.opt(i) as? JSONObject ?: return fail("layer $i is invalid")
                for (k in l.keys()) if (k !in LAYER) return fail("layer $i has an unknown field")
                val inn = isInt(l, "in") ?: return fail("layer $i size"); val out = isInt(l, "out") ?: return fail("layer $i size")
                if (inn !in 1..MAX_DIM || out !in 1..MAX_DIM) return fail("layer $i size must be 1 to $MAX_DIM")
                if (inn != prev) return fail("layer $i input size does not match the previous layer")
                if (l.opt("act") !in ACTS) return fail("layer $i has an unsupported activation")
                val w = l.opt("w") as? JSONArray ?: return fail("layer $i weights"); val b = l.opt("b") as? JSONArray ?: return fail("layer $i biases")
                if (w.length() != inn * out) return fail("layer $i weights have the wrong length"); if (b.length() != out) return fail("layer $i biases have the wrong length")
                params += w.length() + b.length(); macs += w.length(); if (params > MAX_PARAMS) return fail("too many parameters")
                for (arr in listOf(w, b)) for (k in 0 until arr.length()) { val x = arr.opt(k); if (x !is Number || x is Boolean) return fail("layer $i has a value that is not a number"); val d = x.toDouble(); if (d.isNaN() || d.isInfinite() || Math.abs(d) > MAX_W) return fail("layer $i has a number outside the allowed range") }
                prev = out
            }
            if (prev != N_ACT) return fail("the last layer must produce $N_ACT outputs"); if (macs > MAX_MACS) return fail("too slow for a phone")
            if (o.has("meta")) {
                val m = o.opt("meta") as? JSONObject ?: return fail("meta must be an object")
                for (k in m.keys()) { val v = m.opt(k); when { k in META_NUM -> if (v !is Number || v.toDouble().isNaN() || v.toDouble().isInfinite()) return fail("meta.$k must be a number"); k in META_TEXT -> if (v !is String || v.length > META_TEXT[k]!!) return fail("meta.$k must be short text"); else -> return fail("meta has an unknown field") } }
            }
            return Verdict(true, params = params)
        } catch (_: Exception) { return fail("could not read the model") }
    }
}
