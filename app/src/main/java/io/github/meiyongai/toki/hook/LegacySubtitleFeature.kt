package io.github.meiyongai.toki.subtitle.hook

import io.github.libxposed.api.XposedModule

/** Keep the old entry point for callers without maintaining a second caption renderer. */
internal object LegacySubtitleFeature {
    fun install(module: XposedModule, loader: ClassLoader, owner: String) =
        SubtitleFeature.install(module, loader, owner)
}
