package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.forgex.onetarget.R
import com.forgex.onetarget.core.NativeCore
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.Folder
import com.forgex.onetarget.ui.bindAppIcon
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg

/** Acciones que la biblioteca delega en el cajón. */
interface LibraryActions {
    fun launch(app: AppEntry, from: View)
    fun showActions(app: AppEntry)
    fun openFolder(folder: Folder)
}

/** Nombre visible de una carpeta. */
fun folderName(ctx: Context, id: Int): String = ctx.getString(
    when (id) {
        NativeCore.FOLDER_SUGGESTED -> R.string.folder_suggested
        NativeCore.FOLDER_RECENT -> R.string.folder_recent
        1 -> R.string.cat_social
        2 -> R.string.cat_games
        3 -> R.string.cat_music
        4 -> R.string.cat_video
        5 -> R.string.cat_photos
        6 -> R.string.cat_travel
        7 -> R.string.cat_productivity
        8 -> R.string.cat_finance
        9 -> R.string.cat_shopping
        10 -> R.string.cat_news
        11 -> R.string.cat_health
        12 -> R.string.cat_education
        13 -> R.string.cat_utilities
        else -> R.string.cat_other
    }
)

private fun borderlessRipple(v: View) {
    val tv = TypedValue()
    v.context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
    if (tv.resourceId != 0) v.setBackgroundResource(tv.resourceId)
}

/** Contenedor cuadrado (alto = ancho). */
private class SquareFrame(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
}

/**
 * Página "Biblioteca": cuadrícula de 2 columnas con una tarjeta por carpeta.
 * Como en el iPhone, las 3 primeras apps de cada carpeta se abren directamente
 * desde la tarjeta y el cuarto hueco (miniaturas) abre la carpeta completa.
 */
@SuppressLint("ViewConstructor")
class LibraryPage(context: Context, private val actions: LibraryActions) : RecyclerView(context) {

    private var folders: List<Folder> = emptyList()

    init {
        layoutManager = GridLayoutManager(context, 2)
        adapter = TileAdapter()
        itemAnimator = null
        clipToPadding = false
        setPadding(dpi(10), dpi(4), dpi(10), dpi(12))
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Folder>) {
        folders = list
        adapter?.notifyDataSetChanged()
    }

    private inner class TileAdapter : Adapter<ViewHolder>() {
        override fun getItemCount() = folders.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val root = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpi(8), dpi(8), dpi(8), dpi(10))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            }
            val square = SquareFrame(parent.context).apply {
                background = roundedBg(context.getColor(R.color.surface), dp(26f))
                setPadding(dpi(8), dpi(8), dpi(8), dpi(8))
            }
            root.addView(square, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            root.addView(TextView(parent.context).apply {
                setTextColor(context.getColor(R.color.text_dim))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dpi(6), 0, 0)
            })
            return object : ViewHolder(root) {}
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val folder = folders[position]
            val root = holder.itemView as LinearLayout
            val square = root.getChildAt(0) as FrameLayout
            (root.getChildAt(1) as TextView).text = folderName(context, folder.id)
            square.setOnClickListener { actions.openFolder(folder) }
            square.removeAllViews()
            square.addView(buildGrid(folder))
        }
    }

    /** 2x2: hasta 4 iconos grandes; con más de 4 apps, 3 grandes + miniaturas. */
    private fun buildGrid(folder: Folder): View {
        val apps = folder.apps
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val big = if (apps.size > 4) 3 else apps.size
        for (row in 0 until 2) {
            val line = LinearLayout(context)
            for (col in 0 until 2) {
                val i = row * 2 + col
                val cell: View = when {
                    i < big -> bigIcon(apps[i])
                    i == 3 && apps.size > 4 -> cluster(folder)
                    else -> View(context)
                }
                line.addView(cell, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            grid.addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return grid
    }

    private fun bigIcon(app: AppEntry): View = ImageView(context).apply {
        setPadding(dpi(7), dpi(7), dpi(7), dpi(7))
        scaleType = ImageView.ScaleType.FIT_CENTER
        bindAppIcon(app)
        borderlessRipple(this)
        setOnClickListener { actions.launch(app, it) }
        setOnLongClickListener {
            actions.showActions(app)
            true
        }
    }

    private fun cluster(folder: Folder): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(9), dpi(9), dpi(9), dpi(9))
            borderlessRipple(this)
            setOnClickListener { actions.openFolder(folder) }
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
                    isClickable = false
                } else View(context)
                line.addView(v, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            box.addView(line, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return box
    }
}

/** Carpeta abierta: todas sus apps en una cuadrícula de 4 columnas sobre un fondo atenuado. */
@SuppressLint("ViewConstructor")
class FolderSheet(context: Context, private val actions: LibraryActions, private val onClose: () -> Unit) :
    FrameLayout(context) {

    private val title = TextView(context)
    private val grid = RecyclerView(context)
    private var apps: List<AppEntry> = emptyList()
    private val card = LinearLayout(context)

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
            setPadding(dpi(10), 0, dpi(10), dpi(10))
        }
        card.addView(title)
        grid.layoutManager = GridLayoutManager(context, 4)
        grid.adapter = Cells()
        grid.itemAnimator = null
        card.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            setMargins(dpi(18), dpi(24), dpi(18), dpi(24))
        })
    }

    val isOpen: Boolean get() = visibility == VISIBLE

    @SuppressLint("NotifyDataSetChanged")
    fun open(folder: Folder) {
        title.text = folderName(context, folder.id)
        apps = folder.apps
        grid.adapter?.notifyDataSetChanged()
        grid.scrollToPosition(0)
        visibility = VISIBLE
        alpha = 0f
        card.scaleX = 0.92f
        card.scaleY = 0.92f
        animate().alpha(1f).setDuration(160).start()
        card.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
    }

    fun close() {
        visibility = GONE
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
            cell.setOnLongClickListener {
                actions.showActions(app)
                true
            }
        }
    }
}
