package com.snapforge.studio.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val apkPath = intent.getStringExtra(EXTRA_APK_PATH)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = extractConfirmIntent(intent)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching {
                        context.startActivity(confirmIntent)
                    }.onFailure {
                        launchFallbackInstaller(context, apkPath)
                    }
                } else {
                    launchFallbackInstaller(context, apkPath)
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(
                    context,
                    "SnapForge Studio updated successfully!",
                    Toast.LENGTH_LONG
                ).show()
            }

            else -> {
                val launchedFallback = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    false
                } else {
                    launchFallbackInstaller(context, apkPath)
                }
                if (!launchedFallback) {
                    PackageReplacedReceiver.markSelfUpdateInProgress(context, false)
                    Toast.makeText(
                        context,
                        statusMessage?.takeIf { it.isNotBlank() }
                            ?: "Update installation canceled or failed (code $status).",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractConfirmIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
    }

    private fun launchFallbackInstaller(context: Context, apkPath: String?): Boolean {
        if (apkPath.isNullOrBlank()) return false
        val apkFile = File(apkPath)
        if (!apkFile.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.snapforge.studio.action.UPDATE_INSTALL_RESULT"
        const val EXTRA_APK_PATH = "extra_apk_path"
    }
}
