package com.skyguard.flight

/**
 * Чем версия для Google Play отличается от личной.
 * В ней нет источников, чьи условия не разрешают публичное приложение, и нет клиентских ссылок.
 */
internal object Edition {
    val play: Boolean = BuildConfig.PLAY

    val modules: List<AppModule> = modules(play)

    fun modules(play: Boolean): List<AppModule> =
        if (play) AppModule.entries - setOf(AppModule.GUEST, AppModule.LOGOS) else AppModule.entries

    /** Ключи и адреса лишних источников не участвуют в запросах, даже если пришли из копии личной версии. */
    fun keys(keys: ApiKeys, play: Boolean = this.play): ApiKeys = if (!play) keys else keys.copy(
        oagKey = "", oagEnabled = false, oagConnectionsKey = "", oagMasterDataKey = "",
        openSkyProxyUrl = "", openSkyProxyToken = "", openSkyUseProxy = false, openSkyLicenseConfirmed = false,
        openSkyClientId = "", openSkyClientSecret = "",
        variFlightProxyUrl = "", variFlightProxyToken = "", variFlightUseProxy = false,
    )

    /** Публичное приложение называет себя своим именем и не притворяется браузером. */
    fun userAgent(personal: String): String =
        if (play) "SkyObs/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})" else personal

    /** Так Яндекс Расписания просят приложения представляться в заголовке Referer. */
    fun yandexReferer(applicationId: String = BuildConfig.APPLICATION_ID): String = "http://$applicationId.yraspapp"
}
