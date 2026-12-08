package com.forgex.onetarget.ui

import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.data.Prefs
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg

/** Elige las apps del menú circular. El orden de selección es el orden en el anillo (empezando arriba, en sentido horario). */
class FavoritesPickerActivity : Activity() {

    private val prefs get() = AppRepository.prefs
    private var shown: List<AppEntry> = emptyList()
    private lateinit var title: TextView
    private val adapter = Adapter()
    private val reload: () -> Unit = { filter(currentQuery) }
    private var currentQuery = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(dpi(12), dpi(16), dpi(12), 0)
        }
        title = TextView(this).apply {
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(dpi(8), 0, dpi(8), dpi(4))
        }
        root.addView(title)
        root.addView(TextView(this).apply {
            text = "El orden en que las marcas es el orden en el anillo, empezando arriba y en sentido horario."
            setTextColor(getColor(R.color.text_dim))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dpi(8), 0, dpi(8), dpi(12))
        })
        val search = EditText(this).apply {
            hint = getString(R.string.search_hint)
            setHintTextColor(getColor(R.color.text_dim))
            setTextColor(getColor(R.color.text))
            background = roundedBg(getColor(R.color.surface), dp(24f))
            setPadding(dpi(18), 0, dpi(18), 0)
            isSingleLine = true
            doAfterTextChanged { filter(it?.toString().orEmpty()) }
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(48)))
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@FavoritesPickerActivity)
            adapter = this@FavoritesPickerActivity.adapter
            itemAnimator = null
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dpi(8) })
        setContentView(root)
        filter("")
    }

    override fun onStart() {
        super.onStart()
        AppRepository.addListener(reload)
        filter(currentQuery)
    }

    override fun onStop() {
        AppRepository.removeListener(reload)
        super.onStop()
    }

    private fun filter(q: String) {
        currentQuery = q
        shown = if (q.isBlank()) {
            // Seleccionadas primero (en su orden), luego el resto alfabéticamente.
            val fav = AppRepository.favorites()
            fav + AppRepository.apps.filter { it !in fav }
        } else AppRepository.search(q)
        updateTitle()
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    private fun updateTitle() {
        title.text = "${getString(R.string.pick_title)} · ${prefs.favorites.size}/${Prefs.MAX_PIE}"
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(AppRow(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(58))
            }) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val app = shown[position]
            val row = holder.itemView as AppRow
            row.bind(app, null)
            val order = prefs.favorites.indexOf(app.key)
            row.trailing.text = if (order >= 0) "${order + 1}" else ""
            row.trailing.background = if (order >= 0) roundedBg(getColor(R.color.accent_soft), dp(18f)) else null
            row.setOnClickListener {
                if (!prefs.toggleFavorite(app.key)) {
                    Toast.makeText(this@FavoritesPickerActivity, R.string.pie_full, Toast.LENGTH_SHORT).show()
                }
                updateTitle()
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            }
        }
    }
}
