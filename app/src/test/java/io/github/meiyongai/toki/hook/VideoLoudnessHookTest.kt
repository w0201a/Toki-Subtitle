package io.github.meiyongai.toki.subtitle.hook

import io.github.meiyongai.toki.subtitle.provider.ConfigSchema
import io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class VideoLoudnessHookTest {
    @Test fun offUntilExplicitlyEnabledWithLiveRestoration() {
        val key = VideoLoudnessHook.KEY
        val feature = "VideoLoudnessHook"
        assertFalse(ConfigSchema.booleanDefault(key))
        ConfigSchema.validate(mapOf(key to true))
        val plan = HostFeaturePlan(ConfigSnapshot(emptyMap()))
        val on = ConfigSnapshot(mapOf(key to true), 2)
        assertTrue(feature in plan.liveCandidates(on))
        assertTrue(HostFeaturePlan.liveSymbols(listOf(feature)).isEmpty())
        assertTrue(plan.admitLive(feature))
        assertTrue(plan.apply(on).boolean(key))
        assertFalse(plan.requiresRestart(feature, on))
        assertFalse(plan.apply(ConfigSnapshot(mapOf(key to false), 3)).boolean(key))
    }

    @Test fun sourceTakesPrecedenceOverTargetsAndNativePreferences() {
        val options = mapOf("volume_loud_src" to -12f, "volume_loud_target" to -18f, "target_loudness" to -16f)
        assertEquals(-12.0, VideoLoudnessHook.sourceLevel(options))
        assertNull(VideoLoudnessHook.sourceLevel(options - "volume_loud_src"))
    }

    @Test fun fallbackOnlyReadsValidMeasuredLoudness() {
        fun read(text: String) = VideoLoudnessHook.sourceLevel(mapOf("volume_loud_src" to 0,
            "header_bitrate_volume_info" to text))
        assertEquals(-9.5, read("""{"Loudness":-9.5}"""))
        assertNull(read("""{"Loudness":0}"""))
        assertNull(read("""{"Peak":0.5}"""))
        assertNull(read("{"))
        assertNull(read(" ".repeat(16384) + """{"Loudness":-9.5}"""))
    }
}
