package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercise the actual reflection and TextView boundary, without loading any host code. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class CommentCellContractTest {
    class FoldingBody : TextView(RuntimeEnvironment.getApplication()) {
        var folded = false
        var full: CharSequence = ""
        @JvmField var LLLLII: CharSequence = ""
        fun getCollapsed(): Boolean = folded
        fun getOriginalText(): CharSequence = full
        fun collapse(complete: String) {
            folded = true
            full = complete
            LLLLII = complete.take(9) + "… 查看更多"
            text = LLLLII
        }
    }
    class Comment(val source: String)
    class Video(val aid: String)
    class Item(val comment: Comment)
    @Suppress("unused", "UNUSED_PARAMETER", "FunctionName")
    class Cell {
        @JvmField val LLLF = FoldingBody()
        private var current: Comment? = null
        fun J6(): Comment? = current
        fun p6() = Video("video")
        fun C8(suffix: String?) { LLLF.text = current?.source }
        fun s7(item: Item) { current = item.comment; C8(null) }
        fun t7(item: Item, payload: List<*>) { current = item.comment }
        fun unBind() { current = null }
        companion object {
            @JvmStatic fun H8(cell: Cell, text: CharSequence, suffix: String?, translated: Boolean, mask: Int) {
                check(mask == 0 && suffix == null)
                if (!translated) check(text == cell.J6()?.source)
                cell.LLLF.text = text
            }
        }
    }
    private fun contract(): CommentCellContract {
        val loader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String): Class<*> = when (name) {
                "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell" -> Cell::class.java
                "X.0FFQ" -> Item::class.java
                "X.0F8I" -> FoldingBody::class.java
                "com.ss.android.ugc.aweme.feed.model.Aweme" -> Video::class.java
                else -> super.loadClass(name)
            }
        }
        return CommentCellContract(loader, Comment::class.java) { _, _ -> error("unexpected action") }
    }

    @Test fun fullAndPayloadBindingsUseLiveItemAndRestoreThroughTheNativeBodyRenderer() {
        val adapter = contract()
        val cell = Cell()
        val comment = Comment("first")
        adapter.bindings.first().invoke(cell, Item(comment))
        assertSame(comment, adapter.model(cell))
        assertEquals("video", adapter.video(cell))
        assertTrue(adapter.render(cell, comment, null, "第一段"))
        assertEquals("第一段", cell.LLLF.text.toString())
        adapter.bindings.last().invoke(cell, Item(comment), emptyList<Any>())
        assertTrue(adapter.render(cell, comment, "第一段", "完整译文"))
        assertEquals("完整译文", cell.LLLF.text.toString())
        assertFalse(adapter.showSource(cell, comment, "旧译文", comment.source))
        assertTrue(adapter.showSource(cell, comment, "完整译文", comment.source))
        assertEquals("first", cell.LLLF.text.toString())
        assertTrue(adapter.render(cell, comment, null, "完整译文"))
        assertTrue(adapter.render(cell, comment, "完整译文", null))
        assertEquals("first", cell.LLLF.text.toString())
        adapter.unbind.invoke(cell)
        assertFalse(adapter.render(cell, comment, null, "迟到"))
        assertEquals("first", cell.LLLF.text.toString())
    }

    @Test fun neverPaintsAReplacementHiddenBodyOrTextChangedByTheUser() {
        val adapter = contract()
        val cell = Cell()
        val old = Comment("old")
        val next = Comment("next")
        cell.s7(Item(old))
        cell.s7(Item(next))
        assertFalse(adapter.render(cell, old, null, "旧译文"))
        assertEquals("next", cell.LLLF.text.toString())
        cell.LLLF.visibility = View.GONE
        assertFalse(adapter.bodyReady(cell))
        assertFalse(adapter.render(cell, next, null, "不应显示"))
        assertEquals(View.GONE, cell.LLLF.visibility)
        cell.LLLF.visibility = View.VISIBLE
        cell.LLLF.text = ""
        assertFalse(adapter.bodyReady(cell))
        cell.LLLF.text = next.source
        assertTrue(adapter.bodyReady(cell))
        assertTrue(adapter.render(cell, next, null, "预览"))
        cell.LLLF.text = "手动选择"
        assertFalse(adapter.render(cell, next, "预览", "完成"))
        assertFalse(adapter.render(cell, next, "预览", null))
        assertEquals("手动选择", cell.LLLF.text.toString())
    }

    @Test fun collapsedOriginalAndDelayedPartialUseCompleteNativeText() {
        val adapter = contract()
        val comment = Comment("long body ".repeat(180))
        val cell = Cell()
        cell.s7(Item(comment))
        cell.LLLF.collapse(comment.source)
        assertTrue(adapter.showing(cell, comment.source))
        val first = "第一段译文".repeat(30)
        assertTrue(adapter.render(cell, comment, null, first))
        cell.LLLF.collapse(first)
        assertTrue(adapter.showing(cell, first))
        val done = first + "第二段"
        assertTrue(adapter.render(cell, comment, first, done))
        cell.LLLF.collapse(done)
        assertTrue(adapter.showSource(cell, comment, done, comment.source))
    }

    @Test fun collapsedBodyRejectsSamePrefixAndStaleEditedText() {
        val adapter = contract()
        val comment = Comment("long body ".repeat(100))
        val cell = Cell()
        cell.s7(Item(comment))
        cell.LLLF.collapse(comment.source)
        assertFalse(adapter.showing(cell, comment.source + "edited"))
        cell.LLLF.text = "manual choice"
        assertFalse(adapter.showing(cell, comment.source))
        assertFalse(adapter.render(cell, comment, comment.source, "late"))
        cell.LLLF.text = cell.LLLF.LLLLII
        cell.LLLF.folded = false
        assertFalse(adapter.showing(cell, comment.source))
    }
}
