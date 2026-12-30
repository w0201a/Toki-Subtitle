package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import java.util.WeakHashMap

/** A single multiplier per rendered branch. View.alpha and visibility belong to the host. */
internal class LayoutOpacityGate : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private data class Target(val group: LayoutGroup, val element: LayoutElement?)
    private data class Applied(var native: Float, var factor: Float)
    private val targets = WeakHashMap<View, MutableMap<String, Target>>()
    private val applied = WeakHashMap<View, Applied>()
    private var plan = LayoutOpacityPlan()
    private val getter = View::class.java.getMethod("getTransitionAlpha")
    val setter = View::class.java.getMethod("setTransitionAlpha", Float::class.javaPrimitiveType)
    private var applying = false
    private val starts = WeakHashMap<View, Long>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var posted = false
    private val tick = Runnable { advance() }

    @Synchronized private fun advance() {
        posted = false
        refresh()
    }

    @Synchronized fun reveal(window: View? = null) {
        if (plan.fadeSeconds.isEmpty()) return
        var changed = false
        for ((v, rules) in targets) {
            if (v.isAttachedToWindow && (window == null || v.rootView === window) &&
                rules.values.any { it.element in plan.fadeSeconds }) {
                starts.remove(v)
                changed = true
            }
        }
        if (changed) refresh()
    }

    @Synchronized fun bind(view: View, group: LayoutGroup?, element: LayoutElement? = null, owner: String = "layout") {
        if (group == null) {
            remove(view, owner)
        } else {
            val rules = targets.getOrPut(view) {
                view.addOnAttachStateChangeListener(this)
                view.addOnLayoutChangeListener(this)
                linkedMapOf()
            }
            val next = Target(group, element)
            if (rules.put(owner, next) != next) starts.remove(view)
        }
        refresh()
    }

    private fun remove(view: View, owner: String) {
        val rules = targets[view] ?: return
        if (rules.remove(owner) != null) starts.remove(view)
        if (rules.isEmpty()) {
            targets.remove(view)
            view.removeOnAttachStateChangeListener(this)
            view.removeOnLayoutChangeListener(this)
        }
    }

    @Synchronized fun release(owner: String) {
        targets.keys.toList().forEach { remove(it, owner) }
        refresh()
    }

    fun configure(values: Map<LayoutGroup, Float>) = configure(LayoutOpacityPlan(values))
    @Synchronized fun configure(values: LayoutOpacityPlan) {
        if (plan == values) return
        starts.clear()
        plan = values
        refresh()
    }

    @Synchronized fun alpha(view: View, requested: Float): Float {
        if (applying) return requested
        val entry = applied[view] ?: return requested
        entry.native = requested
        return requested * entry.factor
    }

    @Synchronized override fun onViewAttachedToWindow(view: View) { starts.remove(view); refresh() }
    @Synchronized override fun onViewDetachedFromWindow(view: View) { starts.remove(view); refresh() }
    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
        if (l != ol || t != ot || r != or || b != ob) refresh()
    }

    @Synchronized fun close() {
        targets.keys.toList().forEach {
            it.removeOnAttachStateChangeListener(this)
            it.removeOnLayoutChangeListener(this)
        }
        targets.clear()
        starts.clear()
        refresh()
    }

    @Synchronized private fun refresh() {
        if (applying) return
        if (posted) { main.removeCallbacks(tick); posted = false }
        if (applied.isEmpty() && plan.items.isEmpty() && plan.groups.values.all { it == 1f }) return
        val now = if (plan.fadeSeconds.isEmpty()) 0L else SystemClock.uptimeMillis()
        var animating = false
        val requested = targets.mapValues { (view, rules) ->
            // An inspected anchor is more specific than a generic template root.
            val target = rules.values.firstOrNull { it.element in TemplateAnchorPolicy.controls } ?: rules.values.last()
            val minimum = plan.factor(target.group, target.element)
            if (minimum == 1f || target.element !in plan.fadeSeconds || !view.isAttachedToWindow || !view.isShown) {
                starts.remove(view)
                minimum
            } else {
                val elapsed = now - starts.getOrPut(view) { now }
                val factor = plan.faded(minimum, target.element, elapsed)
                if (factor > minimum) animating = true
                factor
            }
        }
        if (animating) posted = main.postDelayed(tick, 32L)
        val factors = LayoutOpacityPlan.distribute(requested, { it.parent as? View }, { view ->
            if (view is ViewGroup) List(view.childCount) { view.getChildAt(it) } else emptyList()
        })
        for (view in applied.keys.toList()) {
            if (view !in factors) applied.remove(view)?.let { write(view, it.native) }
        }
        for ((view, factor) in factors) {
            if (view is android.view.SurfaceView || view is android.view.TextureView) continue
            val entry = applied.getOrPut(view) { Applied(getter.invoke(view) as Float, factor) }
            entry.factor = factor
            write(view, entry.native * factor)
        }
    }

    private fun write(view: View, alpha: Float) {
        if (getter.invoke(view) as Float == alpha) return
        applying = true
        try { setter.invoke(view, alpha) } finally { applying = false }
    }
}

/** Independent feature installs must not stack transition multipliers or depend on navigation discovery. */
internal object HostLayoutOpacity {
    private var gate: LayoutOpacityGate? = null
    private val users = mutableSetOf<String>()
    private var handle: XposedInterface.HookHandle? = null
    private var interaction: XposedInterface.HookHandle? = null
    private var selection: XposedInterface.HookHandle? = null

    @Synchronized fun acquire(module: XposedModule, owner: String): LayoutOpacityGate? {
        if (android.os.Build.VERSION.SDK_INT < 29) return null
        val current = gate ?: LayoutOpacityGate().also { created ->
            handle = module.hook(created.setter).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept { chain ->
                    val requested = chain.args[0] as Float
                    val effective = created.alpha(chain.thisObject as View, requested)
                    if (effective == requested) chain.proceed() else chain.proceed(arrayOf(effective))
                }
            gate = created
        }
        check(users.add(owner))
        HookRuntime.onDispose(owner) {
            synchronized(this) {
                current.release(owner)
                users.remove(owner)
                if (users.isEmpty()) {
                    current.close()
                    interaction?.unhook()
                    interaction = null
                    selection?.unhook()
                    selection = null
                    handle?.unhook()
                    handle = null
                    gate = null
                }
            }
        }
        HookRuntime.subscribe(owner) { snapshot ->
            val plan = LayoutOpacityPlan.from(snapshot)
            current.configure(plan)
            synchronized(this) {
                if (current !== gate) return@synchronized
                if (plan.fadeSeconds.isEmpty()) {
                    interaction?.unhook()
                    interaction = null
                    selection?.unhook()
                    selection = null
                } else if (interaction == null) {
                    val touch = Activity::class.java.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
                    interaction = module.hook(touch).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                        .intercept { chain ->
                            val event = chain.args[0] as MotionEvent
                            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP)
                                current.reveal((chain.thisObject as Activity).window.decorView)
                            chain.proceed()
                        }
                    val selected = runCatching {
                        HookRuntime.hostContext?.classLoader?.loadClass("com.ss.android.ugc.aweme.feed.adapter.VideoViewCell")
                            ?.getMethod("onPageSelected", Int::class.javaPrimitiveType)
                    }.getOrNull()
                    if (selected != null) selection = module.hook(selected)
                        .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept { chain ->
                            val result = chain.proceed()
                            if (Looper.myLooper() == Looper.getMainLooper()) current.reveal()
                            result
                        }
                }
            }
        }
        return current
    }
}
