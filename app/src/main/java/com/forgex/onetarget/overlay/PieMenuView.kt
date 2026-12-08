package com.forgex.onetarget.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.forgex.onetarget.R
import com.forgex.onetarget.core.NativeCore
import com.forgex.onetarget.core.NativeCore.HIT_CENTER
import com.forgex.onetarget.core.NativeCore.HIT_NONE
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.util.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Menú circular a pantalla completa. Anillo de sectores (una app por sector) y botón
 * central "Más apps". Se usa de dos formas:
 *
 * * **Arrastre**: tras la pulsación larga en el borde el dedo sigue apoyado; la franja
 *   del borde reenvía el movimiento ([onExternalDrag]) y al soltar se abre lo señalado.
 * * **Toques**: si se suelta sin elegir nada, el menú queda abierto y responde a toques.
 *
 * La colocación y la detección de sectores se calculan en el núcleo Rust.
 */
@SuppressLint("ViewConstructor")
class PieMenuView(
    context: Context,
    private val edge: Int,
    private val touchRawX: Float,
    private val touchRawY: Float,
    private val apps: List<AppEntry>,
    private val haptics: Boolean,
    private val listener: Listener,
) : View(context) {

    interface Listener {
        fun onPieLaunch(app: AppEntry, iconBounds: Rect)
        fun onPieMore()
        fun onPieDismiss()
    }

    private val outerR = dp(132f)
    private val ringInnerR = dp(52f)
    private val innerR = dp(38f)
    private val iconSize = dp(44f)
    private val margin = dp(16f)
    private val armThreshold = dp(28f)
    private val tapTolerance = dp(20f)
    private val gapDeg = 1.6f

    private val count = apps.size
    private val startDeg = NativeCore.pieStartAngle(count)
    private val sweep = if (count > 0) 360f / count else 360f

    private var cx = 0f
    private var cy = 0f
    private var safeTop = 0f
    private var placed = false
    private var downLocalX = 0f
    private var downLocalY = 0f

    private var highlight = HIT_NONE
    private var downOutside = false
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val slicePaths = ArrayList<Path>()
    private val loc = IntArray(2)

    private val colSurface = context.getColor(R.color.surface)
    private val colSurfaceHigh = context.getColor(R.color.surface_high)
    private val colAccent = context.getColor(R.color.accent)
    private val colText = context.getColor(R.color.text)

    private val scrimPaint = Paint().apply { color = 0xFF000000.toInt() }
    private val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colText }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colSurfaceHigh }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colText
        textSize = dp(15f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val moreLabel = context.getString(R.string.more_apps)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = context.getString(R.string.app_name)
        apps.forEach { app -> AppRepository.loadIcon(app) { invalidate() } }
        animateTo(1f, 240, OvershootInterpolator(1.1f), null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        place()
    }

    private fun place() {
        if (width == 0 || height == 0) return
        getLocationOnScreen(loc)
        val insets = ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val top = (insets?.top ?: 0).toFloat().coerceAtLeast(dp(24f))
        safeTop = top
        downLocalX = touchRawX - loc[0]
        downLocalY = touchRawY - loc[1]
        val c = NativeCore.pieCenter(
            edge, downLocalX, downLocalY, outerR, margin,
            (insets?.left ?: 0).toFloat(), top,
            width - (insets?.right ?: 0).toFloat(), height - (insets?.bottom ?: 0).toFloat(),
        )
        cx = c[0]
        cy = c[1]
        buildSlices()
        placed = true
        invalidate()
    }

    private fun buildSlices() {
        slicePaths.clear()
        val outer = RectF(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        val inner = RectF(cx - ringInnerR, cy - ringInnerR, cx + ringInnerR, cy + ringInnerR)
        if (count == 1) {
            slicePaths += Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addCircle(cx, cy, outerR, Path.Direction.CW)
                addCircle(cx, cy, ringInnerR, Path.Direction.CW)
            }
            return
        }
        for (i in 0 until count) {
            val a0 = startDeg + i * sweep + gapDeg / 2
            val s = sweep - gapDeg
            slicePaths += Path().apply {
                arcTo(outer, a0, s, true)
                arcTo(inner, a0 + s, -s, false)
                close()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val p = progress
        val alpha = p.coerceIn(0f, 1f)
        scrimPaint.alpha = (alpha * 115).toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        if (!placed) return

        canvas.save()
        val scale = 0.55f + 0.45f * p
        canvas.scale(scale, scale, cx, cy)
        val a255 = (alpha * 255).toInt()

        // Sectores
        slicePaths.forEachIndexed { i, path ->
            slicePaint.color = if (i == highlight) colAccent else colSurface
            slicePaint.alpha = if (i == highlight) a255 else (alpha * 235).toInt()
            canvas.drawPath(path, slicePaint)
        }

        // Iconos
        val iconR = (ringInnerR + outerR) / 2
        apps.forEachIndexed { i, app ->
            val icon = AppRepository.cachedIcon(app) ?: return@forEachIndexed
            val ang = Math.toRadians((startDeg + (i + 0.5f) * sweep).toDouble())
            val ix = cx + iconR * cos(ang).toFloat()
            val iy = cy + iconR * sin(ang).toFloat()
            val half = iconSize / 2 * (if (i == highlight) 1.18f else 1f)
            icon.setBounds((ix - half).toInt(), (iy - half).toInt(), (ix + half).toInt(), (iy + half).toInt())
            icon.alpha = a255
            icon.draw(canvas)
        }

        // Botón central: cuadrícula de 3x3 puntos ("todas las apps")
        centerPaint.color = if (highlight == HIT_CENTER) colAccent else colSurfaceHigh
        centerPaint.alpha = a255
        canvas.drawCircle(cx, cy, innerR, centerPaint)
        val step = dp(8f)
        val dotR = dp(2.4f)
        dotPaint.alpha = a255
        for (gx in -1..1) for (gy in -1..1) canvas.drawCircle(cx + gx * step, cy + gy * step, dotR, dotPaint)
        canvas.restore()

        drawLabel(canvas, a255)
    }

    private fun drawLabel(canvas: Canvas, a255: Int) {
        val text = when {
            highlight == HIT_CENTER -> moreLabel
            highlight >= 0 -> apps[highlight].label
            else -> return
        }
        val padH = dp(14f)
        val h = dp(34f)
        val w = min(labelPaint.measureText(text) + padH * 2, width - dp(32f))
        var top = cy - outerR - dp(16f) - h
        if (top < safeTop + dp(8f)) top = cy + outerR + dp(16f)
        val left = (cx - w / 2).coerceIn(dp(16f), width - dp(16f) - w)
        pillPaint.alpha = a255
        canvas.drawRoundRect(left, top, left + w, top + h, h / 2, h / 2, pillPaint)
        labelPaint.alpha = a255
        val fm = labelPaint.fontMetrics
        val clipped = android.text.TextUtils.ellipsize(
            text, android.text.TextPaint(labelPaint), w - padH * 2, android.text.TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(clipped, left + w / 2, top + h / 2 - (fm.ascent + fm.descent) / 2, labelPaint)
    }

    private fun setHighlight(h: Int) {
        if (h == highlight) return
        highlight = h
        if (h != HIT_NONE && haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        invalidate()
    }

    private fun tapHit(x: Float, y: Float): Int =
        if (!placed) HIT_NONE
        else NativeCore.pieHit(cx, cy, x, y, innerR, count, startDeg, outerR + tapTolerance)

    private fun dragHit(rawX: Float, rawY: Float): Int {
        if (!placed) return HIT_NONE
        return NativeCore.pieDragHit(
            downLocalX, downLocalY, rawX - loc[0], rawY - loc[1], armThreshold,
            cx, cy, innerR, count, startDeg,
        )
    }

    // --- Modo arrastre (eventos reenviados desde la franja del borde) ---

    fun onExternalDrag(rawX: Float, rawY: Float) = setHighlight(dragHit(rawX, rawY))

    fun onExternalRelease(rawX: Float, rawY: Float, canceled: Boolean) {
        if (canceled) {
            listener.onPieDismiss()
            return
        }
        val h = dragHit(rawX, rawY)
        if (h == HIT_NONE) setHighlight(HIT_NONE) else activate(h)
    }

    // --- Modo toques ---

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val h = tapHit(e.x, e.y)
                downOutside = h == HIT_NONE
                setHighlight(h)
            }
            MotionEvent.ACTION_MOVE -> if (!downOutside) setHighlight(tapHit(e.x, e.y))
            MotionEvent.ACTION_UP -> {
                val h = tapHit(e.x, e.y)
                when {
                    downOutside && h == HIT_NONE -> listener.onPieDismiss()
                    h != HIT_NONE -> activate(h)
                    else -> setHighlight(HIT_NONE)
                }
            }
            MotionEvent.ACTION_CANCEL -> setHighlight(HIT_NONE)
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) listener.onPieDismiss()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun activate(h: Int) {
        if (h == HIT_CENTER) {
            listener.onPieMore()
            return
        }
        val app = apps.getOrNull(h) ?: return
        val iconR = (ringInnerR + outerR) / 2
        val ang = Math.toRadians((startDeg + (h + 0.5f) * sweep).toDouble())
        val ix = (cx + iconR * cos(ang).toFloat() + loc[0]).toInt()
        val iy = (cy + iconR * sin(ang).toFloat() + loc[1]).toInt()
        val half = (iconSize / 2).toInt()
        listener.onPieLaunch(app, Rect(ix - half, iy - half, ix + half, iy + half))
    }

    /** Animación de cierre; [onDone] retira la ventana. */
    fun animateOut(onDone: () -> Unit) = animateTo(0f, 140, DecelerateInterpolator(), onDone)

    private fun animateTo(target: Float, ms: Long, interp: android.animation.TimeInterpolator, onDone: (() -> Unit)?) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = ms
            interpolator = interp
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            if (onDone != null) doOnEnd { onDone() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
