package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test

class PanoramaActionTest {
    interface Action {
        fun key(): String
        fun enable(): Boolean
        fun LJIIJ(): String
        fun LJII(): Int
        fun LJIIZILJ(view: Any)
        fun LJJIJIL(context: Any, pkg: Any)
        fun LJJIL(pkg: Any)
        fun LJJJJJ(view: Any, pkg: Any)
        fun LJJJLZIJ(view: Any, pkg: Any)
        fun LJJLI(context: Any, pkg: Any)
        fun LJIILIIL(context: Any, pkg: Any)
    }

    private class Save(val post: String) : Action {
        var downloads = 0
        var allowed = true
        override fun key() = "save_photo"
        override fun enable() = allowed
        override fun LJIIJ() = "Save"
        override fun LJII() = 8
        override fun LJIIZILJ(view: Any) { error("original label") }
        override fun LJJIJIL(context: Any, pkg: Any) { error("impression") }
        override fun LJJIL(pkg: Any) { error("bind") }
        override fun LJJJJJ(view: Any, pkg: Any) { downloads++ }
        override fun LJJJLZIJ(view: Any, pkg: Any) { downloads++ }
        override fun LJJLI(context: Any, pkg: Any) { downloads++ }
        override fun LJIILIIL(context: Any, pkg: Any) { downloads++ }
    }

    private val opened = mutableListOf<String>()
    private var label = ""
    private fun inject(items: List<*>) = PanoramaAction.append(items, { it is Save }) {
        val save = it as Save
        if (!save.allowed) null else PanoramaAction(save, "合并全景图", { _, text -> label = text },
            save::enable) { opened.add(save.post) }.create(Action::class.java)
    }

    @Test fun insertBesideSaveAndLeaveTheOriginalListUntouched() {
        val save = Save("favorite")
        val input = listOf("share", save, "report")
        val result = inject(input)
        assertEquals(3, input.size)
        assertEquals(4, result.size)
        assertSame(save, result[1])
        assertEquals("report", result[3])
        assertSame(result, inject(result))
        val item = result[2] as Action
        assertNotEquals(save.key(), item.key())
        assertTrue(item == item)
        assertNotEquals(save, item)
        assertEquals(save.LJII(), item.LJII())
        assertEquals("合并全景图", item.LJIIJ())
        save.LJIILIIL(this, this)
        assertEquals(1, save.downloads)
        assertTrue(opened.isEmpty())
    }

    @Test fun hiddenDisabledOrAmbiguousSavesAreNotReplaced() {
        val noSave = listOf("copy", null)
        val disabled = listOf(Save("one").apply { allowed = false })
        val ambiguous = listOf(Save("one"), Save("two"))
        for (input in listOf(noSave, disabled, ambiguous)) assertSame(input, inject(input))
    }

    @Test fun bindingAndImpressionsDoNotOpenPickerOrDownload() {
        val save = Save("timeline")
        val item = inject(listOf(save))[1] as Action
        item.LJIIZILJ(this)
        item.LJJIL(this)
        item.LJJIJIL(this, this)
        assertEquals("合并全景图", label)
        assertTrue(opened.isEmpty())
        assertEquals(0, save.downloads)
    }

    @Test fun eachClickUsesOnlyItsMenusPost() {
        val posts = listOf("favorite", "repost", "profile", "detail").map(::Save)
        val items = posts.map { inject(listOf(it))[1] as Action }
        items[2].LJJJJJ(this, this)
        items[0].LJJJLZIJ(this, this)
        items[1].LJJLI(this, this)
        items[3].LJIILIIL(this, this)
        assertEquals(listOf("profile", "favorite", "repost", "detail"), opened)
        assertTrue(posts.all { it.downloads == 0 })
    }

    @Test fun recheckEnabledStateAtClick() {
        val save = Save("cancelled")
        val item = inject(listOf(save))[1] as Action
        save.allowed = false
        assertFalse(item.enable())
        item.LJJJJJ(this, this)
        item.LJIILIIL(this, this)
        assertTrue(opened.isEmpty())
        assertEquals(0, save.downloads)
    }
}
