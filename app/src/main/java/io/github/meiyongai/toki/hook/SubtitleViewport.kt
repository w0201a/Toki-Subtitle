package io.github.meiyongai.toki.subtitle.hook

import kotlin.math.ceil

/** Coordinates in the selected cell. Scrolling the pager never changes this rectangle. */
internal data class SubtitleViewport(val left: Int, val top: Int, val width: Int, val height: Int) {
    data class Label(val left: Int, val top: Int, val width: Int, val height: Int, val scale: Float)

    companion object {
        fun inside(cellWidth: Int, cellHeight: Int, left: Int, top: Int, right: Int, bottom: Int): SubtitleViewport? {
            val x = maxOf(0, left)
            val y = maxOf(0, top)
            val w = minOf(cellWidth, right) - x
            val h = minOf(cellHeight, bottom) - y
            if (w <= 0 || h <= 0) return null
            return SubtitleViewport(x, y, w, h)
        }
    }

    fun place(textWidth: Int, textHeight: Int, offset: Pair<Float, Float>, margin: Int): Label? {
        if (textWidth <= 0 || textHeight <= 0 || width <= 0 || height <= 0) return null
        // Keep the configured type size whenever possible. A long bilingual cue can
        // otherwise exceed the entire short player while the comments sheet expands.
        val scale = minOf(1f, width.toFloat() / textWidth, height.toFloat() / textHeight)
        val w = ceil(textWidth * scale).toInt().coerceIn(1, width)
        val h = ceil(textHeight * scale).toInt().coerceIn(1, height)
        val point = SubtitlePlacement.onPage(width, height, w, h, offset.first, offset.second, margin) ?: return null
        return Label(left + point.first, top + point.second, w, h, scale)
    }

    fun offsets(label: Label, saved: Pair<Float, Float>, lockX: Boolean, lockY: Boolean) =
        SubtitlePlacement.offsets(width, height, label.width, label.height,
            label.left - left, label.top - top, saved, lockX, lockY)

    fun drag(origin: Pair<Float, Float>, dx: Float, dy: Float, lockX: Boolean, lockY: Boolean) =
        SubtitlePlacement.drag(width, height, origin, dx, dy, lockX, lockY)
}
