package com.app.plothole.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class PaveNetParityTest {

    @Test
    fun v1CnnMatchesGoldenParityVectorsWithinTolerance() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appAssets = instrumentation.targetContext.assets
        val testAssets = instrumentation.context.assets

        assertTrue(
            "AiEngine.initModel failed to load v1.0-cnn ONNX model",
            AiEngine.initModel(appAssets)
        )

        val jsonText = testAssets.open("golden_parity_vectors.json")
            .bufferedReader()
            .use { it.readText() }
        val root = JSONObject(jsonText)
        val vectors = root.getJSONArray("vectors")
        assertEquals("Expected 5 golden parity vectors", 5, vectors.length())

        val tolerance = 1e-4f

        for (i in 0 until vectors.length()) {
            val vec = vectors.getJSONObject(i)
            val name = vec.getString("name")
            val speedKmh = vec.getDouble("speed_kmh").toFloat()
            val expectedClass = vec.getInt("expected_ri_class")

            val wfArray = vec.getJSONArray("waveform_z_50")
            assertEquals("Vector $name must have 50 samples", 50, wfArray.length())
            val waveform = FloatArray(50) { idx -> wfArray.getDouble(idx).toFloat() }

            val expectedLogitsArr = vec.getJSONArray("expected_logits")
            assertEquals("Vector $name must have 4 logits", 4, expectedLogitsArr.length())
            val expectedLogits = FloatArray(4) { idx -> expectedLogitsArr.getDouble(idx).toFloat() }

            val actualLogits = AiEngine.predictLogits(waveform, speedKmh)
            assertNotNull("predictLogits returned null for $name", actualLogits)
            assertEquals("Logit count mismatch for $name", 4, actualLogits!!.size)

            for (c in 0 until 4) {
                val diff = abs(actualLogits[c] - expectedLogits[c])
                assertTrue(
                    "Vector $name logit[$c] drift $diff >= $tolerance " +
                            "(expected=${expectedLogits[c]}, actual=${actualLogits[c]})",
                    diff < tolerance
                )
            }

            val actualClass = AiEngine.predict(waveform, speedKmh)
            assertEquals("ri_class argmax mismatch for $name", expectedClass, actualClass)
        }
    }
}