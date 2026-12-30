package io.github.meiyongai.toki.subtitle.hook

import io.github.libxposed.api.XposedModule
import java.util.Locale

/** Only component metadata from the 47.6.3 feed tree and profile menu model. */
internal object CleanupComponentDiscovery {
    private const val SIDE = "LayoutSideDiscovery"
    private const val PROFILE = "LayoutProfileDiscovery"
    private val technicalId = Regex("[A-Za-z][A-Za-z0-9_.-]{0,79}")
    private val separator = Regex("[_.-]+")
    private val knownControls = mapOf(
        "avatar" to "avatar", "follow" to "follow",
        "like" to "like", "digg" to "like",
        "comment" to "comment", "comments" to "comment",
        "favorite" to "favorite", "favourite" to "favorite", "collect" to "favorite",
        "share" to "share", "music" to "music", "sound" to "music",
    )
    private val structural = setOf("container", "layout", "spacer", "divider", "guideline", "placeholder")
    private val decoration = setOf("video", "fcp", "feed", "right", "side", "sidebar", "interact",
        "action", "item", "icon", "btn", "button", "cover", "view", "container", "bar", "area")

    /** Only siblings of multiple distinct, recognized side controls qualify. */
    internal fun sideCandidates(structure: Map<*, *>?): Set<String> {
        if (structure == null || structure.size !in 1..512) return emptySet()
        val result = linkedSetOf<String>()
        for (children in structure.values) {
            if (children !is Set<*> || children.size !in 3..48) continue
            val controls = mutableSetOf<String>()
            val candidates = mutableListOf<String>()
            for (child in children) {
                if (child !is String || !technicalId.matches(child)) continue
                val parts = child.lowercase(Locale.ROOT).split(separator)
                val control = parts.filterNot { it in decoration }.singleOrNull()?.let { knownControls[it] }
                if (control != null) controls.add(control)
                else if (parts.none { it in structural }) candidates.add(child)
            }
            if (controls.size >= 2) result.addAll(candidates)
            if (result.size >= 48) break
        }
        return result.take(48).toSet()
    }

    internal fun profileKey(type: Int?): String? = type?.takeIf { it in 1..9999 }?.let { "cell_$it" }

    fun install(module: XposedModule, loader: ClassLoader, parent: String) {
        // Independent handles: an absent optional model must not revoke layout controls.
        HookRuntime.dependent(parent, SIDE)
        HookRuntime.install(SIDE) {
            val tree = loader.loadClass("com.ss.android.ugc.feed.platform.componentmanager.data.FcpTreeData")
            val constructor = tree.getDeclaredConstructor(String::class.java, Map::class.java)
            val structure = runCatching { tree.getField("structure") }.getOrNull()
                ?.takeIf { Map::class.java.isAssignableFrom(it.type) }
            module.trackHook(SIDE, constructor, requiresConfiguration = false).intercept { chain ->
                val result = chain.proceed()
                if (CleanupDiscovery.enabled()) {
                    CleanupDiscovery.observeSide(chain.thisObject, structure, chain.args[1] as? Map<*, *>)
                }
                result
            }
        }
        HookRuntime.dependent(parent, PROFILE)
        HookRuntime.install(PROFILE) {
            val cell = loader.loadClass(
                "com.ss.android.ugc.profile.business.profile.menu.business.content.business.base.Cell"
            )
            val getter = cell.getDeclaredMethod("getCellType")
            check(getter.returnType == Int::class.javaObjectType)
            module.trackHook(PROFILE, getter, requiresConfiguration = false).intercept { chain ->
                val result = chain.proceed()
                // The cell type is the sole metadata used. Never inspect tail text or the model's contents.
                profileKey(result as? Int)?.let { CleanupDiscovery.unknown(parent, "profile", it) }
                result
            }
        }
    }
}
