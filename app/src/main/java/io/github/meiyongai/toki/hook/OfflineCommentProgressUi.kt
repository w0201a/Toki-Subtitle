package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.ui.screen.cacheStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.lang.ref.WeakReference
import java.util.concurrent.Executor

/** An in-app status line. No system notification, host text replacement,
 * synthetic tap, or overlay permission. Only uses the published task counts. */
internal object OfflineCommentProgressUi {
    private const val OWNER = "OfflineCommentDownloadHook"
    private const val SHEET = "OfflineCommentSheetProgress"
    private const val MAIN = "com.ss.android.ugc.aweme.main.MainActivity"
    private const val COMPONENT = "com.ss.android.ugc.aweme.offlinemode.ui.sheet.OfflineModeSheetPageAssem"
    private fun enabled() = ConfigClient.effectiveSnapshotOrNull()?.boolean(OfflineCommentDownloadHook.KEY) == true

    fun install(module: XposedModule, loader: ClassLoader) {
        val app = HookRuntime.hostContext?.applicationContext as? Application ?: return
        if (Application.getProcessName() != app.packageName) return
        val main = Handler(Looper.getMainLooper())
        val launch = Launch(main)
        app.registerActivityLifecycleCallbacks(launch)
        HookRuntime.subscribe(OWNER) { main.post { launch.update() } }
        main.post { launch.update() }
        HookRuntime.onDispose(OWNER) {
            app.unregisterActivityLifecycleCallbacks(launch)
            main.post { launch.close() }
        }
        // An absent or changed sheet must not disable the download engine.
        HookRuntime.dependent(OWNER, SHEET)
        HookRuntime.install(SHEET) {
            val type = loader.loadClass(COMPONENT)
            val subtitle = type.getDeclaredMethod("tq").apply {
                check(TextView::class.java.isAssignableFrom(returnType))
                isAccessible = true
            }
            val container = type.getMethod("getContainerView")
            val binding = Sheet(main)
            HookRuntime.onDispose(SHEET) { main.post { binding.close() } }
            for (name in listOf("onResume", "onPause", "onDestroy")) {
                val method = type.getDeclaredMethod(name).apply { check(returnType == Void.TYPE) }
                module.trackHook(SHEET, method, requiresConfiguration = false).intercept { chain ->
                    val result = chain.proceed()
                    val owner = chain.thisObject
                    if (owner != null && name == "onResume") {
                        binding.bind(owner) { current ->
                            val anchor = subtitle.invoke(current) as? TextView
                            val root = container.invoke(current) as? View
                            if (anchor == null || root == null) null else parent(anchor, root)
                        }
                    } else if (owner != null) binding.unbind(owner)
                    result
                }
                module.deoptimize(method)
            }
        }
    }

    /** Find the vertical section that contains the original offline subtitle.
     * Never insert into a horizontal control row or an unrelated ancestor. */
    internal fun parent(anchor: View, root: View): Pair<LinearLayout, View>? {
        var candidate: Pair<LinearLayout, View>? = null
        var child = anchor
        while (child !== root) {
            val group = child.parent as? ViewGroup ?: return null
            if (candidate == null && group is LinearLayout && group.orientation == LinearLayout.VERTICAL)
                candidate = group to child
            child = group
        }
        return candidate
    }

    private fun activity(context: Context): Activity? {
        var value = context
        repeat(12) {
            val next = value
            if (next is Activity) return next
            if (next !is ContextWrapper) return null
            value = next.baseContext ?: return null
        }
        return null
    }

    internal fun message(context: Context, report: Bundle?, backfill: Boolean, passive: Boolean): String {
        fun text(id: Int) = context.getString(id)
        val label = text(when {
            backfill -> R.string.offline_comment_auto_active
            passive -> R.string.offline_comment_auto_passive
            else -> R.string.offline_comment_auto_download
        })
        if (report == null || report.getBoolean("readFailed") || !report.getBoolean("verified")) {
            val reason = if (report?.getBoolean("readFailed") == true) R.string.offline_comment_status_read_failed
                else R.string.offline_comment_status_preparing
            return label + "\n" + text(reason)
        }
        val status = report.cacheStatus()
        val counts = context.getString(R.string.offline_comment_sheet_counts, status.ready,
            status.videos, report.getInt("sourcesReady"))
        val detail = buildList {
            status.finishedPartial?.takeIf { it > 0 }?.let {
                add(context.getString(R.string.offline_comment_status_partial, it))
            }
            status.remaining?.takeIf { it > 0 }?.let {
                add(context.getString(R.string.offline_comment_status_remaining, it))
            }
            if (status.queued > 0) add(context.getString(status.queueLabel, status.queued))
        }.joinToString(" · ")
        val hint = when {
            report.getBoolean("scanning") -> text(R.string.offline_comment_status_scanning)
            report.getBoolean("scanFailed") -> text(R.string.offline_comment_sheet_scan_failed)
            status.showCacheOff -> text(R.string.offline_comment_status_cache_off)
            status.showNetworkHint -> text(R.string.offline_comment_sheet_waiting)
            status.showRetryHint -> context.getString(R.string.offline_comment_sheet_retry, status.retrying)
            else -> ""
        }
        return listOf(label, counts, detail, hint).filter(String::isNotBlank).joinToString("\n")
    }

    private fun message(screen: Activity, report: Bundle?): String = message(HostSettingsEntry.localizedContext(screen),
        report, OfflineCommentBackfill.allow(),
        ConfigClient.getBoolean(OfflineCommentDownloadHook.PASSIVE))

    private fun line(context: Context): TextView {
        val scale = context.resources.displayMetrics.density
        val pad = (8 * scale).toInt()
        return TextView(context).apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.argb(233, 34, 44, 57))
                cornerRadius = 12 * scale
            }
            gravity = Gravity.CENTER
            textSize = 13f
            setPadding(2 * pad, pad, 2 * pad, pad)
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
    }
    private fun remove(view: View?) { (view?.parent as? ViewGroup)?.removeView(view) }

    /** Main-thread request and delivery, one outstanding read per visible binding.
     * The legacy network flag can go stale while workers sleep. Refresh it off the UI
     * thread, and discard callbacks from a paused, closed or rebound page. */
    internal class ProgressRead(
        private val worker: Executor,
        private val main: Executor,
        private val snapshot: () -> Bundle? = OfflineCommentDownloadHook::statusSnapshot
    ) {
        private var pending: Any? = null
        fun cancel() { pending = null }
        fun request(show: (Bundle?) -> Unit) {
            if (pending != null) return
            val ticket = Any()
            pending = ticket
            worker.execute {
                val report = try { snapshot() } catch (_: Exception) {
                    Bundle().apply { putBoolean("readFailed", true) }
                }
                main.execute {
                    if (pending === ticket) {
                        pending = null
                        show(report)
                    }
                }
            }
        }
    }
    private fun reader(main: Handler) = ProgressRead(Dispatchers.IO.asExecutor(), Executor { main.post(it) })
    private fun canScan(report: Bundle?) = report?.getBoolean("verified") == true && !report.getBoolean("readFailed")

    private class Sheet(private val main: Handler) : Runnable {
        private val read = reader(main)
        private var owner = WeakReference<Any>(null)
        private var resolve: ((Any) -> Pair<LinearLayout, View>?)? = null
        private var status: TextView? = null
        private var closed = false
        private var checked = false
        fun bind(value: Any, parent: (Any) -> Pair<LinearLayout, View>?) {
            if (closed) return
            reset()
            owner = WeakReference(value)
            resolve = parent
            main.post(this)
        }
        fun unbind(value: Any) { if (owner.get() === value) reset() }
        private fun hide() {
            read.cancel()
            remove(status)
            status = null
            checked = false
        }
        private fun reset() {
            main.removeCallbacks(this)
            hide()
            owner.clear()
            resolve = null
        }
        fun close() { closed = true; reset() }
        override fun run() {
            if (closed || resolve == null) return
            val current = owner.get() ?: return reset()
            try {
                if (!enabled()) hide()
                else {
                    val group = resolve?.invoke(current)?.first
                    if (group != null && group.isAttachedToWindow && group.isShown) read.request(::render)
                }
                main.postDelayed(this, 2_000L)
            } catch (_: Exception) {
                HookRuntime.count(SHEET, "离线页进度不可用")
                reset()
            }
        }
        private fun render(report: Bundle?) {
            val current = owner.get() ?: return reset()
            try {
                if (!enabled()) return hide()
                val (group, anchor) = resolve?.invoke(current) ?: return
                if (!group.isAttachedToWindow || !group.isShown) return
                val screen = activity(group.context) ?: return
                if (!canScan(report)) checked = false
                else if (!checked) { checked = true; OfflineCommentDownloadHook.onOfflineSheet() }
                val text = message(screen, report)
                if (status?.parent !== group) {
                    remove(status)
                    val label = line(group.context)
                    val margin = (8 * group.resources.displayMetrics.density).toInt()
                    val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    params.setMargins(margin, margin, margin, margin)
                    group.addView(label, group.indexOfChild(anchor) + 1, params)
                    status = label
                    HookRuntime.count(SHEET, "离线页显示评论进度")
                }
                if (status?.text?.toString() != text) status?.text = text
            } catch (_: Exception) {
                HookRuntime.count(SHEET, "离线页进度不可用")
                reset()
            }
        }
    }

    /** One short, non-interactive label per cold start or return from the
     * background. Switching activities, opening a dialog, or rotating does not repeat it. */
    private class Launch(private val main: Handler) : Application.ActivityLifecycleCallbacks {
        private val read = reader(main)
        private var shown = false
        private var closed = false
        private var label: TextView? = null
        private var retries = 0
        private val clear = Runnable { remove(label); label = null }
        private val background = Runnable { if (HostSettingsEntry.activeActivities().isEmpty()) shown = false }
        private val retry = Runnable { update() }
        fun close() {
            closed = true
            read.cancel()
            main.removeCallbacks(background)
            main.removeCallbacks(clear)
            main.removeCallbacks(retry)
            clear.run()
        }
        fun update() {
            if (closed) return
            if (!enabled()) { read.cancel(); clear.run(); return }
            if (shown) return
            val screen = HostSettingsEntry.activeActivities().firstOrNull { it.javaClass.name == MAIN } ?: return
            if (!screen.hasWindowFocus()) return retryLater()
            try { read.request(::present) } catch (_: Exception) { read.cancel(); clear.run() }
        }
        private fun retryLater() {
            main.removeCallbacks(retry)
            if (retries++ < 20) main.postDelayed(retry, 500L)
        }
        private fun present(report: Bundle?) {
            if (closed || shown || !enabled()) return
            val screen = HostSettingsEntry.activeActivities().firstOrNull { it.javaClass.name == MAIN } ?: return
            if (!screen.hasWindowFocus() || report == null) return retryLater()
            if (!canScan(report) && !report.getBoolean("readFailed") && retries < 20) return retryLater()
            val content = screen.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
            try {
                val banner = line(screen)
                banner.text = message(screen, report)
                val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                val margin = (16 * screen.resources.displayMetrics.density).toInt()
                params.setMargins(margin, margin * 6, margin, 0)
                content.addView(banner, params)
                label = banner
                shown = true
                main.removeCallbacks(clear)
                main.postDelayed(clear, 3_500L)
                if (canScan(report)) OfflineCommentDownloadHook.onOfflineSheet()
            } catch (_: Exception) { clear.run() }
        }
        override fun onActivityResumed(activity: Activity) {
            main.removeCallbacks(background)
            retries = 0
            main.post(retry)
        }
        override fun onActivityPaused(activity: Activity) {
            read.cancel()
            main.removeCallbacks(background)
            main.removeCallbacks(retry)
            clear.run()
            if (!activity.isChangingConfigurations) main.postDelayed(background, 1_500L)
        }
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    }
}
