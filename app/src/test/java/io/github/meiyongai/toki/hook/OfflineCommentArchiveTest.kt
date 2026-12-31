package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class OfflineCommentArchiveTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private val account="a".repeat(64)
    private fun row(id:String,reply:String="",translation:String?="译文")=OfflineCommentData.Row(id,"a","h","u","source-$id",translation,"zh-hans",if(reply.isEmpty())0 else 1,0,parentId=reply)
    private fun page(video:String,rows:List<OfflineCommentData.Row>,more:Boolean=false,cursor:Long?=null,total:Long=rows.size.toLong())=
        OfflineCommentData.Snapshot(account,video,10,rows,total,more,false,cursor)
    @Test fun mediaTurnRequiresDurablePageZeroAndKnownMetadataWithinQuota() {
        fun ready(quota: Int): Boolean {
            val selected = OfflineCommentArchive.scoped(context, account, "media-turn", OfflineCommentBudget.Quotas(quota))
            return OfflineCommentArchive.mediaTurn(selected, 4) { error("Unexpected media") }.ready
        }
        assertFalse(ready(2))
        OfflineCommentArchive.save(context, page("media-turn", listOf(row("next"))), 20L)
        assertFalse(ready(2))
        OfflineCommentArchive.save(context, page("media-turn", listOf(row("first").copy(mediaKnown = true))), 0L)
        assertTrue(ready(1))
        assertFalse(ready(2))
        OfflineCommentArchive.save(context, page("media-turn", listOf(row("next").copy(mediaKnown = true))), 20L)
        assertTrue(ready(2))
    }

    @Test fun mediaTurnChecksDifferentDescriptorsForSharedIdsAndDeduplicatesTransfers() {
        val first = OfflineCommentData.Media("a".repeat(64), OfflineCommentData.MediaKind.STICKER, emptyList())
        val other = first.copy(animated = true)
        val rows = listOf(row("one").copy(mediaKnown = true, media = listOf(first)),
            row("two").copy(mediaKnown = true, media = listOf(first, other)))
        val selected = OfflineCommentArchive.Window(page("same-media", rows), 0, null, hasFirstPage = true)
        var checks = 0
        val turn = OfflineCommentArchive.mediaTurn(selected, 4) { checks++; !it.animated }
        assertEquals(2, checks)
        assertEquals(listOf(other), turn.assets)
        assertFalse(turn.ready)
        assertEquals(listOf(first), OfflineCommentArchive.mediaTurn(selected, 4) { false }.assets)
        assertTrue(OfflineCommentArchive.mediaTurn(selected, 1) { true }.ready)
    }

    @Test fun shortMediaTurnsDeduplicateAcrossPagesAndStopAtTheirBound() {
        fun asset(letter: Char) = OfflineCommentData.Media(letter.toString().repeat(64),
            OfflineCommentData.MediaKind.STICKER, emptyList())
        val rows = listOf(row("one").copy(media = listOf(asset('a'), asset('b'))),
            row("two").copy(media = listOf(asset('b'), asset('c'), asset('d'), asset('e'), asset('f'))))
        for (limit in listOf(1, 4)) {
            val checked = mutableListOf<Char>()
            val pending = OfflineCommentArchive.missingMedia(rows, limit) {
                checked.add(it.id.first())
                it.id.first() == 'a'
            }
            assertEquals("abcdef".take(limit + 1).toList(), checked)
            assertEquals("bcde".take(limit).toList(), pending.map { it.id.first() })
        }
        assertTrue(OfflineCommentArchive.missingMedia(rows, 4) { true }.isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            OfflineCommentArchive.missingMedia(rows, 5) { false }
        }
    }

    @Test fun sourceQuotaAndStateAreVisibleTogetherWithoutLosingExistingPages() {
        val p = page("combined-progress", listOf(row("c")))
        OfflineCommentArchive.save(context, p, 0, verifiedReplyTotals = true)
        val states = mutableListOf<String>()
        OfflineCommentArchive.observe { a, v ->
            if (a == account && v == p.video) states.add(OfflineCommentArchive.state(context, a, v))
        }.use {
            OfflineCommentArchive.sourceStatus(context, account, p.video, 20, true, "complete")
            assertTrue(OfflineCommentArchive.window(context, account, p.video)!!.snapshot.truncated)
            OfflineCommentArchive.sourceStatus(context, account, p.video, 40, false, "complete")
            val reopened = OfflineCommentArchive.window(context, account, p.video)!!.snapshot
            assertFalse(reopened.truncated)
            assertEquals(p.rows, reopened.rows)
            assertTrue(OfflineCommentArchive.replyTotalsVerified(context, account, p.video, 0))
        }
        assertEquals(listOf("complete", "complete"), states)
    }

    @Test fun originalAndTranslationSurviveReopenAndAccountVideoIsolation() {
        val p=page("reopen",listOf(row("c")))
        OfflineCommentArchive.save(context,p,0)
        OfflineCommentArchive.status(context,account,p.video,"complete")
        assertEquals(p.rows,OfflineCommentArchive.window(context,account,p.video)!!.snapshot.rows)
        assertNull(OfflineCommentArchive.window(context,"b".repeat(64),p.video))
        assertNull(OfflineCommentArchive.window(context,account,"other"))
        assertEquals("complete",OfflineCommentArchive.state(context,account,p.video))
        OfflineCommentArchive.saveModel(context,account,p.video,"{\"aid\":\"reopen\"}")
        assertEquals("{\"aid\":\"reopen\"}",OfflineCommentArchive.model(context,account,p.video))
    }
    @Test fun manyPagesAndRepliesRemainAvailableBeyondSingleSnapshotWindow() {
        val video="pages";val top=(0..499).map{row("c$it")}
        OfflineCommentArchive.save(context,page(video,top,total=501),0)
        OfflineCommentArchive.save(context,page(video,listOf(row("c500")),total=501),500)
        OfflineCommentArchive.save(context,page(video,listOf(row("r1","c0")),total=1),0,"c0")
        val first=OfflineCommentArchive.window(context,account,video)!!
        assertEquals(500,first.snapshot.rows.size);assertEquals("c0",first.snapshot.rows[0].id)
        assertEquals("r1",first.snapshot.rows[1].id);assertEquals(500,first.next)
        val second=OfflineCommentArchive.window(context,account,video,first.next!!)!!
        assertEquals(listOf("c499","c500"),second.snapshot.rows.map{it.id});assertNull(second.next)
        assertEquals(501,first.snapshot.total)
    }
    @Test fun moreThan100VideosDoNotEvictOrRefuseTheNextVideo() {
        for(i in 0..101)OfflineCommentArchive.save(context,page("many-$i",listOf(row("c"))),0)
        assertNotNull(OfflineCommentArchive.window(context,account,"many-0"))
        assertNotNull(OfflineCommentArchive.window(context,account,"many-101"))
    }
    @Test fun cancellationAndMissingPageNeverEraseEarlierCache() {
        val p=page("cancel",listOf(row("c")))
        OfflineCommentArchive.save(context,p,0)
        assertThrows(IllegalStateException::class.java){OfflineCommentArchive.save(context,p.copy(rows=listOf(row("new"))),0,active={false})}
        assertEquals(p.rows,OfflineCommentArchive.page(context,account,p.video,0)!!.rows)
        assertNull(OfflineCommentArchive.page(context,account,p.video,99))
        assertEquals("missing",OfflineCommentArchive.state(context,account,p.video))
    }
    @Test fun translationsAreStoredWithExactOriginalAndReplyIdentity() {
        val p=page("translation",listOf(row("c",translation=null)))
        OfflineCommentArchive.save(context,p,0)
        OfflineCommentArchive.updateTranslation(context,p,p.rows[0],"zh-hans","已翻译")
        val r=OfflineCommentArchive.page(context,account,p.video,0)!!.rows.single()
        assertEquals("source-c",r.source);assertEquals("已翻译",r.translation)
        assertNull(OfflineCommentArchive.page(context,account,p.video,0,"other-root"))
    }
    @Test fun incompleteCountsAndMissingTranslationsCannotBePresentedComplete() {
        val p=page("coverage",listOf(row("c").copy(replyCount=1)),total=2)
        OfflineCommentArchive.save(context,p,0)
        assertFalse(OfflineCommentArchive.coverage(context,account,p.video))
        OfflineCommentArchive.save(context,page(p.video,listOf(row("c2")),total=2),20)
        assertFalse(OfflineCommentArchive.coverage(context,account,p.video))
        OfflineCommentArchive.save(context,page(p.video,listOf(row("r","c"))),0,"c")
        assertTrue(OfflineCommentArchive.coverage(context,account,p.video))
        OfflineCommentArchive.status(context,account,p.video,"partial","offline")
        assertTrue(OfflineCommentArchive.window(context,account,p.video)!!.snapshot.truncated)
    }
    @Test fun rawReplyResponsesReopenAsRepliesAndKeepIndependentContinuationCursors() {
        val video = "raw-reply-parent"
        OfflineCommentArchive.save(context, page(video, listOf(row("root").copy(replyCount = 2)), true, 20, 3), 0)
        // Host's reply response uses depth=0 and no parent; archive owns the explicit request root.
        OfflineCommentArchive.save(context, page(video, listOf(row("reply1")), true, 20, 2), 0, "root")
        val read = OfflineCommentArchive.display(context, account, video, 200)!!.snapshot
        assertEquals(listOf("root", "reply1"), read.rows.map { it.id })
        assertEquals("root", read.rows[1].parentId); assertEquals(1, read.rows[1].depth)
        assertTrue(read.hasMore); assertEquals(20L, read.nextCursor)
        assertTrue(read.replyCursors.getValue("root").hasMore)
        assertEquals(20L, read.replyCursors.getValue("root").next)
        OfflineCommentArchive.save(context, page(video, listOf(row("reply2")), false, 40, 2), 20, "root")
        val reopened = OfflineCommentArchive.display(context, account, video, 200)!!.snapshot
        assertEquals(3, reopened.rows.size)
        assertFalse(reopened.replyCursors.getValue("root").hasMore)
        assertTrue(reopened.hasMore)
    }
    @Test fun addingOnlineMetadataDoesNotEraseAlreadySavedMediaOrTranslations() {
        val asset = OfflineCommentData.Media("c".repeat(64), OfflineCommentData.MediaKind.IMAGE, listOf("https://p16.tiktokcdn.com/image.png"))
        val existing = row("same").copy(media = listOf(asset), mediaKnown = true)
        OfflineCommentArchive.save(context, page("retain-rich", listOf(existing)), 0)
        OfflineCommentArchive.save(context, page("retain-rich", listOf(existing.copy(translation = null, language = "", media = emptyList()))), 0)
        val read = OfflineCommentArchive.page(context, account, "retain-rich", 0)!!.rows.single()
        assertEquals("译文", read.translation); assertEquals(listOf(asset), read.media)
    }


    private fun dropPage(video: String, cursor: Long, root: String = "") {
        val dir = java.io.File(context.noBackupFilesDir, "toki-offline-comments-v2/" + CommentSnapshotStore.key(account, video))
        val pages = org.json.JSONObject(java.io.File(dir, "index.json").readText()).getJSONObject("pages")
        val key = pages.keys().asSequence().single {
            pages.getJSONObject(it).getLong("cursor") == cursor && pages.getJSONObject(it).getString("root") == root
        }
        check(java.io.File(dir, "$key.bin").delete())
    }
    @Test fun missingSecondPageCanBeReplacedWithoutLosingTheTranslatedFirstPage() {
        val video = "lost-second"
        val old = page(video, listOf(row("a")), true, 20L, 2L)
        val later = page(video, listOf(row("b")), total = 2L)
        OfflineCommentArchive.save(context, old, 0)
        OfflineCommentArchive.save(context, later, 20)
        dropPage(video, 20)
        val hole = OfflineCommentArchive.inspect(context, account, video, OfflineCommentBudget.Quotas())
        assertEquals(OfflineCommentArchive.Page(20, ""), hole.missing)
        assertEquals(listOf("a"), hole.window!!.snapshot.rows.map { it.id })
        assertNull(OfflineCommentArchive.page(context, account, video, 20))
        OfflineCommentArchive.save(context, later, 20)
        val result = OfflineCommentArchive.scoped(context, account, video, OfflineCommentBudget.Quotas())!!
        assertEquals(listOf("a","b"), result.snapshot.rows.map { it.id })
        assertEquals("译文", result.snapshot.rows.first().translation)
    }


    @Test fun missingReplyAndMissingFirstPageNeverPassAnAudit() {
        val limits = OfflineCommentBudget.Quotas(3, 2, 2)
        val video = "hole"
        OfflineCommentArchive.save(context, page(video, listOf(row("a").copy(replyCount = 3, mediaKnown = true))), 0)
        OfflineCommentArchive.save(context, page(video, listOf(row("b", "a").copy(mediaKnown = true))), 0, "a")
        dropPage(video, 0, "a")
        val missing = OfflineCommentArchive.inspect(context, account, video, limits)
        assertEquals(OfflineCommentArchive.Page(0, "a"), missing.missing)
        assertTrue(missing.window!!.hasFirstPage)
        assertEquals(OfflineCommentDownloadProgress.Coverage.SHORT_REPLIES,
            OfflineCommentDownloadProgress.assess(missing.window, limits, org.json.JSONObject()))
        dropPage(video, 0)
        val empty = OfflineCommentArchive.inspect(context, account, video, limits)
        assertEquals(OfflineCommentArchive.Page(0, ""), empty.missing)
        assertNull(empty.window)
    }

    @Test fun corruptPageIsNotAnAbsentPageAndCannotBeSilentlyOverwritten() {
        val video = "corrupt"
        val original = page(video, listOf(row("a")))
        OfflineCommentArchive.save(context, original, 0)
        val dir = java.io.File(context.noBackupFilesDir, "toki-offline-comments-v2/" + CommentSnapshotStore.key(account, video))
        val file = dir.listFiles()!!.single { it.extension == "bin" }
        file.writeBytes(byteArrayOf(5, 6))
        assertTrue(runCatching { OfflineCommentArchive.save(context, original, 0) }.isFailure)
        assertArrayEquals(byteArrayOf(5, 6), file.readBytes())
    }

    @Test fun theLastStoredOffsetsBoundRecoveryIndependentlyForMainAndReplyPages() {
        val video = "cursor-bounds"
        val root = row("a").copy(replyCount = 5, mediaKnown = true)
        val q = OfflineCommentBudget.Quotas(50, 10, 10)
        fun save(cursor: Long, next: Long, thread: String = "") {
            val rows = if (thread.isEmpty()) listOf(root) else listOf(row("child", thread).copy(mediaKnown = true))
            OfflineCommentArchive.save(context, page(video, rows, true, next, 10), cursor, thread)
        }
        save(40, 40)
        save(0, 40)
        save(15, 10, "a")
        save(0, 15, "a")
        val audit = OfflineCommentArchive.inspect(context, account, video, q)
        assertNull(audit.missing)
        val win = audit.window!!
        assertEquals(40L, win.lastMainCursor)
        assertEquals(15L, win.lastReplyCursors["a"])
        val job = org.json.JSONObject().put("sourceReady",true).put("translationReady",true)
            .put("state","partial").put("sourceNoGrowth",3).put("cursor",0L)
            .put("stalledReplies", org.json.JSONObject().put("a",true))
        assertFalse(OfflineCommentDownloadProgress.resumeLegacyStall(job,win,q))
        save(15, 30, "a")
        val fixed = OfflineCommentArchive.inspect(context, account, video, q).window!!
        assertTrue(OfflineCommentDownloadProgress.resumeLegacyStall(job,fixed,q))
        assertTrue(job.getBoolean("rootPhase"))
        assertTrue(job.getBoolean("sourceIncomplete"))
        assertEquals(30L,job.getJSONArray("roots").getJSONObject(0).getLong("cursor"))
    }

    @Test fun twentyPendingPageCommitsDoNotRewriteUnchangedManifest() {
        val video = "pending-noop"
        val dir = java.io.File(context.noBackupFilesDir, "toki-offline-comments-v2/" + CommentSnapshotStore.key(account, video))
        val index = java.io.File(dir, "index.json")
        fun status(limit: Int = 50, limited: Boolean = false) =
            OfflineCommentArchive.sourceStatus(context, account, video, limit, limited, "pending")
        var redundant = 0
        repeat(20) { i ->
            OfflineCommentArchive.save(context, page(video, listOf(row("c$i"))), i.toLong(), verifiedReplyTotals = true)
            assertTrue(index.setLastModified(1000000L))
            val timestamp = index.lastModified()
            status()
            if (i > 0 && index.lastModified() != timestamp) redundant++
        }
        assertEquals(0, redundant)
        assertEquals(20, OfflineCommentArchive.window(context, account, video)!!.snapshot.rows.size)
        status(60, true)
        fun meta() = org.json.JSONObject(index.readText())
        assertEquals(60, meta().getInt("cacheLimit"))
        assertTrue(meta().getBoolean("limited"))
        OfflineCommentArchive.status(context, account, video, "failed", "retry")
        status(60, true)
        assertEquals("", meta().getString("detail"))
        assertEquals("pending", meta().getString("state"))
        status(60, false)
        assertFalse(meta().getBoolean("limited"))
        index.writeText(meta().apply { remove("limited"); remove("detail") }.toString())
        status(60)
        assertFalse(meta().getBoolean("limited"))
        assertEquals("", meta().getString("detail"))
    }


    @Test fun lastMainCountIsIndependentOfPeakAndReplyTotals() {
        val video = "peak-versus-last"
        fun root(id: String) = row(id).copy(mediaKnown = true)
        OfflineCommentArchive.save(context, page(video, listOf(root("c")), true, 20L, 8), 0)
        OfflineCommentArchive.save(context, page(video, listOf(root("d")), total = 2), 20)
        OfflineCommentArchive.save(context, page(video, listOf(row("r","c").copy(mediaKnown = true)), total = 85), 0, "c")
        val limit = OfflineCommentBudget.Quotas(20, 20, 10)
        val window = OfflineCommentArchive.scoped(context, account, video, limit)!!
        assertEquals(8L, window.snapshot.total)
        assertEquals(2L, window.lastMainTotal)
        assertEquals(OfflineCommentDownloadProgress.Coverage.SHORT_MAIN,
            OfflineCommentDownloadProgress.assess(window, limit, org.json.JSONObject()))
        val job = org.json.JSONObject()
        OfflineCommentDownloadProgress.recordCoverage(job, OfflineCommentDownloadProgress.Coverage.SHORT_MAIN, window)
        assertEquals("lower", job.getString("endComparison"))
    }

    @Test fun verifiedMainSkipsOldRepliesExceptForMissingMedia() {
        val video = "metadata-check"
        val archive = OfflineCommentArchive
        val main = row("a").copy(mediaKnown = true)
        val reply = row("r","a")
        archive.save(context, page(video, listOf(main)), 0L, verifiedReplyTotals = true)
        archive.save(context, page(video, listOf(reply)), 4L, "a")
        fun pending(selected: List<OfflineCommentData.Row>) =
            archive.metadataPage(context, account, video, 20, selected = selected)
        assertEquals(OfflineCommentArchive.Page(4L, "a"), pending(listOf(main, reply)))
        val selected = listOf(main, reply.copy(mediaKnown = true))
        assertNull(pending(selected))
        val other = row("b").copy(mediaKnown = true)
        archive.save(context, page(video, listOf(other)), 10L)
        assertEquals(OfflineCommentArchive.Page(10L, ""), pending(selected + other))
        assertNull(pending(selected))
    }

}
