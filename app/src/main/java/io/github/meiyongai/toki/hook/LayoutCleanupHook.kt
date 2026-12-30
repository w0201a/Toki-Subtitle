package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedModule
import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** 在原生控件绑定入口登记隐藏所有权，视图复用和宿主重新显示均遵守当前设置。 */
object LayoutCleanupHook {
    private const val FEATURE = "LayoutCleanupHook"
    private val owners = LayoutElement.entries.associateWith { CleanViewGate.Owner(hiddenVisibility = View.GONE) }
    private val bindings = WeakHashMap<View, LayoutElement>()
    private val reported = mutableMapOf<LayoutElement, Pair<Boolean, Int>>()
    /** Only record the two control states, with no screen or account data. Runs under the gate lock. */
    private fun reportControl(view: View, element: LayoutElement) {
        if (element != LayoutElement.FOLLOW && element != LayoutElement.BOTTOM_CREATE) return
        val state = owners.getValue(element).clean to view.visibility
        if (reported.put(element, state) != state) {
            android.util.Log.i("TokiLayout", "control=${element.name} hidden=${state.first} visibility=${state.second}")
        }
    }
    private val gate get() = HostViewVisibility.gate
    private var opacity: LayoutOpacityGate? = null
    private val dynamicOwner = CleanViewGate.Owner(clean = true, hiddenVisibility = View.GONE)
    private val dynamic = DynamicLayoutBindings<View>(DiscoverySelection::selected) { view, hide ->
        if (hide) {
            gate.bind(dynamicOwner, view)
            gate.refresh(view)
        } else gate.unbind(dynamicOwner, view)
    }

    /**
     * 登记控件的新语义；复用到其他栏目时解除旧规则，不影响原生选择和页面控制器。
     * @param view 原生完整控件。
     * @param element 当前语义；null 表示此控件不在净化目录中。
     * @param group 实际布局区域；顶部工具栏入口保留顶部透明度归属。
     * @return Unit。
     * Callers: init 中的原生控件绑定回调。
     */
    private fun bind(view: View, element: LayoutElement?, group: LayoutGroup? = element?.group,
                     area: String? = null, tag: String? = null) = synchronized(gate) {
        val previous = bindings.remove(view)
        opacity?.bind(view, group, element, FEATURE)
        if (previous != null && previous != element) gate.unbind(owners.getValue(previous), view)
        dynamic.bind(view, area.takeIf { element == null }, tag)
        if (element != null) {
            bindings[view] = element
            gate.bind(owners.getValue(element), view)
            gate.refresh(view)
            reportControl(view, element)
        }
    }

    /**
     * 校验原生导航、视频组件和奖励入口契约后安装，顶部页面切换由独立事务过滤。
     * @param module 模块实例。
     * @param loader 官方 TikTok 类加载器。
     * @return Unit；契约不满足时由注册事务撤销并报告。
     * Callers: TokiModule.installHost。
     */
    fun init(module: XposedModule, loader: ClassLoader) {
        val top = HostSymbols.resolve(loader, HostSymbol.LAYOUT_TOP_TABS).declaredMethods.single {
            it.name == HostSymbols.member(HostSymbol.LAYOUT_TOP_TABS, "bind")
        }.apply { isAccessible = true }
        check(top.parameterCount == 2 && top.parameterTypes[0] == View::class.java)
        val topTag = top.parameterTypes[1].getMethod("tag")
        check(topTag.returnType == String::class.java)
        val topView = top.returnType.declaredFields.single {
            it.type != View::class.java && it.type != top.declaringClass &&
                View::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
        }.apply { isAccessible = true }
        val topStrip = loader.loadClass("com.ss.android.ugc.aweme.homepage.ui.view.tab.top.MainTabStrip")
        val topStripCreated = topStrip.getDeclaredConstructor(android.widget.FrameLayout::class.java)
        val topStripView = topStrip.declaredFields.single {
            !Modifier.isStatic(it.modifiers) && android.widget.HorizontalScrollView::class.java.isAssignableFrom(it.type)
        }.apply { isAccessible = true }
        check(topStripView.type.getMethod("setSelectedTabIndicatorHeight", Int::class.javaPrimitiveType).returnType == Void.TYPE)
        val toolbar = HostSymbols.resolve(loader, HostSymbol.LAYOUT_TOOLBAR).getDeclaredMethod(
            HostSymbols.member(HostSymbol.LAYOUT_TOOLBAR, "tag"), View::class.java, String::class.java
        ).apply { check(Modifier.isStatic(modifiers)); isAccessible = true }
        val bottomType = HostSymbols.resolve(loader, HostSymbol.LAYOUT_BOTTOM_ITEM)
        check(View::class.java.isAssignableFrom(bottomType))
        val iconData = bottomType.getMethod("getIconData").returnType
        val bottom = bottomType.getConstructor(iconData)
        val dataConstructor = iconData.superclass.getDeclaredConstructor(
            android.content.Context::class.java, String::class.java, String::class.java
        ).apply { isAccessible = true }
        val tags = java.util.Collections.synchronizedMap(WeakHashMap<Any, String>())
        val components = mapOf(
            "com.ss.android.ugc.aweme.feed.landscape.LandscapeEntranceAssem" to LayoutElement.LANDSCAPE,
            "com.ss.android.ugc.aweme.ui.feed.photos.assem.PhotoNumIndicatorAssem" to LayoutElement.PHOTO_INDICATORS,
            "com.ss.android.ugc.aweme.ui.feed.photos.assem.AbsPhotosDotIndicatorAssem" to LayoutElement.PHOTO_INDICATORS,
            "com.ss.android.ugc.aweme.ui.feed.photos.assem.TopPhotosDotIndicatorAssem" to LayoutElement.PHOTO_INDICATORS,
            "com.ss.android.ugc.aweme.ui.feed.photos.assem.TabletsPhotosDotIndicatorAssem" to LayoutElement.PHOTO_INDICATORS,
            "com.ss.android.ugc.aweme.feed.assem.quickreply.QuickDMBoxAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.quickreply.MUFQuickDMBoxAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.quickreply.MUFQuickDMBoxAssemV2" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.story.QuickDMEntranceAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.story.QuickDMEntranceAssemV2" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.unreadshare.ShareUnreadVideoQuickDMAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.sharer.VideoExposeSharerInformationAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.story.feed.immersive.dm.StoryQuickDMBottomBarAssem" to LayoutElement.QUICK_MESSAGE,
            "com.ss.android.ugc.aweme.feed.assem.usercard.VideoUserCardAssem" to LayoutElement.USER_CARD,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.BottomSurveyAssem" to LayoutElement.SURVEY,
            "com.ss.android.ugc.aweme.feed.assem.pushsurvey.PushSurveyAssem" to LayoutElement.PUSH_SURVEY,
            "com.ss.android.ugc.aweme.feed.assem.earlyfeedback.EarlyFeedbackButtonAssem" to LayoutElement.FEEDBACK_SURVEY,
            "com.ss.android.ugc.aweme.commercialize.feed.assem.product.AdProductTileAssem" to LayoutElement.AD_PRODUCT,
            "com.ss.android.ugc.aweme.commercialize.feed.assem.interactivead.AdInteractiveAssem" to LayoutElement.AD_INTERACTIVE,
            "com.ss.android.ugc.aweme.commercialize.feed.assem.playfun.AdPlayFunAssem" to LayoutElement.AD_PLAYABLE,
            "com.ss.android.ugc.aweme.feed.assem.commoditycard.CustomCommodityCardAssem" to LayoutElement.COMMODITY_CARD,
            "com.ss.android.ugc.aweme.ad.feed.liveshopping.AdAnoleSlotBottomBannerAssem" to LayoutElement.AD_LIVE_SHOPPING,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.banner.FeedCommonBannerAssem" to LayoutElement.BOTTOM_BANNERS,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.banner.standard.StandardInteractBottomBannerAssem" to LayoutElement.BOTTOM_BANNERS,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.InteractReferralBottomBannerAssem" to LayoutElement.REFERRAL_REWARD,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.GiftBagBottomBarAssem" to LayoutElement.GIFT_BAG,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.LiveTaskBarBottomBarAssem" to LayoutElement.LIVE_TASK,
            "com.ss.android.ugc.aweme.feed.assem.collab.CollabInvitedButtonAssem" to LayoutElement.COLLAB_BUTTON,
            "com.ss.android.ugc.aweme.feed.assem.analyticsinspiration.AnalyticsInspirationButtonAssem" to LayoutElement.INSPIRATION_BUTTON,
            "com.ss.android.ugc.aweme.story.feed.immersive.component.bottombutton.addtostorybutton.assem.AddToStoryButtonFeedAssem" to LayoutElement.STORY_BUTTON,
            "com.ss.android.ugc.aweme.feed.assem.tikbot.TakoAssem" to LayoutElement.TAKO,
            "com.ss.android.ugc.aweme.feed.assem.tikbot.TakoAssemRoof" to LayoutElement.TAKO,
            "com.ss.android.ugc.aweme.feed.assem.incentive.IncentiveBottomButtonAssem" to LayoutElement.REWARDS,
            "com.ss.android.ugc.aweme.feed.assem.incentive.IncentiveShareButtonAssem" to LayoutElement.REWARDS,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.InteractPlayListBottomBarAssem" to LayoutElement.PLAYLIST,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.PlayListStandardBannerAssem" to LayoutElement.PLAYLIST,
            "com.ss.android.ugc.aweme.feed.assem.duetbutton.VideoDuetButtonAssem" to LayoutElement.DUET_BUTTON,
            "com.ss.android.ugc.aweme.feed.assem.stitchbutton.VideoStitchButtonAssem" to LayoutElement.STITCH_BUTTON,
            "com.ss.android.ugc.aweme.feed.assem.pugc.VideoTemplateButtonAssem" to LayoutElement.VIDEO_TEMPLATE,
            "com.ss.android.ugc.aweme.feed.assem.addyours.AddYoursEntranceButtonAssem" to LayoutElement.ADD_YOURS_BUTTON,
            "com.ss.android.ugc.aweme.feed.assem.live.LiveNoticeCTAButtonAssem" to LayoutElement.LIVE_NOTICE,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.AdFeedSearchBottomBarAssem" to LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.FeedEcSearchBottomBarAssem" to LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS,
            "com.ss.android.ugc.feed.platform.panel.autoscroll.AutoScrollComponent" to LayoutElement.AUTO_SCROLL_STOP,
            "com.ss.android.ugc.aweme.feed.assem.avatar.FeedAvatarAssemWrap" to LayoutElement.AVATAR,
            "com.ss.android.ugc.aweme.feed.assem.digg.VideoDiggAssem" to LayoutElement.LIKE,
            "com.ss.android.ugc.aweme.feed.assem.videocomment.VideoCommentAssem" to LayoutElement.COMMENT,
            "com.ss.android.ugc.aweme.feed.favorite.VideoFavoriteAssem" to LayoutElement.FAVORITE,
            "com.ss.android.ugc.aweme.feed.assem.share.VideoShareAssem" to LayoutElement.SHARE,
            "com.ss.android.ugc.aweme.feed.assem.music.VideoMusicCoverAssem" to LayoutElement.MUSIC,
            "com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoAuthorInfoRelationAssem" to LayoutElement.AUTHOR,
            "com.ss.android.ugc.aweme.feed.assem.desc.VideoDescAssem" to LayoutElement.DESCRIPTION,
            "com.ss.android.ugc.aweme.feed.assem.music.VideoMusicTitleAssem" to LayoutElement.MUSIC_TITLE,
            "com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoInfoGenreTagContainerAssem" to LayoutElement.TAGS,
            "com.ss.android.ugc.feed.platform.cell.interact.info.horiontag.FcpHighTagAssem" to LayoutElement.TAGS,
            "com.ss.android.ugc.feed.platform.cell.interact.info.horiontag.FcpMetaTagAssem" to LayoutElement.TAGS,
            "com.ss.android.ugc.feed.platform.cell.interact.info.bottomlabel.FcpBottomTagContainerAssem" to LayoutElement.TAGS,
            "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.FeedSearchBottomBarAssem" to LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS
        ).toMutableMap().apply {
            // 新增变体按实际组件能力登记；主体入口仍执行严格契约验证。
            for ((name, element) in mapOf(
                "com.ss.android.ugc.aweme.feed.assem.duetbutton.VideoDuetStandardButtonAssem" to LayoutElement.DUET_BUTTON,
                "com.ss.android.ugc.aweme.feed.assem.template.VideoTemplateAssem" to LayoutElement.VIDEO_TEMPLATE,
                "com.ss.android.ugc.aweme.feed.assem.template.TemplateAssem" to LayoutElement.VIDEO_TEMPLATE,
                "com.ss.android.ugc.aweme.share.panel.SharePanelAssem" to LayoutElement.SHARE_PANEL,
                "com.ss.android.ugc.aweme.internalshare.impl.panel.SharePanelAssem" to LayoutElement.SHARE_PANEL,
            )) {
                val variant = try {
                    loader.loadClass(name)
                } catch (missing: ClassNotFoundException) {
                    HookRuntime.event(FEATURE, "宿主未提供可选布局组件：$name")
                    null
                }
                if (variant != null) put(name, element)
            }
        }.mapNotNull { (name, element) ->
            if (!TemplateComponentSemantics.permitsClassOnlyMapping(name, element)) {
                HookRuntime.event(FEATURE, "共享渲染器缺少模板业务判定，保持原界面：$name")
                return@mapNotNull null
            }
            try {
                val type = loader.loadClass(name)
                Triple(type.getMethod("onViewCreated", View::class.java), type, element)
            } catch (error: ReflectiveOperationException) {
                HookRuntime.failure("LayoutComponent:$name", error, "组件契约不可用，已撤销")
                null
            }
        }
        val componentTypes = components.map { it.second to it.third }
        val photoIndicators = PhotoIndicatorTargets.resolve(loader) { name, error ->
            HookRuntime.event(FEATURE, "图片指示器子控件契约不可用，保留轮播：$name type=${error.javaClass.simpleName}")
        }
        val opacityGate = HostLayoutOpacity.acquire(module, FEATURE)
        opacity = opacityGate
        HostViewVisibility.acquire(module, FEATURE)
        HookRuntime.onDispose(FEATURE) {
            opacity = null
            owners.values.forEach(gate::detach)
            synchronized(gate) {
                dynamic.clear()
                bindings.clear()
            }
            tags.clear()
        }
        HookRuntime.subscribe(FEATURE) { snapshot ->
            owners.forEach { (element, owner) ->
                owner.clean = LayoutCleanupPolicy.hidden(element, snapshot)
            }
            synchronized(gate) {
                dynamic.refresh(snapshot != null)
                gate.refresh()
                bindings.forEach { (view, element) -> reportControl(view, element) }
            }
            if (snapshot != null) HookRuntime.appliedConfiguration(FEATURE, snapshot)
        }
        module.trackHook(FEATURE, top, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val tag = chain.args[1]?.let { topTag.invoke(it) as? String }
            val view = topView.get(result) as View
            val element = tag?.let { LayoutElement.navigation(LayoutGroup.TOP, it) }
            if (element == null && !tag.isNullOrBlank()) CleanupDiscovery.unknown(FEATURE, "top", tag)
            bind(view, element, area = "top", tag = tag)
            result
        }
        module.trackHook(FEATURE, topStripCreated, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            opacityGate?.bind(topStripView.get(chain.thisObject) as View, LayoutGroup.TOP, owner = FEATURE)
            result
        }
        module.trackHook(FEATURE, toolbar, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val tag = chain.args[1] as? String
            val element = tag?.let { LayoutElement.toolbar(it) }
            if (element == null && !tag.isNullOrBlank()) CleanupDiscovery.unknown(FEATURE, "toolbar", tag)
            bind(chain.args[0] as View, element, if (element != null) LayoutGroup.TOP else null, "toolbar", tag)
            result
        }
        module.trackHook(FEATURE, dataConstructor, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val data = chain.thisObject
            val tag = chain.args[1] as? String
            if (data != null && !tag.isNullOrBlank()) tags[data] = tag
            result
        }
        module.trackHook(FEATURE, bottom, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            val tag = chain.args[0]?.let { tags[it] }
            val element = LayoutCleanupPolicy.bottomElement(tag)
            if (element == null && !tag.isNullOrBlank()) CleanupDiscovery.unknown(FEATURE, "bottom", tag)
            val view = chain.thisObject as? View
            if (view != null) bind(view, element, area = "bottom", tag = tag)
            if (view == null || (element == null && LayoutCleanupPolicy.dynamicKey("bottom", tag) == null)) {
                HookRuntime.count(FEATURE, if (tag == null) "底栏控件缺少标签" else "底栏控件未匹配")
            }
            result
        }
        for (method in components.map { it.first }.distinct()) {
            module.trackHook(FEATURE, method, requiresConfiguration = false).intercept { chain ->
                val result = chain.proceed()
                val instance = checkNotNull(chain.thisObject)
                val selected = LayoutComponentSelector.select(instance, componentTypes)
                selected?.let { element ->
                    val root = chain.args[0] as View
                    if (element == LayoutElement.PHOTO_INDICATORS) {
                        photoIndicators.targets(instance, root).forEach { bind(it, element) }
                    } else bind(root, element)
                }
                result
            }
        }
        // A changed follow-button contract must not revoke the rest of the layout controls.
        val avatarName = "com.ss.android.ugc.aweme.feed.assem.avatar.FeedAvatarDefaultAssem"
        val followFeature = "LayoutComponent:$avatarName"
        HookRuntime.dependent(FEATURE, followFeature)
        HookRuntime.install(followFeature) {
            val avatar = loader.loadClass(avatarName)
            val follow = avatar.declaredFields.single {
                it.type == ViewGroup::class.java && !Modifier.isStatic(it.modifiers)
            }.apply { isAccessible = true }
            val avatarCreated = avatar.getMethod("onViewCreated", View::class.java)
            val buttons = FollowBindings<View> { view ->
                if (bindings[view] == LayoutElement.FOLLOW) bind(view, null)
            }
            HookRuntime.onDispose(followFeature) { synchronized(gate) { buttons.clear() } }
            module.trackHook(followFeature, avatarCreated, requiresConfiguration = false).intercept { chain ->
                val result = chain.proceed()
                val owner = chain.thisObject?.takeIf(avatar::isInstance) ?: return@intercept result
                val target = LayoutCleanupPolicy.childTarget(follow, owner, chain.args[0]) as? View
                val bound = synchronized(gate) {
                    buttons.update(owner, target)
                    LayoutCleanupPolicy.bindIfPresent(target, LayoutElement.FOLLOW) { view, item ->
                        bind(view, item)
                    }
                }
                if (!bound) HookRuntime.count(FEATURE, "头像暂无关注控件")
                result
            }
        }
        CleanupComponentDiscovery.install(module, loader, FEATURE)
        HookRuntime.install("LayoutNavigation") { LayoutNavigationHook.init(module, loader) }
        HookRuntime.dependent(FEATURE, "LayoutMinis")
        HookRuntime.install("LayoutMinis") { MinisCleanupHook.init(module, loader) }
        HookRuntime.dependent(FEATURE, "LayoutRewards")
        HookRuntime.install("LayoutRewards") {
        val rewardWidget = loader.loadClass("com.bytedance.touchpoint.ui.pendant.SpecActWidget")
        val rewardBind = rewardWidget.getMethod("bind", ViewGroup::class.java)
        val rewardView = rewardWidget.getDeclaredField("specActStaticView").apply {
            check(View::class.java.isAssignableFrom(type) && !Modifier.isStatic(modifiers))
            isAccessible = true
        }
        module.trackHook("LayoutRewards", rewardBind, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            (LayoutCleanupPolicy.childTarget(rewardView, chain.thisObject, chain.args[0]) as? View)
                ?.let { bind(it, LayoutElement.REWARDS) }
            result
        }
        }
        HookRuntime.dependent(FEATURE, "LayoutTimers")
        HookRuntime.install("LayoutTimers") {
        val timer = loader.loadClass("com.bytedance.touchpoint.core.pendant.base.BaseTimerPendantManager")
        val timerBind = timer.declaredMethods.single {
            it.parameterTypes.contentEquals(arrayOf(android.content.Context::class.java, ViewGroup::class.java)) &&
                it.returnType == Void.TYPE
        }.apply { isAccessible = true }
        val timerView = timer.declaredFields.single {
            View::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
        }.apply { isAccessible = true }
        val feedTimers = listOf(
            "com.bytedance.touchpoint.core.pendant.feed.FeedTimerPendantManger",
            "com.bytedance.touchpoint.core.pendant.ad.AdFeedTimerPendantManager",
            "com.bytedance.touchpoint.core.pendant.videodetail.DetailTaskEventPendantManager",
            "com.bytedance.touchpoint.core.pendant.ad.ADTaskEventPendantManager",
            "com.bytedance.touchpoint.core.pendant.ad.ADNewStarTimerPendantManager"
        ).mapNotNull { name -> try { loader.loadClass(name) } catch (_: ClassNotFoundException) { null } }

        module.trackHook("LayoutTimers", timerBind, requiresConfiguration = false).intercept { chain ->
            val result = chain.proceed()
            if (feedTimers.any { it.isInstance(chain.thisObject) }) {
                (LayoutCleanupPolicy.childTarget(timerView, chain.thisObject, chain.args[1]) as? View)
                    ?.let { bind(it, LayoutElement.REWARDS) }
            }
            result
        }
        }
    }
}
