package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.net.NetworkCapabilities
import io.github.meiyongai.toki.subtitle.hook.CommentRepository.Command
import io.github.meiyongai.toki.subtitle.hook.CommentRepository.Lane
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OfflineCommentAccessTest {
    @Test fun localOnlyPlaybackDoesNotCancelOptedInBackgroundCache() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        // This is a host-side adapter fixture: supply a verified read-only framework
        // snapshot explicitly instead of writing manager preferences through an Activity.
        val client = io.github.meiyongai.toki.subtitle.provider.ConfigClient
        val storeType = io.github.meiyongai.toki.subtitle.provider.ConfigStore::class.java
        fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
        for (name in listOf("listeners", "stateListeners"))
            (field(client.javaClass, name).get(null) as MutableCollection<*>).clear()
        for (name in listOf("initialized", "host")) field(client.javaClass, name).set(null, false)
        for (name in listOf("connectionChanged", "hostSessionTransform", "effectiveCache")) field(client.javaClass, name).set(null, null)
        val store = field(client.javaClass, "store").get(null)
        for (name in listOf("current", "syncError", "local", "remote")) field(storeType, name).set(store, null)
        for (name in listOf("isReady", "host")) field(storeType, name).set(store, false)
        val remote = activity.getSharedPreferences("comment-access-framework", android.content.Context.MODE_PRIVATE)
        remote.edit().putInt(io.github.meiyongai.toki.subtitle.provider.ConfigStore.PROTOCOL, 1)
            .putLong(io.github.meiyongai.toki.subtitle.provider.ConfigStore.REVISION, 1L)
            .putBoolean(TranslationNetworkPolicy.KEY, true)
            .putBoolean(OfflineCommentDownloadHook.KEY, true).commit()
        assertEquals(CommentNetworkAccess.NONE, CommentNetworkAccess.current())
        assertTrue(client.initHost({ remote }, {}))
        assertTrue(io.github.meiyongai.toki.subtitle.provider.ConfigClient.isReady)
        HookRuntime.start("comment-access-test") { _, _ -> }; HookRuntime.attach(activity)
        val connectivity = activity.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val shadow = org.robolectric.Shadows.shadowOf(connectivity)
        val network = org.robolectric.shadows.ShadowNetwork.newInstance(42)
        val info = org.robolectric.shadows.ShadowNetworkInfo.newInstance(android.net.NetworkInfo.DetailedState.CONNECTED,
            android.net.ConnectivityManager.TYPE_WIFI, 0, true, true)
        shadow.addNetwork(network, info); shadow.setActiveNetworkInfo(info)
        val capabilities = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        org.robolectric.Shadows.shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadow.setNetworkCapabilities(checkNotNull(connectivity.activeNetwork), capabilities)
        assertFalse(TranslationNetworkPolicy.capture().permitsNetwork())
        assertTrue("legacy background", OfflineCommentDownloadHook.networkAllowed())
        assertEquals(background, CommentNetworkAccess.current())
        val request = OfflineCommentDownloadHook.capture()
        val caps = org.robolectric.Shadows.shadowOf(capabilities)
        for (required in listOf(NetworkCapabilities.NET_CAPABILITY_VALIDATED, NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            caps.removeCapability(required)
            assertEquals(CommentNetworkAccess.NONE, CommentNetworkAccess.current())
            assertFalse(OfflineCommentDownloadHook.networkAllowed())
            assertFalse(request.permitsNetwork())
            caps.addCapability(required)
            assertEquals(background, CommentNetworkAccess.current())
            assertFalse(request.permitsNetwork())
            assertTrue(OfflineCommentDownloadHook.capture().permitsNetwork())
        }
        controller.pause().stop().destroy()
    }

    @get:Rule val folder = TemporaryFolder()
    private val file get() = folder.root.resolve("sample.sqlite")
    private val account = "b".repeat(64)
    private val video = "sample"
    private val quotas = OfflineCommentBudget.Quotas(4, 2, 1)
    private val background = CommentNetworkAccess(true, false)
    private val manual = CommentNetworkAccess(false, true)
    private val both = CommentNetworkAccess(true, true)
    private fun open() = CommentRepository(RuntimeEnvironment.getApplication(), file)
    private fun CommentRepository.seed(enroll: Boolean) {
        register(account, video, "model", quotas, "zh-hans", enrollForCache = enroll)
        val asset = OfflineCommentData.Media("c".repeat(64), OfflineCommentData.MediaKind.IMAGE, emptyList(), false)
        val rows = listOf("first", "second").map { id ->
            OfflineCommentData.Row(id, "a", "", "", "source $id", null, "zh-hans", 0, 0L,
                media = listOf(asset), mediaKnown = true)
        }
        importPage(OfflineCommentData.Snapshot(account, video, 0, rows, 4, true, false, 2))
    }
    private fun CommentRepository.expectBlocked(access: CommentNetworkAccess) {
        for (lane in Lane.entries) {
            assertNull(nextDelay(account, lane, 0, access))
            assertNull(claim(account, lane, 0, access))
        }
    }

    @Test fun permissionMatrixAndRunningRequestsKeepTheirOwnRoute() {
        for (cache in listOf(false, true)) for (local in listOf(false, true)) for (online in listOf(false, true)) {
            val access = CommentNetworkAccess.resolve(cache, local, online)
            assertEquals(cache && online, access.permits(manualRequest = false))
            assertEquals(TranslationNetworkPolicy.allowsRemote(true, local, online), access.permits(manualRequest = true))
            assertEquals(online && (cache || !local), access.available)
        }
        var access = both
        val pendingManual = LocalOnlyRequest { access.permits(true) }
        val pendingCache = LocalOnlyRequest { access.permits(false) }
        access = background
        assertFalse(pendingManual.permitsNetwork())
        assertTrue(pendingCache.permitsNetwork())
        access = manual
        assertFalse(pendingCache.permitsNetwork())
        assertFalse(pendingManual.permitsNetwork())
    }

    @Test fun onlyAnEnrolledVideoCanUseTheCacheGrantAndAllLanesResume() {
        open().use { repo ->
            repo.seed(false)
            repo.expectBlocked(both)
            repo.register(account, video, "", quotas, "zh-hans", enrollForCache = false)
        }
        open().use { repo ->
            repo.expectBlocked(background)
            repo.register(account, video, "model", quotas, "zh-hans", enrollForCache = true)
            repo.register(account, video, "model", quotas, "zh-hans", enrollForCache = false)
            repo.expectBlocked(manual)
            repo.expectBlocked(CommentNetworkAccess.NONE)
            for (lane in Lane.entries) {
                assertEquals(250L, repo.nextDelay(account, lane, 0, background))
                val job = repo.claim(account, lane, 0, background)!!
                assertFalse(job.manualAuthorized)
                repo.release(job)
                assertFalse(repo.leaseAlive(job))
            }
        }
        open().use { repo -> assertNotNull(repo.claim(account, Lane.SOURCE, 0, background)) }
    }

    @Test fun pausedOrPendingSingleRowNeverBorrowsTheBackgroundGrant() {
        open().use { repo ->
            repo.seed(true)
            repo.submitCommand(account, video, Command.Translate("first"))
            val sibling = repo.claim(account, Lane.TRANSLATION, 0, background)!!
            assertEquals("second", sibling.item)
            assertTrue(repo.commitTranslation(sibling, "缓存"))
            assertNull(repo.nextDelay(account, Lane.TRANSLATION, 1, background))
            assertNull(repo.claim(account, Lane.TRANSLATION, 1, background))
            repo.submitCommand(account, video, Command.Pause)
            repo.submitCommand(account, video, Command.Translate("first"))
            repo.expectBlocked(background)
            val one = repo.claim(account, Lane.TRANSLATION, 2, both)!!
            assertTrue(one.manualAuthorized)
            assertFalse(background.permits(one.manualAuthorized))
            repo.submitCommand(account, video, Command.Pause)
            assertFalse(repo.commitTranslation(one, "迟到"))
            repo.expectBlocked(both)
        }
    }

    @Test fun localBrowsingAndRealQueueMembershipAgreeInTheReaderAndDashboard() {
        fun CommentRepository.expectPhase(phase: String) {
            val counts = progressCounts(account)
            assertEquals(phase, readVideo(account, video)!!.phase)
            assertEquals(if (phase == "local") 1 else 0, counts.getValue("localOnly"))
            assertEquals(if (phase == "queued") 1 else 0, counts.getValue("queued"))
        }
        open().use { repo ->
            repo.seed(false)
            repo.expectPhase("local")
            repo.submitCommand(account, video, Command.Translate("first"))
            repo.expectPhase("queued")
            val work = repo.claim(account, Lane.TRANSLATION, 0, manual)!!
            repo.expectPhase("running")
            assertTrue(repo.commitTranslation(work, "已保存"))
            repo.expectPhase("local")
        }
        open().use { repo ->
            repo.expectPhase("local")
            repo.submitCommand(account, video, Command.Pause)
            repo.expectPhase("paused")
            repo.submitCommand(account, video, Command.Resume)
            repo.expectPhase("queued")
        }
    }

    private fun CommentRepository.blocked(access: CommentNetworkAccess) =
        progressCounts(account, access).getValue("networkBlocked")

    @Test fun singleTranslationKeepsOtherCommentsAndMediaLocal() {
        open().use { repo ->
            repo.seed(false)
            assertEquals(0, repo.blocked(CommentNetworkAccess.NONE))
            repo.submitCommand(account, video, Command.Translate("first"))
            val state = repo.readVideo(account, video)!!
            assertTrue(state.translationStates.getValue("first").registered)
            assertFalse(state.translationStates.getValue("second").registered)
            assertFalse(state.mediaStates.values.single().registered)
            assertEquals(0, repo.blocked(manual))
            assertEquals(0, repo.blocked(both))
            assertEquals(1, repo.blocked(background))
            assertEquals(1, repo.blocked(CommentNetworkAccess.NONE))
            val job = repo.claim(account, Lane.TRANSLATION, 0, manual)!!
            repo.fail(job, java.io.IOException("sample"), 1)
            assertEquals(1, repo.progressCounts(account, manual).getValue("retrying"))
            assertEquals(0, repo.blocked(manual))
            assertEquals(1, repo.blocked(background))
        }
        open().use { repo ->
            assertEquals(0, repo.blocked(manual))
            repo.submitCommand(account, video, Command.Pause)
            assertEquals(0, repo.blocked(CommentNetworkAccess.NONE))
        }
    }

    @Test fun mixedGrantsCountEachAffectedVideoOnceAndRespectPause() {
        open().use { repo ->
            repo.seed(true)
            assertEquals(0, repo.blocked(background))
            assertEquals(1, repo.blocked(manual))
            repo.submitCommand(account, video, Command.Translate("first"))
            assertEquals(1, repo.blocked(background))
            assertEquals(1, repo.blocked(manual))
            assertEquals(0, repo.blocked(both))
            repo.register(account, "another", "download", quotas, "zh-hans", enrollForCache = false)
            repo.submitCommand(account, "another", Command.Prepare)
            assertEquals(2, repo.blocked(background))
            assertEquals(1, repo.blocked(manual))
            assertEquals(2, repo.blocked(CommentNetworkAccess.NONE))
            repo.submitCommand(account, video, Command.Pause)
            assertEquals(1, repo.blocked(background))
            assertEquals(0, repo.blocked(manual))
            repo.submitCommand(account, video, Command.Resume)
            assertEquals(0, repo.blocked(manual))
            assertEquals(1, repo.blocked(background))
        }
    }

    @Test fun manualVideoRemainsManualAfterRestartAndNeverEnablesBackground() {
        open().use { repo ->
            repo.seed(false)
            repo.submitCommand(account, video, Command.Prepare)
        }
        open().use { repo ->
            repo.expectBlocked(background)
            for (lane in Lane.entries) {
                assertNotNull(repo.nextDelay(account, lane, 0, manual))
                val job = repo.claim(account, lane, 0, both)!!
                assertTrue(job.manualAuthorized)
                assertFalse(background.permits(job.manualAuthorized))
            }
        }
    }
}

// Older queue fixtures vary the cache switch with manual online operation permitted.
internal fun CommentRepository.claim(account: String, lane: Lane, now: Long, backgroundAllowed: Boolean) =
    claim(account, lane, now, CommentNetworkAccess(backgroundAllowed, manual = true))
internal fun CommentRepository.nextDelay(account: String, lane: Lane, now: Long, backgroundAllowed: Boolean) =
    nextDelay(account, lane, now, CommentNetworkAccess(backgroundAllowed, manual = true))
