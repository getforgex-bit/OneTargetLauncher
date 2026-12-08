package com.forgex.onetarget.ui

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.util.dpi

/** Fila de app reutilizada por el cajón y el selector: [letra] [icono] [nombre] [extra]. */
class AppRow(context: Context) : LinearLayout(context) {
    val letter = TextView(context)
    val icon = ImageView(context)
    val label = TextView(context)
    val trailing = TextView(context)
    var boundKey: String? = null
        private set

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(58))
        setPadding(dpi(8), 0, dpi(8), 0)
        val tv = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)

        letter.apply {
            setTextColor(context.getColor(R.color.accent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        addView(letter, LayoutParams(dpi(28), LayoutParams.MATCH_PARENT))
        addView(icon, LayoutParams(dpi(40), dpi(40)).apply { marginStart = dpi(4) })
        label.apply {
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpi(16) })
        trailing.apply {
            setTextColor(context.getColor(R.color.accent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        addView(trailing, LayoutParams(dpi(36), LayoutParams.MATCH_PARENT))
    }

    fun bind(app: AppEntry, letterText: CharSequence?) {
        boundKey = app.key
        letter.text = letterText ?: ""
        label.text = app.label
        setIconFor(app)
        if (AppRepository.cachedIcon(app) == null) {
            AppRepository.loadIcon(app) { if (boundKey == app.key) setIconFor(app) }
        }
    }

    private fun setIconFor(app: AppEntry) {
        // Copia propia del drawable: el mismo icono puede aparecer en varias filas a la vez.
        val d = AppRepository.cachedIcon(app)
        icon.setImageDrawable(d?.constantState?.newDrawable()?.mutate() ?: d)
    }
}
