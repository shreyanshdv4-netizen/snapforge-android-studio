package com.snapforge.studio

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
}
