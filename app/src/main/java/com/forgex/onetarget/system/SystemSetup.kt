package com.forgex.onetarget.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Estado de permisos y accesos directos a las pantallas de ajustes, incluidas las
 * específicas de HyperOS/MIUI (inicio automático y ventanas en segundo plano), que
 * en Xiaomi son necesarias para que el servicio sobreviva y pueda abrir apps.
 */
object SystemSetup {

    val isXiaomi: Boolean
        get() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    fun canDrawOverlays(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun hasNotificationPermission(ctx: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun ignoresBatteryOptimizations(ctx: Context) =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    fun isAccessibilityEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = ComponentName(ctx, EdgeGestureAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun overlayIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))

    @SuppressLint("BatteryLife") // Uso legítimo: servicio de superposición persistente elegido por el usuario.
    fun batteryIntent(ctx: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))

    fun accessibilityIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun appDetailsIntent(ctx: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    /** Gestor de inicio automático de HyperOS/MIUI. */
    fun xiaomiAutostartIntent(): Intent = Intent().setComponent(
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
    )

    /** "Otros permisos" de HyperOS/MIUI: ventanas emergentes en segundo plano, pantalla de bloqueo... */
    fun xiaomiOtherPermissionsIntent(ctx: Context): Intent =
        Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", ctx.packageName)

    /** Abre [primary]; si el sistema no la tiene, abre la ficha de la app. */
    fun open(ctx: Context, primary: Intent) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            ctx.startActivity(primary.addFlags(flags))
        } catch (_: Exception) {
            runCatching { ctx.startActivity(appDetailsIntent(ctx).addFlags(flags)) }
        }
    }
}
