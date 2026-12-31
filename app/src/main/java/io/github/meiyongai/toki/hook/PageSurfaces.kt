package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import java.util.WeakHashMap

/** Observe resumed windows only. A hidden root stays eligible until detached or rebound. */
internal class PageSurfaces(private val bindings: PageCleanupBindings) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val ids = HashMap<Int, String>()
    private val tracked = WeakHashMap<View, PageCleanupItem>()
    private var enabled = emptySet<PageCleanupItem>()
    private var discover = false
    private var pending = false
    private val scan = Runnable {
        pending = false
        val found = linkedMapOf<View, PageCleanupItem>()
        try {
            for (activity in HostSettingsEntry.activeActivities()) inspect(activity, found)
        } catch (_: RuntimeException) {
            // A replaced layout or missing resource cannot justify keeping an old match.
            found.clear()
        }
        reconcile(found)
    }

    internal fun reconcile(found: Map<View, PageCleanupItem>) {
        tracked.keys.toList().forEach { view ->
            if (tracked[view] != found[view]) {
                bindings.release(view)
                tracked.remove(view)
            }
        }
        found.forEach { (root, item) -> bind(root, item) }
    }

    private fun bind(root: View, item: PageCleanupItem) {
        if (root.isAttachedToWindow && root.parent != null && root !== root.rootView) {
            bindings.bind(root, item, root, PageSurfacePolicy.inboxRow(item, id(root.parent as? View)))
            tracked[root] = item
        }
    }

    fun configure(items: Set<PageCleanupItem>, discovery: Boolean) {
        enabled = items.filterTo(linkedSetOf()) { it.surface }
        discover = discovery
        // Re-enabling before the next scheduled scan must not revive a recycled slot.
        reconcile(tracked.filterValues { it in enabled })
        if (enabled.isEmpty() && !discover) close() else schedule()
    }

    fun schedule() {
        if (!pending && (enabled.isNotEmpty() || discover)) {
            pending = true
            main.postDelayed(scan, 100L)
        }
    }

    private fun id(view: View?): String? = if (view == null) null else ids[view.id]
    private fun children(view: View?): List<View> {
        if (view !is ViewGroup) return emptyList()
        return (0 until minOf(96, view.childCount)).mapNotNull { view.getChildAt(it) }
    }
    private fun ancestors(view: View) = generateSequence(view.parent as? View) { it.parent as? View }.take(32)
    private fun horizontal(view: View): Boolean {
        if (view is HorizontalScrollView) return true
        if (view !is ViewGroup || view.height > view.width) return false
        // The host owns its own RecyclerView class loader.
        if (generateSequence<Class<*>>(view.javaClass) { it.superclass }.none {
                it.name == "androidx.recyclerview.widget.RecyclerView" }) return false
        return try {
            val layout = view.javaClass.getMethod("getLayoutManager").invoke(view) ?: return false
            layout.javaClass.getMethod("canScrollHorizontally").invoke(layout) == true &&
                layout.javaClass.getMethod("canScrollVertically").invoke(layout) == false
        } catch (_: ReflectiveOperationException) { false }
    }

    // The inbox can wrap the horizontal recycler in a full-height holder. Only
    // collapse that holder if its sole child is this rail directly above l7k/l7t.
    private fun railHolder(rail: View): ViewGroup? {
        val holder = rail.parent as? ViewGroup ?: return null
        if (holder.id != View.NO_ID || holder.childCount != 1 || holder.getChildAt(0) !== rail ||
            id(holder.parent as? View) !in PageSurfacePolicy.inboxLists) return null
        return holder
    }

    // Some builds rename the host's scroll methods. A second, side-by-side
    // f1z card in the very same list confirms the direction without reflection.
    private fun avatarRail(card: ViewGroup): ViewGroup? {
        val rail = card.parent as? ViewGroup ?: return null
        val holder = railHolder(rail) ?: return null
        if (rail.id != View.NO_ID ||
            !PageSurfacePolicy.avatarCard(children(card).mapNotNullTo(mutableSetOf(), ::id))) return null
        // After collapse, zero-height descendants cannot prove orientation again.
        // Retain only the same identified holder with an intact f1z card.
        if (tracked[holder] == PageCleanupItem.INBOX_HORIZONTAL && holder.layoutParams?.height == 0)
            return rail
        if (card.width <= 0 || card.height <= 0 || rail.width <= rail.height || rail.height <= 0) return null
        return rail.takeIf {
            children(rail).any { other ->
                other !== card && other is ViewGroup && other.width > 0 && other.height > 0 &&
                    other.top == card.top && (other.left >= card.right || other.right <= card.left) &&
                    PageSurfacePolicy.avatarCard(children(other).mapNotNullTo(mutableSetOf(), ::id))
            }
        }
    }

    // Search can mount a separate section in a shared slot. Only accept an isolated
    // heading + list pair. Never take the slot itself, a query/history row or a mixed stack.
    private fun section(view: ViewGroup, inbox: Boolean = false): PageCleanupItem? {
        if (view.childCount !in 2..4 || id(view) != null || horizontal(view)) return null
        val parts = children(view).filter { it is ViewGroup || it is TextView }
        if (parts.size != 2 || id(parts[1]) != null) return null
        if (id(parts[0]) != null && (!inbox || id(parts[0]) != "tv_title")) return null
        val list = parts[1] as? ViewGroup ?: return null
        if (list !is LinearLayout && generateSequence<Class<*>>(list.javaClass) { it.superclass }
                .none { it.name == "androidx.recyclerview.widget.RecyclerView" }) return null
        // A second title + list below the first would make this a mixed stack, not one card.
        if (list is LinearLayout && children(list).any { row ->
                row is ViewGroup && children(row).any { it is ViewGroup && it !is LinearLayout }
            }) return null
        val header = parts.first()
        if (header is ViewGroup && (header.childCount > 3 ||
                children(header).drop(1).any { it is ViewGroup || it is TextView })) return null
        val title = header as? TextView ?: children(header).firstOrNull() as? TextView ?: return null
        if (title is android.widget.EditText) return null
        if (inbox) {
            if (id(title) != "tv_title" || list.childCount == 0 || list is android.widget.ScrollView) return null
            return PageCleanupItem.INBOX_ACCOUNTS.takeIf { PageSurfacePolicy.accountHeading(title.text) }
        }
        if (id(title) != null) return null
        return PageSurfacePolicy.heading(title.text)
    }

    // Global layout runs after measurement but before the first draw. Use the same
    // recognizers for late Lynx mounts without waiting for the debounced activity scan.
    // The full scan still owns release, discovery and all unrelated page bindings.
    fun beforeSearchDraw(activity: Activity) {
        if (PageCleanupItem.SEARCH_TRENDS !in enabled && PageCleanupItem.SEARCH_SUGGESTIONS !in enabled) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        resolveIds(root, activity)
        val key = ids.entries.firstOrNull { it.value == "ll4" }?.key ?: return
        val search = root.findViewById<View>(key) as? ViewGroup ?: return
        if (!search.isShown) return
        val found = linkedMapOf<View, PageCleanupItem>()
        inspectTree(activity, search, found, searchOnly = true)
        found.forEach { (view, item) ->
            if (tracked[view] != item || view.visibility != View.GONE) bind(view, item)
        }
    }

    // Run only on global layout changes. The regular scan still owns stale-root release.
    // A pager may retain multiple video cells, so findViewById alone can find the wrong one.
    fun beforeRepostDraw(activity: Activity) {
        if (PageCleanupItem.VIDEO_REPOST_GUIDE !in enabled && PageCleanupItem.VIDEO_REPOST_INFO !in enabled) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        resolveIds(root, activity)
        bindReposts(root)
    }

    internal fun bindReposts(root: ViewGroup) {
        val queue = ArrayDeque<ViewGroup>()
        queue.add(root)
        var budget = 2600
        fun hide(view: View, item: PageCleanupItem) {
            if (tracked[view] != item || view.visibility != View.GONE) bind(view, item)
        }
        while (queue.isNotEmpty() && budget > 0) {
            val group = queue.removeFirst()
            for (index in 0 until minOf(144, group.childCount)) {
                if (--budget < 0) return
                val child = group.getChildAt(index) as? ViewGroup ?: continue
                when (id(child)) {
                    "wb_guide" -> if (PageCleanupItem.VIDEO_REPOST_GUIDE in enabled) {
                        VideoRepostGuide.target(child, ::id)?.let { hide(it, PageCleanupItem.VIDEO_REPOST_GUIDE) }
                    }
                    "uhh" -> repostCarousel(child, false, ::hide)
                    else -> if (child.visibility != View.GONE) queue.add(child)
                }
            }
        }
    }

    private fun repostCarousel(view: View, discovery: Boolean, accept: (View, PageCleanupItem) -> Unit) {
        if (discovery || PageCleanupItem.VIDEO_REPOST_INFO in enabled) {
            VideoRepostGuide.attribution(view, ::id).forEach { accept(it, PageCleanupItem.VIDEO_REPOST_INFO) }
        }
        if (discovery || PageCleanupItem.VIDEO_REPOST_GUIDE in enabled) {
            VideoRepostGuide.notePrompts(view, ::id).forEach { accept(it, PageCleanupItem.VIDEO_REPOST_GUIDE) }
        }
    }

    private fun resolveIds(root: ViewGroup, activity: Activity) {
        if (ids.isEmpty()) for (name in PageSurfacePolicy.known) {
            val value = root.resources.getIdentifier(name, "id", activity.packageName)
            if (value > 0) ids[value] = name
        }
    }

    internal fun inspect(activity: Activity, found: MutableMap<View, PageCleanupItem>) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        resolveIds(root, activity)
        inspectTree(activity, root, found, searchOnly = false)
    }

    private fun inspectTree(activity: Activity, root: ViewGroup, found: MutableMap<View, PageCleanupItem>, searchOnly: Boolean) {
        val discover = !searchOnly && this.discover
        val queue = ArrayDeque<View>()
        queue.add(root)
        val slots = HashMap<View, Int>()
        val checkAccounts = !searchOnly && (discover || PageCleanupItem.INBOX_ACCOUNTS in enabled)
        val checkSections = discover || PageCleanupItem.SEARCH_TRENDS in enabled ||
            PageCleanupItem.SEARCH_SUGGESTIONS in enabled
        fun accept(target: View, item: PageCleanupItem) {
            if (target === root || id(target) in PageSurfacePolicy.inboxRoots ||
                id(target) in PageSurfacePolicy.searchRoots || id(target) in PageSurfacePolicy.searchSlots ||
                target === activity.window.decorView) return
            if (discover && target.isShown) item.group.discoveryArea?.let { area ->
                CleanupDiscovery.unknown(PageCleanupHook.FEATURE, area, item.key.removePrefix("page_hide_"))
            }
            if (item in enabled) found[target] = item
        }
        var remaining = if (searchOnly) 192 else 2600
        while (queue.isNotEmpty() && remaining-- > 0) {
            val view = queue.removeFirst()
            val name = id(view)
            if (searchOnly && name == "k9q") continue
            if (view is ViewGroup) {
                // A recycler keeps filling the screen while rows collapse. Inspect its
                // attached recommendation roots directly, without spending the page
                // budget on thousands of avatar and text descendants.
                val inboxList = checkAccounts && name in PageSurfacePolicy.inboxLists
                val count = if (inboxList) view.childCount else minOf(view.childCount, 144)
                for (i in 0 until count) {
                    val child = view.getChildAt(i) ?: continue
                    if (inboxList && child is ViewGroup && InboxAccountRows.matches(child, ::id)) {
                        accept(child, PageCleanupItem.INBOX_ACCOUNTS)
                        continue
                    }
                    if (queue.size < remaining) queue.addLast(child)
                    else if (!inboxList) break
                }
            }
            if (!searchOnly && name == "uhh") {
                repostCarousel(view, discover, ::accept)
                continue
            }
            if (!searchOnly && name == "wb_guide") {
                VideoRepostGuide.target(view, ::id)?.let { accept(it, PageCleanupItem.VIDEO_REPOST_GUIDE) }
                continue
            }
            if (checkAccounts && name == null && view is ViewGroup &&
                id(view.parent as? View) in PageSurfacePolicy.inboxLists) {
                section(view, inbox = true)?.let { accept(view, it) }
            }
            if (checkSections && view is ViewGroup) {
                if (name != null && name in PageSurfacePolicy.searchSlots && ancestors(view).any { id(it) == "ll4" }) {
                    if (name == "ux_" && (discover || PageCleanupItem.SEARCH_TRENDS in enabled)) {
                        SearchTrendPanel.target(view, ::id)?.let { accept(it, PageCleanupItem.SEARCH_TRENDS) }
                    }
                    if (name == "ve8" && (discover || PageCleanupItem.SEARCH_SUGGESTIONS in enabled)) {
                        SearchTrendPanel.suggestionCard(view, ::id)?.let { accept(it, PageCleanupItem.SEARCH_SUGGESTIONS) }
                    }
                    slots[view] = 0
                } else if (name == null || name == "js6") {
                    val depth = (view.parent as? View)?.let { slots[it] }
                    if (depth != null && depth < 4) {
                        // A shared js6 may contain separate titled cards. Descend into the wrapper,
                        // never into the keyword or history lists, and never hide the mixed root.
                        val item = if (name == null) section(view) else null
                        if (item != null) accept(view, item) else slots[view] = depth + 1
                    }
                }
            }
            if (discover && view.visibility == View.VISIBLE && view.id > 0 && name == null &&
                view is ViewGroup && view.isShown) {
                val area = when (id(view.parent as? View)) {
                    "ll4", "o47", "ux_", "uwn", "vmx" -> "search"
                    "l7k", "l7t", "izc" -> "inbox"
                    else -> null
                }
                if (area != null) {
                    val key = try { view.resources.getResourceEntryName(view.id) }
                        catch (_: android.content.res.Resources.NotFoundException) { null }
                    CleanupDiscovery.unknown(PageCleanupHook.FEATURE, area, key)
                }
            }
            if (searchOnly && name != "js6") continue
            if (name == null || name !in PageSurfacePolicy.anchors) continue
            val parent = view.parent as? ViewGroup ?: continue
            val parents = ancestors(view).toList()
            val inbox = parents.indexOfFirst { id(it) in PageSurfacePolicy.inboxRoots }
            val row = if (name in PageSurfacePolicy.cardIds && inbox > 0)
                parents.take(inbox).firstOrNull(::horizontal)
                    ?: if (name == "wrm") avatarRail(parent) else null
            else null
            val (initial, container) = PageSurfacePolicy.resolve<View>(name, view, parent,
                inbox >= 0, parents.any { id(it) == "ll4" }, row != null, ::children, ::id) ?: continue
            var item = initial
            val target = when (initial) {
                PageCleanupItem.SEARCH_SUGGESTIONS -> {
                    val titleGroup = children(container).firstOrNull { id(it) == "js2" } ?: continue
                    val title = children(titleGroup).firstOrNull { id(it) == "jsk" } as? TextView ?: continue
                    // Keep the original recommendation list independent of any extra section.
                    if (title is android.widget.EditText ||
                        children(container).any { it is ViewGroup && id(it) !in setOf("js2", "js_", "jrw") }) continue
                    item = PageSurfacePolicy.heading(title.text) ?: continue
                    container
                }
                PageCleanupItem.INBOX_BANNER -> {
                    if (name == "gfk") {
                        if (parent.id == View.NO_ID && id(parent.parent as? View) in PageSurfacePolicy.inboxLists)
                            accept(parent, item)
                        continue
                    }
                    val card = parent.parent as? ViewGroup ?: continue
                    if (parent !is LinearLayout || parent.childCount != 5 || card.childCount != 1 ||
                        !card.javaClass.name.endsWith("CardView")) continue
                    val group = children(parent).singleOrNull { node ->
                        children(node).mapNotNull(::id) == listOf("l94", "l92")
                    } ?: continue
                    val title = children(group).firstOrNull() as? TextView ?: continue
                    item = PageSurfacePolicy.banner(title.text) ?: continue
                    card
                }
                PageCleanupItem.INBOX_CONTACTS -> {
                    val group = children(parent).firstOrNull { id(it) == "r3b" }
                    // eza/ezb reuse the authorization card for other services. Only accept
                    // a contact heading. ezc has a dedicated contact icon in the exported XML.
                    if (group != null) {
                        if (parent.childCount !in setOf(2, 5)) continue
                        val title = children(group).firstOrNull { id(it) == "r4_" } as? TextView ?: continue
                        if (PageSurfacePolicy.banner(title.text) != PageCleanupItem.INBOX_CONTACTS) continue
                    } else if (parent.childCount != 5) continue
                    parent
                }
                PageCleanupItem.SEARCH_HISTORY -> view
                PageCleanupItem.INBOX_HORIZONTAL -> {
                    val rail = row ?: continue
                    railHolder(rail) ?: rail
                }
                PageCleanupItem.INBOX_ARCHIVE_GUIDE -> {
                    val card = parent.parent as? ViewGroup ?: continue
                    val frame = card.parent as? FrameLayout ?: continue
                    if (parent !is LinearLayout || card.childCount != 1 || frame.childCount != 1 ||
                        !card.javaClass.name.endsWith("CardView") || frame.id != View.NO_ID) continue
                    frame
                }
                PageCleanupItem.INBOX_FOLLOW_GUIDE -> if (parent is LinearLayout && parent.childCount == 2) parent else continue
                PageCleanupItem.INBOX_ACCOUNTS -> {
                    if (parent.childCount != 3) continue
                    // A single-content wrapper, not the inner card, owns the list row height.
                    val holder = parent.parent as? ViewGroup
                    if (holder != null && holder.id == View.NO_ID && holder.childCount == 1 &&
                        id(holder.parent as? View) in PageSurfacePolicy.inboxLists) holder else parent
                }
                else -> container
            }
            accept(target, item)
        }
    }

    override fun close() {
        main.removeCallbacks(scan)
        pending = false
        enabled = emptySet()
        discover = false
        tracked.keys.toList().forEach { bindings.release(it) }
        tracked.clear()
    }
}
