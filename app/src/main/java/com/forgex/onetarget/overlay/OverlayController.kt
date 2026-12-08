package com.forgex.onetarget.overlay

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as WLP
import android.view.ContextThemeWrapper
import com.forgex.onetarget.R
import com.forgex.onetarget.core.NativeCore
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.system.EdgeGestureAccessibilityService
import com.forgex.onetarget.system.GestureZones
import com.forgex.onetarget.system.Launcher
import com.forgex.onetarget.util.dpi

/**
 * Gestiona las ventanas superpuestas: franjas de borde, menú circular y cajón.
 * Solo se usa desde el hilo principal.
 */
class OverlayController(private val service: Context) :
    EdgeStripView.Callbacks, PieMenuView.Listener, DrawerView.Listener {

    /**
     * Android 11+: contexto de ventana propio para superposiciones (la forma recomendada
     * de añadir ventanas TYPE_APPLICATION_OVERLAY y leer métricas desde un servicio).
     */
    private val windowContext: Context =
        if (Build.VERSION.SDK_INT >= 30) {
            val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            service.createDisplayContext(display).createWindowContext(WLP.TYPE_APPLICATION_OVERLAY, null)
        } else service
    private val ctx = ContextThemeWrapper(windowContext, R.style.Theme_OneTarget)
    private val wm = windowContext.getSystemService(WindowManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val prefs = AppRepository.prefs
    private val strips = LinkedHashMap<Int, EdgeStripView>()
    private var pie: PieMenuView? = null
    private var drawer: DrawerView? = null

    override val longPressMs: Int get() = prefs.longPressMs

    // --- Franjas de borde ---

    fun refreshEdges() {
        removeStrips()
        if (prefs.paused) return
        val wanted = buildList {
            if (prefs.edgeLeft) add(NativeCore.EDGE_LEFT)
            if (prefs.edgeRight) add(NativeCore.EDGE_RIGHT)
            if (prefs.edgeTop) add(NativeCore.EDGE_TOP)
            if (prefs.edgeBottom) add(NativeCore.EDGE_BOTTOM)
        }
        val screen = GestureZones.read(windowContext, wm)
        for (edge in wanted) {
            val lp = edgeParams(edge, screen) ?: continue
            val v = EdgeStripView(ctx, edge, this)
            v.setHighlighted(prefs.showEdges)
            if (add(v, lp)) strips[edge] = v
        }
    }

    private fun removeStrips() {
        strips.values.forEach { remove(it) }
        strips.clear()
    }

    /**
     * Las franjas se colocan justo por dentro de las zonas de gestos del sistema
     * (cálculo en el núcleo Rust): los gestos Atrás/Inicio de Android y HyperOS
     * siguen funcionando igual y OneTarget recibe sus pulsaciones.
     */
    private fun edgeParams(edge: Int, s: GestureZones.Screen): WLP? {
        val z = NativeCore.edgeZone(
            edge, s.width, s.height, s.left, s.top, s.right, s.bottom,
            ctx.dpi(prefs.edgeThicknessDp), ctx.dpi(prefs.edgeExtraDp),
        )
        if (z.size != 4) return null
        val vertical = edge == NativeCore.EDGE_LEFT || edge == NativeCore.EDGE_RIGHT
        // Respaldo opcional: franjas laterales solo en la parte superior, donde nunca hay teclado.
        val height = if (vertical && prefs.edgeAvoidKeyboard) (z[3] * KEYBOARD_FREE_FRACTION).toInt() else z[3]
        // FLAG_NOT_FOCUSABLE solo pondría la franja ENCIMA del teclado y taparía teclas cercanas al borde.
        // Con FLAG_ALT_FOCUSABLE_IM además, Android la coloca DETRÁS del teclado: las teclas reciben sus toques.
        val lp = baseParams(
            z[2], height,
            WLP.FLAG_NOT_FOCUSABLE or WLP.FLAG_ALT_FOCUSABLE_IM or WLP.FLAG_LAYOUT_IN_SCREEN or WLP.FLAG_LAYOUT_NO_LIMITS,
        )
        lp.gravity = Gravity.TOP or Gravity.LEFT
        lp.x = z[0]
        lp.y = z[1]
        lp.title = "OneTarget edge $edge"
        return lp
    }

    private fun baseParams(w: Int, h: Int, flags: Int): WLP =
        WLP(w, h, WLP.TYPE_APPLICATION_OVERLAY, flags or WLP.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            // Cubrir también la zona del notch / esquinas.
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                setFitInsetsTypes(0)
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WLP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

    // --- Gestos del borde ---

    override fun onEdgeLongPress(edge: Int, rawX: Float, rawY: Float): Boolean {
        if (keyguard.isKeyguardLocked) return false // nunca abrir apps sobre la pantalla de bloqueo
        if (pie != null || drawer != null) return false
        showPie(edge, rawX, rawY)
        if (pie != null && prefs.haptics) strips[edge]?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        return pie != null
    }

    override fun onEdgeDrag(rawX: Float, rawY: Float) {
        pie?.onExternalDrag(rawX, rawY)
    }

    override fun onEdgeRelease(rawX: Float, rawY: Float, canceled: Boolean) {
        pie?.onExternalRelease(rawX, rawY, canceled)
    }

    override fun onEdgeSwipe(edge: Int, action: Int) {
        if (prefs.gesturePassthrough) EdgeGestureAccessibilityService.perform(action)
    }

    // --- Menú circular ---

    fun showPie(edge: Int, rawX: Float, rawY: Float) {
        closeAll(animated = false)
        val apps = AppRepository.pieApps()
        val v = PieMenuView(ctx, edge, rawX, rawY, apps, prefs.haptics, this)
        val lp = baseParams(
            WLP.MATCH_PARENT, WLP.MATCH_PARENT,
            WLP.FLAG_LAYOUT_IN_SCREEN or WLP.FLAG_LAYOUT_NO_LIMITS,
        )
        lp.title = "OneTarget pie"
        if (add(v, lp)) pie = v
    }

    /** Abre el menú en el borde derecho, a media altura (botón "Probar" de los ajustes). */
    fun showTestPie() {
        val s = GestureZones.read(windowContext, wm)
        showPie(NativeCore.EDGE_RIGHT, s.width.toFloat(), s.height / 2f)
    }

    override fun onPieLaunch(app: AppEntry, iconBounds: Rect) {
        Launcher.launch(service, app, iconBounds)
        closePie(animated = false)
    }

    override fun onPieMore() {
        closePie(animated = false)
        openDrawer()
    }

    override fun onPieDismiss() = closePie(animated = true)

    private fun closePie(animated: Boolean) {
        val v = pie ?: return
        pie = null
        if (animated) v.animateOut { remove(v) } else remove(v)
    }

    // --- Cajón ---

    fun openDrawer() {
        if (keyguard.isKeyguardLocked || drawer != null) return
        val lp = baseParams(WLP.MATCH_PARENT, WLP.MATCH_PARENT, WLP.FLAG_LAYOUT_IN_SCREEN)
        lp.softInputMode = WLP.SOFT_INPUT_ADJUST_RESIZE or WLP.SOFT_INPUT_STATE_HIDDEN
        lp.title = "OneTarget drawer"
        val blur = Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled
        if (blur && Build.VERSION.SDK_INT >= 31) {
            lp.flags = lp.flags or WLP.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = ctx.dpi(32)
        }
        val v = DrawerView(ctx, blur, this)
        if (add(v, lp)) {
            drawer = v
            v.animateIn()
        }
    }

    override fun onDrawerLaunch(app: AppEntry, iconBounds: Rect?) {
        Launcher.launch(service, app, iconBounds)
        closeDrawer(animated = false)
    }

    override fun onDrawerClose(animated: Boolean) = closeDrawer(animated)

    private fun closeDrawer(animated: Boolean) {
        val v = drawer ?: return
        drawer = null
        if (animated) v.animateOut { remove(v) } else remove(v)
    }

    // --- Ciclo de vida ---

    fun closeAll(animated: Boolean) {
        closePie(animated)
        closeDrawer(animated)
    }

    fun onConfigurationChanged() {
        closeAll(animated = false)
        refreshEdges()
    }

    fun destroy() {
        closeAll(animated = false)
        removeStrips()
    }

    private fun add(v: View, lp: WLP): Boolean = try {
        wm.addView(v, lp)
        true
    } catch (e: Exception) {
        // Permiso de superposición retirado o ventana rechazada por el sistema.
        Log.w(TAG, "No se pudo añadir la ventana ${lp.title}", e)
        false
    }

    private fun remove(v: View) {
        if (!v.isAttachedToWindow) return
        runCatching { wm.removeViewImmediate(v) }.onFailure { Log.w(TAG, "removeView", it) }
    }

    companion object {
        private const val TAG = "OverlayController"
        /** Con "evitar el teclado", parte superior de la franja lateral que queda activa. */
        private const val KEYBOARD_FREE_FRACTION = 0.55f
    }
}
