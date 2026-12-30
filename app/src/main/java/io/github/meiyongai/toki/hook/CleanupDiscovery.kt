package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/** Bounded control identifiers only. Never retain labels, model values, URLs, account IDs or logs. */
internal object CleanupDiscovery {
    const val ENABLED = "cleanup_discovery_enabled"
    const val REPORT = "cleanupDiscovery"
    val areas = listOf("top", "toolbar", "bottom", "share", "side", "profile", "search", "inbox", "video")
    private const val PER_AREA = 32
    private const val ROW_LIMIT = 89
    private val technicalId = Regex("[A-Za-z][A-Za-z0-9_.-]{0,79}")
    private val privateId = Regex("[0-9]{6}|[A-Fa-f0-9]{16}|[A-Za-z0-9]{36}|(?i:token|password|sessionid|authorization|cookie|secret|api[_-]?key|private[_-]?key|user[_-]?id)")
    private val records = mutableMapOf<String, LinkedHashSet<String>>()
    private class SideTree(val owner: WeakReference<Any>, val structure: Field)
    private val trees = ArrayList<SideTree>()

    internal interface History {
        fun read(): String?
        fun save(value: String?)
        fun schedule(task: Runnable)
        fun cancel(task: Runnable)
    }
    private var history: History? = null
    private var active: Boolean? = null
    private var dirty = false
    private val flush = Runnable { synchronized(this) { savePending() } }

    // Bind only the host main process, after its settings overrides are available.
    fun attach(app: Context) {
        val main = Handler(Looper.getMainLooper())
        val prefs = try {
            app.getSharedPreferences("toki_cleanup_discovery", Context.MODE_PRIVATE)
        } catch (_: RuntimeException) { return }
        attach(object : History {
            override fun read() = prefs.getString(REPORT, null)
            override fun save(value: String?) {
                if (value == null && !prefs.contains(REPORT)) return
                prefs.edit().putString(REPORT, value).apply()
            }
            override fun schedule(task: Runnable) { main.postDelayed(task, 300L) }
            override fun cancel(task: Runnable) { main.removeCallbacks(task) }
        }, ConfigClient.effectiveSnapshotOrNull()?.boolean(ENABLED))
    }

    @Synchronized internal fun attach(store: History, initial: Boolean?) {
        clear()
        history = store
        configure(initial)
    }

    // A temporary loss of configuration pauses discovery. Only an observed OFF deletes the archive.
    @Synchronized fun configure(value: Boolean?) {
        if (history == null) {
            if (value != true) { trees.clear(); records.clear() }
            return
        }
        if (active == value) return
        val store = history ?: return
        if (dirty) {
            store.cancel(flush)
            if (value == null) savePending() else dirty = false
        }
        trees.clear()
        records.clear()
        active = value
        try {
            when (value) {
                true -> decode(store.read()).forEach { add(it.substringBefore(':'), it.substringAfter(':')) }
                false -> store.save(null)
                null -> Unit
            }
        } catch (_: RuntimeException) {
            // A missing or unreadable private store must not interrupt the host UI.
        }
    }

    private fun savePending() {
        if (!dirty) return
        dirty = false
        if (active == true) try {
            history?.save(rows().joinToString("\n"))
        } catch (_: RuntimeException) {
            // Keep the in-memory view and retry on the next new identifier.
        }
    }

    fun enabled() = ConfigClient.effectiveSnapshotOrNull()?.boolean(ENABLED) == true

    fun unknown(feature: String, area: String, key: String?) {
        if (area == "search" || area == "inbox" || area == "video") {
            if (feature != "PageCleanupHook") return
        } else if (feature != "LayoutCleanupHook" && feature != "SharePanelCleanupHook" && feature != "LayoutNavigation") return
        if (!enabled()) return
        record(area, key)
    }

    internal fun valid(area: String, key: String): Boolean =
        area in areas && (area != "video" || key == "video_repost_guide" || key == "video_repost_info") && key.length in 1..80 && technicalId.matches(key) && !privateId.containsMatchIn(key) &&
            (area != "profile" || key.removePrefix("cell_").toIntOrNull()?.let(CleanupComponentDiscovery::profileKey) == key)

    private fun add(area: String, key: String): Boolean {
        val bucket = records.getOrPut(area) { linkedSetOf() }
        if (!bucket.add(key)) return false
        if (bucket.size > PER_AREA) bucket.remove(bucket.first())
        return true
    }

    @Synchronized internal fun record(area: String, key: String?) {
        if (history != null && active != true) return
        if (key == null || !valid(area, key) || !add(area, key)) return
        val store = history ?: return
        if (!dirty) {
            dirty = true
            store.schedule(flush)
        }
    }

    // 47.6.3 may create the tree with null constructor arguments and fill structure later.
    // Keep no views or menu contents. Only revisit a bounded set of live models on an explicit query.
    @Synchronized internal fun observeSide(owner: Any?, field: Field?, initial: Map<*, *>?) {
        if (history != null && active != true) return
        if (owner != null && field != null) {
            trees.removeAll { it.owner.get() == null || it.owner.get() === owner }
            if (trees.size >= 8) trees.removeAt(0)
            trees.add(SideTree(WeakReference(owner), field))
        }
        collectSide(initial)
    }

    private fun collectSide(structure: Map<*, *>?) {
        try {
            CleanupComponentDiscovery.sideCandidates(structure).forEach { record("side", it) }
        } catch (_: RuntimeException) {
            // A mutable host collection can change during iteration. Retry on the next refresh.
        }
    }

    @Synchronized fun snapshot(): ArrayList<String> {
        val iterator = trees.iterator()
        while (iterator.hasNext()) {
            val tree = iterator.next()
            val owner = tree.owner.get()
            if (owner == null) iterator.remove()
            else try {
                collectSide(tree.structure.get(owner) as? Map<*, *>)
            } catch (_: IllegalAccessException) {
                iterator.remove()
            } catch (_: IllegalArgumentException) {
                iterator.remove()
            }
        }
        return rows()
    }
    @Synchronized internal fun pageRows(): List<String> =
        rows().filter { it.startsWith("search:") || it.startsWith("inbox:") }

    private fun rows(): ArrayList<String> = areas.flatMapTo(arrayListOf()) { area ->
        records[area].orEmpty().map { "$area:$it" }
    }

    @Synchronized fun clear() {
        configure(null)
        history = null
    }

    internal fun decode(value: String?): List<String> {
        if (value.isNullOrEmpty() || value.length > areas.size * PER_AREA * (ROW_LIMIT + 1)) return emptyList()
        return parse(value.split('\n', limit = areas.size * PER_AREA + 1))
    }

    internal fun parse(rows: List<String>): List<String> {
        val counts = mutableMapOf<String, Int>()
        return rows.take(areas.size * PER_AREA).distinct().filter { row ->
            if (row.length > ROW_LIMIT) return@filter false
            val area = row.substringBefore(':')
            val count = counts.getOrDefault(area, 0)
            if (count >= PER_AREA || !valid(area, row.substringAfter(':', ""))) return@filter false
            counts[area] = count + 1
            true
        }
    }

    // Menu cell numbers have no built-in dictionary. The first non-empty batch is the comparison baseline.
    internal fun withProfileBaseline(seen: Set<String>, rows: List<String>): Set<String> =
        if (seen.any { it.startsWith("profile:") }) seen else seen + rows.filter { it.startsWith("profile:") }
}
