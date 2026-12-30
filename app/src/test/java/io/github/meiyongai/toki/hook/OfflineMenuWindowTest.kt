package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [29, 35])
class OfflineMenuWindowTest {
    private fun inWindow(test: (FrameLayout) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val root = FrameLayout(controller.get())
            controller.get().setContentView(root)
            root.layout(0, 0, 1080, 1920)
            assertTrue(root.isAttachedToWindow)
            test(root)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun newlyInflatedSheetSuppressesFallbackButSmallHintsDoNot() = inWindow { root ->
        val before = checkNotNull(OfflineMenuWindow.capture(root))
        val hint = FrameLayout(root.context)
        root.addView(hint)
        hint.layout(0, 0, 360, 120)
        assertTrue(before.unchanged(root))
        val sheet = FrameLayout(root.context)
        root.addView(sheet)
        sheet.layout(0, 1200, 1080, 1920)
        assertFalse(before.unchanged(root))
    }

    @Test fun previouslyInvisiblePanelIsDetectedWhenShownInsideExistingWindow() = inWindow { root ->
        val panel = FrameLayout(root.context)
        root.addView(panel)
        panel.layout(0, 900, 1080, 1920)
        panel.visibility = View.GONE
        val hidden = checkNotNull(OfflineMenuWindow.capture(root))
        panel.visibility = View.VISIBLE
        panel.alpha = 0f
        assertTrue(hidden.unchanged(root))
        val transparent = checkNotNull(OfflineMenuWindow.capture(root))
        panel.alpha = 1f
        assertFalse(transparent.unchanged(root))
        assertFalse(hidden.unchanged(root))
        assertTrue(checkNotNull(OfflineMenuWindow.capture(root)).unchanged(root))
    }

    @Test fun zeroBoundsAndDetachedWindowCannotOpenFallback() = inWindow { root ->
        val before = checkNotNull(OfflineMenuWindow.capture(root))
        root.layout(0, 0, 0, 0)
        assertNull(OfflineMenuWindow.capture(root))
        assertFalse(before.unchanged(root))
        val detached = FrameLayout(root.context)
        detached.layout(0, 0, 1080, 1920)
        assertNull(OfflineMenuWindow.capture(detached))
        assertFalse(before.unchanged(detached))
    }
}
