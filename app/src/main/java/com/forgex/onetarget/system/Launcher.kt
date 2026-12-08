package com.forgex.onetarget.system

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import android.widget.Toast
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository

/** Acciones sobre apps: abrir, ver información, desinstalar. */
object Launcher {
    private const val TAG = "Launcher"

    fun launch(context: Context, app: AppEntry, sourceBounds: Rect? = null): Boolean {
        val la = context.getSystemService(LauncherApps::class.java)
        return try {
            la.startMainActivity(app.component, app.user, sourceBounds, null)
            AppRepository.prefs.recordLaunch(app.key)
            true
        } catch (e: Exception) {
            // SecurityException / ActivityNotFoundException: app deshabilitada o desinstalada.
            Log.w(TAG, "No se pudo abrir ${app.key}", e)
            Toast.makeText(context, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun openAppInfo(context: Context, app: AppEntry) {
        runCatching {
            context.getSystemService(LauncherApps::class.java)
                .startAppDetailsActivity(app.component, app.user, null, null)
        }.onFailure { Log.w(TAG, "Sin pantalla de información para ${app.key}", it) }
    }

    fun uninstall(context: Context, app: AppEntry) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { Log.w(TAG, "No se pudo pedir la desinstalación de ${app.key}", it) }
    }
}
