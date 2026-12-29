package com.snapforge.studio.model

import android.net.Uri
import java.util.UUID

data class SelectedImageItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val originalUri: Uri = uri,
    val rotationDegrees: Int = 0,
    val isAutoCropped: Boolean = false,
    val label: String = ""
)

enum class PdfPageSize(val displayName: String, val widthPt: Int, val heightPt: Int) {
    A4("A4 (595 × 842 pt)", 595, 842),
    LETTER("Letter (612 × 792 pt)", 612, 792),
    FIT_IMAGE("Fit to Image", 0, 0)
}

enum class PdfMargin(val displayName: String, val marginPt: Int) {
    NONE("None (0 pt)", 0),
    SMALL("Small (18 pt)", 18),
    STANDARD("Standard (36 pt)", 36)
}

enum class PdfQuality(val displayName: String, val jpegQuality: Int, val maxDimensionPx: Int) {
    HIGH("High (92%)", 92, 2480),
    MEDIUM("Medium (75%)", 75, 1654),
    LOW("Low (55%)", 55, 1240)
}

data class PdfConfig(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val margin: PdfMargin = PdfMargin.SMALL,
    val quality: PdfQuality = PdfQuality.HIGH,
    val fileName: String = "SnapForge_Document",
    val autoCropOnImport: Boolean = false
)

enum class StylePreset(val displayName: String, val promptSuffix: String) {
    PHOTOREALISTIC(
        "Photorealistic",
        "photorealistic, ultra-detailed, natural studio lighting, 8k DSLR photography, sharp focus"
    ),
    ANIME(
        "Anime",
        "vibrant anime illustration, Studio Ghibli and Makoto Shinkai inspired, crisp linework, dramatic lighting"
    ),
    DIGITAL_ART(
        "Digital Art",
        "modern digital concept art, rich colors, cinematic composition, highly detailed illustration"
    ),
    MINIMALIST(
        "Minimalist",
        "clean minimalist design, simple geometric composition, negative space, refined modern aesthetic"
    ),
    RENDER_3D(
        "3D Render",
        "octane 3D render, physically based materials, soft global illumination, Unreal Engine 5 quality"
    )
}

enum class AspectRatioOption(
    val label: String,
    val description: String,
    val widthPx: Int,
    val heightPx: Int,
    val ratioFloat: Float
) {
    SQUARE("1:1", "Square", 1024, 1024, 1f),
    LANDSCAPE("16:9", "Wide", 1280, 720, 16f / 9f),
    PORTRAIT("9:16", "Tall", 720, 1280, 9f / 16f)
}

enum class AiProvider(val displayName: String, val requiresKey: Boolean, val subtitle: String) {
    POLLINATIONS(
        "Pollinations AI (Free / No Key)",
        false,
        "Works immediately out of the box with zero setup"
    ),
    GEMINI(
        "Google Gemini Image API",
        true,
        "Uses your Gemini API key with Nano Banana / Imagen models"
    ),
    HUGGING_FACE(
        "Hugging Face Inference API",
        true,
        "Uses your Hugging Face access token (FLUX.1-schnell)"
    )
}

enum class CreationType {
    PDF,
    IMAGE
}

data class CreationRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: CreationType,
    val mediaStoreUri: String,
    val localCachePath: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val subtitle: String = ""
)
