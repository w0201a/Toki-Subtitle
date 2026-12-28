package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.R
import java.lang.ref.WeakReference

/** Single active edge hold, attached to one native delegate and one playback pass. */
internal class EdgeHoldPlayback(module: XposedModule, private val loader: ClassLoader, feature: String,
    private val cancel: (Any) -> Unit) {
    private val player = EdgeSpeedPlayer(module, loader, feature)
    private val cells = runCatching { OfflineVideoContract(loader) }.getOrNull()
    private var selected = WeakReference<Any>(null)
    private var videoId = ""
    private var delegate: Any? = null
    private var origin: View? = null
    private var gesture: EdgeHoldGesture? = null
    private var reverse: EdgeReversePlayback? = null
    private var badge: TextView? = null
    private var badgeHost: ViewGroup? = null
    private var preparing = false
    private var latched = false
    private var resume = true
    private var resumeDown = 0L
    var enabled = false

    init {
        cells?.let { contract ->
            for (method in listOf(contract.selected, contract.resumed)) {
                module.trackHook(feature, method, requiresConfiguration = false).intercept { chain ->
                    if (enabled && Looper.myLooper() == Looper.getMainLooper()) {
                        val cell = chain.thisObject
                        val id = cell?.let { runCatching { contract.read(it)?.id }.getOrNull() }.orEmpty()
                        if (cell !== selected.get() || id != videoId) {
                            leave()
                            selected = WeakReference(cell)
                            videoId = id
                        }
                    }
                    chain.proceed()
                }
            }
            for (method in contract.released) {
                module.trackHook(feature, method, requiresConfiguration = false).intercept { chain ->
                    if (enabled && chain.thisObject === selected.get() && Looper.myLooper() == Looper.getMainLooper()) {
                        leave()
                        selected.clear()
                        videoId = ""
                    }
                    chain.proceed()
                }
            }
        }
    }

    fun leave() {
        resume = false
        delegate?.let(cancel)
    }

    fun begin(owner: Any, view: View, x: Float, y: Float, active: () -> Boolean, action: () -> Any?): Any? {
        if (!enabled) return action()
        delegate?.takeIf { it !== owner }?.let(cancel)
        val result = player.begin(action)
        if (!active() || !player.current()) {
            player.clear()
            if (active()) HostSettingsEntry.showMessage(R.string.edge_hold_no_rate)
            return result
        }
        delegate = owner
        origin = view
        resume = true
        val density = view.resources.displayMetrics.density
        val step = maxOf(36f * density, ViewConfiguration.get(view.context).scaledTouchSlop * 3f)
        gesture = EdgeHoldGesture(x, y, SystemClock.uptimeMillis(), step)
        if (!player.speed(2f)) HostSettingsEntry.showMessage(R.string.edge_hold_no_rate)
        feedback()
        return result
    }

    fun owns(owner: Any) = delegate === owner && gesture != null

    /** While locked, a new edge contact can unlock without starting another native long-press timer. */
    fun reenter(owner: Any, event: MotionEvent): Boolean {
        val old = gesture ?: return false
        val view = origin ?: return false
        if (!owns(owner) || !latched || !old.locked || !player.current() || event.pointerCount != 1) return false
        val bounds = Rect()
        if (!view.getGlobalVisibleRect(bounds)) return false
        val edge = view.resources.displayMetrics.density * 80f
        if (event.rawX - bounds.left > edge && bounds.right - event.rawX > edge) return false
        val step = maxOf(36f * view.resources.displayMetrics.density, ViewConfiguration.get(view.context).scaledTouchSlop * 3f)
        gesture = EdgeHoldGesture(event.rawX, event.rawY, event.eventTime, step, old.speed, true, old.reversed)
        resumeDown = event.downTime
        latched = false
        return true
    }

    fun handle(owner: Any, event: MotionEvent): Boolean {
        if (!owns(owner)) return false
        val state = gesture ?: return false
        if (!player.current()) { leave(); return false }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (resumeDown != 0L && event.eventTime - resumeDown < ViewConfiguration.getLongPressTimeout()) return true
                when (state.move(event.rawX, event.rawY, event.eventTime)) {
                    EdgeHoldGesture.Change.RATE -> {
                        val backwards = reverse
                        if (backwards != null) backwards.speed(state.speed)
                        else if (!player.speed(state.speed)) {
                            HostSettingsEntry.showMessage(R.string.edge_hold_no_rate)
                            cancel(owner)
                            return true
                        }
                    }
                    EdgeHoldGesture.Change.REVERSE -> startReverse(state)
                    EdgeHoldGesture.Change.NONE -> return true
                    EdgeHoldGesture.Change.LOCK -> Unit
                }
                feedback()
                return true
            }
            MotionEvent.ACTION_UP -> {
                // Keep the same native speed pass alive while locked. On unlock the existing
                // cancellation path withdraws native pending state and restores its own starting rate.
                if (state.locked) {
                    latched = true
                    resumeDown = 0L
                    feedback()
                    return true
                }
                return false
            }
        }
        return false
    }

    private fun startReverse(state: EdgeHoldGesture) {
        val cell = selected.get()
        val model = if (cell == null) null else runCatching { cells?.read(cell) }.getOrNull()
        val surface = origin
        val control = player.transport()
        val root = cell?.let { runCatching { cells?.rootView?.invoke(it) as? View }.getOrNull() }
        if (cell == null || model == null || model.id != videoId || surface == null || control == null || root == null ||
            !OfflineNativeHoldContract.belongs(surface, root, model.view, surface.rootView) ||
            !runCatching { control.playing() && control.positionMs() >= 100 }.getOrDefault(false)) {
            state.rejectReverse()
            HostSettingsEntry.showMessage(R.string.edge_hold_unavailable)
            return
        }
        preparing = true
        reverse = EdgeReversePlayback(loader, model, control, {
            selected.get() === cell && videoId == model.id && player.current() && surface.isAttachedToWindow &&
                surface.rootView === model.view.rootView && runCatching { cells?.read(cell)?.id == model.id }.getOrDefault(false)
        }, { preparing = false; feedback() }) { complete ->
            if (!complete) {
                gesture?.rejectReverse()
                HostSettingsEntry.showMessage(R.string.edge_hold_unavailable)
            }
            delegate?.let(cancel)
        }.also { it.start(state.speed) }
    }

    fun finish(owner: Any, commit: Boolean) {
        if (!owns(owner)) return
        val backwards = reverse
        reverse = null
        preparing = false
        val ended = gesture
        gesture = null
        delegate = null
        latched = false
        resumeDown = 0L
        badge?.let { badgeHost?.overlay?.remove(it) }
        badge = null
        badgeHost = null
        origin = null
        try { backwards?.close(resume, commit && ended?.reversed == true) } finally { player.clear() }
    }

    private fun feedback() {
        val state = gesture ?: return
        val view = origin ?: return
        val host = view.rootView as? ViewGroup ?: return
        val activity = HostSettingsEntry.activeActivities().firstOrNull { it.window.decorView === host }
        val context = activity?.let { runCatching { HostSettingsEntry.localizedContext(it) }.getOrNull() }
        val density = view.resources.displayMetrics.density
        val label = badge ?: TextView(view.context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            val h = (18 * density).toInt()
            setPadding(h, h / 2, h, h / 2)
            background = GradientDrawable().apply { setColor(0xD6222730.toInt()); cornerRadius = 20 * density }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            host.overlay.add(this)
            badgeHost = host
            badge = this
        }
        label.text = buildString {
            if (preparing) append(context?.getString(R.string.edge_hold_preparing) ?: "…").append("  ")
            else if (state.reversed) append(context?.getString(R.string.edge_hold_reverse) ?: "◀◀").append("  ")
            append(PlaybackSpeedHook.formatSpeedText(state.speed)).append("×")
            if (state.locked) append("  ·  ").append(context?.getString(R.string.edge_hold_locked) ?: "🔒")
        }
        label.measure(View.MeasureSpec.makeMeasureSpec(host.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(host.height, View.MeasureSpec.AT_MOST))
        val left = (host.width - label.measuredWidth) / 2
        val top = (host.height * .14f).toInt()
        label.layout(left, top, left + label.measuredWidth, top + label.measuredHeight)
    }
}
