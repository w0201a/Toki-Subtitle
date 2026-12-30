package io.github.meiyongai.toki.subtitle.hook

import android.database.sqlite.SQLiteDatabase
import io.github.meiyongai.toki.subtitle.hook.CommentRepository.Command
import io.github.meiyongai.toki.subtitle.hook.CommentRepository.Lane
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class PausedCommentTranslationTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = folder.root.resolve("sample.sqlite")
    private val account = "a".repeat(64)
    private val video = "paused"
    private fun open() = CommentRepository(RuntimeEnvironment.getApplication(), file)
    private fun CommentRepository.command(command: Command) = submitCommand(account, video, command)
    private fun CommentRepository.seed(authorized: Boolean = true) {
        register(account, video, "model", OfflineCommentBudget.Quotas(4, 2, 1), "zh-hans", authorized)
        val rows = listOf("first", "second").map { id ->
            OfflineCommentData.Row(id, "a", "", "", "source $id", null, "zh-hans", 0, 0L, mediaKnown = true)
        }
        importPage(OfflineCommentData.Snapshot(account, video, 0, rows, 4, true, false, 2))
        command(Command.Pause)
    }
    private fun CommentRepository.assertStopped() {
        assertTrue(readVideo(account, video)!!.paused)
        assertEquals(1, progressCounts(account).getValue("paused"))
        for (lane in Lane.entries) {
            assertNull(nextDelay(account, lane, 500_000, true))
            assertNull(claim(account, lane, 500_000, true))
        }
    }

    @Test fun explicitItemSurvivesReopenWithoutResumingSourceOrSibling() {
        open().use { repo ->
            repo.seed()
            repo.command(Command.Translate("second"))
            assertNull(repo.nextDelay(account, Lane.SOURCE, 0, true))
            assertNotNull(repo.nextDelay(account, Lane.TRANSLATION, 0, false))
        }
        open().use { repo ->
            val item = repo.claim(account, Lane.TRANSLATION, 0, true)!!
            assertEquals("second", item.item)
            assertTrue(item.manualAuthorized)
            assertTrue(repo.commitTranslation(item, "译文"))
            repo.assertStopped()
            repo.command(Command.Resume)
            assertNotNull(repo.claim(account, Lane.SOURCE, 1, false))
            assertEquals("first", repo.claim(account, Lane.TRANSLATION, 1, false)!!.item)
        }
    }

    @Test fun pauseRevokesBothRunningAndWaitingManualRequests() {
        open().use { repo ->
            repo.seed(false)
            repo.command(Command.Translate("first"))
            val item = repo.claim(account, Lane.TRANSLATION, 0, false)!!
            repo.command(Command.Translate("second"))
            repo.command(Command.Pause)
            assertFalse(repo.leaseAlive(item))
            assertFalse(repo.commitTranslation(item, "迟到"))
            repo.assertStopped()
        }
        open().use { it.assertStopped() }
    }

    @Test fun pausedFailureWaitsForExplicitRetryAndDoesNotAuthorizeOtherWork() {
        open().use { repo ->
            repo.seed(false)
            repo.command(Command.Translate("missing"))
            repo.assertStopped()
            repo.command(Command.Translate("second"))
            val item = repo.claim(account, Lane.TRANSLATION, 0, false)!!
            repo.fail(item, IOException("sample"), 2)
            repo.assertStopped()
            repo.command(Command.Translate("second"))
            assertTrue(repo.commitTranslation(repo.claim(account, Lane.TRANSLATION, 3, false)!!, "重试"))
            assertFalse(repo.readVideo(account, video)!!.networkAuthorized)
            repo.assertStopped()
        }
    }

    @Test fun oldManualFlagCannotBypassAnEarlierPauseAfterUpgrade() {
        open().use { it.seed() }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE tasks SET manual=1 WHERE lane='TRANSLATION' AND item='second'")
            db.version = 5
        }
        open().use { repo ->
            repo.assertStopped()
            assertEquals(2, repo.readVideo(account, video)!!.storedRoots)
            repo.command(Command.Translate("first"))
            assertEquals("first", repo.claim(account, Lane.TRANSLATION, 0, true)!!.item)
        }
    }

    @Test fun changedLanguageInvalidatesPausedRequestEvenAfterSwitchingBack() {
        open().use { repo ->
            repo.seed()
            repo.command(Command.Translate("first"))
            for (target in listOf("en", "zh-hans")) {
                repo.register(account, video, "model", OfflineCommentBudget.Quotas(4, 2, 1), target)
                repo.assertStopped()
            }
        }
    }
}
