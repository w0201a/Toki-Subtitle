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

}
