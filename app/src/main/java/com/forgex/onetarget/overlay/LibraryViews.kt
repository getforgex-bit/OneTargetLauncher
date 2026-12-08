package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.Folder
import com.forgex.onetarget.ui.bindAppIcon
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg
import java.util.Collections

/** Acciones que la biblioteca delega en el cajón. */
interface LibraryActions {
    fun launch(app: AppEntry, from: View)
    /** Acciones de una app; [section] = sección desde la que se pidió (para "Quitar de…"). */
    fun showActions(app: AppEntry, section: Folder?)
    fun openFolder(folder: Folder)
    fun sectionMenu(folder: Folder)
    fun createSection()
    fun editApps(folder: Folder)
    fun reorderSections(ids: List<Int>)
    fun resetSectionOrder()
    fun reorderApps(folder: Folder, keys: List<String>)
}

private const val ALL_DIRS =
    ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT

private fun borderlessRipple(v: View) {
    val tv = TypedValue()
    v.context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
    if (tv.resourceId != 0) v.setBackgroundResource(tv.resourceId)
}

/** Botón tipo píldora. */
fun pill(ctx: Context, text: String, accent: Boolean = false, onClick: () -> Unit): TextView =
    TextView(ctx).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(ctx.getColor(if (accent) android.R.color.white else R.color.text))
        background = roundedBg(ctx.getColor(if (accent) R.color.accent else R.color.surface_high), ctx.dp(18f))
        setPadding(ctx.dpi(14), ctx.dpi(8), ctx.dpi(14), ctx.dpi(8))
        setOnClickListener { onClick() }
    }

/** Contenedor cuadrado (alto = ancho). */
private class SquareFrame(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
}

/**
 * Página "Biblioteca": cuadrícula de 2 columnas con una tarjeta por sección.
 * Como en el iPhone, las 3 primeras apps se abren directamente desde la tarjeta y el
 * cuarto hueco (miniaturas) abre la sección completa.
 *
 * Personalización: "＋ Nueva sección", pulsación larga en una tarjeta (opciones) y modo
 * "Ordenar", en el que se mantiene pulsada una tarjeta y se arrastra.
 */
@SuppressLint("ViewConstructor")
class LibraryPage(context: Context, private val actions: LibraryActions) : LinearLayout(context) {

    private var folders: MutableList<Folder> = mutableListOf()
    private val grid = RecyclerView(context)
    private val toolbar = LinearLayout(context)
    private val hint = TextView(context)
    var isReordering = false
        private set
    /** Avisa al cajón para bloquear el deslizamiento entre páginas mientras se ordena. */
    var onReorderModeChanged: ((Boolean) -> Unit)? = null
    private var movedWhileDragging = false

    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ALL_DIRS, 0) {
        override fun isLongPressDragEnabled() = isReordering
        override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val a = from.bindingAdapterPosition
            val b = to.bindingAdapterPosition
            if (a < 0 || b < 0) return false
            Collections.swap(folders, a, b)
            grid.adapter?.notifyItemMoved(a, b)
            movedWhileDragging = true
            return true
        }
        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(vh, state)
            if (state == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                movedWhileDragging = false
                vh.itemView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                vh.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            if (movedWhileDragging) actions.reorderSections(folders.map { it.id })
            movedWhileDragging = false
        }
    })

    init {
        orientation = VERTICAL
        toolbar.gravity = Gravity.CENTER
        toolbar.setPadding(0, dpi(2), 0, dpi(4))
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        hint.apply {
            setTextColor(context.getColor(R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dpi(16), dpi(2), dpi(16), dpi(4))
            text = "Mantén pulsada una sección y arrástrala"
            visibility = GONE
        }
        addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        grid.layoutManager = GridLayoutManager(context, 2)
        grid.adapter = TileAdapter()
        grid.itemAnimator = null
        grid.clipToPadding = false
        grid.setPadding(dpi(10), dpi(4), dpi(10), dpi(12))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        touchHelper.attachToRecyclerView(grid)
        buildToolbar()
    }

    private fun buildToolbar() {
        toolbar.removeAllViews()
        val lp = { LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { setMargins(dpi(4), 0, dpi(4), 0) } }
        if (isReordering) {
            toolbar.addView(pill(context, "Orden automático") { actions.resetSectionOrder() }, lp())
            toolbar.addView(pill(context, "Listo", accent = true) { setReordering(false) }, lp())
        } else {
            toolbar.addView(pill(context, "＋ Nueva sección") { actions.createSection() }, lp())
            toolbar.addView(pill(context, "Ordenar") { setReordering(true) }, lp())
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun setReordering(on: Boolean) {
        if (isReordering == on) return
        isReordering = on
        hint.visibility = if (on) VISIBLE else GONE
        buildToolbar()
        grid.adapter?.notifyDataSetChanged()
        onReorderModeChanged?.invoke(on)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Folder>) {
        folders = list.toMutableList()
        grid.adapter?.notifyDataSetChanged()
    }

    private inner class TileAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = folders.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val root = LinearLayout(parent.context).apply {
                orientation = VERTICAL
                setPadding(dpi(8), dpi(8), dpi(8), dpi(10))
                layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            }
            val square = SquareFrame(parent.context).apply { setPadding(dpi(8), dpi(8), dpi(8), dpi(8)) }
            root.addView(square, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            root.addView(TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dpi(6), 0, 0)
            })
            return object : RecyclerView.ViewHolder(root) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val folder = folders[position]
            val root = holder.itemView as LinearLayout
            val square = root.getChildAt(0) as FrameLayout
            val label = root.getChildAt(1) as TextView
            label.text = folder.title
            // Las secciones propias se distinguen con el nombre en color de acento.
            label.setTextColor(context.getColor(if (folder.isCustom) R.color.accent else R.color.text_dim))
            square.background = GradientDrawable().apply {
                setColor(context.getColor(R.color.surface))
                cornerRadius = dp(26f)
                if (isReordering) setStroke(dpi(2), context.getColor(R.color.accent))
            }
            square.removeAllViews()
            square.addView(buildGrid(folder))
            if (isReordering) {
                // Toda la tarjeta es el asa de arrastre (ItemTouchHelper, pulsación larga).
                square.setOnClickListener(null)
                square.setOnLongClickListener(null)
                square.isClickable = false
                square.isLongClickable = false
            } else {
                square.setOnClickListener {
                    if (folder.isCustom && folder.apps.isEmpty()) actions.editApps(folder) else actions.openFolder(folder)
                }
                square.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    actions.sectionMenu(folder)
                    true
                }
            }
        }
    }

    /** 2x2: hasta 4 iconos grandes; con más de 4 apps, 3 grandes + miniaturas. */
    private fun buildGrid(folder: Folder): View {
        val apps = folder.apps
        if (apps.isEmpty()) {
            return TextView(context).apply {
                text = "＋"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
                setTextColor(context.getColor(R.color.text_dim))
                gravity = Gravity.CENTER
            }
        }
        val gridView = LinearLayout(context).apply { orientation = VERTICAL }
        val big = if (apps.size > 4) 3 else apps.size
        for (row in 0 until 2) {
            val line = LinearLayout(context)
            for (col in 0 until 2) {
                val i = row * 2 + col
                val cell: View = when {
                    i < big -> bigIcon(apps[i], folder)
                    i == 3 && apps.size > 4 -> cluster(folder)
                    else -> View(context)
                }
                line.addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            gridView.addView(line, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return gridView
    }

    private fun bigIcon(app: AppEntry, folder: Folder): View = ImageView(context).apply {
        setPadding(dpi(7), dpi(7), dpi(7), dpi(7))
        scaleType = ImageView.ScaleType.FIT_CENTER
        bindAppIcon(app)
        if (!isReordering) {
            borderlessRipple(this)
            setOnClickListener { actions.launch(app, it) }
            setOnLongClickListener {
                actions.showActions(app, folder)
                true
            }
        }
    }

    private fun cluster(folder: Folder): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpi(9), dpi(9), dpi(9), dpi(9))
            if (!isReordering) {
                borderlessRipple(this)
                setOnClickListener { actions.openFolder(folder) }
            }
        }
        val mini = folder.apps.drop(3).take(4)
        for (row in 0 until 2) {
            val line = LinearLayout(context)
            for (col in 0 until 2) {
                val app = mini.getOrNull(row * 2 + col)
                val v: View = if (app != null) ImageView(context).apply {
                    setPadding(dpi(2), dpi(2), dpi(2), dpi(2))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    bindAppIcon(app)
                } else View(context)
                line.addView(v, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            box.addView(line, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return box
    }
}

/**
 * Sección abierta: todas sus apps en una cuadrícula de 4 columnas. En las secciones
 * propias hay botones para añadir apps, renombrar y eliminar, y las apps se reordenan
 * manteniéndolas pulsadas y arrastrándolas (si se suelta sin mover, salen sus acciones).
 */
@SuppressLint("ViewConstructor")
class FolderSheet(context: Context, private val actions: LibraryActions, private val onClose: () -> Unit) :
    FrameLayout(context) {

    private val title = TextView(context)
    private val buttons = LinearLayout(context)
    private val note = TextView(context)
    private val grid = RecyclerView(context)
    private val card = LinearLayout(context)
    private var apps: MutableList<AppEntry> = mutableListOf()
    var folder: Folder? = null
        private set
    private var dragMoved = false
    private var dragApp: AppEntry? = null

    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ALL_DIRS, 0) {
        override fun isLongPressDragEnabled() = folder?.isCustom == true
        override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val a = from.bindingAdapterPosition
            val b = to.bindingAdapterPosition
            if (a < 0 || b < 0) return false
            Collections.swap(apps, a, b)
            grid.adapter?.notifyItemMoved(a, b)
            dragMoved = true
            return true
        }
        override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) = Unit
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(vh, state)
            if (state == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                dragMoved = false
                dragApp = apps.getOrNull(vh.bindingAdapterPosition)
                vh.itemView.animate().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
                vh.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            val f = folder ?: return
            if (dragMoved) actions.reorderApps(f, apps.map { it.key })
            else dragApp?.let { actions.showActions(it, f) }
            dragApp = null
            dragMoved = false
        }
    })

    init {
        setBackgroundColor(0xCC000000.toInt())
        visibility = GONE
        setOnClickListener { onClose() }
        card.apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context.getColor(R.color.surface), dp(28f))
            setPadding(dpi(12), dpi(18), dpi(12), dpi(14))
            isClickable = true
        }
        title.apply {
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dpi(10), 0, dpi(10), dpi(8))
        }
        card.addView(title)
        buttons.setPadding(dpi(6), 0, dpi(6), dpi(6))
        card.addView(buttons)
        note.apply {
            setTextColor(context.getColor(R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dpi(10), dpi(2), dpi(10), dpi(6))
        }
        card.addView(note)
        grid.layoutManager = GridLayoutManager(context, 4)
        grid.adapter = Cells()
        grid.itemAnimator = null
        touchHelper.attachToRecyclerView(grid)
        card.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(dpi(18), dpi(24), dpi(18), dpi(24))
        })
    }

    val isOpen: Boolean get() = visibility == VISIBLE

    fun open(f: Folder) {
        show(f)
        visibility = VISIBLE
        alpha = 0f
        card.scaleX = 0.92f
        card.scaleY = 0.92f
        animate().alpha(1f).setDuration(160).start()
        card.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
    }

    /** Actualiza el contenido sin animación (tras un cambio en la sección). */
    @SuppressLint("NotifyDataSetChanged")
    fun show(f: Folder) {
        folder = f
        title.text = f.title
        apps = f.apps.toMutableList()
        buttons.removeAllViews()
        val lp = { LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { setMargins(dpi(4), 0, dpi(4), 0) } }
        if (f.isCustom) {
            buttons.visibility = VISIBLE
            buttons.addView(pill(context, "＋ Añadir apps", accent = true) { actions.editApps(f) }, lp())
            buttons.addView(pill(context, "Opciones") { actions.sectionMenu(f) }, lp())
        } else {
            buttons.visibility = GONE
        }
        note.text = when {
            f.isCustom && f.apps.isEmpty() -> "Sección vacía. Pulsa «＋ Añadir apps»."
            f.isCustom -> "Mantén pulsada una app para moverla de lugar o ver sus opciones."
            else -> "Mantén pulsada una app para moverla a otra sección."
        }
        grid.adapter?.notifyDataSetChanged()
    }

    fun close() {
        visibility = GONE
        folder = null
    }

    private inner class Cells : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = apps.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val cell = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dpi(4), dpi(8), dpi(4), dpi(8))
                layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                borderlessRipple(this)
            }
            cell.addView(ImageView(parent.context), LinearLayout.LayoutParams(dpi(54), dpi(54)))
            cell.addView(TextView(parent.context).apply {
                setTextColor(context.getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dpi(6), 0, 0)
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return object : RecyclerView.ViewHolder(cell) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val app = apps[position]
            val cell = holder.itemView as LinearLayout
            val icon = cell.getChildAt(0) as ImageView
            icon.bindAppIcon(app)
            (cell.getChildAt(1) as TextView).text = app.label
            cell.setOnClickListener { actions.launch(app, icon) }
            val f = folder
            if (f != null && !f.isCustom) {
                cell.setOnLongClickListener {
                    actions.showActions(app, f)
                    true
                }
            } else {
                cell.setOnLongClickListener(null) // en secciones propias lo gestiona el arrastre
                cell.isLongClickable = false
            }
        }
    }
}
