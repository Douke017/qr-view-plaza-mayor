package com.plazamayor.qrview.core.domain.model

data class StoreConfig(
    val backendBaseUrl: String = "",
    val branchId: String = "sucursal-principal",
    val apiKey: String = "",
    val allowedPackages: Set<String> = DEFAULT_ALLOWED_PACKAGES,
    val bellSoundEnabled: Boolean = true,
    val syncEnabled: Boolean = false
) {
    val isBackendConfigured: Boolean
        get() = backendBaseUrl.isNotBlank() && branchId.isNotBlank()

    companion object {
        /**
         * Package ID oficial en Google Play de Yape Bolivia (Banco de Crédito de Bolivia S.A.).
         */
        const val YAPE_BOLIVIA_PACKAGE = "com.bcp.bo.wallet"

        val DEFAULT_ALLOWED_PACKAGES: Set<String> = setOf(
            YAPE_BOLIVIA_PACKAGE
        )
    }
}
