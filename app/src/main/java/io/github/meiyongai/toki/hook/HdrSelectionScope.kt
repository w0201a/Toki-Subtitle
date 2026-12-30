package io.github.meiyongai.toki.subtitle.hook

/** One synchronous native selection, isolated across nested calls and player threads. */
internal class HdrSelectionScope {
    internal class Call(val disabled: Boolean) {
        var policyReads = 0
        var gateReads = 0
        var source: Any? = null
        var filteredReads = 0

        // Earlier paths can read rates before the native HDR policy. Only narrow a known
        // mixed list on this exact selection. Never edit host objects or relabel frames.
        fun <T> candidates(owner: Any?, rates: List<T>, hdrType: (T) -> Int?): List<T> {
            if (!disabled || source == null || owner !== source || rates.size !in 2..256) return rates
            val standard = ArrayList<T>(rates.size)
            for (rate in rates) {
                val type = hdrType(rate) ?: return rates
                if (type < 0) return rates
                if (type == 0) standard.add(rate)
            }
            if (standard.isEmpty() || standard.size == rates.size) return rates
            filteredReads++
            return standard
        }
    }
    private val current = ThreadLocal<Call>()
    val call: Call? get() = current.get()
    fun <T> selecting(disabled: Boolean, action: (Call) -> T): T {
        val previous = current.get()
        val value = Call(disabled)
        current.set(value)
        return try { action(value) } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }
    // DASH selectors run independently of the progressive-video selector. Bind one
    // exact model per call, including the final matching pass after the inner choice.
    fun <T> selectingDash(enabled: Boolean, model: Any?, action: () -> T): T =
        selecting(enabled) { choice ->
            choice.source = model
            try { action() } finally { choice.source = null }
        }

    fun gate(native: Boolean): Boolean {
        val value = current.get() ?: return native
        value.gateReads++
        return native || value.disabled
    }
}
