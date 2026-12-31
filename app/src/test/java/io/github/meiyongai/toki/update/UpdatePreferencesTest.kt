package io.github.meiyongai.toki.subtitle.update

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [29, 35])
class UpdatePreferencesTest {
    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
    @Test fun fullStateAndUnicodeNotesSurviveNewStoreInstance() {
        val prefs = prefs(); val release = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "新功能\n修复 Bug")
        val state = UpdateState(99_000, release, ReleaseVersion(2, 1, 24))
        UpdatePreferences(prefs).write(state); assertEquals(state, UpdatePreferences(prefs).read())
        assertSame(UpdatePreferences(prefs).lock, UpdatePreferences(prefs).lock)
    }
    @Test fun previousSchemaWithNoExplicitIgnoreDoesNotMuteTheOldAnnouncement() {
        val prefs = prefs()
        prefs.edit().putString("state", """{"schema":1,"nextAutomaticAt":9223372036854775807,"pending":null,"notified":"2.1.24"}""").commit()
        val release = AppRelease(ReleaseVersion(2, 1, 24), "v2.1.24", "Notes")
        val engine = UpdateEngine(ReleaseVersion(2, 1, 23), UpdatePreferences(prefs), ReleaseSource { release })
        assertEquals(UpdateResult.Available(release), engine.check(false))
        assertTrue(engine.ignore(release))
        assertEquals(release.version, UpdatePreferences(prefs).read().ignored)
        assertEquals(UpdateResult.NotDue, engine.check(false))
    }
    @Test fun receiverUsesOnlyTheFrameworkClassAcrossTheBundleBoundary() {
        val item = AppRelease(ReleaseVersion(90, 0, 1), "v90.0.1", "示例更新")
        val received = mutableListOf<Pair<Int, String?>>()
        val wire = io.github.meiyongai.toki.subtitle.hook.updateReply { code, value ->
            received += code to value
        }
        assertEquals(android.os.Messenger::class.java, wire.javaClass)
        val parcel = android.os.Parcel.obtain()
        try {
            parcel.writeBundle(android.os.Bundle().apply { putParcelable("result", wire) })
            parcel.setDataPosition(0)
            @Suppress("DEPRECATION")
            val callback = requireNotNull(parcel.readBundle()?.getParcelable<android.os.Messenger>("result"))
            UpdateBridge.reply(callback, UpdateBridge.AVAILABLE, item)
            UpdateBridge.reply(callback, 0)
            UpdateBridge.reply(callback, UpdateBridge.FAILED)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(listOf(UpdateBridge.AVAILABLE, 0, UpdateBridge.FAILED), received.map { it.first })
            assertEquals(item, AppRelease.fromCache(requireNotNull(received.first().second)))
            assertNull(received[1].second)
            assertNull(received[2].second)
        } finally { parcel.recycle() }
    }
    @Test fun hostIgnoreUsesTheCompanionStoreAndRefusesAnUnrelatedVersion() {
        val app = RuntimeEnvironment.getApplication()
        val store = UpdatePreferences(app.getSharedPreferences("toki_app_updates", Context.MODE_PRIVATE))
        val item = AppRelease(ReleaseVersion(90, 0, 1), "v90.0.1", "Example")
        store.write(UpdateState(pending = item))
        fun ignore(value: String) = UpdateBridge.handle(app, UpdateBridge.IGNORE,
            android.os.Bundle().apply { putString("version", value) }).getBoolean("saved")
        assertFalse(ignore("90.0.2"))
        assertNull(store.read().ignored)
        assertTrue(ignore("90.0.1"))
        val engine = UpdateEngine(ReleaseVersion(2, 1, 23), store, ReleaseSource { item })
        assertEquals(UpdateResult.NotDue, engine.check(false))
        assertEquals(UpdateResult.Available(item), engine.check(true))
    }
    @Test fun updateStateNeverTouchesFeatureSettingsOrOtherPreferenceKeys() {
        val prefs = prefs(); prefs.edit().putString("existing", "preserved").commit()
        val feature = RuntimeEnvironment.getApplication().getSharedPreferences("feature-private-test", Context.MODE_PRIVATE)
        feature.edit().putBoolean("sim_spoof_enabled", true).putInt("comment_limit", 333).commit()
        val before = feature.all.toMap(); UpdatePreferences(prefs).write(UpdateState(123_000))
        assertEquals("preserved", prefs.getString("existing", null)); assertEquals(before, feature.all)
    }
    @Test fun absentStateIsFreshButCorruptionIsNotSilentlyOverwritten() {
        val prefs = prefs(); assertEquals(UpdateState(), UpdatePreferences(prefs).read())
        prefs.edit().putString("state", "broken original").commit()
        val engine = UpdateEngine(ReleaseVersion(2, 1, 23), UpdatePreferences(prefs), ReleaseSource { error("not allowed") })
        assertEquals(UpdateResult.Failed, engine.check(false)); assertEquals("broken original", prefs.getString("state", null))
    }
    @Test fun failedCommitThrowsInsteadOfPretendingThrottleWasSaved() {
        val prefs = prefs()
        val failing = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val delegate = prefs.edit()
                return object : SharedPreferences.Editor by delegate {
                    override fun putString(key: String, value: String?): SharedPreferences.Editor { delegate.putString(key, value); return this }
                    override fun commit() = false
                }
            }
        }
        assertThrows(IllegalStateException::class.java) { UpdatePreferences(failing).write(UpdateState(123)) }
    }
}
