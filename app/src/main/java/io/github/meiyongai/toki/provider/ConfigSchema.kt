package io.github.meiyongai.toki.subtitle.provider

/** 功能开关、默认值与配置文件校验的共同定义，不包含诊断或宿主缓存。 */
object ConfigSchema {
    // A device-local opt-in. It must never enable a feature or grant network access on its own.
    const val PARALLEL_DOWNLOADS = "offline_parallel_downloads_enabled"
    private val opacityElements = io.github.meiyongai.toki.subtitle.model.LayoutElement.entries.filter { it.supportsOpacity }
    private val fadeKeys = opacityElements.map { it.fadeSecondsKey }.toSet()
    private val opacityKeys = (io.github.meiyongai.toki.subtitle.model.LayoutGroup.entries.map { it.opacityKey } +
        opacityElements.map { it.opacityKey }).toSet()
    private val templateOpacity = io.github.meiyongai.toki.subtitle.hook.TemplateAnchorPolicy.controls +
        io.github.meiyongai.toki.subtitle.model.LayoutElement.VIDEO_TEMPLATE
    private val independentOpacity = templateOpacity + setOf(
        io.github.meiyongai.toki.subtitle.model.LayoutElement.DANMAKU_ENTRANCE,
        io.github.meiyongai.toki.subtitle.model.LayoutElement.QUICK_COMMENT)
    val publicMediaDirectories = setOf("DCIM", "Movies", "Pictures", "Music", "Download",
        "Documents", "Alarms", "Audiobooks", "Notifications", "Podcasts", "Ringtones")
    val featureSwitches: Map<String, List<String>> = linkedMapOf(
        "SimHook" to listOf("sim_spoof_enabled"),
        "LocaleHook" to listOf("language_spoof_enabled"),
        "TimeZoneHook" to listOf("timezone_spoof_enabled"),
        "GpsHook" to listOf("gps_spoof_enabled"),
        "PlaybackSpeedHook" to listOf("fixed_speed_enabled"),
        "SpeedOptions" to listOf("speed_expand_enabled"),
        "CommentTranslateHook" to listOf("comment_translate_enabled"),
        "ManualCommentTranslateHook" to listOf("comment_manual_translate_enabled"),
        "OfflineCommentDownloadHook" to listOf("offline_comment_download_cache", "comment_caption_core_v3"),
        "OfflineVideoHook" to listOf("offline_video_controls_enabled", "offline_comment_button_enabled"),
        "CachedCommentTranslateHook" to listOf("cached_comment_online_translate_enabled"),
        "VideoTranslateHook" to listOf("video_translate_enabled", "subtitle_style_enabled"),
        "BackgroundAudioHook" to listOf("background_audio_unlock"),
        "CommentCopyHook" to listOf("copy_comment_text_only"),
        "CommentStickerDownloadHook" to listOf("comment_sticker_download_enabled"),
        "AuthorLocationHook" to listOf("show_author_location"),
        "ProgressBarHook" to listOf("always_show_progress_bar", "clean_mode_show_progress_bar"),
        "AutoCleanModeHook" to listOf("clean_mode_on_play"),
        "SharePanelCleanupHook" to io.github.meiyongai.toki.subtitle.model.SharePanelItem.entries.map { it.key } +
            io.github.meiyongai.toki.subtitle.model.SharePanelPolicy.CUSTOM_ENABLED,
        "DanmakuEntranceHook" to listOf(io.github.meiyongai.toki.subtitle.model.LayoutElement.DANMAKU_ENTRANCE.key,
            io.github.meiyongai.toki.subtitle.model.LayoutElement.DANMAKU_ENTRANCE.opacityEnabledKey),
        "QuickCommentCleanupHook" to listOf(io.github.meiyongai.toki.subtitle.model.LayoutElement.QUICK_COMMENT.key,
            io.github.meiyongai.toki.subtitle.model.LayoutElement.QUICK_COMMENT.opacityEnabledKey),
        "TemplateCleanupHook" to listOf(io.github.meiyongai.toki.subtitle.model.LayoutElement.VIDEO_TEMPLATE.key) +
            io.github.meiyongai.toki.subtitle.hook.TemplateAnchorPolicy.controls.map { it.key } +
            templateOpacity.map { it.opacityEnabledKey },
        "PageCleanupHook" to io.github.meiyongai.toki.subtitle.model.PageCleanupItem.entries.map { it.key },
        "LayoutCleanupHook" to io.github.meiyongai.toki.subtitle.model.LayoutElement.entries
            .filter { it !in setOf(io.github.meiyongai.toki.subtitle.model.LayoutElement.QUICK_COMMENT,
                io.github.meiyongai.toki.subtitle.model.LayoutElement.VIDEO_TEMPLATE,
                io.github.meiyongai.toki.subtitle.model.LayoutElement.DANMAKU_ENTRANCE) &&
                it !in io.github.meiyongai.toki.subtitle.hook.TemplateAnchorPolicy.controls }.map { it.key } +
            io.github.meiyongai.toki.subtitle.model.LayoutGroup.entries.map { it.opacityEnabledKey } +
            opacityElements.filterNot { it in independentOpacity }.map { it.opacityEnabledKey },
        "ImmersiveFullScreenHook" to listOf("immersive_full_screen"),
        "LiveSwipeLockHook" to listOf("live_swipe_lock_enabled"),
        "HdrPlaybackHook" to listOf("hdr_playback_disabled"),
        "VideoLoudnessHook" to listOf("video_loudness_enabled"),
        "HoldSpeedGestureHook" to listOf("hold_speed_down_lock_enabled"),
        "AutoScrollHook" to listOf("auto_scroll_unlock"),
        "DownloadHook" to listOf("download_force_no_watermark", "download_path_enabled", DownloadFileName.ENABLED),
        "MusicUnlockHook" to listOf("music_unlock"),
        "StatusBarHook" to listOf("status_bar_hidden"),
        "ScreenCaptureHook" to listOf("screen_capture_compatibility"),
        "VideoDurationAlertHook" to listOf("video_duration_alert_enabled"),
        "FeedFilterHook" to listOf("feed_remove_ads", "feed_remove_live", "feed_remove_image",
            "feed_filter_views_enabled", "feed_filter_likes_enabled", "feed_filter_duration_enabled",
            "feed_filter_keywords_enabled", "feed_remove_offline", "feed_remove_ai_generated",
            "feed_remove_topic_recommendations", "feed_remove_creator_recommendations")
    )
    val booleanDefaults: Map<String, Boolean> = featureSwitches.values.flatten().associateWith { false } +
        mapOf(PARALLEL_DOWNLOADS to false, "cleanup_discovery_enabled" to false, "offline_comment_backfill_active" to false, "offline_comment_backfill_passive" to false, "sim_country_only_enabled" to false, "subtitle_drag_enabled" to true, "subtitle_lock_x" to false, "subtitle_lock_y" to false,
            "subtitle_debug_overlay_enabled" to false, "subtitle_local_only_enabled" to false, "video_auto_crop_enabled" to true) +
        listOf("language_follow_region", "timezone_follow_region", "gps_follow_region").associateWith { true }
    private val rangePrefixes = listOf("feed_filter_views", "feed_filter_likes", "feed_filter_duration")
    private val stringKeys = setOf("target_region", "sim_operator_code", "sim_operator_name",
        "adaptation_retry_token", "subtitle_cache_clear_revision", "subtitle_render_mode", "custom_language", "custom_timezone", "custom_latitude", "custom_longitude",
        "share_hidden_custom_keys", "cleanup_hidden_entries", "fixed_speed_value", "speed_expand_list", "download_video_path", "download_image_path", DownloadFileName.RULE,
        "video_duration_alert_threshold", "feed_filter_keywords_json", "video_fit_mode", "video_fill_zoom_percent",
        "offline_comment_display_mode", "offline_comment_cache_limit", "offline_comment_reply_limit", "offline_comment_thread_reply_limit") +
        rangePrefixes.flatMap { listOf("${it}_min", "${it}_max") } +
        opacityKeys + fadeKeys
    private val subtitleKeys = setOf("subtitle_size", "subtitle_x", "subtitle_y", "subtitle_font", "subtitle_font_asset", "subtitle_font_asset_name", "subtitle_weight", "subtitle_color", "subtitle_background", "subtitle_background_mode") +
        io.github.meiyongai.toki.subtitle.model.SubtitleAppearance.defaults.keys
    val keys: Set<String> = booleanDefaults.keys + stringKeys + subtitleKeys

    /**
     * 返回唯一的布尔默认值，未知键立即报告以避免拼写错误被解释为关闭。
     * @param key 功能或从属选项键。
     * @return 总开关默认 false，从属地区联动选项默认 true。
     * Callers: ConfigClient.getBoolean、ConfigSchemaTest。
     */
    fun booleanDefault(key: String): Boolean = booleanDefaults.getValue(key)

    /**
     * 严格校验整个功能配置，任何字段错误均拒绝整批数据，不修改输入。
     * @param values 文件解析或配置存储接收的键值集合，可省略未显式设置的项。
     * @return 已校验的独立副本；关键词结构由 ConfigArchive 统一校验。
     * Callers: ConfigArchive.validate、ConfigSchemaTest。
     */
    fun validate(values: Map<String, Any>): Map<String, Any> {
        for ((key, value) in values) {
            require(key in keys) { "不支持的配置项：$key" }
            if (key in booleanDefaults) {
                require(value is Boolean) { "$key 必须为布尔值" }
                continue
            }
            require(value is String) { "$key 必须为字符串" }
            if (key in fadeKeys) require(value.toIntOrNull() in 1..30) { "渐隐时间必须为 1 至 30 秒" }
            if (key in opacityKeys) {
                require(value.toIntOrNull() in 0..100) { "$key 必须为 0 至 100 的整数" }
            }
            val limit = when (key) {
                "feed_filter_keywords_json" -> 131072
                io.github.meiyongai.toki.subtitle.hook.DiscoverySelection.KEY ->
                    io.github.meiyongai.toki.subtitle.hook.DiscoverySelection.MAX_LENGTH
                else -> 4096
            }
            require(value.length <= limit) { "$key 内容过长" }
            io.github.meiyongai.toki.subtitle.model.SubtitleAppearance.ranges[key]?.let { range ->
                number(key, value, range.start, range.endInclusive)
            }
            when (key) {
                "cleanup_hidden_entries" -> io.github.meiyongai.toki.subtitle.hook.DiscoverySelection.parse(value)
                "share_hidden_custom_keys" -> io.github.meiyongai.toki.subtitle.model.SharePanelPolicy.customKeys(value)
                in io.github.meiyongai.toki.subtitle.model.SubtitleAppearance.colorKeys ->
                    require(value.matches(Regex("#[0-9A-Fa-f]{8}")))
                "subtitle_alignment" -> require(value in setOf("start", "center", "end"))
                "subtitle_text_mode" -> require(value in setOf("original", "translated", "bilingual"))
                "offline_comment_display_mode" -> require(value in io.github.meiyongai.toki.subtitle.model.OfflineCommentPreferences.modes)
                "offline_comment_cache_limit" -> require(value.toIntOrNull() in 1..2500)
                "offline_comment_reply_limit", "offline_comment_thread_reply_limit" -> require(value.toIntOrNull() in 0..2500)
                "subtitle_max_lines" -> require(value.toIntOrNull() in 0..12)
                "subtitle_size" -> number(key, value, 6.0, 160.0)
                "subtitle_x", "subtitle_y" -> number(key, value, -1000.0, 1000.0)
                "subtitle_background_mode" -> require(value in setOf("show", "hide"))
                "subtitle_render_mode" -> require(value in setOf("native", "custom"))
                "subtitle_font" -> require(value in io.github.meiyongai.toki.subtitle.model.SubtitleFonts.names)
                "subtitle_font_asset" -> require(value.isEmpty() || SubtitleFontStore.validId(value))
                "subtitle_font_asset_name" -> require(value.length <= 120 && value.none(Char::isISOControl))
                "subtitle_bilingual_order" -> require(value in io.github.meiyongai.toki.subtitle.model.SubtitleCaptionPresentation.orders)
                "subtitle_weight" -> require(value in setOf("normal", "bold", "italic", "bold_italic"))
                "subtitle_color", "subtitle_background" -> require(value.matches(Regex("#[0-9A-Fa-f]{8}")))
                "video_fit_mode" -> require(value in io.github.meiyongai.toki.subtitle.model.VideoFitMode.keys) { "视频显示模式无效" }
                "video_fill_zoom_percent" -> require(value.toIntOrNull() in 100..150) { "填充放大比例必须为 100 至 150 的整数" }
                "target_region" -> require(value.matches(Regex("[A-Za-z]{2}"))) { "国家代码必须为两个英文字母" }
                "sim_operator_code" -> require(value.matches(Regex("[0-9]{5,6}"))) { "运营商代码必须为五至六位数字" }
                "sim_operator_name" -> require(value.isNotBlank()) { "运营商名称不能为空" }
                "custom_language" -> require(value.matches(Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*"))) { "语言代码格式不正确" }
                "custom_timezone" -> require(value in java.util.TimeZone.getAvailableIDs()) { "时区标识不受支持" }
                "custom_latitude" -> number(key, value, -90.0, 90.0)
                "custom_longitude" -> number(key, value, -180.0, 180.0)
                "fixed_speed_value" -> number(key, value, 0.1, 3.0)
                "speed_expand_list" -> {
                    val speeds = value.split(',')
                    require(speeds.size in 1..100) { "倍速列表数量不正确" }
                    speeds.forEach { number(key, it, 0.1, 3.0) }
                }
                "video_duration_alert_threshold" -> {
                    val minutes = number(key, value, 0.0, Double.MAX_VALUE / 60000)
                    require(minutes > 0) { "时长提示阈值必须大于零" }
                }
                DownloadFileName.RULE -> require(DownloadFileName.valid(value))
                "download_video_path", "download_image_path" -> require(
                    DownloadFolder.tree(value) || value.substringBefore('/') in publicMediaDirectories && '/' in value &&
                    !value.startsWith('/') && !value.contains('\\') &&
                        value.split('/').all { it.isNotBlank() && it == it.trim() && it != "." && it != ".." } &&
                        value.none { it.isISOControl() } && ':' !in value
                ) { "下载目录必须为有效的相对路径" }
            }
        }
        for (prefix in rangePrefixes) {
            val min = range(values, "${prefix}_min")
            val max = range(values, "${prefix}_max")
            require(max == 0L || min <= max) { "$prefix 的下限不能大于上限" }
            if (prefix == "feed_filter_duration") {
                require(min <= Long.MAX_VALUE / 1000 && max <= Long.MAX_VALUE / 1000) { "视频时长超出支持范围" }
            }
        }
        return values.toMap()
    }

    /**
     * 校验非负整数范围端点，零表示不限。
     * @param values 完整配置。
     * @param key 端点名称。
     * @return 有效端点值。
     * Callers: validate。
     */
    private fun range(values: Map<String, Any>, key: String): Long {
        val text = values[key] as String? ?: return 0
        val value = text.toLongOrNull()
        require(value != null && value >= 0) { "$key 必须为非负整数" }
        return value
    }

    /**
     * 校验有限数值与闭区间。
     * @param key 配置名称。
     * @param text 待解析的数值。
     * @param min 最小值。
     * @param max 最大值。
     * @return 有限且合法的数值。
     * Callers: validate。
     */
    private fun number(key: String, text: String, min: Double, max: Double): Double {
        val value = text.toDoubleOrNull()
        require(value != null && value.isFinite() && value in min..max) { "$key 数值不合法" }
        return value
    }
}
