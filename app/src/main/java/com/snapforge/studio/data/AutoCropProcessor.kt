package com.snapforge.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val widthFraction: Float get() = (right - left).coerceIn(0f, 1f)
    val heightFraction: Float get() = (bottom - top).coerceIn(0f, 1f)

    val isMeaningfulCrop: Boolean
        get() = (left > 0.015f || top > 0.015f || right < 0.985f || bottom < 0.985f) &&
            widthFraction >= MIN_CONTENT_FRACTION &&
            heightFraction >= MIN_CONTENT_FRACTION

    companion object {
        const val MIN_CONTENT_FRACTION = 0.22f
        val FULL = NormalizedCropRect(0f, 0f, 1f, 1f)
    }
}

data class AutoCropOutcome(
    val croppedUri: Uri,
    val wasCropped: Boolean,
    val cropRect: NormalizedCropRect
)

class AutoCropProcessor(context: Context) {

    private val appContext = context.applicationContext
    private val autoCropDir = File(appContext.cacheDir, "autocrop").apply { mkdirs() }

    suspend fun autoCropImage(sourceUri: Uri): Result<AutoCropOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val orientedBitmap = decodeOrientedFullBitmap(sourceUri, maxSidePx = 2560)
                ?: throw IllegalStateException("Unable to decode image for Auto Crop.")

            try {
                // Create lightweight downsampled analysis grid (~320 px max side)
                val maxSide = max(orientedBitmap.width, orientedBitmap.height).coerceAtLeast(1)
                val analysisScale = if (maxSide > 320) 320f / maxSide.toFloat() else 1f
                val sampleW = (orientedBitmap.width * analysisScale).roundToInt().coerceAtLeast(16)
                val sampleH = (orientedBitmap.height * analysisScale).roundToInt().coerceAtLeast(16)

                val sampleBitmap = if (sampleW != orientedBitmap.width || sampleH != orientedBitmap.height) {
                    Bitmap.createScaledBitmap(orientedBitmap, sampleW, sampleH, true)
                } else {
                    orientedBitmap
                }

                val pixels = IntArray(sampleW * sampleH)
                sampleBitmap.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
                if (sampleBitmap !== orientedBitmap) {
                    sampleBitmap.recycle()
                }

                val cropRect = detectNormalizedBounds(pixels, sampleW, sampleH)
                if (!cropRect.isMeaningfulCrop) {
                    return@runCatching AutoCropOutcome(
                        croppedUri = sourceUri,
                        wasCropped = false,
                        cropRect = NormalizedCropRect.FULL
                    )
                }

                val cropLeft = (cropRect.left * orientedBitmap.width).roundToInt()
                    .coerceIn(0, orientedBitmap.width - 1)
                val cropTop = (cropRect.top * orientedBitmap.height).roundToInt()
                    .coerceIn(0, orientedBitmap.height - 1)
                val cropRight = (cropRect.right * orientedBitmap.width).roundToInt()
                    .coerceIn(cropLeft + 1, orientedBitmap.width)
                val cropBottom = (cropRect.bottom * orientedBitmap.height).roundToInt()
                    .coerceIn(cropTop + 1, orientedBitmap.height)

                val cropW = (cropRight - cropLeft).coerceAtLeast(1)
                val cropH = (cropBottom - cropTop).coerceAtLeast(1)

                val croppedBitmap = Bitmap.createBitmap(
                    orientedBitmap,
                    cropLeft,
                    cropTop,
                    cropW,
                    cropH
                )

                val outFile = File(autoCropDir, "cropped_${System.currentTimeMillis()}_${sourceUri.hashCode()}.jpg")
                FileOutputStream(outFile).use { out ->
                    croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
                if (croppedBitmap !== orientedBitmap) {
                    croppedBitmap.recycle()
                }

                val croppedUri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    outFile
                )

                AutoCropOutcome(
                    croppedUri = croppedUri,
                    wasCropped = true,
                    cropRect = cropRect
                )
            } finally {
                orientedBitmap.recycle()
            }
        }
    }

    private fun decodeOrientedFullBitmap(uri: Uri, maxSidePx: Int): Bitmap? {
        val resolver = appContext.contentResolver
        val exifRotation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (
            (bounds.outWidth / sampleSize) > maxSidePx * 2 ||
            (bounds.outHeight / sampleSize) > maxSidePx * 2
        ) {
            sampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null

        if (exifRotation == 0) return raw

        val matrix = Matrix().apply { postRotate(exifRotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) {
            raw.recycle()
        }
        return rotated
    }

    companion object {
        /**
         * Pure-Kotlin document & border Auto Crop detector (unit-testable without Android Bitmap mocks).
         *
         * Detects surrounding background (desk/table around a photographed paper document, screenshot
         * letterboxes, or solid whitespace margins) by sampling perimeter border colors & gradient
         * contrast inward from each edge.
         */
        internal fun detectNormalizedBounds(
            argbPixels: IntArray,
            width: Int,
            height: Int
        ): NormalizedCropRect {
            if (width < 12 || height < 12 || argbPixels.size < width * height) {
                return NormalizedCropRect.FULL
            }

            // 1. Estimate dominant border color per edge by averaging outer 2 rows/columns
            val topBg = estimateEdgeColor(argbPixels, width, height, Edge.TOP)
            val bottomBg = estimateEdgeColor(argbPixels, width, height, Edge.BOTTOM)
            val leftBg = estimateEdgeColor(argbPixels, width, height, Edge.LEFT)
            val rightBg = estimateEdgeColor(argbPixels, width, height, Edge.RIGHT)

            // Threshold in RGB Euclidean distance (~0..441). 38 cleanly separates paper from wooden/dark desks & letterboxes.
            val colorThreshold = 38.0
            // Minimum fraction of pixels along a scan line that must differ from the edge background to count as foreground content
            val activeLineRatio = 0.14f

            // Scan Top -> Down
            var topIdx = 0
            val maxTop = (height * 0.42f).roundToInt()
            while (topIdx < maxTop) {
                val fgRatio = rowForegroundRatio(argbPixels, width, topIdx, topBg, colorThreshold)
                if (fgRatio >= activeLineRatio) break
                topIdx++
            }

            // Scan Bottom -> Up
            var bottomIdx = height - 1
            val minBottom = (height * 0.58f).roundToInt()
            while (bottomIdx > minBottom) {
                val fgRatio = rowForegroundRatio(argbPixels, width, bottomIdx, bottomBg, colorThreshold)
                if (fgRatio >= activeLineRatio) break
                bottomIdx--
            }

            // Scan Left -> Right (restricted vertically to [topIdx..bottomIdx])
            var leftIdx = 0
            val maxLeft = (width * 0.42f).roundToInt()
            while (leftIdx < maxLeft) {
                val fgRatio = colForegroundRatio(argbPixels, width, leftIdx, topIdx, bottomIdx, leftBg, colorThreshold)
                if (fgRatio >= activeLineRatio) break
                leftIdx++
            }

            // Scan Right -> Left (restricted vertically to [topIdx..bottomIdx])
            var rightIdx = width - 1
            val minRight = (width * 0.58f).roundToInt()
            while (rightIdx > minRight) {
                val fgRatio = colForegroundRatio(argbPixels, width, rightIdx, topIdx, bottomIdx, rightBg, colorThreshold)
                if (fgRatio >= activeLineRatio) break
                rightIdx--
            }

            if (rightIdx <= leftIdx + 4 || bottomIdx <= topIdx + 4) {
                return NormalizedCropRect.FULL
            }

            // Add a subtle 1.2% breathing pad whenever an edge actually moved inward so text/document edges are never clipped
            val padX = (width * 0.012f).roundToInt().coerceAtLeast(1)
            val padY = (height * 0.012f).roundToInt().coerceAtLeast(1)

            val finalLeft = if (leftIdx > 0) (leftIdx - padX).coerceAtLeast(0) else 0
            val finalTop = if (topIdx > 0) (topIdx - padY).coerceAtLeast(0) else 0
            val finalRight = if (rightIdx < width - 1) (rightIdx + 1 + padX).coerceAtMost(width) else width
            val finalBottom = if (bottomIdx < height - 1) (bottomIdx + 1 + padY).coerceAtMost(height) else height

            val candidate = NormalizedCropRect(
                left = finalLeft.toFloat() / width.toFloat(),
                top = finalTop.toFloat() / height.toFloat(),
                right = finalRight.toFloat() / width.toFloat(),
                bottom = finalBottom.toFloat() / height.toFloat()
            )

            return if (candidate.isMeaningfulCrop) candidate else NormalizedCropRect.FULL
        }

        private enum class Edge { TOP, BOTTOM, LEFT, RIGHT }

        private data class Rgb(val r: Int, val g: Int, val b: Int)

        private fun estimateEdgeColor(
            pixels: IntArray,
            width: Int,
            height: Int,
            edge: Edge
        ): Rgb {
            val rs = ArrayList<Int>()
            val gs = ArrayList<Int>()
            val bs = ArrayList<Int>()

            when (edge) {
                Edge.TOP -> {
                    for (y in 0 until min(2, height)) {
                        for (x in 0 until width step max(1, width / 40)) {
                            val c = pixels[y * width + x]
                            rs.add((c shr 16) and 0xFF)
                            gs.add((c shr 8) and 0xFF)
                            bs.add(c and 0xFF)
                        }
                    }
                }
                Edge.BOTTOM -> {
                    for (y in max(0, height - 2) until height) {
                        for (x in 0 until width step max(1, width / 40)) {
                            val c = pixels[y * width + x]
                            rs.add((c shr 16) and 0xFF)
                            gs.add((c shr 8) and 0xFF)
                            bs.add(c and 0xFF)
                        }
                    }
                }
                Edge.LEFT -> {
                    for (x in 0 until min(2, width)) {
                        for (y in 0 until height step max(1, height / 40)) {
                            val c = pixels[y * width + x]
                            rs.add((c shr 16) and 0xFF)
                            gs.add((c shr 8) and 0xFF)
                            bs.add(c and 0xFF)
                        }
                    }
                }
                Edge.RIGHT -> {
                    for (x in max(0, width - 2) until width) {
                        for (y in 0 until height step max(1, height / 40)) {
                            val c = pixels[y * width + x]
                            rs.add((c shr 16) and 0xFF)
                            gs.add((c shr 8) and 0xFF)
                            bs.add(c and 0xFF)
                        }
                    }
                }
            }

            rs.sort()
            gs.sort()
            bs.sort()
            val mid = rs.size / 2
            return Rgb(
                r = rs.getOrElse(mid) { 255 },
                g = gs.getOrElse(mid) { 255 },
                b = bs.getOrElse(mid) { 255 }
            )
        }

        private fun rowForegroundRatio(
            pixels: IntArray,
            width: Int,
            y: Int,
            bg: Rgb,
            threshold: Double
        ): Float {
            // Ignore outer 4% corners where camera vignette often appears
            val startX = (width * 0.04f).roundToInt()
            val endX = (width * 0.96f).roundToInt().coerceAtLeast(startX + 1)
            var active = 0
            var total = 0
            val rowOffset = y * width
            for (x in startX until endX) {
                val c = pixels[rowOffset + x]
                val dist = colorDistance(c, bg)
                val localGrad = if (x > startX) pixelStepDiff(c, pixels[rowOffset + x - 1]) else 0
                if (dist > threshold || localGrad > 42) {
                    active++
                }
                total++
            }
            return if (total > 0) active.toFloat() / total.toFloat() else 0f
        }

        private fun colForegroundRatio(
            pixels: IntArray,
            width: Int,
            x: Int,
            topY: Int,
            bottomY: Int,
            bg: Rgb,
            threshold: Double
        ): Float {
            val span = (bottomY - topY).coerceAtLeast(1)
            val startY = topY + (span * 0.04f).roundToInt()
            val endY = (bottomY - (span * 0.04f).roundToInt()).coerceAtLeast(startY + 1)
            var active = 0
            var total = 0
            for (y in startY..min(endY, bottomY)) {
                val c = pixels[y * width + x]
                val dist = colorDistance(c, bg)
                val localGrad = if (y > startY) pixelStepDiff(c, pixels[(y - 1) * width + x]) else 0
                if (dist > threshold || localGrad > 42) {
                    active++
                }
                total++
            }
            return if (total > 0) active.toFloat() / total.toFloat() else 0f
        }

        private fun colorDistance(argb: Int, bg: Rgb): Double {
            val dr = (((argb shr 16) and 0xFF) - bg.r).toDouble()
            val dg = (((argb shr 8) and 0xFF) - bg.g).toDouble()
            val db = ((argb and 0xFF) - bg.b).toDouble()
            return sqrt(dr * dr + dg * dg + db * db)
        }

        private fun pixelStepDiff(c1: Int, c2: Int): Int {
            val dr = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            val dg = abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            val db = abs((c1 and 0xFF) - (c2 and 0xFF))
            return max(dr, max(dg, db))
        }
    }
}
