package io.github.meiyongai.toki.subtitle.hook

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** A distinct host action. Never delegate a click or a lifecycle callback to the save action. */
internal class PanoramaAction(
    private val save: Any,
    private val title: String,
    private val label: (Any?, String) -> Unit,
    private val enabled: () -> Boolean,
    private val open: (Any) -> Unit,
) : InvocationHandler {
    companion object {
        const val KEY = "toki_panorama"
        private val clicks = setOf("LJJJJJ", "LJJJLZIJ", "LJJIII", "LJJLI", "LJIILIIL")

        fun append(items: List<*>, isSave: (Any) -> Boolean, create: (Any) -> Any?): List<*> {
            var index = -1
            for ((i, item) in items.withIndex()) {
                if (item == null) continue
                if (Proxy.isProxyClass(item.javaClass) && Proxy.getInvocationHandler(item) is PanoramaAction) return items
                if (!isSave(item)) continue
                if (index != -1) return items
                index = i
            }
            if (index == -1) return items
            val action = create(checkNotNull(items[index])) ?: return items
            return ArrayList<Any?>(items).apply { add(index + 1, action) }
        }
    }

    fun create(type: Class<*>): Any = Proxy.newProxyInstance(type.classLoader, arrayOf(type), this)

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        return when (name) {
            "key" -> KEY
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString", "LJIIJ" -> title
            "LJIIZILJ" -> { label(args?.firstOrNull(), title); null }
            "enable" -> enabled()
            in clicks -> { if (enabled()) open(proxy); null }
            // Bind, impression and teardown callbacks must never initiate a download.
            else -> if (method.returnType == Void.TYPE) null
                else method.invoke(save, *(args ?: emptyArray()))
        }
    }
}
