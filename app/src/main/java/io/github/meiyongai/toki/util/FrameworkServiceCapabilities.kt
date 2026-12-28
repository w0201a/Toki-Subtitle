package io.github.meiyongai.toki.subtitle.util

import io.github.libxposed.service.XposedService

/** Companion service API is distinct from the module API and from a manager's marketing version. */
internal object FrameworkServiceCapabilities {
    /** Remote configuration is part of service API101; API102 only adds optional diagnostics/reload. */
    fun requireConfigurationService(apiVersion: Int, properties: Long) {
        check(apiVersion >= XposedService.API_101) {
            "Unsupported companion service API $apiVersion; remote configuration requires API ${XposedService.API_101}"
        }
        check(properties and XposedService.PROP_CAP_REMOTE != 0L) {
            "Companion service API $apiVersion does not advertise remote configuration support"
        }
    }
}
