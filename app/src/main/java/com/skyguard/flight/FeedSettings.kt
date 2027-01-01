package com.skyguard.flight

import android.content.Context

internal enum class FeedGroup {
    PUBLIC, PERSONAL, PAID, OTHER;

    fun title() = when (this) {
        PUBLIC -> tr("Бесплатные без ключа", "Free without a key")
        PERSONAL -> tr("Бесплатные с ключом", "Free with a key")
        PAID -> tr("Платные и пробные", "Paid and trial plans")
        OTHER -> tr("Настройки доступа", "Access settings")
    }
}

/** UI order only. Retrieval uses the status and tracking policies. */
internal enum class Feed(val group: FeedGroup, val label: String) {
    ADSB(FeedGroup.PUBLIC, "ADSB.lol"),
    FI(FeedGroup.PUBLIC, "adsb.fi"),
    METAR(FeedGroup.PUBLIC, "METAR · AviationWeather"),
    FORECAST(FeedGroup.PUBLIC, "Open-Meteo"),
    AURORA(FeedGroup.PUBLIC, "NOAA · OVATION"),
    AIR(FeedGroup.PUBLIC, "Open-Meteo · AQI"),
    SKYLINK(FeedGroup.PERSONAL, "SkyLink"),
    YANDEX(FeedGroup.PERSONAL, "Yandex"),
    OPENSKY(FeedGroup.PERSONAL, "OpenSky Network"),
    RAPID(FeedGroup.PERSONAL, "AeroDataBox"),
    OAG(FeedGroup.PAID, "OAG Flight Info"),
    EXTRAS(FeedGroup.PAID, "OAG Connections · Master Data"),
    VARIFLIGHT_MCP(FeedGroup.PAID, "VariFlight MCP"),
    VARIFLIGHT(FeedGroup.PAID, "VariFlight API");

    val enabled get() = this !in FeedSettings.disabled

    fun benefit() = when (this) {
        ADSB, FI -> tr("Живые координаты. Если нет сигнала у одного приёмника, проверяем другую сеть.", "Live positions. If one receiver network has no signal, we check the other.")
        METAR -> tr("Наблюдения на аэродроме, включая видимость и ветер.", "Airport observations, including visibility and wind.")
        AURORA -> tr("Возможно северное сияние", "Possible aurora")
        FORECAST, AIR -> tr("Прогноз погоды к вылету и прилёту, качество воздуха.", "Departure and arrival forecasts and air quality.")
        SKYLINK -> tr("SkyLink проверяет выход перед вылетом, затем отправление, прибытие и ленту багажа. На каждом этапе возможна одна автоматическая проверка.", "SkyLink checks the gate before departure, then departure, arrival and the baggage belt. Each stage allows one automatic check.")
        YANDEX -> tr("Расписание и табло, даже когда фактический вылет ещё неизвестен.", "Schedules and airport boards, even before departure is confirmed.")
        OPENSKY -> tr("Положение по адресу борта и история полётов при наличии доступа.", "Positions by aircraft address and flight history where available.")
        RAPID -> tr("Модель и регистрация самолёта. Повторные автоматические проверки статуса ограничены для экономии единиц.", "Aircraft model and registration. Repeated automatic status checks are limited to save units.")
        OAG -> tr("Плановое и уточнённое время, терминал и выход. Полезен при изменениях расписания.", "Scheduled and revised times, terminal and gate. Useful for schedule changes.")
        VARIFLIGHT_MCP -> tr("Живое табло и уточнение статуса, когда других данных недостаточно.", "Live boards and status updates when other sources lack details.")
        VARIFLIGHT -> tr("Дополнительная проверка рейса вручную за баллы.", "An extra manual flight check using credits.")
        EXTRAS -> tr("Варианты пересадок и справочные данные аэропортов.", "Connection options and airport reference data.")
    }

    companion object {
        fun forCounter(key: String): Feed? = when (key) {
            "api.adsb.lol" -> ADSB
            "opendata.adsb.fi" -> FI
            "aviationweather.gov" -> METAR
            "services.swpc.noaa.gov" -> AURORA
            "api.open-meteo.com" -> FORECAST
            "air-quality-api.open-meteo.com" -> AIR
            "skylink", "data.skylinkapi.com" -> SKYLINK
            "api.rasp.yandex.net", "api.rasp.yandex-net.ru" -> YANDEX
            "opensky-network.org", "auth.opensky-network.org" -> OPENSKY
            "aerodatabox.p.rapidapi.com" -> RAPID
            "api.oag.com", "oag_status" -> OAG
            "oag_connections", "oag_master" -> EXTRAS
            "variflight_mcp", "c-gw.variflight.com" -> VARIFLIGHT_MCP
            "ai.variflight.com", "variflight_api", "variflight_search", "variflight_status", "variflight_health" -> VARIFLIGHT
            else -> if (key.startsWith("opensky_")) OPENSKY else null
        }

        fun requireEnabled(key: String) {
            if (forCounter(key)?.enabled == false) throw RequestDeferredException(forCounter(key)!!.label)
        }
    }
}

internal object FeedSettings {
    @Volatile var disabled: Set<Feed> = emptySet()
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("skyobs_modules", Context.MODE_PRIVATE)
    fun load(context: Context) {
        val stored = prefs(context).getStringSet("disabled_sources", emptySet()).orEmpty()
        disabled = Feed.entries.filter { it.name in stored }.toSet()
    }

    @Synchronized fun change(context: Context, feed: Feed, enabled: Boolean) {
        disabled = if (enabled) disabled - feed else disabled + feed
        prefs(context).edit().putStringSet("disabled_sources", disabled.map { it.name }.toSet()).apply()
    }

    fun filtered(keys: ApiKeys): ApiKeys = if (disabled.isEmpty()) keys else keys.copy(
        skyLinkKey = if (Feed.SKYLINK.enabled) keys.skyLinkKey else "",
        yandex = if (Feed.YANDEX.enabled) keys.yandex else "",
        rapidApi = if (Feed.RAPID.enabled) keys.rapidApi else "",
        oagEnabled = Feed.OAG.enabled && keys.oagEnabled,
        oagKey = if (Feed.OAG.enabled) keys.oagKey else "",
        oagConnectionsKey = if (Feed.EXTRAS.enabled) keys.oagConnectionsKey else "",
        oagMasterDataKey = if (Feed.EXTRAS.enabled) keys.oagMasterDataKey else "",
        variFlightMcpKey = if (Feed.VARIFLIGHT_MCP.enabled) keys.variFlightMcpKey else "",
        variFlightKey = if (Feed.VARIFLIGHT.enabled) keys.variFlightKey else "",
        variFlightUseProxy = Feed.VARIFLIGHT.enabled && keys.variFlightUseProxy,
        openSkyUseProxy = Feed.OPENSKY.enabled && keys.openSkyUseProxy,
        openSkyLicenseConfirmed = Feed.OPENSKY.enabled && keys.openSkyLicenseConfirmed,
    )
}

internal fun enrichmentSteps() = listOf(
    tr("На Android поиск по номеру объединяет ответы подключённых источников. На сайте вы выбираете один источник.", "On Android, flight number search combines results from connected sources. On the web, you choose one source."),
    tr("Для обновления сверяем рейс, дату и маршрут. Прогноз не заменяет подтверждённое время.", "We match the flight, date and route. An estimate never replaces a confirmed time."),
    tr("SkyLink проверяет выход перед вылетом, затем отправление, прибытие и ленту багажа. На каждом этапе возможна одна автоматическая проверка.", "SkyLink checks the gate before departure, then departure, arrival and the baggage belt. Each stage allows one automatic check."),
    "ADSB.lol · adsb.fi — " + tr("Живые координаты. Если нет сигнала у одного приёмника, проверяем другую сеть.", "Live positions. If one receiver network has no signal, we check the other."),
    "METAR — " + tr("Наблюдения на аэродроме, включая видимость и ветер.", "Airport observations, including visibility and wind."),
    "Open-Meteo — " + tr("Прогноз погоды к вылету и прилёту, качество воздуха.", "Departure and arrival forecasts and air quality."),
    "AeroDataBox — " + tr("Модель и регистрация самолёта. Повторные автоматические проверки статуса ограничены для экономии единиц.", "Aircraft model and registration. Repeated automatic status checks are limited to save units."),
)
