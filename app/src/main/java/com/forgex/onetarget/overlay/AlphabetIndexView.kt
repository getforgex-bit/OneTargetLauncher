package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import com.forgex.onetarget.R
import com.forgex.onetarget.util.dp
import kotlin.math.exp
import kotlin.math.min

/**
 * Índice alfabético vertical al estilo Niagara: al deslizar el dedo las letras
 * cercanas se desplazan hacia la izquierda y crecen formando una "onda".
 * La vista es más ancha que la columna de letras para que la onda tenga espacio;
 * solo acepta toques que empiezan sobre la columna.
 */
class AlphabetIndexView(context: Context) : View(context) {

    /** (letra, posición en la lista). */
    var sections: List<Pair<Char, Int>> = emptyList()
        set(value) {
            field = value
            selected = -1
            invalidate()
        }

    var onSelect: ((letter: Char, position: Int, y: Float) -> Unit)? = null
    var onRelease: (() -> Unit)? = null
    var haptics = true

    private val colDim = context.getColor(R.color.text_dim)
    private val colAccent = context.getColor(R.color.accent)
    private val baseSize = dp(12f)
    private val maxSlot = dp(22f)
    private val column = dp(36f)
    private val maxShift = dp(34f)
    private val sigma = dp(38f)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var touching = false
    private var touchY = 0f
    private var selected = -1

    private fun slot(): Float = if (sections.isEmpty()) 0f else min(height.toFloat() / sections.size, maxSlot)
    private fun top0(): Float = (height - slot() * sections.size) / 2

    override fun onDraw(canvas: Canvas) {
        val n = sections.size
        if (n == 0) return
        val slot = slot()
        val top = top0()
        val baseX = width - column / 2
        for (i in 0 until n) {
            val y = top + slot * (i + 0.5f)
            val wave = if (touching) exp(-((y - touchY) * (y - touchY)) / (2 * sigma * sigma)) else 0f
            paint.textSize = baseSize * (1f + 0.9f * wave)
            paint.isFakeBoldText = i == selected
            paint.color = if (i == selected) colAccent else ColorUtils.blendARGB(colDim, 0xFFFFFFFF.toInt(), wave)
            val fm = paint.fontMetrics
            canvas.drawText(sections[i].first.toString(), baseX - maxShift * wave, y - (fm.ascent + fm.descent) / 2, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (sections.isEmpty() || e.x < width - column) return false
                touching = true
                parent?.requestDisallowInterceptTouchEvent(true)
                update(e.y)
            }
            MotionEvent.ACTION_MOVE -> if (touching) update(e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                onRelease?.invoke()
                invalidate()
            }
        }
        return true
    }

    private fun update(y: Float) {
        touchY = y
        val slot = slot()
        if (slot > 0) {
            val i = ((y - top0()) / slot).toInt().coerceIn(0, sections.size - 1)
            if (i != selected) {
                selected = i
                if (haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSelect?.invoke(sections[i].first, sections[i].second, y)
            }
        }
        invalidate()
    }
}
