package io.github.meiyongai.toki.subtitle.util

/** A retired Binder may die after its replacement has already connected. Identity, not equals, owns disconnect. */
internal class FrameworkServiceConnection {
    @Volatile private var current: Any? = null
    /** Scope queries run off-thread and must never hold the bind/death monitor across IPC. */
    fun currentService(): Any? = current
    @Synchronized fun bind(service: Any, connected: () -> Unit) {
        current = service
        connected()
    }
    @Synchronized fun died(service: Any, disconnected: () -> Unit) {
        if (current !== service) return
        current = null
        disconnected()
    }
}
