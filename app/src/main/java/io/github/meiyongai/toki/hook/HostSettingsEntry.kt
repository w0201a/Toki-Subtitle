package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.R
import java.util.WeakHashMap

internal object HostSettingsEntry : Application.ActivityLifecycleCallbacks {
    private lateinit var module: XposedModule
    private lateinit var resources: ModuleResources
    private val hooked = mutableSetOf<java.lang.reflect.Method>()
    private val pages = WeakHashMap<Activity, Page>()
    internal fun activeActivities(): List<Activity> = pages.keys.filter { !it.isFinishing && !it.isDestroyed }
    private val main = Handler(Looper.getMainLooper())
    private var dialog: HostSettingsDialog? = null
    private var dialogActivity: Activity? = null
    fun attach(app: Application, module: XposedModule, resources: ModuleResources) {
        this.module = module; this.resources = resources
        app.registerActivityLifecycleCallbacks(this)
        PanoramaDownloadMenu.attach(module, app.classLoader)
    }
    private const val FOLDER_REQUEST = 0x6471
    private val resultHooks = mutableSetOf<java.lang.reflect.Method>()
    private var folderOwner: Activity? = null
    private var folderResult: ((android.net.Uri?) -> Unit)? = null

    internal fun hasSettingsWindow() = dialogActivity != null && dialog?.isShowing == true

    /** The embedded settings window has no ActivityResultRegistry of its own.
     * Only intercept our exact request from the activity that launched it. */
    @Suppress("DEPRECATION")
    internal fun chooseFolder(result: (android.net.Uri?) -> Unit) {
        val activity = checkNotNull(dialogActivity)
        check(folderOwner == null && !activity.isFinishing && !activity.isDestroyed)
        val method = generateSequence<Class<*>>(activity.javaClass) { it.superclass }
            .mapNotNull { type -> runCatching { type.getDeclaredMethod("onActivityResult",
                Integer.TYPE, Integer.TYPE, android.content.Intent::class.java) }.getOrNull() }.first()
        if (method !in resultHooks) {
            module.trackHook("HostFolderPicker", method, requiresConfiguration = false).intercept { chain ->
                if (folderOwner == null || chain.thisObject !== folderOwner || chain.args[0] != FOLDER_REQUEST)
                    return@intercept chain.proceed()
                val callback = folderResult
                folderOwner = null
                folderResult = null
                callback?.invoke(if (chain.args[1] == Activity.RESULT_OK) (chain.args[2] as? android.content.Intent)?.data else null)
                null
            }
            resultHooks.add(method)
        }
        folderOwner = activity
        folderResult = result
        try {
            activity.startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER_REQUEST)
        } catch (e: Exception) {
            folderOwner = null
            folderResult = null
            throw e
        }
    }

    fun openSubtitle(activity: Activity) = open(activity, subtitleOnly = true)
    internal fun showMessage(message: Int) {
        fun show() {
            val activity = pages.keys.firstOrNull { !it.isFinishing && !it.isDestroyed } ?: return
            try {
                val context = localizedContext(activity)
                android.widget.Toast.makeText(context, context.getString(message), android.widget.Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                HookRuntime.event("HostSettings", "notice unavailable type=" + error.javaClass.simpleName)
            }
        }
        if (Looper.myLooper() == main.looper) show() else main.post { show() }
    }
    internal fun localizedContext(activity: Activity): android.content.Context {
        val context = resources.createActivityContext(activity)
        return io.github.meiyongai.toki.subtitle.util.LocaleHelper.wrapContext(context,
            io.github.meiyongai.toki.subtitle.util.LocaleHelper.getAppLanguage(context),
            android.content.res.Configuration(activity.resources.configuration).apply {
                setLocales(android.content.res.Resources.getSystem().configuration.locales)
            })
    }
    fun open(activity: Activity, subtitleOnly: Boolean = false, panoramaSource: (() -> PanoramaFeed.Album?)? = null) {
        if (!::resources.isInitialized || activity.isFinishing || activity.isDestroyed) return
        if (dialog?.isShowing == true && dialogActivity === activity) return
        dialog?.dismiss()
        dialogActivity = activity
        try {
            dialog = HostSettingsDialog(activity, resources, subtitleOnly, panoramaSource).also { window ->
                window.setOnDismissListener { if (dialog === window) { dialog = null; dialogActivity = null } }
                window.show()
            }
        } catch (error: Exception) {
            dialog?.dismiss(); dialog = null; dialogActivity = null
            HookRuntime.event("HostSettings", "window unavailable: ${error.javaClass.simpleName}")
            android.widget.Toast.makeText(activity, "Toki 设置暂时无法打开", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    internal fun homeLabel(view: View): Boolean = HostHomeGesture.label(view.contentDescription?.toString()) ||
        HostHomeGesture.label((view as? TextView)?.text?.toString())

    // MotionEvent.x/y and getGlobalVisibleRect both use this window's coordinates.
    internal fun homeAt(activity: Activity, x: Float, y: Float): View? {
        val root = activity.window.decorView
        val bounds = Rect()
        if (!root.getGlobalVisibleRect(bounds) || !bounds.contains(x.toInt(), y.toInt())) return null
        // Only the bottom navigation band, never a video caption or a profile label.
        val navTop = HostHomeGesture.navigationTop(bounds.bottom, root.rootWindowInsets?.stableInsetBottom ?: 0,
            root.resources.displayMetrics.density)
        if (y < navTop) return null
        val symbol = HostSymbol.LAYOUT_BOTTOM_ITEM
        val bottomItem = if (HostSymbols.available(symbol)) runCatching { HostSymbols.name(symbol) }.getOrNull() else null
        val maxWidth = bounds.width() / 3
        val queue = ArrayDeque<View>();queue.add(root);var visited = 0
        val candidates = mutableListOf<View>()
        while (queue.isNotEmpty() && visited++ < 1200) {
            val view = queue.removeFirst()
            if (!view.isShown || view.alpha <= 0f || !view.getGlobalVisibleRect(bounds) || bounds.bottom < navTop) continue
            // In compact navigation the title can be hidden while its icon remains clickable.
            if (view.javaClass.name == bottomItem && bounds.top >= navTop && bounds.contains(x.toInt(), y.toInt())) {
                val title = runCatching {
                    view.javaClass.getMethod(HostSymbols.member(symbol, "view")).invoke(view) as? TextView
                }.getOrNull()
                if (homeLabel(view) || title?.let(::homeLabel) == true) return view
                if (!title?.text.isNullOrBlank()) return null
            }
            if (homeLabel(view)) {
                var candidate: View? = view
                repeat(4) {
                    val item = candidate ?: return@repeat
                    if ((item !== view || item.isClickable || item.isLongClickable || view !is TextView) &&
                        item.getGlobalVisibleRect(bounds) && bounds.top >= navTop && bounds.width() <= maxWidth &&
                        bounds.contains(x.toInt(),y.toInt())) candidates.add(item)
                    candidate = item.parent as? View
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
        }
        val leaves = candidates.distinct().filter { candidate -> candidates.none { other ->
            other !== candidate && generateSequence(other.parent) { it.parent }.any { it === candidate }
        } }
        return leaves.singleOrNull()
    }
    private val whitespace = Regex("\\s+")
    private val settingsTitles = setOf("settings and privacy", "设置和隐私", "设置与隐私", "設定與隱私", "設定和隱私", "設定とプライバシー",
        "설정 및 개인정보", "ajustes y privacidad", "configuración y privacidad", "paramètres et confidentialité",
        "einstellungen und datenschutz", "impostazioni e privacy", "configurações e privacidade",
        "настройки и конфиденциальность", "pengaturan dan privasi", "tetapan dan privasi",
        "cài đặt và quyền riêng tư", "การตั้งค่าและความเป็นส่วนตัว", "ayarlar ve gizlilik", "instellingen en privacy",
        "ustawienia i prywatność", "الإعدادات والخصوصية")
    internal fun settingsHeading(value: String?): Boolean = value?.trim()?.lowercase(java.util.Locale.ROOT)
        ?.replace("&", "and")?.replace(whitespace, " ") in settingsTitles
    internal fun settingsActivity(name: String): Boolean =
        name == "com.ss.android.ugc.aweme.setting.ui.SettingContainerActivity"

    /** Accept a visible page heading, not a settings link in the middle of another page. */
    internal fun findSettingsHeader(root: ViewGroup, ignored: View? = null): TextView? {
        val page = Rect()
        if (!root.getGlobalVisibleRect(page)) return null
        val headerLimit = page.top + maxOf((144 * root.resources.displayMetrics.density).toInt(), page.height() / 3)
        val queue = ArrayDeque<View>().apply { add(root) }
        val bounds = Rect()
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 1000) {
            val view = queue.removeFirst()
            if (view === ignored || !view.isShown) continue
            if (view is TextView && settingsHeading(view.text?.toString()) &&
                view.getGlobalVisibleRect(bounds) && bounds.bottom <= headerLimit) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
        }
        return null
    }

    private class Page(val activity: Activity) : ViewTreeObserver.OnGlobalLayoutListener {
        // The resumed player and the launcher can implement dispatchTouchEvent separately.
        private val subtitles = SubtitleGesture(activity)
        private val gesture = HostHomeGesture()
        var dispatching = false
        private var downX = 0f
        private var downY = 0f
        private var touchX = 0f
        private var touchY = 0f
        private val homeBounds = Rect()
        private var downTime = 0L
        private val hold = Runnable {
            if (!gesture.waiting || pages[activity] !== this) return@Runnable
            if (!gesture.claim(activity.hasWindowFocus() && onHome())) return@Runnable
            // Bypass DecorView.dispatchTouchEvent, which would re-enter the Activity and clear the claim.
            val cancel = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                MotionEvent.ACTION_CANCEL, touchX, touchY, 0)
            try {
                activity.window.superDispatchTouchEvent(cancel)
            } catch (error: Exception) {
                HookRuntime.event("HostSettings", "home cancellation unavailable type=" + error.javaClass.simpleName)
            } finally { cancel.recycle() }
            open(activity)
        }
        private fun onHome(): Boolean = try {
            homeAt(activity, touchX, touchY)?.getGlobalVisibleRect(homeBounds) == true
        } catch (error: Exception) {
            HookRuntime.event("HostSettings", "home target unavailable type=" + error.javaClass.simpleName)
            false
        }
        private inline fun subtitleAction(action: () -> Boolean): Boolean {
            // A failed caption hit-test must never revoke the settings hook for the whole Activity.
            try { return action() } catch (error: Throwable) {
                if (error !is Exception && error !is LinkageError) throw error
                HookRuntime.event("HostSettings", "subtitle input unavailable type=" + error.javaClass.simpleName)
                return false
            }
        }
        fun touch(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    main.removeCallbacks(hold)
                    if (gesture.subtitle) subtitleAction { subtitles.close(); false }
                    downX = event.x; downY = event.y; downTime = event.downTime
                    touchX = downX; touchY = downY
                    val captured = gesture.down(onHome()) {
                        subtitleAction {
                            io.github.meiyongai.toki.subtitle.provider.ConfigClient.isReady &&
                                subtitles.touch(event) { x, y -> SubtitleOverlay.at(activity, x, y) }
                        }
                    }
                    if (gesture.waiting) main.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    return captured
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    if (gesture.subtitle) dispatchCaptured(event)
                    return gesture.finish()
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    main.removeCallbacks(hold)
                    if (gesture.waiting) gesture.finish()
                }
                MotionEvent.ACTION_MOVE -> if (gesture.waiting) {
                    // A small move near the edge can leave Home without crossing touch slop.
                    // Use the original bounds for moves and re-check the live target on timeout.
                    val slop = ViewConfiguration.get(activity).scaledTouchSlop
                    for (i in 0..event.historySize) {
                        touchX = if (i == event.historySize) event.x else event.getHistoricalX(i)
                        touchY = if (i == event.historySize) event.y else event.getHistoricalY(i)
                        gesture.move(touchX - downX, touchY - downY, slop,
                            insideHome = homeBounds.contains(touchX.toInt(), touchY.toInt()))
                        if (!gesture.waiting) break
                    }
                    if (!gesture.waiting) main.removeCallbacks(hold)
                }
            }
            if (gesture.subtitle) dispatchCaptured(event)
            return gesture.opened || gesture.subtitle
        }
        private fun dispatchCaptured(event: MotionEvent) {
            subtitleAction { subtitles.touch(event) { _, _ -> null } }
        }
        private var entry: TextView? = null
        private var heading: TextView? = null
        private var disposed = false
        private var pending = false
        private var nextScanAt = 0L
        private val check = Runnable { pending = false; if (!disposed) scan() }
        override fun onGlobalLayout() {
            if (!disposed) PageCleanupHook.layoutChanged(activity)
            if (!disposed && !pending) {
                pending = true
                main.postDelayed(check, maxOf(150L, nextScanAt - android.os.SystemClock.uptimeMillis()))
            }
        }
        private fun scan() {
            val root = activity.findViewById<android.widget.FrameLayout>(android.R.id.content) ?: return
            val pageBounds = Rect().also { root.getGlobalVisibleRect(it) }
            val headerBounds = Rect()
            val cached = heading?.takeIf { it.isShown && settingsHeading(it.text?.toString()) &&
                it.rootView === root.rootView && it.getGlobalVisibleRect(headerBounds) &&
                headerBounds.bottom <= pageBounds.top + maxOf((144 * root.resources.displayMetrics.density).toInt(), pageBounds.height() / 3) }
            val nativeSettings = settingsActivity(activity.javaClass.name)
            heading = cached ?: if (nativeSettings) null else findSettingsHeader(root, entry)
            nextScanAt = android.os.SystemClock.uptimeMillis() + if (heading == null) 2000 else 250
            if (heading == null && !nativeSettings) { removeEntry(); return }
            if (entry?.parent == null) {
                val density = root.resources.displayMetrics.density
                fun dp(value: Int) = (value * density + 0.5f).toInt()
                val button = android.widget.Button(resources.createActivityContext(activity)).apply {
                    text = context.getString(R.string.host_settings_title)
                    contentDescription = text
                    textSize = 15f
                    isAllCaps = false
                    minHeight = dp(48)
                    minimumWidth = dp(100)
                    setTextColor(context.getColor(R.color.toki_ui_on_accent))
                    val shape = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(6).toFloat()
                        setColor(context.getColor(R.color.toki_ui_accent))
                    }
                    background = android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x22696969), shape, null)
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                    elevation = dp(3).toFloat()
                    setOnClickListener { open(activity) }
                }
                entry = button
                root.addView(button, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                    bottomMargin = dp(16) + (root.rootWindowInsets?.systemWindowInsetBottom ?: 0)
                    marginEnd = dp(16)
                })
            }
        }
        fun dispose() {
            disposed = true
            main.removeCallbacks(hold); gesture.finish()
            subtitleAction { subtitles.close(); false }
            main.removeCallbacks(check); heading = null; removeEntry()
        }
        fun removeEntry() { entry?.let { (it.parent as? ViewGroup)?.removeView(it) }; entry = null }
    }
    override fun onActivityResumed(activity: Activity) {
        HostUpdateNotice.resume(activity)
        val method=activity.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
        if(hooked.add(method)) HookRuntime.install("HostSettingsEntry:${method.declaringClass.name}") {
            module.trackHook("HostSettingsEntry:${method.declaringClass.name}", method, requiresConfiguration = false).intercept { chain ->
                val screen = chain.thisObject as Activity
                val page = pages[screen] ?: return@intercept chain.proceed()
                // A subclass may call a separately hooked super.dispatchTouchEvent.
                if (page.dispatching) return@intercept chain.proceed()
                page.dispatching = true
                try {
                    if (page.touch(chain.args[0] as MotionEvent)) true else chain.proceed()
                } finally { page.dispatching = false }
            }
        }
        pages.remove(activity)?.let { previous ->
            activity.window.decorView.viewTreeObserver.removeOnGlobalLayoutListener(previous)
            previous.dispose()
        }
        val page=Page(activity);pages[activity]=page
        activity.window.decorView.viewTreeObserver.addOnGlobalLayoutListener(page)
        page.onGlobalLayout()
    }
    override fun onActivityPaused(activity: Activity) {
        HostUpdateNotice.pause(activity)
        pages.remove(activity)?.let { activity.window.decorView.viewTreeObserver.removeOnGlobalLayoutListener(it);it.dispose() }
        PageCleanupHook.layoutChanged()
        if (dialogActivity === activity && folderOwner !== activity) dialog?.dismiss()
    }
    override fun onActivityDestroyed(activity: Activity) {
        if (folderOwner === activity) {
            folderOwner = null
            folderResult = null
        }
        onActivityPaused(activity)
    }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = HostUpdateNotice.start(activity)
    override fun onActivityStopped(activity: Activity) = HostUpdateNotice.stop(activity)
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
