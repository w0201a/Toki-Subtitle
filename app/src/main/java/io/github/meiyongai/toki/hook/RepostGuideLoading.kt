package io.github.meiyongai.toki.subtitle.hook

import android.view.ViewGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 47.6.3 uses a shared white bar for the guide, repost details and the carousel.
 * Stop only the guide request and its alternate content/animation path. Never skip
 * the shared constructor, model update, repost action or user-info binding.
 */
internal class RepostGuideLoading {
    @Volatile private var blocked = false

    fun configure(verifiedAndEnabled: Boolean) { blocked = verifiedAndEnabled }

    fun configure(ready: Boolean, enabled: Set<PageCleanupItem>) {
        configure(ready && PageCleanupItem.VIDEO_REPOST_GUIDE in enabled)
    }

    fun load(native: () -> Any?): Any? = if (blocked) null else native()

    companion object {
        fun resolve(loader: ClassLoader): List<Method> {
            val component = loader.loadClass("com.ss.android.ugc.aweme.upvote.detail.whitebar.UpvoteVideoAssemNew")
            val controller = loader.loadClass("X.0OWs")
            val guide = loader.loadClass("X.0AOQ")
            val callback = loader.loadClass("kotlin.jvm.functions.Function0")
            require(ViewGroup::class.java.isAssignableFrom(guide))
            return entries(component, controller, guide, callback)
        }

        internal fun entries(component: Class<*>, controller: Class<*>, guide: Class<*>,
                             callback: Class<*>): List<Method> {
            require(callback.isInterface && component.getDeclaredMethod("zq").returnType == controller)
            require(controller.getDeclaredField("LJFF").type == guide)
            require(guide.getDeclaredMethod("n0").returnType == Void.TYPE)
            val request = component.getDeclaredMethod("Vq", String::class.java, Boolean::class.javaPrimitiveType)
            val display = controller.getDeclaredMethod("LIZLLL", callback)
            return listOf(request, display).onEach { entry ->
                require(entry.returnType == Void.TYPE && Modifier.isPublic(entry.modifiers) &&
                    Modifier.isFinal(entry.modifiers) && !Modifier.isStatic(entry.modifiers))
            }
        }
    }
}
