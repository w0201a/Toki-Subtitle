package io.github.meiyongai.toki.subtitle.util

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal enum class FrameworkLink { OFFLINE, OTHER, MANAGER_PENDING, MANAGER_SYNCED }

/** A visible activity may start one extra bounded pull cycle after losing a working manager.
 * Initial delivery belongs to requestConnection. A replacement service cancels the delayed retry.
 */
internal suspend fun recoverFrameworkWhileVisible(
    links: Flow<FrameworkLink>, pause: suspend () -> Unit, retry: () -> Unit
) {
    var hadManager = false
    var retried = false
    links.distinctUntilChanged().collectLatest { link ->
        when (link) {
            FrameworkLink.MANAGER_SYNCED -> hadManager = true
            FrameworkLink.OTHER -> hadManager = false
            FrameworkLink.OFFLINE, FrameworkLink.MANAGER_PENDING -> if (hadManager && !retried) {
                pause()
                retried = true
                retry()
            }
        }
    }
}
