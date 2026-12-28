package io.github.meiyongai.toki.subtitle.hook

/** 扫描和缓存发布的有序阶段；完成结果保留到确认或下一次明确请求的扫描。 */
internal enum class HostScanPhase { IDLE, SCANNING, EXTENSIONS, SAVING, READY, PARTIAL, FAILED }

/** 单次发布的不可变进度；单位表示已处理工作，不表示预计耗时。 */
internal data class HostScanStatus(
    val phase: HostScanPhase = HostScanPhase.IDLE,
    val completed: Int = 0,
    val total: Int = 0,
    val extensionStage: String = "",
    val extensionCompleted: Int = 0,
    val extensionTotal: Int = 0,
    val workers: Int = 1,
    val requestId: String? = null
)

/** 统一约束扫描、保存与结果确认顺序，供工作线程和主线程共同使用。 */
internal class HostScanSession {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun addListener(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }
    @Volatile var onChanged: (() -> Unit)? = null
    // Keep the last manual result after the host closes its dialog. Automatic scans have no request ID.
    @Volatile var manualReceipt: HostScanStatus? = null
        private set
    @Volatile var status = HostScanStatus()
        private set(value) {
            field = value
            if (value.requestId != null) manualReceipt = value
            onChanged?.invoke()
            listeners.forEach { it() }
        }

    @Synchronized fun restoreSavedRequest(id: String) {
        if (manualReceipt == null) manualReceipt = HostScanStatus(requestId = id)
    }

    /** 开始唯一扫描。@return Unit。Callers: HostSymbols.initialize、单元测试。 */
    @Synchronized fun begin(workers: Int = 1, requestId: String? = null) {
        check(status.phase !in setOf(HostScanPhase.SCANNING, HostScanPhase.EXTENSIONS, HostScanPhase.SAVING))
        status = HostScanStatus(HostScanPhase.SCANNING, workers = workers.coerceAtLeast(1), requestId = requestId)
    }

    /**
     * 发布单调递增的实际扫描工作量。
     * @param completed 已完成的工作单位。
     * @param total 此次扫描总单位。
     * @return Unit；不合法或倒退的进度明确报告。
     * Callers: HostDexIndex进度回调、单元测试。
     */
    @Synchronized fun progress(completed: Int, total: Int) {
        check(status.phase == HostScanPhase.SCANNING)
        require(total > 0 && completed in status.completed..total)
        require(status.total == 0 || status.total == total)
        status = status.copy(phase = HostScanPhase.SCANNING, completed = completed, total = total)
    }

    /** 扫描全部完成后开始保存结果。@return Unit。Callers: HostSymbols、单元测试。 */
    @Synchronized fun saving() {
        check(status.phase == HostScanPhase.EXTENSIONS ||
            (status.phase == HostScanPhase.SCANNING && status.total > 0 && status.completed == status.total))
        status = status.copy(phase = HostScanPhase.SAVING)
    }

    /** Extension discovery has different work units; never show the completed core percentage here. */
    @Synchronized fun extensions() {
        check(status.phase == HostScanPhase.SCANNING && (status.total == 0 || status.completed == status.total))
        status = HostScanStatus(HostScanPhase.EXTENSIONS, workers = status.workers, requestId = status.requestId)
    }

    @Synchronized fun extensionProgress(stage: String, completed: Int, total: Int) {
        check(status.phase == HostScanPhase.EXTENSIONS)
        require(total >= 0 && completed in 0..total)
        status = status.copy(extensionStage = stage, extensionCompleted = completed, extensionTotal = total)
    }

    /**
     * 在缓存原子保存成功且重新读取核对一致后发布完成提示。
     * @return Unit。
     * Callers: HostSymbols、单元测试。
     */
    @Synchronized fun ready(install: () -> Unit = {}) {
        check(status.phase == HostScanPhase.SAVING)
        install()
        status = status.copy(phase = HostScanPhase.READY)
    }

    /**
     * 发布失败状态；具体诊断写入功能日志。
     * @return Unit。
     * Callers: HostSymbols、HostScanController、单元测试。
     */
    @Synchronized fun fail(requestId: String? = status.requestId) {
        status = HostScanStatus(HostScanPhase.FAILED, requestId = requestId)
    }

    @Synchronized fun partial() {
        check(status.phase == HostScanPhase.READY)
        status = status.copy(phase = HostScanPhase.PARTIAL)
    }

    /** A stale completion button must not dismiss or cancel a newly started incremental scan. */
    @Synchronized fun dismissResultIfTerminal(): Boolean {
        if (status.phase !in setOf(HostScanPhase.READY, HostScanPhase.PARTIAL, HostScanPhase.FAILED)) return false
        status = HostScanStatus()
        return true
    }

    /** 用户关闭结果窗口，不改变缓存和宿主进程。无参数，返回 Unit。Callers: HostScanController、单元测试。 */
    @Synchronized fun dismissResult() {
        check(status.phase in setOf(HostScanPhase.READY, HostScanPhase.PARTIAL, HostScanPhase.FAILED))
        status = HostScanStatus()
    }
}
