package io.github.meiyongai.toki.subtitle.hook

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import io.github.meiyongai.toki.subtitle.R
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil

/** Draw a secondary action below the body, outside its text, spans and copy selection. */
internal class CommentTranslationBadge private constructor(
    view: TextView, val translated: Boolean, private val label: String,
    private val action: String?, private val toggle: () -> Unit
) : Drawable(), TextWatcher {
    private val owner = WeakReference(view)
    private val expected = view.text.toString()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = view.textSize * .82f
        typeface = view.typeface
    }
    private val baseline = -(ink.ascent() + ink.descent()) / 2f
    private val margin = view.resources.displayMetrics.density * 4f
    private var opacity = 255
    private var touch: WeakReference<TouchDelegate>? = null
    private var accessibility: View.AccessibilityDelegate? = null
    private var pressed = false

    init {
        setBounds(0, 0, ceil(ink.measureText(label) + margin * 2).toInt(),
            ceil(ink.descent() - ink.ascent() + margin * 3).toInt())
    }

    override fun draw(canvas: Canvas) {
        val view = owner.get() ?: return
        ink.color = view.currentTextColor
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        ink.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        ink.alpha = opacity * (if (pressed) 110 else 180) / 255
        // Android centers the bottom drawable between the two side drawables.
        val width = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
        val start = if (rtl) bounds.exactCenterX() + width / 2f else bounds.exactCenterX() - width / 2f
        canvas.drawText(label, start, bounds.exactCenterY() + baseline, ink)
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { ink.colorFilter = filter; invalidateSelf() }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    fun attachedTo(view: TextView) = owner.get() === view && view.compoundDrawablesRelative[3] === this

    private fun activate(view: TextView): Boolean {
        if (!attachedTo(view) || !view.isShown || !view.isEnabled || view.text?.toString() != expected) return false
        toggle()
        return true
    }

    private fun install(view: TextView) {
        val title = action ?: return
        if (Build.VERSION.SDK_INT < 29) return
        // View.onTouchEvent delegates before performing its own click handling.
        // Leave native movement methods and click, long-click and touch listeners intact.
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        val delegate = object : TouchDelegate(Rect(), view) {
            private var tracking = false
            private var x = 0f
            private var y = 0f
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (!attachedTo(view)) return false
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val bottom = view.height - view.paddingBottom
                    val offset = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                        view.width - view.compoundPaddingRight - event.x else event.x - view.compoundPaddingLeft
                    tracking = offset >= 0 && offset < bounds.width() &&
                        event.y >= bottom - bounds.height() && event.y < bottom && view.isEnabled
                    if (!tracking) return false
                    x = event.x
                    y = event.y
                    pressed = true
                } else {
                    if (!tracking) return false
                    if (event.pointerCount != 1 || kotlin.math.abs(event.x - x) > slop ||
                        kotlin.math.abs(event.y - y) > slop) pressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        val click = pressed && event.actionMasked == MotionEvent.ACTION_UP &&
                            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
                        tracking = false
                        pressed = false
                        if (click) activate(view)
                    }
                }
                view.invalidate()
                return true
            }
        }
        touch = WeakReference(delegate)
        view.touchDelegate = delegate
        if (view.accessibilityDelegate == null) {
            val reader = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(actionId, title))
                }
                override fun performAccessibilityAction(host: View, id: Int, args: Bundle?): Boolean =
                    if (id == actionId) activate(host as TextView) else super.performAccessibilityAction(host, id, args)
            }
            accessibility = reader
            view.accessibilityDelegate = reader
        }
    }

    fun detach() {
        val view = owner.get() ?: return
        view.removeTextChangedListener(this)
        owner.clear()
        if (Build.VERSION.SDK_INT >= 29) {
            touch?.get()?.let { if (view.touchDelegate === it) view.touchDelegate = null }
            accessibility?.let { if (view.accessibilityDelegate === it) view.accessibilityDelegate = null }
        }
        val icons = view.compoundDrawablesRelative
        if (icons[3] !== this) return
        view.setCompoundDrawablesRelative(icons[0], icons[1], icons[2], null)
    }

    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
    override fun afterTextChanged(s: Editable?) {
        if (s?.toString() != expected) detach()
    }

    companion object {
        private val actionId = R.string.comment_translation_original
        private data class Labels(val done: String, val original: String, val show: String)
        private val labels = WeakHashMap<Activity, Labels>()

        private fun labels(view: TextView): Labels {
            var context = view.context
            for (depth in 0 until 12) {
                val activity = context as? Activity
                if (activity != null) {
                    val localized = runCatching {
                        labels.getOrPut(activity) {
                            val local = HostSettingsEntry.localizedContext(activity)
                            Labels(local.getString(R.string.comment_translation_complete),
                                local.getString(R.string.comment_translation_original),
                                local.getString(R.string.comment_translation_show))
                        }
                    }.getOrNull()
                    if (localized != null) return localized
                    break
                }
                context = (context as? ContextWrapper)?.baseContext ?: break
            }
            val locale = view.resources.configuration.locales[0]
            return when {
                locale?.language != "zh" -> Labels("Translated", "See original", "See translation")
                locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO") ->
                    Labels("已翻譯", "查看原文", "查看譯文")
                else -> Labels("已翻译", "查看原文", "查看译文")
            }
        }

        fun attach(view: TextView, translated: Boolean, toggle: () -> Unit): CommentTranslationBadge? {
            val icons = view.compoundDrawablesRelative
            if (icons[3] != null) return null
            val names = labels(view)
            val interactive = Build.VERSION.SDK_INT >= 29 && view.touchDelegate == null
            if (!interactive && !translated) return null
            val action = if (!interactive) null else if (translated) names.original else names.show
            // 译文仅显示完成状态，保留可用的逐条切换和无障碍操作。
            val label = if (translated) names.done else names.show
            val badge = CommentTranslationBadge(view, translated, label, action, toggle)
            view.setCompoundDrawablesRelative(icons[0], icons[1], icons[2], badge)
            view.addTextChangedListener(badge)
            badge.install(view)
            return badge
        }
    }
}
