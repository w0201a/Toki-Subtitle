package io.github.meiyongai.toki.subtitle.hook

import android.os.Looper
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Observe only calls made by the host in the confirmed native begin callback. No global rate override. */
internal class EdgeSpeedPlayer(module: XposedModule, loader: ClassLoader, feature: String) {
    private var observing = false
    private var controller: Any? = null
    private var manager: Any? = null
    private var getManager: Method? = null
    private var setSpeed: Method? = null
    private var engine: Any? = null

    init {
        val type = loader.loadClass("com.ss.android.ugc.aweme.feed.controller.PlayerController")
        val getter = type.getDeclaredMethod("getPlayerManager").apply { isAccessible = true }
        val name = if (HostSymbols.available(HostSymbol.PLAYER_CONTROLLER) &&
            HostSymbols.available(HostSymbol.PLAYER_MANAGER) &&
            HostSymbols.name(HostSymbol.PLAYER_MANAGER) == getter.returnType.name) {
            HostSymbols.member(HostSymbol.PLAYER_CONTROLLER, "setSpeed")
        } else when (getter.returnType.name) {
            // Paired controller and manager contracts from the shipped host profiles.
            "X.037l", "X.0MQd" -> "LIZLLL"
            "X.037s" -> "LJJIJLIJ"
            "X.0MDj" -> "setSpeed"
            else -> "setSpeed"
        }
        val method = HoldSpeedContract.instanceMethod(type, name, Void.TYPE, Float::class.javaPrimitiveType!!)
        val managerMethod = getter.returnType.getMethod(name, Float::class.javaPrimitiveType!!)
        check(getter.returnType.isInterface && managerMethod.returnType == Void.TYPE && !Modifier.isStatic(managerMethod.modifiers))
        module.trackHook(feature, method, requiresConfiguration = false).intercept { chain ->
            val caller = chain.thisObject
            if (observing && Looper.myLooper() == Looper.getMainLooper() && caller != null &&
                (chain.args[0] as? Float) in listOf(1.5f, 2f, 3f)) {
                val linked = runCatching { getter.invoke(caller) }.getOrNull()
                if (linked != null) {
                    controller = caller
                    manager = linked
                    getManager = getter
                    setSpeed = method
                }
            }
            chain.proceed()
        }
        // Some managers forward to a named engine. Only accept it within this same synchronous gesture.
        val observers = linkedSetOf<Method>()
        for (className in listOf("com.ss.ttvideoengine.TTVideoEngine", "com.ss.ttm.player.MediaPlayer",
            "com.ss.ttm.player.TTPlayerClient", "com.ss.ttm.player.TTPlayer")) {
            val candidate = runCatching { Class.forName(className, false, loader) }.getOrNull() ?: continue
            for (entry in candidate.declaredMethods) {
                if (entry.name !in setOf("setPlaybackParams", "setPlaybackSpeed", "setPlaySpeed", "setSpeed") ||
                    entry.parameterCount != 1 || Modifier.isAbstract(entry.modifiers) || Modifier.isStatic(entry.modifiers) ||
                    entry.parameterTypes[0].name !in setOf("float", "android.media.PlaybackParams", "com.ss.ttm.player.PlaybackParams")) continue
                if (observers.add(entry)) module.trackHook(feature, entry, requiresConfiguration = false).intercept { chain ->
                    if (observing && Looper.myLooper() == Looper.getMainLooper() && controller != null &&
                        runCatching { EdgePlaybackTarget.resolve(chain.thisObject) }.getOrNull() != null) engine = chain.thisObject
                    chain.proceed()
                }
            }
        }
    }

    fun begin(action: () -> Any?): Any? {
        clear()
        observing = true
        return try { action() } finally { observing = false }
    }
    fun current(): Boolean = controller != null && manager != null &&
        runCatching { getManager?.invoke(controller) === manager }.getOrDefault(false)
    fun speed(rate: Float): Boolean {
        if (!current() || rate !in listOf(1.5f, 2f, 3f)) return false
        return runCatching { checkNotNull(setSpeed).invoke(controller, rate) }.isSuccess
    }
    fun transport(): EdgePlaybackTarget? = if (!current()) null else
        runCatching { EdgePlaybackTarget.resolve(engine) ?: EdgePlaybackTarget.resolve(manager) ?: EdgePlaybackTarget.resolve(controller) }.getOrNull()
    fun clear() {
        controller = null
        manager = null
        getManager = null
        setSpeed = null
        engine = null
    }
}
