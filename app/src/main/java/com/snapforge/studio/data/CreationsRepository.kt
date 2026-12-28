package com.snapforge.studio.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.snapforge.studio.model.CreationRecord
import com.snapforge.studio.model.CreationType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class CreationsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE)
    private val creationsDir = File(appContext.filesDir, "creations").apply { mkdirs() }
    private val cameraDir = File(appContext.cacheDir, "camera").apply { mkdirs() }

    private val _creationsFlow = MutableStateFlow(loadRecords())
    val creationsFlow: StateFlow<List<CreationRecord>> = _creationsFlow.asStateFlow()

    fun createTempCameraImageUri(): Uri {
        val tempFile = File(cameraDir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            tempFile
        )
    }

    suspend fun saveGeneratedBitmapToGallery(
        bitmap: Bitmap,
        promptSummary: String,
        providerLabel: String
    ): Result<CreationRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val sanitizedPrompt = promptSummary
                .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
                .trim()
                .take(28)
                .replace(Regex("\\s+"), "_")
                .ifEmpty { "AI_Art" }

            val fileName = "SnapForge_${sanitizedPrompt}_${System.currentTimeMillis()}.png"

            // Save local copy inside app creations dir for instant FileProvider sharing & PDF import
            val localFile = File(creationsDir, fileName)
            FileOutputStream(localFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }

            // Save to Android 11+ MediaStore.Images without WRITE_EXTERNAL_STORAGE
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/SnapForgeStudio"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val insertedUri = resolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IllegalStateException("Unable to create MediaStore Images entry")

            resolver.openOutputStream(insertedUri)?.use { out ->
                localFile.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Unable to write image stream to Gallery")

            val completeValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, completeValues, null, null)

            val record = CreationRecord(
                title = fileName,
                type = CreationType.IMAGE,
                mediaStoreUri = insertedUri.toString(),
                localCachePath = localFile.absolutePath,
                mimeType = "image/png",
                sizeBytes = localFile.length(),
                subtitle = "$providerLabel • ${bitmap.width}×${bitmap.height}"
            )
            addRecord(record)
            record
        }
    }

    suspend fun savePdfFileToDownloads(
        sourcePdfFile: File,
        requestedFileName: String,
        pageCount: Int,
        pageSizeLabel: String
    ): Result<CreationRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = requestedFileName
                .removeSuffix(".pdf")
                .removeSuffix(".PDF")
                .replace(Regex("[^A-Za-z0-9_\\- ()]"), "_")
                .trim()
                .ifEmpty { "SnapForge_Document_${System.currentTimeMillis()}" }

            val finalFileName = "$cleanBase.pdf"

            // Keep an app-scoped FileProvider copy for zero-friction Open/Share intents
            val localCopy = File(creationsDir, "${System.currentTimeMillis()}_$finalFileName")
            sourcePdfFile.copyTo(localCopy, overwrite = true)

            // Save directly to device Downloads folder via Android 11+ MediaStore.Downloads
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalFileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val downloadUri = resolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IllegalStateException("Failed to create MediaStore.Downloads entry")

            resolver.openOutputStream(downloadUri)?.use { out ->
                localCopy.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Failed to write PDF to Downloads")

            val completeValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(downloadUri, completeValues, null, null)

            val record = CreationRecord(
                title = finalFileName,
                type = CreationType.PDF,
                mediaStoreUri = downloadUri.toString(),
                localCachePath = localCopy.absolutePath,
                mimeType = "application/pdf",
                sizeBytes = localCopy.length(),
                subtitle = "$pageCount page${if (pageCount == 1) "" else "s"} • $pageSizeLabel • Saved to Downloads"
            )
            addRecord(record)
            record
        }
    }

    fun getShareableFileProviderUri(record: CreationRecord): Uri {
        val localPath = record.localCachePath
        if (!localPath.isNullOrBlank()) {
            val file = File(localPath)
            if (file.exists()) {
                return FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    file
                )
            }
        }
        // Fallback: mirror from MediaStore URI into FileProvider cache directory
        val sharedDir = File(appContext.cacheDir, "shared").apply { mkdirs() }
        val fallbackFile = File(sharedDir, record.title)
        val mediaUri = Uri.parse(record.mediaStoreUri)
        runCatching {
            appContext.contentResolver.openInputStream(mediaUri)?.use { input ->
                FileOutputStream(fallbackFile).use { output -> input.copyTo(output) }
            }
        }
        return if (fallbackFile.exists()) {
            FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                fallbackFile
            )
        } else {
            mediaUri
        }
    }

    fun buildOpenIntent(record: CreationRecord): Intent {
        val uri = getShareableFileProviderUri(record)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, record.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(record: CreationRecord): Intent {
        val uri = getShareableFileProviderUri(record)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = record.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, record.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share ${record.title}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun deleteRecord(record: CreationRecord) = withContext(Dispatchers.IO) {
        runCatching {
            record.localCachePath?.let { path ->
                val f = File(path)
                if (f.exists()) f.delete()
            }
        }
        runCatching {
            val uri = Uri.parse(record.mediaStoreUri)
            appContext.contentResolver.delete(uri, null, null)
        }
        val updated = _creationsFlow.value.filterNot { it.id == record.id }
        persistRecords(updated)
        _creationsFlow.value = updated
    }

    private fun addRecord(record: CreationRecord) {
        val updated = listOf(record) + _creationsFlow.value
        persistRecords(updated)
        _creationsFlow.value = updated
    }

    private fun loadRecords(): List<CreationRecord> {
        val raw = prefs.getString(KEY_RECORDS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CreationRecord(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            type = CreationType.valueOf(obj.getString("type")),
                            mediaStoreUri = obj.getString("mediaStoreUri"),
                            localCachePath = obj.optString("localCachePath").takeIf { it.isNotEmpty() },
                            mimeType = obj.getString("mimeType"),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                            subtitle = obj.optString("subtitle", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistRecords(records: List<CreationRecord>) {
        val arr = JSONArray()
        records.take(150).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("type", item.type.name)
                    put("mediaStoreUri", item.mediaStoreUri)
                    put("localCachePath", item.localCachePath ?: "")
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("createdAtMillis", item.createdAtMillis)
                    put("subtitle", item.subtitle)
                }
            )
        }
        prefs.edit().putString(KEY_RECORDS_JSON, arr.toString()).apply()
    }

    companion object {
        private const val HISTORY_PREFS = "snapforge_creations_history"
        private const val KEY_RECORDS_JSON = "records_json"
    }
}
