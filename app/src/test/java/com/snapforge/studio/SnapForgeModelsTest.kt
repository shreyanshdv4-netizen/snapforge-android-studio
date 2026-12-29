package com.snapforge.studio

import com.snapforge.studio.data.AutoCropProcessor
import com.snapforge.studio.model.AiProvider
import com.snapforge.studio.model.AspectRatioOption
import com.snapforge.studio.model.PdfConfig
import com.snapforge.studio.model.PdfMargin
import com.snapforge.studio.model.PdfPageSize
import com.snapforge.studio.model.PdfQuality
import com.snapforge.studio.model.StylePreset
import com.snapforge.studio.update.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapForgeModelsTest {

    @Test
    fun defaultPdfConfigUsesA4SmallMarginHighQuality() {
        val config = PdfConfig()
        assertEquals(PdfPageSize.A4, config.pageSize)
        assertEquals(595, config.pageSize.widthPt)
        assertEquals(842, config.pageSize.heightPt)
        assertEquals(PdfMargin.SMALL, config.margin)
        assertEquals(PdfQuality.HIGH, config.quality)
        assertFalse(config.autoCropOnImport)
    }

    @Test
    fun pollinationsProviderRequiresNoKeyByDefault() {
        assertFalse(AiProvider.POLLINATIONS.requiresKey)
        assertTrue(AiProvider.GEMINI.requiresKey)
        assertTrue(AiProvider.HUGGING_FACE.requiresKey)
    }

    @Test
    fun stylePresetsAndAspectRatiosCoverRequiredOptions() {
        assertEquals(5, StylePreset.entries.size)
        assertEquals(3, AspectRatioOption.entries.size)
        assertEquals(1024, AspectRatioOption.SQUARE.widthPx)
        assertEquals(1280, AspectRatioOption.LANDSCAPE.widthPx)
        assertEquals(1280, AspectRatioOption.PORTRAIT.heightPx)
    }

    @Test
    fun updateVersionComparisonDetectsNewerVersionCodeAndSemVer() {
        assertTrue(AppUpdateManager.isRemoteNewer(105, "1.1.5", 104, "1.1.4"))
        assertFalse(AppUpdateManager.isRemoteNewer(104, "1.1.4", 104, "1.1.4"))
        assertFalse(AppUpdateManager.isRemoteNewer(103, "1.1.3", 104, "1.1.4"))
        assertTrue(AppUpdateManager.isRemoteNewer(0, "v1.2.0", 2, "1.1.0"))
        assertTrue(AppUpdateManager.isRemoteNewer(0, "1.1.10", 2, "1.1.2"))
        assertFalse(AppUpdateManager.isRemoteNewer(0, "1.1.0", 2, "1.1.0"))
    }

    @Test
    fun autoCropDetectsDocumentInsideDarkBackgroundMargins() {
        val width = 100
        val height = 100
        val darkDesk = (0xFF shl 24) or (0x22 shl 16) or (0x24 shl 8) or 0x28
        val whitePaper = (0xFF shl 24) or (0xF8 shl 16) or (0xF8 shl 8) or 0xF8

        val pixels = IntArray(width * height) { darkDesk }
        // Place white paper rectangle from x=[20..79], y=[15..84]
        for (y in 15..84) {
            for (x in 20..79) {
                pixels[y * width + x] = whitePaper
            }
        }

        val bounds = AutoCropProcessor.detectNormalizedBounds(pixels, width, height)
        assertTrue(bounds.isMeaningfulCrop)
        assertTrue(bounds.left in 0.16f..0.22f)
        assertTrue(bounds.top in 0.11f..0.17f)
        assertTrue(bounds.right in 0.78f..0.84f)
        assertTrue(bounds.bottom in 0.83f..0.89f)
    }

    @Test
    fun autoCropLeavesUniformImageUncropped() {
        val width = 80
        val height = 80
        val solid = (0xFF shl 24) or (0xEE shl 16) or (0xEE shl 8) or 0xEE
        val pixels = IntArray(width * height) { solid }

        val bounds = AutoCropProcessor.detectNormalizedBounds(pixels, width, height)
        assertFalse(bounds.isMeaningfulCrop)
        assertEquals(0f, bounds.left, 0.001f)
        assertEquals(1f, bounds.right, 0.001f)
    }
}
