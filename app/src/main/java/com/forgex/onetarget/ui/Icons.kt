package com.forgex.onetarget.ui

import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.forgex.onetarget.R
import com.forgex.onetarget.data.AppEntry
import com.forgex.onetarget.data.AppRepository

/** Copia propia del icono: un mismo Drawable no puede mostrarse a la vez en vistas de distinto tamaño. */
private fun copyOf(d: Drawable): Drawable = d.constantState?.newDrawable()?.mutate() ?: d

/** Muestra el icono de [app]; si aún no está en caché lo carga en segundo plano. Seguro con vistas recicladas. */
fun ImageView.bindAppIcon(app: AppEntry) {
    setTag(R.id.tag_app_key, app.key)
    contentDescription = app.label
    val cached = AppRepository.cachedIcon(app)
    if (cached != null) {
        setImageDrawable(copyOf(cached))
        return
    }
    setImageDrawable(null)
    AppRepository.loadIcon(app) {
        if (getTag(R.id.tag_app_key) == app.key) AppRepository.cachedIcon(app)?.let { setImageDrawable(copyOf(it)) }
    }
}
