package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 状态栏入口缺失必须中止注册，不继续安装其它入口并覆盖首个错误。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class StatusBarRegistrationTest {
    @Suppress("DEPRECATION")
    @Test fun modernTopLayoutPreservesBottomAndUnrelatedChangesAcrossThreeCards() {
        val state = StatusBarWindow()
        val top = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        val host = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val change = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        var flags = host
        repeat(3) {
            flags = state.topLayoutFlags(flags, true)
            assertEquals(host or top, flags)
            assertEquals(flags, state.topLayoutFlags(flags, true))
            assertEquals(flags, state.topLayoutFlags(host, true))
        }
        assertEquals(host or change, state.topLayoutFlags(flags or change, false))
        assertEquals(flags, state.topLayoutFlags(flags, false))
    }

    @Suppress("DEPRECATION")
    @Test fun modernLayoutRespectsNativeFullscreenAndImmersiveTakeover() {
        val state = StatusBarWindow()
        val top = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        val full = ImmersiveWindowBindings.LAYOUT_MASK
        val bottomOnly = full and top.inv()
        assertEquals(full, state.topLayoutFlags(bottomOnly, true))
        assertEquals(full, state.topLayoutFlags(full, true))
        assertEquals(bottomOnly, state.topLayoutFlags(full, false))
        assertEquals(top, state.topLayoutFlags(top, true))
        assertEquals(top, state.topLayoutFlags(top, false))
        assertEquals(top, state.topLayoutFlags(0, true))
        assertEquals(full, state.topLayoutFlags(full, false))
        assertEquals(top, state.topLayoutFlags(0, true))
        assertEquals(full, state.topLayoutFlags(full, true))
        assertEquals(top, state.topLayoutFlags(top, false))
    }

    @Test fun cutoutInsetsStillWorkWhenTheDisplayCutoutObjectWasConsumed() {
        val state = StatusBarWindow()
        fun insets(top: Int) = WindowInsets.Builder()
            .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(0, 96, 0, 0))
            .setInsetsIgnoringVisibility(WindowInsets.Type.displayCutout(), Insets.of(42, top, 0, 0))
            .build()
        assertEquals(0, state.topCutout(null))
        assertEquals(0, state.topCutout(insets(0)))
        val notch = insets(67)
        assertNull(notch.displayCutout)
        assertEquals(67, state.topCutout(notch))
    }

    @Test fun modernWindowRestoresSwipeBehaviorAsSoonAsHostHidesNavigation() {
        val window = StatusBarWindow()
        val initial = WindowInsetsController.BEHAVIOR_DEFAULT
        var behavior = initial
        val calls = mutableListOf<Pair<String, Int>>()
        val type = WindowInsetsController::class.java
        val controller = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "getSystemBarsBehavior" -> behavior
                "setSystemBarsBehavior" -> { behavior = args!![0] as Int; null }
                "hide", "show" -> { calls.add(method.name to (args!![0] as Int)); null }
                else -> throw AssertionError(method.name)
            }
        } as WindowInsetsController
        window.updateController(controller, hide = true, statusVisible = false, navigationVisible = true)
        window.updateController(controller, hide = false, statusVisible = false, navigationVisible = true)
        assertTrue(calls.isEmpty())
        window.updateController(controller, hide = true, statusVisible = true, navigationVisible = true)
        assertEquals(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, behavior)
        window.updateController(controller, hide = true, statusVisible = false, navigationVisible = false)
        assertEquals(initial, behavior)
        window.updateController(controller, hide = false, statusVisible = false, navigationVisible = false)
        val status = WindowInsets.Type.statusBars()
        assertEquals(listOf("hide" to status, "hide" to status, "show" to status), calls)
    }

    /** 缺少首个宿主类型时原样报告，后续类型不再访问。@return Unit；无参数。Callers: JUnit。 */
    @Test fun missingPlaybackClassStopsRegistrationAtOriginalFailure() {
        val failure = ClassNotFoundException("missing playback class")
        val requested = mutableListOf<String>()
        val loader = object : ClassLoader(javaClass.classLoader) {
            /** 模拟缺失宿主入口。@param name 类型名。@return 不返回，抛出原始错误。Callers: StatusBarHook.init。 */
            override fun loadClass(name: String): Class<*> {
                requested.add(name)
                throw failure
            }
        }
        assertSame(failure, assertThrows(ClassNotFoundException::class.java) {
            StatusBarHook.init(object : XposedModule() {}, loader)
        })
        assertEquals(listOf("com.ss.android.ugc.aweme.feed.adapter.VideoViewCell"), requested)
    }
}
