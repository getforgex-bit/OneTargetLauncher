package com.forgex.onetarget.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import android.util.LruCache
import com.forgex.onetarget.core.NativeCore
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** Una app que se puede abrir. [key] es estable entre reinicios: "serialUsuario/paquete/actividad". */
data class AppEntry(
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val section: Char,
    /** Categoría de la biblioteca (Rust: `library::classify`). */
    val category: Int,
    val installTime: Long,
) {
    val packageName: String get() = component.packageName
}

/** Carpeta de la biblioteca: [id] es una categoría (0..13) o una carpeta especial (100, 101). */
data class Folder(val id: Int, val apps: List<AppEntry>)

/**
 * Lista de apps instaladas (todas las cuentas/perfiles: incluye "Apps duales" de HyperOS),
 * con caché de iconos. La lista se recarga sola al instalar o desinstalar.
 */
object AppRepository {
    private const val TAG = "AppRepository"
    private const val DEFAULT_PIE_COUNT = 6

    private lateinit var appContext: Context
    private lateinit var launcherApps: LauncherApps
    private lateinit var userManager: UserManager
    lateinit var prefs: Prefs
        private set

    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()
    private val iconLoader = Executors.newFixedThreadPool(2)
    private val iconCache = LruCache<String, Drawable>(400)
    private val iconPending = HashMap<String, MutableList<() -> Unit>>()
    private val infos = HashMap<String, LauncherActivityInfo>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    /** Protege la coherencia entre el índice nativo y [indexed]. */
    private val lock = Any()
    /** Apps en el orden en que se pasaron al índice nativo. */
    private var indexed: List<AppEntry> = emptyList()

    /** Apps en orden alfabético. */
    @Volatile
    var apps: List<AppEntry> = emptyList()
        private set

    @Volatile
    private var byKey: Map<String, AppEntry> = emptyMap()

    private val reloadRunnable = Runnable { reload() }

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = Prefs(appContext)
        launcherApps = appContext.getSystemService(LauncherApps::class.java)
        userManager = appContext.getSystemService(UserManager::class.java)
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = scheduleReload()
            override fun onPackageAdded(packageName: String, user: UserHandle) = scheduleReload()
            override fun onPackageChanged(packageName: String, user: UserHandle) = scheduleReload()
            override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = scheduleReload()
            override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = scheduleReload()
        }, main)
        reload()
    }

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)

    private fun scheduleReload() {
        main.removeCallbacks(reloadRunnable)
        main.postDelayed(reloadRunnable, 400)
    }

    fun reload() {
        loader.execute {
            try {
                load()
            } catch (t: Throwable) {
                Log.e(TAG, "No se pudo cargar la lista de apps", t)
            }
            main.post { listeners.forEach { it() } }
        }
    }

    private fun load() {
        val self = appContext.packageName
        val found = ArrayList<LauncherActivityInfo>()
        val users = runCatching { launcherApps.profiles }.getOrNull() ?: listOf(Process.myUserHandle())
        for (user in users) {
            runCatching { launcherApps.getActivityList(null, user) }
                .onSuccess { list -> found += list.filter { it.componentName.packageName != self } }
        }
        val keys = found.map { keyOf(it.componentName, it.user) }
        val labels = found.map { it.label?.toString()?.trim().orEmpty().ifEmpty { it.componentName.packageName } }

        val categories = NativeCore.classify(
            found.map { it.componentName.packageName }.toTypedArray(),
            labels.toTypedArray(),
            IntArray(found.size) { found[it].applicationInfo.category },
            IntArray(found.size) {
                if (found[it].applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) NativeCore.APP_FLAG_SYSTEM else 0
            },
        )

        synchronized(lock) {
            val order = NativeCore.setApps(labels.toTypedArray())
            val sections = NativeCore.sections()
            val entries = found.indices.map { i ->
                AppEntry(
                    key = keys[i],
                    label = labels[i],
                    component = found[i].componentName,
                    user = found[i].user,
                    section = sections.getOrNull(i)?.toChar() ?: '#',
                    category = categories.getOrNull(i) ?: NativeCore.CAT_OTHER,
                    installTime = found[i].firstInstallTime,
                )
            }
            NativeCore.setUsage(FloatArray(entries.size) { prefs.usageScore(entries[it].key) })
            indexed = entries
            apps = order.map { entries[it] }
            byKey = entries.associateBy { it.key }
            synchronized(infos) {
                infos.clear()
                found.forEachIndexed { i, info -> infos[keys[i]] = info }
            }
        }
    }

    private fun keyOf(component: ComponentName, user: UserHandle): String =
        "${userManager.getSerialNumberForUser(user)}/${component.flattenToShortString()}"

    fun find(key: String): AppEntry? = byKey[key]

    /** Búsqueda (en el núcleo Rust): sin acentos, por palabras, iniciales y abreviaturas. */
    fun search(query: String, limit: Int = 200): List<AppEntry> = synchronized(lock) {
        val list = indexed
        NativeCore.search(query, limit).asList().mapNotNull { list.getOrNull(it) }
    }

    /** Apps más usadas recientemente. */
    fun topUsed(limit: Int): List<AppEntry> {
        val list = indexed
        if (list.isEmpty()) return emptyList()
        val scores = FloatArray(list.size) { prefs.usageScore(list[it].key) }
        val lasts = LongArray(list.size) { prefs.usageLast(list[it].key) }
        return NativeCore.usageRank(scores, lasts, System.currentTimeMillis(), Prefs.USAGE_HALF_LIFE_MS, limit)
            .asList().mapNotNull { list.getOrNull(it) }
    }

    /** Favoritos elegidos por el usuario (se omiten los desinstalados). */
    fun favorites(): List<AppEntry> = prefs.favorites.mapNotNull { byKey[it] }

    /**
     * Apps del menú circular: los favoritos; si no hay, las más usadas
     * completadas con las primeras en orden alfabético.
     */
    fun pieApps(): List<AppEntry> {
        val fav = favorites()
        if (fav.isNotEmpty()) return fav
        val result = LinkedHashMap<String, AppEntry>()
        topUsed(DEFAULT_PIE_COUNT).forEach { result[it.key] = it }
        for (a in apps) {
            if (result.size >= DEFAULT_PIE_COUNT) break
            result.putIfAbsent(a.key, a)
        }
        return result.values.toList()
    }

    /** Carpetas de la biblioteca (agrupación y orden calculados en Rust). */
    fun library(): List<Folder> {
        val list = apps
        if (list.isEmpty()) return emptyList()
        val flat = NativeCore.libraryFolders(
            IntArray(list.size) { list[it].category },
            FloatArray(list.size) { prefs.usageScore(list[it].key) },
            LongArray(list.size) { prefs.usageLast(list[it].key) },
            LongArray(list.size) { list[it].installTime },
            IntArray(list.size) { it }, // `apps` ya está en orden alfabético
            System.currentTimeMillis(),
            Prefs.USAGE_HALF_LIFE_MS,
        )
        val out = ArrayList<Folder>()
        var i = 0
        while (i + 1 < flat.size) {
            val id = flat[i]
            val n = flat[i + 1]
            val end = (i + 2 + n).coerceAtMost(flat.size)
            out += Folder(id, (i + 2 until end).mapNotNull { list.getOrNull(flat[it]) })
            i = end
        }
        return out
    }

    fun cachedIcon(app: AppEntry): Drawable? = iconCache.get(app.key)

    /** Icono desde caché o cargado en segundo plano; [onReady] se llama en el hilo principal. */
    fun loadIcon(app: AppEntry, onReady: () -> Unit) {
        if (iconCache.get(app.key) != null) {
            onReady()
            return
        }
        synchronized(iconPending) {
            val waiting = iconPending[app.key]
            if (waiting != null) {
                waiting += onReady
                return
            }
            iconPending[app.key] = mutableListOf(onReady)
        }
        iconLoader.execute {
            val info = synchronized(infos) { infos[app.key] }
            val icon = runCatching { info?.getBadgedIcon(0) }.getOrNull()
            if (icon != null) iconCache.put(app.key, icon)
            main.post {
                val callbacks = synchronized(iconPending) { iconPending.remove(app.key) }.orEmpty()
                if (icon != null) callbacks.forEach { it() }
            }
        }
    }

    /** Precarga iconos para que el menú circular aparezca completo desde el primer fotograma. */
    fun preloadIcons(list: List<AppEntry>) = list.forEach { loadIcon(it) {} }
}
