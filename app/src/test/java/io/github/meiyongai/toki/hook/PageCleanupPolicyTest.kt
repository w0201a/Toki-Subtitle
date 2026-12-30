package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class PageCleanupPolicyTest {
    private val searchSurfaces = setOf(PageCleanupItem.SEARCH_DETAIL_BAR, PageCleanupItem.SEARCH_SUGGESTIONS,
        PageCleanupItem.SEARCH_TRENDS, PageCleanupItem.SEARCH_HISTORY)
    private val inboxSurfaces = setOf(PageCleanupItem.INBOX_ACCOUNTS, PageCleanupItem.INBOX_HORIZONTAL,
        PageCleanupItem.INBOX_FILTER_GUIDE, PageCleanupItem.INBOX_FOLLOW_GUIDE, PageCleanupItem.INBOX_CONTACTS, PageCleanupItem.INBOX_BANNER, PageCleanupItem.INBOX_ARCHIVE_GUIDE)

    @Test fun allControlsDefaultOffAndIndependentOfNavigationAndStartupSensitiveHooks() {
        val keys = PageCleanupItem.entries.map { it.key }
        assertEquals(21, keys.size); assertEquals(keys.size, keys.toSet().size)
        assertEquals(keys, ConfigSchema.featureSwitches.getValue("PageCleanupHook"))
        for (key in keys) {
            assertFalse(ConfigSchema.booleanDefault(key))
            val config = ConfigSnapshot(mapOf(key to true), 1L)
            assertEquals(listOf(key), keys.filter { config.boolean(it) })
            val plan = HostFeaturePlan(config)
            assertEquals(setOf("PageCleanupHook"), plan.directHostFeatures)
            assertFalse(plan.requiresScan)
            assertFalse(plan.requiresRestart("PageCleanupHook", config))
            val late = HostFeaturePlan(ConfigSnapshot(emptyMap(), 0L))
            assertEquals(listOf("PageCleanupHook"), late.liveCandidates(config))
            assertTrue(HostFeaturePlan.liveSymbols(late.liveCandidates(config)).isEmpty())
            assertTrue(late.admitLive("PageCleanupHook"))
            assertTrue(late.apply(config).boolean(key))
            late.reject("PageCleanupHook"); assertFalse(late.apply(config).boolean(key))
        }
    }
    private class Guide { fun n0() = Unit }
    private class Bar {
        @JvmField val LJFF = Guide()
        fun LIZLLL(callback: () -> Unit) = callback()
        fun LJ(info: String) = info
    }
    @Suppress("UNUSED_PARAMETER")
    private class Component {
        private val bar = Bar()
        fun zq() = bar
        fun Vq(source: String, requested: Boolean) = Unit
        fun Lq(update: Boolean) = Unit
    }

    @Test fun guideSkipsBothLoadingPathsOnlyWhileEnabled() {
        val gate = RepostGuideLoading()
        val entries = RepostGuideLoading.entries(Component::class.java, Bar::class.java, Guide::class.java, Function0::class.java)
        assertEquals(listOf("Vq", "LIZLLL"), entries.map { it.name })
        var called = 0
        fun visit() = entries.forEach { gate.load { called++; null } }
        visit()
        assertEquals(2, called)
        gate.configure(true)
        visit()
        assertEquals(2, called)
        gate.configure(false)
        visit()
        assertEquals(4, called)
    }

    @Test fun guideRejectsMismatchedControllerWidgetAndCallback() {
        fun resolve(controller: Class<*> = Bar::class.java, guide: Class<*> = Guide::class.java,
                    callback: Class<*> = Function0::class.java) =
            RepostGuideLoading.entries(Component::class.java, controller, guide, callback)
        assertThrows(IllegalArgumentException::class.java) { resolve(controller = Any::class.java) }
        assertThrows(IllegalArgumentException::class.java) { resolve(guide = Any::class.java) }
        assertThrows(NoSuchMethodException::class.java) { resolve(callback = Runnable::class.java) }
    }

    @Test fun layoutItemsUseTheirOwnPageAndSkipLegacyComponentResolution() {
        val surfaces = PageCleanupItem.entries.filter { it.surface }
        assertEquals(searchSurfaces + inboxSurfaces + PageCleanupItem.VIDEO_REPOST_GUIDE + PageCleanupItem.VIDEO_REPOST_INFO, surfaces.toSet())
        assertTrue(searchSurfaces.all { it.group == PageCleanupGroup.SEARCH })
        assertTrue(inboxSurfaces.all { it.group == PageCleanupGroup.INBOX })
        for (item in surfaces) {
            assertNull(PageCleanupContract.resolve(item, javaClass.classLoader!!))
            assertEquals(when (item) {
                PageCleanupItem.VIDEO_REPOST_GUIDE, PageCleanupItem.VIDEO_REPOST_INFO -> setOf("classes5.dex", "classes6.dex", "classes12.dex", "classes13.dex", "classes26.dex")
                in searchSurfaces -> setOf("classes34.dex")
                else -> setOf("classes11.dex")
            },
                PageCleanupCodeGate.required(item))
        }
    }
    @Test fun eachComponentNeedsItsOwnInspectedDexSetAndMissingCodeKeepsNativeUi() {
        assertTrue(PageCleanupCodeGate.supported(emptySet()).isEmpty())
        assertTrue(PageCleanupCodeGate.supported(setOf("classes13.dex")).isEmpty())
        assertTrue(PageCleanupCodeGate.supported(setOf("classes26.dex")).isEmpty())
        val guide = PageCleanupItem.VIDEO_REPOST_GUIDE
        val required = PageCleanupCodeGate.required(guide)
        required.forEach { assertFalse(guide in PageCleanupCodeGate.supported(required - it)) }
        assertEquals(setOf(guide, PageCleanupItem.VIDEO_REPOST_INFO), PageCleanupCodeGate.supported(required))
        val search = PageCleanupCodeGate.supported(setOf("classes34.dex"))
        assertEquals(searchSurfaces + PageCleanupItem.SEARCH_VOICE, search)
        assertEquals(search + PageCleanupItem.SEARCH_TAKO,
            PageCleanupCodeGate.supported(setOf("classes8.dex", "classes34.dex")))
        assertTrue(PageCleanupCodeGate.supported(setOf("classes8.dex")).isEmpty())
        val follow = setOf("classes27.dex", "classes10.dex")
        assertEquals(setOf(PageCleanupItem.LIVE_FOLLOW_BOTTOM, PageCleanupItem.LIVE_FOLLOW_PIN), PageCleanupCodeGate.supported(follow))
        assertFalse(PageCleanupItem.LIVE_GIFT_GUIDE in PageCleanupCodeGate.supported(follow))
        assertTrue(PageCleanupCodeGate.supported(setOf("classes27.dex")).isEmpty())
        assertEquals(inboxSurfaces + PageCleanupItem.INBOX_SHOP_MIGRATION,
            PageCleanupCodeGate.supported(setOf("classes11.dex")))
    }
    @Test fun giftTraysNeedTheirOwnComponentCodeAndTheInspectedWidgetRootBase() {
        val gift = setOf(PageCleanupItem.LIVE_GIFT_GUIDE, PageCleanupItem.LIVE_GIFT_TRAY, PageCleanupItem.LIVE_EXTENDED_GIFT_TRAY)
        assertEquals(gift, PageCleanupCodeGate.supported(setOf("classes30.dex", "classes10.dex")))
        assertTrue(PageCleanupCodeGate.supported(setOf("classes30.dex")).isEmpty())
        for (item in gift) assertEquals(setOf("classes30.dex", "classes10.dex"), PageCleanupCodeGate.required(item))
    }

}
