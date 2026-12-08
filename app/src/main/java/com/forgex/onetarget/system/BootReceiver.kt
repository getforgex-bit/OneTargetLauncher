package com.forgex.onetarget.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.overlay.OverlayService

/** Reactiva el servicio tras reiniciar el teléfono o actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!AppRepository.prefs.enabled || !SystemSetup.canDrawOverlays(context)) return
        runCatching { OverlayService.start(context) }
            .onFailure { Log.w("BootReceiver", "No se pudo iniciar el servicio", it) }
    }
}
