package io.github.meiyongai.toki.subtitle.hook

internal object PanoramaLayout {
    data class Size(val width: Int, val height: Int)
    data class Plan(val width: Int, val height: Int, val widths: List<Int>)

    private const val MAX_EDGE = 16_384
    private const val MAX_PIXELS = 12_000_000L
    private const val MAX_RATIO = 32L

    fun plan(parts: List<Size>): Plan {
        require(parts.size in 2..35)
        for ((width, height) in parts) {
            require(width > 0 && height > 0)
            require(maxOf(width, height).toLong() <= minOf(width, height) * MAX_RATIO)
        }

        // 按原图比例四舍五入到整数像素，先转 Long 再乘，避免大图尺寸溢出。
        fun scaledWidth(part: Size, height: Int): Int =
            ((part.width.toLong() * height + part.height / 2) / part.height).toInt()

        // 以最矮一段为上限，二分寻找全部片段都能放下的最大高度。
        var low = 0
        var high = minOf(MAX_EDGE, parts.minOf { it.height })
        while (low < high) {
            val height = (low + high + 1) / 2
            val width = parts.sumOf { scaledWidth(it, height).toLong() }
            if (width <= MAX_EDGE && width * height <= MAX_PIXELS) {
                low = height
            } else {
                high = height - 1
            }
        }
        val widths = parts.map { scaledWidth(it, low) }
        // 高度差太大时拒绝拼接，避免某一段消失。
        require(low > 0 && widths.all { it > 0 })
        return Plan(widths.sum(), low, widths)
    }
}
