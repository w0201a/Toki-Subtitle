package io.github.meiyongai.toki.subtitle.hook

import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import io.github.meiyongai.toki.subtitle.hook.PageSurfacePolicy.RowSize
import io.github.meiyongai.toki.subtitle.model.PageCleanupItem
import java.lang.ref.WeakReference

/** Bounded weak-identity ownership. Only inspected component content; no parent hiding or data mutation. */
internal class PageCleanupBindings(private val gate: CleanViewGate, private val capacity: Int = 256) : AutoCloseable {
    private class Binding(component: Any, root: View, val item: PageCleanupItem, val inboxRow: Boolean) {
        val component = WeakReference(component)
        val root = WeakReference(root)
        var detach: View.OnAttachStateChangeListener? = null
        private var collapsed: WeakReference<ViewGroup.LayoutParams>? = null
        private var original: RowSize? = null

        fun resize(view: View, hide: Boolean) {
            if (!hide && original == null) return
            val params = view.layoutParams ?: return
            val margins = params as? ViewGroup.MarginLayoutParams
            val current = RowSize(params.height, margins?.topMargin ?: 0, margins?.bottomMargin ?: 0)
            val saved = original?.takeIf { collapsed?.get() === params }
            val target = if (hide) {
                if (saved != null && current == zero) return
                original = saved?.withHostChanges(current) ?: current
                collapsed = WeakReference(params)
                zero
            } else {
                original = null
                collapsed = null
                saved?.withHostChanges(current) ?: return
            }
            if (current == target) return
            // Preserve host-specific RecyclerView.LayoutParams, width and horizontal margins.
            params.height = target.height
            margins?.topMargin = target.top
            margins?.bottomMargin = target.bottom
            view.requestLayout()
        }

        companion object { private val zero = RowSize(0, 0, 0) }
    }
    private val owners = PageCleanupItem.entries.associateWith { CleanViewGate.Owner(hiddenVisibility = View.GONE) }
    private val bindings = mutableListOf<Binding>()
    private var closed = false
    init { require(capacity > 0) }
    private fun prune() {
        bindings.toList().filter { it.component.get() == null || it.root.get() == null }.forEach(::unbind)
    }
    fun configure(enabled: Set<PageCleanupItem>) {
        if (closed) return
        prune()
        owners.forEach { (item, owner) -> owner.clean = item in enabled }
        gate.refresh()
        bindings.forEach { binding ->
            binding.root.get()?.let { root -> applyRowSize(binding, root) }
        }
    }
    private fun applyRowSize(binding: Binding, root: View) {
        // Shop migration uses the verified holder.itemView contract, which can
        // arrive before attachment and therefore has no list ID until now.
        if (!binding.inboxRow && binding.item != PageCleanupItem.INBOX_SHOP_MIGRATION) return
        val enabled = owners.getValue(binding.item).clean && root.visibility == View.GONE
        val row = binding.inboxRow || (enabled && (root.parent as? View)?.let { list ->
            val name = if (list.id <= 0) null else try {
                list.resources.getResourceEntryName(list.id)
            } catch (_: android.content.res.Resources.NotFoundException) { null }
            PageSurfacePolicy.inboxRow(binding.item, name)
        } == true)
        binding.resize(root, enabled && row)
    }
    private fun activate(binding: Binding, root: View) {
        // Holders may be created/bound BEFORE addView. Wait for attach, not a guessed parent/container.
        if (!closed && binding in bindings && root.parent != null && root !== root.rootView) {
            gate.bind(owners.getValue(binding.item), root); gate.refresh(root)
            applyRowSize(binding, root)
        }
    }
    fun bind(component: Any, item: PageCleanupItem, root: View?, inboxRow: Boolean = false) {
        if (closed) return
        prune()
        if (root == null || root is ViewStub || root is SurfaceView || root is TextureView ||
            (root.isAttachedToWindow && root === root.rootView)) {
            release(component); return
        }
        bindings.firstOrNull { it.component.get() === component && it.item == item && it.root.get() === root &&
            it.inboxRow == inboxRow }?.let {
            activate(it, root); return
        }
        release(component)
        bindings.firstOrNull { it.root.get() === root }?.let(::unbind)
        if (bindings.size >= capacity) return
        val binding = Binding(component, root, item, inboxRow)
        bindings += binding
        binding.detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { activate(binding, view) }
            override fun onViewDetachedFromWindow(view: View) {
                // A recycled root cannot retain an old component rule. A native rebind must register it again.
                unbind(binding)
            }
        }.also(root::addOnAttachStateChangeListener)
        activate(binding, root)
    }
    fun release(component: Any?) {
        bindings.toList().filter { it.component.get() === component }.forEach(::unbind)
    }
    private fun unbind(binding: Binding) {
        bindings.remove(binding)
        binding.root.get()?.let { root ->
            binding.detach?.let(root::removeOnAttachStateChangeListener)
            binding.resize(root, false)
            gate.unbind(owners.getValue(binding.item), root)
        }
        binding.detach = null
    }
    override fun close() {
        if (closed) return
        closed = true
        bindings.toList().forEach(::unbind)
        owners.values.forEach(gate::detach)
    }
}
