package io.github.meiyongai.toki.subtitle.update

import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal data class UpdateState(
    val nextAutomaticAt: Long = 0,
    val pending: AppRelease? = null,
    val notified: ReleaseVersion? = null,
    val ignored: ReleaseVersion? = null,
)
internal interface UpdateStateStore {
    val lock: Any get() = this
    fun read(): UpdateState
    /** Must be synchronous and fail if persistence is not acknowledged. */
    fun write(state: UpdateState)
}
internal fun interface ReleaseSource { fun latest(): AppRelease? }
internal sealed interface UpdateResult {
    data class Available(val release: AppRelease) : UpdateResult
    data object UpToDate : UpdateResult
    data object NotDue : UpdateResult
    data object Busy : UpdateResult
    data object Failed : UpdateResult
}

/** One check per foreground entry. Only an explicit user action suppresses a version. */
internal class UpdateEngine(
    val installed: ReleaseVersion,
    private val store: UpdateStateStore,
    private val source: ReleaseSource,
) {
    private val checking = AtomicBoolean()
    private val stateLock = store.lock
    private var offered: AppRelease? = null

    // Cancelling a foreground coroutine cannot interrupt a blocking HTTPS read.
    // A new visit shares persistence and stale-response ordering, but not the old busy flag.
    fun forVisit() = UpdateEngine(installed, store, source)

    fun check(manual: Boolean): UpdateResult {
        if (!checking.compareAndSet(false, true)) return UpdateResult.Busy
        val request = Any()
        try {
            synchronized(stateLock) {
                store.read() // Never overwrite an unreadable state.
                offered = null
                latestRequest[stateLock] = request
            }
            val release = source.latest()
            synchronized(stateLock) {
                if (latestRequest[stateLock] !== request) return UpdateResult.Busy
                val state = store.read()
                val newer = release?.takeIf { it.version > installed }
                if (newer != state.pending || state.nextAutomaticAt != 0L || state.notified != null)
                    store.write(state.copy(nextAutomaticAt = 0, pending = newer, notified = null))
                if (newer == null) return UpdateResult.UpToDate
                if (!manual && state.ignored == newer.version) return UpdateResult.NotDue
                offered = newer
                return UpdateResult.Available(newer)
            }
        } catch (_: Exception) {
            return UpdateResult.Failed
        } finally { checking.set(false) }
    }

    /** Consume only this check's offer, so a later opening can notify again. */
    fun claimNotice(release: AppRelease, manual: Boolean): Boolean = synchronized(stateLock) {
        try {
            val state = store.read()
            if (offered != release || state.pending != release || release.version <= installed ||
                (!manual && state.ignored == release.version)) return false
            offered = null
            true
        } catch (_: Exception) { false }
    }

    fun ignore(release: AppRelease): Boolean = ignoreVersion(release.version)

    fun ignoreVersion(version: ReleaseVersion): Boolean = synchronized(stateLock) {
        try {
            val state = store.read()
            if (version <= installed || state.pending?.version != version) return false
            if (state.ignored != version) store.write(state.copy(ignored = version))
            offered = null
            true
        } catch (_: Exception) { false }
    }

    companion object {
        private val latestRequest = Collections.synchronizedMap(WeakHashMap<Any, Any>())
    }
}
