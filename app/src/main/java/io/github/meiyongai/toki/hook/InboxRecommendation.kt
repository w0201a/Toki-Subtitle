package io.github.meiyongai.toki.subtitle.hook

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Only the inbox first-page provider. Notifications and followers share the widget class
 * but have different providers. Never mask their data or the shared message recycler.
 */
internal class InboxRecommendation {
    @Volatile private var hidden = false

    fun configure(verifiedAndEnabled: Boolean) { hidden = verifiedAndEnabled }

    fun include(native: () -> Boolean): Boolean = !hidden && native()

    companion object {
        fun resolve(loader: ClassLoader): Method {
            val provider = loader.loadClass("com.ss.android.ugc.aweme.relation.recuser.inbox.RecommendUserWidgetV2Injector")
            val protocol = loader.loadClass("com.ss.android.ugc.aweme.inbox.widget.v2.inbox.InboxFragmentWidgetInjectProtocol")
            return entry(provider, protocol)
        }

        fun entry(provider: Class<*>, protocol: Class<*>): Method {
            require(protocol.isInterface && protocol in provider.interfaces)
            val method = provider.getDeclaredMethod("enable")
            require(method.returnType == Boolean::class.javaPrimitiveType &&
                method.returnType == protocol.getMethod("enable").returnType &&
                Modifier.isPublic(method.modifiers) && !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers))
            return method
        }
    }
}
