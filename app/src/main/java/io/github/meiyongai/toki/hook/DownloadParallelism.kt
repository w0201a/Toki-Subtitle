package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** A limit, never a grant. Each caller still checks its own feature, account and network rules. */
internal object DownloadParallelism {
    fun enabled(settings: ConfigSnapshot?): Boolean = settings?.boolean(ConfigSchema.PARALLEL_DOWNLOADS, false) == true
    fun current(): Boolean = enabled(ConfigClient.effectiveSnapshotOrNull())
}
