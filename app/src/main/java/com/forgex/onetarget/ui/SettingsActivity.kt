package com.forgex.onetarget.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.forgex.onetarget.BuildConfig
import com.forgex.onetarget.R
import com.forgex.onetarget.core.NativeCore
import com.forgex.onetarget.data.AppRepository
import com.forgex.onetarget.data.Prefs
import com.forgex.onetarget.overlay.OverlayService
import com.forgex.onetarget.system.SystemSetup
import com.forgex.onetarget.util.dp
import com.forgex.onetarget.util.dpi
import com.forgex.onetarget.util.roundedBg

/**
 * Configuración y puesta en marcha. La interfaz se construye en código para no
 * depender de AppCompat/Material y mantener el APK pequeño.
 */
@Suppress("UseSwitchCompatOrMaterialCode")
class SettingsActivity : Activity() {

    private val prefs get() = AppRepository.prefs
    private lateinit var root: LinearLayout
    private val refreshers = ArrayList<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(20), dpi(28), dpi(20), dpi(40))
        }
        val scroll = ScrollView(this).apply {
            addView(root)
            fitsSystemWindows = true
        }
        setContentView(scroll)
        build()
    }

    override fun onResume() {
        super.onResume()
        // Autorreparación: si estaba activado pero el sistema cerró el servicio, se reinicia.
        if (prefs.enabled && SystemSetup.canDrawOverlays(this) && !OverlayService.running) {
            OverlayService.start(this)
        }
        refreshers.forEach { it() }
    }

    private fun build() {
        root.addView(text(getString(R.string.app_name), 30f, bold = true))
        root.addView(text("Menú circular en los bordes, encima de HyperOS · núcleo Rust v${NativeCore.version()}", 14f, dim = true))

        // --- Activación ---
        section("Estado")
        card {
            switchRow(
                "Menú de bordes activo",
                "Mantén pulsado un borde de la pantalla para abrir el menú.",
                checked = { prefs.enabled },
            ) { on ->
                if (on) {
                    if (!SystemSetup.canDrawOverlays(this@SettingsActivity)) {
                        toast("Primero concede \"Mostrar sobre otras apps\"")
                        SystemSetup.open(this@SettingsActivity, SystemSetup.overlayIntent(this@SettingsActivity))
                        false
                    } else {
                        prefs.enabled = true
                        OverlayService.start(this@SettingsActivity)
                        true
                    }
                } else {
                    prefs.enabled = false
                    OverlayService.stop(this@SettingsActivity)
                    true
                }
            }
            buttonRow(
                "Servicio", "Si está detenido, el menú no aparece. Pulsa para reiniciarlo.",
                status = {
                    if (OverlayService.running) "En marcha" to getColor(R.color.ok)
                    else "Detenido" to getColor(R.color.warn)
                },
            ) {
                if (!SystemSetup.canDrawOverlays(this@SettingsActivity)) {
                    toast("Falta el permiso \"Mostrar sobre otras apps\"")
                } else {
                    prefs.enabled = true
                    OverlayService.stop(this@SettingsActivity)
                    OverlayService.start(this@SettingsActivity)
                    root.postDelayed({ refreshers.forEach { it() } }, 600)
                }
            }
            buttonRow("Probar el menú ahora", "Lo abre en el borde derecho, a media altura.", status = { null }) {
                if (!SystemSetup.canDrawOverlays(this@SettingsActivity)) {
                    toast("Falta el permiso \"Mostrar sobre otras apps\"")
                } else {
                    OverlayService.send(this@SettingsActivity, OverlayService.ACTION_TEST_PIE)
                }
            }
        }

        // --- Permisos ---
        section("Permisos")
        card {
            buttonRow(
                "Mostrar sobre otras apps", "Obligatorio: dibuja los bordes, el menú y el cajón.",
                status = { ok(SystemSetup.canDrawOverlays(this@SettingsActivity)) },
            ) { SystemSetup.open(this@SettingsActivity, SystemSetup.overlayIntent(this@SettingsActivity)) }

            if (Build.VERSION.SDK_INT >= 33) {
                buttonRow(
                    "Notificaciones", "Recomendado: muestra el aviso con Pausar/Reanudar.",
                    status = { ok(SystemSetup.hasNotificationPermission(this@SettingsActivity)) },
                ) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
            }

            buttonRow(
                "Sin restricciones de batería", "Recomendado: evita que el sistema cierre el servicio.",
                status = { ok(SystemSetup.ignoresBatteryOptimizations(this@SettingsActivity)) },
            ) { SystemSetup.open(this@SettingsActivity, SystemSetup.batteryIntent(this@SettingsActivity)) }

            if (SystemSetup.isXiaomi) {
                buttonRow(
                    "HyperOS · Inicio automático", "Actívalo para OneTarget, o el servicio no volverá tras reiniciar.",
                    status = { "Revisar" to getColor(R.color.warn) },
                ) { SystemSetup.open(this@SettingsActivity, SystemSetup.xiaomiAutostartIntent()) }
                buttonRow(
                    "HyperOS · Otros permisos",
                    "Activa \"Mostrar ventanas emergentes mientras se ejecuta en segundo plano\". Sin esto, HyperOS bloquea abrir apps desde el menú.",
                    status = { "Revisar" to getColor(R.color.warn) },
                ) { SystemSetup.open(this@SettingsActivity, SystemSetup.xiaomiOtherPermissionsIntent(this@SettingsActivity)) }
            }

            if (BuildConfig.GESTURE_SERVICE) {
                buttonRow(
                    "Gestos del sistema en los bordes (opcional)",
                    "Si los bordes te bloquean el gesto Atrás, activa \"OneTarget · gestos de borde\" en Accesibilidad. " +
                        "En Android 13+ con APK instalado a mano: Ajustes de la app → ⋮ → \"Permitir ajustes restringidos\".",
                    status = {
                        if (SystemSetup.isAccessibilityEnabled(this@SettingsActivity)) ok(true)
                        else "Opcional" to getColor(R.color.text_dim)
                    },
                ) { SystemSetup.open(this@SettingsActivity, SystemSetup.accessibilityIntent()) }
            }
        }

        // --- Bordes ---
        section("Bordes")
        root.addView(text(
            "Compatibles con la navegación por gestos: las zonas se colocan justo por dentro de las que usa " +
                "Android/HyperOS para Atrás e Inicio, así que esos gestos funcionan igual. " +
                "Activa \"Resaltar zonas de borde\" para verlas.",
            13f, dim = true,
        ).apply { setPadding(dpi(4), 0, dpi(4), dpi(10)) })
        card {
            switchRow("Borde izquierdo", null, checked = { prefs.edgeLeft }) { prefs.edgeLeft = it; true }
            switchRow("Borde derecho", null, checked = { prefs.edgeRight }) { prefs.edgeRight = it; true }
            switchRow("Borde inferior", "Justo por encima de la zona del gesto Inicio.", checked = { prefs.edgeBottom }) {
                prefs.edgeBottom = it; true
            }
            switchRow("Borde superior", "Justo debajo de la barra de estado.", checked = { prefs.edgeTop }) {
                prefs.edgeTop = it; true
            }
            seekRow("Grosor de la zona", Prefs.MIN_THICKNESS, Prefs.MAX_THICKNESS, 1, { prefs.edgeThicknessDp }, { "$it dp" }) {
                prefs.edgeThicknessDp = it
            }
            seekRow("Separación extra del borde", 0, Prefs.MAX_EXTRA, 1, { prefs.edgeExtraDp }, { "$it dp" }) {
                prefs.edgeExtraDp = it
            }
            seekRow("Tiempo de pulsación", Prefs.MIN_LONG_PRESS, Prefs.MAX_LONG_PRESS, 50, { prefs.longPressMs }, { "$it ms" }) {
                prefs.longPressMs = it
            }
            switchRow(
                "Evitar la zona del teclado",
                "Las franjas ya quedan detrás del teclado. Si aun así te estorban al escribir, " +
                    "actívalo: los bordes laterales solo funcionarán en la mitad superior.",
                checked = { prefs.edgeAvoidKeyboard },
            ) { prefs.edgeAvoidKeyboard = it; true }
            switchRow("Resaltar zonas de borde", "Útil para ajustar el grosor.", checked = { prefs.showEdges }) {
                prefs.showEdges = it; true
            }
            if (BuildConfig.GESTURE_SERVICE) {
                switchRow(
                    "Deslizar = Atrás / Inicio / Notificaciones",
                    "Requiere el servicio de accesibilidad opcional.",
                    checked = { prefs.gesturePassthrough },
                ) { prefs.gesturePassthrough = it; true }
            }
        }

        // --- Menú circular ---
        section("Menú circular")
        card {
            buttonRow(
                "Elegir apps del menú",
                "Hasta ${Prefs.MAX_PIE}. Sin elegir, se usan las que más abres.",
                status = { "${prefs.favorites.size}/${Prefs.MAX_PIE}" to getColor(R.color.accent) },
            ) { startActivity(Intent(this@SettingsActivity, FavoritesPickerActivity::class.java)) }
            switchRow("Vibración", null, checked = { prefs.haptics }) { prefs.haptics = it; true }
        }

        root.addView(text(
            "Desde el cajón: mantén pulsada una app para añadirla o quitarla del menú circular.",
            13f, dim = true,
        ).apply { setPadding(dpi(4), dpi(20), dpi(4), 0) })
    }

    // --- Constructores de UI ---

    private fun ok(v: Boolean): Pair<String, Int> =
        if (v) "Activo" to getColor(R.color.ok) else "Falta" to getColor(R.color.warn)

    private fun text(s: String, sp: Float, bold: Boolean = false, dim: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(getColor(if (dim) R.color.text_dim else R.color.text))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun section(title: String) {
        root.addView(text(title.uppercase(), 13f, bold = true, dim = true).apply {
            letterSpacing = 0.08f
            setPadding(dpi(4), dpi(28), dpi(4), dpi(10))
        })
    }

    private var currentCard: LinearLayout? = null

    private fun card(block: () -> Unit) {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(getColor(R.color.surface), dp(20f))
            setPadding(dpi(4), dpi(6), dpi(4), dpi(6))
        }
        currentCard = c
        block()
        root.addView(c)
        currentCard = null
    }

    private fun rowBase(title: String, subtitle: String?): Pair<LinearLayout, LinearLayout> {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), dpi(12), dpi(16), dpi(12))
            minimumHeight = dpi(60)
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 16f))
        if (subtitle != null) texts.addView(text(subtitle, 13f, dim = true).apply { setPadding(0, dpi(2), 0, 0) })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        currentCard!!.addView(row)
        return row to texts
    }

    /** [onChange] devuelve false para rechazar el cambio. */
    private fun switchRow(title: String, subtitle: String?, checked: () -> Boolean, onChange: (Boolean) -> Boolean) {
        val (row, _) = rowBase(title, subtitle)
        val sw = Switch(this)
        var updating = false
        sw.setOnCheckedChangeListener { _, v ->
            if (updating) return@setOnCheckedChangeListener
            if (!onChange(v)) {
                updating = true
                sw.isChecked = !v
                updating = false
            }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        refreshers += {
            updating = true
            sw.isChecked = checked()
            updating = false
        }
    }

    private fun buttonRow(title: String, subtitle: String?, status: () -> Pair<String, Int>?, onClick: () -> Unit) {
        val (row, _) = rowBase(title, subtitle)
        val badge = text("", 13f, bold = true).apply {
            setPadding(dpi(12), 0, 0, 0)
            gravity = Gravity.END
        }
        row.addView(badge)
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        if (tv.resourceId != 0) row.setBackgroundResource(tv.resourceId)
        row.setOnClickListener { onClick() }
        refreshers += {
            val s = status()
            badge.visibility = if (s == null) View.GONE else View.VISIBLE
            if (s != null) {
                badge.text = s.first
                badge.setTextColor(s.second)
            }
        }
    }

    private fun seekRow(
        title: String, min: Int, max: Int, step: Int,
        value: () -> Int, format: (Int) -> String, onChange: (Int) -> Unit,
    ) {
        val (_, texts) = rowBase(title, null)
        val label = texts.getChildAt(0) as TextView
        val bar = SeekBar(this).apply { this.max = (max - min) / step }
        texts.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpi(6)
        })
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                val v = min + p * step
                label.text = "$title · ${format(v)}"
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) = Unit
        })
        refreshers += {
            val v = value()
            bar.progress = (v - min) / step
            label.text = "$title · ${format(v)}"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshers.forEach { it() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
