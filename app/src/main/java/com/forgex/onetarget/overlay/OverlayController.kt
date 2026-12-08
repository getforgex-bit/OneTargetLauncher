package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.Log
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
import com.forgex.onetarget.system.Launcher
import com.forgex.onetarget.util.dpi

/**
 * Gestiona las ventanas superpuestas: franjas de borde, menú circular y cajón.
 * Solo se usa desde el hilo principal.
 */
class OverlayController(private val service: Context) :
    EdgeStripView.Callbacks, PieMenuView.Listener, DrawerView.Listener {

    private val ctx = ContextThemeWrapper(service, R.style.Theme_OneTarget)
    private val wm = service.getSystemService(WindowManager::class.java)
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
        for (edge in wanted) {
            val v = EdgeStripView(ctx, edge, this)
            v.setHighlighted(prefs.showEdges)
            if (add(v, edgeParams(edge))) strips[edge] = v
        }
    }

    private fun removeStrips() {
        strips.values.forEach { remove(it) }
        strips.clear()
    }

    private fun edgeParams(edge: Int): WLP {
        val t = ctx.dpi(prefs.edgeThicknessDp)
        val vertical = edge == NativeCore.EDGE_LEFT || edge == NativeCore.EDGE_RIGHT
        val lp = baseParams(
            if (vertical) t else WLP.MATCH_PARENT,
            if (vertical) WLP.MATCH_PARENT else t,
            WLP.FLAG_NOT_FOCUSABLE or WLP.FLAG_LAYOUT_IN_SCREEN or WLP.FLAG_LAYOUT_NO_LIMITS,
        )
        lp.gravity = when (edge) {
            NativeCore.EDGE_LEFT -> Gravity.TOP or Gravity.START
            NativeCore.EDGE_RIGHT -> Gravity.TOP or Gravity.END
            NativeCore.EDGE_TOP -> Gravity.TOP or Gravity.START
            else -> Gravity.BOTTOM or Gravity.START
        }
        // La barra de estado queda por encima de las superposiciones: la franja superior va justo debajo.
        if (edge == NativeCore.EDGE_TOP) lp.y = statusBarHeight()
        lp.title = "OneTarget edge $edge"
        return lp
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun statusBarHeight(): Int {
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else ctx.dpi(28)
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
        val dm = service.resources.displayMetrics
        showPie(NativeCore.EDGE_RIGHT, dm.widthPixels.toFloat(), dm.heightPixels / 2f)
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
    }
}
