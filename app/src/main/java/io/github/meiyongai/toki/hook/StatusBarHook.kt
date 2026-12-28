package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** One playback owner per Activity. A delayed pause or first frame from the previous card cannot take over. */
internal class StatusBarPlayback {
    private enum class State { WAITING_FOR_FRAME, PLAYING, STOPPED }
    private var cell = WeakReference<Any>(null)
    private var state = State.WAITING_FOR_FRAME
    var tab = "HOME"
    var profileVisible = false
    var resumed = false
    val paused: Boolean get() = state != State.PLAYING || cell.get() == null
    fun owns(item: Any) = cell.get() === item
    fun select(item: Any) {
        if (!owns(item)) {
            cell = WeakReference(item)
            state = State.WAITING_FOR_FRAME
        }
    }
    fun play(item: Any) {
        if (cell.get() == null) select(item)
        if (owns(item)) state = State.PLAYING
    }
    // A queued render callback can outlive a pause, failure or unbind. Only a new selection
    // or an actual resume can start playback again after the host has stopped it.
    fun firstFrame(item: Any) {
        if (state != State.STOPPED) play(item)
    }
    fun pause(item: Any) { if (owns(item)) state = State.STOPPED }
    fun release(item: Any) {
        if (owns(item)) {
            cell.clear()
            state = State.STOPPED
        }
    }
    fun empty() = cell.get() == null
}

/** Only restore a status bar hidden by Toki. Preserve native fullscreen and navigation visibility. */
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

internal class StatusBarWindow {
    private var owned = false
    private var previousBehavior: Int? = null
    private var addedFlags = 0
    private val retryPolicy = StatusBarRetryPolicy()
    private var retryPosted = false

    private fun cancelRetry() {
        retryPosted = false
        retryPolicy.reset()
    }

    private fun retry(window: Window) {
        if (retryPosted) return
        val delay = retryPolicy.nextDelayMs() ?: return
        retryPosted = true
        window.decorView.postDelayed({
            retryPosted = false
            sync(window, true)
        }, delay)
    }

    @Suppress("DEPRECATION")
    fun sync(window: Window, hide: Boolean) {
        if (!hide && !owned) {
            cancelRetry()
            return
        }
        val decor = window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController
            if (controller == null) {
                if (hide) retry(window) else cancelRetry()
                return
            }
            val insets = decor.rootWindowInsets
            if (hide && insets == null) {
                retry(window)
                return
            }
            cancelRetry()
            updateController(controller, hide, insets?.isVisible(WindowInsets.Type.statusBars()) == true,
                insets?.isVisible(WindowInsets.Type.navigationBars()) == true)
        } else {
            cancelRetry()
            val current = decor.systemUiVisibility
            val next = legacyFlags(current, hide)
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
        if (keepNavigation && addedFlags and sticky != 0) {
            next = next and sticky.inv()
            addedFlags = addedFlags and sticky.inv()
        }
        if (next and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) {
            val requested = View.SYSTEM_UI_FLAG_FULLSCREEN or (if (keepNavigation) 0 else sticky)
            addedFlags = addedFlags or (requested and next.inv())
            next = next or requested
        }
        owned = addedFlags != 0
        return next
    }

    @android.annotation.TargetApi(30)
    internal fun updateController(controller: WindowInsetsController, hide: Boolean,
                                  statusVisible: Boolean, navigationVisible: Boolean) {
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
            controller.hide(WindowInsets.Type.statusBars())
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

    private fun update(activity: Activity, change: (StatusBarPlayback) -> Unit = {}) {
        if (activity.isDestroyed || activity.javaClass.name !in listOf(MAIN, DETAIL, LIVE)) return
        val page = pages.getOrPut(activity) { Page() }
        val state = page.playback
        change(state)
        val enabled = state.resumed && !activity.isFinishing &&
            ConfigClient.effectiveSnapshotOrNull()?.boolean(KEY_STATUS_BAR_HIDDEN) == true
        page.window.sync(activity.window ?: return, shouldHideStatusBar(activity.javaClass.name, enabled,
            state.tab, state.profileVisible, state.paused))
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

    fun init(module: XposedModule, classLoader: ClassLoader) {
        val cell = classLoader.loadClass("com.ss.android.ugc.aweme.feed.adapter.VideoViewCell")
        val root = cell.getMethod("getRootView")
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
        observe(cell.getDeclaredMethod("onPageSelected", Int::class.javaPrimitiveType), StatusBarPlayback::select)
        observe(cell.getDeclaredMethod("onPausePlay", String::class.java), StatusBarPlayback::pause)
        observe(cell.getDeclaredMethod("onResumePlay", String::class.java), StatusBarPlayback::play)
        val fullFeed = classLoader.loadClass("com.ss.android.ugc.aweme.feed.adapter.FullFeedVideoViewHolder")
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
        // A hot install misses selection and the initial frame. Adopt only a visible playing card once.
        val progress = cell.getMethod("onPlayProgressChange", String::class.java,
            Long::class.javaPrimitiveType, Long::class.javaPrimitiveType)
        module.trackHook(FEATURE, progress).intercept { chain ->
            val owner = checkNotNull(chain.thisObject)
            val result = chain.proceed()
            onMain {
                if (pages.values.none { it.playback.resumed && it.playback.empty() }) return@onMain
                val view = root.invoke(owner) as? View ?: return@onMain
                val activity = activityOf(view.context) ?: return@onMain
                val state = pages[activity]?.playback ?: return@onMain
                if (state.resumed && state.empty() && view.isShown && view.isAttachedToWindow &&
                    view.getGlobalVisibleRect(android.graphics.Rect())) update(activity) { it.play(owner) }
            }
            result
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
                    if (name == "onDestroy") pages.remove(activity)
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
                if (chain.args[0] == true) onMain { update(activity) }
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
                    if (!activity.isDestroyed) runCatching { page.window.sync(activity.window, false) }
                }
                pages.clear()
            }
            if (Looper.myLooper() == main.looper) restore() else main.post { restore() }
        }
        HookRuntime.subscribe(FEATURE) { HookRuntime.hostContext?.let(::refreshConfig) }
    }
}
