package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot

/** 一次宿主会话的安装与配置契约，未安装功能不能经交叉调用局部启用。 */
internal class HostFeaturePlan(private val startup: ConfigSnapshot?) {
    private val rejected = mutableSetOf<String>()
    private val startupFeatures: Set<String> = ConfigSchema.featureSwitches.keys.filterTo(linkedSetOf()) {
        startup != null && enabled(it, startup)
    }
    private var liveFeatures: Set<String> = emptySet()
    private var immersiveLiveCapability = false
    @Synchronized fun permitImmersiveLive() { immersiveLiveCapability = true }
    private fun canInstallLive(feature: String) = feature in liveInstallable &&
        (feature != "ImmersiveFullScreenHook" || immersiveLiveCapability)
    val features: Set<String>
        @Synchronized get() = (startupFeatures + liveFeatures) - rejected
    val platformFeatures: Set<String> get() = features.intersect(platform)
    private val downloadRepair = startup?.boolean("download_force_no_watermark") == true
    val directHostFeatures: Set<String> get() = features.intersect(directHost) +
        if ("DownloadHook" in features && !downloadRepair) setOf("DownloadHook") else emptySet()
    val adaptedFeatures: Set<String> get() = features - platform - directHostFeatures
    val symbols: Set<HostSymbol> get() = adaptedFeatures.flatMapTo(linkedSetOf()) { feature ->
        symbolDependencies.getValue(feature)
    }
    val requiresScan: Boolean get() = symbols.isNotEmpty()

    /** Candidate discovery does not enable any business callback before hooks are installed. */
    @Synchronized fun liveCandidates(requested: ConfigSnapshot): List<String> = liveInstallable.filter {
        it !in features && it !in rejected && canInstallLive(it) && enabled(it, requested) &&
            (it != "DownloadHook" || downloadRepair || requested.boolean("download_path_enabled") ||
                requested.boolean("download_filename_enabled"))
    }.sortedBy { if (it == "ProgressBarHook") 0 else 1 }

    /** Admit only after installation succeeds. Failed or startup-frozen features cannot be promoted. */
    @Synchronized fun admitLive(feature: String): Boolean {
        require(feature in liveInstallable)
        if (feature in rejected || !canInstallLive(feature)) return false
        if (feature == "AutoCleanModeHook" && ("ProgressBarHook" !in features || "ProgressBarHook" in rejected)) return false
        liveFeatures = liveFeatures + feature
        return true
    }

    /** 注册失败的安装单元不再提供有效开关；依赖单元同时失去运行资格。 */
    @Synchronized fun reject(feature: String) {
        rejected.add(feature)
        if (feature == "ProgressBarHook") rejected.add("AutoCleanModeHook")
    }

    /** 有效配置只允许本次安装范围内的热更新；启动设置采用明确冻结的字段。 */
    @Synchronized fun apply(requested: ConfigSnapshot): ConfigSnapshot {
        val values = requested.configuration().toMutableMap()
        for ((feature, switches) in ConfigSchema.featureSwitches) {
            if (feature !in features || feature in rejected) switches.forEach { values[it] = false }
        }
        if ("AutoCleanModeHook" !in features || "AutoCleanModeHook" in rejected) values["clean_mode_show_progress_bar"] = false
        if (!downloadRepair) values["download_force_no_watermark"] = false
        for ((feature, keys) in startupKeys) {
            if (feature !in features || feature in rejected || feature in liveFeatures) continue
            val original = checkNotNull(startup).configuration()
            for (key in keys) {
                if (key in original) values[key] = original.getValue(key) else values.remove(key)
            }
        }
        return ConfigSnapshot(values, requested.revision, requested.importRevision)
    }

    /** 无关配置版本变化不要求重启，只比较该功能影响运行的字段。 */
    @Synchronized fun requiresRestart(feature: String, requested: ConfigSnapshot): Boolean {
        val owner = feature
        if (owner in rejected) return enabled(feature, requested)
        if (owner == "DownloadHook" && !downloadRepair && requested.boolean("download_force_no_watermark")) return true
        if (owner !in features) return enabled(feature, requested) &&
            (!canInstallLive(owner) || owner in rejected)
        if (owner in liveFeatures) return false
        val keys = startupKeys[owner] ?: return false
        val original = checkNotNull(startup)
        return keys.any { value(original, it) != value(requested, it) }
    }

    fun appliedRevision(feature: String, requested: ConfigSnapshot): Long =
        if (feature in startupKeys && requiresRestart(feature, requested)) checkNotNull(startup).revision
        else requested.revision

    companion object {
        val platform = setOf("SimHook", "LocaleHook", "TimeZoneHook", "GpsHook")
        val directHost = setOf("DanmakuEntranceHook", "HdrPlaybackHook", "VideoLoudnessHook", "StatusBarHook", "VideoDurationAlertHook", "ScreenCaptureHook", "SharePanelCleanupHook", "AuthorLocationHook", "QuickCommentCleanupHook", "TemplateCleanupHook", "PageCleanupHook", "HoldSpeedGestureHook", "OfflineVideoHook")
        // Environment, fixed rate, menu reads and audio group reads update live; immersive window restoration remains separate.
        val liveInstallable = setOf("OfflineCommentDownloadHook", "LayoutCleanupHook", "AuthorLocationHook", "CommentTranslateHook",
            "CommentCopyHook", "CommentStickerDownloadHook", "ManualCommentTranslateHook", "CachedCommentTranslateHook", "VideoTranslateHook", "LiveSwipeLockHook",
            "FeedFilterHook", "ProgressBarHook", "AutoCleanModeHook", "AutoScrollHook", "MusicUnlockHook", "PlaybackSpeedHook", "SpeedOptions", "BackgroundAudioHook", "DownloadHook", "ImmersiveFullScreenHook") + directHost + platform

        fun liveSymbols(features: Collection<String>): Set<HostSymbol> {
            require(features.all { it in liveInstallable })
            return features.filter { it !in directHost && it !in platform && it != "DownloadHook" }.flatMapTo(linkedSetOf()) { symbolDependencies.getValue(it) }
        }

        fun enabled(feature: String, snapshot: ConfigSnapshot): Boolean = when (feature) {
            "DanmakuEntranceHook", "QuickCommentCleanupHook", "TemplateCleanupHook" ->
                snapshot.boolean(io.github.meiyongai.toki.subtitle.model.LayoutGroup.SIDE.opacityEnabledKey) ||
                    ConfigSchema.featureSwitches.getValue(feature).any { snapshot.boolean(it) }
            "LayoutCleanupHook", "SharePanelCleanupHook", "PageCleanupHook" ->
                snapshot.boolean(CleanupDiscovery.ENABLED) || DiscoverySelection.requires(feature, snapshot) ||
                    ConfigSchema.featureSwitches.getValue(feature).any { snapshot.boolean(it) }
            // Offline originals need the timeline and renderer even without translation or styling.
            // Keep the offline switch owned exclusively by OfflineVideoHook.
            "VideoTranslateHook" -> snapshot.boolean(OfflineVideoHook.KEY) ||
                ConfigSchema.featureSwitches.getValue(feature).any { snapshot.boolean(it) }
            "ProgressBarHook" -> snapshot.boolean("always_show_progress_bar") || snapshot.boolean("clean_mode_on_play")
            // Diagnostics can ask about a subordinate hook without a dedicated settings switch.
            else -> ConfigSchema.featureSwitches[feature]?.any { snapshot.boolean(it) } == true
        }

        private fun value(snapshot: ConfigSnapshot, key: String): Any? =
            if (key in ConfigSchema.booleanDefaults) snapshot.boolean(key) else snapshot.string(key)

        private val startupKeys = mapOf(
            // 当前沉浸修改没有成对恢复全部宿主布局/背景，明确按会话应用。
            "ImmersiveFullScreenHook" to setOf("immersive_full_screen"),
        )
        private val fixedSpeedSymbols = setOf(HostSymbol.PLAYER_CONTROLLER, HostSymbol.PLAYER_MANAGER, HostSymbol.SPEED_MANAGER)
        private val speedMenuSymbols = setOf(HostSymbol.SPEED_OPTIONS)
        private val symbolDependencies = mapOf(
            "OfflineCommentDownloadHook" to setOf(HostSymbol.COMMENT_TRANSLATION),
            "PlaybackSpeedHook" to fixedSpeedSymbols,
            "SpeedOptions" to speedMenuSymbols,
            "BackgroundAudioHook" to setOf(HostSymbol.BACKGROUND_AUDIO),
            "LayoutCleanupHook" to setOf(HostSymbol.LAYOUT_TOP_TABS, HostSymbol.LAYOUT_TOOLBAR, HostSymbol.LAYOUT_BOTTOM_ITEM),
            "DownloadHook" to setOf(HostSymbol.DOWNLOAD_SOURCE),
            "FeedFilterHook" to setOf(HostSymbol.COLD_FEED, HostSymbol.PRELOADED_FEED, HostSymbol.OFFLINE_RECOVERY,
                HostSymbol.FEED_ADAPTER, HostSymbol.RECOMMEND_ADAPTER, HostSymbol.RECOMMEND_MODEL),
            "CommentTranslateHook" to setOf(HostSymbol.COMMENT_TRANSLATION),
            "ManualCommentTranslateHook" to setOf(HostSymbol.COMMENT_COPY, HostSymbol.COMMENT_TRANSLATION),
            "CachedCommentTranslateHook" to setOf(HostSymbol.COMMENT_TRANSLATION),
            "VideoTranslateHook" to setOf(HostSymbol.MENU_CAPTION_ACL, HostSymbol.CAPTION_CONSUMER, HostSymbol.TRANSLATION_REVERSE, HostSymbol.RECOMMEND_MODEL),
            "CommentCopyHook" to setOf(HostSymbol.COMMENT_COPY),
            "CommentStickerDownloadHook" to setOf(HostSymbol.COMMENT_COPY),
            "AuthorLocationHook" to setOf(HostSymbol.AUTHOR_LOCATION),
            "ProgressBarHook" to setOf(HostSymbol.SEEK_BAR, HostSymbol.DARK_LAYER, HostSymbol.SEEK_CONTROLLER),
            "AutoCleanModeHook" to setOf(HostSymbol.SEEK_BAR, HostSymbol.VIDEO_CELL, HostSymbol.PLAY_BUTTON),
            "ImmersiveFullScreenHook" to setOf(HostSymbol.RESERVED_AREA, HostSymbol.FEED_ADAPTION, HostSymbol.PHOTO_LAYOUT),
            "LiveSwipeLockHook" to setOf(HostSymbol.LIVE_VERTICAL_PAGER),
            "AutoScrollHook" to setOf(HostSymbol.SETTINGS, HostSymbol.SEARCH_AUTO_SCROLL,
                HostSymbol.AUTO_SCROLL_MENU, HostSymbol.AUTO_SCROLL_PLAYBACK, HostSymbol.AUTO_SCROLL_CONTEXT,
                HostSymbol.AUTO_SCROLL_REGISTRATION, HostSymbol.AUTO_SCROLL_REGISTER),
            "MusicUnlockHook" to setOf(HostSymbol.MUTE_INFO),
        )
    }
}
