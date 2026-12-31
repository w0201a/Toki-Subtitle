package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.os.Looper
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.R
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier

/** Both share layouts in 47.6.3 accept an action next to the bound post's own save action. */
internal object PanoramaDownloadMenu {
    private const val OWNER = "PanoramaDownloadMenu"

    fun attach(module: XposedModule, loader: ClassLoader) {
        HookRuntime.install(OWNER) {
            val action = loader.loadClass("X.0Fzx")
            val post = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme")
            fun optional(name: String) = try { loader.loadClass(name) }
                catch (_: ClassNotFoundException) { null } catch (_: LinkageError) { null }
            val saves = PanoramaSaveBinding(action, Activity::class.java, post, buildMap {
                for ((name, expected) in listOf("X.10qF" to "save_photo", "X.0G3d" to "save", "X.10qW" to "save")) {
                    put(optional(name) ?: continue, expected)
                }
            }, optional("X.0POC"), optional("X.0POB"))
            check(action.getMethod("LJIIZILJ", TextView::class.java).returnType == Void.TYPE)
            check(action.methods.any { it.name == "LJJJJJ" && it.returnType == Void.TYPE && it.parameterCount == 2 })
            val base = loader.loadClass("X.0GBx")
            var installed = 0
            for ((name, listName) in listOf("X.0GBy" to "LLJLL", "X.18yN" to "LLJJJJ")) {
                val adapter = runCatching { loader.loadClass(name) }.getOrNull() ?: continue
                val list = adapter.declaredFields.singleOrNull {
                    it.name == listName && it.type == List::class.java && !Modifier.isStatic(it.modifiers)
                }?.apply { isAccessible = true } ?: continue
                val setter = SharePanelCleanupHook.dataMethod(adapter, base)
                if (setter.declaringClass != adapter) continue
                // Run after the user's share filters, including their replay on configuration changes.
                module.trackHook(OWNER, setter, requiresConfiguration = false).setPriority(-1000).intercept { chain ->
                    val owner = chain.thisObject
                    val original = chain.args[0] as? List<*>
                    if (original == null || owner == null || Looper.myLooper() !== Looper.getMainLooper())
                        return@intercept chain.proceed()
                    val binding = saves.select(original) ?: return@intercept chain.proceed()
                    val result = PanoramaAction.append(original, { it === binding.entry }) { save ->
                        val activity = binding.activity as? Activity ?: return@append null
                        val item = binding.post
                        val album = PanoramaFeed.fromPost(activity, item) ?: return@append null
                        if (!album.available()) return@append null
                        val title = HostSettingsEntry.localizedContext(activity).getString(R.string.panorama_title)
                        val menu = WeakReference(owner)
                        fun enabled() = !activity.isFinishing && !activity.isDestroyed && binding.enabled()
                        PanoramaAction(save, title, { view, text -> (view as? TextView)?.text = text }, ::enabled) { proxy ->
                            try {
                                val current = menu.get()?.let { list.get(it) as? List<*> }
                                if (current != null && current.any { it === proxy } && current.any { it === save } &&
                                    Looper.myLooper() === Looper.getMainLooper()) {
                                    // The host may dismiss the sheet after the click. Keep only its chosen post.
                                    val source = { if (enabled()) PanoramaFeed.fromPost(activity, item) else null }
                                    if (album.matches(source())) HostSettingsEntry.open(activity, panoramaSource = source)
                                }
                            } catch (_: Exception) {
                                HookRuntime.count(OWNER, "图集已变化")
                            }
                        }.create(action)
                    }
                    if (result === original) chain.proceed() else chain.proceed(arrayOf(result))
                }
                installed++
            }
            check(installed > 0)
        }
    }
}
