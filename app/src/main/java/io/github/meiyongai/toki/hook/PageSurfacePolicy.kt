package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.PageCleanupGroup
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem

/** 47.6.3 layout fingerprints. Never retain text. Compare only fixed section headings on verified cards. */
internal object PageSurfacePolicy {
    val inboxLists = setOf("l7k", "l7t")
    val inboxRoots = inboxLists + "izc"
    val searchRoots = setOf("uwn", "vmx", "ll4")
    val cardIds = setOf("l7v", "mhy", "mb9", "bpv", "fgz", "wrc", "wrm")
    val anchors = setOf("o9i", "js6", "k9q", "y9u", "iz9", "bki", "d_e", "klb", "r3q", "l90", "gfk") + cardIds
    val searchSlots = setOf("ux_", "y00", "ve8", "js5")
    val known = setOf("ljh", "ey3", "wb_guide", "wb_info_opt", "uhh", "v_touch_area", "tv_upvote") + anchors + inboxRoots + InboxAccountRows.ids + searchRoots + setOf(
        "o9k", "tv_search_sug_word", "tv_bar_search", "js2", "js_", "jsk", "iz7", "iz8", "izb", "iza",
        "y9v", "y9t", "bkg", "bkh", "d_f", "d_g", "d_i", "d_h", "tv_title", "tv_more", "l7u",
        "l99", "mb8", "o0o", "u_z", "tv_name", "bwo", "u7q", "fh0", "wrr", "wrn", "ux_", "o47",
        "l93", "l94", "l92", "l91", "l95", "r3c", "r4_", "r3f", "ih2", "r3b", "ubv", "hmq",
        "l96", "l7n", "cij", "h4n", "vu9", "dkw", "fvv",
        "bp0", "pss", "tv_plus", "m24", "mb_", "mb7", "wrs", "q5o", "u7z",
        "gfh", "gfe", "gfm", "gff", "gfn", "gfl", "gfg",
        "jrw", "v_status_bar", "l97", "l7l", "l7s", "ed7", "l9h", "u77", "ve8", "js5", "y00", "cp4", "xb0"
    )

    private val trends = setOf("热搜", "熱搜", "热门搜索榜", "熱門搜尋榜", "热搜排行", "熱門搜索", "热门搜尋",
        "tiktok 热门搜索", "tiktok 熱門搜尋", "trending topics", "top searches", "hot searches", "热榜", "搜索热榜", "抖音热榜", "热门搜索", "热搜榜", "tiktok 热搜榜", "tiktok热搜榜", "熱榜", "搜尋熱榜", "熱門搜尋",
        "熱搜榜", "tiktok 熱搜榜", "tiktok熱搜榜", "tiktok 熱門榜", "tiktok熱門榜", "tiktok热门榜",
        "tiktok 热榜", "tiktok热榜", "tiktok 熱榜", "tiktok熱榜", "trending", "trending now", "trending searches",
        "tiktok trending", "trending on tiktok", "popular searches", "tiktok hot list", "tiktok 热门榜",
        "tiktok トレンド", "急上昇", "トレンド", "인기 검색어")
    private val suggestions = setOf("猜你喜欢", "猜你喜歡", "猜您喜欢", "猜您喜歡", "猜你想搜", "你可能感兴趣", "你可能感興趣",
        "you may like", "you may be interested in", "you might like", "suggested searches", "recommended for you",
        "おすすめ", "추천 검색어")
    private val contactHeadings = listOf("通讯录", "通訊錄", "联系人", "聯絡人", "連絡先", "연락처")
    private val englishContact = Regex("""\bcontacts?\b""")
    private fun fixed(value: CharSequence?): String? = value?.takeIf { it.length in 1..64 }
        ?.toString()?.trim()?.lowercase(java.util.Locale.ROOT)
    fun heading(value: CharSequence?): PageCleanupItem? = when (fixed(value)) {
        in trends -> PageCleanupItem.SEARCH_TRENDS
        in suggestions -> PageCleanupItem.SEARCH_SUGGESTIONS
        else -> null
    }

    // Only compare titles on the header of a separate inbox recommendation list.
    private val accounts = setOf("推荐账号", "推荐帐号", "推薦帳號", "推薦帳戶", "推荐关注", "推薦追蹤",
        "suggested accounts", "recommended accounts", "accounts you may like", "추천 계정", "おすすめアカウント")
    fun accountHeading(value: CharSequence?) = fixed(value) in accounts

    // Called only for a verified content root. Nested prompts must never resize their parent.
    fun inboxRow(item: PageCleanupItem, parent: String?): Boolean =
        item.group == PageCleanupGroup.INBOX && parent in inboxLists

    // RecyclerView can measure a GONE item. Keep the host's dimensions, including
    // WRAP_CONTENT and any later remeasurement, without accumulating our own zeroes.
    data class RowSize(val height: Int, val top: Int, val bottom: Int) {
        fun withHostChanges(current: RowSize) = RowSize(
            current.height.takeUnless { it == 0 } ?: height,
            current.top.takeUnless { it == 0 } ?: top,
            current.bottom.takeUnless { it == 0 } ?: bottom
        )
    }
    fun banner(value: CharSequence?): PageCleanupItem? {
        val title = fixed(value) ?: return null
        if (title.isBlank()) return null
        return when {
            contactHeadings.any { it in title } || englishContact.containsMatchIn(title) -> PageCleanupItem.INBOX_CONTACTS
            else -> PageCleanupItem.INBOX_BANNER
        }
    }

    // In 47.6.3 f1z the name and both overlays are siblings of the avatar.
    // The optional xln may move under the avatar after inflation.
    fun avatarCard(ids: Set<String>): Boolean =
        "wrm" in ids && "wrs" in ids && "q5o" in ids && "u7z" in ids

    // Some anchors identify the card root, others identify one of its children.
    // Resolve the local tree here so offline fixtures exercise the same paths as live views.
    fun <T : Any> resolve(
        anchor: String, view: T, parent: T, inbox: Boolean, middle: Boolean, horizontal: Boolean,
        children: (T) -> List<T>, id: (T) -> String?
    ): Pair<PageCleanupItem, T>? {
        if (anchor in cardIds && (!inbox || !horizontal)) return null
        val container = when (anchor) {
            "o9i", "js6", "k9q", "y9u", "mhy" -> view
            else -> parent
        }
        val parts = children(container)
        // a5s is a separate invitation with its own dismiss icon. Never accept a
        // nearby button or title in a different row as part of this banner.
        if (anchor == "gfk") {
            if (!inbox || parts.size != 2 || parts.singleOrNull { id(it) == "gfk" } !== view) return null
            val close = parts.singleOrNull { id(it) == "gfh" } ?: return null
            val body = children(view)
            val labels = body.singleOrNull { id(it) == "gfm" } ?: return null
            if (body.mapNotNull(id).toSet() != setOf("gfe", "gfm", "gff") ||
                children(labels).mapNotNull(id).toSet() != setOf("gfn", "gfl") ||
                children(close).singleOrNull()?.let(id) != "gfg") return null
            return PageCleanupItem.INBOX_BANNER to container
        }
        val component = when (anchor) {
            "o9i" -> parts.firstOrNull { id(it) == "o9k" }
            "js6" -> parts.firstOrNull { id(it) == "js2" }
            "d_e" -> parts.firstOrNull { id(it) == "d_f" }
            "r3q" -> parts.firstOrNull { id(it) == "r3b" }
            "l90" -> parts.singleOrNull { node ->
                val ids = children(node).mapNotNull(id)
                ids.size == 2 && ids.containsAll(listOf("l94", "l92"))
            }
            "iz9" -> view
            "mhy", "mb9" -> parts.firstOrNull { id(it) == "pss" }
            else -> null
        }
        val nested = component?.let { node ->
            children(node).flatMap { listOf(it) + children(it) }.mapNotNullTo(mutableSetOf(), id)
        }.orEmpty()
        val match = target(anchor, parts.mapNotNullTo(mutableSetOf(), id), nested,
            inbox, middle, horizontal) ?: return null
        return match to container
    }

    fun target(anchor: String, siblings: Set<String>, nested: Set<String>,
        inbox: Boolean, middle: Boolean, horizontal: Boolean): PageCleanupItem? {
        fun all(vararg ids: String) = ids.all { it in siblings }
        return when (anchor) {
            "o9i" -> PageCleanupItem.SEARCH_DETAIL_BAR.takeIf {
                all("o9k", "tv_bar_search") && "tv_search_sug_word" in nested
            }
            "js6" -> PageCleanupItem.SEARCH_SUGGESTIONS.takeIf { all("js2", "js_") && "jsk" in nested }
            "k9q" -> PageCleanupItem.SEARCH_HISTORY.takeIf { middle }
            "r3q" -> PageCleanupItem.INBOX_CONTACTS.takeIf {
                inbox && (all("r3q", "r3c", "r4_", "r3f", "ih2") ||
                    (all("r3q", "r3b") && "r4_" in nested && "r3f" in nested &&
                        (all("ih2", "r3c", "hmq") || ("ubv" in nested && "ih2" in nested))))
            }
            "l90" -> PageCleanupItem.INBOX_BANNER.takeIf {
                inbox && all("l90", "l93", "l91", "l95") && "l94" in nested && "l92" in nested
            }
            "y9u" -> PageCleanupItem.INBOX_FILTER_GUIDE.takeIf { inbox && all("y9v", "y9t") }
            "iz9" -> PageCleanupItem.INBOX_FOLLOW_GUIDE.takeIf {
                inbox && all("iz9", "iz7") && listOf("iz8", "izb", "iza").all { it in nested }
            }
            "bki" -> PageCleanupItem.INBOX_ARCHIVE_GUIDE.takeIf { inbox && all("bki", "bkg", "bkh") }
            "d_e" -> PageCleanupItem.INBOX_ACCOUNTS.takeIf {
                inbox && all("d_e", "d_f", "d_g") && "d_i" in nested && "d_h" in nested
            }
            "klb" -> PageCleanupItem.INBOX_ACCOUNTS.takeIf { inbox && all("tv_title", "tv_more", "klb") }
            in cardIds -> PageCleanupItem.INBOX_HORIZONTAL.takeIf {
                inbox && horizontal && when (anchor) {
                    "l7v" -> all("l7v", "l7u", "l99", "o0o", "u_z")
                    "mb9" -> all("mb9", "mb8", "o0o") && ("tv_name" in siblings ||
                        (all("u_z", "pss") && "tv_name" in nested && "tv_plus" in nested))
                    "mhy" -> (all("bp0", "pss") && "tv_name" in nested && "tv_plus" in nested) ||
                        ("tv_name" in siblings && ("mb_" in siblings || "bp0" in siblings || all("m24", "mb7")))
                    "bpv" -> all("bpv", "bwo", "u7q")
                    "fgz" -> all("fgz", "fh0")
                    "wrc" -> all("wrc", "wrr")
                    "wrm" -> all("wrm", "wrn") || avatarCard(siblings)
                    else -> false
                }
            }
            else -> null
        }
    }
}
