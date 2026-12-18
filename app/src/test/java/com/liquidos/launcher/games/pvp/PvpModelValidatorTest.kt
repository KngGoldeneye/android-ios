package com.liquidos.launcher.games.pvp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PvpModelValidatorTest {
    private fun layer(inn: Int, out: Int, act: String = "tanh", fill: Double = 0.1) = JSONObject().put("in", inn).put("out", out).put("act", act)
        .put("w", JSONArray().also { a -> repeat(inn * out) { a.put(fill) } }).put("b", JSONArray().also { a -> repeat(out) { a.put(0.0) } })
    private fun model(layers: List<JSONObject> = listOf(layer(27, 20, "linear"))) = JSONObject().put("pvpModel", 1).put("format", "mlp-v1").put("name", "test-bot")
        .put("engine", 1).put("obsSpec", "obs-v1-27").put("actSpec", "act-v1-20").put("layers", JSONArray(layers))
    private fun reject(o: JSONObject, why: String) { val v = PvpModelValidator.validate(o); assertFalse("$why should be rejected", v.ok); assertNotNull("$why has a reason", v.error) }

    // ------------------------------------------------------------------ the real trained model (also validated by models/models.js and training/validate_model.py)
    @Test fun theRealTrainedModelIsAccepted() {
        val text = javaClass.getResource("/pvp/hunter.model.json")!!.readText()
        val v = PvpModelValidator.validateText(text); assertTrue(v.error, v.ok); assertTrue(v.params in 1..PvpModelValidator.MAX_PARAMS); assertEquals(64, v.sha256.length)
    }
    @Test fun theSameBytesAlwaysGiveTheSameHash() {
        val t = model().toString(); assertEquals(PvpModelValidator.validateText(t).sha256, PvpModelValidator.validateText(t).sha256)
    }

    // ------------------------------------------------------------------ structure
    @Test fun aMinimalValidModelIsAccepted() { val v = PvpModelValidator.validate(model()); assertTrue(v.error, v.ok); assertEquals(27 * 20 + 20, v.params) }
    @Test fun aMultiLayerModelWithAllActivationsIsAccepted() = assertTrue(PvpModelValidator.validate(model(listOf(layer(27, 32, "tanh"), layer(32, 16, "relu"), layer(16, 20, "linear")))).ok)
    @Test fun theLargestLegalModelIsAcceptedAndStaysPhoneSized() {
        val v = PvpModelValidator.validate(model(listOf(layer(27, 64), layer(64, 64), layer(64, 64), layer(64, 20, "linear"))))
        assertTrue(v.error, v.ok); assertTrue(v.params <= PvpModelValidator.MAX_PARAMS)
    }
    @Test fun unknownFieldsAreRejectedEverywhere() {
        reject(model().put("extra", 1), "unknown top-level field")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).put("evil", 1) }, "unknown layer field")
        reject(model().put("meta", JSONObject().put("script", "x")), "unknown meta field")
    }
    @Test fun versionFormatEngineAndLayoutMismatchesAreRejected() {
        reject(model().put("pvpModel", 2), "version"); reject(model().put("format", "cnn-v1"), "format"); reject(model().put("engine", 2), "engine")
        reject(model().put("obsSpec", "obs-v1-26"), "obs spec"); reject(model().put("actSpec", "act-v1-19"), "act spec")
    }
    @Test fun badNamesAreRejected() {
        reject(model().put("name", ""), "empty name"); reject(model().put("name", "   "), "blank name"); reject(model().put("name", "x".repeat(41)), "long name"); reject(model().put("name", 5), "non-text name")
    }
    @Test fun layerCountSizesAndChainingAreEnforced() {
        reject(model(emptyList()), "no layers"); reject(model(List(5) { layer(27, 27) }.dropLast(1) + layer(27, 27) + layer(27, 20)), "five layers")
        reject(model(listOf(layer(27, 65), layer(65, 20))), "dimension 65"); reject(model(listOf(layer(27, 0), layer(0, 20))), "dimension 0")
        reject(model(listOf(layer(26, 20))), "first layer must take 27 inputs"); reject(model(listOf(layer(27, 10), layer(11, 20))), "input does not match previous output")
        reject(model(listOf(layer(27, 19))), "last layer must output 20")
    }
    @Test fun weightsAndBiasesMustHaveTheRightLengthAndType() {
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").remove(0) }, "short weights")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("b").put(0.0) }, "long biases")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").put(0, "1.0") }, "string weight")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").put(0, true) }, "boolean weight")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").put(0, JSONObject.NULL) }, "null weight")
    }
    @Test fun weightsOutsideTheAllowedRangeAreRejected() {
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").put(0, 100.5) }, "|w| > 100")
        reject(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("b").put(0, -1e308) }, "huge bias")
        assertTrue(PvpModelValidator.validate(model().also { it.getJSONArray("layers").getJSONObject(0).getJSONArray("w").put(0, 100.0) }).ok)   // the limit itself is allowed
    }
    @Test fun unsupportedActivationsAreRejected() {
        reject(model(listOf(layer(27, 20, "sigmoid"))), "sigmoid"); reject(model(listOf(layer(27, 20, "eval(1)"))), "code-like activation")
    }
    @Test fun metaIsOptionalButStrict() {
        assertTrue(PvpModelValidator.validate(model().put("meta", JSONObject().put("trainer", "es-v1").put("seed", 7).put("winRate", 0.61).put("note", "ok"))).ok)
        reject(model().put("meta", JSONObject().put("trainer", "x".repeat(41))), "long trainer text"); reject(model().put("meta", JSONObject().put("seed", "seven")), "text where a number belongs")
        reject(model().put("meta", "nope"), "meta not an object")
    }

    // ------------------------------------------------------------------ raw text
    @Test fun invalidJsonAndOversizedTextAreRejectedWithoutThrowing() {
        assertFalse(PvpModelValidator.validateText("not json").ok); assertFalse(PvpModelValidator.validateText("").ok); assertFalse(PvpModelValidator.validateText("[1,2,3]").ok)
        val big = PvpModelValidator.validateText(" ".repeat(PvpModelValidator.MAX_BYTES + 1)); assertFalse(big.ok); assertTrue(big.error!!.contains("larger"))
    }
    @Test fun aRejectedModelNeverCarriesAHash() { assertEquals("", PvpModelValidator.validateText(model().put("engine", 9).toString()).sha256) }
    @Test fun nestedGarbageDoesNotCrashTheValidator() {
        for (s in listOf("{\"pvpModel\":1,\"layers\":5}", "{\"pvpModel\":1,\"format\":\"mlp-v1\",\"engine\":1,\"obsSpec\":\"obs-v1-27\",\"actSpec\":\"act-v1-20\",\"name\":\"n\",\"layers\":[1,2]}", "{\"layers\":[[[[]]]]}"))
            assertFalse(s, PvpModelValidator.validateText(s).ok)
    }
}
