package com.skyguard.flight

/**
 * Чем версия для Google Play отличается от личной.
 * Главное условие: в запросах участвуют только ключи и аккаунты самого пользователя, и уходят они с телефона прямо поставщику.
 * Поэтому здесь нет своих ключей, серверов-посредников и клиентских ссылок.
 */
internal object Edition {
    val play: Boolean = BuildConfig.PLAY

    val modules: List<AppModule> = modules(play)

    fun modules(play: Boolean): List<AppModule> =
        if (play) AppModule.entries - AppModule.GUEST else AppModule.entries

    /** Адреса посредников не участвуют в запросах, даже если пришли из копии личной версии. OpenSky работает только с аккаунтом. */
    fun keys(keys: ApiKeys, play: Boolean = this.play): ApiKeys = if (!play) keys else keys.copy(
        oagEnabled = keys.oagKey.isNotBlank(),
        openSkyProxyUrl = "", openSkyProxyToken = "", openSkyUseProxy = false,
        openSkyLicenseConfirmed = keys.openSkyLicenseConfirmed && keys.hasPersonalOpenSky,
        variFlightProxyUrl = "", variFlightProxyToken = "", variFlightUseProxy = false,
    )

    /** Публичное приложение называет себя своим именем и не притворяется браузером. */
    fun userAgent(personal: String): String =
        if (play) "SkyObs/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID})" else personal

    /** Planespotters просит имя приложения и адрес для связи. */
    val photoAgent: String get() = "SkyObs/${BuildConfig.VERSION_NAME} (Android; ${BuildConfig.APPLICATION_ID}; +https://github.com/henri13que/SkyobsFlight)"

    /** Так Яндекс Расписания просят приложения представляться в заголовке Referer. */
    fun yandexReferer(applicationId: String = BuildConfig.APPLICATION_ID): String = "http://$applicationId.yraspapp"
}
