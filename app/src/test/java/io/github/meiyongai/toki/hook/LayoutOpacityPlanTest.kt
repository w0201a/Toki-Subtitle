package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.model.LayoutElement
import io.github.meiyongai.toki.subtitle.model.LayoutGroup
import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test

class LayoutOpacityPlanTest {
    private fun item(e: LayoutElement, n: Int) = mapOf(e.opacityKey to n.toString(), e.opacityEnabledKey to true)
    private val side = mapOf(LayoutGroup.SIDE.opacityKey to "30", LayoutGroup.SIDE.opacityEnabledKey to true)

    @Test fun everyItemAloneActivatesItsRegistrationAndSurvivesExport() {
        for (e in LayoutElement.entries.filter { it.supportsOpacity }) {
            val config = ConfigSnapshot(ConfigSchema.validate(item(e, 55)))
            assertTrue(config.hasEnabledFeatures())
            assertEquals(item(e, 55), config.configuration())
            val feature = when (e) {
                LayoutElement.DANMAKU_ENTRANCE -> "DanmakuEntranceHook"
                LayoutElement.QUICK_COMMENT -> "QuickCommentCleanupHook"
                in TemplateAnchorPolicy.controls, LayoutElement.VIDEO_TEMPLATE -> "TemplateCleanupHook"
                else -> "LayoutCleanupHook"
            }
            val plan = HostFeaturePlan(config)
            assertEquals(e.name, setOf(feature), plan.features)
            assertEquals(.55f, LayoutOpacityPlan.from(plan.apply(config)).factor(e.group, e), .001f)
            assertFalse(config.boolean(e.key))
        }
    }
    @Test fun allItemsRejectOutOfRangeOrFractionalValues() {
        for (e in LayoutElement.entries.filter { it.supportsOpacity }) {
            for (invalid in listOf("-1", "101", "20.5", "NaN", "", "100%")) {
                assertThrows(IllegalArgumentException::class.java) { ConfigSchema.validate(mapOf(e.opacityKey to invalid)) }
            }
        }
    }
    @Test fun groupAloneAlsoRegistersSpecializedViews() {
        val active = HostFeaturePlan(ConfigSnapshot(side)).features
        assertTrue(active.containsAll(listOf("DanmakuEntranceHook","QuickCommentCleanupHook","TemplateCleanupHook","LayoutCleanupHook")))
    }
    @Test fun explicitHundredZeroResetAndAggregateInheritance() {
        val override = side + item(LayoutElement.AVATAR, 0) + item(LayoutElement.FOLLOW, 100)
        fun factor(values: Map<String, Any>, e: LayoutElement) = LayoutOpacityPlan.from(ConfigSnapshot(values)).factor(e.group, e)
        assertEquals(1f, factor(override, LayoutElement.FOLLOW))
        assertEquals(0f, factor(override, LayoutElement.AVATAR))
        assertEquals(.3f, factor(side, LayoutElement.FOLLOW))
        val creation = side + item(LayoutElement.CREATION_BUTTONS, 41)
        assertEquals(.41f, factor(creation, LayoutElement.ANCHOR_CAPCUT))
        assertEquals(.41f, factor(creation, LayoutElement.DUET_BUTTON))
        assertEquals(.75f, factor(creation + item(LayoutElement.VIDEO_TEMPLATE, 75), LayoutElement.ANCHOR_AI))
        assertEquals(.08f, factor(item(LayoutElement.SEARCH_LABEL, 8), LayoutElement.BOTTOM_SEARCH_RECOMMENDATIONS))
    }
    @Test fun independentNestedControlsNeverMultiplyTwice() {
        val parents = mapOf(2 to 1, 3 to 1, 4 to 3, 5 to 3, 6 to 5)
        for (outer in listOf(0f, .4f, 1f)) for (inner in listOf(0f, .2f, .4f, .8f, 1f)) {
            val factors = LayoutOpacityPlan.distribute(mapOf(6 to inner, 1 to outer), parents::get,
                { node -> parents.filterValues { it == node }.keys.toList() })
            fun actual(n: Int): Float = (factors[n] ?: 1f) * (parents[n]?.let { actual(it) } ?: 1f)
            assertEquals(outer, actual(2), .001f)
            assertEquals(outer, actual(4), .001f)
            assertEquals(inner, actual(6), .001f)
        }
    }

    @Test fun independentFadeUsesInheritedMinimumAndValidatesDuration() {
        val a = LayoutElement.TOP_SEARCH
        val b = LayoutElement.TOP_LIVE
        val values = mapOf(a.group.opacityEnabledKey to true, a.group.opacityKey to "20",
            a.fadeSecondsKey to "2", b.fadeSecondsKey to "4", b.opacityEnabledKey to true, b.opacityKey to "0")
        val plan = LayoutOpacityPlan.from(ConfigSnapshot(ConfigSchema.validate(values)))
        val floor = plan.factor(a.group, a)
        assertEquals(1f, plan.faded(floor, a, 0), .001f)
        assertEquals(.6f, plan.faded(floor, a, 1000), .001f)
        assertEquals(.75f, plan.faded(plan.factor(b.group, b), b, 1000), .001f)
        assertEquals(.2f, plan.faded(floor, a, 9000), .001f)
        assertEquals(0f, plan.faded(0f, b, 4000), .001f)
        assertEquals(floor, plan.faded(floor, null, 0), .001f)
        for (bad in listOf("-1","0","31","1.5","")) assertThrows(IllegalArgumentException::class.java) {
            ConfigSchema.validate(mapOf(a.fadeSecondsKey to bad))
        }
    }
}
