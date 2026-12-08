package com.forgex.onetarget.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Personalización de la biblioteca, guardada en el teléfono como JSON:
 * secciones propias (con sus apps en orden), orden de las secciones y apps
 * movidas manualmente a otra categoría automática.
 *
 * Regla: cada app vive en una sola sección propia como máximo; si está en una,
 * desaparece de su categoría automática.
 */
class LibraryStore(private val sp: SharedPreferences) {

    data class Section(val id: Int, val name: String, val apps: List<String>)

    data class State(
        val nextId: Int = CUSTOM_BASE + 1,
        val sections: List<Section> = emptyList(),
        /** Orden elegido por el usuario (ids de sección). Vacío = automático. */
        val order: List<Int> = emptyList(),
        /** clave de app -> categoría automática elegida por el usuario. */
        val overrides: Map<String, Int> = emptyMap(),
    )

    @Volatile
    private var cache: State? = null

    val state: State
        get() = cache ?: load().also { cache = it }

    fun section(id: Int): Section? = state.sections.firstOrNull { it.id == id }

    /** Sección propia en la que está la app, si está en alguna. */
    fun sectionOf(key: String): Section? = state.sections.firstOrNull { key in it.apps }

    fun create(name: String): Int {
        val s = state
        val id = s.nextId
        save(s.copy(nextId = id + 1, sections = s.sections + Section(id, cleanName(name), emptyList())))
        return id
    }

    fun rename(id: Int, name: String) = update { s ->
        s.copy(sections = s.sections.map { if (it.id == id) it.copy(name = cleanName(name)) else it })
    }

    /** Elimina la sección; sus apps vuelven a sus categorías automáticas. */
    fun delete(id: Int) = update { s ->
        s.copy(sections = s.sections.filter { it.id != id }, order = s.order.filter { it != id })
    }

    /** Añade la app al final de la sección (sacándola de cualquier otra sección propia). */
    fun addApp(id: Int, key: String) = update { s ->
        s.copy(
            sections = s.sections.map {
                when {
                    it.id == id -> if (key in it.apps) it else it.copy(apps = it.apps + key)
                    else -> it.copy(apps = it.apps - key)
                }
            },
            overrides = s.overrides - key,
        )
    }

    fun removeApp(id: Int, key: String) = update { s ->
        s.copy(sections = s.sections.map { if (it.id == id) it.copy(apps = it.apps - key) else it })
    }

    fun reorderApps(id: Int, keys: List<String>) = update { s ->
        s.copy(sections = s.sections.map { if (it.id == id) it.copy(apps = keys.distinct()) else it })
    }

    /**
     * Mueve la app a una categoría automática: sale de las secciones propias y,
     * si no es su categoría natural, se recuerda la elección.
     */
    fun moveToCategory(key: String, category: Int, naturalCategory: Int) = update { s ->
        s.copy(
            sections = s.sections.map { it.copy(apps = it.apps - key) },
            overrides = if (category == naturalCategory) s.overrides - key else s.overrides + (key to category),
        )
    }

    fun setOrder(ids: List<Int>) = update { it.copy(order = ids.distinct()) }

    fun resetOrder() = update { it.copy(order = emptyList()) }

    private fun cleanName(name: String): String =
        name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).ifEmpty { DEFAULT_NAME }

    private inline fun update(f: (State) -> State) = save(f(state))

    @Synchronized
    private fun save(s: State) {
        cache = s
        val json = JSONObject()
            .put("next", s.nextId)
            .put("sections", JSONArray().apply {
                s.sections.forEach { sec ->
                    put(JSONObject().put("id", sec.id).put("name", sec.name).put("apps", JSONArray(sec.apps)))
                }
            })
            .put("order", JSONArray(s.order))
            .put("overrides", JSONObject().apply { s.overrides.forEach { (k, v) -> put(k, v) } })
        sp.edit().putString(KEY, json.toString()).apply()
    }

    private fun load(): State {
        val raw = sp.getString(KEY, null) ?: return State()
        return runCatching {
            val o = JSONObject(raw)
            val secs = o.optJSONArray("sections") ?: JSONArray()
            val sections = (0 until secs.length()).map { i ->
                val so = secs.getJSONObject(i)
                val apps = so.optJSONArray("apps") ?: JSONArray()
                Section(so.getInt("id"), so.optString("name", DEFAULT_NAME), (0 until apps.length()).map { apps.getString(it) })
            }
            val ord = o.optJSONArray("order") ?: JSONArray()
            val ov = o.optJSONObject("overrides") ?: JSONObject()
            State(
                nextId = o.optInt("next", CUSTOM_BASE + 1),
                sections = sections,
                order = (0 until ord.length()).map { ord.getInt(it) },
                overrides = ov.keys().asSequence().associateWith { ov.getInt(it) },
            )
        }.getOrElse { State() } // JSON dañado: se empieza de cero en vez de fallar
    }

    companion object {
        /** Debe coincidir con `CUSTOM_BASE` en core/src/library.rs. */
        const val CUSTOM_BASE = 1000
        const val MAX_NAME = 30
        const val DEFAULT_NAME = "Nueva sección"
        private const val KEY = "library_layout"
    }
}
