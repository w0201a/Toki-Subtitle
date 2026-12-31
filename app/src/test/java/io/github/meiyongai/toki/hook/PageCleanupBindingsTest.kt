package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewStub
import android.widget.FrameLayout
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class PageCleanupBindingsTest {
    private val search = PageCleanupItem.SEARCH_VOICE
    private val inbox = PageCleanupItem.INBOX_SHOP_MIGRATION
    private fun frame() = FrameLayout(RuntimeEnvironment.getApplication())
    private fun child() = frame().also { frame().addView(it) }

    // en8.xml and the 47.6.3 search hierarchy on the 169 handset. Run the actual class
    // match, page scan and visibility bindings through a second measurement pass.
    @Config(sdk = [29, 35])
    @Test fun independentTrendPanelRescansAndCollapsesWithoutLosingHistory() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun <T : View> T.named(name: String): T = apply {
            id = View.generateViewId()
            ids[id] = name
        }
        fun column() = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val scroll = android.widget.ScrollView(activity).named("ll4")
        activity.setContentView(scroll)
        val stack = column()
        scroll.addView(stack, -1, -1)
        val history = frame().named("k9q")
        stack.addView(history, -1, 126)
        stack.addView(frame().named("ve8"), -1, -2)
        stack.addView(frame().named("js5"), -1, -2)
        val slot = column().named("ux_")
        stack.addView(slot, -1, -1)
        val panel = frame()
        slot.addView(panel, -1, 1970)
        val list = frame()
        panel.addView(frame().apply { addView(frame().apply { addView(list) }) })
        fun place(parent: FrameLayout, view: View, left: Int, top: Int, width: Int, height: Int) {
            parent.addView(view, FrameLayout.LayoutParams(width, height).apply {
                leftMargin = left
                topMargin = top
            })
        }
        val trend = PageCleanupItem.SEARCH_TRENDS
        fun controls(vararg items: PageCleanupItem) {
            bindings.configure(items.toSet())
            pages.configure(items.toSet(), false)
        }
        fun layout(height: Int) {
            fun exact(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)
            scroll.measure(exact(1440), exact(height))
            scroll.layout(0, 0, 1440, height)
        }
        fun scan(height: Int, expectHidden: Boolean) {
            layout(height)
            val found = linkedMapOf<View, PageCleanupItem>()
            pages.inspect(activity, found)
            assertEquals(if (expectHidden) mapOf(panel to trend) else emptyMap(), found)
            pages.reconcile(found)
            layout(height)
            assertEquals(if (expectHidden) View.GONE else View.VISIBLE, panel.visibility)
            assertEquals(if (expectHidden) 0 else 1970, slot.height)
            assertEquals(126 + slot.height, stack.height)
            assertEquals(126, history.height)
            assertEquals(View.VISIBLE, history.visibility)
        }
        try {
            controls(trend)
            scan(1853, false) // container attached, Lynx data not yet bound
            place(list, View(activity), 0, 0, 1440, 0)
            place(list, frame().apply { addView(frame().apply { addView(View(activity)) }) }, 0, 0, 900, 132)
            var y = 138
            repeat(10) { index ->
                val row = com.lynx.tasm.behavior.ui.view.AndroidView(activity)
                val height = if (index < 5) 165 else 114
                place(list, row, 24, y, 1392, height)
                place(row, View(activity), 96, 24, 600, 66)
                if (index < 5) place(row, View(activity), 96, 90, 234, 51)
                y += height + 12
            }
            place(list, View(activity), 789, 30030, 42, 42)
            layout(1853)
            pages.beforeSearchDraw(activity)
            assertEquals(View.GONE, panel.visibility) // no delayed task or full scan has run
            assertEquals(View.VISIBLE, history.visibility)
            repeat(3) {
                panel.visibility = View.VISIBLE
                pages.beforeSearchDraw(activity)
                assertEquals(View.GONE, panel.visibility)
            }
            for (height in listOf(1853, 2980)) {
                scan(height, true)
                scan(height, true)
                controls(PageCleanupItem.SEARCH_SUGGESTIONS)
                scan(height, false)
                controls(trend)
                scan(height, true)
                val extra = View(activity)
                slot.addView(extra, -1, 0)
                scan(height, false) // now shared, restore the original panel
                slot.removeView(extra)
            }
            controls()
            scan(2980, false)
        } finally {
            pages.close()
            bindings.close()
        }
    }

    @Config(sdk = [29, 35])
    @Test fun landingTitleHidesBeforeRowsAreMeasuredAndReleasesReusedPanel() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun <T : View> T.named(name: String): T = apply {
            id = View.generateViewId()
            ids[id] = name
        }
        fun column() = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        val scroll = android.widget.ScrollView(activity).named("ll4")
        val stack = column()
        val history = frame().named("k9q")
        val slot = column().named("ux_")
        val panel = X.`0H3e`(activity)
        activity.setContentView(scroll)
        scroll.addView(stack, -1, -1)
        stack.addView(history, -1, 126)
        stack.addView(frame().named("ve8"), -1, -2)
        stack.addView(frame().named("js5"), -1, -2)
        stack.addView(slot, -1, -1)
        slot.addView(panel, -1, 132)
        fun mount(parent: FrameLayout): FrameLayout {
            val root = X.`0HIm`(activity)
            parent.addView(X.`0H6z`(activity).apply { addView(X.`0HIo`(activity).apply { addView(root) }) })
            return root
        }
        val list = mount(panel)
        val trend = PageCleanupItem.SEARCH_TRENDS
        fun configure(vararg items: PageCleanupItem) {
            bindings.configure(items.toSet())
            pages.configure(items.toSet(), false)
        }
        fun layout() {
            fun exact(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)
            scroll.measure(exact(1440), exact(1853))
            scroll.layout(0, 0, 1440, 1853)
        }
        fun checkPanel(hidden: Boolean) {
            val found = linkedMapOf<View, PageCleanupItem>()
            pages.inspect(activity, found)
            pages.reconcile(found)
            layout()
            assertEquals(if (hidden) View.GONE else View.VISIBLE, panel.visibility)
            assertEquals(if (hidden) 0 else panel.layoutParams.height, slot.height)
            assertEquals(126, history.height)
            assertEquals(View.VISIBLE, history.visibility)
            assertEquals(View.VISIBLE, slot.visibility)
            assertEquals(126 + slot.height, stack.height)
        }
        try {
            configure(trend)
            list.addView(X.`0HJ8`(activity), -1, 0)
            checkPanel(false)
            val heading = mount(list)
            layout()
            assertEquals(132, slot.height)
            pages.beforeSearchDraw(activity)
            assertEquals(View.GONE, panel.visibility)
            checkPanel(true)
            // GONE children may not receive a layout pass between these mounts.
            val row = com.lynx.tasm.behavior.ui.view.AndroidView(activity)
            list.addView(row)
            checkPanel(true)
            row.addView(X.`0H6N`(activity))
            list.addView(X.`0EFl`(activity))
            checkPanel(true)
            configure(PageCleanupItem.SEARCH_SUGGESTIONS)
            checkPanel(false)
            configure(trend)
            checkPanel(true)
            val editor = android.widget.EditText(activity)
            heading.addView(editor)
            checkPanel(false)
            heading.removeView(editor)
            checkPanel(true)
            row.addView(View(activity))
            checkPanel(false)
            row.removeViewAt(1)
            ids[history.id] = "js6"
            checkPanel(false)
            ids[history.id] = "k9q"
            val shared = frame()
            slot.addView(shared, -1, 0)
            checkPanel(false)
            slot.removeView(shared)
            checkPanel(true)
            configure()
            checkPanel(false)
        } finally {
            pages.close()
            bindings.close()
        }
    }

    @Test fun lynxRankingBelowHistoryHidesIndependentlyAndReleasesMixedOrReusedContent() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val ids = mutableMapOf<View, String>()
        fun <T : View> add(parent: android.view.ViewGroup, view: T, key: String? = null): T {
            parent.addView(view)
            if (key != null) ids[view] = key
            return view
        }
        val search = frame().also { activity.setContentView(it); ids[it] = "ll4" }
        val stack = add(search, frame())
        val history = add(stack, frame(), "k9q")
        add(stack, frame(), "ve8")
        add(stack, frame(), "js5")
        val slot = add(stack, android.widget.LinearLayout(activity), "ux_")
        val panel = add(slot, frame())
        val list = add(add(add(panel, frame()), frame()), frame())
        list.layout(0, 0, 1440, 1970)
        add(list, View(activity))
        val header = add(list, frame())
        add(add(header, frame()), frame())
        header.layout(0, 0, 900, 132)
        val rows = mutableListOf<View>()
        var y = 138
        repeat(10) { index ->
            val row = add(list, frame())
            rows.add(row)
            val height = if (index < 5) 165 else 114
            row.layout(24, y, 1416, y + height)
            add(row, View(activity)).layout(96, 24, 800, 90)
            if (index < 5) add(row, View(activity)).layout(96, 90, 330, 141)
            y += height + 12
        }
        add(list, View(activity)).layout(789, 30030, 831, 30072)
        fun match() = SearchTrendPanel.target(slot, ids::get) { it in rows }
        assertNull(SearchTrendPanel.target(slot, ids::get))
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        val trend = PageCleanupItem.SEARCH_TRENDS
        repeat(2) {
            assertSame(panel, match())
            bindings.configure(setOf(trend))
            pages.configure(setOf(trend), false)
            pages.reconcile(mapOf(checkNotNull(match()) to trend))
            assertEquals(View.GONE, panel.visibility)
            assertEquals(View.VISIBLE, history.visibility)
            assertEquals(View.VISIBLE, slot.visibility)
            assertSame(panel, match())
            pages.configure(setOf(PageCleanupItem.SEARCH_SUGGESTIONS), false)
            assertEquals(View.VISIBLE, panel.visibility)
        }
        ids[rows[4]] = "k9q"
        assertNull(match())
        ids.remove(rows[4])
        val other = add(slot, frame())
        assertNull(match())
        slot.removeView(other)
        ids[slot] = "js5"
        assertNull(match())
        ids[slot] = "ux_"
        rows.removeAt(4)
        assertNull(match())
        pages.close()
        bindings.close()
    }

    @Test fun repostGuideCollapsesOnlyItsOwnSlotAndRestoresOnRebind() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stack = frame()
        activity.setContentView(stack)
        val slot = frame()
        val creator = frame()
        val frame = frame()
        val guide = frame()
        val touch = frame()
        val label = android.widget.TextView(touch.context)
        val info = frame().apply { visibility = View.GONE }
        val other = frame().apply { visibility = View.GONE }
        stack.addView(slot)
        stack.addView(creator)
        slot.addView(frame)
        listOf(guide, info, other).forEach { frame.addView(it) }
        guide.addView(touch)
        touch.addView(label)
        val ids = mutableMapOf<View, String>(stack to "ljh", slot to "ey3", guide to "wb_guide",
            info to "wb_info_opt", other to "uhh", touch to "v_touch_area", label to "tv_upvote")
        fun target() = VideoRepostGuide.target(guide, ids::get)
        val control = PageCleanupItem.VIDEO_REPOST_GUIDE
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        fun update(on: Boolean) {
            val enabled = if (on) setOf(control) else emptySet()
            bindings.configure(enabled)
            pages.configure(enabled, discovery = false)
            if (on) pages.reconcile(mapOf(checkNotNull(target()) to control))
        }
        @Suppress("UNCHECKED_CAST")
        val pageIds = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        ids.forEach { (view, name) ->
            view.id = View.generateViewId()
            pageIds[view.id] = name
        }
        bindings.configure(setOf(control))
        pages.configure(setOf(control), false)
        pages.bindReposts(stack)
        assertEquals("First layout must hide before the delayed scan", View.GONE, slot.visibility)
        update(false)
        assertEquals(View.VISIBLE, slot.visibility)
        repeat(3) {
            assertSame(slot, target())
            update(true)
            assertEquals(View.GONE, slot.visibility)
            assertEquals(View.VISIBLE, creator.visibility)
            assertSame(slot, target())
            update(false)
            assertEquals(View.VISIBLE, slot.visibility)
        }
        update(true)
        info.visibility = View.VISIBLE
        assertSame(guide, target())
        pages.reconcile(mapOf(checkNotNull(target()) to control))
        assertEquals(View.GONE, guide.visibility)
        assertEquals(View.VISIBLE, info.visibility)
        assertEquals(View.VISIBLE, slot.visibility)
        pages.close()
        assertEquals(View.VISIBLE, guide.visibility)
        info.visibility = View.GONE
        for (node in ids.keys.toList()) {
            val known = ids.put(node, "other")!!
            assertNull(target())
            ids[node] = known
        }
        touch.addView(View(touch.context))
        assertNull(target())
        assertNull(VideoRepostGuide.target(info, ids::get))
        bindings.close()
    }

    @Config(sdk = [29, 35])
    @Test fun searchLayoutHidesNewlyMountedNativeSuggestionsBeforeDelayedScan() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun <T : View> T.named(name: String) = apply { id = View.generateViewId(); ids[id] = name }
        val scroll = FrameLayout(activity).named("ll4")
        val stack = FrameLayout(activity)
        val history = FrameLayout(activity).named("k9q")
        val native = FrameLayout(activity).named("js5")
        activity.setContentView(scroll)
        scroll.addView(stack)
        stack.addView(history)
        stack.addView(native)
        val suggestions = setOf(PageCleanupItem.SEARCH_SUGGESTIONS)
        bindings.configure(suggestions)
        pages.configure(suggestions, false)
        val callback = android.view.ViewTreeObserver.OnGlobalLayoutListener { pages.beforeSearchDraw(activity) }
        val observer = scroll.viewTreeObserver
        observer.addOnGlobalLayoutListener(callback)
        try {
            observer.dispatchOnGlobalLayout()
            repeat(3) {
                val group = FrameLayout(activity).named("js6")
                val header = FrameLayout(activity).named("js2")
                val heading = android.widget.TextView(activity).named("jsk").apply { text = "猜你喜欢" }
                header.addView(heading)
                group.addView(header)
                group.addView(FrameLayout(activity).named("js_"))
                native.addView(group)
                assertEquals(View.VISIBLE, group.visibility)
                observer.dispatchOnGlobalLayout()
                assertEquals(View.GONE, group.visibility)
                assertEquals(View.VISIBLE, history.visibility)
                assertEquals(View.VISIBLE, native.visibility)
                native.removeView(group)
                assertEquals(View.VISIBLE, group.visibility)
                heading.text = "历史搜索"
                native.addView(group)
                observer.dispatchOnGlobalLayout()
                assertEquals(View.VISIBLE, group.visibility)
                native.removeView(group)
            }
        } finally {
            if (observer.isAlive) observer.removeOnGlobalLayoutListener(callback)
            pages.close()
            bindings.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun sharedSearchAndInboxKeepHistoryAndConversationsOnToggleAndReuse() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun <T : View> node(parent: android.view.ViewGroup, view: T, name: String? = null): T {
            if (name != null) {
                view.id = View.generateViewId()
                ids[view.id] = name
            }
            parent.addView(view)
            return view
        }
        val search = node(root, frame(), "ll4")
        val history = node(search, frame(), "k9q")
        val mixed = node(node(search, frame(), "js5"), frame(), "js6")
        val title = node(node(mixed, frame(), "js2"), android.widget.TextView(activity), "jsk")
        title.text = "猜你喜欢"
        val terms = node(mixed, android.widget.LinearLayout(activity), "js_")
        val hot = node(mixed, frame())
        val heading = node(hot, android.widget.TextView(activity)).apply { text = "热门搜索" }
        node(hot, android.widget.LinearLayout(activity))
        val inbox = node(root, frame(), "l7k")
        val chat = node(inbox, frame())
        val suggested = node(inbox, frame())
        val accounts = node(suggested, android.widget.TextView(activity), "tv_title").apply { text = "推荐账号" }
        node(node(suggested, android.widget.LinearLayout(activity)), frame())
        val accountSlot = node(inbox, frame())
        val card = node(accountSlot, frame())
        node(card, frame(), "d_e")
        val labels = node(card, frame(), "d_f")
        node(labels, frame(), "d_i")
        node(labels, frame(), "d_h")
        node(card, frame(), "d_g")
        val controls = setOf(PageCleanupItem.SEARCH_TRENDS, PageCleanupItem.INBOX_ACCOUNTS,
            PageCleanupItem.SEARCH_SUGGESTIONS)
        bindings.configure(controls)
        pages.configure(controls, false)
        fun scan(): Set<View> {
            val found = linkedMapOf<View, PageCleanupItem>()
            pages.inspect(activity, found)
            pages.reconcile(found)
            return found.keys
        }
        pages.beforeSearchDraw(activity)
        assertEquals(View.GONE, hot.visibility)
        assertEquals(View.VISIBLE, history.visibility)
        assertEquals(View.VISIBLE, suggested.visibility)
        repeat(2) {
            assertEquals(setOf(hot, suggested, accountSlot), scan())
            for (view in listOf(hot, suggested, accountSlot)) assertEquals(View.GONE, view.visibility)
            for (view in listOf(history, mixed, terms, chat, inbox)) assertEquals(View.VISIBLE, view.visibility)
            assertEquals(0, accountSlot.layoutParams.height)
        }
        accounts.text = "消息"
        heading.text = "历史搜索"
        assertEquals(setOf(accountSlot), scan())
        assertEquals(View.VISIBLE, suggested.visibility)
        assertEquals(View.VISIBLE, hot.visibility)
        bindings.configure(emptySet())
        pages.configure(emptySet(), false)
        assertEquals(View.VISIBLE, accountSlot.visibility)
        assertEquals(-1, accountSlot.layoutParams.height)
        pages.close()
        bindings.close()
    }

    // 47.6.3 on the 170 handset: a separate heading, followed by one recycler row
    // per suggestion. Nothing here depends on a display name, message or locale.
    @Config(sdk = [29, 35])
    @Test fun inboxAccountRowsCollapseIndividuallyAndRestoreAfterScrollingOrReuse() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun FrameLayout.add(name: String? = null, height: Int = -2) = FrameLayout(activity).also {
            if (name != null) {
                it.id = View.generateViewId()
                ids[it.id] = name
            }
            addView(it, -1, height)
        }
        fun FrameLayout.header() = add(height = 129).apply {
            add("q4m").add().apply { add("u35"); add("laa") }
            add("pxv")
        }
        fun FrameLayout.account() = add(height = 240).apply {
            add("x_q")
            add("iqh")
            add("p53").apply {
                add().apply { add("q1c"); add("pck") }
                for (name in listOf("x2j", "c9_", "x2m", "ua3", "j07", "x2k", "pzg", "video_reason_stub")) add(name)
            }
            add("u_s")
            add("fza")
            add("hmq")
        }
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val item = PageCleanupItem.INBOX_ACCOUNTS
        fun configure(vararg items: PageCleanupItem) {
            bindings.configure(items.toSet())
            pages.configure(items.toSet(), false)
        }
        fun scan(expected: List<View>) {
            val found = linkedMapOf<View, PageCleanupItem>()
            pages.inspect(activity, found)
            assertEquals(expected.associateWith { item }, found)
            pages.reconcile(found)
            for (row in expected) {
                assertEquals(View.GONE, row.visibility)
                assertEquals(0, row.layoutParams.height)
            }
        }
        try {
            root.header()
            root.account()
            for (listId in listOf("l7k", "l7t")) {
                val list = root.add(listId)
                val chat = list.add("w22", 216)
                val notification = list.add("uz0", 216)
                val heading = list.header()
                // 172 collapsed enough rows that the recycler mounted more than
                // the 144 children allowed in a generic page traversal.
                val rows = List(if (listId == "l7k") 160 else 5) { list.account() }
                val mixed = list.account().apply { add("w22") }
                val partial = list.account().apply { (getChildAt(2) as FrameLayout).removeViewAt(4) }
                val unrelated = list.header()
                list.add("uz0", 216)
                list.add().account()
                configure(PageCleanupItem.INBOX_HORIZONTAL)
                scan(emptyList())
                configure(item)
                repeat(2) { scan(listOf(heading) + rows) }
                for (v in listOf(list, chat, notification, mixed, partial, unrelated)) assertEquals(View.VISIBLE, v.visibility)
                assertEquals(216, chat.layoutParams.height)
                configure()
                scan(emptyList())
                assertEquals(129, heading.layoutParams.height)
                for (row in rows) {
                    assertEquals(View.VISIBLE, row.visibility)
                    assertEquals(240, row.layoutParams.height)
                }
                configure(item)
                scan(listOf(heading) + rows)
                list.removeView(heading)
                scan(rows) // heading has scrolled out, recycler attaches another account
                val later = list.account()
                scan(rows + later)
                rows.first().removeAllViews()
                rows.first().add("w22")
                scan(rows.drop(1) + later)
                assertEquals(View.VISIBLE, rows.first().visibility)
                assertEquals(240, rows.first().layoutParams.height)
                root.removeView(list)
                scan(emptyList())
                assertEquals(240, later.layoutParams.height)
            }
        } finally {
            pages.close()
            bindings.close()
        }
    }

    @Test fun inboxGapsCollapseIndependentlyAndRestoreOnDisableAndRecycle() {
        val rail = PageCleanupItem.INBOX_HORIZONTAL
        val follow = PageCleanupItem.INBOX_FOLLOW_GUIDE
        val bindings = PageCleanupBindings(CleanViewGate())
        val parent = frame()
        fun row(height: Int) = frame().also {
            parent.addView(it, FrameLayout.LayoutParams(800, height).apply { setMargins(1, 2, 3, 8) })
        }
        val first = row(477)
        val second = row(243)
        val message = row(216)
        bindings.configure(setOf(rail, follow))
        repeat(2) {
            bindings.bind(first, rail, first, inboxRow = true)
            bindings.bind(second, follow, second, inboxRow = true)
            for (view in listOf(first, second)) {
                val params = view.layoutParams as FrameLayout.LayoutParams
                assertEquals(View.GONE, view.visibility)
                assertEquals(listOf(800, 0, 1, 0, 3, 0), listOf(params.width, params.height,
                    params.leftMargin, params.topMargin, params.rightMargin, params.bottomMargin))
            }
        }
        bindings.configure(setOf(follow))
        assertEquals(View.VISIBLE, first.visibility)
        assertEquals(477, first.layoutParams.height)
        assertEquals(8, (first.layoutParams as FrameLayout.LayoutParams).bottomMargin)
        assertEquals(0, second.layoutParams.height)
        bindings.release(second)
        assertEquals(243, second.layoutParams.height)
        assertEquals(View.VISIBLE, second.visibility)
        assertEquals(216, message.layoutParams.height)
        assertEquals(View.VISIBLE, message.visibility)
        bindings.close()
    }

    @Test fun resizeLeavesNestedCardsAndSupersedingNativeLayoutParametersIntact() {
        val item = PageCleanupItem.INBOX_BANNER
        val bindings = PageCleanupBindings(CleanViewGate())
        val target = child()
        target.layoutParams = FrameLayout.LayoutParams(320, 123)
        bindings.configure(setOf(item))
        bindings.bind(target, item, target)
        assertEquals(123, target.layoutParams.height)
        bindings.bind(target, item, target, inboxRow = true)
        assertEquals(0, target.layoutParams.height)
        target.layoutParams.height = 90
        bindings.bind(target, item, target, inboxRow = true)
        assertEquals(0, target.layoutParams.height)
        bindings.configure(emptySet())
        assertEquals(90, target.layoutParams.height)
        bindings.configure(setOf(item))
        target.layoutParams = FrameLayout.LayoutParams(320, 175)
        bindings.close()
        assertEquals(175, target.layoutParams.height)
    }

    @Test fun switchesAreIndependentAndClosingRestoresLatestHostIntent() {
        val gate = CleanViewGate(); val bindings = PageCleanupBindings(gate)
        val a = Any(); val b = Any(); val one = child(); val two = child()
        bindings.bind(a, search, one); bindings.bind(b, inbox, two)
        bindings.configure(setOf(search))
        assertEquals(View.GONE, one.visibility); assertEquals(View.VISIBLE, two.visibility)
        one.visibility = gate.visibility(one, View.INVISIBLE)
        assertEquals(View.GONE, one.visibility)
        bindings.configure(setOf(inbox))
        assertEquals(View.INVISIBLE, one.visibility); assertEquals(View.GONE, two.visibility)
        bindings.close(); bindings.close()
        assertEquals(View.VISIBLE, two.visibility)
        bindings.configure(setOf(search)); assertEquals(View.INVISIBLE, one.visibility)
    }
    @Test fun rootReplacementReuseAndNullBindingReleaseOldOwnership() {
        val gate = CleanViewGate(); val bindings = PageCleanupBindings(gate)
        val component = Any(); val recycled = Any(); val one = child(); val two = child()
        bindings.configure(setOf(search))
        bindings.bind(component, search, one); assertEquals(View.GONE, one.visibility)
        bindings.bind(component, search, two)
        assertEquals(View.VISIBLE, one.visibility); assertEquals(View.GONE, two.visibility)
        bindings.bind(recycled, inbox, two)
        assertEquals(View.VISIBLE, two.visibility)
        bindings.release(component); assertEquals(View.VISIBLE, two.visibility)
        bindings.configure(setOf(inbox)); assertEquals(View.GONE, two.visibility)
        bindings.bind(recycled, inbox, null); assertEquals(View.VISIBLE, two.visibility)
        bindings.close()
    }
    @Test fun anotherGateOwnerIsNotRestoredPrematurely() {
        val gate = CleanViewGate(); val bindings = PageCleanupBindings(gate); val view = child()
        val other = CleanViewGate.Owner(true)
        gate.bind(other, view)
        bindings.configure(setOf(search)); bindings.bind(Any(), search, view)
        assertEquals(View.GONE, view.visibility)
        bindings.close(); assertEquals(View.INVISIBLE, view.visibility)
        other.clean = false; gate.refresh(); assertEquals(View.VISIBLE, view.visibility)
    }
    @Test fun equalityCollisionsDoNotMixComponentsAndCapacityDoesNotHideUntrackedRoots() {
        class EqualOwner { override fun equals(other: Any?) = other is EqualOwner; override fun hashCode() = 1 }
        val one = EqualOwner(); val two = EqualOwner(); val first = child(); val second = child()
        val bindings = PageCleanupBindings(CleanViewGate(), capacity = 2)
        bindings.configure(setOf(search)); bindings.bind(one, search, first); bindings.bind(two, search, second)
        bindings.release(one)
        assertEquals(View.VISIBLE, first.visibility); assertEquals(View.GONE, second.visibility)
        bindings.bind(one, search, first)
        val overflow = child(); bindings.bind(Any(), search, overflow)
        assertEquals(View.VISIBLE, overflow.visibility)
        bindings.close()
    }
    @Test fun stubsVideoSurfacesAndUnparentedRootsAreNotHidden() {
        val context = RuntimeEnvironment.getApplication()
        val bindings = PageCleanupBindings(CleanViewGate()); val owner = Any()
        bindings.configure(setOf(search))
        for (root in listOf(ViewStub(context), SurfaceView(context), TextureView(context), frame())) {
            frame().also { parent -> if (root !is FrameLayout) parent.addView(root) }
            val original = root.visibility
            bindings.bind(owner, search, root); assertEquals(original, root.visibility)
        }
        bindings.close()
    }
    @Test fun pendingHolderIsAppliedOnAttachAndReleasedOnDetachWithoutStaleRehide() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity); activity.setContentView(parent)
        val view = FrameLayout(activity); val owner = Any(); val bindings = PageCleanupBindings(CleanViewGate())
        bindings.configure(setOf(inbox)); bindings.bind(owner, inbox, view)
        assertEquals(View.VISIBLE, view.visibility)
        parent.addView(view); assertEquals(View.GONE, view.visibility)
        parent.removeView(view); assertEquals(View.VISIBLE, view.visibility)
        parent.addView(view); assertEquals(View.VISIBLE, view.visibility)
        bindings.bind(owner, inbox, view); assertEquals(View.GONE, view.visibility)
        bindings.close()
        assertEquals(View.VISIBLE, view.visibility)
    }

    @Config(sdk = [29, 35])
    @Test fun staticRepostPromptWorksWithEmptyCarouselAndLeavesRealNotesIntact() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stack = FrameLayout(activity)
        activity.setContentView(stack)
        val ids = mutableMapOf<View, String>(stack to "ljh")
        val types = mutableMapOf<View, String>()
        fun child(parent: FrameLayout, kind: String = "", name: String = "") = FrameLayout(activity).also {
            parent.addView(it)
            if (name.isNotEmpty()) ids[it] = name
            if (kind.isNotEmpty()) types[it] = kind
        }
        val frame = child(child(stack, name = "ey3"))
        child(frame, "X.0AOQ", "wb_guide")
        val info = child(frame, "X.0AP4", "wb_info_opt")
        val carousel = child(frame, "X.0AQt", "uhh").apply { visibility = View.GONE }
        child(info)
        child(info)
        fun targets() = VideoRepostGuide.notePrompts(carousel, ids::get) { types[it].orEmpty() }
        assertTrue(targets().isEmpty())
        val note = child(info, "X.0Ohy")
        child(note, "X.0Oi0")
        child(note, "X.0Oi2")
        child(note, "X.0Oi5")
        val prompt = child(note, "X.0Oi8").apply {
            addView(android.widget.ImageView(activity))
            addView(android.widget.TextView(activity))
        }
        assertEquals(listOf(prompt), targets())
        val item = PageCleanupItem.VIDEO_REPOST_GUIDE
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        bindings.configure(setOf(item))
        pages.configure(setOf(item), false)
        pages.reconcile(targets().associateWith { item })
        assertEquals(View.GONE, prompt.visibility)
        assertEquals(View.VISIBLE, info.visibility)
        for (i in 0..2) assertEquals(View.VISIBLE, note.getChildAt(i).visibility)
        types[prompt] = "X.0Oi5"
        pages.reconcile(targets().associateWith { item })
        assertEquals(View.VISIBLE, prompt.visibility)
        types[prompt] = "X.0Oi8"
        ids[info] = "other"
        assertTrue(targets().isEmpty())
        pages.close()
        bindings.close()
    }

    @Config(sdk = [29, 35])
    @Test fun noteGuideHidesOnlyThePencilPromptOnBothRecycledPages() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val stack = FrameLayout(activity)
        activity.setContentView(stack)
        val ids = mutableMapOf<View, String>(stack to "ljh")
        val types = mutableMapOf<View, String>()
        fun child(parent: FrameLayout, name: String = "", kind: String = "") = FrameLayout(activity).also {
            parent.addView(it)
            if (name.isNotEmpty()) ids[it] = name
            if (kind.isNotEmpty()) types[it] = kind
        }
        val slot = child(stack, "ey3")
        val frame = child(slot)
        val guide = child(frame, "wb_guide", "X.0AOQ")
        val info = child(frame, "wb_info_opt", "X.0AP4")
        val carousel = child(frame, "uhh", "X.0AQt")
        val prompts = (0..1).map { index ->
            val page = child(carousel, kind = "X.0AP4")
            if (index == 1) page.visibility = View.GONE
            child(page)
            child(page)
            val note = child(page, kind = "X.0Ohy")
            child(note, kind = "X.0Oi0")
            child(note, kind = "X.0Oi2")
            child(note, kind = "X.0Oi5")
            child(note, kind = "X.0Oi8").apply {
                addView(android.widget.ImageView(activity))
                addView(android.widget.TextView(activity))
            }
        }
        fun targets() = VideoRepostGuide.notePrompts(carousel, ids::get) { types[it].orEmpty() }
        assertEquals(prompts, targets())
        val item = PageCleanupItem.VIDEO_REPOST_GUIDE
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        fun update(on: Boolean) {
            val items = if (on) setOf(item) else emptySet()
            bindings.configure(items)
            pages.configure(items, discovery = false)
            if (on) pages.reconcile(targets().associateWith { item })
        }
        repeat(2) {
            update(true)
            for (v in prompts) {
                assertEquals(View.GONE, v.visibility)
                val note = v.parent as FrameLayout
                for (i in 0..2) assertEquals(View.VISIBLE, note.getChildAt(i).visibility)
            }
            assertEquals(View.VISIBLE, info.visibility)
            assertEquals(View.VISIBLE, slot.visibility)
            assertEquals(View.GONE, carousel.getChildAt(1).visibility)
            update(false)
            prompts.forEach { v -> assertEquals(View.VISIBLE, v.visibility) }
        }
        fun attribution() = VideoRepostGuide.attribution(carousel, ids::get) { types[it].orEmpty() }
        val attributionItem = PageCleanupItem.VIDEO_REPOST_INFO
        assertEquals(listOf(info, carousel), attribution())
        info.visibility = View.GONE
        repeat(2) {
            bindings.configure(setOf(attributionItem))
            pages.configure(setOf(attributionItem), false)
            pages.reconcile(attribution().associateWith { attributionItem })
            assertEquals(View.GONE, carousel.visibility)
            assertEquals(View.VISIBLE, guide.visibility)
            assertEquals(View.VISIBLE, stack.visibility)
            assertEquals(View.VISIBLE, slot.visibility)
            update(false)
            assertEquals(View.VISIBLE, carousel.visibility)
            assertEquals(View.GONE, info.visibility)
        }
        types[info] = "unrelated"
        assertTrue(attribution().isEmpty())
        types[info] = "X.0AP4"
        info.visibility = View.VISIBLE
        prompts[1].visibility = View.GONE
        update(true)
        types[prompts.first()] = "X.0Oi5"
        update(true)
        assertEquals(View.VISIBLE, prompts.first().visibility)
        update(false)
        assertEquals(View.GONE, prompts[1].visibility)
        types[prompts.first()] = "X.0Oi8"
        prompts.first().addView(View(activity))
        assertEquals(listOf(prompts[1]), targets())
        ids[info] = "unrelated"
        assertTrue(attribution().isEmpty())
        assertTrue(targets().isEmpty())
        pages.close()
        bindings.close()
    }

    @Config(sdk = [29, 35])
    @Test fun landingCardCollapsesIndependentlyAndRestoresOnSlotReuse() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bindings = PageCleanupBindings(CleanViewGate())
        val pages = PageSurfaces(bindings)
        @Suppress("UNCHECKED_CAST")
        val ids = PageSurfaces::class.java.getDeclaredField("ids").apply { isAccessible = true }
            .get(pages) as MutableMap<Int, String>
        fun <T : View> T.named(name: String): T = apply {
            id = View.generateViewId()
            ids[id] = name
        }
        val root = frame().named("ll4")
        activity.setContentView(root)
        val stack = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        root.addView(stack, -1, -2)
        val history = frame().named("k9q")
        val slot = frame().named("ve8")
        stack.addView(history, -1, 126)
        stack.addView(slot, -1, -2)
        stack.addView(frame().named("js5"), -1, -2)
        stack.addView(frame().named("ux_"), -1, -2)
        val panel = X.`0Gni`(activity)
        val bridge = X.`0HJ6`(activity)
        val card = com.lynx.tasm.behavior.ui.view.AndroidView(activity)
        val icon = X.`0EFl`(activity)
        slot.addView(panel, -1, 132)
        panel.addView(bridge)
        bridge.addView(card)
        card.addView(icon)
        fun configure(item: PageCleanupItem) {
            bindings.configure(setOf(item))
            pages.configure(setOf(item), false)
        }
        fun verify(hidden: Boolean) {
            val found = linkedMapOf<View, PageCleanupItem>()
            pages.inspect(activity, found)
            assertEquals(if (hidden) mapOf(panel to PageCleanupItem.SEARCH_SUGGESTIONS) else emptyMap(), found)
            pages.reconcile(found)
            root.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1853, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1440, 1853)
            assertEquals(if (hidden) View.GONE else View.VISIBLE, panel.visibility)
            assertEquals(if (hidden) 126 else 258, stack.height)
            assertEquals(View.VISIBLE, history.visibility)
            assertEquals(View.VISIBLE, slot.visibility)
        }
        try {
            configure(PageCleanupItem.SEARCH_TRENDS)
            verify(false)
            configure(PageCleanupItem.SEARCH_SUGGESTIONS)
            pages.beforeSearchDraw(activity)
            assertEquals(View.GONE, panel.visibility)
            verify(true)
            val extra = android.widget.EditText(activity)
            card.addView(extra, 0, 0)
            verify(false)
            card.removeView(extra)
            verify(true)
            val mixed = frame()
            slot.addView(mixed, 0, 0)
            verify(false)
            slot.removeView(mixed)
            verify(true)
            configure(PageCleanupItem.SEARCH_TRENDS)
            verify(false)
            ids[history.id] = "js5"
            configure(PageCleanupItem.SEARCH_SUGGESTIONS)
            verify(false)
        } finally {
            pages.close()
            bindings.close()
        }
    }

}
