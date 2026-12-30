package io.github.meiyongai.toki.subtitle.ui.screen

internal enum class HostPackageMode {
    OTHER, MANAGER, DIRECT_MANAGER_DEX, LOCAL_TOKI, MIXED, NO_LSPATCH, INTEGRATED_WITHOUT_TOKI;

    val hasLspatch: Boolean get() = this != OTHER && this != NO_LSPATCH
    val managerMode: Boolean get() = this == MANAGER || this == DIRECT_MANAGER_DEX
}

internal enum class RootlessIssue { MISSING_LOADER, NOT_SELECTED, MISSING_MODULE }

/** An inaccessible archive or another loader is inconclusive. Never infer a missing module from a timeout. */
internal fun rootlessIssue(
    mode: HostPackageMode, lspatchAvailable: Boolean, selected: Boolean?, responded: Boolean
): RootlessIssue? = when {
    responded -> null
    mode == HostPackageMode.NO_LSPATCH && lspatchAvailable -> RootlessIssue.MISSING_LOADER
    mode == HostPackageMode.INTEGRATED_WITHOUT_TOKI -> RootlessIssue.MISSING_MODULE
    mode.managerMode && lspatchAvailable && selected == false -> RootlessIssue.NOT_SELECTED
    else -> null
}
