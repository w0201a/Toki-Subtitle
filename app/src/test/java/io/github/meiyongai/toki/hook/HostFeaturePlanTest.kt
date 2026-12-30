package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import java.util.Properties
import org.junit.Assert.*
import org.junit.Test

class HostFeaturePlanTest {
    @Test fun stickerDownloadIsIndependentOfCommentCopyAndNeedsTheVerifiedMenuContract() {
        val plan = HostFeaturePlan(config("comment_sticker_download_enabled" to true))
        assertEquals(setOf("CommentStickerDownloadHook"), plan.features)
        assertEquals(setOf(HostSymbol.COMMENT_COPY), plan.symbols)
        assertFalse(plan.apply(config("comment_sticker_download_enabled" to true)).boolean("copy_comment_text_only"))
        plan.reject("CommentStickerDownloadHook")
        assertFalse(plan.apply(config("comment_sticker_download_enabled" to true)).boolean("comment_sticker_download_enabled"))
    }
    @Test fun fillZoomIsValidatedAndCanChangeInAnInstalledSession() {
        assertTrue(ConfigSchema.booleanDefault("video_auto_crop_enabled"))
        assertTrue(HostFeaturePlan(config("video_auto_crop_enabled" to true)).features.isEmpty())
        val startup = config("immersive_full_screen" to true, "video_fit_mode" to "fill")
        val changed = config("immersive_full_screen" to true, "video_fit_mode" to "fill", "video_fill_zoom_percent" to "120")
        ConfigSchema.validate(changed.configuration())
        val plan = HostFeaturePlan(startup)
        assertFalse(plan.requiresRestart("ImmersiveFullScreenHook", changed))
        assertEquals("120", plan.apply(changed).string("video_fill_zoom_percent"))
        for (value in listOf("99", "151", "NaN", "101.5")) {
            assertThrows(IllegalArgumentException::class.java) {
                ConfigSchema.validate(mapOf("video_fill_zoom_percent" to value))
            }
        }
    }
    /** 模式可以热变更；沉浸窗口总开关仍保留启动契约。 */
    @Test fun videoFitModeCanChangeInAnInstalledSessionButDoesNotEnableLayoutAlone() {
        val plan = HostFeaturePlan(config("immersive_full_screen" to true))
        val smart = config("immersive_full_screen" to true, "video_fit_mode" to "smart")
        assertFalse(plan.requiresRestart("ImmersiveFullScreenHook", smart))
        assertEquals("smart", plan.apply(smart).string("video_fit_mode", "center"))
        assertTrue(HostFeaturePlan(config("video_fit_mode" to "smart")).features.isEmpty())
        assertEquals("smart", HostFeaturePlan(smart).apply(smart).string("video_fit_mode"))
        val fill = config("immersive_full_screen" to true, "video_fit_mode" to "fill")
        assertEquals("fill", HostFeaturePlan(fill).apply(fill).string("video_fit_mode"))
        assertEquals("fill", ConfigSchema.validate(mapOf("video_fit_mode" to "fill")).getValue("video_fit_mode"))
        assertThrows(IllegalArgumentException::class.java) { ConfigSchema.validate(mapOf("video_fit_mode" to "stretch")) }
    }
    /** 后续实验读取可热切换；宿主已经缓存的值不在此测试范围。 */
    @Test fun backgroundAudioUsesCurrentEffectiveConfigAndLateSymbolAdmission() {
        val plan = HostFeaturePlan(config("background_audio_unlock" to true))
        assertEquals(setOf(HostSymbol.BACKGROUND_AUDIO), plan.symbols)
        val disabled = config("background_audio_unlock" to false)
        assertFalse(plan.requiresRestart("BackgroundAudioHook", disabled))
        assertFalse(plan.apply(disabled).boolean("background_audio_unlock"))
        val late = HostFeaturePlan(config())
        val enabled = config("background_audio_unlock" to true)
        assertEquals(listOf("BackgroundAudioHook"), late.liveCandidates(enabled))
        assertEquals(setOf(HostSymbol.BACKGROUND_AUDIO), HostFeaturePlan.liveSymbols(listOf("BackgroundAudioHook")))
        assertFalse(late.apply(enabled).boolean("background_audio_unlock"))
        assertTrue(late.admitLive("BackgroundAudioHook"))
        assertTrue(late.apply(enabled).boolean("background_audio_unlock"))
    }
    /** 翻译入口和播放器消费门控必须一起安装；失败时明确停用。 */
    @Test fun captionMenuRequiresAclAndEnableGate() {
        val requested = config("video_translate_enabled" to true)
        val plan = HostFeaturePlan(requested)
        assertEquals(setOf(HostSymbol.MENU_CAPTION_ACL, HostSymbol.CAPTION_CONSUMER, HostSymbol.TRANSLATION_REVERSE, HostSymbol.RECOMMEND_MODEL), plan.symbols)
        plan.reject("VideoTranslateHook")
        assertFalse(plan.apply(requested).boolean("video_translate_enabled"))
        assertTrue(HostFeaturePlan(config("video_translate_enabled" to false)).symbols.isEmpty())
    }
    @Test fun downloadRepairRequiresVerifiedSymbolsButPathOnlyDoesNot() {
        val repair = HostFeaturePlan(config("download_force_no_watermark" to true))
        assertTrue(repair.requiresScan)
        assertEquals(setOf(HostSymbol.DOWNLOAD_SOURCE), repair.symbols)
        val pathOnly = HostFeaturePlan(config("download_path_enabled" to true))
        assertFalse(pathOnly.requiresScan)
        assertEquals(setOf("DownloadHook"), pathOnly.directHostFeatures)
        val requested = config("download_path_enabled" to true, "download_force_no_watermark" to true)
        assertTrue(pathOnly.requiresRestart("DownloadHook", requested))
        assertFalse(pathOnly.apply(requested).boolean("download_force_no_watermark"))
    }

    @Test fun immersiveLivePromotionRequiresVerifiedCapabilityAndSuccessfulAdmission() {
        val original = config("immersive_full_screen" to true, revision = 1)
        val off = config("immersive_full_screen" to false, revision = 2)
        val plan = HostFeaturePlan(original)
        assertTrue(plan.requiresRestart("ImmersiveFullScreenHook", off))
        assertTrue(plan.apply(off).boolean("immersive_full_screen"))
        assertFalse(plan.admitLive("ImmersiveFullScreenHook"))
        plan.permitImmersiveLive()
        assertTrue(plan.admitLive("ImmersiveFullScreenHook"))
        assertFalse(plan.requiresRestart("ImmersiveFullScreenHook", off))
        assertFalse(plan.apply(off).boolean("immersive_full_screen"))
        assertEquals(2L, plan.appliedRevision("ImmersiveFullScreenHook", off))
    }
    @Test fun immersiveCanStartLateOnlyAfterCodeVerificationAndKeepsOtherSettingsUnchanged() {
        val plan = HostFeaturePlan(config())
        val on = config("immersive_full_screen" to true, "video_fit_mode" to "fill", revision = 7)
        assertFalse(plan.liveCandidates(on).contains("ImmersiveFullScreenHook"))
        assertTrue(plan.requiresRestart("ImmersiveFullScreenHook", on))
        plan.permitImmersiveLive()
        assertTrue(plan.liveCandidates(on).contains("ImmersiveFullScreenHook"))
        assertFalse(plan.apply(on).boolean("immersive_full_screen"))
        assertTrue(plan.admitLive("ImmersiveFullScreenHook"))
        assertTrue(plan.apply(on).boolean("immersive_full_screen"))
        assertEquals("fill", plan.apply(on).string("video_fit_mode"))
        plan.reject("ImmersiveFullScreenHook")
        assertFalse(plan.apply(on).boolean("immersive_full_screen"))
        assertTrue(plan.requiresRestart("ImmersiveFullScreenHook", on))
    }

    private fun config(vararg values: Pair<String, Any>, revision: Long = 1) = ConfigSnapshot(mapOf(*values), revision)

    @Test fun platformAndDirectFeaturesNeverRequireDexAdaptation() {
        for (feature in HostFeaturePlan.platform + HostFeaturePlan.directHost) {
            // The comment entry exercises standalone offline controls. Full offline
            // playback additionally prepares adapted captions, checked separately below.
            val key = if (feature == "OfflineVideoHook") OfflineVideoHook.KEY_ENTRY
                else ConfigSchema.featureSwitches.getValue(feature).first()
            val plan = HostFeaturePlan(config(key to true))
            assertEquals(feature, setOf(feature), plan.features)
            assertFalse(feature, plan.requiresScan)
        }
    }

    @Test fun cleanOwnsProgressEvenWhenProgressPreservationIsOff() {
        val plan = HostFeaturePlan(config("clean_mode_on_play" to true))
        assertEquals(setOf("ProgressBarHook", "AutoCleanModeHook"), plan.features)
        assertTrue(plan.symbols.containsAll(setOf(HostSymbol.SEEK_BAR, HostSymbol.SEEK_CONTROLLER, HostSymbol.VIDEO_CELL, HostSymbol.PLAY_BUTTON)))
        assertFalse(plan.symbols.contains(HostSymbol.PLAYER_CONTROLLER))
        assertFalse(plan.symbols.contains(HostSymbol.SPEED_OPTIONS))
        assertTrue(HostFeaturePlan(config("clean_mode_show_progress_bar" to true)).features.isEmpty())
    }

    @Test fun lateCleanAndImmersiveRequestsCannotPartiallyActivateExistingHooks() {
        val progress = HostFeaturePlan(config("always_show_progress_bar" to true))
        val requested = config("always_show_progress_bar" to true, "clean_mode_on_play" to true,
            "clean_mode_show_progress_bar" to true, revision = 2)
        assertFalse(progress.apply(requested).boolean("clean_mode_on_play"))
        assertFalse(progress.apply(requested).boolean("clean_mode_show_progress_bar"))
        assertFalse(progress.requiresRestart("AutoCleanModeHook", requested))
        val clean = HostFeaturePlan(config("clean_mode_on_play" to true))
        val immersive = config("clean_mode_on_play" to true, "immersive_full_screen" to true)
        assertFalse(clean.apply(immersive).boolean("immersive_full_screen"))
        assertTrue(clean.requiresRestart("ImmersiveFullScreenHook", immersive))
    }

    @Test fun installedLanguageSettingsApplyCurrentRevisionAndDisableWithoutStartupFreezing() {
        val plan = HostFeaturePlan(config("language_spoof_enabled" to true, "custom_language" to "ja", revision = 3))
        val disabled = config("language_spoof_enabled" to false, "custom_language" to "en", revision = 4)
        assertFalse(plan.apply(disabled).boolean("language_spoof_enabled"))
        assertEquals("en", plan.apply(disabled).string("custom_language"))
        assertFalse(plan.requiresRestart("LocaleHook", disabled))
        assertEquals(4L, plan.appliedRevision("LocaleHook", disabled))
        val changed = config("language_spoof_enabled" to true, "custom_language" to "fr", revision = 5)
        assertEquals("fr", plan.apply(changed).string("custom_language"))
    }

    @Test fun installedLiveFeaturesCanDisableAndReenableWithinTheirSession() {
        val plan = HostFeaturePlan(config("feed_remove_ads" to true, "clean_mode_on_play" to true))
        val disabled = config("feed_remove_ads" to false, "clean_mode_on_play" to false)
        assertFalse(plan.apply(disabled).boolean("feed_remove_ads"))
        assertFalse(plan.apply(disabled).boolean("clean_mode_on_play"))
        assertFalse(plan.requiresRestart("FeedFilterHook", disabled))
        assertTrue(plan.apply(config("feed_remove_live" to true)).boolean("feed_remove_live"))
    }

    @Test fun fixedSpeedAndMenuHaveSeparateSymbolContracts() {
        val fixed = HostFeaturePlan(config("fixed_speed_enabled" to true))
        assertEquals(setOf(HostSymbol.PLAYER_CONTROLLER, HostSymbol.PLAYER_MANAGER, HostSymbol.SPEED_MANAGER), fixed.symbols)
        assertFalse(fixed.apply(config("fixed_speed_enabled" to true, "speed_expand_enabled" to true)).boolean("speed_expand_enabled"))
        val menu = HostFeaturePlan(config("speed_expand_enabled" to true))
        assertFalse(menu.symbols.contains(HostSymbol.PLAYER_CONTROLLER))
        assertEquals(setOf(HostSymbol.SPEED_OPTIONS), menu.symbols)
    }

    @Test fun speedMemoryReceivesLatestImportRevisionWithoutRestart() {
        val original = ConfigSnapshot(mapOf("fixed_speed_enabled" to true), revision = 3L, importRevision = 2L)
        val imported = ConfigSnapshot(mapOf("fixed_speed_enabled" to true), revision = 4L, importRevision = 4L)
        val plan = HostFeaturePlan(original)
        assertEquals(4L, plan.apply(imported).importRevision)
        assertFalse(plan.requiresRestart("PlaybackSpeedHook", imported))
        assertFalse(plan.requiresRestart("SpeedOptions", imported))
        assertEquals(4L, plan.appliedRevision("PlaybackSpeedHook", imported))
    }

    @Test fun fixedAndMenuLateAdmissionAndRejectionAreIndependent() {
        val requested = config("fixed_speed_enabled" to true, "speed_expand_enabled" to true,
            "fixed_speed_value" to "1.75", "speed_expand_list" to "0.75,1,2.5", revision = 8)
        val plan = HostFeaturePlan(config())
        assertEquals(setOf("PlaybackSpeedHook", "SpeedOptions"), plan.liveCandidates(requested).toSet())
        assertEquals(setOf(HostSymbol.PLAYER_CONTROLLER, HostSymbol.PLAYER_MANAGER, HostSymbol.SPEED_MANAGER),
            HostFeaturePlan.liveSymbols(listOf("PlaybackSpeedHook")))
        assertEquals(setOf(HostSymbol.SPEED_OPTIONS), HostFeaturePlan.liveSymbols(listOf("SpeedOptions")))
        assertFalse(plan.apply(requested).boolean("fixed_speed_enabled"))
        assertFalse(plan.apply(requested).boolean("speed_expand_enabled"))
        assertTrue(plan.admitLive("SpeedOptions"))
        assertTrue(plan.apply(requested).boolean("speed_expand_enabled"))
        assertFalse(plan.apply(requested).boolean("fixed_speed_enabled"))
        assertTrue(plan.admitLive("PlaybackSpeedHook"))
        assertEquals("1.75", plan.apply(requested).string("fixed_speed_value"))
        plan.reject("SpeedOptions")
        assertFalse(plan.apply(requested).boolean("speed_expand_enabled"))
        assertTrue(plan.apply(requested).boolean("fixed_speed_enabled"))
        assertTrue(plan.requiresRestart("SpeedOptions", requested))
        assertFalse(plan.requiresRestart("PlaybackSpeedHook", requested))
    }

    @Test fun unavailableStartupStaysMaskedUntilLatePlatformAdmission() {
        val plan = HostFeaturePlan(null)
        assertTrue(plan.features.isEmpty())
        val later = config("sim_spoof_enabled" to true)
        assertFalse(plan.apply(later).boolean("sim_spoof_enabled"))
        assertFalse(plan.requiresRestart("SimHook", later))
        assertEquals(listOf("SimHook"), plan.liveCandidates(later))
        assertTrue(plan.admitLive("SimHook"))
        assertTrue(plan.apply(later).boolean("sim_spoof_enabled"))
    }

    @Test fun failedInstallationRemovesItsEffectiveScopeAndDependentCleanState() {
        val requested = config("clean_mode_on_play" to true, "always_show_progress_bar" to true)
        val cleanFailed = HostFeaturePlan(requested)
        cleanFailed.reject("AutoCleanModeHook")
        assertFalse(cleanFailed.apply(requested).boolean("clean_mode_on_play"))
        assertTrue(cleanFailed.apply(requested).boolean("always_show_progress_bar"))
        val progressFailed = HostFeaturePlan(requested)
        progressFailed.reject("ProgressBarHook")
        assertFalse(progressFailed.apply(requested).boolean("clean_mode_on_play"))
        assertFalse(progressFailed.apply(requested).boolean("always_show_progress_bar"))
    }

    @Test fun selectedRulesExcludeUnrelatedSymbolsAndCoverageIsExplicit() {
        val rules = javaClass.getResourceAsStream("/toki-host-rules.tsv")!!.bufferedReader().use { it.readText() }
        val targets = setOf(HostSymbol.COMMENT_TRANSLATION, HostSymbol.MENU_CAPTION_ACL)
        val selected = HostSymbols.selectRules(rules, targets)
        assertEquals(targets.map { it.name }.toSet(), selected.lineSequence().filter { it.isNotBlank() }.map { it.substringBefore('\t') }.toSet())
        assertThrows(IllegalStateException::class.java) { HostSymbols.selectRules(selected, setOf(HostSymbol.VIDEO_CELL)) }
        assertThrows(IllegalStateException::class.java) { HostSymbols.coverage(Properties()) }
        assertEquals(targets, HostSymbols.coverage(Properties().apply {
            setProperty("cache.symbols", targets.joinToString(",") { it.name })
        }))
    }

    @Test fun completedFailureIsCachedButMissingResultsRequireScanning() {
        val stored = Properties().apply {
            setProperty("cache.symbols", HostSymbol.COMMENT_TRANSLATION.name)
            setProperty("error.${HostSymbol.COMMENT_TRANSLATION.name}", "候选数量=0")
        }
        val coverage = HostSymbols.coverage(stored)
        assertTrue(HostSymbols.cacheComplete(stored, coverage, setOf(HostSymbol.COMMENT_TRANSLATION)))
        stored.remove("error.${HostSymbol.COMMENT_TRANSLATION.name}")
        assertFalse(HostSymbols.cacheComplete(stored, coverage, setOf(HostSymbol.COMMENT_TRANSLATION)))
        stored.setProperty(HostSymbol.COMMENT_TRANSLATION.name, "com.example.Resolved")
        assertTrue(HostSymbols.cacheComplete(stored, coverage, setOf(HostSymbol.COMMENT_TRANSLATION)))
        assertFalse(HostSymbols.cacheComplete(stored, coverage, setOf(HostSymbol.VIDEO_CELL)))
        stored.setProperty("error.${HostSymbol.COMMENT_TRANSLATION.name}", "候选数量=0")
        assertFalse(HostSymbols.cacheComplete(stored, coverage, setOf(HostSymbol.COMMENT_TRANSLATION)))
    }

    @Test fun packagedRulesHaveFiveColumnsUniqueContractsAndEveryLogicalSymbol() {
        val rows = javaClass.getResourceAsStream("/toki-host-rules.tsv")!!.bufferedReader().use { reader ->
            reader.readLines().filter { it.isNotBlank() && !it.startsWith('#') }.map { it.split('\t') }
        }
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.all { it.size == 5 && it.none(String::isEmpty) })
        assertEquals(rows.size, rows.distinct().size)
        assertEquals(HostSymbol.entries.map { it.name }.toSet(), rows.map { it[0] }.toSet())
        val digest = Regex("[0-9a-f]{64}")
        assertTrue(rows.all { row ->
            if (row[1] == "method-v1") {
                HostMethodRule.parse(row.toTypedArray())
                true
            } else if (row[1] == "speed-v1") {
                row[0] in setOf("PLAYER_CONTROLLER", "PLAYER_MANAGER", "SPEED_MANAGER", "SPEED_OPTIONS") &&
                    row.drop(2) == listOf("relations", "-", "-")
            } else if (row[1] == "comment-v1") {
                row[0] == "COMMENT_COPY" && row.drop(2) == listOf("relations", "-", "-")
            } else digest.matches(row[1]) && digest.matches(row[3]) &&
                (digest.matches(row[2]) || (row[2].startsWith("semantic-v1:") && digest.matches(row[2].removePrefix("semantic-v1:"))))
        })
    }
    @Test fun lateCleanupStaysMaskedUntilVerifiedInstallationIsAdmitted() {
        val plan = HostFeaturePlan(config())
        val requested = config("layout_hide_bottom_search_recommendations" to true, revision = 2)
        assertEquals(listOf("LayoutCleanupHook"), plan.liveCandidates(requested))
        assertFalse(plan.apply(requested).boolean("layout_hide_bottom_search_recommendations"))
        assertFalse(plan.requiresRestart("LayoutCleanupHook", requested))
        assertTrue(plan.admitLive("LayoutCleanupHook"))
        assertTrue(plan.apply(requested).boolean("layout_hide_bottom_search_recommendations"))
        assertTrue(plan.liveCandidates(requested).isEmpty())
        val disabled = config("layout_hide_bottom_search_recommendations" to false, revision = 3)
        assertFalse(plan.apply(disabled).boolean("layout_hide_bottom_search_recommendations"))
        assertTrue(plan.apply(requested).boolean("layout_hide_bottom_search_recommendations"))
    }

    @Test fun liveCleanRequiresProgressAdmissionAndFailedPreparationDoesNotLoop() {
        val plan = HostFeaturePlan(config())
        val request = config("clean_mode_on_play" to true)
        assertEquals(listOf("ProgressBarHook", "AutoCleanModeHook"), plan.liveCandidates(request))
        assertFalse(plan.admitLive("AutoCleanModeHook"))
        assertTrue(plan.admitLive("ProgressBarHook"))
        assertTrue(plan.admitLive("AutoCleanModeHook"))
        assertTrue(plan.apply(request).boolean("clean_mode_on_play"))
        val failure = HostFeaturePlan(config())
        failure.reject("ProgressBarHook")
        assertTrue(failure.liveCandidates(request).isEmpty())
        assertFalse(failure.apply(request).boolean("clean_mode_on_play"))
    }

    @Test fun immersiveAdmissionRequiresEvidenceWhileOtherLiveFeaturesStayIndependent() {
        val plan = HostFeaturePlan(config())
        assertFalse(plan.admitLive("ImmersiveFullScreenHook"))
        assertFalse(plan.apply(config("immersive_full_screen" to true)).boolean("immersive_full_screen"))
        for (feature in listOf("BackgroundAudioHook", "PlaybackSpeedHook", "SpeedOptions")) {
            assertTrue(plan.admitLive(feature))
        }
        assertTrue(HostFeaturePlan.liveSymbols(listOf("StatusBarHook", "ScreenCaptureHook")).isEmpty())
        val download = config("download_path_enabled" to true)
        assertTrue(plan.admitLive("DownloadHook"))
        assertFalse(plan.requiresRestart("DownloadHook", download))
        assertTrue(HostFeaturePlan.liveSymbols(listOf("DownloadHook")).isEmpty())
        val pathLate = HostFeaturePlan(config())
        assertEquals(listOf("DownloadHook"), pathLate.liveCandidates(download))
        assertTrue(pathLate.liveCandidates(config("download_force_no_watermark" to true)).isEmpty())
        assertTrue(plan.requiresRestart("DownloadHook", config("download_force_no_watermark" to true)))

        assertEquals(setOf(HostSymbol.LAYOUT_TOP_TABS, HostSymbol.LAYOUT_TOOLBAR, HostSymbol.LAYOUT_BOTTOM_ITEM),
            HostFeaturePlan.liveSymbols(listOf("LayoutCleanupHook")))
    }

    @Test fun shareCleanupIsIndependentAndCanBeAdmittedWithoutLayoutOrCaptionScans() {
        val key = io.github.meiyongai.toki.subtitle.model.SharePanelItem.COPY_LINK.key
        val request = config(key to true)
        val started = HostFeaturePlan(request)
        assertEquals(setOf("SharePanelCleanupHook"), started.features)
        assertEquals(setOf("SharePanelCleanupHook"), started.directHostFeatures)
        assertTrue(started.symbols.isEmpty())
        val late = HostFeaturePlan(config())
        assertEquals(listOf("SharePanelCleanupHook"), late.liveCandidates(request))
        assertFalse(late.apply(request).boolean(key))
        assertTrue(late.admitLive("SharePanelCleanupHook"))
        assertTrue(late.apply(request).boolean(key))
        assertFalse(late.apply(request).boolean("video_translate_enabled"))
        assertFalse(late.apply(request).boolean("layout_hide_share_panel"))
        late.reject("SharePanelCleanupHook")
        assertFalse(late.apply(request).boolean(key))
    }

    @Test fun rejectedStartupFeaturesDisappearFromEverySubsequentInstallationPass() {
        val request = config("comment_sticker_download_enabled" to true)
        val plan = HostFeaturePlan(request)
        assertTrue("CommentStickerDownloadHook" in plan.features)
        plan.reject("CommentStickerDownloadHook")
        repeat(3) {
            assertFalse("CommentStickerDownloadHook" in plan.features)
            assertFalse("CommentStickerDownloadHook" in plan.adaptedFeatures)
            assertFalse("CommentStickerDownloadHook" in plan.directHostFeatures)
            assertTrue(plan.symbols.isEmpty())
            assertTrue(plan.liveCandidates(request).isEmpty())
            assertFalse(plan.apply(request).boolean("comment_sticker_download_enabled"))
            assertTrue(plan.requiresRestart("CommentStickerDownloadHook", request))
        }
    }


    @Test fun offlineOriginalsInstallWithoutTurningOnTranslationOrStyle() {
        val offline = ConfigSnapshot(mapOf(OfflineVideoHook.KEY to true))
        val cold = HostFeaturePlan(offline)
        val live = HostFeaturePlan(ConfigSnapshot(emptyMap()))
        val hooks = setOf("OfflineVideoHook", "VideoTranslateHook")
        assertTrue(cold.features.containsAll(hooks))
        assertTrue(live.liveCandidates(offline).containsAll(hooks))
        assertEquals(setOf("OfflineVideoHook"), cold.directHostFeatures)
        assertEquals(setOf("VideoTranslateHook"), cold.adaptedFeatures)
        assertTrue(HostFeaturePlan.liveSymbols(listOf("OfflineVideoHook")).isEmpty())
        assertEquals(HostFeaturePlan.liveSymbols(listOf("VideoTranslateHook")), cold.symbols)
        assertTrue(cold.requiresScan)
        for (feature in hooks) assertTrue(live.admitLive(feature))
        for (plan in listOf(cold, live)) {
            val active = plan.apply(offline)
            assertTrue(active.boolean(OfflineVideoHook.KEY))
            assertFalse(active.boolean("subtitle_style_enabled"))
            assertFalse(active.boolean("video_translate_enabled"))
            plan.reject("VideoTranslateHook")
            assertTrue(plan.apply(offline).boolean(OfflineVideoHook.KEY))
        }
        assertFalse("VideoTranslateHook" in HostFeaturePlan(ConfigSnapshot(
            mapOf("offline_comment_button_enabled" to true))).features)
    }
}
