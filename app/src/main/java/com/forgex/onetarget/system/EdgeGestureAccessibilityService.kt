package com.forgex.onetarget.system

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad OPCIONAL y mínimo.
 *
 * Las zonas de borde de OneTarget reciben los toques del borde; si el sistema no se
 * queda con un deslizamiento (p. ej. el gesto Atrás de HyperOS), este servicio permite
 * reproducirlo con una acción global. No lee el contenido de la pantalla
 * (`canRetrieveWindowContent=false`) ni procesa eventos.
 */
class EdgeGestureAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        private var instance: EdgeGestureAccessibilityService? = null

        val isRunning: Boolean get() = instance != null

        /** Ejecuta GLOBAL_ACTION_BACK / HOME / NOTIFICATIONS. Devuelve false si el servicio no está activo. */
        fun perform(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
    }
}
