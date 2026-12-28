package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.libxposed.api.XposedModule

/** Opt into TikTok's own downward hold-speed lock mode, scoped to native edge-speed delegates only. */
internal object HoldSpeedGestureHook {
    const val KEY = "hold_speed_down_lock_enabled"
    const val EDGE_KEY = "edge_hold_speed_enabled"
    private const val FEATURE = "HoldSpeedGestureHook"

    fun init(module: XposedModule, loader: ClassLoader) {
        val contract = HoldSpeedContract(loader)
        val main = Handler(Looper.getMainLooper())
        val mode = NativeSpeedGestureScope()
        val sessions = HoldSpeedSessions()
        var enabled = false
        var closed = false
        var edge: EdgeHoldPlayback? = null

        fun cancel(delegate: Any, session: HoldSpeedSessions.Session) {
            edge?.finish(delegate, commit = !session.cancelled)
            session.cancelled = true
            mode.enter {
                try {
                    val handler = contract.handler.invoke(delegate) as Handler
                    val runnable = contract.runnable.get(delegate) as Runnable
                    handler.removeCallbacks(runnable)
                    val owner = session.owner.get()
                    if (owner != null && contract.component.isInstance(owner) && contract.active.invoke(owner) == true) {
                        // Withdraw the pending down-threshold state, then finish without committing a lock toggle.
                        contract.pending.invoke(owner, false)
                        contract.finish.invoke(owner, true)
                    }
                } catch (error: Exception) {
                    HookRuntime.event(FEATURE, "native cancel unavailable type=" + error.javaClass.simpleName)
                } finally { sessions.remove(delegate) }
            }
        }
        val extension = "EdgeHoldPlayback"
        HookRuntime.dependent(FEATURE, extension)
        HookRuntime.install(extension) {
            edge = EdgeHoldPlayback(module, loader, extension) { delegate ->
                sessions[delegate]?.let { cancel(delegate, it) }
            }
        }
        fun cancelAll() { sessions.entries().forEach { (delegate, session) ->
            session.cancelled = true
            cancel(delegate, session)
        } }
        fun cancelOwner(owner: Any) {
            sessions.entries().filter { it.second.owner.get() === owner }.forEach { (delegate, session) -> cancel(delegate, session) }
        }
        HookRuntime.onDispose(FEATURE) {
            closed = true
            fun restore() { cancelAll(); sessions.clear() }
            if (Looper.myLooper() == main.looper) restore() else main.post { restore() }
        }
        module.trackHook(FEATURE, contract.downGate, requiresConfiguration = false).intercept { chain ->
            val native = chain.proceed() as Boolean
            if (mode.active) true else native
        }
        module.trackHook(FEATURE, contract.legacyGate, requiresConfiguration = false).intercept { chain ->
            val native = chain.proceed() as Boolean
            if (mode.active) false else native
        }
        module.trackHook(FEATURE, contract.threshold, requiresConfiguration = false).intercept { chain ->
            val native = chain.proceed() as Float
            if (!mode.active) native else {
                val source = contract.view.get(chain.thisObject) as View
                HoldSpeedThreshold.pixels(native, source.resources.displayMetrics.density,
                    ViewConfiguration.get(source.context).scaledTouchSlop.toFloat())
            }
        }
        for (method in listOf(contract.created, contract.attached)) {
            module.trackHook(FEATURE, method, requiresConfiguration = false).intercept { chain ->
                if (method == contract.created) chain.thisObject?.let(::cancelOwner)
                if (!closed && enabled && Looper.myLooper() == main.looper) mode.enter { chain.proceed() }
                else chain.proceed()
            }
        }
        module.trackHook(FEATURE, contract.begin, requiresConfiguration = false).intercept { chain ->
            val owner = chain.thisObject
            val session = owner?.let(sessions::forOwner)
            val view = session?.view?.get() as? View
            val delegate = session?.delegate?.get()
            if (session == null) chain.proceed()
            else if (!closed && !session.cancelled && view?.isAttachedToWindow == true && delegate != null) {
                mode.enter {
                    val enhanced = edge
                    if (enhanced?.enabled == true && HookRuntime.scope(extension).active) enhanced.begin(delegate, view, session.x, session.y,
                        { contract.active.invoke(owner) == true }) { chain.proceed() }
                    else chain.proceed()
                }
            }
            else {
                if (owner != null) cancelOwner(owner)
                null // A delayed native runnable from our detached/cancelled session must not start speed-up off-screen.
            }
        }
        module.trackHook(FEATURE, contract.finish, requiresConfiguration = false).intercept { chain ->
            val owner = chain.thisObject
            val session = owner?.let(sessions::forOwner)
            if (session == null) return@intercept chain.proceed()
            val delegate = session.delegate.get()
            if (delegate != null && edge?.owns(delegate) == true) {
                edge?.finish(delegate, !session.cancelled)
                contract.pending.invoke(owner, false)
                session.cancelled = true
            }
            try {
                mode.enter {
                    if (session.cancelled) chain.proceed(arrayOf(true)) else chain.proceed()
                }
            } finally { if (owner != null) sessions.removeOwner(owner) }
        }
        for (method in listOf(contract.rebound, contract.destroyed)) {
            module.trackHook(FEATURE, method, requiresConfiguration = false).intercept { chain ->
                chain.thisObject?.let { owner ->
                    val active = sessions.forOwner(owner)?.delegate?.get()
                    if (active != null && edge?.owns(active) == true) edge?.leave()
                    cancelOwner(owner)
                }
                chain.proceed()
            }
        }
        module.trackHook(FEATURE, Activity::class.java.getDeclaredMethod("onPause"), requiresConfiguration = false).intercept { chain ->
            edge?.leave()
            cancelAll()
            chain.proceed()
        }
        module.trackHook(FEATURE, contract.touch, requiresConfiguration = false).intercept { chain ->
            if (closed || Looper.myLooper() != main.looper) return@intercept chain.proceed()
            val delegate = checkNotNull(chain.thisObject)
            val event = chain.args[1] as? MotionEvent ?: return@intercept chain.proceed()
            val owner = contract.owner.get(delegate)
            val view = contract.view.get(delegate) as? View
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                if (sessions[delegate]?.owner?.get() === owner && edge?.reenter(delegate, event) == true)
                    return@intercept true
                sessions[delegate]?.let { cancel(delegate, it) }
                if (enabled && event.pointerCount == 1 && owner != null && contract.component.isInstance(owner) &&
                    view?.isAttachedToWindow == true) {
                    sessions.begin(delegate, owner, view)?.let { session ->
                        session.x = event.rawX
                        session.y = event.rawY
                        val detach = object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(view: View) = Unit
                            override fun onViewDetachedFromWindow(view: View) {
                                if (edge?.owns(delegate) == true) edge?.leave()
                                else cancel(delegate, session)
                            }
                        }
                        view.addOnAttachStateChangeListener(detach)
                        session.cleanup = AutoCloseable { view.removeOnAttachStateChangeListener(detach) }
                    }
                }
            }
            val session = sessions[delegate] ?: return@intercept chain.proceed()
            if (owner == null || session.owner.get() !== owner || session.view.get() !== view || view?.isAttachedToWindow != true) {
                cancel(delegate, session)
                return@intercept chain.proceed()
            }
            val multiTouch = event.actionMasked == MotionEvent.ACTION_POINTER_DOWN || event.pointerCount != 1
            if (multiTouch || event.actionMasked == MotionEvent.ACTION_CANCEL) session.cancelled = true
            if (edge?.owns(delegate) == true) {
                if (session.cancelled) { cancel(delegate, session); return@intercept true }
                if (edge?.handle(delegate, event) == true) return@intercept true
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    cancel(delegate, session)
                    return@intercept true
                }
            }
            try {
                mode.enter {
                    if (multiTouch) {
                        val cancelEvent = MotionEvent.obtain(event)
                        try {
                            cancelEvent.action = MotionEvent.ACTION_CANCEL
                            contract.pending.invoke(owner, false)
                            chain.proceed(arrayOf(chain.args[0], cancelEvent))
                        } finally { cancelEvent.recycle() }
                    } else {
                        if (session.cancelled) contract.pending.invoke(owner, false)
                        chain.proceed()
                    }
                }
            } finally {
                if (multiTouch || event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
                    sessions.remove(delegate)
            }
        }
        HookRuntime.subscribe(FEATURE) { snapshot ->
            val requested = snapshot?.boolean(EDGE_KEY) == true
            val enhanced = requested && edge != null && HookRuntime.scope(extension).active
            val next = if (requested) enhanced else snapshot?.boolean(KEY) == true
            if ((!next && enabled) || enhanced != (edge?.enabled == true)) cancelAll()
            edge?.enabled = enhanced
            enabled = next
            if (snapshot != null) {
                HookRuntime.appliedConfiguration(FEATURE, snapshot, next)
                HookRuntime.detail(FEATURE, when {
                    requested && !enhanced -> "播放器调速接口不匹配，已保留原生手势"
                    enhanced -> "已接入边缘长按，实际换挡与本地倒放依赖当前播放器和完整缓存"
                    next -> "已接入原生下滑锁定手势"
                    else -> "已关闭手势扩展"
                })
            }
        }
        HookRuntime.event(FEATURE, "native edge delegate registered; advanced controls available=${edge != null}")
    }
}
