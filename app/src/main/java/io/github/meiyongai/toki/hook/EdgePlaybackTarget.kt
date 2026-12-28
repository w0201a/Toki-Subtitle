package io.github.meiyongai.toki.subtitle.hook

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** A transport is usable only if it exposes the complete, synchronous local playback contract. */
internal class EdgePlaybackTarget private constructor(
    private val instance: Any, private val playing: Method, private val pause: Method,
    private val resume: Method, private val position: Method, private val duration: Method,
    private val seek: Method
) {
    fun positionMs() = (position.invoke(instance) as Number).toLong()
    fun durationMs() = (duration.invoke(instance) as Number).toLong()
    fun playing() = playing.invoke(instance) == true
    fun pause() { pause.invoke(instance) }
    fun resume() { resume.invoke(instance) }
    fun seek(ms: Long) {
        require(ms in 0..Int.MAX_VALUE.toLong())
        if (seek.parameterTypes.single() == Long::class.javaPrimitiveType) seek.invoke(instance, ms)
        else seek.invoke(instance, ms.toInt())
    }
    companion object {
        fun resolve(value: Any?): EdgePlaybackTarget? {
            val type = value?.javaClass ?: return null
            fun method(name: String, vararg args: Class<*>): Method? = try {
                type.getMethod(name, *args).takeIf { !Modifier.isStatic(it.modifiers) }?.apply { isAccessible = true }
            } catch (_: ReflectiveOperationException) { null }
            fun time(name: String): Method? = method(name)?.takeIf {
                it.returnType == Int::class.javaPrimitiveType || it.returnType == Long::class.javaPrimitiveType
            }
            fun command(name: String) = method(name)?.takeIf { it.returnType == Void.TYPE }
            val playing = method("isPlaying")?.takeIf { it.returnType == Boolean::class.javaPrimitiveType } ?: return null
            val pause = command("pause") ?: return null
            val resume = command("start") ?: command("play") ?: command("resume") ?: return null
            val position = time("getCurrentPosition") ?: time("getCurrentPlaybackTime") ?: return null
            val duration = time("getDuration") ?: return null
            val seek = method("seekTo", Long::class.javaPrimitiveType!!) ?: method("seekTo", Int::class.javaPrimitiveType!!) ?: return null
            if (seek.returnType != Void.TYPE) return null
            return EdgePlaybackTarget(value, playing, pause, resume, position, duration, seek)
        }
    }
}
