package com.forgex.onetarget.core

/**
 * Puente con el núcleo Rust (`core/` → libonetarget_core.so).
 *
 * Todo lo que es lógica pura (geometría del menú circular, búsqueda, orden
 * alfabético y ranking por uso) vive en Rust y está cubierto por `cargo test`.
 * Las funciones son seguras para llamarse desde cualquier hilo.
 */
object NativeCore {
    const val HIT_NONE = -1
    const val HIT_CENTER = -2

    const val EDGE_LEFT = 0
    const val EDGE_RIGHT = 1
    const val EDGE_TOP = 2
    const val EDGE_BOTTOM = 3

    /** Carpetas especiales de la biblioteca (ids de categoría normales: 0..13). */
    const val FOLDER_SUGGESTED = 100
    const val FOLDER_RECENT = 101
    const val CAT_OTHER = 0
    const val APP_FLAG_SYSTEM = 1

    init {
        System.loadLibrary("onetarget_core")
    }

    @JvmStatic external fun version(): String

    /** Sustituye la lista de apps. Devuelve el orden alfabético (índices de [labels]). */
    @JvmStatic external fun setApps(labels: Array<String>): IntArray

    /** Letra de sección (code point) de cada app, en el orden pasado a [setApps]. */
    @JvmStatic external fun sections(): IntArray

    /** Puntuación de uso de cada app (mismo orden que [setApps]) para desempatar búsquedas. */
    @JvmStatic external fun setUsage(scores: FloatArray)

    /** Índices (orden de [setApps]) que coinciden con [query], de más a menos relevantes. */
    @JvmStatic external fun search(query: String, limit: Int): IntArray

    /** Centro del menú circular `[cx, cy]`, completamente visible dentro del rectángulo útil. */
    @JvmStatic external fun pieCenter(
        edge: Int, touchX: Float, touchY: Float, outerR: Float, margin: Float,
        left: Float, top: Float, right: Float, bottom: Float,
    ): FloatArray

    /** Ángulo inicial (grados) para que el sector 0 quede centrado arriba. */
    @JvmStatic external fun pieStartAngle(count: Int): Float

    /** Sector bajo un toque: índice, [HIT_CENTER] o [HIT_NONE]. `outerLimit <= 0` = sin límite. */
    @JvmStatic external fun pieHit(
        cx: Float, cy: Float, x: Float, y: Float, innerR: Float,
        count: Int, startDeg: Float, outerLimit: Float,
    ): Int

    /** Sector durante el arrastre posterior a la pulsación larga (con zona muerta inicial). */
    @JvmStatic external fun pieDragHit(
        downX: Float, downY: Float, x: Float, y: Float, armThreshold: Float,
        cx: Float, cy: Float, innerR: Float, count: Int, startDeg: Float,
    ): Int

    /** Nueva puntuación de uso tras abrir una app. */
    @JvmStatic external fun usageBump(score: Float, lastMs: Long, nowMs: Long, halfLifeMs: Long): Float

    /** Índices de las apps más usadas, de más a menos. */
    @JvmStatic external fun usageRank(
        scores: FloatArray, lastMs: LongArray, nowMs: Long, halfLifeMs: Long, limit: Int,
    ): IntArray

    /**
     * Franja sensible de un borde que no pisa las zonas reservadas por el sistema
     * (gestos, barras). Devuelve `[x, y, ancho, alto]` o un array vacío si no cabe.
     */
    @JvmStatic external fun edgeZone(
        edge: Int, screenW: Int, screenH: Int,
        reservedLeft: Int, reservedTop: Int, reservedRight: Int, reservedBottom: Int,
        thickness: Int, extra: Int,
    ): IntArray

    /** Categoría de cada app (Social, Juegos, Música...). Ver `core/src/library.rs`. */
    @JvmStatic external fun classify(
        packages: Array<String>, labels: Array<String>, androidCategories: IntArray, flags: IntArray,
    ): IntArray

    /**
     * Biblioteca completa (automáticas + secciones propias + orden del usuario),
     * aplanada: `[id, n, i1..in, ...]`. [customFlat] usa el mismo formato.
     */
    @JvmStatic external fun libraryCompose(
        categories: IntArray, scores: FloatArray, lastMs: LongArray, installMs: LongArray,
        alphaRank: IntArray, customFlat: IntArray, order: IntArray, nowMs: Long, halfLifeMs: Long,
    ): IntArray
}
