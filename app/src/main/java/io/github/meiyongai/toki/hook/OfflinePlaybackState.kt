package io.github.meiyongai.toki.subtitle.hook

import java.lang.ref.WeakReference

/** Selected playback only: preparing an adjacent holder must not reclassify the current operation. */
internal class OfflinePlaybackState {
    private var owner = WeakReference<Any>(null)
    private var video = ""
    @Volatile var offline = false
        private set
    @Volatile var revision = 0L
        private set

    @Synchronized fun select(holder: Any, id: String, offline: Boolean, rebound: Boolean = false) {
        val changedOwner = owner.get() !== holder
        if (changedOwner || video != id || this.offline != offline || rebound) revision++
        if (changedOwner) owner = WeakReference(holder)
        video = id; this.offline = offline
    }
    @Synchronized fun selectedOffline(id: String): Boolean =
        offline && id.isNotBlank() && video == id && owner.get() != null
    @Synchronized fun owns(holder: Any?, id: String): Boolean =
        holder != null && id.isNotBlank() && owner.get() === holder && video == id

    /** Selection may run before a player exists. A neighbouring holder cannot claim that pending selection. */
    @Synchronized fun awaitingVideo(holder: Any): Boolean = owner.get() === holder && video.isBlank()
    @Synchronized fun retire(holder: Any) {
        if (owner.get() !== holder) return
        owner.clear(); video = ""; revision++ // Preserve known content classification; it does not choose the networking policy.
    }
    @Synchronized fun clear(holder: Any? = null) {
        if (holder != null && owner.get() !== holder) return
        owner.clear(); video = ""; offline = false; revision++
    }
}

/** No Activity, view or comment body is retained globally. */
internal object OfflinePlaybackContext { val state = OfflinePlaybackState() }
