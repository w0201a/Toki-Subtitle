package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import io.github.meiyongai.toki.subtitle.model.SubtitleRenderPolicy
import io.github.meiyongai.toki.subtitle.model.SubtitleAppearance
import io.github.meiyongai.toki.subtitle.model.SubtitleCaptionPresentation
import io.github.meiyongai.toki.subtitle.ui.StyledSubtitleTextView
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** 页面内的字幕显示层；不申请悬浮窗权限，不改变宿主字幕布局和字体字段。 */
internal class SubtitleOverlay(private val source: View,
    private val translator: NativeSubtitleTranslator? = null,
    private val timelineSource: Boolean = false,
    private val singleOwner: Boolean = false,
    private val nativeSources: () -> List<View> = { emptyList() },
    private val authoritativeGap: () -> Boolean = { false },
    private val mediaView: () -> View? = { null },
    private val configuration: () -> ConfigSnapshot? = { ConfigClient.effectiveSnapshotOrNull() }
) : AutoCloseable,
    View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    companion object {
        private val sources = WeakHashMap<View, Int>()
        private val nativeBindings = WeakHashMap<SubtitleOverlay, Unit>()
        private val timelineBindings = WeakHashMap<SubtitleOverlay, Unit>()
        var sourceRevision = 0L
            private set
        fun isSource(view: View): Boolean = view in sources
        private var reverseLayer: SubtitleOverlay? = null
        private var reverseVideo = ""

        fun at(activity: android.app.Activity, x: Float, y: Float): SubtitleOverlay? =
            reverseLayer?.takeIf { it.hit(activity, x, y) }
                ?: timelineBindings.keys.firstOrNull { it.hit(activity, x, y) }
                ?: nativeBindings.keys.firstOrNull { it.hit(activity, x, y) }

        /** Reverse is driven by decoded frame timestamps, never by forward-play progress. */
        fun reverseFrame(view: View, id: String, position: Long) {
            if (reverseVideo != id) {
                endReverse(reverseVideo)
                reverseVideo = id
            }
            val bindings = (nativeBindings.keys + timelineBindings.keys).filter {
                it !== reverseLayer && it.videoId == id && it.source.rootView === view.rootView
            }
            val original = bindings.firstOrNull { it.translator?.timelineReady(id) == true } ?: run {
                reverseLayer?.close()
                reverseLayer = null
                return
            }
            val cue = original.translator?.cueRangeAt(id, position)?.text.orEmpty()
            val binding = reverseLayer ?: SubtitleOverlay(view, original.translator, timelineSource = true,
                singleOwner = true, configuration = original.configuration).also { reverseLayer = it }
            if (cue != binding.caption || binding.videoId != id) binding.update(if (cue.isBlank()) "HIDDEN" else "EXPANDED", cue, id)
            binding.onPreDraw()
        }
        fun endReverse(id: String) {
            if (reverseVideo != id) return
            reverseVideo = ""
            reverseLayer?.close()
            reverseLayer = null
        }
    }
    private var closed = false
    private var layer: FrameLayout? = null
    private var layerHost: ViewGroup? = null
    private var label: StyledSubtitleTextView? = null
    private var appearanceConfiguration: ConfigSnapshot? = null
    private var appearanceStyled = false
    private var appliedAppearance: SubtitleAppearance? = null
    private var appearanceBackground: Int? = null
    private var state = "HIDDEN"
    private var frameUpdatedAt = 0L
    private var caption = ""
    private var videoId = ""
    private var trackIdentity = ""
    private var translated: String? = null
    private var requested = false
    private var framePlaybackRevision = translator?.playbackRevision ?: 0L
    private var seenRequestRevision = translator?.requestRevision ?: 0L
    private var seenCacheRevision = -1L
    private val remoteResume = SubtitleRemoteResume()
    private var generation = 0L
    private var observing = false
    private var retryAt = 0L
    private var lastDiagnostic = ""
    private val hidden = WeakHashMap<View, Float>()
    private var missingConfigurationSince: Long? = null
    private var pendingText = java.lang.ref.WeakReference<TextView>(null)
    private var pendingBaseline: String? = null
    private val sourceRect = Rect()
    private val visibleHost = Rect()
    private val overlayLocation = IntArray(2)
    private val playerBounds = SubtitlePlayerBounds()
    private var viewport: SubtitleViewport? = null
    private var drawn: SubtitleViewport.Label? = null
    private val toScreen = Matrix()
    private val toCell = Matrix()
    private val delta = FloatArray(2)
    private var draggedPosition: Pair<Float, Float>? = null
    private var savedRevision = -1L
    var frameRevision = 0L
        private set
    init {
        sources[source] = (sources[source] ?: 0) + 1
        if (!timelineSource) nativeBindings[this] = Unit else timelineBindings[this] = Unit
        sourceRevision++
        source.addOnAttachStateChangeListener(this)
        if (source.isAttachedToWindow) onViewAttachedToWindow(source)
    }

    fun update(displayState: String, text: String, video: String = "") {
        if (video != videoId) restoreSource()
        pendingText.clear()
        pendingBaseline = null
        if (!timelineSource && displayState == "EXPANDED" && text.isBlank()) {
            rendererText(source, text)?.let {
                pendingText = java.lang.ref.WeakReference(it)
                pendingBaseline = it.text.toString()
            }
        }
        frameRevision++
        frameUpdatedAt = android.os.SystemClock.uptimeMillis()
        val playback = translator?.playbackRevision ?: 0L
        if (caption != text || videoId != video || framePlaybackRevision != playback) {
            generation++
            translated = null
            requested = false
            trackIdentity = translator?.trackIdentity(video).orEmpty()
        }
        framePlaybackRevision = playback
        if (!timelineSource) translator?.noteNativeFrame(video,
            displayState == "EXPANDED" && text.isNotBlank(), text)
        state = displayState
        caption = text
        videoId = video
        CaptionDebugOverlay.update(source, video, "renderer", displayState, text.length, translator)
        retryAt = 0L
    }

    override fun onViewAttachedToWindow(v: View) {
        if (!observing) {
            source.viewTreeObserver.addOnPreDrawListener(this)
            observing = true
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        if (source.viewTreeObserver.isAlive) source.viewTreeObserver.removeOnPreDrawListener(this)
        observing = false
        generation++
        requested = false
        translated = null
        unmount()
        // 同一渲染器返回页面时，宿主可能去重而不再发相同帧；脱离仅释放视图，不清空最新帧。
    }

    override fun onPreDraw(): Boolean {
        if (android.os.SystemClock.uptimeMillis() < retryAt) return true
        try { render() } catch (error: Exception) {
            unmount()
            retryAt = android.os.SystemClock.uptimeMillis() + 500
            diagnostic("已恢复原生显示，等待布局重试 error=${error.javaClass.simpleName}")
        }
        return true
    }

    // 在当前视频卡片内定位。翻页只改变卡片的可见范围，不移动卡片内的字幕。
    private fun render() {
        val settings = configuration()
        if (settings == null && hidden.isNotEmpty() && visiblePage() != null) {
            val now = android.os.SystemClock.uptimeMillis()
            val since = missingConfigurationSince ?: now.also { missingConfigurationSince = it }
            if (now - since < 100L) {
                // Do not keep an old sentence or start translation while a new snapshot is pending.
                layer?.visibility = View.INVISIBLE
                resetTranslation()
                suppressRenderers()
                source.postInvalidateOnAnimation()
                return
            }
        } else missingConfigurationSince = null
        if (settings != null && draggedPosition != null && settings.revision != savedRevision) draggedPosition = null
        if (settings == null || !presentationEnabled(settings)) {
            resetTranslation()
            unmount()
            return
        }
        if (reverseVideo.isNotEmpty() && reverseVideo == videoId && this !== reverseLayer) {
            layer?.visibility = View.INVISIBLE
            if (visiblePage() != null) suppressRenderers() else restoreSource()
            return
        }
        val styled = SubtitleRenderPolicy.styled(settings)
        val bilingual = settings.string("subtitle_text_mode", "translated") == "bilingual"
        // Bilingual layout is composed by Toki even when typography follows the native caption.
        // Native typography and draggable placement are independent. When the host owns
        // the text we copy its typography, never request an extra translation for a drag.
        val nativeMode = !styled && !bilingual && !SubtitleRenderPolicy.positionsNativeCaption(settings) &&
            !SubtitleRenderPolicy.translatedLayer(settings, translator?.isEnabled(videoId) == true)
        if (!SubtitleRenderPolicy.canDrag(settings)) draggedPosition = null
        if (styled && !timelineSource && state == "EXPANDED" && caption.isBlank()) {
            val child = pendingText.get()?.takeIf { it.isAttachedToWindow } ?: rendererText(source, "")
            val posted = child?.text?.toString()
            if (!posted.isNullOrBlank() && posted != pendingBaseline) update("EXPANDED", posted, videoId)
            else if (posted != null) pendingBaseline = posted
        }
        // A stale native renderer cannot keep a verified progressing timeline behind its old label.
        if (!singleOwner && !timelineSource && translator?.hasNativeFrame(videoId) == false && framePlaybackRevision == translator.playbackRevision && timelineBindings.keys.any { binding ->
                binding.videoId == videoId && binding.framePlaybackRevision == framePlaybackRevision &&
                    (binding.translator == null || binding.framePlaybackRevision == binding.translator.playbackRevision) &&
                    binding.layer?.visibility == View.VISIBLE && binding.layerHost != null && binding.frameVisible() &&
                    binding.visiblePage() != null
            }) {
            yieldToTimeline()
            return
        }
        // A new takeover must come from a recent progress-driven timeline update. A mounted,
        // still-current cue can remain while paused, but an old unmounted cue must not reappear.
        if (!singleOwner && timelineSource && translator != null && layer == null &&
            android.os.SystemClock.uptimeMillis() - frameUpdatedAt >= 1500) return
        // A real, visible renderer owns native single-language mode. A clean screen
        // with no visible renderer can still use a verified timeline cue.
        if (nativeMode && (if (singleOwner) nativeSources().any { root ->
                root.isAttachedToWindow && root.rootView === source.rootView && root.isShown &&
                    (hidden[root] ?: root.alpha) > 0f && rendererText(root, caption)?.let {
                        it.isShown && it.alpha > 0f && it.text.isNotBlank() && it.getGlobalVisibleRect(sourceRect)
                    } == true
            } else !timelineSource || translator == null || translator.hasNativeFrame(videoId))) {
            resetTranslation()
            unmount()
            diagnostic("state=$state chars=${caption.length} native=true")
            return
        }
        if (!timelineSource && translator != null && framePlaybackRevision != translator.playbackRevision) {
            resetTranslation(); unmount()
            diagnostic("native frame belongs to prior playback pass; awaiting current frame or timeline")
            return
        }
        val page = visiblePage()
        val sourceVisible = page != null
        // A rendered caption and a playback-timeline fallback share the same video.
        // Native-frame bindings own presentation as soon as they can show that cue.
        if (!singleOwner && timelineSource && nativeBindings.keys.any { binding ->
                binding.videoId == videoId && binding.caption.isNotBlank() && binding.frameVisible() &&
                    (binding.translator == null || binding.translator.hasNativeFrame(videoId)) &&
                    (binding.translator == null || binding.framePlaybackRevision == binding.translator.playbackRevision) &&
                    binding.visiblePage() != null
            }) {
            resetTranslation(); unmount(); return
        }
        if (!frameVisible() || caption.isBlank() || !sourceVisible) {
            resetTranslation()
            layer?.visibility = View.INVISIBLE
            if (SubtitleFrameGuard.keepDuringGap(sourceVisible, authoritativeGap(), styled, hidden.isNotEmpty(),
                    singleOwner, timelineSource, state)) suppressRenderers() else restoreSource()
            diagnostic("state=$state chars=${caption.length} source=$sourceVisible overlay=false mode=${if (nativeMode) "native" else "custom"}")
            return
        }
        // 挂在所选视频页，评论和菜单仍按宿主层级盖住字幕。
        // 找不到页面时保留原生显示；不把浮层提升到整个 Activity 的 DecorView。
        val host = page ?: run { unmount(); return }
        if (host.width <= 0 || host.height <= 0) return
        if (layerHost !== host) {
            unmount()
            val text = StyledSubtitleTextView(source.context).apply {
                gravity = Gravity.CENTER
                setPadding(8, 4, 8, 4)
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            label = text
            appearanceBackground = null
            layer = FrameLayout(source.context).apply {
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                // 专用绘制层不改变播放器父容器 childCount、索引、布局或触摸分发。
                // Keep translated captions above text stickers in this cell only. The
                // overlay draws after normal children, Z also orders other overlay views.
                translationZ = 128f * resources.displayMetrics.density
                host.overlay.add(this)
            }
            layerHost = host
        }
        val overlay = checkNotNull(layer)
        val text = checkNotNull(label)
        if (overlay.width != host.width || overlay.height != host.height) {
            overlay.measure(View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(host.height, View.MeasureSpec.EXACTLY))
            overlay.layout(0, 0, host.width, host.height)
        }
        val selectedTrack = translator?.trackIdentity(videoId).orEmpty()
        if (selectedTrack != trackIdentity) {
            generation++
            translated = null
            requested = false
            trackIdentity = selectedTrack
        }
        val revision = translator?.requestRevision ?: 0L
        if (revision != seenRequestRevision) {
            seenRequestRevision = revision
            resetTranslation()
        }
        val displayMode = settings.string("subtitle_text_mode", "translated")!!
        val translating = displayMode != "original" && translator?.isEnabled(videoId) == true
        if (translating && remoteResume.observe(android.os.SystemClock.uptimeMillis(), TranslationNetworkPolicy::remoteAvailable) &&
            translated == null) resetTranslation()
        if (!translating) {
            translated = null
            requested = false
        } else {
            val cachedRevision = translator?.cacheRevision ?: 0L
            if (translated == null && cachedRevision != seenCacheRevision) {
                seenCacheRevision = cachedRevision
                translated = translator?.cached(videoId, caption, selectedTrack)
            }
            if (this !== reverseLayer && !requested && translated == null) {
                requested = true
                val token = generation
                val track = selectedTrack
                val video = videoId
                val playback = framePlaybackRevision
                translator?.request(video, caption, current = {
                    generation == token && videoId == video && translator.playbackRevision == playback &&
                        translator.trackIdentity(video) == track && frameVisible() && visiblePage() != null &&
                        configuration()?.let(::presentationEnabled) == true && translator.isEnabled(video)
                }, deliver = {
                    translated = it
                    source.postInvalidateOnAnimation()
                })
            }
        }
        val displayed = SubtitleCaptionPresentation.display(caption, if (translating) translated else null, displayMode,
            settings.string("subtitle_bilingual_order", "original_first")!!)
        if (text.text.toString() != displayed) text.text = displayed
        val background: Int
        if (styled) {
            val nativeBase = !SubtitleRenderPolicy.tokiBase(settings)
            val native = if (nativeBase) nativeTextView() else null
            val size = settings.string("subtitle_size")?.toFloatOrNull()
            val weight = when (settings.string("subtitle_weight", "normal")) {
                "bold" -> Typeface.BOLD
                "italic" -> Typeface.ITALIC
                "bold_italic" -> Typeface.BOLD_ITALIC
                else -> Typeface.NORMAL
            }
            val pixels = if (size == null && native != null) native.textSize
                else TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size ?: 20f, text.resources.displayMetrics)
            if (kotlin.math.abs(text.textSize - pixels) > .5f) text.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels)
            val name = settings.string("subtitle_font", "sans-serif") ?: "sans-serif"
            val font = if (native != null && settings.string("subtitle_font") == null && settings.string("subtitle_font_asset").isNullOrEmpty()) {
                if (settings.string("subtitle_weight") == null) native.typeface else Typeface.create(native.typeface, weight)
            } else io.github.meiyongai.toki.subtitle.ui.SubtitleFontResolver.shared.resolve(text, name, weight,
                settings.string("subtitle_font_asset", "").orEmpty())
            if (text.typeface != font) text.typeface = font
            val color = settings.string("subtitle_color")?.let(Color::parseColor) ?: native?.currentTextColor ?: Color.WHITE
            if (text.currentTextColor != color) text.setTextColor(color)
            background = when {
                settings.string("subtitle_background_mode") == "hide" -> Color.TRANSPARENT
                native != null && settings.string("subtitle_background") == null &&
                    settings.string("subtitle_background_mode") == null ->
                    ((native.background ?: source.background) as? android.graphics.drawable.ColorDrawable)?.color ?: Color.TRANSPARENT
                else -> Color.parseColor(settings.string("subtitle_background", "#80000000"))
            }
        } else {
            val native = nativeTextView()
            val pixels = native?.textSize ?: TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, text.resources.displayMetrics)
            if (kotlin.math.abs(text.textSize - pixels) > .5f) text.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels)
            val nativeTypeface = native?.typeface ?: Typeface.DEFAULT
            if (text.typeface != nativeTypeface) text.typeface = nativeTypeface
            val color = native?.currentTextColor ?: Color.WHITE
            if (text.currentTextColor != color) text.setTextColor(color)
            background = ((native?.background ?: source.background) as? android.graphics.drawable.ColorDrawable)?.color ?: Color.TRANSPARENT
        }
        if (appearanceConfiguration !== settings || appearanceStyled != styled || appliedAppearance == null) {
            appliedAppearance = SubtitleAppearance.from(if (styled) settings else ConfigSnapshot(emptyMap()))
            appearanceConfiguration = settings
            appearanceStyled = styled
            appearanceBackground = null
        }
        if (appearanceBackground != background) {
            text.applyAppearance(checkNotNull(appliedAppearance), background)
            appearanceBackground = background
        }
        // Keep drawing above stickers within the cell. A comments animation changes the
        // media bounds, whereas a swipe only clips the already-positioned label.
        val frame = playerBounds.resolve(host, mediaView()) ?: return releaseClippedCaption()
        viewport = frame
        if (!clipToPlayer(host, frame)) return releaseClippedCaption()
        if (overlay.clipBounds != visibleHost) overlay.clipBounds = visibleHost
        val margin = minOf((12 * text.resources.displayMetrics.density).toInt(), frame.width / 10, frame.height / 10)
        val maxWidth = frame.width - margin * 2
        if (maxWidth <= text.paddingLeft + text.paddingRight) return releaseClippedCaption()
        // Measure the real wrapped height so a truncated label cannot hide the original.
        text.measure(View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val offset = SubtitleRenderPolicy.position(settings, draggedPosition)
        val position = frame.place(text.measuredWidth, text.measuredHeight, offset, margin)
            ?: return releaseClippedCaption()
        drawn = position
        text.pivotX = 0f
        text.pivotY = 0f
        if (text.scaleX != position.scale) text.scaleX = position.scale
        if (text.scaleY != position.scale) text.scaleY = position.scale
        text.layout(position.left, position.top, position.left + text.measuredWidth, position.top + text.measuredHeight)
        overlay.visibility = View.VISIBLE
        // 保留原视图测量和宿主状态；仅当独立层已可显示时隐藏重复绘制，关闭/离开即恢复。
        // 隐藏整个原字幕渲染容器，包含原背景；isShown 与布局保持不变。
        suppressRenderers()
        if (!singleOwner && timelineSource && translator?.hasNativeFrame(videoId) == false) {
            nativeBindings.keys.filter { it.videoId == videoId && it.framePlaybackRevision == framePlaybackRevision &&
                it.visiblePage() != null }.forEach { it.yieldToTimeline() }
        }
        diagnostic("state=$state chars=${caption.length} source=true overlay=true sizePx=${text.textSize}" +
            " bounds=${position.left},${position.top},${position.width},${position.height} page=${overlay.width}x${overlay.height}")
    }

    private fun clipToPlayer(host: View, frame: SubtitleViewport): Boolean =
        host.getLocalVisibleRect(visibleHost) && visibleHost.intersect(frame.left, frame.top,
            frame.left + frame.width, frame.top + frame.height)

    private fun releaseClippedCaption() {
        drawn = null
        layer?.visibility = View.INVISIBLE
        restoreSource()
    }

    private fun presentationEnabled(settings: ConfigSnapshot): Boolean {
        if (SubtitleRenderPolicy.styled(settings)) return true
        if (timelineSource && settings.boolean(OfflineVideoHook.KEY) &&
            OfflinePlaybackContext.state.selectedOffline(videoId) && translator?.canPrefetch(videoId) == true) return true
        if (!settings.boolean("video_translate_enabled")) return false
        if (translator?.isEnabled(videoId) == true || timelineSource && translator?.canPrefetch(videoId) == true) return true
        // A visible host caption may be original-only. Never turn a hidden track back
        // on to position it. Recheck the actual renderer and its current text.
        if (!singleOwner || caption.isBlank() || !SubtitleRenderPolicy.positionsNativeCaption(settings)) return false
        return nativeSources().any { root ->
            root.isAttachedToWindow && root.isShown && root.rootView === source.rootView &&
                (hidden[root] ?: root.alpha) > 0f && rendererText(root, caption)?.let {
                    it.text.toString() == caption && it.isShown && (hidden[it] ?: it.alpha) > 0f &&
                        it.getGlobalVisibleRect(sourceRect)
                } == true
        }
    }

    /** Creator captions can be visibly rendered while the auto-caption state is HIDDEN.
     * Require matching native text with a visible ancestor chain; never show stale hidden frames. */
    private fun frameVisible(): Boolean {
        if (state == "EXPANDED") return true
        if (state != "HIDDEN" || caption.isBlank()) return false
        val native = nativeTextView() ?: return false
        if (!native.isShown || !native.getGlobalVisibleRect(Rect())) return false
        var view: View? = native
        while (view != null) {
            val alpha = hidden[view] ?: view.alpha
            if (alpha <= 0f) return false
            if (view === source) return true
            view = view.parent as? View
        }
        return false
    }

    private fun nativeTextView(): TextView? {
        val pending = ArrayDeque<View>().apply { if (singleOwner) addAll(nativeSources()) else add(source) }
        val matches = mutableListOf<TextView>()
        var inspected = 0
        while (pending.isNotEmpty() && inspected++ < 32) {
            val view = pending.removeFirst()
            if (view is TextView && view.text.toString() == caption) matches += view
            if (view is ViewGroup) for (index in 0 until minOf(view.childCount, (32 - inspected - pending.size).coerceAtLeast(0))) {
                pending.add(view.getChildAt(index))
            }
        }
        return matches.singleOrNull()
    }

    // A hidden native renderer is normal in clean mode. Its video page must still be visible.
    private fun visiblePage(): ViewGroup? {
        if (!source.isAttachedToWindow) return null
        val page = SubtitleVideoPage.resolve(source) ?: return null
        return page.takeIf { it.isShown && it.alpha > 0f && it.getGlobalVisibleRect(sourceRect) }
    }

    private fun diagnostic(value: String) {
        if (value != lastDiagnostic) {
            lastDiagnostic = value
            HookRuntime.event("SubtitleOverlay", value)
        }
    }
    private fun resetTranslation() {
        seenCacheRevision = -1L
        if (requested || translated != null) generation++
        requested = false
        translated = null
    }
    // The mounted layer is unique to this page. A new video closes its presenter binding.
    // A temporary cue gap hides the layer but must not break an already captured gesture.
    fun touchPage(activity: android.app.Activity): View? {
        val host = layerHost ?: return null
        if (closed || activity.isFinishing || activity.isDestroyed ||
            source.rootView !== activity.window.decorView || !host.isAttachedToWindow ||
            !host.isShown || visiblePage() !== host || configuration()?.let(::presentationEnabled) != true) return null
        return layer
    }

    // Use vectors so screen and window offsets cancel. This also handles scaling the
    // whole feed or the card instead of a child player while expanding comments.
    private fun localDelta(host: View, dx: Float, dy: Float): Boolean {
        toScreen.reset()
        var current: View? = host
        while (current != null) {
            if (!current.matrix.isIdentity) toScreen.postConcat(current.matrix)
            current = current.parent as? View
        }
        if (!toScreen.invert(toCell)) return false
        delta[0] = dx
        delta[1] = dy
        toCell.mapVectors(delta)
        return delta[0].isFinite() && delta[1].isFinite()
    }

    fun hit(activity: android.app.Activity, x: Float, y: Float): Boolean {
        val text = label ?: return false
        val host = layerHost ?: return false
        val frame = viewport ?: return false
        val box = drawn ?: return false
        if (layer?.visibility != View.VISIBLE || text.text.isNullOrBlank() || touchPage(activity) == null) return false
        // ViewGroupOverlay is drawn in host-local coordinates. Some Android versions
        // give its children window-relative positions with the host offset missing.
        host.getLocationOnScreen(overlayLocation)
        if (!localDelta(host, x - overlayLocation[0], y - overlayLocation[1])) return false
        val localX = delta[0]
        val localY = delta[1]
        if (!clipToPlayer(host, frame) ||
            !SubtitleTouchPolicy.visibleHit(localX, localY, box.left, box.top, box.left + box.width, box.top + box.height,
                visibleHost.left, visibleHost.top, visibleHost.right, visibleHost.bottom)) return false
        return SubtitleTouchPolicy.contains(localX, localY,
            box.left, box.top, box.width, box.height, host.width, host.height, text.resources.displayMetrics.density)
    }

    fun position(): Pair<Float, Float> {
        val settings = configuration() ?: return 0f to 0f
        val saved = SubtitleRenderPolicy.position(settings, draggedPosition)
        val frame = viewport ?: return saved
        val box = drawn ?: return saved
        if (layer?.visibility != View.VISIBLE) return saved
        return frame.offsets(box, saved, settings.boolean("subtitle_lock_x"), settings.boolean("subtitle_lock_y"))
    }

    fun canDrag(): Boolean = configuration()?.let(SubtitleRenderPolicy::canDrag) == true

    fun drag(origin: Pair<Float, Float>, dx: Float, dy: Float): Pair<Float, Float>? {
        val settings = configuration() ?: return null
        if (!canDrag()) return null
        val host = layerHost ?: return null
        val frame = viewport ?: return null
        if (!localDelta(host, dx, dy)) return null
        val lockX = settings.boolean("subtitle_lock_x")
        val lockY = settings.boolean("subtitle_lock_y")
        val requested = frame.drag(origin, delta[0], delta[1], lockX, lockY)
        savedRevision = settings.revision
        draggedPosition = requested
        render()
        // A short gap can hide a label during a captured drag. Keep its updated
        // offsets until the next cue rather than deriving them from the last layout.
        if (layer?.visibility != View.VISIBLE) return requested
        val box = drawn ?: return requested
        return (viewport ?: return null).offsets(box, origin, lockX, lockY).also {
            draggedPosition = it
            host.postInvalidateOnAnimation()
        }
    }

    fun discardDrag() { draggedPosition = null; source.postInvalidateOnAnimation() }
    private fun yieldToTimeline() {
        layer?.visibility = View.INVISIBLE
        // Only the verified caption renderer source, never the video/player container.
        suppressRenderers()
        diagnostic("stale native frame yielded to the current local timeline")
    }
    private fun suppressRenderers() {
        val eligible = when {
            singleOwner -> nativeSources().filter { it.isAttachedToWindow && it.rootView === source.rootView }
            !timelineSource -> listOf(source)
            else -> emptyList()
        }.filterNot { it is android.view.SurfaceView || it is android.view.TextureView || it === it.rootView }
        hidden.keys.toList().filter { it !in eligible }.forEach(::restoreRenderer)
        eligible.forEach { view ->
            hidden[view] = SubtitleFrameGuard.nativeAlpha(hidden[view], view.alpha)
            if (view.alpha != 0f) view.alpha = 0f
        }
    }
    private fun restoreRenderer(view: View) {
        val original = hidden.remove(view) ?: return
        if (view.alpha == 0f) view.alpha = original
    }
    private fun restoreSource() {
        hidden.keys.toList().forEach(::restoreRenderer)
        missingConfigurationSince = null
    }
    private fun unmount() {
        draggedPosition = null
        restoreSource()
        layer?.let { layerHost?.overlay?.remove(it) }
        layer = null
        layerHost = null
        viewport = null
        drawn = null
        label = null
    }
    override fun close() {
        if (closed) return
        closed = true
        nativeBindings.remove(this)
        timelineBindings.remove(this)
        sources[source]?.let { count ->
            if (count > 1) sources[source] = count - 1 else sources.remove(source)
            sourceRevision++
        }
        source.removeOnAttachStateChangeListener(this)
        onViewDetachedFromWindow(source)
        caption = ""
        state = "HIDDEN"
    }
}

internal object SubtitlePlacement {
    private fun baseline(height: Int, textHeight: Int) = height * .78f - textHeight

    fun onPage(width: Int, height: Int, textWidth: Int, textHeight: Int,
        xPercent: Float, yPercent: Float, margin: Int): Pair<Int, Int>? {
        if (textWidth !in 1..width || textHeight !in 1..height) return null
        return place(width, height, textWidth, textHeight, baseline(height, textHeight), xPercent, yPercent, margin)
    }

    fun offsets(width: Int, height: Int, textWidth: Int, textHeight: Int, left: Int, top: Int,
        saved: Pair<Float, Float>, lockX: Boolean, lockY: Boolean): Pair<Float, Float> =
        (if (lockX) saved.first else (left - (width - textWidth) / 2f) * 100f / width) to
        (if (lockY) saved.second else (top - baseline(height, textHeight)) * 100f / height)

    fun drag(width: Int, height: Int, origin: Pair<Float, Float>, dx: Float, dy: Float,
        lockX: Boolean, lockY: Boolean): Pair<Float, Float> =
        (if (lockX) origin.first else (origin.first + dx * 100f / width).coerceIn(-1000f, 1000f)) to
        (if (lockY) origin.second else (origin.second + dy * 100f / height).coerceIn(-1000f, 1000f))

    fun place(width: Int, height: Int, textWidth: Int, textHeight: Int, baseY: Float,
        xPercent: Float, yPercent: Float, margin: Int): Pair<Int, Int> {
        val minX = margin.coerceAtMost((width - textWidth).coerceAtLeast(0))
        val minY = margin.coerceAtMost((height - textHeight).coerceAtLeast(0))
        val maxX = (width - textWidth - margin).coerceAtLeast(minX)
        val maxY = (height - textHeight - margin).coerceAtLeast(minY)
        return ((width - textWidth) / 2f + width * xPercent / 100f).roundToInt().coerceIn(minX, maxX) to
            (baseY + height * yPercent / 100f).roundToInt().coerceIn(minY, maxY)
    }
}
