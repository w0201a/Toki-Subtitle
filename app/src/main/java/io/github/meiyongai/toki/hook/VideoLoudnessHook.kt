package io.github.meiyongai.toki.subtitle.hook

import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.hook.VideoLoudnessScope.Stereo
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.reflect.Modifier
import org.json.JSONObject

/** TikTok 47.6.3 VOD only. The native compressor and all system volume settings are untouched. */
internal object VideoLoudnessHook {
    const val KEY = "video_loudness_enabled"
    private const val FEATURE = "VideoLoudnessHook"

    fun init(module: XposedModule, loader: ClassLoader) {
        check(HdrSelectionContract.verifyPreload(checkNotNull(HookRuntime.hostContext))) {
            "Unrecognized player audio component"
        }
        val api = PlayerAudio(loader)
        val scope = VideoLoudnessScope { engine, stereo ->
            api.volume.invoke(engine, stereo.left, stereo.right)
            HookRuntime.count(FEATURE, "播放器声道增益更新")
        }
        module.trackHook(FEATURE, api.volume).intercept { chain ->
            val engine = chain.thisObject ?: return@intercept chain.proceed()
            val raw = Stereo(chain.args[0] as Float, chain.args[1] as Float)
            scope.volume(engine, raw) {
                if (it == raw) chain.proceed() else chain.proceed(arrayOf(it.left, it.right))
            }
        }
        module.trackHook(FEATURE, api.bind).intercept { chain ->
            val owner = chain.thisObject ?: return@intercept chain.proceed()
            val engine = api.engine(owner) ?: return@intercept chain.proceed()
            val args = chain.args[2] as? Map<*, *>
            val id = args?.get("group_id")?.toString()
            val previous = if (id == null) api.source(owner) else null
            val generation = scope.bind(engine, id, api.dry(owner), api.measurement(args))
            val result = chain.proceed()
            val current = api.source(owner)
            if (api.engine(owner) === engine && (id == current || (id == null && current != previous)))
                scope.prepared(engine, current, generation, api.measurement(args))
            result
        }
        module.trackHook(FEATURE, api.prepare).intercept { chain ->
            val owner = api.audioOwner(chain.thisObject) ?: return@intercept chain.proceed()
            val engine = api.engine(owner) ?: return@intercept chain.proceed()
            val args = chain.args[0] as? Map<*, *>
            val id = api.source(owner)
            val supplied = args?.get("group_id")?.toString()
            if (id != null && (supplied == null || supplied == id))
                scope.bind(engine, id, api.dry(owner), api.measurement(args))
            chain.proceed()
        }
        for (method in listOf(api.play, api.start)) module.trackHook(FEATURE, method).intercept { chain ->
            chain.thisObject?.let { engine ->
                val owner = api.engineOwner(engine)
                if (owner != null && api.engine(owner) === engine)
                    scope.playing(engine, api.source(owner))
            }
            chain.proceed()
        }
        module.trackHook(FEATURE, api.release).intercept { chain ->
            chain.thisObject?.let(scope::release)
            chain.proceed()
        }
        for (method in listOf(api.bind, api.prepare, api.hostWrite, api.play, api.start)) module.deoptimize(method)
        HookRuntime.onDispose(FEATURE) { scope.configure(false) }
        HookRuntime.subscribe(FEATURE) { snapshot ->
            scope.configure(snapshot?.boolean(KEY) == true)
            if (snapshot != null) HookRuntime.appliedConfiguration(FEATURE, snapshot)
        }
        scope.configure(ConfigClient.getBoolean(KEY))
        HookRuntime.detail(FEATURE, "按视频响度独立调整当前和预载播放器，缺少测量值时保留原声道音量")
    }

    internal fun sourceLevel(args: Map<*, *>?): Double? {
        val value = (args?.get("volume_loud_src") as? Number)?.toDouble()
        if (VideoLoudnessScope.measured(value)) return value
        val text = args?.get("header_bitrate_volume_info") as? String ?: return null
        if (text.length !in 1..16384) return null
        return try {
            JSONObject(text).optDouble("Loudness").takeIf(VideoLoudnessScope::measured)
        } catch (_: org.json.JSONException) { null }
    }
}

private class PlayerAudio(loader: ClassLoader) {
    private val player = loader.loadClass("X.04fP")
    private val owner = loader.loadClass("X.04dK")
    private val component = loader.loadClass("X.04eO")
    private val config = loader.loadClass("X.04Ov")
    private val info = loader.loadClass("X.071z")
    private val extra = loader.loadClass("X.071n")
    private val number = Float::class.javaPrimitiveType!!
    private fun field(type: Class<*>, name: String, expected: String) =
        type.getDeclaredField(name).apply {
            check(this.type.name == expected && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
    private fun method(type: Class<*>, name: String, result: Class<*>, vararg args: Class<*>) =
        type.getDeclaredMethod(name, *args).apply {
            check(returnType == result && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers))
            isAccessible = true
        }

    private val audioField = field(component.superclass!!, "LLJJIII", "X.04dG")
    private val engineField = field(player, "LJJIFFI", "X.04dI")
    private val kind = field(config, "LIZIZ", "X.03O8")
    private val configuration = method(owner, "Ye", config)
    private val getEngine = method(owner, "getPlayer", player)
    private val getSource = method(owner, "getSourceId", String::class.java)
    private val dryVolume = method(owner, "LJIJ", number)
    private val norm = method(extra, "getLoudNormInfo", info)
    private val loudness = method(info, "getLoudness", Double::class.javaPrimitiveType!!)
    val bind = method(owner, "LJJJJJ", Void.TYPE, loader.loadClass("X.071m"), String::class.java, Map::class.java)
    val prepare = method(component, "LJJIIJZLJL", Void.TYPE, Map::class.java)
    val hostWrite = method(owner, "LJLLL", Void.TYPE, number, number)
    val volume = method(player, "LIZ", Void.TYPE, number, number)
    val play = method(player, "play", Void.TYPE)
    val start = method(player, "start", Void.TYPE)
    val release = method(player, "release", Void.TYPE)

    fun engine(instance: Any): Any? {
        if (instance.javaClass != owner) return null
        val settings = configuration.invoke(instance) ?: return null
        if (!VideoLoudnessScope.vod((kind.get(settings) as? Enum<*>)?.name)) return null
        return getEngine.invoke(instance)
    }

    fun engineOwner(engine: Any) = engineField.get(engine)
    fun audioOwner(audio: Any?) = audioField.get(audio)
    fun source(instance: Any) = getSource.invoke(instance) as? String
    fun dry(instance: Any) = (dryVolume.invoke(instance) as Float).let { Stereo(it, it) }
    fun measurement(args: Map<*, *>?): Double? {
        VideoLoudnessHook.sourceLevel(args)?.let { return it }
        val metadata = args?.get("header_loud_norm_info")?.takeIf(info::isInstance)
            ?: args?.get("video_extra")?.takeIf(extra::isInstance)?.let { norm.invoke(it) }
            ?: return null
        return (loudness.invoke(metadata) as Double).takeIf(VideoLoudnessScope::measured)
    }
}
