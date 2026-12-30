package io.github.meiyongai.toki.subtitle.ui.screen

/** ROOT is a Shizuku server running as UID 0. Only SU_GRANTED permits direct su actions. */
internal enum class ShellAccess {
    CHECKING, HIDDEN, SU_REQUESTABLE, SU_DENIED, SU_GRANTED,
    MISSING, OFFLINE, UNSUPPORTED, REQUESTABLE, DENIED, ADB, ROOT;

    val direct get() = this == SU_REQUESTABLE || this == SU_DENIED || this == SU_GRANTED
    val visible get() = this != CHECKING && this != HIDDEN
    val authorized get() = this == ADB || this == ROOT || this == SU_GRANTED
}

internal fun permissionRoute(su: Boolean, patch: Boolean, bridge: ShellAccess) = when {
    su -> ShellAccess.SU_REQUESTABLE
    patch -> bridge
    else -> ShellAccess.HIDDEN
}

internal fun rootIdentity(exit: Int, output: String) = exit == 0 && output.trim() == "0"

/** Main-thread only. Consume automatic prompts before Android can pause or recreate the window. */
internal class PermissionGate {
    private val attempted = mutableSetOf<Boolean>()
    var pending = false
        private set

    fun claim(status: ShellAccess, standalone: Boolean, resumed: Boolean, manual: Boolean = false): Boolean {
        if (!standalone || !resumed || pending) return false
        if (status != ShellAccess.REQUESTABLE && status != ShellAccess.SU_REQUESTABLE &&
            !(manual && status == ShellAccess.SU_DENIED)) return false
        if (!attempted.add(status.direct) && !manual) return false
        pending = true
        return true
    }

    fun finish() { pending = false }
}
