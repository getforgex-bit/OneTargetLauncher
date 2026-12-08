package com.forgex.onetarget.system

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.RequiresApi
import com.forgex.onetarget.util.dpi
import kotlin.math.max

/**
 * Lee qué franjas de los bordes reserva el sistema para su navegación (gestos Atrás
 * e Inicio, barra de estado, barra de navegación) en la orientación actual.
 */
object GestureZones {

    data class Screen(
        val width: Int,
        val height: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val gestureNav: Boolean,
    )

    fun read(ctx: Context, wm: WindowManager): Screen {
        val gestural = isGestureNavigation(ctx)
        var s = if (Build.VERSION.SDK_INT >= 30) readModern(wm, gestural) else readLegacy(ctx, wm, gestural)
        if (gestural) {
            // Margen mínimo por si el sistema (p. ej. HyperOS) no informa del tamaño real de sus zonas.
            s = s.copy(
                left = max(s.left, ctx.dpi(MIN_SIDE_DP)),
                right = max(s.right, ctx.dpi(MIN_SIDE_DP)),
                bottom = max(s.bottom, ctx.dpi(MIN_BOTTOM_DP)),
            )
        }
        return s
    }

    @RequiresApi(30)
    private fun readModern(wm: WindowManager, gestural: Boolean): Screen {
        val m = wm.currentWindowMetrics
        val ins = m.windowInsets
        val g = ins.getInsets(WindowInsets.Type.systemGestures())
        val mg = ins.getInsets(WindowInsets.Type.mandatorySystemGestures())
        val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        return Screen(
            width = m.bounds.width(),
            height = m.bounds.height(),
            left = maxOf(g.left, mg.left, bars.left),
            top = maxOf(g.top, mg.top, bars.top),
            right = maxOf(g.right, mg.right, bars.right),
            bottom = maxOf(g.bottom, mg.bottom, bars.bottom),
            gestureNav = gestural,
        )
    }

    @Suppress("DEPRECATION")
    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun readLegacy(ctx: Context, wm: WindowManager, gestural: Boolean): Screen {
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        fun dimen(name: String): Int {
            val id = ctx.resources.getIdentifier(name, "dimen", "android")
            return if (id > 0) ctx.resources.getDimensionPixelSize(id) else 0
        }
        val status = dimen("status_bar_height").takeIf { it > 0 } ?: ctx.dpi(24)
        val landscape = dm.widthPixels > dm.heightPixels
        val nav = dimen("navigation_bar_height")
        return Screen(dm.widthPixels, dm.heightPixels, 0, status, if (landscape) nav else 0, if (landscape) 0 else nav, gestural)
    }

    /** Navegación por gestos activa (Android: navigation_mode=2; HyperOS/MIUI: force_fsg_nav_bar=1). */
    fun isGestureNavigation(ctx: Context): Boolean {
        val cr = ctx.contentResolver
        val aosp = runCatching { Settings.Secure.getInt(cr, "navigation_mode", -1) == 2 }.getOrDefault(false)
        val miui = runCatching { Settings.Global.getInt(cr, "force_fsg_nav_bar", 0) == 1 }.getOrDefault(false)
        return aosp || miui
    }

    private const val MIN_SIDE_DP = 24
    private const val MIN_BOTTOM_DP = 32
}
