package com.snapforge.studio

import com.snapforge.studio.model.AiProvider
import com.snapforge.studio.model.AspectRatioOption
import com.snapforge.studio.model.PdfConfig
import com.snapforge.studio.model.PdfMargin
import com.snapforge.studio.model.PdfPageSize
import com.snapforge.studio.model.PdfQuality
import com.snapforge.studio.model.StylePreset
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
}
