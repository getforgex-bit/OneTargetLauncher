package com.forgex.onetarget.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.data.Folder
import com.forgex.onetarget.system.Launcher
import com.forgex.onetarget.ui.AppRow
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg
import kotlin.math.max

/**
 * Cajón de apps a pantalla completa con dos páginas (deslizar o pestañas):
 *
 * 1. **Biblioteca**: carpetas automáticas por categoría al estilo del iPhone; las
 *    3 primeras apps de cada carpeta se abren directamente sin abrir la carpeta.
 * 2. **A–Z**: inspirada en Niagara Launcher: favoritos arriba, lista con la letra de
 *    sección al margen e índice lateral con efecto onda.
 *
 * La búsqueda (abajo, zona del pulgar) es común y muestra resultados en la página A–Z.
 * Pulsación larga en cualquier app = acciones (incluido moverla a otra sección).
 *
 * La biblioteca es editable: secciones propias (crear, renombrar, eliminar, añadir y
 * quitar apps, reordenarlas) y orden de las secciones. Los cambios se guardan en
 * [com.forgex.onetarget.data.LibraryStore] y el agrupado lo calcula el núcleo en Rust.
 */
@SuppressLint("ViewConstructor")
class DrawerView(
    context: Context,
    blurred: Boolean,
    private val listener: Listener,
) : FrameLayout(context) {

    interface Listener {
        fun onDrawerLaunch(app: AppEntry, iconBounds: Rect?)
        fun onDrawerClose(animated: Boolean)
    }

    private sealed class Item {
        data class Header(val text: String) : Item()
        data class Row(val app: AppEntry, val letter: Char?, val primary: Boolean) : Item()
    }

    private val prefs = AppRepository.prefs
    private val content = LinearLayout(context)
    private val list = RecyclerView(context)
    private val search = EditText(context)
    private val index = AlphabetIndexView(context)
    private val bubble = TextView(context)
    private val sheetLayer = FrameLayout(context)
    private val sheet = LinearLayout(context)
    private val sheetHead = FrameLayout(context)
    private val sheetItems = LinearLayout(context)
    private val dialog = DialogLayer(context)
    private val picker = AppPickerLayer(context) { refreshLibrary() }
    private val store get() = AppRepository.library
    private val adapter = Adapter()
    private var items: List<Item> = emptyList()

    // Páginas: 0 = Biblioteca (carpetas tipo iPhone), 1 = lista A–Z (tipo Niagara).
    private val tabs = LinearLayout(context)
    private val tabViews = ArrayList<TextView>()
    private val pager = ViewPager2(context)
    private val listPage = FrameLayout(context)
    private val libraryActions = object : LibraryActions {
        override fun launch(app: AppEntry, from: View) = listener.onDrawerLaunch(app, boundsOf(from))
        override fun showActions(app: AppEntry, section: Folder?) = showSheet(app, section)
        override fun openFolder(folder: Folder) {
            hideKeyboard()
            folderSheet.open(folder)
        }
        override fun sectionMenu(folder: Folder) = showSectionSheet(folder)
        override fun createSection() = askNewSection { id -> picker.open(id) }
        override fun editApps(folder: Folder) {
            hideSheet()
            hideKeyboard()
            picker.open(folder.id)
        }
        override fun reorderSections(ids: List<Int>) {
            // Se conservan al final las secciones ordenadas que ahora no se ven (p. ej. vacías).
            store.setOrder(ids + store.state.order.filter { it !in ids })
            refreshLibrary()
        }
        override fun resetSectionOrder() {
            store.resetOrder()
            refreshLibrary()
        }
        override fun reorderApps(folder: Folder, keys: List<String>) {
            store.reorderApps(folder.id, keys)
            refreshLibrary()
        }
    }
    private val library = LibraryPage(context, libraryActions)
    private val folderSheet: FolderSheet = FolderSheet(context, libraryActions) { closeFolder() }
    private var query = ""
    private val reloadListener: () -> Unit = { rebuild() }

    init {
        setBackgroundColor(if (blurred) 0xB80B0B10.toInt() else context.getColor(R.color.drawer_bg))
        isFocusable = true
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS

        content.orientation = LinearLayout.VERTICAL
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        list.setPadding(dpi(8), dpi(12), dpi(40), dpi(12))
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        listPage.addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        buildTabs()
        content.addView(tabs, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        pager.adapter = PagesAdapter()
        pager.offscreenPageLimit = 1
        pager.setCurrentItem(prefs.drawerPage.coerceIn(0, 1), false)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateTabs(position)
                if (query.isEmpty()) prefs.drawerPage = position
                else if (position == 0) search.setText("") // la búsqueda vive en la página A–Z
            }
        })
        updateTabs(pager.currentItem)
        content.addView(pager, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        search.apply {
            hint = context.getString(R.string.search_hint)
            setHintTextColor(context.getColor(R.color.text_dim))
            setTextColor(context.getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = roundedBg(context.getColor(R.color.surface), dp(26f))
            setPadding(dpi(20), 0, dpi(20), 0)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            doAfterTextChanged { setQuery(it?.toString().orEmpty()) }
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO) {
                    (items.firstOrNull { it is Item.Row } as? Item.Row)?.let { listener.onDrawerLaunch(it.app, null) }
                    true
                } else false
            }
        }
        content.addView(search, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpi(52)).apply {
            setMargins(dpi(16), dpi(8), dpi(16), dpi(12))
        })
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        index.haptics = prefs.haptics
        index.onSelect = { letter, position, y ->
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(position, 0)
            bubble.text = letter.toString()
            bubble.translationY = index.top + y - bubble.height / 2f
            bubble.visibility = VISIBLE
        }
        index.onRelease = { bubble.visibility = GONE }
        listPage.addView(index, LayoutParams(dpi(84), LayoutParams.MATCH_PARENT, Gravity.END).apply {
            setMargins(0, dpi(8), 0, dpi(8))
        })

        bubble.apply {
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedBg(context.getColor(R.color.accent), dp(36f))
            visibility = GONE
        }
        listPage.addView(bubble, LayoutParams(dpi(72), dpi(72), Gravity.END or Gravity.TOP).apply { marginEnd = dpi(96) })

        library.onReorderModeChanged = { on -> pager.isUserInputEnabled = !on }
        addView(folderSheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(picker, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildSheet()
        addView(dialog, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = max(bars.bottom, ime.bottom)
            content.setPadding(bars.left, bars.top, bars.right, bottom)
            sheetLayer.setPadding(0, 0, 0, bottom)
            folderSheet.setPadding(bars.left, bars.top, bars.right, bottom)
            picker.setPadding(bars.left, bars.top, bars.right, bottom)
            dialog.setPadding(bars.left, bars.top, bars.right, bottom)
            insets
        }
        rebuild()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        AppRepository.addListener(reloadListener)
        requestFocus()
        ViewCompat.requestApplyInsets(this)
    }

    override fun onDetachedFromWindow() {
        AppRepository.removeListener(reloadListener)
        super.onDetachedFromWindow()
    }

    fun animateIn() {
        alpha = 0f
        content.translationY = dp(40f)
        animate().alpha(1f).setDuration(200).start()
        content.animate().translationY(0f).setDuration(240).start()
    }

    fun animateOut(onDone: () -> Unit) {
        hideKeyboard()
        animate().alpha(0f).setDuration(140).withEndAction(onDone).start()
    }

    private fun setQuery(q: String) {
        if (q == query) return
        query = q
        if (q.isNotEmpty() && pager.currentItem != 1) pager.setCurrentItem(1, true)
        rebuild()
        list.scrollToPosition(0)
    }

    private fun rebuild() {
        val out = ArrayList<Item>()
        val sections = ArrayList<Pair<Char, Int>>()
        if (query.isBlank()) {
            val fav = AppRepository.favorites()
            if (fav.isNotEmpty()) {
                sections += '★' to 0
                out += Item.Header(context.getString(R.string.favorites))
                fav.forEach { out += Item.Row(it, null, false) }
                out += Item.Header(context.getString(R.string.all_apps))
            }
            var last: Char? = null
            for (app in AppRepository.apps) {
                val first = app.section != last
                if (first) sections += app.section to out.size
                out += Item.Row(app, if (first) app.section else null, false)
                last = app.section
            }
            index.visibility = VISIBLE
        } else {
            val results = AppRepository.search(query)
            results.forEachIndexed { i, app -> out += Item.Row(app, null, primary = i == 0) }
            if (results.isEmpty()) out += Item.Header(context.getString(R.string.no_results))
            index.visibility = GONE
        }
        items = out
        index.sections = sections
        if (query.isBlank()) submitLibrary()
        @SuppressLint("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    // --- Pestañas y páginas ---

    private fun buildTabs() {
        tabs.gravity = Gravity.CENTER
        tabs.setPadding(0, dpi(10), 0, dpi(6))
        listOf(R.string.tab_library, R.string.tab_az).forEachIndexed { i, res ->
            val tab = TextView(context).apply {
                setText(res)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dpi(18), dpi(8), dpi(18), dpi(8))
                setOnClickListener { pager.currentItem = i }
            }
            tabViews += tab
            tabs.addView(tab, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(dpi(4), 0, dpi(4), 0)
            })
        }
    }

    private fun updateTabs(selected: Int) {
        tabViews.forEachIndexed { i, tab ->
            val on = i == selected
            tab.setTextColor(context.getColor(if (on) R.color.text else R.color.text_dim))
            tab.background = if (on) roundedBg(context.getColor(R.color.accent_soft), dp(20f)) else null
        }
    }

    private inner class PagesAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 2
        override fun getItemViewType(position: Int) = position
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val page: View = if (viewType == 0) library else listPage
            (page.parent as? ViewGroup)?.removeView(page)
            page.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            return object : RecyclerView.ViewHolder(page) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }

    private fun closeFolder() = folderSheet.close()

    private fun submitLibrary(): List<Folder> = AppRepository.library().also { library.submit(it) }

    /** Recalcula la biblioteca tras un cambio y actualiza la sección abierta, si la hay. */
    private fun refreshLibrary() {
        val folders = submitLibrary()
        val open = folderSheet.folder ?: return
        val updated = folders.firstOrNull { it.id == open.id }
        when {
            updated != null -> folderSheet.show(updated)
            // Una sección propia vacía sigue existiendo; si desaparece es que se eliminó
            // o que una sección automática se quedó sin apps.
            else -> folderSheet.close()
        }
    }

    private fun askNewSection(then: (Int) -> Unit) {
        hideSheet()
        hideKeyboard()
        dialog.askName("Nueva sección", "", "Crear") { name ->
            val id = store.create(name)
            refreshLibrary()
            then(id)
        }
    }

    private fun boundsOf(v: View): Rect {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    // --- Hoja de acciones (pulsación larga) ---

    private fun buildSheet() {
        sheetLayer.setBackgroundColor(0x99000000.toInt())
        sheetLayer.visibility = GONE
        sheetLayer.setOnClickListener { hideSheet() }
        sheet.orientation = LinearLayout.VERTICAL
        sheet.background = roundedBg(context.getColor(R.color.surface), dp(24f))
        sheet.setPadding(dpi(8), dpi(12), dpi(8), dpi(12))
        sheet.isClickable = true
        sheet.addView(sheetHead)
        sheetItems.orientation = LinearLayout.VERTICAL
        val scroll = MaxHeightScrollView(context) { (height * 0.6f).toInt() }
        scroll.addView(sheetItems)
        sheet.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        sheetLayer.addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dpi(12), 0, dpi(12), dpi(12))
        })
        addView(sheetLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun sheetHeader(app: AppEntry?, text: String) {
        sheetHead.removeAllViews()
        sheetItems.removeAllViews()
        sheetHead.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(12), dpi(4), dpi(12), dpi(12))
            if (app != null) addView(ImageView(context).apply {
                setImageDrawable(AppRepository.cachedIcon(app)?.constantState?.newDrawable())
            }, LinearLayout.LayoutParams(dpi(44), dpi(44)).apply { marginEnd = dpi(14) })
            addView(TextView(context).apply {
                this.text = text
                setTextColor(context.getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 2
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        })
    }

    private fun showSheetLayer() {
        hideKeyboard()
        sheetLayer.visibility = VISIBLE
        sheet.translationY = dp(60f)
        sheet.alpha = 0f
        sheet.animate().translationY(0f).alpha(1f).setDuration(180).start()
    }

    /** Acciones de una app. [section]: sección desde la que se abrió (para "Quitar de…"). */
    private fun showSheet(app: AppEntry, section: Folder? = null) {
        sheetHeader(app, app.label)
        val isFav = prefs.isFavorite(app.key)
        sheetAction(context.getString(if (isFav) R.string.action_remove_pie else R.string.action_add_pie)) {
            if (!prefs.toggleFavorite(app.key)) {
                Toast.makeText(context, R.string.pie_full, Toast.LENGTH_SHORT).show()
            }
            hideSheet()
            rebuild()
        }
        sheetAction("Mover a sección…") { showMoveSheet(app) }
        if (section != null && section.isCustom) {
            sheetAction("Quitar de «${section.title}»") {
                store.removeApp(section.id, app.key)
                hideSheet()
                refreshLibrary()
            }
        }
        sheetAction(context.getString(R.string.action_app_info)) {
            listener.onDrawerClose(animated = false)
            Launcher.openAppInfo(context, app)
        }
        showSheetLayer()
    }

    /** Elegir la sección destino de una app: propias, "Nueva sección" o automáticas. */
    private fun showMoveSheet(app: AppEntry) {
        sheetHeader(app, "Mover «${app.label}» a…")
        val st = store.state
        val currentCustom = store.sectionOf(app.key)?.id
        val currentAuto = st.overrides[app.key] ?: app.category
        val mark = { here: Boolean, name: String -> if (here) "✓  $name" else name }
        st.sections.forEach { sec ->
            sheetAction(mark(sec.id == currentCustom, sec.name), accent = true) {
                store.addApp(sec.id, app.key)
                hideSheet()
                refreshLibrary()
            }
        }
        sheetAction("＋ Nueva sección…", accent = true) {
            askNewSection { id ->
                store.addApp(id, app.key)
                refreshLibrary()
            }
        }
        AppRepository.AUTO_CATEGORIES.forEach { cat ->
            sheetAction(mark(currentCustom == null && cat == currentAuto, AppRepository.categoryName(cat))) {
                store.moveToCategory(app.key, cat, app.category)
                hideSheet()
                refreshLibrary()
            }
        }
        if (sheetLayer.visibility != VISIBLE) showSheetLayer()
    }

    /** Opciones de una sección (pulsación larga en la tarjeta o botón "Opciones"). */
    private fun showSectionSheet(folder: Folder) {
        sheetHeader(null, folder.title)
        if (folder.isCustom) {
            sheetAction("Añadir o quitar apps") { libraryActions.editApps(folder) }
            sheetAction("Renombrar") {
                hideSheet()
                dialog.askName("Renombrar sección", folder.title, "Guardar") { name ->
                    store.rename(folder.id, name)
                    refreshLibrary()
                }
            }
        }
        sheetAction("Ordenar secciones") {
            hideSheet()
            folderSheet.close()
            library.setReordering(true)
        }
        sheetAction("＋ Nueva sección") { libraryActions.createSection() }
        if (folder.isCustom) {
            sheetAction("Eliminar sección", danger = true) {
                hideSheet()
                dialog.confirm(
                    "¿Eliminar «${folder.title}»?",
                    "Sus apps no se desinstalan: vuelven a sus secciones automáticas.",
                    "Eliminar",
                ) {
                    store.delete(folder.id)
                    refreshLibrary()
                }
            }
        }
        showSheetLayer()
    }

    private fun sheetAction(text: String, accent: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
        sheetItems.addView(TextView(context).apply {
            this.text = text
            setTextColor(
                when {
                    danger -> 0xFFFF6B6E.toInt()
                    accent -> context.getColor(R.color.accent)
                    else -> context.getColor(R.color.text)
                }
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dpi(16), 0, dpi(16), 0)
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpi(52)))
    }

    private fun hideSheet() {
        sheetLayer.visibility = GONE
    }

    // --- Teclado y botón Atrás ---

    private fun hideKeyboard() {
        search.clearFocus()
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                when {
                    dialog.isOpen -> dialog.dismiss()
                    sheetLayer.visibility == VISIBLE -> hideSheet()
                    picker.isOpen -> picker.close()
                    folderSheet.isOpen -> folderSheet.close()
                    library.isReordering -> library.setReordering(false)
                    query.isNotEmpty() -> search.setText("")
                    else -> listener.onDrawerClose(animated = true)
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // --- Lista ---

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) {
                TextView(parent.context).apply {
                    setTextColor(context.getColor(R.color.text_dim))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    isAllCaps = true
                    letterSpacing = 0.08f
                    setPadding(dpi(12), dpi(18), dpi(12), dpi(6))
                    layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                }
            } else {
                AppRow(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dpi(58))
                }
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is Item.Header -> (holder.itemView as TextView).text = item.text
                is Item.Row -> {
                    val row = holder.itemView as AppRow
                    row.bind(item.app, item.letter?.toString())
                    row.trailing.text = ""
                    if (item.primary) row.setBackgroundColor(context.getColor(R.color.accent_soft))
                    else {
                        val tv = TypedValue()
                        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                        if (tv.resourceId != 0) row.setBackgroundResource(tv.resourceId)
                    }
                    row.setOnClickListener {
                        listener.onDrawerLaunch(item.app, boundsOf(row.icon))
                    }
                    row.setOnLongClickListener {
                        showSheet(item.app)
                        true
                    }
                }
            }
        }
    }
}
