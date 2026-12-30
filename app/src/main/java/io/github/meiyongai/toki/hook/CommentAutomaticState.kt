package io.github.meiyongai.toki.subtitle.hook

import android.os.Handler
import android.os.Looper
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** The one-tap entry and the native automatic preference are separate controls. */
internal class CommentAutomaticState(private val loader: ClassLoader) {
    // Verified 47.6.3 X.0F3W.LIZLLL reads this preference before its play-count filter.
    // Resolve the methods once. The preference object itself may change between accounts.
    private val reader: (() -> Boolean)? by lazy {
        try {
            val app = checkNotNull(HookRuntime.hostContext)
            check(CommentPageCodeGate.verify(app))
            val provider = loader.loadClass("X.06Fh").getDeclaredMethod("LIZ").apply {
                check(Modifier.isStatic(modifiers))
                isAccessible = true
            }
            val read = provider.returnType.getMethod("LJJJLZIJ").apply {
                check(returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(modifiers))
                isAccessible = true
            }
            val value: () -> Boolean = { read.invoke(provider.invoke(null)) == true }
            value
        } catch (_: ReflectiveOperationException) { null }
        catch (_: RuntimeException) { null }
        catch (_: LinkageError) { null }
    }

    companion object {
        internal fun permits(entry: Boolean, localOnly: Boolean, native: Boolean?): Boolean =
            entry && !localOnly && native == true
    }

    fun enabled(): Boolean? {
        val settings = ConfigClient.effectiveSnapshotOrNull() ?: return null
        val entry = settings.boolean(CommentTranslateHook.KEY_COMMENT_TRANSLATE_ENABLED)
        val localOnly = settings.boolean(TranslationNetworkPolicy.KEY)
        if (!entry || localOnly) return false
        return try { permits(entry, localOnly, reader?.invoke()) }
        catch (_: Exception) { false }
        catch (_: LinkageError) { false }
    }

    // Host switches do not emit Toki configuration events. Observe only while cells are bound,
    // including when the user turns automatic translation on without scrolling.
    inner class Observer(private val changed: () -> Unit) : AutoCloseable {
        private val main = Handler(Looper.getMainLooper())
        private val bound = WeakHashMap<Any, Unit>()
        private var last: Boolean? = null
        private var pending = false
        private var closed = false
        private val checkState = object : Runnable {
            override fun run() {
                pending = false
                if (closed || bound.isEmpty()) return
                val current = enabled()
                if (current != last) {
                    last = current
                    try { changed() }
                    catch (_: Exception) { close() }
                    catch (_: LinkageError) { close() }
                }
                schedule()
            }
        }
        private fun schedule() {
            if (!closed && !pending && bound.isNotEmpty()) {
                pending = true
                main.postDelayed(checkState, 350)
            }
        }
        fun bind(cell: Any) {
            if (closed) return
            if (bound.isEmpty()) last = enabled()
            bound[cell] = Unit
            schedule()
        }
        fun unbind(cell: Any) {
            bound.remove(cell)
            if (bound.isEmpty()) {
                main.removeCallbacks(checkState)
                pending = false
            }
        }
        override fun close() {
            closed = true
            main.removeCallbacks(checkState)
            bound.clear()
        }
    }
}
