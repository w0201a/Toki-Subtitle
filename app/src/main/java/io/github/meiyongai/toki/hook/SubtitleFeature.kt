package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.model.SubtitleRenderPolicy
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.util.WeakHashMap

/** 使用宿主字幕状态与内容；自定义显示层不再受原字幕容器约束。 */
internal object SubtitleFeature {
    private fun translating() = ConfigClient.getBoolean("video_translate_enabled")

    fun install(module: XposedModule, loader: ClassLoader, owner: String) {
        HookRuntime.install("SubtitleLanguage") { installLanguage(module, loader, "SubtitleLanguage") }
        HookRuntime.install("SubtitleExcludedLanguages") { installExcludedLanguages(module, loader, "SubtitleExcludedLanguages") }
        HookRuntime.install("SubtitleMenu") { SubtitleMenu.install(module, loader, "SubtitleMenu") }
        installDisplay(module, loader, owner)
    }

    private fun installLanguage(module: XposedModule, loader: ClassLoader, owner: String) {
        val target = ExtensionSymbols.captionLanguage(loader, true)
            ?: loader.adaptiveClass("X.08ZO").adaptiveDeclaredMethod("LIZLLL")
        check(target.returnType == String::class.java)
        module.trackHook(owner, target).intercept { chain ->
            val original = chain.proceed()
            if (translating()) "zh-Hans" else original
        }
    }

    private fun installExcludedLanguages(module: XposedModule, loader: ClassLoader, owner: String) {
        val excluded = ExtensionSymbols.captionLanguage(loader, false)
            ?: loader.adaptiveClass("X.08ZO").adaptiveDeclaredMethod("LIZJ")
        check(excluded.returnType == Array<String>::class.java)
        module.trackHook(owner, excluded).intercept { chain ->
            val original = chain.proceed() as? Array<*>
            if (translating()) original?.filterIsInstance<String>()?.let(SubtitlePolicy::includeEnglish) else original
        }
    }

    private fun installDisplay(module: XposedModule, loader: ClassLoader, owner: String) {
        val translator = try {
            val serviceTarget = loader.adaptiveClass("X.03hV").adaptiveDeclaredMethod("LLILLIZIL")
            check(serviceTarget.returnType == String::class.java)
            val connected = NativeSubtitleTranslator.connect(loader)
            HookRuntime.onDispose(owner) { connected.close() }
            module.trackHook(owner, serviceTarget).intercept { chain ->
                val original = chain.proceed()
                if (translating()) "zh-Hans" else original
            }
            HookRuntime.event("NativeSubtitleTranslation", "native text service ready; target=zh-Hans")
            connected
        } catch (error: Exception) {
            HookRuntime.event("NativeSubtitleTranslation", "unavailable contract=${error.javaClass.simpleName}; original retained")
            null
        } catch (error: LinkageError) {
            HookRuntime.event("NativeSubtitleTranslation", "unavailable contract=${error.javaClass.simpleName}; original retained")
            null
        }
        val presenter = SubtitleSessionPresenter(translator)
        translator?.timelineUpdated = presenter::timelineUpdated
        HookRuntime.onDispose(owner) { translator?.timelineUpdated = null; presenter.close() }
        val renderer = loader.adaptiveClass("X.0B1g")
        // Playback ownership must survive a missing translation service or a changed feed model.
        val prefetchOwner = "SubtitleFeedPrefetch"
        HookRuntime.dependent(owner, prefetchOwner)
        HookRuntime.install(prefetchOwner) {
            val holder = loader.loadClass("com.ss.android.ugc.aweme.feed.adapter.VideoViewCell")
            val getAweme = holder.getMethod("getAweme")
            val getVideoView = holder.getMethod("getVideoView")
            val cellRoot = runCatching { holder.getMethod("getRootView") }.getOrNull()
            fun pageAnchor(instance: Any?, player: View?): View? {
                // The card owns the session. The media view only supplies the drawing bounds.
                val cell = runCatching { cellRoot?.invoke(instance) as? View }.getOrNull()
                return if (SubtitleVideoPage.isCell(cell)) cell else player
            }
            fun playerView(instance: Any?): View? = runCatching { getVideoView.invoke(instance) as? View }.getOrNull()
            val selection = CaptionPlaybackSelection()
            val captionsAllowed = runCatching {
                loader.adaptiveClass("X.08ZA").adaptiveDeclaredMethod("LJJ",
                    loader.adaptiveClass("com.ss.android.ugc.aweme.feed.model.Aweme"))
            }.getOrNull()
            var nextTimelineRefresh = 0L
            val trackReader = runCatching { CaptionTrackReader(loader) }.getOrNull()
            if (translator != null && trackReader != null && captionsAllowed != null) {
                HookRuntime.dependent(prefetchOwner, OfflineCaptionDownloads.FEATURE)
                HookRuntime.install(OfflineCaptionDownloads.FEATURE) {
                    OfflineCaptionDownloads.install(module, loader, trackReader, captionsAllowed)
                }
            }
            if (translator != null && trackReader != null) runCatching {
                FeedCaptionLookAhead(loader, trackReader).also { feed ->
                    feed.install(module, prefetchOwner)
                    translator.upcomingTracks = feed::next
                }
            }.getOrElse {
                HookRuntime.event(prefetchOwner, "feed unavailable; playback selection retained")
                null
            }
            HookRuntime.onDispose(prefetchOwner) {
                translator?.upcomingTracks = { _, _ -> emptyList() }
                selection.clear()
                presenter.close()
            }
            module.trackHook(prefetchOwner, android.app.Activity::class.java.getDeclaredMethod("onPause")).intercept { chain ->
                selection.clear()
                translator?.cancel()
                presenter.close()
                chain.proceed()
            }
            for (name in listOf("unBind", "onDestroyView")) {
                val release = holder.declaredMethods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: continue
                module.trackHook(prefetchOwner, release).intercept { chain ->
                    if (selection.owns(chain.thisObject, selection.video)) {
                        selection.clear()
                        presenter.close()
                    }
                    chain.proceed()
                }
            }
            val progress = holder.getMethod("onPlayProgressChange", String::class.java,
                Long::class.javaPrimitiveType, Long::class.javaPrimitiveType)
            module.trackHook(prefetchOwner, progress).intercept { chain ->
                val id = chain.args[0] as? String
                if (!id.isNullOrBlank() && selection.owns(chain.thisObject, id) &&
                    translator?.playbackProgress(id, chain.args[1] as Long) == true) nextTimelineRefresh = 0L
                val result = chain.proceed()
                if (!id.isNullOrBlank() && selection.owns(chain.thisObject, id)) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now >= nextTimelineRefresh) {
                        nextTimelineRefresh = now + 1000
                        translator?.readAhead(id, "") { selection.current(id) }
                    }
                    val player = playerView(chain.thisObject)
                    val view = pageAnchor(chain.thisObject, player)
                    val position = chain.args[1] as Long
                    if (CaptionDebugOverlay.enabled && translator != null) {
                        val cue = if (translator.canPrefetch(id)) translator.cueAt(id, position) else null
                        CaptionDebugOverlay.update(view, id, "timeline",
                            if (cue == null) "HIDDEN" else "EXPANDED", cue?.length ?: 0, translator)
                    }
                    presenter.progress(view, id, position, player)
                }
                result
            }
            fun selectedPlayback(instance: Any) {
                val model = getAweme.invoke(instance) ?: return
                val id = runCatching { trackReader?.selected(model) }.getOrNull()?.takeIf(String::isNotBlank)
                    ?: runCatching { model.javaClass.getMethod("getAid").invoke(model) as? String }
                        .getOrNull()?.takeIf(String::isNotBlank) ?: return
                if (id != selection.video) {
                    nextTimelineRefresh = 0L
                    CaptionDebugOverlay.clear()
                }
                runCatching { captionsAllowed?.invoke(null, model) as? Boolean }.getOrNull()?.let {
                    NativeSubtitleTranslator.noteCaptionsEnabled(id, it)
                }
                translator?.selectVideo(id, instance)
                selection.select(instance, id)
                val player = playerView(instance)
                presenter.select(pageAnchor(instance, player), id, player)
                translator?.readAhead(id, "") { selection.current(id) }
            }
            for (method in listOf(holder.getMethod("onPageSelected", Int::class.javaPrimitiveType),
                holder.getMethod("onResumePlay", String::class.java))) {
                module.trackHook(prefetchOwner, method).intercept { chain ->
                    val instance = checkNotNull(chain.thisObject)
                    selectedPlayback(instance)
                    val result = chain.proceed()
                    selectedPlayback(instance)
                    result
                }
            }
        }
        val rootField = renderer.adaptiveDeclaredField("LIZJ").apply { isAccessible = true }
        val videoField = runCatching { renderer.adaptiveDeclaredField("LJI").apply {
            check(type == String::class.java); isAccessible = true
        } }.getOrNull()
        val display = try {
            ExtensionSymbols.methodByRole(renderer, "LJIIIZ").also {
                check(it.returnType == Void.TYPE && it.parameterTypes.size >= 3 &&
                    it.parameterTypes[0] == String::class.java && it.parameterTypes[2] == String::class.java &&
                    !it.parameterTypes[1].isPrimitive) { "Caption display contract changed" }
            }
        } catch (error: ReflectiveOperationException) {
            HookRuntime.event(owner, "renderer method unavailable; independently verified frame path required")
            null
        } catch (error: IllegalStateException) {
            HookRuntime.event(owner, "renderer method unresolved; independently verified frame path required")
            null
        } catch (error: NoSuchElementException) {
            HookRuntime.event(owner, "renderer method not found; independently verified frame path required")
            null
        }
        val verifiedRenderers = WeakHashMap<Any, Boolean>()
        val frameVideos = WeakHashMap<Any, String>()
        HookRuntime.onDispose(owner) {
            verifiedRenderers.clear()
            frameVideos.clear()
        }
        HookRuntime.dependent(owner, "SubtitleRendererBinding")
        HookRuntime.dependent(owner, "SubtitleCleanFrames")
        var unknownRootReported = false
        // 原生清屏期间 bs 会因 onBlockUIUpdate 提前返回，渲染器收不到新帧。
        // 直接旁听 VM 已送达的字幕帧，不解除宿主的全局阻塞或改写播放器生命周期。
        val captionAssem = loader.adaptiveClass("com.ss.android.ugc.aweme.autocaption.refactor.CLACaptionAssemV2")
        val rendererField = captionAssem.adaptiveDeclaredField("LLLLLILLIL").apply { isAccessible = true }
        HookRuntime.install("SubtitleRendererBinding") {
            val created = captionAssem.getMethod("onViewCreated", View::class.java)
            module.trackHook("SubtitleRendererBinding", created).intercept { chain ->
                val result = chain.proceed()
                if (captionAssem.isInstance(chain.thisObject)) rendererField.get(chain.thisObject)?.let { verifiedRenderers[it] = true }
                result
            }
        }
        HookRuntime.install("SubtitleCleanFrames") {
            val captionFrame = loader.adaptiveClass("X.0B14")
            val frameText = captionFrame.adaptiveDeclaredField("LIZ").apply { isAccessible = true }
            val frameState = captionFrame.adaptiveDeclaredField("LIZIZ").apply { isAccessible = true }
            val viewModel = captionAssem.adaptiveDeclaredMethod("Sr")
            val videoKey = runCatching {
                loader.adaptiveClass("X.0B1s").adaptiveDeclaredMethod("LIZ", loader.adaptiveClass("X.08vj")).also {
                    check(it.parameterTypes.single().isAssignableFrom(viewModel.returnType))
                }
            }.getOrNull()
            val directVideoKey = if (videoKey == null) viewModel.returnType.getMethod("getAwemeId").also {
                check(it.returnType == String::class.java && it.parameterCount == 0)
            } else null
            module.trackHook("SubtitleCleanFrames", captionAssem.adaptiveDeclaredMethod("bs", captionFrame)).intercept { chain ->
                val instance = checkNotNull(chain.thisObject)
                val frameVideo = (videoKey?.invoke(null, viewModel.invoke(instance))
                    ?: directVideoKey?.invoke(viewModel.invoke(instance))) as? String ?: ""
                val frame = chain.args[0]
                if (frame != null) translator?.noteNativeFrame(frameVideo,
                    (frameState.get(frame) as? Enum<*>)?.name == "EXPANDED" &&
                        !(frameText.get(frame) as? String).isNullOrBlank(), frameText.get(frame) as? String)
                rendererField.get(instance)?.let { verifiedRenderers[it] = true; frameVideos[it] = frameVideo }
                val previousRoot=rendererField.get(instance)?.let{rootField.get(it) as? View}
                val previousRevision=previousRoot?.let(presenter::nativeRevision)
                val result = chain.proceed()
                rendererField.get(instance)?.let { nativeRenderer ->
                    verifiedRenderers[nativeRenderer] = true
                    frameVideos[nativeRenderer] = frameVideo
                    val root = rootField.get(nativeRenderer) as View
                    if (verifiedRenderers.containsKey(nativeRenderer)) {
                        // The renderer hook already delivered the actual selected-track frame. VM text must not overwrite it.
                        if(root===previousRoot&&presenter.nativeRevision(root)!=previousRevision)return@intercept result
                        val freshFrame = chain.args[0] ?: run {
                            presenter.native(root, frameVideo, "HIDDEN", "")
                            return@intercept result
                        }
                        presenter.native(root, frameVideo,
                            (frameState.get(freshFrame) as? Enum<*>)?.name ?: "UNKNOWN",
                            frameText.get(freshFrame) as? String ?: "")
                    }
                }
                result
            }
        }
        // SUB-RENDER / SUB-STATE：宿主送达的字幕保持原文，译文仅替换独立显示层。
        if (display != null) module.trackHook(owner, display).intercept { chain ->
            val result = chain.proceed()
            val root = rootField.get(chain.thisObject) as View
            if (!verifiedRenderers.containsKey(chain.thisObject)) {
                if (!unknownRootReported) {
                    unknownRootReported = true
                    HookRuntime.event("SubtitleOverlay", "未核验字幕容器 id=${root.id}，保留原生显示")
                }
                return@intercept result
            }
            val id = (videoField?.get(chain.thisObject) as? String)?.takeIf(String::isNotBlank)
                ?: frameVideos[chain.thisObject].orEmpty()
            translator?.noteNativeFrame(id, (chain.args[1] as? Enum<*>)?.name == "EXPANDED" &&
                !(chain.args[2] as? String).isNullOrBlank(), chain.args[2] as? String)
            presenter.native(root, id, (chain.args[1] as? Enum<*>)?.name ?: "UNKNOWN", chain.args[2] as? String ?: "")
            result
        }
        check(display != null || HookRuntime.scope("SubtitleCleanFrames").active) {
            "Neither a verified renderer method nor a verified frame observer is available"
        }
        var cacheClearRevision = ConfigClient.getString("subtitle_cache_clear_revision", "0")
        var previousTranslation = translating()
        var localOnly = ConfigClient.getBoolean(TranslationNetworkPolicy.KEY)
        HookRuntime.subscribe(owner) { snapshot ->
            if (snapshot == null) {
                translator?.cancel()
                CaptionDebugOverlay.hide()
                return@subscribe
            }
            val nextLocalOnly = snapshot.boolean(TranslationNetworkPolicy.KEY)
            if (nextLocalOnly != localOnly) {
                localOnly = nextLocalOnly
                translator?.cancel() // Cancel current remote subscriptions and HTTP reads on mode changes.
            }
            CaptionDebugOverlay.enabled = snapshot.boolean("subtitle_debug_overlay_enabled")
            if (!CaptionDebugOverlay.enabled) CaptionDebugOverlay.clear()
            val renderMode = SubtitleRenderPolicy.styled(snapshot)
            val requestedClear = snapshot.string("subtitle_cache_clear_revision", "0")
            if (requestedClear != cacheClearRevision) {
                cacheClearRevision = requestedClear
                translator?.clearCache()
            }
            val translation = snapshot.boolean("video_translate_enabled")
            if (!translation && (previousTranslation || !renderMode && !snapshot.boolean(OfflineVideoHook.KEY))) {
                translator?.cancel()
            }
            previousTranslation = translation
            presenter.refresh()
        }
        HookRuntime.onDispose(owner) { CaptionDebugOverlay.hide() }
        HookRuntime.detail(owner, "字幕扩展：原生轨优先 / 原生文字翻译${if (translator == null) "不可用" else "已就绪"} / ${if (display == null) "字幕帧独立驱动" else "渲染与字幕帧"} / 独立绘制层")
    }
}
