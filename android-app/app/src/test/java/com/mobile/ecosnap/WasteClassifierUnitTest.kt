package com.mobile.ecosnap

import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier.RawCategoryScore
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.ai.ModelManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WasteClassifierUnitTest {
    @Test
    fun bundledModelPassesUpdateChecks() {
        val model = File("src/main/assets/waste_classifier.tflite")
        ModelManager.verify(model, ModelManager.digest(model))
        assertThrows(IllegalArgumentException::class.java) { ModelManager.verify(model, "0".repeat(64)) }
    }


    @Test
    fun `canonical 8 waste codes match bundled assets labels txt`() {
        val expected = listOf(
            "plastic",
            "paper",
            "metal",
            "glass",
            "organic",
            "battery",
            "electronics",
            "general",
        )
        assertEquals(expected, WasteCatalog.CANONICAL_CODES)
        assertEquals(expected, WasteCatalog.all.map { it.code })
        assertEquals(expected + "textile" + "not_waste", WasteCatalog.MODEL_LABELS)

        val labelsFile = File("src/main/assets/labels.txt")
        if (labelsFile.isFile) {
            val lines = labelsFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
            assertEquals(expected + "textile" + "not_waste", lines)
        }
    }

    @Test
    fun `normalizeCategoryCode resolves canonical names, indexed labels, aliases and fallback index`() {
        assertEquals("plastic", WasteCatalog.normalizeCategoryCode("plastic"))
        assertEquals("battery", WasteCatalog.normalizeCategoryCode("5 battery"))
        assertEquals("electronics", WasteCatalog.normalizeCategoryCode("06: E-Waste"))
        assertEquals("paper", WasteCatalog.normalizeCategoryCode("Cardboard"))
        assertEquals("organic", WasteCatalog.normalizeCategoryCode("biological"))
        assertEquals("general", WasteCatalog.normalizeCategoryCode("trash"))
        assertEquals("glass", WasteCatalog.normalizeCategoryCode(rawLabel = "", fallbackIndex = 3))
        assertNull(WasteCatalog.normalizeCategoryCode(rawLabel = "unknown_object", fallbackIndex = -1))
    }

    @Test
    fun `buildPredictionFromRawScores preserves real probabilities without fake clamping`() {
        val predHigh = OnDeviceWasteClassifier.buildPredictionFromRawScores(
            rawScores = listOf(
                RawCategoryScore(categoryName = "plastic", displayName = null, index = 0, score = 0.91234f),
                RawCategoryScore(categoryName = "glass", displayName = null, index = 3, score = 0.061f),
                RawCategoryScore(categoryName = "metal", displayName = null, index = 2, score = 0.018f),
            ),
            modelVersion = "mobilenetv3_v1.1.0",
            inferenceMs = 23L,
            jpegBytes = byteArrayOf(1, 2, 3),
        )

        assertEquals("plastic", predHigh.categoryCode)
        assertEquals(0.9123, predHigh.confidence01, 0.0001)
        assertTrue(predHigh.isRewardEligible)
        assertFalse(predHigh.isLowConfidence)
        assertEquals(2, predHigh.alternatives.size)
        assertEquals("glass", predHigh.alternatives[0].first)
        assertEquals("metal", predHigh.alternatives[1].first)
        assertEquals("mobilenetv3_v1.1.0", predHigh.modelVersion)
        assertEquals(23L, predHigh.inferenceMs)

        // Xác suất thấp thật (VD: 0.41) được giữ nguyên thay vì bị ép vào khoảng 76..94%
        val predLow = OnDeviceWasteClassifier.buildPredictionFromRawScores(
            rawScores = listOf(
                RawCategoryScore(categoryName = "general", displayName = null, index = 7, score = 0.41f),
                RawCategoryScore(categoryName = "paper", displayName = null, index = 1, score = 0.34f),
            ),
            modelVersion = "mobilenetv3_v1.0.0",
            inferenceMs = 19L,
            jpegBytes = byteArrayOf(4, 5),
        )
        assertEquals("general", predLow.categoryCode)
        assertEquals(0.41, predLow.confidence01, 0.0001)
        assertTrue(predLow.isLowConfidence)
        assertFalse(predLow.isRewardEligible)
    }

    @Test
    fun `not_waste is recognised by name and index and is never offered as an alternative`() {
        assertEquals("not_waste", WasteCatalog.normalizeCategoryCode("not_waste"))
        assertEquals("not_waste", WasteCatalog.normalizeCategoryCode(rawLabel = "", fallbackIndex = 9))

        val notWaste = OnDeviceWasteClassifier.buildPredictionFromRawScores(
            rawScores = listOf(
                RawCategoryScore(categoryName = "not_waste", displayName = null, index = 8, score = 0.9f),
                RawCategoryScore(categoryName = "general", displayName = null, index = 7, score = 0.05f),
            ),
            modelVersion = "mobilenetv3_v1.0.0",
            inferenceMs = 10L,
            jpegBytes = byteArrayOf(),
        )
        assertTrue(notWaste.isNotWaste)

        val waste = OnDeviceWasteClassifier.buildPredictionFromRawScores(
            rawScores = listOf(
                RawCategoryScore(categoryName = "plastic", displayName = null, index = 0, score = 0.7f),
                RawCategoryScore(categoryName = "not_waste", displayName = null, index = 8, score = 0.2f),
                RawCategoryScore(categoryName = "glass", displayName = null, index = 3, score = 0.1f),
            ),
            modelVersion = "mobilenetv3_v1.0.0",
            inferenceMs = 10L,
            jpegBytes = byteArrayOf(),
        )
        assertFalse(waste.isNotWaste)
        assertEquals(listOf("glass"), waste.alternatives.map { it.first })
    }

    @Test
    fun `textile is model only and is never offered as an alternative`() {
        assertEquals("textile", WasteCatalog.normalizeCategoryCode("clothes"))
        assertEquals("textile", WasteCatalog.normalizeCategoryCode(rawLabel = "", fallbackIndex = 8))
        assertFalse(WasteCatalog.all.any { it.code == "textile" })

        fun predict(vararg scores: Pair<String, Float>) = OnDeviceWasteClassifier.buildPredictionFromRawScores(
            rawScores = scores.map { (name, score) -> RawCategoryScore(name, null, -1, score) },
            modelVersion = "mobilenetv3_v1.1.0",
            inferenceMs = 10L,
            jpegBytes = byteArrayOf(),
        )
        val textile = predict("textile" to 0.9f, "general" to 0.05f)
        assertTrue(textile.isTextile)
        assertFalse(textile.isNotWaste)

        val paper = predict("paper" to 0.7f, "textile" to 0.2f, "plastic" to 0.1f)
        assertFalse(paper.isTextile)
        assertEquals(listOf("plastic"), paper.alternatives.map { it.first })
    }

    @Test
    fun `buildPredictionFromRawScores throws ClassifierUnavailableException when output is empty or unmapped`() {
        assertThrows(OnDeviceWasteClassifier.ClassifierUnavailableException::class.java) {
            OnDeviceWasteClassifier.buildPredictionFromRawScores(
                rawScores = emptyList(),
                modelVersion = "mobilenetv3_v1.0.0",
                inferenceMs = 10L,
                jpegBytes = byteArrayOf(),
            )
        }
    }
}
