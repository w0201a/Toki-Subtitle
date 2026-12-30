package io.github.meiyongai.toki.subtitle.hook

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Only walk up from the selected video. Siblings in the pager may already be preloaded. */
internal object SubtitleVideoPage {
    private const val CELL = "com.ss.android.ugc.aweme.feed.VideoViewCellRootView"
    private const val PAGER = "com.ss.android.ugc.aweme.common.widget.VerticalViewPager"

    private fun isType(view: View, name: String): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null && type !== ViewGroup::class.java && type !== View::class.java) {
            if (type.name == name) return true
            type = type.superclass
        }
        return false
    }

    fun isCell(view: View?) = view is ViewGroup && isType(view, CELL)

    // 47.6.3 layouts b41, b43, c1n and ddb share the same cell root. Other feeds
    // may use a different layout, but a pager can never own the caption itself.
    fun cell(source: View): ViewGroup? {
        var child: View? = null
        var current: View? = source
        val window = source.rootView
        while (current != null && current.id != android.R.id.content) {
            // Before attachment, the cell itself can be the root of this view tree.
            if (isCell(current)) return current as ViewGroup
            if (current === window) break
            if (isType(current, PAGER)) return child as? ViewGroup
            child = current
            current = current.parent as? View
        }
        return null
    }

    fun resolve(source: View): ViewGroup? {
        cell(source)?.let { return it }
        val window = source.rootView
        // Non-feed player. Ignore large caption panels lacking a player and never
        // escalate to the window if the chosen player is clipped or detached.
        var group = source.parent as? ViewGroup
        while (group != null && group !== window && group.id != android.R.id.content) {
            if (group.width > 0 && group.height > 0 &&
                CleanSceneBinding.containsView(group) { it is SurfaceView || it is TextureView }) return group
            group = group.parent as? ViewGroup
        }
        return null
    }
}

/** Track the media inside the selected page, including the comments expand/collapse animation.
 * Never use a window-visible rectangle for placement: it also changes during a pager swipe. */
internal class SubtitlePlayerBounds {
    private var cached = WeakReference<View>(null)
    private var previousRoot = WeakReference<View>(null)
    private var nextSearch = 0L
    private val bounds = RectF()
    private val clip = Rect()
    private val texture = Matrix()
    private val pending = ArrayDeque<View>()

    private fun under(view: View, root: View): Boolean {
        if (!view.isAttachedToWindow || !view.isShown || view.width <= 0 || view.height <= 0) return false
        var current = view
        while (current !== root) {
            if (current.alpha <= 0f || SubtitleVideoPage.isCell(current)) return false
            current = current.parent as? View ?: return false
        }
        return true
    }

    private fun findSurface(root: View): View? {
        if (root is SurfaceView || root is TextureView) return root
        val old = cached.get()
        val now = SystemClock.uptimeMillis()
        if (previousRoot.get() === root) {
            if (old != null && under(old, root)) return old
            if (old == null && now < nextSearch) return null
        } else previousRoot = WeakReference(root)
        pending.clear()
        pending.add(root)
        var best: View? = null
        var area = 0L
        var remaining = 192
        while (pending.isNotEmpty() && remaining-- > 0) {
            val v = pending.removeFirst()
            if (v.visibility != View.VISIBLE || v.alpha <= 0f || v.width <= 0 || v.height <= 0) continue
            if (v is SurfaceView || v is TextureView) {
                val size = v.width.toLong() * v.height
                if (size > area) { best = v; area = size }
            } else if (v is ViewGroup && (v === root || !SubtitleVideoPage.isCell(v))) {
                for (i in 0 until minOf(v.childCount, remaining - pending.size)) pending.add(v.getChildAt(i))
            }
        }
        pending.clear()
        cached = WeakReference(best)
        nextSearch = now + 250
        return best
    }

    private fun map(view: View, host: ViewGroup): SubtitleViewport? {
        bounds.set(0f, 0f, view.width.toFloat(), view.height.toFloat())
        if (view is TextureView) {
            view.getTransform(texture)
            if (!texture.isIdentity) {
                texture.mapRect(bounds)
                if (!bounds.intersect(0f, 0f, view.width.toFloat(), view.height.toFloat())) return null
            }
        }
        var child = view
        while (true) {
            if (child.getClipBounds(clip) && !bounds.intersect(clip.left.toFloat(), clip.top.toFloat(),
                    clip.right.toFloat(), clip.bottom.toFloat())) return null
            if (child === host) break
            val parent = child.parent as? ViewGroup ?: return null
            if (!child.matrix.isIdentity) child.matrix.mapRect(bounds)
            bounds.offset((child.left - parent.scrollX).toFloat(), (child.top - parent.scrollY).toFloat())
            if (parent.clipChildren && !bounds.intersect(0f, 0f, parent.width.toFloat(), parent.height.toFloat())) return null
            child = parent
        }
        if (!bounds.width().isFinite() || !bounds.height().isFinite()) return null
        return SubtitleViewport.inside(host.width, host.height, bounds.left.roundToInt(), bounds.top.roundToInt(),
            bounds.right.roundToInt(), bounds.bottom.roundToInt())
    }

    fun resolve(host: ViewGroup, player: View?): SubtitleViewport? {
        val root = player?.takeIf { under(it, host) } ?: host
        val surface = findSurface(root)
        if (surface != null) {
            val frame = map(surface, host)
            // A detached player can leave a small unrelated preview in the cell.
            if (root !== host || frame != null && frame.width >= host.width / 6 && frame.height >= host.height / 10)
                return frame
        }
        return map(root, host)
    }
}
