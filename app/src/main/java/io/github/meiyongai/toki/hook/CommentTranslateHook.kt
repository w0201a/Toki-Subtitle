package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import java.lang.reflect.Modifier

/** 使用原生评论批量翻译入口，保留原方法执行和宿主状态流。 */
object CommentTranslateHook {
    const val KEY_COMMENT_TRANSLATE_ENABLED = "comment_translate_enabled"
    fun refreshConfig(context: Context) = Unit

    fun init(module: XposedModule, loader: ClassLoader) {
        HookRuntime.install("CommentTranslationGate") {
        val methods = ExtensionSymbols.commentGate(loader) ?: HostSymbols.resolve(loader, HostSymbol.COMMENT_TRANSLATION).declaredMethods.filter {
            Modifier.isStatic(it.modifiers) && it.returnType == Boolean::class.javaPrimitiveType &&
                (it.parameterCount == 0 || it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)))
        }
        check(methods.size >= 2 && methods.any { it.parameterCount == 0 }) {
            "Comment translation gate contract changed"
        }
        methods.forEach { method ->
            check(Modifier.isStatic(method.modifiers) && method.returnType == Boolean::class.javaPrimitiveType)
            module.trackHook("CommentTranslationGate", method).intercept { chain ->
                val original = chain.proceed() as Boolean
                original || ConfigClient.getBoolean(KEY_COMMENT_TRANSLATE_ENABLED)
            }
        }
        }
        val automatic = CommentAutomaticState(loader)
        installRequestPolicy(module, loader, automatic)
        installResponseTranslation(module, loader, automatic)
        CommentPollTranslation.install(module, loader, automatic)
    }
    internal fun requestEnabled(original: Boolean, enabled: Boolean?, remote: Boolean): Boolean =
        original || (enabled == true && remote)

    private fun installRequestPolicy(module: XposedModule, loader: ClassLoader, automatic: CommentAutomaticState) = HookRuntime.install("CommentRequestTranslation") {
        val app = checkNotNull(HookRuntime.hostContext)
        check(CommentPageCodeGate.verify(app)) { "Unverified native comment request policy" }
        // 47.6.3: the old gate only enables the feature. This second policy also requires
        // a native preference and a play-count threshold before setting need_translation.
        val policy = loader.loadClass("X.0F3W")
        val aweme = loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme")
        val request = policy.getDeclaredMethod("LIZLLL", aweme).apply {
            check(Modifier.isStatic(modifiers) && returnType == Boolean::class.javaPrimitiveType)
        }
        module.trackHook("CommentRequestTranslation", request).intercept { chain ->
            val original = chain.proceed() as Boolean
            val enabled = automatic.enabled()
            requestEnabled(original, enabled, enabled == true && TranslationNetworkPolicy.capture().permitsNetwork())
        }
        HookRuntime.event("CommentRequestTranslation", "verified need_translation policy; native automatic setting and exclusions retained")
    }

    private fun installResponseTranslation(module: XposedModule, loader: ClassLoader, automatic: CommentAutomaticState) = HookRuntime.install("CommentResponseTranslation") {
        val app = checkNotNull(HookRuntime.hostContext)
        check(CommentPageCodeGate.verify(app))
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val list = loader.loadClass("com.ss.android.ugc.aweme.comment.model.CommentItemList")
        val getItems = list.getMethod("getItems").apply { check(returnType == List::class.java) }
        val comment = loader.loadClass("com.ss.android.ugc.aweme.comment.model.Comment")
        val id = comment.getMethod("getCid")
        val videoId = comment.getMethod("getAwemeId")
        val text = comment.getMethod("getText")
        val original = comment.getMethod("getOriginalText")
        val translated = comment.getMethod("getTranslatedText")
        val language = comment.getMethod("getTranslatedTextLanguage")
        val children = comment.getMethod("getReplyComments")
        val variant = comment.getMethod("getTranslationVariant")
        val extra = comment.getMethod("getTranslatedTextExtra")
        val facade = loader.adaptiveClass("X.03hV")
        val service = facade.adaptiveDeclaredField("LIZIZ")
        val target = facade.adaptiveDeclaredMethod("LLILLIZIL")
        val cache = facade.getMethod("LJJLIIIJJIZ")
        val write = loader.loadClass("X.0FTv").getMethod("LIZIZ", comment, String::class.java, String::class.java, List::class.java)
        val reader = HostOfflineComments(loader)
        val owner = "CommentResponseTranslation"
        val registration = HookRuntime.scope(owner)
        // Scope cell-specific failures independently. Verified page collection remains usable
        // even if an optional renderer or holder is missing.
        var cells: CommentCellContract? = null
        val host = object : CommentTranslationSession.Host {
            override fun enabled(): Boolean? = if (registration.active) automatic.enabled() else false

            override fun scope(): CommentTranslationSession.Scope? {
                if (!TranslationNetworkPolicy.capture().permitsNetwork()) return null
                val selected = CommentTranslationKey.normalizedTarget(target.invoke(service.get(null)) as? String ?: "") ?: return null
                return CommentTranslationSession.Scope(reader.translationAccount(app), selected, OfflinePlaybackContext.state.revision)
            }

            override fun model(cell: Any): Any? = cells?.model(cell)
            override fun bodyReady(cell: Any) = cells?.bodyReady(cell) == true
            override fun showing(cell: Any, text: String) = cells?.showing(cell, text) == true
            override fun markTranslated(cell: Any, text: String?) { cells?.markTranslated(cell, text) }
            override fun markOriginal(cell: Any, source: String) { cells?.markOriginal(cell, source) }
            override fun showSource(cell: Any, model: Any, previous: String, source: String) =
                cells?.showSource(cell, model, previous, source) == true
            override fun video(cell: Any): String? = cells?.video(cell)
            override fun read(model: Any): CommentTranslationSession.Content? {
                if (!comment.isInstance(model)) return null
                return CommentTranslationSession.Content(id.invoke(model) as? String ?: return null,
                    videoId.invoke(model) as? String ?: "",
                    OfflineCommentData.original(original.invoke(model) as? String, text.invoke(model) as? String))
            }

            override fun existing(model: Any, target: String): String? {
                val value = translated.invoke(model) as? String ?: return null
                return value.takeIf { it.isNotBlank() && it.length <= 80000 &&
                    CommentTranslationKey.normalizedTarget(language.invoke(model) as? String ?: "") == target }
            }

            override fun replies(model: Any) = if (comment.isInstance(model)) children.invoke(model) as? List<*> else null
            override fun render(cell: Any, model: Any, previous: String?, text: String?): Boolean {
                val rendered = cells?.render(cell, model, previous, text) == true
                if (rendered) HookRuntime.count(owner, if (text == null) "original restored" else "bound comment rendered")
                return rendered
            }

            override fun save(model: Any, row: CommentTranslationSession.Content, target: String, text: String) {
                // 47.6.3 ignores writes to an occupied native cache slot. A segment
                // preview must never claim that slot or enter the offline store.
                if (row.source == text) return
                write.invoke(cache.invoke(service.get(null)), model, text, variant.invoke(model), extra.invoke(model))
                val saved = OfflineCommentData.Row(row.id, "", "", "", row.source, text, target, 0, 0)
                val snapshot = OfflineCommentData.Snapshot(reader.account(app), row.video, System.currentTimeMillis(),
                    listOf(saved), 1, false, false)
                CommentTranslationStore.save(app, snapshot, saved, target, text) { }
                HookRuntime.count(owner, "response comment translated")
            }

            override fun failed(error: Throwable) {
                HookRuntime.count(owner, "comment update unavailable " + error.javaClass.simpleName)
            }
        }
        val session = CommentTranslationSession(host, NativeSubtitleTranslator.transport(loader),
            { action, delay -> main.postDelayed(action, delay); Unit }, { main.removeCallbacks(it) },
            allowParallel = DownloadParallelism::current)
        fun onMain(action: () -> Unit) {
            if (android.os.Looper.myLooper() == main.looper) action() else main.post { action() }
        }
        val observer = automatic.Observer { session.configurationChanged() }
        HookRuntime.onDispose(owner) { onMain { observer.close(); session.close() } }
        HookRuntime.subscribe(owner) { onMain { session.configurationChanged() } }
        module.trackHook(owner, getItems, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            if (result is List<*> && result.isNotEmpty() && host.enabled() != false) {
                try {
                    val rows = result.take(CommentTranslationSession.MAX_PAGE)
                    onMain { session.response(rows) }
                } catch (error: RuntimeException) { host.failed(error) }
            }
            result
        }
        module.deoptimize(getItems)
        // X.0F3W also writes an original fallback when a page has no translated text.
        // Do not mistake those initialization writes for a user's per-comment choice.
        val choiceOwner = "CommentTranslationChoice"
        HookRuntime.dependent(owner, choiceOwner)
        HookRuntime.install(choiceOwner) {
            val mode = loader.loadClass("X.03d5")
            val update = loader.loadClass("X.03cx").getDeclaredMethod("LJIL", String::class.java,
                mode, Boolean::class.javaPrimitiveType, String::class.java)
            val initial = loader.loadClass("X.0F3W").getDeclaredMethod("LJIIIIZZ", comment,
                loader.loadClass("com.ss.android.ugc.aweme.feed.model.Aweme"))
            check(mode.isEnum && update.returnType == Void.TYPE && initial.returnType == Void.TYPE)
            val loading = ThreadLocal<Boolean>()
            module.trackHook(choiceOwner, initial, requiresConfiguration = false).intercept { chain ->
                val previous = loading.get()
                loading.set(true)
                try { chain.proceed() } finally {
                    if (previous == null) loading.remove() else loading.set(previous)
                }
            }
            module.trackHook(choiceOwner, update, requiresConfiguration = false).intercept { chain ->
                val cid = chain.args[0] as? String
                val choice = originalChoice((chain.args[1] as? Enum<*>)?.name)
                val result = chain.proceed()
                if (loading.get() != true && !cid.isNullOrBlank() && choice != null) {
                    onMain { session.chooseOriginal(cid, choice) }
                }
                result
            }
            module.deoptimize(initial)
            module.deoptimize(update)
        }
        val bindingOwner = "CommentRowTranslation"
        HookRuntime.dependent(owner, bindingOwner)
        HookRuntime.install(bindingOwner) {
            val contract = CommentCellContract(loader, comment, session::toggle)
            HookRuntime.onDispose(bindingOwner) { onMain { contract.clearMarkers(); cells = null } }
            for (method in contract.bindings) {
                module.trackHook(bindingOwner, method, requiresConfiguration = false).intercept { chain ->
                    if (android.os.Looper.myLooper() == main.looper) chain.thisObject?.let(session::beforeBind)
                    val result = chain.proceed()
                    chain.thisObject?.let { cell -> onMain { observer.bind(cell); session.bind(cell) } }
                    result
                }
                module.deoptimize(method)
            }
            module.trackHook(bindingOwner, contract.unbind, requiresConfiguration = false).intercept { chain ->
                chain.thisObject?.let { cell -> onMain { observer.unbind(cell); session.unbind(cell) } }
                chain.proceed()
            }
            module.deoptimize(contract.unbind)
            cells = contract
        }
    }

    internal fun originalChoice(mode: String?): Boolean? = when {
        mode == "OVERRIDE_TO_ORIGINAL" -> true
        mode?.startsWith("OVERRIDE_TO_TRANSLAT") == true -> false
        else -> null
    }
}
