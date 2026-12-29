package com.snapforge.studio.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.snapforge.studio.BuildConfig
import com.snapforge.studio.MainActivity

/**
 * Automatically relaunches SnapForge Studio right after an in-app self-update finishes
 * replacing the package, so the user lands directly back inside the updated app without
 * needing to tap "Open".
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val prefs = context.getSharedPreferences(PREFS_UPDATE_STATE, Context.MODE_PRIVATE)
        val pendingSelfUpdate = prefs.getBoolean(KEY_RELAUNCH_AFTER_UPDATE, false)
        if (!pendingSelfUpdate) return

        prefs.edit().putBoolean(KEY_RELAUNCH_AFTER_UPDATE, false).apply()

        Toast.makeText(
            context,
            "SnapForge Studio updated to v${BuildConfig.VERSION_NAME}!",
            Toast.LENGTH_LONG
        ).show()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching {
            context.startActivity(launchIntent)
        }
    }

    companion object {
        private const val PREFS_UPDATE_STATE = "snapforge_self_update_state"
        private const val KEY_RELAUNCH_AFTER_UPDATE = "relaunch_after_self_update"

        fun markSelfUpdateInProgress(context: Context, active: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_UPDATE_STATE, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_RELAUNCH_AFTER_UPDATE, active)
                .commit()
        }
    }
}
