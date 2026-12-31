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
        fun LJJIII(view: Any, pkg: Any)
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
        override fun LJJIII(view: Any, pkg: Any) { downloads++ }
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

    class Screen
    class Post
    interface Native {
        fun key(): String
        fun enable(): Boolean
    }
    class Photo(val LL: Screen, var LLJJIII: Post, var allowed: Boolean = true) : Native {
        override fun key() = "save_photo"
        override fun enable() = allowed
    }
    class Video(val LL: Screen, val LLJJIII: Post) : Native {
        override fun key() = "save"
        override fun enable() = true
    }
    open class Base(var LL: Native) : Native {
        override fun key() = LL.key()
        override fun enable() = LL.enable()
    }
    class Wrapper(action: Native, var allowed: Boolean = true) : Base(action) {
        override fun enable() = allowed && super.enable()
    }

    private fun resolver(wrapper: Class<*>? = Wrapper::class.java) = PanoramaSaveBinding(
        Native::class.java, Screen::class.java, Post::class.java, mapOf(
            Photo::class.java to "save_photo", Video::class.java to "save"
        ), wrapper, Base::class.java
    )

    @Test fun wrapperIsTheMenuItemButTheOriginalPhotoSuppliesThePost() {
        val screen = Screen()
        val post = Post()
        val wrapped = Wrapper(Photo(screen, post))
        val items = listOf(null, "copy", wrapped, "report")
        val binding = requireNotNull(resolver().select(items))
        assertSame(screen, binding.activity)
        assertSame(post, binding.post)
        assertSame(wrapped, binding.entry)
        val result = PanoramaAction.append(items, { it === binding.entry }) { "panorama" }
        assertEquals(listOf(null, "copy", wrapped, "panorama", "report"), result)
        assertEquals(4, items.size)
    }

    @Test fun eitherDisabledActionSuppressesTheEntryAndRevokesAnExistingClick() {
        val photo = Photo(Screen(), Post())
        val wrapped = Wrapper(photo)
        val items = listOf(wrapped)
        val binding = requireNotNull(resolver().select(items))
        wrapped.allowed = false
        assertNull(resolver().select(items))
        assertFalse(binding.enabled())
        wrapped.allowed = true
        photo.allowed = false
        assertNull(resolver().select(items))
        assertFalse(binding.enabled())
    }

    @Test fun reboundDelegateAndChangedPostInvalidateOldEntry() {
        val photo = Photo(Screen(), Post())
        val wrapped = Wrapper(photo)
        val binding = requireNotNull(resolver().select(listOf(wrapped)))
        wrapped.LL = Photo(photo.LL, photo.LLJJIII)
        assertFalse(binding.enabled())
        wrapped.LL = photo
        assertTrue(binding.enabled())
        photo.LLJJIII = Post()
        assertFalse(binding.enabled())
    }

    @Test fun preferPhotoOnlyForTheSamePostAndScreen() {
        val photo = Photo(Screen(), Post())
        val video = Video(photo.LL, photo.LLJJIII)
        val wrapped = Wrapper(photo)
        val resolver = resolver()
        assertSame(wrapped, resolver.select(listOf(video, wrapped))?.entry)
        assertSame(wrapped, resolver.select(listOf(wrapped, video))?.entry)
        assertNull(resolver.select(listOf(wrapped, Video(Screen(), photo.LLJJIII))))
        assertNull(resolver.select(listOf(wrapped, Video(photo.LL, Post()))))
        assertNull(resolver.select(listOf(wrapped, photo)))
        wrapped.allowed = false
        assertNull(resolver.select(listOf(wrapped, video)))
    }

    @Test fun unknownWrappersAndMissingNativeSavesNeverGuessFromALabel() {
        val photo = Photo(Screen(), Post())
        val resolver = resolver()
        assertNull(resolver.select(listOf("save_photo", "save", null)))
        assertNull(resolver.select(listOf(Base(photo))))
        assertNull(resolver.select(listOf(Wrapper(Wrapper(photo)))))
        assertNull(resolver(null).select(listOf(Wrapper(photo))))
        assertSame(photo, resolver(null).select(listOf(photo))?.entry)
    }

    @Test fun alternateViewClickOpensThePickerAndNeverDelegatesToNativeDownload() {
        val save = Save("menu")
        val entry = inject(listOf(save))[1] as Action
        entry.LJJIII(this, this)
        assertEquals(listOf("menu"), opened)
        assertEquals(0, save.downloads)
    }
}
