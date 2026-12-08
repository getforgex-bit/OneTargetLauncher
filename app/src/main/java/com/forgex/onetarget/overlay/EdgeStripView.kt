package com.forgex.onetarget.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import com.forgex.onetarget.R
import com.forgex.onetarget.core.NativeCore
import com.forgex.onetarget.util.dp
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Franja invisible pegada a un borde. Distingue tres gestos:
 *
 * 1. Mantener pulsado (sin moverse) → abre el menú circular. El dedo puede seguir
 *    apoyado y arrastrarse hasta una app: al soltar se abre.
 * 2. Deslizar hacia dentro → se reenvía al sistema como Atrás/Inicio/Notificaciones
 *    (solo si el servicio de accesibilidad opcional está activo).
 * 3. Toque corto → se ignora.
 */
@SuppressLint("ViewConstructor")
class EdgeStripView(
    context: Context,
    val edge: Int,
    private val callbacks: Callbacks,
) : View(context) {

    interface Callbacks {
        fun onEdgeLongPress(edge: Int, rawX: Float, rawY: Float): Boolean
        fun onEdgeDrag(rawX: Float, rawY: Float)
        fun onEdgeRelease(rawX: Float, rawY: Float, canceled: Boolean)
        fun onEdgeSwipe(edge: Int, action: Int)
        val longPressMs: Int
    }

    private enum class State { IDLE, PENDING, SWIPING, PIE }

    private var state = State.IDLE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private val moveSlop = dp(10f)
    private val swipeMin = dp(48f)

    private val longPress = Runnable {
        if (state == State.PENDING && callbacks.onEdgeLongPress(edge, lastX, lastY)) {
            state = State.PIE
        }
    }

    fun setHighlighted(on: Boolean) {
        setBackgroundColor(if (on) context.getColor(R.color.accent_soft) else 0)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        lastX = e.rawX
        lastY = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                state = State.PENDING
                postDelayed(longPress, callbacks.longPressMs.toLong())
            }
            MotionEvent.ACTION_MOVE -> when (state) {
                State.PENDING -> if (hypot(e.rawX - downX, e.rawY - downY) > moveSlop) {
                    removeCallbacks(longPress)
                    state = State.SWIPING
                }
                State.PIE -> callbacks.onEdgeDrag(e.rawX, e.rawY)
                else -> Unit
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                when (state) {
                    State.PIE -> callbacks.onEdgeRelease(e.rawX, e.rawY, canceled = false)
                    State.SWIPING -> swipeAction(e.rawX - downX, e.rawY - downY)?.let { callbacks.onEdgeSwipe(edge, it) }
                    else -> Unit
                }
                state = State.IDLE
            }
            MotionEvent.ACTION_CANCEL -> {
                // El sistema se quedó con el gesto (p. ej. Atrás nativo): no hacemos nada más.
                removeCallbacks(longPress)
                if (state == State.PIE) callbacks.onEdgeRelease(e.rawX, e.rawY, canceled = true)
                state = State.IDLE
            }
        }
        return true
    }

    /** Acción global equivalente a un deslizamiento hacia dentro desde este borde. */
    private fun swipeAction(dx: Float, dy: Float): Int? = when (edge) {
        NativeCore.EDGE_LEFT -> if (dx > swipeMin && abs(dx) > abs(dy)) AccessibilityService.GLOBAL_ACTION_BACK else null
        NativeCore.EDGE_RIGHT -> if (-dx > swipeMin && abs(dx) > abs(dy)) AccessibilityService.GLOBAL_ACTION_BACK else null
        NativeCore.EDGE_BOTTOM -> if (-dy > swipeMin && abs(dy) > abs(dx)) AccessibilityService.GLOBAL_ACTION_HOME else null
        NativeCore.EDGE_TOP -> if (dy > swipeMin && abs(dy) > abs(dx)) AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS else null
        else -> null
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }
}
