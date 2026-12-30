package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.PageCleanupItem.*
import org.junit.Assert.*
import org.junit.Test

class PageSurfacePolicyTest {
    private fun target(anchor: String, direct: String = "", nested: String = "", inbox: Boolean = false,
        middle: Boolean = false, horizontal: Boolean = false) = PageSurfacePolicy.target(anchor,
        direct.split(" ").toSet(), nested.split(" ").toSet(), inbox, middle, horizontal)

    @Test fun detailBarLeavesBackAndOtherSearchLayoutsIntact() {
        assertEquals(SEARCH_DETAIL_BAR, target("o9i", "o9k tv_bar_search", "tv_search_sug_word"))
        assertNull(target("btu", "o9k tv_bar_search", "tv_search_sug_word"))
        assertNull(target("o9i", "mew mf7 m64"))
        assertNull(target("o9i", "tv_search_find d2v"))
        assertNull(target("lmj", "o9k tv_bar_search", "tv_search_sug_word"))
    }
    @Test fun historyRequiresMiddlePageAndSuggestionsRequireTheirOwnHeading() {
        assertEquals(SEARCH_HISTORY, target("k9q", middle = true))
        assertNull(target("k9q"))
        assertNull(target("ll4", middle = true))
        assertEquals(SEARCH_SUGGESTIONS, target("js6", "js2 js_", "jsk"))
        assertNull(target("js6", "js2 js_"))
    }
    @Test fun fixedHeadingsDoNotConfuseSearchHistoryWithHotSearchesOrAccounts() {
        for (label in listOf(" 热门搜索 ", "熱門搜尋", "热搜", "TikTok 热门搜索", "Hot searches"))
            assertEquals(SEARCH_TRENDS, PageSurfacePolicy.heading(label))
        for (label in listOf("推荐账号", "推薦帳號", "Suggested accounts")) {
            assertTrue(PageSurfacePolicy.accountHeading(label))
            assertNull(PageSurfacePolicy.heading(label))
        }
        for (label in listOf("历史搜索", "搜索历史", "熱門搜尋記錄", "Trending searches yesterday", "全部消息")) {
            assertFalse(PageSurfacePolicy.accountHeading(label))
            assertNull(PageSurfacePolicy.heading(label))
        }
        assertTrue(CleanupDiscovery.valid("video", "video_repost_guide"))
        assertTrue(CleanupDiscovery.valid("video", "video_repost_info"))
        assertEquals(VIDEO_REPOST_INFO, DiscoverySelection.page("video:video_repost_info"))
        assertFalse(CleanupDiscovery.valid("video", "tv_upvote"))
        assertEquals(VIDEO_REPOST_GUIDE, DiscoverySelection.page("video:video_repost_guide"))
    }
    @Test fun inboxGuideRootsDoNotDependOnText() {
        assertEquals(INBOX_FILTER_GUIDE, target("y9u", "y9v y9t", inbox = true))
        assertEquals(INBOX_FOLLOW_GUIDE, target("iz9", "iz9 iz7", "iz8 izb iza", inbox = true))
        assertEquals(INBOX_ARCHIVE_GUIDE, target("bki", "bki bkg bkh", inbox = true))
        assertNull(target("iz9", "iz9 iz7", "iz8"))
        assertNull(target("bki", "bki bkg"))
    }
    @Test fun inboxGuidesCannotHideCardsOnOtherPages() {
        assertNull(target("y9u", "y9v y9t"))
        assertNull(target("iz9", "iz9 iz7", "iz8 izb iza"))
        assertNull(target("bki", "bki bkg bkh"))
    }
    @Test fun contactPromptsNeverUseTheAccountOrRailSelection() {
        assertEquals(INBOX_CONTACTS, target("r3q", "r3q r3c r4_ r3f ih2", inbox = true))
        assertEquals(INBOX_CONTACTS, target("r3q", "r3q r3b", "r4_ r3f ubv ih2", inbox = true))
        assertEquals(INBOX_CONTACTS, target("r3q", "r3q r3b ih2 r3c hmq", "r4_ r3f", inbox = true))
        assertNull(target("r3q", "r3q r3b", "r4_ r3f", inbox = true))
        assertNull(target("r3q", "r3q r3c r4_ r3f ih2"))
        assertNull(target("r3q", "r3q r3c r4_ r3f", inbox = true))
        assertEquals(INBOX_BANNER, target("l90", "l90 l93 l91 l95", "l94 l92", inbox = true))
        assertNull(target("l90", "l90 l93 l91", "l94 l92", inbox = true))
        assertNull(target("l90", "l90 l93 l91 l95", "l94 l92"))
        for (label in listOf("同步通讯录", "尋找聯絡人", "Sync your contacts", "Find contacts on TikTok")) {
            assertEquals(INBOX_CONTACTS, PageSurfacePolicy.banner(label))
        }
        assertEquals(INBOX_BANNER, PageSurfacePolicy.banner("Discover what's new"))
        assertNull(PageSurfacePolicy.banner(null))
        assertNull(PageSurfacePolicy.banner(" "))
    }
    @Test fun searchSectionsNeverInferFromAnUnrelatedHeadingOrSlot() {
        for (heading in listOf(" 热榜 ", "TikTok 熱榜", "熱搜榜", "TikTok 熱搜榜", "TikTok熱門榜", "Trending on TikTok", "TRENDING SEARCHES"))
            assertEquals(SEARCH_TRENDS, PageSurfacePolicy.heading(heading))
        for (heading in listOf("猜你喜欢", "猜你喜歡", "猜您喜歡", " 猜您喜欢 ", "You may like"))
            assertEquals(SEARCH_SUGGESTIONS, PageSurfacePolicy.heading(heading))
        for (heading in listOf("search trending today", "搜索历史", "搜尋紀錄", "猜您喜歡的歌曲", "For you", "", "榜", "x".repeat(70)))
            assertNull(PageSurfacePolicy.heading(heading))
        for (id in PageSurfacePolicy.searchSlots + PageSurfacePolicy.searchRoots)
            assertNull(target(id, middle = true))
    }
    @Test fun onlyConfirmedInboxItemsDirectlyUnderInboxListsCanBeResized() {
        for (item in listOf(INBOX_HORIZONTAL, INBOX_FOLLOW_GUIDE, INBOX_FILTER_GUIDE,
            INBOX_CONTACTS, INBOX_BANNER, INBOX_ARCHIVE_GUIDE, INBOX_ACCOUNTS, INBOX_SHOP_MIGRATION)) {
            for (list in listOf("l7k", "l7t")) assertTrue(PageSurfacePolicy.inboxRow(item, list))
            for (parent in listOf("izc", "w22", "uz0", "ll4", null))
                assertFalse(PageSurfacePolicy.inboxRow(item, parent))
        }
        for (item in listOf(SEARCH_HISTORY, SEARCH_TRENDS, SEARCH_SUGGESTIONS, LIVE_GIFT_TRAY, LIVE_FOLLOW_PIN))
            assertFalse(PageSurfacePolicy.inboxRow(item, "l7k"))
    }
    @Test fun repeatedCollapseRetainsOriginalSizeAndAcceptsLaterHostMeasurements() {
        val zero = PageSurfacePolicy.RowSize(0, 0, 0)
        for (height in listOf(477, 243, -1, -2, 0)) {
            val initial = PageSurfacePolicy.RowSize(height, 4, 8)
            assertEquals(initial, initial.withHostChanges(zero).withHostChanges(zero))
            assertEquals(PageSurfacePolicy.RowSize(316, 4, 12),
                initial.withHostChanges(PageSurfacePolicy.RowSize(316, 0, 12)).withHostChanges(zero))
        }
    }
    @Test fun accountsRequireInboxAndDoNotMatchOrdinaryMessages() {
        assertEquals(INBOX_ACCOUNTS, target("d_e", "d_e d_f d_g", "d_i d_h", inbox = true))
        assertEquals(INBOX_ACCOUNTS, target("klb", "tv_title tv_more klb", inbox = true))
        assertNull(target("d_e", "d_e d_f d_g", "d_i d_h"))
        assertNull(target("klb", "tv_title tv_more", inbox = true))
        assertNull(target("uz0", "uz0 nhw", inbox = true))
        assertNull(target("w22", "w20 wk8 gf_", inbox = true, horizontal = true))
        assertNull(target("uz0", "uz0 w22", inbox = true, horizontal = true))
        assertNull(target("q8h", inbox = true))
    }
    private class Node(val key: String, vararg parts: Node) { val children = parts.toList() }

    private fun rail(anchor: Node, parent: Node, inbox: Boolean = true, horizontal: Boolean = true) =
        PageSurfacePolicy.resolve(anchor.key, anchor, parent, inbox, false, horizontal,
            Node::children, Node::key)?.first

    @Test fun f1zFollowsTheInboxRailWithoutTheOptionalAvatarOverlay() {
        val avatar = Node("wrm", Node("xln"))
        val card = Node("card", avatar, Node("q5o"), Node("u7z"), Node("wrs"))
        assertEquals(INBOX_HORIZONTAL, rail(avatar, card))
        assertEquals(INBOX_HORIZONTAL, rail(avatar, Node("card", avatar, Node("wrn"))))
        assertNull(rail(avatar, card, inbox = false))
        assertNull(rail(avatar, card, horizontal = false))
        for (missing in listOf("q5o", "u7z", "wrs")) {
            assertNull(rail(avatar, Node("card", *card.children.filter { it.key != missing }.toTypedArray())))
        }
        assertNull(rail(avatar, Node("card", avatar, Node("wrs"), Node("other", Node("q5o"), Node("u7z")))))
    }

    @Test fun invitationUsesOnlyTheSeparateBannerSwitch() {
        val body = Node("gfk", Node("gfe"), Node("gfm", Node("gfn"), Node("gfl")), Node("gff"))
        val dismiss = Node("gfh", Node("gfg"))
        val banner = Node("banner", body, dismiss)
        val match = PageSurfacePolicy.resolve("gfk", body, banner, true, false, false,
            Node::children, Node::key)
        assertEquals(INBOX_BANNER, match?.first)
        assertSame(banner, match?.second)
        assertNull(rail(body, banner, inbox = false))
        assertNull(rail(body, Node("banner", body, dismiss, Node("message"))))
        assertNull(rail(body, Node("banner", body, Node("gfh"))))
        val incomplete = Node("gfk", Node("gfe"), Node("gfm", Node("gfn")), Node("gff"))
        assertNull(rail(incomplete, Node("banner", incomplete, Node("gfh", Node("gfg"), Node("gfl")))))
    }

    @Test fun nameInsideTheCardIsNotASiblingOfTheCardRoot() {
        // 47.6.3 layouts c17/c1o, c18, c19/c1p, c1_. Only structural children are needed.
        for (card in listOf(
            Node("mhy", Node("bp0"), Node("pss", Node("tv_name"), Node("tv_plus"))),
            Node("mhy", Node("mb_"), Node("tv_name")),
            Node("mhy", Node("m24"), Node("mb7"), Node("tv_name")),
            Node("mhy", Node("bp0"), Node("tv_name"))
        )) {
            val row = Node("row", card)
            assertEquals(INBOX_HORIZONTAL, rail(card, row))
            assertNull(rail(card, row, inbox = false))
            assertNull(rail(card, row, horizontal = false))
        }
    }

    @Test fun cmeNeedsTheNameInsideItsOwnLabelGroup() {
        val avatar = Node("mb9")
        val card = Node("card", avatar, Node("mb8"), Node("o0o"), Node("u_z"),
            Node("pss", Node("tv_name"), Node("tv_plus")))
        assertEquals(INBOX_HORIZONTAL, rail(avatar, card))
        assertNull(rail(avatar, card, inbox = false))
        assertNull(rail(avatar, card, horizontal = false))
        assertNull(rail(avatar, Node("card", avatar, Node("mb8"), Node("o0o"), Node("u_z"),
            Node("pss", Node("tv_plus")), Node("other", Node("tv_name")))))
    }

    @Test fun aNeighborOrAnIncompleteCardCannotHideTheRow() {
        val empty = Node("mhy", Node("bp0"))
        assertNull(rail(empty, Node("row", empty, Node("tv_name"))))
        val partial = Node("mhy", Node("bp0"), Node("pss", Node("tv_name")))
        assertNull(rail(partial, Node("row", partial)))
        val unrelated = Node("mhy", Node("tv_name"))
        assertNull(rail(unrelated, Node("row", unrelated)))
    }

    @Test fun onlyInnerHorizontalRailMayBeSelected() {
        for (parts in listOf("l7v l7u l99 o0o u_z", "mb9 mb8 o0o tv_name",
            "bpv bwo u7q", "fgz fh0", "wrc wrr", "wrm wrn")) {
            val anchor = parts.substringBefore(' ')
            assertEquals(INBOX_HORIZONTAL, target(anchor, parts, inbox = true, horizontal = true))
            assertNull(target(anchor, parts, inbox = true))
            assertNull(target(anchor, parts, horizontal = true))
        }
        for (key in PageSurfacePolicy.inboxRoots) assertNull(target(key, inbox = true, horizontal = true))
    }
}
