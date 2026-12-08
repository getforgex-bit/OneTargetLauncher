package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.data.LibraryStore
import com.forgex.onetarget.ui.AppRow
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg

/** ScrollView con alto máximo (para listas de opciones largas en la hoja inferior). */
@SuppressLint("ViewConstructor")
class MaxHeightScrollView(context: Context, private val maxHeightPx: () -> Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = maxHeightPx()
        val spec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, if (limit > 0) spec else heightMeasureSpec)
    }
}

private fun showIme(v: View) {
    v.requestFocus()
    v.post { v.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(v, 0) }
}

private fun hideIme(v: View) {
    v.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
}

private fun editField(ctx: Context): EditText = EditText(ctx).apply {
    setTextColor(ctx.getColor(R.color.text))
    setHintTextColor(ctx.getColor(R.color.text_dim))
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    background = roundedBg(ctx.getColor(R.color.surface_high), ctx.dp(16f))
    setPadding(ctx.dpi(16), 0, ctx.dpi(16), 0)
    isSingleLine = true
}

/**
 * Diálogo pequeño dentro del cajón (el overlay no puede usar AlertDialog):
 * pedir un nombre o confirmar una acción.
 */
@SuppressLint("ViewConstructor")
class DialogLayer(context: Context) : FrameLayout(context) {

    private val card = LinearLayout(context)
    private val title = TextView(context)
    private val message = TextView(context)
    private val input = editField(context)
    private val buttons = LinearLayout(context)

    val isOpen: Boolean get() = visibility == VISIBLE

    init {
        setBackgroundColor(0x99000000.toInt())
        visibility = GONE
        setOnClickListener { dismiss() }
        card.apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context.getColor(R.color.surface), dp(24f))
            setPadding(dpi(20), dpi(20), dpi(20), dpi(14))
            isClickable = true
        }
        title.apply {
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
        }
        card.addView(title)
        message.apply {
            setTextColor(context.getColor(R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, dpi(8), 0, 0)
        }
        card.addView(message)
        input.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(android.text.InputFilter.LengthFilter(LibraryStore.MAX_NAME))
        }
        card.addView(input, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpi(50)).apply { topMargin = dpi(14) })
        buttons.gravity = Gravity.END
        buttons.setPadding(0, dpi(16), 0, 0)
        card.addView(buttons, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(dpi(24), dpi(24), dpi(24), dpi(24))
        })
    }

    /** Pide un nombre; [onOk] recibe el texto tal cual (LibraryStore lo limpia). */
    fun askName(titleText: String, initial: String, okText: String, onOk: (String) -> Unit) {
        setup(titleText, null)
        input.visibility = VISIBLE
        input.setText(initial)
        input.hint = LibraryStore.DEFAULT_NAME
        input.setSelection(input.text.length)
        val ok = {
            val name = input.text.toString()
            dismiss()
            onOk(name)
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { ok(); true } else false
        }
        addButtons(okText, accentDanger = false, ok)
        show()
        showIme(input)
    }

    fun confirm(titleText: String, messageText: String, okText: String, onOk: () -> Unit) {
        setup(titleText, messageText)
        input.visibility = GONE
        addButtons(okText, accentDanger = true) {
            dismiss()
            onOk()
        }
        show()
    }

    fun dismiss() {
        hideIme(input)
        input.clearFocus()
        visibility = GONE
    }

    private fun setup(titleText: String, messageText: String?) {
        title.text = titleText
        message.text = messageText.orEmpty()
        message.visibility = if (messageText == null) GONE else VISIBLE
    }

    private fun addButtons(okText: String, accentDanger: Boolean, onOk: () -> Unit) {
        buttons.removeAllViews()
        val lp = { LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(8) } }
        buttons.addView(pill(context, "Cancelar") { dismiss() }, lp())
        buttons.addView(pill(context, okText, accent = true) { onOk() }.apply {
            if (accentDanger) background = roundedBg(0xFFE5484D.toInt(), dp(18f))
        }, lp())
    }

    private fun show() {
        visibility = VISIBLE
        card.alpha = 0f
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
    }
}

/**
 * Selector de apps de una sección propia: lista A–Z con búsqueda; tocar una app la
 * añade o la quita (✓). Una app que estaba en otra sección propia se mueve a esta.
 */
@SuppressLint("ViewConstructor")
class AppPickerLayer(context: Context, private val onDone: () -> Unit) : LinearLayout(context) {

    private val title = TextView(context)
    private val search = editField(context)
    private val list = RecyclerView(context)
    private var sectionId = 0
    private var rows: List<AppEntry> = emptyList()

    val isOpen: Boolean get() = visibility == VISIBLE

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.bg))
        visibility = GONE
        isClickable = true
        val top = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), dpi(12), dpi(12), dpi(8))
        }
        title.apply {
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        top.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        top.addView(pill(context, "Listo", accent = true) { close() })
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        search.apply {
            hint = context.getString(R.string.search_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            doAfterTextChanged { refresh() }
        }
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, dpi(48)).apply { setMargins(dpi(16), dpi(4), dpi(16), dpi(8)) })
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = Rows()
        list.itemAnimator = null
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideIme(search)
            }
        })
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun open(id: Int) {
        sectionId = id
        title.text = "Apps en «${AppRepository.library.section(id)?.name ?: ""}»"
        search.setText("")
        visibility = VISIBLE
        refresh()
        list.scrollToPosition(0)
    }

    fun close() {
        hideIme(search)
        search.clearFocus()
        visibility = GONE
        onDone()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refresh() {
        if (!isOpen) return
        val q = search.text.toString()
        val all = if (q.isBlank()) AppRepository.apps else AppRepository.search(q)
        // Primero las apps que ya están en la sección (en su orden), luego el resto.
        val inSection = AppRepository.library.section(sectionId)?.apps.orEmpty()
        val chosen = inSection.toSet()
        rows = if (q.isBlank()) inSection.mapNotNull { AppRepository.find(it) } + all.filter { it.key !in chosen } else all
        list.adapter?.notifyDataSetChanged()
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            object : RecyclerView.ViewHolder(AppRow(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dpi(58))
            }) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val app = rows[position]
            val row = holder.itemView as AppRow
            val store = AppRepository.library
            val owner = store.sectionOf(app.key)
            val here = owner?.id == sectionId
            row.bind(app, null)
            row.letter.text = ""
            row.trailing.text = if (here) "✓" else ""
            row.contentDescription = if (here) "${app.label}, en la sección" else app.label
            row.setOnClickListener {
                if (store.sectionOf(app.key)?.id == sectionId) store.removeApp(sectionId, app.key)
                else store.addApp(sectionId, app.key)
                notifyItemChanged(holder.bindingAdapterPosition)
            }
        }
    }
}
