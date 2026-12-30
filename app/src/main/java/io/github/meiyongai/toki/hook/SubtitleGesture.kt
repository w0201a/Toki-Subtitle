package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Toast

/** 仅接管字幕文字范围内的手势，透明绘制层不参与播放器子视图和触摸分发。 */
internal class SubtitleGesture(private val activity: Activity) : AutoCloseable {
    private var target: SubtitleOverlay? = null
    private var startX = 0f
    private var startY = 0f
    private var origin = 0f to 0f
    private var position: Pair<Float, Float>? = null
    private var capture: SubtitleTouchPolicy.Capture? = null
    // Once DOWN was consumed, do not send the tail of a cancelled gesture to a new page.
    private var consuming = false

    fun touch(event: MotionEvent, find: (Float, Float) -> SubtitleOverlay?): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            close()
            val subtitle = find(event.rawX, event.rawY) ?: return false
            capture = SubtitleTouchPolicy.Capture(subtitle.touchPage(activity) ?: return false)
            target = subtitle
            startX = event.rawX; startY = event.rawY
            origin = subtitle.position()
            consuming = true
            return true
        }
        if (!consuming) return false
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            cancelTarget()
            if (action == MotionEvent.ACTION_CANCEL) consuming = false
            return true
        }
        if (action == MotionEvent.ACTION_UP) consuming = false
        val subtitle = target ?: return true
        val gesture = capture ?: return true
        val page = subtitle.touchPage(activity)
        if (!gesture.owns(page)) {
            cancelTarget()
            return true
        }
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            val dx = event.rawX - startX
            val dy = event.rawY - startY
            gesture.move(dx, dy, ViewConfiguration.get(activity).scaledTouchSlop)
            if (gesture.moved && subtitle.canDrag()) position = subtitle.drag(origin, dx, dy)
            if (action == MotionEvent.ACTION_UP) {
                if (gesture.openOnRelease(page, event.eventTime - event.downTime, ViewConfiguration.getLongPressTimeout())) {
                    cancelTarget()
                    openSettings(activity)
                    return true
                }
                position?.let { value ->
                    if (!subtitle.canDrag()) {
                        close()
                        return true
                    }
                    try {
                        io.github.meiyongai.toki.subtitle.provider.ConfigClient.putStrings(activity,
                            mapOf("subtitle_x" to value.first.toString(), "subtitle_y" to value.second.toString()))
                    } catch (_: Exception) {
                        subtitle.discardDrag()
                        Toast.makeText(activity, "字幕位置保存失败，请长按首页打开设置重试", Toast.LENGTH_SHORT).show()
                    }
                }
                target = null; capture = null; position = null
            }
        }
        return true
    }

    private fun cancelTarget() {
        target?.discardDrag()
        target = null
        capture = null
        position = null
    }

    override fun close() {
        consuming = false
        cancelTarget()
    }

    companion object {
        fun openSettings(activity: Activity) {
            HostSettingsEntry.openSubtitle(activity)
        }
    }
}
