package io.github.meiyongai.toki.subtitle.model

import io.github.meiyongai.toki.subtitle.R

/** Page-internal presentation controls, separate from feed navigation hiding and data filtering. */
enum class PageCleanupGroup(val title: Int, val discoveryArea: String? = null) {
    VIDEO(R.string.page_cleanup_video, "video"), SEARCH(R.string.page_cleanup_search, "search"), INBOX(R.string.page_cleanup_inbox, "inbox"), LIVE(R.string.page_cleanup_live)
}

enum class PageCleanupItem(
    val group: PageCleanupGroup,
    val title: Int,
    val summary: Int,
    /** Matched by a verified layout structure instead of a component lifecycle contract. */
    val surface: Boolean = false
) {
    VIDEO_REPOST_GUIDE(PageCleanupGroup.VIDEO, R.string.page_hide_video_repost_guide, R.string.page_hide_video_repost_guide_hint, surface = true),
    VIDEO_REPOST_INFO(PageCleanupGroup.VIDEO, R.string.page_hide_video_repost_info, R.string.page_hide_video_repost_info_hint, surface = true),
    SEARCH_VOICE(PageCleanupGroup.SEARCH, R.string.page_hide_search_voice, R.string.page_hide_search_voice_hint),
    SEARCH_TAKO(PageCleanupGroup.SEARCH, R.string.page_hide_search_tako, R.string.page_hide_search_tako_hint),
    SEARCH_DETAIL_BAR(PageCleanupGroup.SEARCH, R.string.page_hide_search_detail_bar, R.string.page_hide_search_detail_bar_hint, surface = true),
    SEARCH_SUGGESTIONS(PageCleanupGroup.SEARCH, R.string.page_hide_search_suggestions, R.string.page_hide_search_suggestions_hint, surface = true),
    SEARCH_HISTORY(PageCleanupGroup.SEARCH, R.string.page_hide_search_history, R.string.page_hide_search_history_hint, surface = true),
    SEARCH_TRENDS(PageCleanupGroup.SEARCH, R.string.page_hide_search_trends, R.string.page_hide_search_trends_hint, surface = true),
    INBOX_SHOP_MIGRATION(PageCleanupGroup.INBOX, R.string.page_hide_inbox_shop_migration, R.string.page_hide_inbox_shop_migration_hint),
    INBOX_ACCOUNTS(PageCleanupGroup.INBOX, R.string.page_hide_inbox_accounts, R.string.page_hide_inbox_accounts_hint, surface = true),
    INBOX_HORIZONTAL(PageCleanupGroup.INBOX, R.string.page_hide_inbox_horizontal, R.string.page_hide_inbox_horizontal_hint, surface = true),
    INBOX_FILTER_GUIDE(PageCleanupGroup.INBOX, R.string.page_hide_inbox_filter_guide, R.string.page_hide_inbox_filter_guide_hint, surface = true),
    INBOX_FOLLOW_GUIDE(PageCleanupGroup.INBOX, R.string.page_hide_inbox_follow_guide, R.string.page_hide_inbox_follow_guide_hint, surface = true),
    INBOX_ARCHIVE_GUIDE(PageCleanupGroup.INBOX, R.string.page_hide_inbox_archive_guide, R.string.page_hide_inbox_archive_guide_hint, surface = true),
    INBOX_CONTACTS(PageCleanupGroup.INBOX, R.string.page_hide_inbox_contacts, R.string.page_hide_inbox_contacts_hint, surface = true),
    INBOX_BANNER(PageCleanupGroup.INBOX, R.string.page_hide_inbox_banner, R.string.page_hide_inbox_banner_hint, surface = true),
    LIVE_FOLLOW_BOTTOM(PageCleanupGroup.LIVE, R.string.page_hide_live_follow_bottom, R.string.page_hide_live_follow_bottom_hint),
    LIVE_FOLLOW_PIN(PageCleanupGroup.LIVE, R.string.page_hide_live_follow_pin, R.string.page_hide_live_follow_pin_hint),
    LIVE_GIFT_GUIDE(PageCleanupGroup.LIVE, R.string.page_hide_live_gift_guide, R.string.page_hide_live_gift_guide_hint),
    LIVE_GIFT_TRAY(PageCleanupGroup.LIVE, R.string.page_hide_live_gift_tray, R.string.page_hide_live_gift_tray_hint),
    LIVE_EXTENDED_GIFT_TRAY(PageCleanupGroup.LIVE, R.string.page_hide_live_extended_gift_tray, R.string.page_hide_live_extended_gift_tray_hint);

    val key: String = "page_hide_" + name.lowercase(java.util.Locale.ROOT)
}
