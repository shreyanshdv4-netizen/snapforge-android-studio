package com.snapforge.studio.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.snapforge.studio.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val currentVersionCode: Int,
    val currentVersionName: String,
    val apkDownloadUrl: String,
    val whatsNew: String,
    val publishedAt: String,
    val apkSizeBytes: Long
)

class AppUpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val manifestUrl: String
        get() = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest/download/update-manifest.json"

    private val latestReleaseApiUrl: String
        get() = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"

    suspend fun checkForUpdate(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val localCode = BuildConfig.VERSION_CODE
            val localName = BuildConfig.VERSION_NAME

            // 1. Primary OTA server manifest check (zero rate-limit, CDN-backed)
            val fromManifest = runCatching { fetchFromManifestJson(localCode, localName) }.getOrNull()
            if (fromManifest != null) {
                return@runCatching fromManifest.takeIf {
                    isRemoteNewer(
                        remoteCode = it.latestVersionCode,
                        remoteVersionName = it.latestVersionName,
                        localCode = localCode,
                        localVersionName = localName
                    )
                }
            }

            // 2. Fallback: GitHub Releases REST API
            val fromApi = fetchFromReleasesApi(localCode, localName)
            fromApi?.takeIf {
                isRemoteNewer(
                    remoteCode = it.latestVersionCode,
                    remoteVersionName = it.latestVersionName,
                    localCode = localCode,
                    localVersionName = localName
                )
            }
        }
    }

    private fun fetchFromManifestJson(localCode: Int, localName: String): AppUpdateInfo? {
        val request = Request.Builder()
            .url("$manifestUrl?t=${System.currentTimeMillis()}")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "SnapForgeStudio/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            return parseManifestJson(body, localCode, localName)
        }
    }

    private fun fetchFromReleasesApi(localCode: Int, localName: String): AppUpdateInfo? {
        val request = Request.Builder()
            .url(latestReleaseApiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SnapForgeStudio/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Update server returned HTTP ${response.code}.")
            }
            val body = response.body?.string().orEmpty()
            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            val versionName = normalizeVersionName(tagName)
            if (versionName.isBlank()) return null

            val assets = json.optJSONArray("assets") ?: return null
            var apkUrl = ""
            var apkSize = 0L
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    apkSize = asset.optLong("size", 0L)
                    if (!name.contains("latest", ignoreCase = true)) break
                }
            }
            if (apkUrl.isBlank()) return null

            val notes = json.optString("body")
                .trim()
                .ifEmpty { "Bug fixes and performance improvements." }
            val publishedAt = json.optString("published_at").trim()

            return AppUpdateInfo(
                latestVersionCode = 0,
                latestVersionName = versionName,
                currentVersionCode = localCode,
                currentVersionName = localName,
                apkDownloadUrl = apkUrl,
                whatsNew = notes,
                publishedAt = publishedAt,
                apkSizeBytes = apkSize
            )
        }
    }

    suspend fun downloadUpdateApk(
        updateInfo: AppUpdateInfo,
        onProgress: (percent: Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val targetFile = File(updatesDir, "SnapForge-Studio-update.apk")
            if (targetFile.exists()) {
                targetFile.delete()
            }

            val request = Request.Builder()
                .url(updateInfo.apkDownloadUrl)
                .header("User-Agent", "SnapForgeStudio/${BuildConfig.VERSION_NAME}")
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Failed to download update (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IOException("Empty download response from GitHub.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: updateInfo.apkSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesCopied = 0L
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesCopied += read
                            if (totalBytes > 0L) {
                                val pct = ((bytesCopied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!isValidApkFile(targetFile)) {
                targetFile.delete()
                throw IOException("Downloaded file is invalid or corrupted. Please try again.")
            }

            onProgress(100)
            targetFile
        }
    }

    fun canInstallPackages(): Boolean {
        return appContext.packageManager.canRequestPackageInstalls()
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    suspend fun installApk(apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.exists()) { "Downloaded APK file is missing." }

            // Mark self-update active so PackageReplacedReceiver automatically relaunches the app
            PackageReplacedReceiver.markSelfUpdateInProgress(appContext, true)

            val packageInstaller = appContext.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(appContext.packageName)
                setSize(apkFile.length())
                setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
                // Android 12+ (API 31+): request unattended zero-prompt self-update when SnapForge
                // is updating itself and UPDATE_PACKAGES_WITHOUT_USER_ACTION is declared.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }

            var sessionId = -1
            try {
                sessionId = packageInstaller.createSession(params)
                val session = packageInstaller.openSession(sessionId)
                session.use { s ->
                    s.openWrite("snapforge_update", 0, apkFile.length()).use { out ->
                        FileInputStream(apkFile).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                            }
                        }
                        s.fsync(out)
                    }

                    val callbackIntent = Intent(appContext, UpdateInstallReceiver::class.java).apply {
                        action = UpdateInstallReceiver.ACTION_INSTALL_RESULT
                        putExtra(UpdateInstallReceiver.EXTRA_APK_PATH, apkFile.absolutePath)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

                    val pendingIntent = PendingIntent.getBroadcast(
                        appContext,
                        sessionId,
                        callbackIntent,
                        flags
                    )
                    s.commit(pendingIntent.intentSender)
                }
            } catch (_: Exception) {
                if (sessionId != -1) {
                    runCatching { packageInstaller.abandonSession(sessionId) }
                }
                launchFileProviderInstallIntent(apkFile)
            }
        }
    }

    private fun launchFileProviderInstallIntent(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
    }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || file.length() < 100_000L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                // APK is a ZIP archive starting with 'P' (0x50) 'K' (0x4B)
                b0 == 0x50 && b1 == 0x4B
            }
        }.getOrDefault(false)
    }

    companion object {
        internal fun parseManifestJson(
            rawJson: String,
            localCode: Int,
            localName: String
        ): AppUpdateInfo? {
            if (rawJson.isBlank()) return null
            val json = JSONObject(rawJson)
            val remoteCode = json.optInt("versionCode", 0)
            val remoteName = normalizeVersionName(
                json.optString("versionName").ifBlank { json.optString("tagName") }
            )
            val apkUrl = json.optString("apkUrl").trim()
            if (remoteName.isBlank() || apkUrl.isBlank()) return null

            val whatsNew = json.optString("whatsNew")
                .trim()
                .ifEmpty { "Bug fixes and performance improvements." }
            val publishedAt = json.optString("publishedAt").trim()
            val apkSize = json.optLong("apkSizeBytes", 0L)

            return AppUpdateInfo(
                latestVersionCode = remoteCode,
                latestVersionName = remoteName,
                currentVersionCode = localCode,
                currentVersionName = localName,
                apkDownloadUrl = apkUrl,
                whatsNew = whatsNew,
                publishedAt = publishedAt,
                apkSizeBytes = apkSize
            )
        }

        internal fun normalizeVersionName(raw: String): String {
            return raw.trim().removePrefix("v").removePrefix("V")
        }

        internal fun isRemoteNewer(
            remoteCode: Int,
            remoteVersionName: String,
            localCode: Int,
            localVersionName: String
        ): Boolean {
            if (remoteCode > 0 && localCode > 0) {
                if (remoteCode > localCode) return true
                if (remoteCode < localCode) return false
            }
            return compareSemVer(remoteVersionName, localVersionName) > 0
        }

        internal fun compareSemVer(a: String, b: String): Int {
            val partsA = normalizeVersionName(a)
                .substringBefore('-')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }
            val partsB = normalizeVersionName(b)
                .substringBefore('-')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(partsA.size, partsB.size)
            for (i in 0 until maxLen) {
                val va = partsA.getOrElse(i) { 0 }
                val vb = partsB.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }
    }
}
