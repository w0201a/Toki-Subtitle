package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import io.github.meiyongai.toki.subtitle.hook.OfflineCommentDownloadProgress.Coverage
import android.os.Handler
import android.os.Looper
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.provider.ConfigClient
import io.github.meiyongai.toki.subtitle.model.OfflineCommentPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/** Download-owned background companions. Ingestion, comment pages and subtitle-channel translation never block each other. */
internal object OfflineCommentDownloadHook {
    private class IncompleteCoverage : IllegalStateException()
    private const val FEATURE = "OfflineCommentDownloadHook"
    const val KEY = "offline_comment_download_cache"
    const val BACKFILL = "offline_comment_backfill_active"
    const val PASSIVE = "offline_comment_backfill_passive"
    private var enqueueVisible: ((Any) -> Unit)? = null
    private val progress = AtomicReference<Bundle?>()
    private fun publishedStatus(): Bundle? = when (CommentCoreRollout.selection()) {
        true -> CommentEngine.statusSnapshot()
        false -> progress.get()?.let(::Bundle)
        null -> null
    }

    fun publishedEngine(): String? = publishedStatus()?.getString("storage")
    fun publishedProgress(): Bundle? = publishedStatus()
    @Volatile private var rescan: (() -> Unit)? = null
    fun onOfflineSheet() { if (CommentCoreRollout.selection() == true) CommentEngine.rescan() else rescan?.invoke() }

    fun statusSnapshot(): Bundle? {
        val report = publishedStatus() ?: return null
        if (report.getString("storage") != "legacy-v1") return report
        // Workers stop publishing when offline. A manual refresh must still reflect current access.
        val settings = ConfigClient.effectiveSnapshotOrNull()
        val enabled = settings?.boolean(KEY) == true
        if (settings != null) report.putBoolean("cacheEnabled", enabled)
        report.putBoolean("network", enabled && TranslationNetworkPolicy.hasValidatedInternet())
        return report
    }
    fun refresh(model: Any) { if (CommentCoreRollout.enabled()) CommentEngine.offer(model) else enqueueVisible?.invoke(model) }
    fun passive(model: Any) { if (ConfigClient.isReady && ConfigClient.getBoolean(PASSIVE)) refresh(model) }
    private fun prefs(context: Context) = context.getSharedPreferences("toki_offline_comment_jobs_v1", Context.MODE_PRIVATE)
    fun networkAllowed(): Boolean = CommentNetworkAccess.current().background
    fun capture() = LocalOnlyRequest { networkAllowed() }
    fun init(module: XposedModule, loader: ClassLoader) {
        if (CommentCoreRollout.enabled()) CommentEngine.install(module, loader) else initLegacy(module, loader)
        HookRuntime.onDispose(FEATURE) { rescan = null }
        OfflineCommentProgressUi.install(module, loader)
    }
    /** Active whenever the process has not opted in to the v3 engine. */
    private fun initLegacy(module: XposedModule, loader: ClassLoader) {
        val app = checkNotNull(HookRuntime.hostContext); val main = Handler(Looper.getMainLooper())
        fun worker(name: String) = Executors.newSingleThreadExecutor { task -> Thread(task, name).apply { isDaemon = true } }
        val pools = OfflineCommentWorkPlan.Lane.values().associateWith { OfflineCommentWorkPlan.Workers(it, DownloadParallelism::current) }
        val indexWorker = worker("toki-comment-index")
        val sourceWorker = worker("toki-comment-pages")
        val translationWorker = worker("toki-comment-translations")
        val mediaWorker = worker("toki-comment-media")
        val reader = HostOfflineComments(loader); val network = HostCommentPageNetwork(loader); val replies = HostCommentReplyNetwork(loader)
        data class IngressModel(val model: Any, val generation: Long, val fromScan: Boolean = false)
        val ingressGeneration = AtomicLong(0L)
        val registrationRetryAt = AtomicLong(0L)
        val jobs = OfflineCommentJobStore(prefs(app)); val ingress = OfflineCommentIngress<IngressModel>()
        val aweme = Class.forName("com.ss.android.ugc.aweme.feed.model.Aweme", false, loader)
        val id = aweme.getMethod("getAid")
        val list = OfflineCommentBackfill.library(loader)
        val completion = Class.forName("X.0rF7", false, loader).getDeclaredMethod("LIZ", aweme, String::class.java).apply {
            check(Modifier.isStatic(modifiers) && returnType == Void.TYPE); isAccessible = true
        }
        val transport by lazy { NativeSubtitleTranslator.transport(loader, ::capture) }
        val facade by lazy { loader.adaptiveClass("X.03hV") }; val service by lazy { facade.adaptiveDeclaredField("LIZIZ") }
        val language by lazy { facade.adaptiveDeclaredMethod("LLILLIZIL") }
        fun cacheLimit(account: String? = null, video: String? = null): Int {
            val fallback = OfflineCommentPreferences.limit(ConfigClient.getString(OfflineCommentPreferences.LIMIT))
            return if (account == null || video == null) fallback else OfflineCommentLimitOverrides.configured(app, account, video)
        }
        fun quotas(account: String, video: String) = OfflineCommentLimitOverrides.quotas(app, account, video)
        fun target(): String = CommentTranslationKey.normalizedTarget(language.invoke(service.get(null)) as String)
            ?: error("Translation target unavailable")
        val closedFlag = AtomicBoolean(false); val readyFlag = AtomicBoolean(false)
        val draining = AtomicBoolean(false)
        lateinit var backfill: OfflineCommentBackfill
        val fetching = AtomicBoolean(false); val translating = AtomicBoolean(false); val cachingMedia = AtomicBoolean(false)
        val failureRuns = OfflineCommentWorkPlan.Lane.entries.associateWith { AtomicInteger(0) }
        val cooldowns = OfflineCommentWorkPlan.Lane.entries.associateWith { AtomicLong(0L) }
        val lastFailure = AtomicReference("")
        // Scheduling metadata is transient. A durable write per attempt used
        // to serialize all source, media and translation admissions before a
        // request could even start. Page/retry/epoch data remains synchronous.
        val turns = OfflineCommentWorkPlan.Lane.entries.associateWith {
            java.util.concurrent.ConcurrentHashMap<String, Long>()
        }
        fun closed() = closedFlag.get()
        fun ready() = readyFlag.get()
        lateinit var pump: () -> Unit
        lateinit var pageReady: Runnable
        lateinit var drain: () -> Unit
        fun publish() {
            if (closed()) return
            var readFailed = false
            val rows = try { jobs.rows(reader.account(app)).map { it.second } } catch (_: Exception) {
                readFailed = true
                emptyList()
            }
            val report = Bundle().apply {
                putBoolean("readFailed", readFailed)
                putBoolean("cacheEnabled", ConfigClient.effectiveSnapshotOrNull()?.boolean(KEY) == true)
                putBoolean("network", networkAllowed())
                backfill.report(this)
                putString("storage", "legacy-v1")
                putInt("batchSize", OfflineCommentWorkPlan.BATCH_SIZE)
                putInt("commentLimit", cacheLimit())
                OfflineCommentJobStore.report(this, rows, System.currentTimeMillis())
                putInt("queued", ingress.size()); putBoolean("verified", ready())
                putString("failure", if (rows.all { it.optString("state") == "complete" }) "" else lastFailure.get())
                putLong("updated", System.currentTimeMillis())
            }
            progress.set(report)
            HookRuntime.detail(FEATURE, "batch=5 videos=${rows.size} sourceReady=${report.getInt("sourcesReady")} " +
                "ready=${report.getInt("ready")} queued=${report.getInt("queued")}; " + lastFailure.get())
        }
        fun record(model: Any) {
            if (closed() || !ready() || !ConfigClient.isReady || !ConfigClient.getBoolean(KEY) || !aweme.isInstance(model)) return
            val video = id.invoke(model) as? String ?: return
            val account = reader.account(app); val key = CommentSnapshotStore.key(account, video)
            val seed = JSONObject().put("account", account).put("video", video).put("cursor", 0L).put("roots", JSONArray())
                .put("epoch", prefs(app).getLong("epoch:" + account, 0L))
            OfflineCommentArchive.saveModel(app, account, video, reader.serializeModel(model))
            // Inspect on the index worker, outside the job lock. An active page
            // worker can advance the revision while a large library is being read.
            val limits = quotas(account, video)
            val previous = jobs.get(key)
            val audit = if (previous?.optBoolean("sourceReady") == true)
                OfflineCommentArchive.inspect(app, account, video, limits) else null
            val first = if (audit != null) audit.window?.hasFirstPage == true
                else OfflineCommentArchive.page(app, account, video, 0L) != null
            val coverage = if (audit != null && previous != null && audit.missing == null)
                OfflineCommentDownloadProgress.assess(audit.window, limits, previous) else null
            val missingMedia = audit?.window != null && previous?.optBoolean("mediaReady", true) == true &&
                OfflineCommentArchive.missingMedia(audit.window.snapshot.rows, 1) {
                    OfflineCommentMediaStore.file(app, account, video, it) != null
                }.isNotEmpty()
            var changed = false
            val registered = jobs.register(key, seed) { row ->
                val state = row.optString("state")
                val limited = row.optBoolean("limited")
                if (OfflineCommentJobStore.repairSource(row, limits.comments, first, limits)) changed = true
                else if (previous != null && previous.optLong("sourceRevision") == row.optLong("sourceRevision")) {
                    OfflineCommentJobStore.reconcile(row, previous.optLong("sourceRevision"),
                        first, audit?.missing != null, coverage, missingMedia)
                    if (coverage != null && row.optLong("sourceRevision") == previous.optLong("sourceRevision")) {
                        OfflineCommentDownloadProgress.recordCoverage(row, coverage, audit?.window)
                        if (!missingMedia && (coverage == Coverage.STALLED || coverage == Coverage.SHORT_MAIN ||
                                coverage == Coverage.SHORT_REPLIES)) {
                            OfflineCommentDownloadProgress.resumeLegacyStall(row, audit?.window, limits)
                        }
                    }
                }
                changed = changed || state != row.optString("state") || limited != row.optBoolean("limited")
            }
            if (registered && changed) jobs.get(key)?.let {
                OfflineCommentArchive.sourceStatus(app, account, video, limits.comments, it.optBoolean("limited"), it.optString("state"))
            }
        }
        val ingressTick = Runnable { drain() }

        drain = {
            val wait = registrationRetryAt.get() - System.currentTimeMillis()
            if (wait > 0L && !closed()) { main.removeCallbacks(ingressTick); main.postDelayed(ingressTick, wait) }
            else if (!closed() && ready() && ConfigClient.isReady && ConfigClient.getBoolean(KEY) && draining.compareAndSet(false, true)) indexWorker.execute {
                try { ingress.take(true).forEach { item ->
                    if (item.generation == ingressGeneration.get() && (!item.fromScan || OfflineCommentBackfill.allow())) try {
                        record(item.model)
                    } catch (error: Exception) {
                        (id.invoke(item.model) as? String)?.let { ingress.offerIfAbsent(it, item) }
                        registrationRetryAt.set(System.currentTimeMillis() + 30_000L)
                        lastFailure.set(OfflineCommentRequestFailure.describe("register", error))
                        HookRuntime.event(FEATURE, lastFailure.get())
                    }
                } } finally {
                    draining.set(false); publish()
                    main.post { if (ingress.size() > 0) drain(); pump() }
                }
            }
        }
        fun offer(model: Any) {
            if (closed() || !aweme.isInstance(model)) return
            if (ConfigClient.isReady && !ConfigClient.getBoolean(KEY)) return
            val video = id.invoke(model) as? String ?: return
            ingress.offer(video, IngressModel(model, ingressGeneration.get())); drain()
        }
        enqueueVisible = ::offer
        backfill = OfflineCommentBackfill(main, indexWorker, { ready() && !closed() }, list,
            { if (aweme.isInstance(it)) id.invoke(it) as? String else null },
            { model ->
                val generation = ingressGeneration.get()
                val video = id.invoke(model) as String
                ingress.offerIfAbsent(video, IngressModel(model, generation, fromScan = true))
            }, ::publish, { drain(); pump() })
        rescan = backfill::request
        // Refresh mid-window as well as at the end. A 60+ video window may
        // otherwise suppress all visible progress until a slow final request.
        val refreshTick = Runnable {
            if (!closed()) try { indexWorker.execute { publish() } }
            catch (_: java.util.concurrent.RejectedExecutionException) { }
        }
        val nextReport = AtomicLong()
        fun dirty() {
            val now = android.os.SystemClock.elapsedRealtime()
            val due = nextReport.get()
            if (now >= due && nextReport.compareAndSet(due, now + 1_500L)) main.postDelayed(refreshTick, 300L)
        }
        fun <T> await(start: ((Result<T>) -> Unit) -> AutoCloseable): T {
            val latch = CountDownLatch(1); val result = AtomicReference<Result<T>?>()
            val handle = start { value -> result.set(value); latch.countDown() }
            try {
                if (!latch.await(20, TimeUnit.SECONDS)) throw TimeoutException("Offline comment request timeout")
                return checkNotNull(result.get()).getOrThrow()
            } finally { handle.close() }
        }
        fun active(job: JSONObject): Boolean = !closed() && networkAllowed() && reader.accountMatches(job.getString("account")) &&
            prefs(app).getLong("epoch:" + job.getString("account"), 0L) == job.optLong("epoch")
        fun sourcePage(key: String, job: JSONObject) {
            check(active(job))
            val account = job.getString("account"); val video = job.getString("video")
            val limits = quotas(account, video)
            val limit = limits.comments
            val inspection = OfflineCommentArchive.inspect(app, account, video, limits)
            val archived = inspection.window?.snapshot
            val selected = archived?.rows.orEmpty()
            val upgrade = inspection.missing ?: OfflineCommentArchive.metadataPage(app, account, video, limit, job.optBoolean("refreshMedia"), limits, selected)
            if (limits.rootCount(selected) >= limit) job.put("rootPhase", true)
            val oldRoots = job.getJSONArray("roots")
            val roots = JSONArray()
            val replyIndex = limits.indexReplies(selected)
            val rootIds = OfflineCommentDownloadProgress.knownReplies(job)
            for (candidate in selected) {
                if (candidate.id in rootIds) continue
                val cursor = OfflineCommentDownloadProgress.replyStart(inspection.window, candidate, replyIndex) ?: continue
                oldRoots.put(JSONObject().put("id", candidate.id).put("cursor", cursor))
            }
            for (i in 0 until oldRoots.length()) {
                val candidate = oldRoots.getJSONObject(i)
                if (replyIndex.acceptsReplies(candidate.getString("id"))) roots.put(candidate)
            }
            job.put("roots", roots)
            val root = upgrade?.root ?: if (roots.length() > 0 && (job.optBoolean("rootPhase") || job.optBoolean("nextReply")))
                roots.getJSONObject(0).getString("id") else ""
            val cursor = upgrade?.cursor ?: if (root.isNotEmpty()) roots.getJSONObject(0).getLong("cursor") else job.optLong("cursor")
            if (job.optBoolean("rootPhase") && roots.length() == 0 && upgrade == null) {
                val assessment = OfflineCommentDownloadProgress.assess(inspection.window, limits, job)
                val covered = assessment == Coverage.FULL
                val quota = assessment == Coverage.LIMITED
                OfflineCommentDownloadProgress.recordCoverage(job, assessment, inspection.window)
                if (!active(job) || !jobs.finishSource(key, job, covered, quota)) return
                OfflineCommentArchive.sourceStatus(app, account, video, limit, quota && !covered,
                    jobs.get(key)?.optString("state") ?: "pending")
                return
            }
            val saved = OfflineCommentArchive.page(app, account, video, cursor, root)
            val page = saved?.takeIf { !job.optBoolean("refreshSource") && !job.optBoolean("refreshMedia") &&
                OfflineCommentArchive.replyTotalsVerified(app, account, video, cursor, root) && it.rows.all { row -> row.mediaKnown } } ?: run {
                val model = reader.parseModel(OfflineCommentArchive.model(app, account, video))
                val op = CommentPageOperation(); val remote = capture()
                val response = await<Any> { done ->
                    if (root.isEmpty()) network.fetch(app, reader, video, model, cursor, account, remote, op, done)
                    else replies.fetch(app, reader, video, model, root, cursor, account, remote, op, done)
                    op
                }
                val raw = reader.copyResponse(app, video, account, response, System.currentTimeMillis(), root.takeIf { it.isNotEmpty() }) { active(job) }
                val incoming = if (root.isEmpty()) raw else raw.copy(rows = raw.rows.map {
                    it.copy(depth = (it.depth + 1).coerceAtMost(3), parentId = it.parentId.ifBlank { root })
                })
                val admitted = OfflineCommentBudget.mergeScoped(selected, incoming.rows, limits).mapTo(hashSetOf()) { it.id }
                val merged = incoming.copy(rows = incoming.rows.filter { it.id in admitted })
                OfflineCommentArchive.save(app, merged, cursor, root, verifiedReplyTotals = true) { active(job) }
                merged
            }
            if (!active(job) || quotas(account, video) != limits) return
            val result = if (page === saved) inspection else OfflineCommentArchive.inspect(app, account, video, limits)
            val after = result.window?.snapshot?.rows.orEmpty()
            if (upgrade != null && inspection.missing == null && !job.optBoolean("refreshMedia") &&
                OfflineCommentDownloadProgress.metadataStuck(saved, selected, after)) {
                // Use the source retry schedule instead of committing the same
                // unresolved page as a success on every worker turn.
                throw IllegalStateException("Comment media metadata unavailable")
            }
            if (upgrade == null) {
                val blocked = OfflineCommentDownloadProgress.blockedCursor(cursor, page)
                val next = if (blocked) null else OfflineCommentDownloadProgress.advance(cursor, page)
                if (root.isEmpty()) {
                    val known = OfflineCommentDownloadProgress.knownReplies(job)
                    // Consult the whole selection once. An overlapping main page
                    // can omit replies which have already reached their last page.
                    val updated = if (page === saved) replyIndex else limits.indexReplies(after)
                    for (row in page.rows) {
                        if (row.id in known) continue
                        val start = OfflineCommentDownloadProgress.replyStart(result.window, row, updated) ?: continue
                        if (known.add(row.id)) roots.put(JSONObject().put("id", row.id).put("cursor", start))
                    }
                    // Replaying a verified local page cannot introduce a new ID into
                    // its own archive. Never spend the network retry budget on it.
                    val replay = page === saved
                    val noGrowth = OfflineCommentDownloadProgress.noGrowth(job.optInt("sourceNoGrowth"),
                        if (replay) emptySet() else selected.filter { it.parentId.isBlank() }.mapTo(hashSetOf()) { it.id },
                        if (replay) emptySet() else after.filter { it.parentId.isBlank() }.mapTo(hashSetOf()) { it.id },
                        page.hasMore, replay)
                    val stopped = blocked && limits.rootCount(after) < limit
                    job.put("sourceNoGrowth", noGrowth).put("mainCursorBlocked", stopped)
                    if (next != null && noGrowth < 3) job.put("cursor", next) else {
                        job.put("rootPhase", true)
                        if (stopped || noGrowth >= 3) job.put("sourceIncomplete", true)
                    }
                    job.put("nextReply", true)
                } else {
                    OfflineCommentDownloadProgress.advanceReply(job, next, selected, after, limits, replay = page === saved, blocked = blocked)
                }
            }
            val pendingRepair = result.missing != null
            val queue = job.getJSONArray("roots")
            // An indexed repair is independent of the normal main/reply cursor.
            // Preserve its phase across multiple gaps. After the last repair,
            // inspect any newly admitted replies before settling the job.
            val repaired = inspection.missing != null
            if (repaired) OfflineCommentDownloadProgress.resumeRepairedMain(job, result, limits)
            job.put("repairingPage", pendingRepair || repaired)
            val ended = !pendingRepair && job.optBoolean("rootPhase") && queue.length() == 0
            val canFinish = !pendingRepair && (ended || limits.rootCount(after) >= limit && queue.let {
                val updated = limits.indexReplies(after)
                (0 until it.length()).none { i -> updated.acceptsReplies(it.getJSONObject(i).getString("id")) }
            })
            val assessment = if (canFinish) OfflineCommentDownloadProgress.assess(result.window, limits, job)
                else Coverage.UNVERIFIED
            OfflineCommentDownloadProgress.recordCoverage(job, assessment, result.window)
            val covered = assessment == Coverage.FULL
            val quota = assessment == Coverage.LIMITED
            if (repaired && (covered || quota)) job.put("sourceIncomplete", false).put("repairingPage", false)
            check(active(job))
            if (!jobs.commitPage(key, job, covered, quota) {
                main.removeCallbacks(pageReady)
                main.post(pageReady)
            }) return
            if (ended && !repaired && !covered && !quota) HookRuntime.event(FEATURE, "server exhausted before coverage; saved partial archive retained")
            OfflineCommentArchive.sourceStatus(app, account, video, limit, quota && !covered, "pending")
        }
        fun translateRow(key: String, job: JSONObject) {
            check(active(job)); val lang = target()
            // updateTarget runs before every translation window. If the language
            // changed during the window, let the next one restart with its own job.
            if (job.optString("target") != lang) return
            val offset = job.optInt("translationOffset")
            val account = job.getString("account"); val video = job.getString("video")
            val limits = quotas(account, video)
            fun current() = active(job) && target() == lang && quotas(account, video) == limits
            val page = OfflineCommentArchive.translationBatch(app, account, video, lang, limits, offset) ?: return
            if (page.rows.isEmpty()) {
                if (OfflineCommentArchive.page(app, account, video, 0L) != null && current() &&
                    jobs.finishTranslation(key, job.optLong("epoch"), job.optLong("sourceRevision"), lang)) {
                    val state = jobs.get(key)?.optString("state") ?: "pending"
                    OfflineCommentArchive.status(app, account, video, state)
                }
                return
            }
            val restored = CommentTranslationStore.restore(app, page, lang)
            OfflineCommentTranslationBatch.run(restored.rows, lang, ::current, translate = { source -> await<String> { done ->
                val cancelled = AtomicBoolean(false); var task: ManualCommentTranslation? = null
                main.post {
                    if (cancelled.get() || !current()) { done(Result.failure(IllegalStateException("Cancelled"))); return@post }
                    val once = AtomicBoolean(false)
                    task = ManualCommentTranslation(translate = { text, complete ->
                        if (cancelled.get() || !current()) { complete(null); AutoCloseable { } } else transport(text, complete)
                    }, post = { action, delay -> main.postDelayed(action, delay); Unit }, remove = { main.removeCallbacks(it) }, changed = { state ->
                        if (!state.busy && once.compareAndSet(false, true)) {
                            val value = state.translated ?: if (state.failed == 0 && state.completed == state.total) state.original else null
                            done(if (value != null && state.failed == 0) Result.success(value) else Result.failure(IllegalStateException("Translation incomplete")))
                        }
                    })
                    task?.start(source)
                }
                AutoCloseable { cancelled.set(true); main.post { task?.close() } }
            } }, commit = { results ->
                if (OfflineCommentArchive.commitTranslations(app, account, video, results, ::current)) {
                    jobs.translationProgress(key, job)
                }
            })
        }
        fun mediaRow(key: String, job: JSONObject) {
            check(active(job)); val account = job.getString("account"); val video = job.getString("video")
            val limits = quotas(account, video)
            val window = OfflineCommentArchive.scoped(app, account, video, limits)
            val turn = OfflineCommentArchive.mediaTurn(window, if (DownloadParallelism.current()) 4 else 1) {
                OfflineCommentMediaStore.file(app, account, video, it) != null
            }
            if (!active(job) || quotas(account, video) != limits ||
                jobs.get(key)?.optLong("sourceRevision") != job.optLong("sourceRevision")) return
            val assets = turn.assets
            if (assets.isNotEmpty()) {
                // No new threads or simultaneous requests per video. Do not start another
                // asset once the user opts out, the source changes or the lane backs off.
                val started = System.nanoTime()
                for ((index, asset) in assets.withIndex()) {
                    if (index > 0 && (!DownloadParallelism.current() || System.nanoTime() - started >= 1_500_000_000L ||
                            cooldowns.getValue(OfflineCommentWorkPlan.Lane.MEDIA).get() > System.currentTimeMillis() ||
                            quotas(account, video) != limits ||
                            jobs.get(key)?.optLong("sourceRevision") != job.optLong("sourceRevision"))) break
                    if (!active(job)) return
                    OfflineCommentMediaStore.cache(app, account, video, asset) { active(job) }
                    // Keep the retry history aligned with the first failure after a success.
                    if (index == 0 && !jobs.change(key, job.optLong("epoch")) {
                            it.put("mediaAttempts", 0).put("mediaRetryAt", 0L)
                        }) return
                }
            } else if (turn.ready) {
                if (jobs.finishMedia(key, job.optLong("epoch"), job.optLong("sourceRevision")))
                    OfflineCommentArchive.status(app, account, video, jobs.get(key)?.optString("state") ?: "pending")
            } else jobs.change(key, job.optLong("epoch")) { it.put("mediaRetryAt", System.currentTimeMillis() + 3_000L) }
        }
        fun failed(key: String, job: JSONObject, lane: OfflineCommentWorkPlan.Lane, error: Exception) {
            val prefix = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> "source"; OfflineCommentWorkPlan.Lane.TRANSLATION -> "translation"; OfflineCommentWorkPlan.Lane.MEDIA -> "media" }
            val detail = OfflineCommentRequestFailure.describe(prefix, error)
            if (lane == OfflineCommentWorkPlan.Lane.TRANSLATION) {
                if (!job.has("target") || !jobs.translationFailed(key, job, detail, System.currentTimeMillis())) return
            } else jobs.change(key, job.optLong("epoch")) {
                val attempt = maxOf(it.optInt(prefix + "Attempts") + 1,
                    if (lane == OfflineCommentWorkPlan.Lane.SOURCE) it.optInt("coverageFailures") else 0)
                it.put(prefix + "Attempts", attempt).put(prefix + "RetryAt", System.currentTimeMillis() + OfflineCommentWorkPlan.retryDelay(attempt))
                    .put("state", "partial").put("lastFailure", detail)
                if (lane == OfflineCommentWorkPlan.Lane.MEDIA && attempt >= 3) {
                    it.put("refreshMedia", true).put("sourceReady", false).put("sourceRetryAt", 0L)
                }
            }
            lastFailure.set(detail)
            if (active(job)) OfflineCommentArchive.status(app, job.getString("account"), job.getString("video"), "partial", detail)
            val remoteFailure = generateSequence(error as Throwable?) { it.cause }.take(8)
                .any { it is IOException || it is TimeoutException }
            if (remoteFailure) {
                val failures = failureRuns.getValue(lane).incrementAndGet()
                if (failures >= 3) cooldowns.getValue(lane).set(System.currentTimeMillis() + OfflineCommentWorkPlan.retryDelay(failures))
            }
            HookRuntime.event(FEATURE, detail)
        }
        val sourceTick = Runnable { pump() }; val translationTick = Runnable { pump() }; val mediaTick = Runnable { pump() }
        fun launch(lane: OfflineCommentWorkPlan.Lane) {
            val running = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> fetching; OfflineCommentWorkPlan.Lane.TRANSLATION -> translating; OfflineCommentWorkPlan.Lane.MEDIA -> cachingMedia }
            val wait = cooldowns.getValue(lane).get() - System.currentTimeMillis()
            if (wait > 0L && !closed()) {
                val tick = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> sourceTick; OfflineCommentWorkPlan.Lane.TRANSLATION -> translationTick; OfflineCommentWorkPlan.Lane.MEDIA -> mediaTick }
                main.removeCallbacks(tick); main.postDelayed(tick, wait); return
            }
            if (closed() || !ready() || !networkAllowed() || !running.compareAndSet(false, true)) return
            val executor = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> sourceWorker; OfflineCommentWorkPlan.Lane.TRANSLATION -> translationWorker; OfflineCommentWorkPlan.Lane.MEDIA -> mediaWorker }
            executor.execute {
                var scheduleFailed = false
                try {
                    val account = reader.account(app)
                    if (lane == OfflineCommentWorkPlan.Lane.TRANSLATION) {
                        jobs.updateTarget(account, target())
                    }
                    val lastRuns = turns.getValue(lane)
                    val batch = OfflineCommentWorkPlan.window(jobs.plans(account, lane).map {
                        lastRuns[it.key]?.let { time -> it.copy(lastRun = time) } ?: it
                    }, lane, System.currentTimeMillis())
                    // Return to queue selection after the first turn if the
                    // source backlog exceeds one slice. Avoid deep continuations
                    // overtaking videos that have not had their turn.
                    val turnsPerItem = if (lane == OfflineCommentWorkPlan.Lane.SOURCE &&
                        batch.size >= OfflineCommentWorkPlan.BATCH_SIZE * 2) 1 else 4
                    pools.getValue(lane).runWindow(batch, turnsPerItem) { item ->
                        if (closed() || !networkAllowed() || cooldowns.getValue(lane).get() > System.currentTimeMillis()) return@runWindow false
                        val job = jobs.get(item.key) ?: return@runWindow false
                        if (!active(job) || job.optString("account") != account) return@runWindow false
                        val prefix = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> "source"; OfflineCommentWorkPlan.Lane.TRANSLATION -> "translation"; OfflineCommentWorkPlan.Lane.MEDIA -> "media" }
                        // Re-read durable work on every turn, including the page cursor and retry deadline.
                        if (job.optBoolean(prefix + "Ready", lane == OfflineCommentWorkPlan.Lane.MEDIA)) return@runWindow false
                        if (job.optLong(prefix + "RetryAt") > System.currentTimeMillis()) return@runWindow false
                        lastRuns[item.key] = System.currentTimeMillis()
                        try {
                            when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> sourcePage(item.key, job); OfflineCommentWorkPlan.Lane.TRANSLATION -> translateRow(item.key, job); OfflineCommentWorkPlan.Lane.MEDIA -> mediaRow(item.key, job) }
                            failureRuns.getValue(lane).set(0)
                            dirty()
                            true
                        }
                        catch (error: Exception) { failed(item.key, job, lane, error); false }
                    }
                } catch (error: Exception) { scheduleFailed = true; lastFailure.set(OfflineCommentRequestFailure.describe("schedule", error)) }
                finally {
                    running.set(false)
                    if (!closed()) {
                        indexWorker.execute { publish() }
                        val delay = try { OfflineCommentWorkPlan.nextDelay(jobs.plans(reader.account(app), lane), lane, System.currentTimeMillis()) } catch (_: Exception) { 5_000L }
                        val tick = when (lane) { OfflineCommentWorkPlan.Lane.SOURCE -> sourceTick; OfflineCommentWorkPlan.Lane.TRANSLATION -> translationTick; OfflineCommentWorkPlan.Lane.MEDIA -> mediaTick }
                        main.removeCallbacks(tick)
                        if (delay != null || scheduleFailed) main.postDelayed(tick, if (scheduleFailed) maxOf(5_000L, delay ?: 5_000L) else delay!!)
                    }
                }
            }
        }
        pageReady = Runnable {
            launch(OfflineCommentWorkPlan.Lane.TRANSLATION)
            launch(OfflineCommentWorkPlan.Lane.MEDIA)
        }
        pump = { launch(OfflineCommentWorkPlan.Lane.SOURCE); pageReady.run() }
        module.trackHook(FEATURE, completion, requiresConfiguration = false).intercept { chain ->
            val model = chain.args[0]; val result = chain.proceed()
            if (model != null) offer(model)
            result
        }
        module.deoptimize(completion)
        val clearReason=Class.forName("X.0A9I",false,loader)
        val manualClear=clearReason.enumConstants!!.single{(it as Enum<*>).name=="CLICK_CLEAR_ICON"}
        val clearEvent=Class.forName("X.0A9A",false,loader).getDeclaredMethod("LJIIIZ",Int::class.javaPrimitiveType,Long::class.javaPrimitiveType,clearReason)
        module.trackHook(FEATURE,clearEvent,requiresConfiguration=false).intercept{chain->
            val result=chain.proceed()
            if(ready()&&chain.args[2]===manualClear) {
                backfill.cancel()
                turns.values.forEach { it.clear() }
                ingressGeneration.incrementAndGet(); ingress.clear()
                val account=reader.account(app)
                // Epoch barrier is synchronous; outstanding fetch/translation callbacks cannot repopulate cleared data.
                check(prefs(app).edit().putLong("epoch:"+account,prefs(app).getLong("epoch:"+account,0L)+1).commit())
                indexWorker.execute {
                    try { jobs.removeExpired(account) } finally {
                        OfflineCommentArchive.clearAccountAfterManualClear(app, account)
                    }
                    publish()
                    HookRuntime.count(FEATURE,"用户手动清空全部离线视频后清理同账号评论伴随缓存")
                }
            }
            result
        }

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        var validated: Network? = null
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && validated != network) {
                    validated = network
                    indexWorker.execute {
                        try { jobs.retry(reader.account(app)) } catch (_: Exception) { }
                        publish()
                        main.post { backfill.request(); drain(); pump() }
                    }
                } else if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && validated == network) {
                    validated = null; main.post(refreshTick)
                }
            }
            override fun onLost(network: Network) { if (validated == network) { validated = null; main.post(refreshTick) } }
        }
        try { cm.registerDefaultNetworkCallback(callback) } catch (_: Exception) { }
        HookRuntime.onDispose(FEATURE) {
            closedFlag.set(true); enqueueVisible = null; progress.set(null); ingress.clear()
            backfill.close()
            main.removeCallbacks(refreshTick)
            main.removeCallbacks(pageReady)
            main.removeCallbacks(sourceTick); main.removeCallbacks(translationTick); main.removeCallbacks(mediaTick); main.removeCallbacks(ingressTick)
            indexWorker.shutdownNow(); sourceWorker.shutdownNow(); translationWorker.shutdownNow(); mediaWorker.shutdownNow()
            pools.values.forEach { it.close() }
            try { cm.unregisterNetworkCallback(callback) } catch (_: Exception) { }
        }
        indexWorker.execute {
            readyFlag.set(OfflineCommentDownloadContract.verify(app))
            publish()
            main.post {
                if (ready()) { drain(); backfill.request(); pump() }
                else HookRuntime.state(FEATURE, "下载回调代码不匹配，未自动联网")
            }
        }
        var signature: List<Any>? = null
        HookRuntime.subscribe(FEATURE) { snapshot -> if (snapshot != null) {
            val next = listOf(snapshot.boolean(KEY), snapshot.boolean(BACKFILL), snapshot.boolean(PASSIVE), snapshot.string(OfflineCommentPreferences.LIMIT, "2500") ?: "2500",
                OfflineCommentPreferences.replies(snapshot.string(OfflineCommentPreferences.REPLY_LIMIT)), OfflineCommentPreferences.threadReplies(snapshot.string(OfflineCommentPreferences.THREAD_LIMIT)))
            if (next != signature) {
                signature = next
                if (snapshot.boolean(KEY) && snapshot.boolean(BACKFILL)) backfill.request()
                else backfill.cancel()
                main.post(refreshTick)
            }
            if (snapshot.boolean(KEY)) { drain(); pump() }
            else {
                ingressGeneration.incrementAndGet()
                ingress.clear()
                if (!closed()) indexWorker.execute { publish() }
            }
            HookRuntime.appliedConfiguration(FEATURE, snapshot)
        } }
    }
}
