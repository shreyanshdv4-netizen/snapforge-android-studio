package com.snapforge.studio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.snapforge.studio.model.PdfConfig
import com.snapforge.studio.model.PdfPageSize
import com.snapforge.studio.model.PdfQuality
import com.snapforge.studio.model.SelectedImageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PdfConverterService(context: Context) {

    private val appContext = context.applicationContext

    suspend fun generatePdf(
        images: List<SelectedImageItem>,
        config: PdfConfig,
        onProgress: (currentPage: Int, totalPages: Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(images.isNotEmpty()) { "Select at least one image to generate a PDF." }

            val pdfDocument = PdfDocument()
            val outDir = File(appContext.cacheDir, "pdf_staging").apply { mkdirs() }
            val tempPdfFile = File(outDir, "staging_${System.currentTimeMillis()}.pdf")

            try {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

                images.forEachIndexed { index, item ->
                    coroutineContext.ensureActive()
                    onProgress(index + 1, images.size)

                    val processedBitmap = decodeOrientedAndCompressedBitmap(
                        uri = item.uri,
                        extraRotationDegrees = item.rotationDegrees,
                        quality = config.quality
                    ) ?: throw IllegalStateException("Could not decode image #${index + 1}")

                    try {
                        val marginPt = config.margin.marginPt
                        val (pageWidth, pageHeight) = when (config.pageSize) {
                            PdfPageSize.A4 -> config.pageSize.widthPt to config.pageSize.heightPt
                            PdfPageSize.LETTER -> config.pageSize.widthPt to config.pageSize.heightPt
                            PdfPageSize.FIT_IMAGE -> {
                                // Scale Fit-to-Image pages cleanly around 720 pt max dimension
                                val maxSide = max(processedBitmap.width, processedBitmap.height).coerceAtLeast(1)
                                val scale = if (maxSide > 1200) 1200f / maxSide else 1f
                                val contentW = (processedBitmap.width * scale).roundToInt().coerceAtLeast(100)
                                val contentH = (processedBitmap.height * scale).roundToInt().coerceAtLeast(100)
                                (contentW + marginPt * 2) to (contentH + marginPt * 2)
                            }
                        }

                        val pageInfo = PdfDocument.PageInfo.Builder(
                            pageWidth,
                            pageHeight,
                            index + 1
                        ).create()

                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawColor(Color.WHITE)

                        val availWidth = (pageWidth - marginPt * 2).coerceAtLeast(1).toFloat()
                        val availHeight = (pageHeight - marginPt * 2).coerceAtLeast(1).toFloat()

                        val bmpW = processedBitmap.width.toFloat()
                        val bmpH = processedBitmap.height.toFloat()
                        val fitScale = min(availWidth / bmpW, availHeight / bmpH)

                        val drawW = bmpW * fitScale
                        val drawH = bmpH * fitScale
                        val left = marginPt + (availWidth - drawW) / 2f
                        val top = marginPt + (availHeight - drawH) / 2f

                        val destRect = RectF(left, top, left + drawW, top + drawH)
                        canvas.drawBitmap(processedBitmap, null, destRect, paint)

                        pdfDocument.finishPage(page)
                    } finally {
                        processedBitmap.recycle()
                    }
                }

                FileOutputStream(tempPdfFile).use { outStream ->
                    pdfDocument.writeTo(outStream)
                }
            } finally {
                pdfDocument.close()
            }

            tempPdfFile
        }
    }

    private fun decodeOrientedAndCompressedBitmap(
        uri: Uri,
        extraRotationDegrees: Int,
        quality: PdfQuality
    ): Bitmap? {
        val resolver = appContext.contentResolver

        // Read EXIF orientation first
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

        // Read bounds only
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return null
        }

        val maxTarget = quality.maxDimensionPx
        var inSampleSize = 1
        while (
            (boundsOptions.outWidth / inSampleSize) > maxTarget * 2 ||
            (boundsOptions.outHeight / inSampleSize) > maxTarget * 2
        ) {
            inSampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val rawBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        val totalRotation = ((exifRotation + extraRotationDegrees) % 360 + 360) % 360
        val maxRawSide = max(rawBitmap.width, rawBitmap.height)
        val resizeFactor = if (maxRawSide > maxTarget) {
            maxTarget.toFloat() / maxRawSide.toFloat()
        } else {
            1f
        }

        val transformedBitmap = if (totalRotation != 0 || resizeFactor < 1f) {
            val matrix = Matrix().apply {
                if (resizeFactor < 1f) {
                    postScale(resizeFactor, resizeFactor)
                }
                if (totalRotation != 0) {
                    postRotate(totalRotation.toFloat())
                }
            }
            val created = Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                true
            )
            if (created !== rawBitmap) {
                rawBitmap.recycle()
            }
            created
        } else {
            rawBitmap
        }

        // Apply requested JPEG compression quality so Low/Medium/High meaningfully optimizes PDF size
        val jpegBytes = ByteArrayOutputStream().use { bos ->
            // Composite onto white background before JPEG compression in case source PNG had alpha
            val opaque = Bitmap.createBitmap(
                transformedBitmap.width,
                transformedBitmap.height,
                Bitmap.Config.RGB_565
            )
            val canvas = android.graphics.Canvas(opaque)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(transformedBitmap, 0f, 0f, null)
            transformedBitmap.recycle()

            opaque.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, bos)
            opaque.recycle()
            bos.toByteArray()
        }

        return BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
    }
}
