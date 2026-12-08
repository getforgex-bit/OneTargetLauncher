package com.forgex.onetarget.data

import android.content.Context
import android.content.SharedPreferences
import com.forgex.onetarget.core.NativeCore

/** Ajustes del usuario y estadísticas de uso. Todo local al dispositivo. */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("onetarget", Context.MODE_PRIVATE)
    private val usageSp: SharedPreferences = context.getSharedPreferences("onetarget_usage", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean(K_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_ENABLED, v).apply()

    var paused: Boolean
        get() = sp.getBoolean(K_PAUSED, false)
        set(v) = sp.edit().putBoolean(K_PAUSED, v).apply()

    var edgeLeft: Boolean
        get() = sp.getBoolean(K_EDGE_LEFT, true)
        set(v) = sp.edit().putBoolean(K_EDGE_LEFT, v).apply()

    var edgeRight: Boolean
        get() = sp.getBoolean(K_EDGE_RIGHT, true)
        set(v) = sp.edit().putBoolean(K_EDGE_RIGHT, v).apply()

    var edgeTop: Boolean
        get() = sp.getBoolean(K_EDGE_TOP, false)
        set(v) = sp.edit().putBoolean(K_EDGE_TOP, v).apply()

    var edgeBottom: Boolean
        get() = sp.getBoolean(K_EDGE_BOTTOM, false)
        set(v) = sp.edit().putBoolean(K_EDGE_BOTTOM, v).apply()

    /** Grosor de la zona sensible del borde, en dp. */
    var edgeThicknessDp: Int
        get() = sp.getInt(K_THICKNESS, 16)
        set(v) = sp.edit().putInt(K_THICKNESS, v.coerceIn(MIN_THICKNESS, MAX_THICKNESS)).apply()

    /** Separación adicional hacia dentro desde la zona de gestos del sistema, en dp. */
    var edgeExtraDp: Int
        get() = sp.getInt(K_EXTRA, 4)
        set(v) = sp.edit().putInt(K_EXTRA, v.coerceIn(0, MAX_EXTRA)).apply()

    /** Duración de la pulsación larga, en ms. */
    var longPressMs: Int
        get() = sp.getInt(K_LONG_PRESS, 350)
        set(v) = sp.edit().putInt(K_LONG_PRESS, v.coerceIn(MIN_LONG_PRESS, MAX_LONG_PRESS)).apply()

    var haptics: Boolean
        get() = sp.getBoolean(K_HAPTICS, true)
        set(v) = sp.edit().putBoolean(K_HAPTICS, v).apply()

    /** Pinta las zonas de borde (útil para ajustar el grosor). */
    var showEdges: Boolean
        get() = sp.getBoolean(K_SHOW_EDGES, false)
        set(v) = sp.edit().putBoolean(K_SHOW_EDGES, v).apply()

    /** Si el servicio de accesibilidad está activo, un deslizamiento en el borde hace Atrás/Inicio/Notificaciones. */
    var gesturePassthrough: Boolean
        get() = sp.getBoolean(K_PASSTHROUGH, true)
        set(v) = sp.edit().putBoolean(K_PASSTHROUGH, v).apply()

    /** Página del cajón que se abre primero (0 = Biblioteca, 1 = A–Z). Se recuerda la última usada. */
    var drawerPage: Int
        get() = sp.getInt(K_DRAWER_PAGE, 0)
        set(v) = sp.edit().putInt(K_DRAWER_PAGE, v).apply()

    /** Respaldo: limitar las franjas laterales a la parte superior para no tocar nunca el teclado. */
    var edgeAvoidKeyboard: Boolean
        get() = sp.getBoolean(K_AVOID_KEYBOARD, false)
        set(v) = sp.edit().putBoolean(K_AVOID_KEYBOARD, v).apply()

    /** Apps del menú circular (claves de [AppEntry]), en orden. Máximo [MAX_PIE]. */
    var favorites: List<String>
        get() = sp.getString(K_FAVORITES, "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit().putString(K_FAVORITES, v.distinct().take(MAX_PIE).joinToString("\n")).apply()

    fun isFavorite(key: String) = key in favorites

    /** Añade o quita de favoritos. Devuelve false si estaba lleno. */
    fun toggleFavorite(key: String): Boolean {
        val f = favorites.toMutableList()
        if (key in f) f.remove(key) else {
            if (f.size >= MAX_PIE) return false
            f.add(key)
        }
        favorites = f
        return true
    }

    fun usageScore(key: String): Float = parseUsage(key).first
    fun usageLast(key: String): Long = parseUsage(key).second

    private fun parseUsage(key: String): Pair<Float, Long> {
        val raw = usageSp.getString(key, null) ?: return 0f to 0L
        val parts = raw.split(';')
        return (parts.getOrNull(0)?.toFloatOrNull() ?: 0f) to (parts.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    fun recordLaunch(key: String) {
        val (score, last) = parseUsage(key)
        val now = System.currentTimeMillis()
        val next = NativeCore.usageBump(score, last, now, USAGE_HALF_LIFE_MS)
        usageSp.edit().putString(key, "$next;$now").apply()
    }

    companion object {
        const val MAX_PIE = 8
        const val MIN_THICKNESS = 6
        const val MAX_THICKNESS = 40
        const val MAX_EXTRA = 32
        const val MIN_LONG_PRESS = 200
        const val MAX_LONG_PRESS = 900
        const val USAGE_HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000

        const val K_ENABLED = "enabled"
        const val K_PAUSED = "paused"
        const val K_EDGE_LEFT = "edge_left"
        const val K_EDGE_RIGHT = "edge_right"
        const val K_EDGE_TOP = "edge_top"
        const val K_EDGE_BOTTOM = "edge_bottom"
        const val K_THICKNESS = "edge_thickness_dp"
        const val K_EXTRA = "edge_extra_dp"
        const val K_LONG_PRESS = "long_press_ms"
        const val K_HAPTICS = "haptics"
        const val K_SHOW_EDGES = "show_edges"
        const val K_PASSTHROUGH = "gesture_passthrough"
        const val K_FAVORITES = "favorites"
        const val K_DRAWER_PAGE = "drawer_page"
        const val K_AVOID_KEYBOARD = "edge_avoid_keyboard"

        /** Claves cuyo cambio obliga a recolocar las zonas de borde. */
        val EDGE_KEYS = setOf(K_EDGE_LEFT, K_EDGE_RIGHT, K_EDGE_TOP, K_EDGE_BOTTOM, K_THICKNESS, K_EXTRA, K_SHOW_EDGES, K_PAUSED, K_AVOID_KEYBOARD)
    }
}
