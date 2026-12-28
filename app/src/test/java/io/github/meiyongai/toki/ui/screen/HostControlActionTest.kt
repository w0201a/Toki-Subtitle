package io.github.meiyongai.toki.subtitle.ui.screen

import android.app.Application
import android.content.Intent
import io.github.meiyongai.toki.subtitle.R
import io.github.meiyongai.toki.subtitle.provider.HostRestartPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
class HostControlActionTest {
    private val target = HostRestartPolicy.packages.last()
    private val launcher = Intent(Intent.ACTION_MAIN).setClassName(target, "com.example.Splash")
    private val calls = mutableListOf<String>()

    @Test fun currentChoiceSurvivesRefreshAndCannotSilentlyMoveToAnotherApp() {
        val first = HostRestartPolicy.packages.first()
        val both = listOf(first, target)
        assertEquals(target, controlSelection(both, target, null, initial = true))
        assertEquals(first, controlSelection(both, target, first, initial = false))
        assertNull(controlSelection(listOf(target), target, first, initial = false))
        assertNull(controlSelection(listOf(target), target, null, initial = false))
        assertNull(controlSelection(listOf("other.app"), null, null, initial = true))
        assertEquals(first, controlSelection(listOf(first), target, null, initial = true))
    }

    private fun run(action: HostAction, pkg: String = target, intent: Intent? = launcher,
                    stops: Boolean = true, starts: Boolean = true) = runBlocking {
        runHostAction(action, pkg, intent,
            stop = { calls += "stop $it"; stops },
            launch = { calls += "launch ${it.component?.packageName}"; starts },
            rootRestart = { calls += "root $it"; true })
    }

    @Test fun launchNeverRequestsShellOrRoot() {
        assertNull(run(HostAction.START))
        assertEquals(listOf("launch $target"), calls)
    }

    @Test fun stopDoesNotRequireALauncherOrStartTheApp() {
        assertEquals(R.string.host_control_stopped, run(HostAction.STOP, intent = null))
        assertEquals(listOf("stop $target"), calls)
    }

    @Test fun restartStopsAndLaunchesTheSameSelectionInOrder() {
        assertNull(run(HostAction.RESTART))
        assertEquals(listOf("stop $target", "launch $target"), calls)
    }

    @Test fun missingOrMismatchedLauncherCannotLeaveAppStopped() {
        for (action in listOf(HostAction.RESTART, HostAction.ROOT_RESTART, HostAction.START)) {
            assertEquals(R.string.host_control_no_launcher, run(action, intent = null))
            assertEquals(R.string.host_control_no_launcher, run(action, pkg = HostRestartPolicy.packages.first()))
        }
        for (action in HostAction.entries) {
            assertEquals(R.string.host_control_no_launcher, run(action, pkg = "another.package"))
        }
        assertTrue(calls.isEmpty())
    }

    @Test fun revokedPermissionDoesNotFallBackToRootOrLaunch() {
        assertEquals(R.string.host_control_stop_failed, run(HostAction.RESTART, stops = false))
        assertEquals(listOf("stop $target"), calls)
    }

    @Test fun partialRestartReportsThatTheAppHasStopped() {
        assertEquals(R.string.host_control_stopped_start_failed, run(HostAction.RESTART, starts = false))
        assertEquals(listOf("stop $target", "launch $target"), calls)
    }

    @Test fun onlyExplicitRootRestartUsesSu() {
        assertNull(run(HostAction.ROOT_RESTART))
        assertEquals(listOf("root $target"), calls)
    }
}
