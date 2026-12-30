package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.Window
import android.view.WindowManager.LayoutParams
import android.view.WindowInsets
import android.view.WindowInsetsController
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One playback owner per Activity. A delayed pause or first frame from the previous card cannot take over. */
internal class StatusBarPlayback {
    private enum class State { WAITING_FOR_FRAME, PLAYING, STOPPED, RELEASED }
    private var cell = WeakReference<Any>(null)
    private val retired = WeakHashMap<Any, Unit>()
    private var state = State.WAITING_FOR_FRAME
    private var nextCheckMs = 0L
    private var hiding = false
    var tab = "HOME"
    var profileVisible = false
    var resumed = false
    val paused: Boolean get() = state != State.PLAYING || cell.get() == null
    val transitioning: Boolean get() = hiding && paused

    // Carry an existing hide request across a card handoff only. Never start one on selection.
    fun hideForPlayback(eligible: Boolean): Boolean {
        hiding = eligible && (!paused || hiding && (state == State.WAITING_FOR_FRAME || state == State.RELEASED))
        return hiding
    }
    fun expireTransition() { if (transitioning) hiding = false }

    fun owns(item: Any) = cell.get() === item
    fun select(item: Any) {
        if (!owns(item) || state == State.STOPPED) {
            cell.get()?.let { retired[it] = Unit }
            retired.remove(item)
            cell = WeakReference(item)
            state = State.WAITING_FOR_FRAME
            nextCheckMs = 0L
        }
    }
    fun play(item: Any) {
        if (cell.get() == null && item !in retired) select(item)
        if (owns(item)) state = State.PLAYING
    }
    // A queued render callback can outlive a pause, failure or unbind. Only a new selection
    // or an actual resume can start playback again after the host has stopped it.
    fun firstFrame(item: Any) {
        if (state != State.STOPPED && state != State.RELEASED) play(item)
    }
    // The frame can arrive before selection. Progress also detects the host rewriting the
    // fullscreen flags after rendering. Never resurrect a paused card with a trailing tick.
    fun progress(
        item: Any,
        nowMs: Long,
        previousOffscreen: (Any) -> Boolean = { false },
        visible: () -> Boolean
    ): Boolean {
        if (!resumed) return false
        val previous = cell.get()
        if (previous === item) {
            if (state == State.STOPPED || nowMs < nextCheckMs) return false
        } else {
            if (item in retired) return false
            // An explicit selection takes precedence while its first frame is pending.
            if (previous != null && state == State.WAITING_FOR_FRAME) return false
        }
        if (!visible()) return false
        if (previous != null && previous !== item) {
            // The pager can cache the old card without unbinding it and skip selection on
            // the new one. Require both views to confirm the handoff before retiring it.
            if (!previousOffscreen(previous)) return false
            select(item)
        }
        play(item)
        nextCheckMs = nowMs + 500L
        return true
    }
    fun pause(item: Any) { if (owns(item)) state = State.STOPPED }
    fun release(item: Any) {
        if (owns(item)) {
            retired[item] = Unit
            cell.clear()
            state = State.RELEASED
            nextCheckMs = 0L
        }
    }
    fun empty() = cell.get() == null
}

/** Bound retries while the host decor or its insets are not yet available. */
internal class StatusBarRetryPolicy(
    private val maxAttempts: Int = 8,
    private val baseDelayMs: Long = 50L
) {
    private var attempts = 0

    fun nextDelayMs(): Long? {
        if (attempts >= maxAttempts) return null
        attempts += 1
        return baseDelayMs * attempts
    }

    fun reset() { attempts = 0 }
}

/** Only restore a status bar hidden by Toki. Preserve native fullscreen and navigation visibility. */
internal class StatusBarWindow {
    private var owned = false
    private var previousBehavior: Int? = null
    private var addedFlags = 0
    private var changedCutout = false
    private var originalLayout: Int? = null

    // The default policy may letterbox the whole window below a notch as the bar disappears.
    // Permit the short edge only while hiding playback on a portrait display with a top cutout.
    internal fun cutoutMode(current: Int, hiding: Boolean, portrait: Boolean, topInset: Int): Int {
        val short = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val normal = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        if (changedCutout && current != short) {
            changedCutout = false
            return current
        }
        if (!hiding || !portrait) {
            if (!changedCutout) return current
            changedCutout = false
            return normal
        }
        if (current != normal || topInset <= 0) return current
        changedCutout = true
        return short
    }

    // Default cutout mode may consume the DisplayCutout object while its inset remains.
    // Never substitute the status bar height: a display with no notch has that inset too.
    @android.annotation.TargetApi(28)
    internal fun topCutout(insets: WindowInsets?): Int {
        if (insets == null) return 0
        val safeTop = insets.displayCutout?.safeInsetTop ?: 0
        if (safeTop > 0 || Build.VERSION.SDK_INT < 30) return safeTop
        return insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout()).top
    }

    private fun syncCutout(window: Window, hide: Boolean) {
        if (Build.VERSION.SDK_INT < 28 || (!hide && !changedCutout)) return
        val decor = window.decorView
        val attrs = window.attributes
        val portrait = decor.height > decor.width
        val top = if (hide && portrait) topCutout(decor.rootWindowInsets) else 0
        val next = cutoutMode(attrs.layoutInDisplayCutoutMode, hide, portrait, top)
        if (attrs.layoutInDisplayCutoutMode != next) {
            attrs.layoutInDisplayCutoutMode = next
            window.attributes = attrs
            decor.requestApplyInsets()
        }
    }

    // Keep the controller in charge of visibility. Only extend the top edge, without
    // changing how the window fits the keyboard or navigation bar. A native immersive
    // layout that takes over during playback owns the complete layout mask.
    @Suppress("DEPRECATION")
    internal fun topLayoutFlags(current: Int, hide: Boolean): Int {
        val top = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        val mask = ImmersiveWindowBindings.LAYOUT_MASK
        val baseline = originalLayout
        if (baseline != null && current and mask == mask && (baseline or top) != mask) {
            originalLayout = null
        }
        if (!hide) {
            val restored = if (originalLayout != null) current and top.inv() else current
            originalLayout = null
            return restored
        }
        if (current and top == 0) originalLayout = current and mask
        return current or top
    }

    @Suppress("DEPRECATION")
    private fun syncTopLayout(window: Window, hide: Boolean) {
        if (!hide && originalLayout == null) return
        val decor = window.decorView
        val current = decor.systemUiVisibility
        val next = topLayoutFlags(current, hide)
        if (current != next) {
            decor.systemUiVisibility = next
            decor.requestApplyInsets()
        }
    }

    private val retryPolicy = StatusBarRetryPolicy()
    private var pendingRetry: Runnable? = null

    fun cancelRetry(window: Window) {
        pendingRetry?.let { window.decorView.removeCallbacks(it) }
        pendingRetry = null
        retryPolicy.reset()
    }

    private fun retry(window: Window) {
        if (pendingRetry != null) return
        val delay = retryPolicy.nextDelayMs() ?: return
        val task = object : Runnable {
            override fun run() {
                if (pendingRetry !== this) return
                pendingRetry = null
                if (window.decorView.hasWindowFocus()) sync(window, true)
            }
        }
        pendingRetry = task
        if (!window.decorView.postDelayed(task, delay)) pendingRetry = null
    }

    @Suppress("DEPRECATION")
    fun sync(window: Window, hide: Boolean, recheck: Boolean = false) {
        if (!hide) {
            syncCutout(window, false)
            if (Build.VERSION.SDK_INT >= 30) syncTopLayout(window, false)
        }
        if (!hide && !owned) {
            cancelRetry(window)
            return
        }
        val decor = window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController
            if (controller == null) {
                if (hide) retry(window) else cancelRetry(window)
                return
            }
            val insets = decor.rootWindowInsets
            if (hide && insets == null) {
                retry(window)
                return
            }
            cancelRetry(window)
            val statusVisible = insets?.isVisible(WindowInsets.Type.statusBars()) == true
            if (hide && (owned || statusVisible)) {
                syncCutout(window, true)
                syncTopLayout(window, true)
            }
            updateController(controller, hide, statusVisible,
                insets?.isVisible(WindowInsets.Type.navigationBars()) == true, recheck)
        } else {
            cancelRetry(window)
            val current = decor.systemUiVisibility
            val next = legacyFlags(current, hide)
            if (hide && owned) syncCutout(window, true)
            if (next != current) decor.systemUiVisibility = next
        }
    }

    @Suppress("DEPRECATION")
    internal fun legacyFlags(current: Int, hide: Boolean): Int {
        if (!hide) {
            val restored = current and addedFlags.inv()
            addedFlags = 0
            owned = false
            return restored
        }
        // The host can replace the flags or enter immersive mode between two playback callbacks.
        // Drop obsolete ownership before reapplying fullscreen, including an already hidden bar.
        addedFlags = addedFlags and current
        val sticky = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val keepNavigation = current and (View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE) != 0
        var next = current
        val layout = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (keepNavigation) {
            val release = addedFlags and (sticky or layout)
            next = next and release.inv()
            addedFlags = addedFlags and release.inv()
        }
        if (next and View.SYSTEM_UI_FLAG_FULLSCREEN == 0 || addedFlags and View.SYSTEM_UI_FLAG_FULLSCREEN != 0) {
            val requested = View.SYSTEM_UI_FLAG_FULLSCREEN or (if (keepNavigation) 0 else (sticky or layout))
            addedFlags = addedFlags or (requested and next.inv())
            next = next or requested
        }
        owned = addedFlags != 0
        return next
    }

    @android.annotation.TargetApi(30)
    internal fun updateController(controller: WindowInsetsController, hide: Boolean,
                                  statusVisible: Boolean, navigationVisible: Boolean, recheck: Boolean = false) {
        val transient = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // The behavior applies to both bars. Give it back as soon as the host hides navigation.
        if (!hide || !navigationVisible) {
            previousBehavior?.let { if (controller.systemBarsBehavior == transient) controller.systemBarsBehavior = it }
            previousBehavior = null
        }
        if (hide) {
            if (!owned && !statusVisible) return
            if (navigationVisible && controller.systemBarsBehavior != transient) {
                previousBehavior = controller.systemBarsBehavior
                controller.systemBarsBehavior = transient
            }
            owned = true
            // A transient swipe overlays playback without changing the requested hidden state.
            if (!recheck || statusVisible) controller.hide(WindowInsets.Type.statusBars())
        } else if (owned) {
            controller.show(WindowInsets.Type.statusBars())
            owned = false
        }
    }
}

/** Hide the status bar during playback. Never impose another window's pause, tab or visibility state. */
object StatusBarHook {
    const val KEY_STATUS_BAR_HIDDEN = "status_bar_hidden"
    private const val FEATURE = "StatusBarHook"
    private const val MAIN = "com.ss.android.ugc.aweme.main.MainActivity"
    private const val DETAIL = "com.ss.android.ugc.aweme.detail.ui.DetailActivity"
    private const val LIVE = "com.ss.android.ugc.aweme.live.LivePlayActivity"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val refreshRetryPolicy = StatusBarRetryPolicy(maxAttempts = 10, baseDelayMs = 100L)
    private var refreshRetryPosted = false
    private class Page {
        val playback = StatusBarPlayback()
        val window = StatusBarWindow()
        var timeout: Runnable? = null
        fun cancelTransition() {
            timeout?.let { main.removeCallbacks(it) }
            timeout = null
        }
    }
    private val pages = WeakHashMap<Activity, Page>()

    internal fun shouldHideStatusBar(
        activityName: String, enabled: Boolean, tab: String, profileVisible: Boolean, videoPaused: Boolean
    ): Boolean = enabled && when (activityName) {
        LIVE -> true
        DETAIL -> !profileVisible && !videoPaused
        MAIN -> tab == "HOME" && !profileVisible && !videoPaused
        else -> false
    }

    private fun update(activity: Activity, recheck: Boolean = false, change: (StatusBarPlayback) -> Unit = {}) {
        if (activity.isDestroyed || activity.javaClass.name !in listOf(MAIN, DETAIL, LIVE)) return
        val page = pages.getOrPut(activity) { Page() }
        val state = page.playback
        change(state)
        val enabled = state.resumed && !activity.isFinishing &&
            ConfigClient.effectiveSnapshotOrNull()?.boolean(KEY_STATUS_BAR_HIDDEN) == true
        val live = activity.javaClass.name == LIVE
        val eligible = shouldHideStatusBar(activity.javaClass.name, enabled, state.tab, state.profileVisible, false)
        val hide = state.hideForPlayback(eligible && !live) || (live && eligible)
        if (!state.transitioning) page.cancelTransition()
        else if (page.timeout == null) {
            // One deadline for the whole swipe, even if multiple selections arrive before playback.
            val timeout = Runnable {
                page.timeout = null
                if (pages[activity] === page) onMain { update(activity) { it.expireTransition() } }
            }
            page.timeout = timeout
            main.postDelayed(timeout, 650L)
        }
        page.window.sync(activity.window ?: return, hide, recheck)
    }

    private fun onMain(action: () -> Unit) {
        val scope = HookRuntime.scope(FEATURE)
        fun run() {
            if (!scope.active) return
            try { action() } catch (error: Exception) { HookRuntime.disableAfterCallbackFailure(FEATURE, error) }
        }
        if (Looper.myLooper() == main.looper) run() else main.post { run() }
    }

    /** Reapply immediately to existing foreground windows, including a late live installation. */
    fun refreshConfig(@Suppress("UNUSED_PARAMETER") context: Context): Unit = onMain {
        val resumed = HostSettingsEntry.activeActivities()
        if (resumed.isEmpty()) {
            val delay = refreshRetryPolicy.nextDelayMs()
            if (delay != null && !refreshRetryPosted) {
                refreshRetryPosted = true
                main.postDelayed({
                    refreshRetryPosted = false
                    refreshConfig(context)
                }, delay)
            }
            return@onMain
        }
        refreshRetryPolicy.reset()
        resumed.forEach { activity -> update(activity) { it.resumed = true } }
        pages.keys.toList().filterNot { it in resumed }.forEach { update(it) }
    }

    private fun activityOf(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val base = current.baseContext ?: return null
            if (base === current) return null
            current = base
        }
        return null
    }

    private fun visiblePlayer(view: View, activity: Activity): Boolean {
        if (!view.isAttachedToWindow || !view.isShown || !view.hasWindowFocus() ||
            view.rootView !== activity.window?.decorView?.rootView) return false
        val bounds = Rect()
        return view.getGlobalVisibleRect(bounds) &&
            bounds.width() > view.width / 2 && bounds.height() > view.height / 2
    }

    private fun offscreenPlayer(view: View, activity: Activity): Boolean {
        if (activityOf(view.context) !== activity) return false
        if (!view.isAttachedToWindow) return true
        if (view.rootView !== activity.window?.decorView?.rootView) return false
        return !view.isShown || !view.getGlobalVisibleRect(Rect())
    }

    fun init(module: XposedModule, classLoader: ClassLoader) {
        val cell = classLoader.loadClass("com.ss.android.ugc.aweme.feed.adapter.VideoViewCell")
        val root = cell.getMethod("getRootView")
        val fullFeed = classLoader.loadClass("com.ss.android.ugc.aweme.feed.adapter.FullFeedVideoViewHolder")
        // An override can skip its superclass entirely. Do not install the inherited method twice.
        fun callbacks(name: String, vararg types: Class<*>): Set<java.lang.reflect.Method> {
            val base = cell.getMethod(name, *types)
            val implementation = if (cell.isAssignableFrom(fullFeed)) fullFeed.getMethod(name, *types) else base
            return setOf(base, implementation)
        }
        fun observe(method: java.lang.reflect.Method, change: (StatusBarPlayback, Any) -> Unit) {
            module.trackHook(FEATURE, method, requiresConfiguration = false).intercept { chain ->
                val owner = checkNotNull(chain.thisObject)
                val result = chain.proceed()
                onMain {
                    val view = root.invoke(owner) as? View ?: return@onMain
                    val activity = activityOf(view.context) ?: return@onMain
                    update(activity) { change(it, owner) }
                }
                result
            }
        }
        callbacks("onPageSelected", Int::class.javaPrimitiveType!!).forEach { observe(it, StatusBarPlayback::select) }
        callbacks("onPausePlay", String::class.java).forEach { observe(it, StatusBarPlayback::pause) }
        callbacks("onResumePlay", String::class.java).forEach { observe(it, StatusBarPlayback::play) }
        val firstFrames = listOf(cell, fullFeed).flatMap { type ->
            type.declaredMethods.filter { it.name == "onRenderFirstFrame" && it.parameterCount == 1 && !it.isSynthetic }
        }
        check(firstFrames.isNotEmpty()) { "视频卡片缺少首帧通知入口" }
        firstFrames.forEach { observe(it, StatusBarPlayback::firstFrame) }
        cell.declaredMethods.filter { it.name == "onPlayFailed" && !it.isSynthetic }.forEach {
            observe(it, StatusBarPlayback::pause)
        }
        for (name in listOf("unBind", "onDestroyView")) {
            module.trackHook(FEATURE, cell.getDeclaredMethod(name), requiresConfiguration = false).intercept { chain ->
                val owner = checkNotNull(chain.thisObject)
                onMain {
                    pages.keys.toList().forEach { activity ->
                        if (pages[activity]?.playback?.owns(owner) == true) update(activity) { it.release(owner) }
                    }
                }
                chain.proceed()
            }
        }
        for (progress in callbacks("onPlayProgressChange", String::class.java,
            Long::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!)) {
            module.trackHook(FEATURE, progress).intercept { chain ->
                val owner = checkNotNull(chain.thisObject)
                val result = chain.proceed()
                onMain {
                    if (ConfigClient.effectiveSnapshotOrNull()?.boolean(KEY_STATUS_BAR_HIDDEN) != true) return@onMain
                    val view = root.invoke(owner) as? View ?: return@onMain
                    val activity = activityOf(view.context) ?: return@onMain
                    val state = pages[activity]?.playback ?: return@onMain
                    val refresh = state.progress(owner, SystemClock.uptimeMillis(), previousOffscreen = { previous ->
                        val oldView = runCatching { root.invoke(previous) as? View }.getOrNull()
                        oldView != null && offscreenPlayer(oldView, activity)
                    }) { visiblePlayer(view, activity) }
                    if (refresh) {
                        update(activity, recheck = true)
                    }
                }
                result
            }
        }

        val tab = classLoader.loadClass("com.ss.android.ugc.aweme.ui.FragmentTabHost")
        module.trackHook(FEATURE, tab.getDeclaredMethod("onTabChanged", String::class.java),
            requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val id = chain.args[0] as? String ?: return@intercept result
            val view = chain.thisObject as? View ?: return@intercept result
            onMain {
                val activity = activityOf(view.context) ?: return@onMain
                update(activity) { it.tab = id; if (id != "HOME") it.profileVisible = false }
            }
            result
        }
        val profile = classLoader.loadClass("com.ss.android.ugc.profile.platform.framework.aweme.profile.ui.I18nAbsProfileFragmentV2")
        val getActivity = profile.getMethod("getActivity")
        module.trackHook(FEATURE, profile.getDeclaredMethod("setUserVisibleHint", Boolean::class.javaPrimitiveType),
            requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val visible = chain.args[0] == true
            val fragment = chain.thisObject
            onMain {
                val activity = getActivity.invoke(fragment) as? Activity ?: return@onMain
                update(activity) { it.profileVisible = visible }
            }
            result
        }
        for (name in listOf("onResume", "onPause", "onDestroy")) {
            module.trackHook(FEATURE, Activity::class.java.getDeclaredMethod(name),
                requiresConfiguration = false).intercept { chain ->
                val result = chain.proceed()
                val activity = chain.thisObject as Activity
                onMain {
                    if (name == "onDestroy") pages.remove(activity)?.let {
                        it.cancelTransition()
                        it.window.cancelRetry(activity.window)
                    }
                    else update(activity) { it.resumed = name == "onResume" }
                }
                result
            }
        }
        for (name in listOf(MAIN, DETAIL, LIVE)) {
            val type = classLoader.loadClass(name)
            val focus = type.getDeclaredMethod("onWindowFocusChanged", Boolean::class.javaPrimitiveType)
            module.trackHook(FEATURE, focus).intercept { chain ->
                val result = chain.proceed()
                val activity = chain.thisObject as Activity
                val focused = chain.args[0] == true
                onMain {
                    if (focused) update(activity) else pages[activity]?.window?.cancelRetry(activity.window)
                }
                result
            }
            if (name == LIVE) {
                val config = type.getDeclaredMethod("onConfigurationChanged", android.content.res.Configuration::class.java)
                module.trackHook(FEATURE, config).intercept { chain ->
                    val result = chain.proceed()
                    val activity = chain.thisObject as Activity
                    onMain { update(activity) }
                    result
                }
            }
        }
        HookRuntime.onDispose(FEATURE) {
            fun restore() {
                pages.toMap().forEach { (activity, page) ->
                    page.cancelTransition()
                    runCatching {
                        if (activity.isDestroyed) page.window.cancelRetry(activity.window)
                        else page.window.sync(activity.window, false)
                    }
                }
                pages.clear()
            }
            if (Looper.myLooper() == main.looper) restore() else main.post { restore() }
        }
        HookRuntime.subscribe(FEATURE) { HookRuntime.hostContext?.let(::refreshConfig) }
    }
}
