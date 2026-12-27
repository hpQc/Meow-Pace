package com.infinite.progress.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatmapColorUtilsTest {

    @Test
    fun normalizeHexColor_validFormats() {
        assertEquals("#2E7D32", normalizeHexColor("#2e7d32"))
        assertEquals("#2E7D32", normalizeHexColor("2e7d32"))
        assertEquals("#2E7D32", normalizeHexColor("  #2E7D32  "))
        assertEquals("#FF00AA", normalizeHexColor("#f0a"))
        assertEquals("#112233", normalizeHexColor("123"))
    }

    @Test
    fun normalizeHexColor_invalidFormats() {
        assertNull(normalizeHexColor(null))
        assertNull(normalizeHexColor(""))
        assertNull(normalizeHexColor("#"))
        assertNull(normalizeHexColor("#12345"))
        assertNull(normalizeHexColor("#1234567"))
        assertNull(normalizeHexColor("#GGGGGG"))
        assertNull(normalizeHexColor("not-a-color"))
    }

    @Test
    fun presetsAndParse_areValid() {
        assertTrue(HEATMAP_COLOR_PRESETS.isNotEmpty())
        HEATMAP_COLOR_PRESETS.forEach { preset ->
            val normalized = normalizeHexColor(preset.hex)
            assertEquals(preset.hex, normalized)
            assertNotNull(parseHexColorOrNull(preset.hex))
        }
    }
}
