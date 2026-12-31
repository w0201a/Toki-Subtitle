package io.github.meiyongai.toki.subtitle.hook

/** One synchronous native selection, isolated across nested calls and player threads. */
internal class HdrSelectionScope {
    internal class Call(val disabled: Boolean) {
        var candidatesOnly = false
        var policyReads = 0
        var gateReads = 0
        var source: Any? = null
        var filteredReads = 0
        private var nativeGate = false
        private var forcedRead = false
        private var projected: List<*>? = null

        fun noteGate(native: Boolean) {
            nativeGate = native
            forcedRead = false
            projected = null
            gateReads++
        }

        fun notePolicy(nativeOff: Boolean) {
            policyReads++
            // With a closed native gate, LJFF already selects SDR. Preserve its own writes.
            forcedRead = disabled && !candidatesOnly && nativeGate && !nativeOff
            projected = null
        }

        fun ordinaryRead(owner: Any?, original: List<*>, selected: List<*>) {
            projected = if (forcedRead && owner === source && selected !== original) selected.toList() else null
            forcedRead = false
        }

        // LJFF copies the exact SDR elements to a fresh list. Do not persist that
        // temporary decision into a shared model. Any other setter remains native.
        fun temporaryWrite(owner: Any?, value: Any?): Boolean {
            val expected = projected ?: return false
            projected = null
            if (owner !== source || owner == null || value !is ArrayList<*> || value.size != expected.size) return false
            return try { expected.indices.all { value[it] === expected[it] } }
            catch (_: IndexOutOfBoundsException) { false }
        }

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
    // The two native DASH builders use the model only when video is null.
    // An explicit empty list is meaningful. Keep the original arguments unless
    // a known mixed video list can be narrowed, and never inspect the audio.
    fun dashVideo(enabled: Boolean, model: Any?, explicit: List<*>?,
                  fallback: (Any) -> List<*>?, hdrType: (Any?) -> Int?): List<*>? {
        if (!enabled || model == null) return explicit
        return try {
            val rates = explicit ?: fallback(model) ?: return null
            val call = Call(true).also { it.source = model }
            call.candidates(model, rates, hdrType).takeUnless { it === rates } ?: explicit
        } catch (_: Exception) { explicit }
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
    // A DASH selector can read either list. Direct selection, preload and model
    // builders also need the list filter but must not change unrelated policy reads.
    fun <T> selectingDash(enabled: Boolean, model: Any?, action: () -> T): T =
        selecting(enabled) { choice ->
            choice.candidatesOnly = true
            choice.source = model
            try { action() } finally { choice.source = null }
        }

    fun gate(native: Boolean): Boolean {
        val value = current.get() ?: return native
        if (value.candidatesOnly) return native
        value.noteGate(native)
        return native || value.disabled
    }
}
