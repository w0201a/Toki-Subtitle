package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** Durable per-account/video companion pages in no-backup storage, not an evictable LRU/cacheDir. */
internal object OfflineCommentArchive {
    data class Counts(val comments: Int, val replies: Int, val media: Int)
    data class Window(val snapshot: OfflineCommentData.Snapshot, val offset: Int, val next: Int?, val stored: Counts? = null,
        val hasFirstPage: Boolean = false)
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(String, String) -> Unit>()
    fun observe(listener: (String, String) -> Unit): AutoCloseable { listeners += listener; return AutoCloseable { listeners -= listener } }
    private fun changed(account: String, video: String) { listeners.forEach { try { it(account, video) } catch (_: Exception) { } } }
    private fun base(context:Context)=File(context.noBackupFilesDir,"toki-offline-comments-v2")
    private fun folder(context: Context, account: String, video: String): File = File(base(context),CommentSnapshotStore.key(account,video))
    /** Invoked only by a code-verified native manual-clear-all event, never by age/LRU or invalidation. */
    @Synchronized fun clearAccountAfterManualClear(context:Context,account:String) {
        require(account.matches(Regex("[a-f0-9]{64}")))
        val base=base(context).canonicalFile
        for(dir in base.listFiles().orEmpty()) {
            if(!dir.isDirectory||dir.canonicalFile.parentFile!=base||!dir.name.matches(Regex("[a-f0-9]{64}")))continue
            val m=try{index(dir)}catch(_:Exception){continue}
            if(m.optString("account")!=account)continue
            for(file in dir.listFiles().orEmpty()) {
                // Module-owned flat files only; no recursion or host-data paths.
                if(file.canonicalFile.parentFile!=dir.canonicalFile||file.isDirectory)continue
                if(file.name.matches(Regex("[a-f0-9]{64}\\.bin(?:\\.bak|\\.new)?|(?:index|model)\\.json(?:\\.bak|\\.new)?")))
                    check(file.delete()||!file.exists())
            }
            val media = File(dir, "media")
            if (media.isDirectory && media.canonicalFile.parentFile == dir.canonicalFile) {
                for (file in media.listFiles().orEmpty()) {
                    if (!file.isDirectory && file.canonicalFile.parentFile == media.canonicalFile &&
                        file.name.matches(Regex("[a-f0-9]{64}\\.(?:bin|json)(?:\\.new)?"))) check(file.delete() || !file.exists())
                }
                if (media.listFiles().isNullOrEmpty()) check(media.delete() || !media.exists())
            }
            if(dir.listFiles().isNullOrEmpty())check(dir.delete()||!dir.exists())
        }
    }
    private fun pageKey(account:String,cursor:Long,root:String):String = java.security.MessageDigest.getInstance("SHA-256")
        .digest((account+":"+cursor+":"+root).toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun index(dir: File): JSONObject {
        val file = AtomicFile(File(dir, "index.json"))
        if (!file.baseFile.exists() && !File(dir,"index.json.bak").exists()) return JSONObject().put("version",1).put("pages",JSONObject())
        return JSONObject(file.openRead().use { it.readBytes().toString(Charsets.UTF_8) }).also { require(it.getInt("version")==1) }
    }
    private fun write(file: File, bytes: ByteArray) {
        // Checked replace, unlike AtomicFile.finishWrite which can log a failed rename without throwing.
        val pending=File(file.parentFile,file.name+".new")
        java.io.FileOutputStream(pending).use{output->output.write(bytes);output.fd.sync()}
        java.nio.file.Files.move(pending.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        check(file.readBytes().contentEquals(bytes)){"Archive readback mismatch"}
    }
    @Synchronized fun saveModel(context:Context,account:String,video:String,text:String) {
        require(text.toByteArray(Charsets.UTF_8).size<=4*1024*1024)
        val dir=folder(context,account,video);check(dir.isDirectory||dir.mkdirs())
        val m=index(dir);m.put("account",account).put("video",video)
        write(File(dir,"index.json"),m.toString().toByteArray(Charsets.UTF_8))
        write(File(dir,"model.json"),text.toByteArray(Charsets.UTF_8))
    }
    @Synchronized fun model(context:Context,account:String,video:String):String {
        return AtomicFile(File(folder(context,account,video),"model.json")).openRead().use{input->
            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(65536);var total=0
            while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=4*1024*1024);out.write(buffer,0,n)}
            out.toString("UTF-8")
        }
    }
    @Synchronized fun updateTranslation(context:Context,snapshot:OfflineCommentData.Snapshot,row:OfflineCommentData.Row,target:String,text:String):Boolean {
        val dir=folder(context,snapshot.account,snapshot.video);val m=index(dir);val pages=m.getJSONObject("pages")
        var saved=false
        for(name in pages.keys()) {
            val file=File(dir,"$name.bin");val old=CommentSnapshotCodec.decode(AtomicFile(file).openRead().use{it.readBytes()})
            if(old.rows.any{it.id==row.id&&it.source==row.source}) {
                val new=old.copy(rows=old.rows.map{if(it.id==row.id&&it.source==row.source)it.copy(translation=text,language=target) else it})
                write(file,CommentSnapshotCodec.encode(new));saved=true
            }
        }
        if(!saved)save(context,snapshot.copy(rows=snapshot.rows.map{if(it.id==row.id&&it.source==row.source)it.copy(translation=text,language=target) else it}),0)
        changed(snapshot.account, snapshot.video)
        return true
    }
    internal fun normalizeReplyPage(page: OfflineCommentData.Snapshot, root: String): OfflineCommentData.Snapshot {
        if (root.isBlank()) return page
        require(page.rows.none { it.id == root }) { "Reply page contains its root" }
        return page.copy(rows = page.rows.map { row ->
            if (row.parentId.isBlank()) row.copy(parentId = root, depth = 1) else row.copy(depth = row.depth.coerceAtLeast(1))
        })
    }
    @Synchronized fun save(context: Context, page: OfflineCommentData.Snapshot, cursor: Long, root: String = "", verifiedReplyTotals: Boolean = false, active: ()->Boolean = {true}) {
        require(cursor>=0 && root.length<=128)
        val normalized = normalizeReplyPage(page, root)
        val previous = this.page(context, page.account, page.video, cursor, root)?.let { normalizeReplyPage(it, root) }
        val durable = normalized.copy(rows = OfflineCommentBudget.merge(previous?.rows.orEmpty(), normalized.rows,
            previous?.rows.orEmpty().mapTo(hashSetOf()) { it.id }, OfflineCommentData.MAX_ROWS))
        val bytes=CommentSnapshotCodec.encode(durable);if(!active())throw IllegalStateException("Cancelled archive write")
        val dir=folder(context,page.account,page.video);check(dir.isDirectory||dir.mkdirs())
        val manifest=index(dir);val pages=manifest.getJSONObject("pages")
        val name=pageKey(page.account,cursor,root)
        // Full source+translation are one atomic page; failures never evict an older video.
        write(File(dir,"$name.bin"),bytes)
        pages.put(name,JSONObject().put("cursor",cursor).put("root",root).put("rows",page.rows.size)
            .put("replyTotalsVersion", if (verifiedReplyTotals || pages.optJSONObject(name)?.optInt("replyTotalsVersion") == 1) 1 else 0))
        if(root.isEmpty())manifest.put("total",maxOf(manifest.optLong("total"),page.total))
        manifest.put("account",page.account).put("video",page.video).put("updated",System.currentTimeMillis())
        write(File(dir,"index.json"),manifest.toString().toByteArray(Charsets.UTF_8))
        changed(page.account, page.video)
    }
    @Synchronized fun page(context: Context, account: String, video: String, cursor: Long, root: String = ""): OfflineCommentData.Snapshot? {
        val dir=folder(context,account,video);val manifest=index(dir)
        val name=pageKey(account,cursor,root)
        if(!manifest.getJSONObject("pages").has(name))return null
        return CommentSnapshotCodec.decode(AtomicFile(File(dir,"$name.bin")).openRead().use{it.readBytes()})
            .also{require(it.account==account&&it.video==video)}
    }
    @Synchronized fun replyTotalsVerified(context: Context, account: String, video: String, cursor: Long, root: String = ""): Boolean =
        index(folder(context, account, video)).getJSONObject("pages").optJSONObject(pageKey(account, cursor, root))?.optInt("replyTotalsVersion") == 1
    @Synchronized fun coverage(context:Context,account:String,video:String):Boolean {
        val dir=folder(context,account,video);val m=index(dir);val pages=m.getJSONObject("pages")
        val top=HashSet<String>();val expected=HashMap<String,Long>();val replies=HashMap<String,MutableSet<String>>()
        for(name in pages.keys()) {
            val raw=CommentSnapshotCodec.decode(AtomicFile(File(dir,"$name.bin")).openRead().use{it.readBytes()})
            val page=normalizeReplyPage(raw, pages.getJSONObject(name).getString("root"))
            require(page.account==account&&page.video==video)
            for(row in page.rows)if(row.parentId.isBlank()&&row.depth==0){top.add(row.id);expected[row.id]=maxOf(expected[row.id]?:0L,row.replyCount)}
            else replies.getOrPut(row.parentId){HashSet()}.add(row.id)
        }
        return OfflineCommentDownloadProgress.complete(m.optLong("total"),top.size.toLong(),expected,replies.mapValues{it.value.size.toLong()})
    }
    @Synchronized fun window(context: Context, account: String, video: String, offset: Int=0, limit: Int=2500, windowSize: Int=OfflineCommentData.MAX_ROWS): Window? {
        require(offset>=0 && limit in 1..2500 && windowSize in 1..2500);val dir=folder(context,account,video);val manifest=index(dir)
        val pages=manifest.getJSONObject("pages");if(pages.length()==0)return null
        val groups=pages.keys().asSequence().toList().groupBy{pages.getJSONObject(it).getString("root")}
            .mapValues{(_,names)->names.sortedBy{pages.getJSONObject(it).getLong("cursor")}}
        val rows=ArrayList<OfflineCommentData.Row>();val seen=HashSet<String>();var unique=0;var first:OfflineCommentData.Snapshot?=null
        fun read(name:String):OfflineCommentData.Snapshot=CommentSnapshotCodec.decode(AtomicFile(File(dir,"$name.bin")).openRead().use{it.readBytes()})
            .also{require(it.account==account&&it.video==video)}
        fun append(row:OfflineCommentData.Row){if(unique < limit && seen.add(row.id)){if(unique++>=offset&&rows.size<windowSize)rows.add(row)}}
        outer@for(name in groups[""].orEmpty()){
            val page=read(name);if(first==null)first=page
            for(row in page.rows){
                append(row)
                if(row.depth==0&&row.parentId.isBlank())for(replyPage in groups[row.id].orEmpty())for(reply in normalizeReplyPage(read(replyPage), row.id).rows){
                    append(reply);if(unique>=limit || unique>offset+rows.size)break@outer
                }
                if(unique>=limit || unique>offset+rows.size)break@outer
            }
        }
        val base=first?:return null
        val lastRoot = groups[""]?.lastOrNull()?.let(::read)
        val replyCursors = groups.filterKeys { it.isNotBlank() }.mapValues { (_, names) ->
            read(names.last()).let { OfflineCommentData.ReplyCursor(it.nextCursor, it.hasMore) }
        }
        return Window(base.copy(rows=rows,total=manifest.optLong("total",base.total),capturedAt=manifest.optLong("updated"),
            hasMore=lastRoot?.hasMore == true,nextCursor=lastRoot?.nextCursor,replyCursors=replyCursors,truncated=manifest.optString("state")!="complete" || manifest.optBoolean("limited")),offset,
            if(unique>offset+rows.size && offset+rows.size<limit)offset+rows.size else null)
    }
    /** UI-only aggregate. Individual stored/server pages retain the bounded codec row limit. */
    @Synchronized fun display(context: Context, account: String, video: String, limit: Int): Window? =
        window(context, account, video, 0, limit, limit)
    @Synchronized fun scoped(context: Context, account: String, video: String, quotas: OfflineCommentBudget.Quotas): Window? {
        val dir = folder(context, account, video); val manifest = index(dir); val pages = manifest.getJSONObject("pages")
        if (pages.length() == 0) return null
        val groups = pages.keys().asSequence().toList().groupBy { pages.getJSONObject(it).getString("root") }
            .mapValues { (_, names) -> names.sortedBy { pages.getJSONObject(it).getLong("cursor") } }
        fun read(name: String): OfflineCommentData.Snapshot = CommentSnapshotCodec.decode(AtomicFile(File(dir, "$name.bin")).openRead().use { it.readBytes() })
            .also { require(it.account == account && it.video == video) }
        val roots = linkedMapOf<String, OfflineCommentData.Row>(); val embedded = linkedMapOf<String, OfflineCommentData.Row>()
        val storedRoots = hashSetOf<String>(); val storedReplies = hashSetOf<String>(); val storedMedia = hashSetOf<String>()
        fun count(row: OfflineCommentData.Row) {
            (if (row.parentId.isBlank() && row.depth == 0) storedRoots else storedReplies).add(row.id)
            row.media.forEach { storedMedia.add(it.id) }
        }
        var first: OfflineCommentData.Snapshot? = null; var last: OfflineCommentData.Snapshot? = null
        for (name in groups[""].orEmpty()) {
            val page = read(name); if (first == null) first = page; last = page
            for (row in page.rows) {
                count(row)
                if (row.parentId.isBlank() && row.depth == 0 && (row.id in roots || roots.size < quotas.comments)) {
                    roots[row.id] = roots[row.id]?.let { old -> OfflineCommentBudget.merge(listOf(old), listOf(row), emptySet(), 1).last() } ?: row
                } else if (row.parentId.isNotBlank() && (row.id in embedded || embedded.size < 2500)) embedded[row.id] = row
            }
        }
        val base = first ?: return null
        val all = roots.values.toMutableList(); all.addAll(embedded.values)
        val cursors = mutableMapOf<String, OfflineCommentData.ReplyCursor>()
        // Deduplicate before consuming a thread's quota. Embedded replies and overlapping server
        // pages refer to the same ids and must not steal slots from later unique replies.
        val admitted = quotas.select(all).filter { it.parentId.isNotBlank() }.associateByTo(linkedMapOf()) { it.id }
        // Pages are grouped by root. Count embedded descendants once and
        // update the quota only for a new reply, including nested replies.
        val initial = quotas.indexReplies(roots.values + admitted.values)
        for ((root, names) in groups.filterKeys { it.isNotBlank() }) {
            var used = initial.threadCount(root)
            for (name in names) {
                val page = normalizeReplyPage(read(name), root)
                page.rows.forEach(::count)
                if (root !in roots) continue
                cursors[root] = OfflineCommentData.ReplyCursor(page.nextCursor, page.hasMore)
                for (row in page.rows) {
                    if (row.id in admitted) continue
                    if (admitted.size >= quotas.replies || used >= quotas.perThread) break
                    admitted[row.id] = row
                    used++
                }
            }
        }
        all.clear(); all.addAll(roots.values); all.addAll(admitted.values)
        val selected = quotas.select(all)
        return Window(base.copy(rows = selected, total = manifest.optLong("total", base.total),
            capturedAt = manifest.optLong("updated"), hasMore = last?.hasMore == true, nextCursor = last?.nextCursor,
            replyCursors = cursors, truncated = manifest.optString("state") != "complete" || manifest.optBoolean("limited")), 0, null,
            Counts(storedRoots.size, storedReplies.size, storedMedia.size),
            hasFirstPage = pageKey(account, 0L, "") in groups[""].orEmpty())
    }
    data class TranslationWork(val page: OfflineCommentData.Snapshot, val row: OfflineCommentData.Row)
    @Synchronized fun selectedRows(context: Context, account: String, video: String, limit: Int = 2500, quotas: OfflineCommentBudget.Quotas? = null): List<OfflineCommentData.Row> {
        if (quotas != null) return scoped(context, account, video, quotas)?.snapshot?.rows.orEmpty()
        val result = ArrayList<OfflineCommentData.Row>(); var offset = 0
        while (result.size < limit) {
            val value = window(context, account, video, offset, limit) ?: break
            result.addAll(value.snapshot.rows)
            offset = value.next ?: break
        }
        return result.take(limit)
    }
    data class Page(val cursor: Long, val root: String)
    @Synchronized fun metadataPage(context: Context, account: String, video: String, limit: Int, refreshMissing: Boolean = false,
        quotas: OfflineCommentBudget.Quotas? = null, selected: List<OfflineCommentData.Row> = selectedRows(context, account, video, limit, quotas)): Page? {
        val missing = selected.filter { !it.mediaKnown || refreshMissing && it.media.any { asset -> OfflineCommentMediaStore.file(context, account, video, asset) == null } }.mapTo(hashSetOf()) { it.id }
        val dir = folder(context, account, video); val pages = index(dir).getJSONObject("pages")
        if (missing.isEmpty() && pages.keys().asSequence().all { pages.getJSONObject(it).optInt("replyTotalsVersion") == 1 }) return null
        val admittedRoots = selected.filter { it.parentId.isBlank() }.mapTo(hashSetOf()) { it.id }
        for (name in pages.keys()) {
            val page = CommentSnapshotCodec.decode(AtomicFile(File(dir, "$name.bin")).openRead().use { it.readBytes() })
            val metadata = pages.getJSONObject(name)
            if (page.rows.any { it.id in missing } || metadata.optInt("replyTotalsVersion") != 1 &&
                page.rows.any { it.id in admittedRoots && it.parentId.isBlank() }) return pages.getJSONObject(name).let { Page(it.getLong("cursor"), it.getString("root")) }
        }
        return null
    }
    /** Null means no root archive. An empty selection can finish only if page zero is durable. */
    @Synchronized fun translationBatch(context: Context, account: String, video: String, target: String,
        quotas: OfflineCommentBudget.Quotas): OfflineCommentData.Snapshot? {
        val snapshot = scoped(context, account, video, quotas)?.snapshot ?: return null
        val batch = OfflineCommentTranslationBatch
        return snapshot.copy(rows = batch.pending(snapshot.rows, target, batch.SIZE))
    }

    @Synchronized fun nextTranslation(context: Context, account: String, video: String, target: String, limit: Int = 2500, quotas: OfflineCommentBudget.Quotas? = null): TranslationWork? {
        val scopedPage = quotas?.let { translationBatch(context, account, video, target, it) ?: return null }
        val row = if (scopedPage != null) scopedPage.rows.firstOrNull()
            else OfflineCommentTranslationBatch.pending(selectedRows(context, account, video, limit), target, 1).firstOrNull()
        if (row == null) return null
        val first = scopedPage ?: window(context, account, video, 0, limit)?.snapshot ?: return null
        return TranslationWork(first.copy(rows = listOf(row)), row)
    }
    @Synchronized fun translationsReady(context: Context, account: String, video: String, target: String, limit: Int = 2500, quotas: OfflineCommentBudget.Quotas? = null): Boolean {
        if (page(context, account, video, 0L) == null) return false
        return nextTranslation(context, account, video, target, limit, quotas) == null
    }
    @Synchronized fun bounded(context: Context, account: String, video: String, limit: Int, limited: Boolean) {
        val dir = folder(context, account, video); val manifest = index(dir)
        manifest.put("cacheLimit", limit).put("limited", limited)
        write(File(dir, "index.json"), manifest.toString().toByteArray(Charsets.UTF_8))
    }
    // One selection supplies a short, bounded turn. Never hold the archive lock during
    // media checks or transfers. Multiple rows may share the same sticker.
    internal fun missingMedia(rows: List<OfflineCommentData.Row>, maximum: Int,
        cached: (OfflineCommentData.Media) -> Boolean): List<OfflineCommentData.Media> {
        require(maximum in 1..4)
        // A later variant can be missing even when the first occurrence is cached.
        // Schedule an id only once and keep its original download order.
        return rows.asSequence().flatMap { it.media.asSequence() }.distinct()
            .filterNot(cached).distinctBy { it.id }.take(maximum).toList()
    }

    data class MediaTurn(val assets: List<OfflineCommentData.Media>, val ready: Boolean)

    internal fun mediaTurn(window: Window?, maximum: Int, cached: (OfflineCommentData.Media) -> Boolean): MediaTurn {
        val rows = window?.snapshot?.rows.orEmpty()
        val missing = missingMedia(rows, maximum, cached)
        return MediaTurn(missing, missing.isEmpty() && window?.hasFirstPage == true && rows.all { it.mediaKnown })
    }

    @Synchronized fun nextMedia(context: Context, account: String, video: String, limit: Int, quotas: OfflineCommentBudget.Quotas? = null): OfflineCommentData.Media? =
        selectedRows(context, account, video, limit, quotas).asSequence().flatMap { it.media.asSequence() }
            .firstOrNull { OfflineCommentMediaStore.file(context, account, video, it) == null }
    @Synchronized fun mediaReady(context: Context, account: String, video: String, limit: Int, quotas: OfflineCommentBudget.Quotas? = null): Boolean =
        page(context, account, video, 0L) != null && selectedRows(context, account, video, limit, quotas).all { row ->
            row.mediaKnown && row.media.all { OfflineCommentMediaStore.file(context, account, video, it) != null }
        }
    /** Background completion may only update rows that still exist with the same source. It never creates a guessed page. */
    fun commitTranslation(context: Context, account: String, video: String, row: OfflineCommentData.Row,
        target: String, translated: String, active: () -> Boolean): Boolean =
        commitTranslations(context, account, video, listOf(row.copy(translation = translated, language = target)), active)

    /** Re-read the latest pages once per batch, including overlaps added while awaiting the host.
     * Never swap in the old selection: it may have stale replies, media or edited source text. */
    @Synchronized fun commitTranslations(context: Context, account: String, video: String,
        results: List<OfflineCommentData.Row>, active: () -> Boolean): Boolean {
        require(results.size in 1..OfflineCommentTranslationBatch.SIZE)
        require(results.all { !it.sourceTruncated && !it.translation.isNullOrBlank() && it.translation.length <= 80000 &&
            it.language == results.first().language })
        val byId = results.associateBy { it.id }
        require(byId.size == results.size)
        if (!active()) return false
        val dir = folder(context, account, video)
        val pages = index(dir).getJSONObject("pages")
        val matched = hashSetOf<String>()
        var changedPages = false
        try {
            for (name in pages.keys()) {
                val file = File(dir, "$name.bin")
                val old = CommentSnapshotCodec.decode(AtomicFile(file).openRead().use { it.readBytes() })
                require(old.account == account && old.video == video)
                var dirty = false
                val rows = old.rows.map { row ->
                    val result = byId[row.id]
                    if (result == null || row.sourceTruncated || result.source != row.source) return@map row
                    matched.add(row.id)
                    if (row.language == result.language && row.translation == result.translation) return@map row
                    dirty = true
                    row.copy(translation = result.translation, language = result.language)
                }
                if (dirty) {
                    val bytes = CommentSnapshotCodec.encode(old.copy(rows = rows))
                    if (!active()) return false
                    write(file, bytes)
                    changedPages = true
                }
            }
        } finally {
            if (changedPages) changed(account, video)
        }
        return matched.size == results.size
    }
    // Publish the quota and state together. This replaces two consecutive syncs plus
    // two full manifest reads, preserving atomic replacement and on-disk readback.
    @Synchronized fun sourceStatus(context: Context, account: String, video: String,
        limit: Int, limited: Boolean, state: String) =
        writeStatus(context, account, video, state, "", limit, limited)

    @Synchronized fun status(context: Context, account:String, video:String, state:String, detail:String="") =
        writeStatus(context, account, video, state, detail, null, false)

    private fun writeStatus(context: Context, account: String, video: String, state: String,
        detail: String, limit: Int?, limited: Boolean) {
        require(state in setOf("pending","fetching","translating","partial","complete","failed"))
        val dir=folder(context,account,video);check(dir.isDirectory||dir.mkdirs());val m=index(dir)
        if (limit != null) m.put("cacheLimit", limit).put("limited", limited)
        m.put("account",account).put("video",video).put("state",state).put("detail",detail.take(160)).put("updated",System.currentTimeMillis())
        write(File(dir,"index.json"),m.toString().toByteArray(Charsets.UTF_8))
        changed(account, video)
    }
    @Synchronized fun state(context:Context,account:String,video:String):String= index(folder(context,account,video)).optString("state","missing")
}
