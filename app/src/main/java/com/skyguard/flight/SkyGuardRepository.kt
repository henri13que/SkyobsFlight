package com.skyguard.flight

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.glance.appwidget.updateAll
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.time.LocalDate
import java.time.Year
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/** Название источника в сохранённых карточках. На экране его переводит [sourceName]. */
internal const val YANDEX_SOURCE = "Яндекс.Расписания"

/** Результат обращения к API: данные или понятная причина отказа. */
data class Fetch<T>(
    val value: T?,
    val error: String? = null,
    val statusCode: Int? = null,
    val receivedAt: Long? = null,
    val diagnostic: String? = null,
    val providerStatus: Int? = null,
    val providerDiagnostic: VariFlightSearchDiagnostic? = null,
)


data class AirportBoardPage(
    val items: List<AdbFidsItemDto>,
    val nextOffset: Int?,
    val total: Int?,
    val receivedAt: Long?,
)

data class SearchOutcome(val flights: List<TrackedFlight>, val messages: List<String>)

internal fun variFlightSearchResultCategoryString(category: String?): Int = when (category) {
    "matched" -> R.string.api_variflight_result_matched
    "empty" -> R.string.api_variflight_result_empty
    "unmatched", "client_unmatched" -> R.string.api_variflight_result_unmatched
    "provider_http_error" -> R.string.api_variflight_result_provider_http_error
    "tool_error" -> R.string.api_variflight_result_tool_error
    "mcp_error" -> R.string.api_variflight_result_mcp_error
    "transport_error" -> R.string.api_variflight_result_transport_error
    "parse_error" -> R.string.api_variflight_result_parse_error
    "legacy_response" -> R.string.api_variflight_result_legacy
    "proxy_error" -> R.string.api_variflight_result_proxy_error
    else -> R.string.api_variflight_result_unknown
}

data class ApiKeys(
    val rapidApi: String,
    val yandex: String,
    val openSkyProxyUrl: String = "",
    val openSkyProxyToken: String = "",
    val openSkyLicenseConfirmed: Boolean = false,
    val openSkyClientId: String = "",
    val openSkyClientSecret: String = "",
    val variFlightProxyUrl: String = "",
    val variFlightProxyToken: String = "",
    /** Личный ключ VariFlight Aviation API (ai.variflight.com · X-API-Key). */
    val variFlightKey: String = "",
    /** Личный Bearer-токен VariFlight Universal MCP (c-gw.variflight.com · vf_usr_…). */
    val variFlightMcpKey: String = "",
    /** VariFlight через свой Docker-сервер: только в режиме агента. */
    val variFlightUseProxy: Boolean = false,
    val oagEnabled: Boolean = false,
    val oagKey: String = "",
    val oagConnectionsKey: String = "",
    val oagMasterDataKey: String = "",
    val openSkyUseProxy: Boolean = false,
    val skyLinkKey: String = "",
) {
    internal val variFlightAviationDirect: VariFlightDirectConfig?
        get() = if (variFlightUseProxy) null else VariFlightDirectConfig.aviation(variFlightKey)
    internal val variFlightMcpDirect: VariFlightDirectConfig?
        get() = VariFlightDirectConfig.universal(variFlightMcpKey)
    internal val variFlightDirect: VariFlightDirectConfig?
        get() {
            val streams = variFlightMcpDirect?.streams.orEmpty() + variFlightAviationDirect?.streams.orEmpty()
            return streams.takeIf { it.isNotEmpty() }?.let(::VariFlightDirectConfig)
        }
    internal val variFlightProxy: ProxyConfig?
        get() = if (variFlightUseProxy) ProxyConfig.from(variFlightProxyUrl, variFlightProxyToken) else null
}

/** Раньше ключ VariFlight и токен Docker лежали в одном поле. Разделяет их по адресу. */
internal fun migrateVariFlightSecretsIfNeeded(
    prefs: android.content.SharedPreferences,
    secretStorage: ApiSecretStorage,
): Boolean {
    if (!prefs.contains(SkyGuardRepository.KEY_VARIFLIGHT_USE_PROXY)) {
        val url = prefs.getString(SkyGuardRepository.KEY_VARIFLIGHT_URL, null)
            ?: prefs.getString(SkyGuardRepository.KEY_OPENSKY_URL, null).orEmpty()
        val tokenKey = if (prefs.contains(SkyGuardRepository.KEY_VARIFLIGHT_TOKEN)) {
            SkyGuardRepository.KEY_VARIFLIGHT_TOKEN
        } else {
            SkyGuardRepository.KEY_OPENSKY_TOKEN
        }
        val storedRes = secretStorage.read(tokenKey)
        if (storedRes is SecretReadResult.ReadError) return false
        val stored = (storedRes as? SecretReadResult.Present)?.value.orEmpty()
        val split = splitLegacyVariFlight(url, stored, prefs.getBoolean("variflight_enabled", false))
        val ed = prefs.edit()
        ed.putString(SkyGuardRepository.KEY_VARIFLIGHT_URL, split.variFlightProxyUrl)
        if (!secretStorage.putSafe(ed, SkyGuardRepository.KEY_VARIFLIGHT_TOKEN, split.variFlightProxyToken) ||
            !secretStorage.putSafe(ed, SkyGuardRepository.KEY_VARIFLIGHT_KEY, split.variFlightKey)
        ) {
            return false
        }
        ed.putBoolean(SkyGuardRepository.KEY_VARIFLIGHT_USE_PROXY, split.variFlightUseProxy)
        if (!ed.commit()) return false
    }
    // One-time split migration: move vf_usr_ / sk-user- tokens out of Aviation API into VariFlight Universal MCP.
    // F10: Never mark completed when reading either secret fails due to transient Keystore/decryption error.
    if (!prefs.getBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, false)) {
        val apiRes = secretStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY)
        val mcpRes = secretStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_MCP_KEY)
        if (apiRes is SecretReadResult.ReadError || mcpRes is SecretReadResult.ReadError) {
            return false
        }
        val existingApi = (apiRes as? SecretReadResult.Present)?.value.orEmpty()
        val existingMcp = (mcpRes as? SecretReadResult.Present)?.value.orEmpty()
        if (existingMcp.isBlank() && existingApi.isNotBlank()) {
            val parts = existingApi.split(',', ';', '\n', '\r').map { it.trim() }.filter(String::isNotEmpty)
            val mcpParts = parts.filter { isVariFlightBearerKey(it.replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")) }
            val apiParts = parts.filterNot { isVariFlightBearerKey(it.replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")) }
            if (mcpParts.isNotEmpty()) {
                val ed = prefs.edit()
                if (!secretStorage.putSafe(ed, SkyGuardRepository.KEY_VARIFLIGHT_MCP_KEY, mcpParts.joinToString(",")) ||
                    !secretStorage.putSafe(ed, SkyGuardRepository.KEY_VARIFLIGHT_KEY, apiParts.joinToString(","))
                ) {
                    return false
                }
                return ed.putBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, true).commit()
            }
        }
        return prefs.edit().putBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, true).commit()
    }
    return true
}

internal fun splitLegacyVariFlight(url: String, token: String, enabled: Boolean): ApiKeys {
    val direct = VariFlightDirectConfig.from(url, token) != null
    return if (direct) ApiKeys("", "", variFlightKey = token)
    else ApiKeys("", "", variFlightProxyUrl = url, variFlightProxyToken = token,
        variFlightUseProxy = enabled && ProxyConfig.from(url, token) != null)
}

private data class CachedMetarReport(
    val attemptedAt: Long,
    val fetchedAt: Long,
    val report: MetarDto?,
    val issue: SourceIssue? = null,
)

class SkyGuardRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("skyguard_prefs", Context.MODE_PRIVATE)
    private val secretStorage = ApiSecretStorage(prefs)
    private val gson = Gson()

    init {
        val token = BuildConfig.OPEN_SKY_LAN_TOKEN
        if (token.isNotEmpty() && !prefs.getBoolean("opensky_lan_initialized", false)) {
            val url = prefs.getString(KEY_OPENSKY_URL, null).orEmpty().trim()
            prefs.edit {
                if (url.isEmpty() || url.trimEnd('/') in setOf(OPEN_SKY_LAN_URL, "http://docker.lan")) {
                    putString(KEY_OPENSKY_URL, OPEN_SKY_LAN_URL)
                    secretStorage.put(this, KEY_OPENSKY_TOKEN, token)
                }
                putBoolean("opensky_lan_initialized", true)
            }
        }
        migrateVariFlightSecretsIfNeeded(prefs, secretStorage)
        Economy.start(appContext)
        AppModules.startAgent(appContext, prefs.getBoolean("opensky_use_proxy", false) || prefs.getBoolean(KEY_VARIFLIGHT_USE_PROXY, false))
    }

    // ---------------- Ключи API ----------------

    /** Ключи для запросов: без источников, чей модуль выключен. */
    val keys: ApiKeys get() = FeedSettings.filtered(storedKeys.forModules(AppModules.current(appContext), AppModules.agent.value))

    /** Всё, что человек сохранил в настройках. */
    var storedKeys: ApiKeys
        get() {
            val openSkyUrl = prefs.getString(KEY_OPENSKY_URL, null).orEmpty()
            val openSkyToken = secretStorage.get(KEY_OPENSKY_TOKEN)
            return Edition.keys(ApiKeys(
                rapidApi = secretStorage.get(KEY_RAPID),
                yandex = secretStorage.get(KEY_YANDEX),
                openSkyProxyUrl = openSkyUrl,
                openSkyUseProxy = prefs.getBoolean("opensky_use_proxy", false),
                openSkyProxyToken = openSkyToken,
                openSkyLicenseConfirmed = prefs.getBoolean(KEY_OPENSKY_LICENSE, false),
                openSkyClientId = secretStorage.get("opensky_personal_client"),
                openSkyClientSecret = secretStorage.get("opensky_personal_secret"),
                variFlightProxyUrl = prefs.getString(KEY_VARIFLIGHT_URL, null).orEmpty(),
                variFlightProxyToken = secretStorage.get(KEY_VARIFLIGHT_TOKEN),
                variFlightKey = secretStorage.get(KEY_VARIFLIGHT_KEY),
                skyLinkKey = secretStorage.get("key_skylink"),
                variFlightMcpKey = secretStorage.get(KEY_VARIFLIGHT_MCP_KEY),
                variFlightUseProxy = prefs.getBoolean(KEY_VARIFLIGHT_USE_PROXY, false),
                oagEnabled = prefs.getBoolean("oag_enabled", false),
                oagKey = secretStorage.get(KEY_OAG),
                oagConnectionsKey = secretStorage.get(KEY_OAG_CONNECTIONS),
                oagMasterDataKey = secretStorage.get(KEY_OAG_MASTER),
            ))
        }
        set(value) = prefs.edit {
            secretStorage.put(this, KEY_RAPID, value.rapidApi)
            secretStorage.put(this, KEY_OAG, value.oagKey.trim())
            secretStorage.put(this, KEY_OAG_CONNECTIONS, value.oagConnectionsKey.trim())
            secretStorage.put(this, KEY_OAG_MASTER, value.oagMasterDataKey.trim())
            secretStorage.put(this, KEY_YANDEX, value.yandex)
            putBoolean("opensky_use_proxy", value.openSkyUseProxy)
            putString(KEY_OPENSKY_URL, value.openSkyProxyUrl.trim())
            secretStorage.put(this, KEY_OPENSKY_TOKEN, value.openSkyProxyToken)
            putBoolean(KEY_OPENSKY_LICENSE, value.openSkyLicenseConfirmed)
            secretStorage.put(this, "opensky_personal_client", value.openSkyClientId.trim())
            secretStorage.put(this, "opensky_personal_secret", value.openSkyClientSecret.trim())
            putString(KEY_VARIFLIGHT_URL, value.variFlightProxyUrl.trim())
            secretStorage.put(this, KEY_VARIFLIGHT_TOKEN, value.variFlightProxyToken)
            secretStorage.put(this, KEY_VARIFLIGHT_KEY, value.variFlightKey.trim())
            secretStorage.put(this, "key_skylink", value.skyLinkKey.trim())
            secretStorage.put(this, KEY_VARIFLIGHT_MCP_KEY, value.variFlightMcpKey.trim())
            putBoolean(KEY_VARIFLIGHT_USE_PROXY, value.variFlightUseProxy)
            putBoolean("oag_enabled", value.oagEnabled)
        }

    // ---------------- Сеть ----------------

    private val requestBudget = RequestBudgetInterceptor(appContext)
    fun requestStatistics(): String = requestBudget.summary()
    internal fun monthlyQuotaRows(): List<SourceQuotaRow> = requestBudget.monthlyQuotaRows()
    internal fun setCustomQuotaLimit(key: String, limit: Int?) = requestBudget.setCustomQuotaLimit(key, limit)
    internal fun setQuotaSettings(key: String, limit: Int?, usedNow: Int?, resetDay: Int?) =
        requestBudget.setQuotaSettings(key, limit, usedNow, resetDay)
    internal fun aeroDataBoxLimit(): ProviderQuotaObservation? = requestBudget.aeroDataBoxObservation(storedKeys.rapidApi)
    fun positioningStatistics(): String = requestBudget.positioningSummary()

    private val baseClient = OkHttpClient.Builder()
        .addInterceptor(requestBudget)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val aircraftWebClient = baseClient.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    private val openSkyProxyClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        // A cold OpenSky lookup may renew OAuth before querying data; VariFlight allows 30s upstream.
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(50, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val requestKind = when {
                path.endsWith("/v1/oag/status") -> "oag_status"
                path.endsWith("/v1/health") -> "opensky_health"
                path.endsWith("/v1/board") -> "board_proxy"
                !path.startsWith("/v1/variflight/") -> OPEN_SKY_STATISTICS
                path.endsWith("/health") -> "variflight_health"
                path.endsWith("/search") -> "variflight_search"
                else -> "variflight_status"
            }
            requestBudget.proxyRequest(requestKind, chain)
        }
        .build()

    private fun openSkyApi(config: ProxyConfig): OpenSkyProxyApi =
        api(config.baseUrl.toString(), openSkyProxyClient)

    private val openSkyPersonalClient = baseClient.newBuilder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val openSkyAuth: OpenSkyAuthApi = api("https://auth.opensky-network.org/", openSkyPersonalClient)
    private val openSkyPersonal: OpenSkyPersonalApi = api("https://opensky-network.org/", openSkyPersonalClient)

    private suspend fun authorizeOpenSky(settings: ApiKeys): Fetch<String> =
        OpenSkyPersonalSession.authorize(settings.openSkyClientId, settings.openSkyClientSecret) {
            call(OPEN_SKY_SOURCE) { openSkyAuth.token(settings.openSkyClientId, settings.openSkyClientSecret) }
        }

    private suspend fun openSkyArrivals(settings: ApiKeys, airport: String, begin: Long, end: Long): Fetch<List<OpenSkyDirectLeg>> {
        val auth = authorizeOpenSky(settings)
        val bearer = auth.value ?: return Fetch(null, auth.error, auth.statusCode)
        return call(OPEN_SKY_SOURCE) { openSkyPersonal.arrivals(bearer, airport, begin, end) }
    }

    internal suspend fun checkOpenSkyProxy(settings: ApiKeys): Int {
        if (!settings.openSkyLicenseConfirmed) return R.string.api_opensky_license_required
        if (settings.skyChannel == SkyChannel.INVALID) return R.string.os_invalid322
        if (settings.skyChannel != SkyChannel.PROXY) {
            val probe = withContext(Dispatchers.IO) {
                getSavedFlights().firstNotNullOfOrNull { it.aircraftModeS.openSkyHex() ?: allocationCandidate(it.aircraftReg) }
            } ?: "000000"
            val response = directSkyState(settings, probe)
            return when {
                response.value != null -> R.string.os_probe_position322
                response.statusCode in 200..299 -> R.string.os_probe322
                response.statusCode in listOf(400, 401, 403) -> R.string.api_opensky_rejected
                response.statusCode == 429 -> R.string.api_opensky_rate_limited
                else -> R.string.api_opensky_unavailable
            }
        }
        val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken)
            ?: return R.string.api_opensky_invalid
        val response = call(OPEN_SKY_SOURCE) { openSkyApi(config).health(config.authorization) }
        return when {
            response.value?.status == "ready" -> R.string.api_opensky_ready
            response.statusCode == 401 || response.statusCode == 403 -> R.string.api_opensky_rejected
            response.statusCode == 429 -> R.string.api_opensky_rate_limited
            else -> R.string.api_opensky_unavailable
        }
    }

    internal suspend fun checkVariFlightProxy(settings: ApiKeys): Int {
        settings.variFlightMcpDirect?.let { direct ->
            return VariFlightDirectClient.checkHealth(direct)
        }
        settings.variFlightAviationDirect?.let { direct ->
            return VariFlightDirectClient.checkHealth(direct)
        }
        val config = settings.variFlightProxy
            ?: return R.string.api_variflight_invalid
        val response = call("VariFlight") { openSkyApi(config).variFlightHealth(config.authorization) }
        return when {
            response.value?.status == "ready" -> R.string.api_variflight_ready
            response.statusCode == 401 || response.statusCode == 403 -> R.string.api_variflight_rejected
            response.statusCode == 429 -> R.string.api_variflight_rate_limited
            response.statusCode == 503 -> R.string.api_variflight_not_configured
            else -> R.string.api_variflight_unavailable
        }
    }

    private val aeroClient = baseClient.newBuilder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("X-RapidAPI-Key", keys.rapidApi)
                    .header("X-RapidAPI-Host", "aerodatabox.p.rapidapi.com")
                    .build()
            )
        }
        .build()

    private inline fun <reified T> api(baseUrl: String, client: OkHttpClient = baseClient): T =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(T::class.java)

    private val skyLinkApi: SkyLinkApi by lazy {
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS)
            .addInterceptor { requestBudget.skyLinkRequest(it) }.build()
        api("https://data.skylinkapi.com/v3.1/", client)
    }

    private suspend fun findSkyLink(
        key: String, number: String, date: String, route: Pair<String, String>? = null,
    ): Fetch<List<TrackedFlight>> {
        val normalized = skyLinkNumber(number) ?: return Fetch(null, statusCode = 400)
        if (key.isBlank() || runCatching { LocalDate.parse(date) }.isFailure
        ) return Fetch(null, statusCode = 400)
        return try {
            val result = skyLinkApi.status(key.trim(), normalized, date, route?.first, route?.second)
            val now = result.raw().receivedResponseAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
            var reason = "format"
            val row = result.body()?.let { body ->
                val fallback by lazy { AirportSnapshot.loadCurated(appContext) }
                skyLinkFlight(body, normalized, date, route, now, rejected = { code -> reason = code }) { code ->
                    AviationRegistry.findAirport(code)?.takeIf { !it.timeZoneId.isNullOrBlank() && it.iata.isNotBlank() }
                        ?: fallback.singleOrNull { it.iata == code || it.icao == code }
                }
            }
            when {
                result.code() == 404 -> Fetch(emptyList(), statusCode = 404, receivedAt = now)
                result.code() == 429 -> Fetch(null, skyLinkPause(), 429)
                !result.isSuccessful -> Fetch(null, "SkyLink HTTP ${result.code()}", result.code())
                else -> Fetch(listOfNotNull(row), statusCode = result.code(), receivedAt = now,
                    diagnostic = if (row == null && result.code() == 200) {
                        val hint = if (reason == "route") result.body()?.let(::skyLinkRouteHint) else null
                        skyLinkFeedback(reason) + (hint?.let { "\n$it" } ?: "")
                    } else null)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: RequestDeferredException) {
            Fetch(null, skyLinkPause(), 429)
        } catch (_: Exception) {
            Fetch(null, SKY_LINK, 502)
        }
    }

    private suspend fun skyLinkUpdate(flight: TrackedFlight): TrackedFlight? {
        val dep = variFlightIata(flight.departure) ?: return null
        val arr = variFlightIata(flight.arrival) ?: return null
        val date = flight.departure?.scheduledDate ?: flight.date ?: return null
        val candidates = findSkyLink(keys.skyLinkKey, flight.flightNumber, date, dep to arr).value.orEmpty()
        val item = selectRefreshLeg(candidates, flight) ?: return null
        return mergeFresh(flight, item).copy(id = flight.id)
    }

    private fun skyLinkPause() = tr("Лимит исчерпан или источник временно на паузе.", "Limit reached or source temporarily paused.")

    private val aeroApi: AeroDataBoxApi = api("https://aerodatabox.p.rapidapi.com/", aeroClient)

    private val oagApi: OagFlightInfoApi = api("https://api.oag.com/", baseClient.newBuilder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build())
    private val oagConnectionsApi: OagConnectionsApi = api("https://api.oag.com/", baseClient.newBuilder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build())
    private val oagMasterDataApi: OagMasterDataApi = api("https://api.oag.com/", baseClient.newBuilder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build())
    private val adsbLolApi: AdsbLolApi = api("https://api.adsb.lol/")
    private val adsbFiApi: AdsbFiApi = api("https://opendata.adsb.fi/api/")
    private val yandexApi: YandexSchedulesApi = api("https://api.rasp.yandex-net.ru/v3.0/", if (!Edition.play) baseClient else baseClient.newBuilder()
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("Referer", Edition.yandexReferer()).build()) }.build())
    private val commonsApi: CommonsPhotoApi = api("https://commons.wikimedia.org/")
    private val photos = AircraftPhotoSources(appContext, api<AirportDataApi>("https://airport-data.com/"), commonsApi,
        api<PlanespottersApi>("https://api.planespotters.net/", baseClient.newBuilder().apply {
            if (Edition.play) addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", Edition.photoAgent).build()) }
        }
            .followRedirects(false).followSslRedirects(false).build()))
    private val weatherApi: AviationWeatherApi = api("https://aviationweather.gov/")

    private val calls = ProviderCalls({ Log.w(TAG_NET, it) }) { id, args -> appContext.getString(id, *args) }
    private val statusSources = StatusSources(oagApi, aeroApi, calls)

    private suspend fun <T> call(provider: String, block: suspend () -> Response<T>): Fetch<T> = calls.call(provider, block)

    // ---------------- Поиск рейса ----------------

    suspend fun searchFlight(
        rawNumber: String,
        date: String,
        enrich: Boolean = true,
        knownRoute: Pair<String, String>? = null,
    ): SearchOutcome = withContext(Dispatchers.IO) {
        val number = flightNumberFromSearch(rawNumber)
        if (number.isBlank()) return@withContext SearchOutcome(
            emptyList(), listOf(appContext.getString(R.string.flight_number_format)),
        )
        val requestIdentity = variFlightQueryNumber(rawNumber)?.let {
            FlightIdentity.resolve(it, source = "flight search input").evidence
        }
        val route = knownRoute?.let { (from, to) ->
            fun canonicalAirport(value: String) = AviationRegistry.findAirport(value)?.iata ?: value.trim().uppercase()
            canonicalAirport(from) to canonicalAirport(to)
        }
        val providers = keys
        val sources = buildList<suspend () -> Fetch<List<TrackedFlight>>> {
            if (providers.oagKey.isNotBlank()) add {
                findOagFlights(providers.oagKey, number, date, route = route)
            }
            if (providers.skyLinkKey.isNotBlank()) add { findSkyLink(providers.skyLinkKey, number, date, route) }
            if (providers.rapidApi.isNotBlank()) add {
                findAeroFlights(number, date) { it.matchesSearchRoute(route) }
            }
            providers.variFlightMcpDirect?.let { mcpCfg ->
                add {
                    val vfNum = variFlightQueryNumber(rawNumber)?.let(::variFlightProviderNumber) ?: number
                    val res = VariFlightDirectClient.searchFlights(mcpCfg, vfNum, date, route?.first, route?.second)
                    recordVariFlightUsage(manual = true)
                    Fetch(
                        res.value?.mapNotNull { it.toTrackedFlight(vfNum, date, sourceLabel = "VariFlight MCP") }
                            ?.filter { it.matchesSearchRoute(route) },
                        res.error,
                        res.statusCode,
                    )
                }
            }
            if (providers.yandex.isNotBlank()) add {
                findYandexFlights(number, date, route)
            }
        }
        if (sources.isEmpty()) return@withContext SearchOutcome(
            emptyList(), listOf(appContext.getString(R.string.flight_search_enable_sources)),
        )
        val outcome = firstFlightSearchResults(sources)
        val withRequestIdentity = requestIdentity?.let { evidence ->
            outcome.copy(flights = outcome.flights.map { flight ->
                flight.copy(identityHistory = (listOf(evidence) + flight.identityHistory.orEmpty())
                    .distinctBy { listOf(it.rawFlightNumber, it.rawCallsign, it.operatingCarrierIata, it.source) }
                    .take(32))
            })
        } ?: outcome
        if (enrich) withRequestIdentity.copy(flights = withRequestIdentity.flights.map { enrichFlight(it) })
        else withRequestIdentity
    }

    /** Один пробный запрос к выбранному источнику. Ничего не сохраняет и не добавляет рейс. */
    internal suspend fun trialSearch(source: TrialSource, rawInput: String, date: String): TrialFeedback {
        var responded = false
        val message = runTrial(source, rawInput, date) { responded = true }
        return TrialFeedback(message, responded)
    }

    private suspend fun runTrial(source: TrialSource, rawInput: String, date: String, verified: () -> Unit): String = withContext(Dispatchers.IO) {
        val settings = storedKeys
        if (source == TrialSource.ADSB) {
            val hex = rawInput.trim().openSkyHex()
                ?: return@withContext tr("Введите шестизначный адрес ICAO24, например 406531.", "Enter a six-character ICAO24 address, for example 406531.")
            val response = call("adsb.lol (hex)") { adsbLolApi.byHex(hex) }
            val found = response.value?.ac.orEmpty().filterNotNull()
            if (response.value != null) verified()
            return@withContext when {
                response.value == null -> trialFailure(response.statusCode, response.error)
                found.isEmpty() -> tr("ADSB.lol отвечает. Сигнала этого борта сейчас нет.", "ADSB.lol is responding. There is no signal from this aircraft right now.")
                else -> tr("ADSB.lol видит этот борт: ", "ADSB.lol sees this aircraft: ") +
                    listOfNotNull(found.first().flight?.trim(), found.first().r).filter(String::isNotBlank).joinToString(" · ").ifBlank { hex.uppercase() }
            }
        }
        if (source == TrialSource.YANDEX) {
            if (runCatching { LocalDate.parse(date) }.isFailure) return@withContext tr("Укажите корректную дату.", "Select a valid date.")
            val routeMatch = Regex("""^\s*([A-Za-z]{3})\s*[-–—\s/→>]+\s*([A-Za-z]{3})\s*$""").matchEntire(rawInput)
            if (routeMatch != null) {
                val from = routeMatch.groupValues[1].uppercase()
                val to = routeMatch.groupValues[2].uppercase()
                val response = schedules.route(from, to, date)
                if (response.value == null) return@withContext trialFailure(null, response.error)
                verified()
                val flights = response.value.mapNotNull { yandexToTracked(it) }.distinctBy(TrackedFlight::movementKey)
                return@withContext if (flights.isEmpty()) {
                    tr("Яндекс Расписания ответили, но прямых рейсов по маршруту %1\$s → %2\$s на эту дату нет.", "Yandex Schedules responded, but there are no direct flights on %1\$s → %2\$s for this date.").format(java.util.Locale.ROOT, from, to)
                } else tr("Найдено рейсов: %1\$s", "Flights found: %1\$s").format(java.util.Locale.ROOT, flights.size) + "\n" + flights.take(5).joinToString("\n") { flight ->
                    listOfNotNull(
                        flight.flightNumber,
                        "${flight.departure?.iata ?: "?"} → ${flight.arrival?.iata ?: "?"}",
                        listOfNotNull(flight.departure?.departureClock(), flight.arrival?.departureClock()).joinToString(" → ").ifBlank { null },
                    ).joinToString(" · ")
                }
            }
        }
        if (source == TrialSource.VARIFLIGHT_MCP) {
            val cleanCode = rawInput.trim().uppercase()
            if (AviationRegistry.isValidIata(cleanCode)) {
                val mcpCfg = settings.variFlightMcpDirect
                    ?: return@withContext tr("Сначала введите ключ VariFlight MCP и нажмите «Применить».", "Enter your VariFlight MCP key and tap Apply first.")
                val board = VariFlightDirectClient.lookupAirportBoard(mcpCfg, cleanCode, date, isDeparture = true)
                recordVariFlightUsage(manual = true)
                val page = board.value ?: return@withContext trialFailure(board.statusCode, board.error)
                verified()
                return@withContext if (page.items.isEmpty()) {
                    tr("VariFlight MCP ответил, но на живом табло %1\$s сейчас нет вылетов.", "VariFlight MCP responded, but the live board for %1\$s has no departures right now.")
                        .format(java.util.Locale.ROOT, cleanCode)
                } else {
                    tr("Живое табло %1\$s (VariFlight MCP): %2\$s", "Live board %1\$s (VariFlight MCP): %2\$s")
                        .format(java.util.Locale.ROOT, cleanCode, page.items.size) + "\n" + page.items.take(5).joinToString("\n") { row ->
                        listOfNotNull(
                            row.number,
                            row.movement?.airport?.iata?.let { "$cleanCode → $it" },
                            row.movement?.scheduledTime?.local?.substringAfter('T')?.take(5),
                            row.status,
                        ).joinToString(" · ")
                    }
                }
            }
        }
        val number = flightNumberFromSearch(rawInput)
        if (number.isBlank()) return@withContext appContext.getString(R.string.flight_number_format)
        if (runCatching { LocalDate.parse(date) }.isFailure) return@withContext tr("Укажите дату в виде 2026-12-24.", "Enter the date as 2026-12-24.")
        val result: Fetch<List<TrackedFlight>> = when (source) {
            TrialSource.OAG -> findOagFlights(settings.oagKey, number, date)
            TrialSource.SKYLINK -> findSkyLink(settings.skyLinkKey, number, date)
            TrialSource.RAPID -> findAeroFlights(number, date)
            TrialSource.YANDEX -> findYandexFlights(number, date, null)
            TrialSource.VARIFLIGHT_MCP -> trialVariFlightDirect(
                settings.variFlightMcpDirect,
                rawInput,
                date,
                sourceLabel = "VariFlight MCP",
                missingMsg = tr("Сначала введите ключ VariFlight MCP и нажмите «Применить».", "Enter your VariFlight MCP key and tap Apply first."),
            )
            else -> trialVariFlightDirect(
                settings.variFlightAviationDirect,
                rawInput,
                date,
                sourceLabel = "VariFlight API",
                missingMsg = tr("Сначала введите ключ VariFlight API и нажмите «Применить».", "Enter your VariFlight API key and tap Apply first."),
            )
        }
        val flights = result.value ?: return@withContext trialFailure(result.statusCode, result.error)
        if (source == TrialSource.SKYLINK && flights.isEmpty()) {
            val stamp = appContext.dateText(date, false) ?: date
            val header = "SkyLink · HTTP ${result.statusCode} · ${skyLinkNumber(number)} · $stamp"
            result.diagnostic?.let { return@withContext header + "\n" + it.substringAfter("HTTP 200 · ") }
            return@withContext header + "\n" + tr("Рейс не найден. Проверьте дату вылета по времени аэропорта отправления.", "No matching flight. Check the local departure date.")
        }
        if (flights.isNotEmpty() || result.error == null) verified()
        if (flights.isEmpty()) {
            if (result.error != null) trialFailure(result.statusCode, result.error)
            else if (source == TrialSource.YANDEX) tr("Рейс не найден в расписании хабов авиакомпании. Яндекс ищет по аэропортам — попробуйте маршрут, например SVO-LED.", "Flight not found in the airline hub schedule. Yandex searches by airports — try a route like SVO-LED.")
            else tr("Источник ответил, но рейса с таким номером на эту дату нет.", "The source responded, but it has no flight with this number on this date.")
        } else tr("Найдено рейсов: %1\$s", "Flights found: %1\$s").format(java.util.Locale.ROOT, flights.size) + "\n" + flights.take(5).joinToString("\n") { flight ->
            listOfNotNull(
                flight.flightNumber,
                "${flight.departure?.iata ?: "?"} → ${flight.arrival?.iata ?: "?"}",
                listOfNotNull(flight.departure?.departureClock(), flight.arrival?.departureClock()).joinToString(" → ").ifBlank { null },
            ).joinToString(" · ")
        }
    }

    internal suspend fun searchVariFlightOnly(number: String, date: String, mcpOnly: Boolean? = null): SearchOutcome = withContext(Dispatchers.IO) {
        val currentKeys = keys
        val result = when (mcpOnly) {
            true -> trialVariFlightDirect(
                currentKeys.variFlightMcpDirect, number, date, "VariFlight MCP",
                tr("Сначала введите ключ VariFlight MCP и нажмите «Применить».", "Enter your VariFlight MCP key and tap Apply first."),
            )
            false -> trialVariFlightDirect(
                currentKeys.variFlightAviationDirect, number, date, "VariFlight API",
                tr("Сначала введите ключ VariFlight API и нажмите «Применить».", "Enter your VariFlight API key and tap Apply first."),
            )
            null -> trialVariFlight(currentKeys, number, date)
        }
        SearchOutcome(result.value.orEmpty(), listOfNotNull(result.error))
    }

    private suspend fun trialVariFlightDirect(
        config: VariFlightDirectConfig?,
        rawNumber: String,
        date: String,
        sourceLabel: String,
        missingMsg: String,
    ): Fetch<List<TrackedFlight>> {
        val number = variFlightQueryNumber(rawNumber)?.let(::variFlightProviderNumber)
            ?: return Fetch(null, appContext.getString(R.string.api_variflight_number_unrecognized))
        val direct = config ?: return Fetch(null, missingMsg)
        val response = VariFlightDirectClient.searchFlights(direct, number, date)
        recordVariFlightUsage(manual = true)
        return Fetch(response.value?.mapNotNull { it.toTrackedFlight(number, date, sourceLabel = sourceLabel) }, response.error, response.statusCode)
    }

    private suspend fun trialVariFlight(settings: ApiKeys, rawNumber: String, date: String): Fetch<List<TrackedFlight>> {
        val number = variFlightQueryNumber(rawNumber)?.let(::variFlightProviderNumber)
            ?: return Fetch(null, appContext.getString(R.string.api_variflight_number_unrecognized))
        settings.variFlightMcpDirect?.let { mcp ->
            val response = VariFlightDirectClient.searchFlights(mcp, number, date)
            recordVariFlightUsage(manual = true)
            if (response.value != null || settings.variFlightAviationDirect == null) {
                return Fetch(response.value?.mapNotNull { it.toTrackedFlight(number, date, sourceLabel = "VariFlight MCP") }, response.error, response.statusCode)
            }
        }
        settings.variFlightAviationDirect?.let { api ->
            val response = VariFlightDirectClient.searchFlights(api, number, date)
            recordVariFlightUsage(manual = true)
            return Fetch(response.value?.mapNotNull { it.toTrackedFlight(number, date, sourceLabel = "VariFlight API") }, response.error, response.statusCode)
        }
        val proxy = settings.variFlightProxy
            ?: return Fetch(null, tr("Сначала введите ключ и нажмите «Применить».", "Enter the key and tap Apply first."))
        return findVariFlightFlights(proxy, number, rawNumber, date, null).also { recordVariFlightUsage(manual = true) }
    }

    private fun trialFailure(status: Int?, error: String?): String = when (status) {
        401 -> tr("Ошибка 401: источник не принял ключ.", "Error 401: the source rejected the key.")
        403 -> tr("Ошибка 403: у ключа нет доступа к этому продукту.", "Error 403: the key has no access to this product.")
        429 -> tr("Ошибка 429: лимит запросов исчерпан, повторите позже.", "Error 429: the request limit is used up. Try again later.")
        null -> error ?: tr("Источник не ответил. Проверьте подключение к интернету.", "The source did not respond. Check your internet connection.")
        else -> tr("Источник вернул ошибку %1\$s.", "The source returned error %1\$s.").format(java.util.Locale.ROOT, status)
    }

    private fun TrackedFlight.matchesSearchRoute(route: Pair<String, String>?): Boolean =
        hasCompleteLeg && (route == null || (departure.airportKey() to arrival.airportKey()) == route)

    private suspend fun findVariFlightFlights(
        config: ProxyConfig,
        number: String,
        rawNumber: String,
        date: String,
        route: Pair<String, String>?,
    ): Fetch<List<TrackedFlight>> {
        val queryNumber = variFlightQueryNumber(rawNumber)?.let(::variFlightProviderNumber) ?: return Fetch(
            null,
            appContext.getString(R.string.api_variflight_number_unrecognized),
        )
        val searchRoute = route?.takeIf { AviationRegistry.isValidIata(it.first) && AviationRegistry.isValidIata(it.second) }
        val response = call("VariFlight") {
            openSkyApi(config).searchVariFlight(
                config.authorization, queryNumber, date, searchRoute?.first, searchRoute?.second,
            )
        }
        val (providerRows, envelopeDiagnostic) = try {
            parseVariFlightSearchPayload(response.value)
        } catch (e: com.google.gson.JsonParseException) {
            return Fetch(null, appContext.getString(R.string.network_unreachable, "VariFlight", e.javaClass.simpleName),
                response.statusCode, response.receivedAt)
        }
        val flights = providerRows.mapNotNull { result ->
            result.toTrackedFlight(queryNumber, date, response.receivedAt)?.withNormalizedFlightIdentity()
        }.filter { it.matchesSearchRoute(route) }.distinctBy(TrackedFlight::movementKey)
        val routeLabel = searchRoute?.let { "${it.first}-${it.second}" } ?: "—"
        val diagnosticData = envelopeDiagnostic ?: response.providerDiagnostic ?: response.statusCode?.let { status ->
            VariFlightSearchDiagnostic(
                fnum = queryNumber,
                date = date,
                dep = searchRoute?.first,
                arr = searchRoute?.second,
                mcpMethod = "tools/call",
                proxyStatus = status,
                providerStatus = response.providerStatus,
                parsedRows = providerRows.size,
                matchedRows = flights.size,
                category = if (status == 200) "legacy_response" else "proxy_error",
            )
        }
        val category = when {
            response.statusCode == 200 && flights.isEmpty() && providerRows.isNotEmpty() -> "client_unmatched"
            else -> diagnosticData?.category
        }
        val diagnostic = diagnosticData?.let { formatVariFlightSearchDiagnostic(
            it.copy(category = category), queryNumber, date, routeLabel, response.statusCode,
        ) } ?: response.diagnostic
        return Fetch(
            flights, response.error, response.statusCode, response.receivedAt, diagnostic,
            diagnosticData?.providerStatus ?: response.providerStatus, diagnosticData,
        )
    }

    private fun parseVariFlightSearchPayload(payload: JsonElement?): Pair<List<VariFlightSearchFlight>, VariFlightSearchDiagnostic?> {
        if (payload == null) return emptyList<VariFlightSearchFlight>() to null
        if (payload.isJsonObject) {
            val envelope = gson.fromJson(payload, VariFlightSearchEnvelope::class.java)
            return envelope.flights.orEmpty().filterNotNull() to envelope.diagnostic
        }
        if (payload.isJsonArray) {
            val listType = object : TypeToken<List<VariFlightSearchFlight>>() {}.type
            return gson.fromJson<List<VariFlightSearchFlight>>(payload, listType).orEmpty().filterNotNull() to null
        }
        return emptyList<VariFlightSearchFlight>() to null
    }

    private fun formatVariFlightSearchDiagnostic(
        diagnostic: VariFlightSearchDiagnostic,
        queryNumber: String,
        date: String,
        route: String,
        responseStatus: Int?,
    ): String {
        val categoryId = variFlightSearchResultCategoryString(diagnostic.category)
        val proxyStatus = diagnostic.proxyStatus ?: responseStatus
        val providerStatus = diagnostic.providerStatus
        return appContext.getString(
            R.string.api_variflight_search_diagnostic,
            diagnostic.fnum?.takeIf(String::isNotBlank) ?: queryNumber,
            diagnostic.date?.takeIf(String::isNotBlank) ?: date,
            listOfNotNull(diagnostic.dep, diagnostic.arr).joinToString("-").ifBlank { route },
            diagnostic.mcpMethod ?: "tools/call",
            proxyStatus?.toString() ?: appContext.getString(R.string.api_variflight_status_unknown),
            providerStatus?.toString() ?: appContext.getString(R.string.api_variflight_status_unknown),
            diagnostic.parsedRows?.toString() ?: appContext.getString(R.string.api_variflight_count_not_computed),
            diagnostic.matchedRows?.toString() ?: appContext.getString(R.string.api_variflight_count_not_computed),
            appContext.getString(categoryId),
        )
    }

    private suspend fun findAeroFlights(
        number: String,
        date: String,
        allowNetwork: () -> Boolean = { true },
        accept: (TrackedFlight) -> Boolean = { true },
    ): Fetch<List<TrackedFlight>> = statusSources.findAeroFlights(number, date, allowNetwork, accept)

    private suspend fun findOagFlights(
        key: String,
        number: String,
        date: String,
        route: Pair<String, String>? = null,
        reference: TrackedFlight? = null,
    ): Fetch<List<TrackedFlight>> {
        val designator = OagDesignator.from(number) ?: return Fetch(emptyList())
        if (runCatching { LocalDate.parse(date) }.isFailure) return Fetch(emptyList())
        val response = call(OAG_SOURCE) {
            oagApi.flight(key, designator.carrier, designator.number, date, route?.first, route?.second)
        }
        val payload = response.value ?: return Fetch(null, response.error, response.statusCode, response.receivedAt)
        if (!payload.paging?.next.isNullOrBlank()) return Fetch(
            null, statusCode = 422, receivedAt = response.receivedAt,
        )
        val receivedAt = response.receivedAt ?: System.currentTimeMillis()
        val flights = payload.data.orEmpty().mapNotNull { row ->
            if (reference == null) row.toSearchFlight(number, date, designator, receivedAt)
            else row.toTrackedFlight(reference, designator, receivedAt)
        }.filter { it.matchesSearchRoute(route) }
        return Fetch(flights, response.error, response.statusCode, receivedAt)
    }

    private suspend fun findYandexFlights(
        number: String,
        date: String,
        route: Pair<String, String>?,
    ): Fetch<List<TrackedFlight>> {
        val apiKey = keys.yandex
        if (apiKey.isBlank()) return Fetch(emptyList())
        val searchRoute = route?.takeIf { AviationRegistry.isValidIata(it.first) && AviationRegistry.isValidIata(it.second) }

        if (searchRoute != null) {
            val response = schedules.route(searchRoute.first, searchRoute.second, date)
            val flights = response.value.orEmpty().mapNotNull { yandexToTracked(it) }
                .filter { it.matchesFlightNumber(number) && it.date == date && it.matchesSearchRoute(searchRoute) }
                .distinctBy(TrackedFlight::movementKey)
            return Fetch(flights, response.error)
        }

        val carrierCode = FlightIdentity.parse(number)?.iataCarrier ?: number.take(2).uppercase()
        val hubs = carrierHubs(carrierCode)
        val matchedSegments = mutableListOf<YandexSegmentDto>()

        var lastError: String? = null
        var lastStatus: Int? = null
        for (hub in hubs) {
            if (!AviationRegistry.isValidIata(hub)) continue
            val response = call("Яндекс.Расписания") {
                yandexApi.schedule(apiKey, hub, date, "departure")
            }
            if (response.value == null && response.error != null) {
                lastError = response.error
                lastStatus = response.statusCode
            }
            val segments = response.value?.schedule ?: response.value?.segments.orEmpty()
            segments.filterNotNull().forEach { seg ->
                val segNum = flightNumberFromSearch(seg.thread?.number.orEmpty())
                if (segNum.isNotBlank() && (segNum == number || FlightIdentity.callsignsMatch(segNum, number))) {
                    if (dateOf(seg.departure) == date) {
                        matchedSegments.add(seg.copy(receivedAt = response.receivedAt))
                    }
                }
            }
            if (matchedSegments.isNotEmpty()) break
        }

        val flights = matchedSegments.mapNotNull { yandexToTracked(it) }
            .filter { it.matchesSearchRoute(route) }
            .distinctBy(TrackedFlight::movementKey)

        return if (flights.isNotEmpty()) Fetch(flights, null, 200)
        else Fetch(emptyList(), lastError, lastStatus ?: 404)
    }

    private val airlinePrimaryHubs = mapOf(
        "SU" to listOf("SVO"), "S7" to listOf("DME", "OVB"), "DP" to listOf("VKO", "SVO"),
        "U6" to listOf("SVX", "DME"), "UT" to listOf("VKO", "TJM"), "FV" to listOf("LED", "SVO"),
        "N4" to listOf("SVO"), "WZ" to listOf("DME", "SVX"), "YC" to listOf("DME", "SGC"),
        "A4" to listOf("AER", "ROV"), "5N" to listOf("LED", "SVO"), "7R" to listOf("VKO", "SVX"),
        "I8" to listOf("IZA"), "R3" to listOf("YKS", "VKO"), "6R" to listOf("MJZ", "OVB"),
        "IO" to listOf("IKT"), "TK" to listOf("IST"), "EK" to listOf("DXB"), "FZ" to listOf("DXB"),
        "QR" to listOf("DOH"), "EY" to listOf("AUH"), "HY" to listOf("TAS"), "KC" to listOf("ALA", "NQZ"),
        "J2" to listOf("GYD"), "B2" to listOf("MSQ"), "PC" to listOf("SAW"), "W6" to listOf("BUD", "WAW"),
        "LH" to listOf("FRA", "MUC"), "BA" to listOf("LHR"), "AF" to listOf("CDG"), "KL" to listOf("AMS"),
    )

    private fun carrierHubs(carrier: String): List<String> =
        airlinePrimaryHubs[carrier.uppercase()].orEmpty()

    // ---------------- Маппинг API → модель ----------------

    /** Рейс из табло аэропорта (если полный запрос по номеру не удался). */
    fun fidsToTracked(item: AdbFidsItemDto, airport: AirportMonitorState, isDeparture: Boolean): TrackedFlight? {
        val num = normalizeFlightNumber(item.number.orEmpty())
            .ifBlank { normalizeFlightNumber(item.callSign.orEmpty()) }
            .ifBlank { return null }
        val m = item.movement
        val localHere = AviationRegistry.findAirport(airport.iata)
        val actual = m?.runwayTime?.takeIf { it.local != null || it.utc != null } ?: m?.gateTime
        val estimate = m?.revisedTime?.takeIf { it.local != null || it.utc != null } ?: m?.predictedTime
        val receivedAt = item.receivedAt
        val here = FlightEndpoint(
            iata = airport.iata,
            icao = airport.icao,
            city = airport.cityName,
            airportName = airport.airportName ?: localHere?.nameRu,
            lat = localHere?.lat,
            lon = localHere?.lon,
            timeZoneId = airport.timeZoneId ?: localHere?.timeZoneId,
            scheduled = m?.scheduledTime?.local,
            revised = estimate?.local,
            actual = actual?.local,
            scheduledUtc = m?.scheduledTime?.utc,
            revisedUtc = estimate?.utc,
            actualUtc = actual?.utc,
            terminal = m?.terminal,
            gate = m?.gate,
            checkInDesk = m?.checkInDesk,
            baggageBelt = m?.baggageBelt,
        ).let { point ->
            if (receivedAt == null) point else point.withAssignmentObservation(if (item.fromAeroBoard) AirportAssignmentSource.AERODATABOX else AirportAssignmentSource.YANDEX, receivedAt)
        }
        val localOther = AviationRegistry.findAirport(
            iataCode = m?.airport?.iata,
            icaoCode = m?.airport?.icao,
            title = m?.airport?.shortName ?: m?.airport?.name,
        )
        val other = FlightEndpoint(
            iata = localOther?.iata ?: m?.airport?.iata?.takeIf(AviationRegistry::isValidIata),
            icao = m?.airport?.icao?.takeIf(AviationRegistry::isValidIcao) ?: localOther?.icao,
            airportName = localOther?.nameRu ?: m?.airport?.shortName ?: m?.airport?.name,
            city = localOther?.cityRu ?: m?.airport?.municipalityName,
            lat = m?.airport?.location?.lat ?: localOther?.lat,
            lon = m?.airport?.location?.lon ?: localOther?.lon,
            timeZoneId = localOther?.timeZoneId ?: m?.airport?.timeZone,
        )
        val departureTime = if (isDeparture) m?.scheduledTime?.local else item.oppositeScheduledTime
        val dep = if (isDeparture) here else other.copy(scheduled = departureTime)
        val date = dep.scheduledDate
        val arrivalDate = here.scheduledDate
        val airlineTitle = item.airline?.name ?: AviationRegistry.findAirline(item.airline?.iata ?: item.airline?.icao)?.nameRu
        val fromLive = item.fromAeroBoard || item.fromVariFlightBoard
        val raw = item.status?.takeIf { fromLive && it.isNotBlank() }
        val parsedStatus = when {
            raw == null -> null
            item.fromVariFlightBoard -> variFlightStatus(raw)
            else -> FlightStatus.fromAeroDataBox(raw)
        }
        val boardSource = when {
            item.fromVariFlightBoard -> "VariFlight"
            item.fromAeroBoard -> "AeroDataBox"
            else -> "Яндекс.Расписания (табло)"
        }
        return TrackedFlight(
            id = flightLegId(num, date ?: "board-${arrivalDate ?: "unknown"}", dep.airportKey(),
                (if (isDeparture) other else here).airportKey()),
            flightNumber = num,
            date = date,
            pendingArrivalLookup = !isDeparture && date == null,
            callsign = FlightIdentity.callsign(item.callSign, num),
            operationalCallsign = FlightIdentity.operational(item.callSign).takeIf { fromLive },
            airlineName = airlineTitle,
            status = parsedStatus,
            statusRaw = raw,
            statusSource = raw?.let { boardSource },
            statusUpdatedAt = raw?.let { receivedAt },
            departure = dep,
            arrival = if (isDeparture) other.copy(scheduled = item.oppositeScheduledTime) else here,
            aircraftReg = item.aircraft?.reg,
            aircraftModeS = item.aircraft?.modeS,
            aircraftModel = item.aircraft?.model,
            dataSource = boardSource,
            scheduleSource = boardSource,
            scheduleUpdatedAt = receivedAt ?: System.currentTimeMillis(),
            preferYandexSchedule = !fromLive,
            lastUpdated = System.currentTimeMillis(),
        )
    }

    /** Запрашивает полное плечо только при выборе строки табло. */
    suspend fun resolveBoardFlight(
        item: AdbFidsItemDto,
        airport: AirportMonitorState,
        isDeparture: Boolean,
    ): TrackedFlight? {
        val partial = fidsToTracked(item, airport, isDeparture) ?: return null
        val eventDay = (if (isDeparture) partial.departure else partial.arrival)?.scheduledDate ?: return null
        val day = LocalDate.parse(eventDay)
        val dates = if (isDeparture) listOf(day) else listOf(day, day.minusDays(1), day.minusDays(2))
        val uid = item.yandexThreadUid
        if (!uid.isNullOrBlank() && keys.yandex.isNotBlank()) {
            for (date in dates) {
                val fetched = call("Яндекс (маршрут рейса)") {
                    yandexApi.thread(keys.yandex, uid, date.toString())
                }
                val response = fetched.value
                if (partial.matchesFlightNumber(response?.number.orEmpty()) ||
                    partial.matchesFlightNumber(item.callSign.orEmpty())) {
                    val legs = response?.stops.orEmpty().zipWithNext().mapNotNull { (from, to) ->
                        if (from == null || to == null) return@mapNotNull null
                        val segment = YandexSegmentDto(
                            thread = YandexThreadDto(
                                number = response?.number,
                                vehicle = item.aircraft?.model ?: response?.vehicle,
                                carrier = item.airline?.name?.let { YandexCarrierDto(it) } ?: response?.carrier,
                            ),
                            from = from.station,
                            to = to.station,
                            departure = from.departure,
                            arrival = to.arrival,
                            departureTerminal = from.terminal,
                            arrivalTerminal = to.terminal,
                            receivedAt = fetched.receivedAt,
                        )
                        yandexToTracked(segment)
                    }
                    val matched = selectBoardFlight(legs, partial, isDeparture)
                    if (matched != null) return refreshSchedule(
                        mergeFresh(partial, matched).copy(id = matched.id, pendingArrivalLookup = false),
                        reusePublishedSchedule = true,
                    )
                }
            }
        }

        val providers = keys
        val lookupNumber = displayFlightNumber(partial.flightNumber).ifBlank { partial.flightNumber }
        for (date in dates) {
            val flightDay = date.toString()
            val aero = if (providers.rapidApi.isNotBlank()) findAeroFlights(lookupNumber, flightDay).value.orEmpty()
                else emptyList()
            val matched = selectBoardFlight(aero, partial, isDeparture)
            if (matched != null) return mergeFresh(partial, matched).copy(
                id = matched.id, pendingArrivalLookup = false,
            )
            if (providers.oagEnabled && providers.oagKey.isNotBlank()) {
                val routePair = partial.departure?.iata?.let { d -> partial.arrival?.iata?.let { a -> d to a } }
                val oag = findOagFlights(providers.oagKey, lookupNumber, flightDay, routePair).value.orEmpty()
                val oagMatch = selectBoardFlight(oag, partial, isDeparture)
                if (oagMatch != null) return mergeFresh(partial, oagMatch).copy(
                    id = oagMatch.id, pendingArrivalLookup = false,
                )
            }
        }
        return partial.takeIf {
            it.hasCompleteLeg && it.departure?.scheduledInstant != null && it.arrival?.scheduledInstant != null
        }
    }

    /** Рейс из Яндекс.Расписаний (если полный запрос по номеру не удался). */
    fun yandexToTracked(seg: YandexSegmentDto): TrackedFlight? {
        val rawNumber = seg.thread?.number.orEmpty()
        val num = flightNumberFromSearch(rawNumber).ifBlank {
            rawNumber.trim().uppercase().replace(" ", "").ifBlank { return null }
        }
        val fromIdentity = yandexAirportIdentity(seg.from) ?: return null
        val toIdentity = yandexAirportIdentity(seg.to) ?: return null
        val depAirport = fromIdentity.airport ?: return null
        val arrAirport = toIdentity.airport ?: return null
        val cleanFrom = depAirport.iata.takeIf(AviationRegistry::isValidIata) ?: return null
        val cleanTo = arrAirport.iata.takeIf(AviationRegistry::isValidIata) ?: return null
        val date = airportLocalDate(seg.departure, null, depAirport?.timeZoneId) ?: return null
        val now = seg.receivedAt ?: System.currentTimeMillis()
        return TrackedFlight(
            id = flightLegId(num, date, cleanFrom, cleanTo),
            flightNumber = num,
            date = date,
            callsign = FlightIdentity.callsign(null, num),
            airlineName = seg.thread?.carrier?.title ?: AviationRegistry.findAirline(num.take(2))?.nameRu,
            departure = FlightEndpoint(
                iata = cleanFrom,
                icao = depAirport?.icao,
                airportName = depAirport?.nameRu ?: seg.from?.title,
                city = depAirport?.cityRu,
                lat = depAirport?.lat,
                lon = depAirport?.lon,
                scheduled = seg.departure,
                timeZoneId = depAirport?.timeZoneId,
                terminal = seg.departureTerminal,
                airportIdentityEvidence = listOf(fromIdentity.evidence("Яндекс.Расписания")),
            ).withAssignmentObservation(AirportAssignmentSource.YANDEX, now),
            arrival = FlightEndpoint(
                iata = cleanTo,
                icao = arrAirport?.icao,
                airportName = arrAirport?.nameRu ?: seg.to?.title,
                city = arrAirport?.cityRu,
                lat = arrAirport?.lat,
                lon = arrAirport?.lon,
                scheduled = seg.arrival,
                timeZoneId = arrAirport?.timeZoneId,
                terminal = seg.arrivalTerminal,
                airportIdentityEvidence = listOf(toIdentity.evidence("Яндекс.Расписания")),
            ).withAssignmentObservation(AirportAssignmentSource.YANDEX, now),
            aircraftModel = seg.thread?.vehicle,
            dataSource = "Яндекс.Расписания",
            scheduleSource = "Яндекс.Расписания",
            preferYandexSchedule = true,
            status = null,
            lastUpdated = now,
            scheduleUpdatedAt = now,
            identityHistory = variFlightQueryNumber(rawNumber)?.let {
                listOf(FlightIdentity.resolve(it, source = "Yandex schedule").evidence)
            },
        ).withNormalizedFlightIdentity()
    }

    // ---------------- Обновление отслеживаемых рейсов ----------------

    var refreshNotice: String? = null
        private set

    /** Shared by UI and Worker. Manual refresh still obeys the persistent cooldown and source backoff. */
    private fun openSkyEnabled(): Boolean {
        val settings = keys
        return settings.openSkyLicenseConfirmed && settings.skyChannel != SkyChannel.INVALID
    }

    /** adsb.lol and adsb.fi need no key and no OpenSky licence, only the sky module. */
    private fun skyTrackingEnabled(): Boolean = AppModule.SKY in AppModules.current(appContext)

    private fun TrackedFlight.canLocate() = effectiveModeS != null ||
        aircraftReg?.let(::normalizeRegKey)?.matches(Regex("[A-Z0-9]{3,10}")) == true ||
        candidateSkyCallsigns().isNotEmpty()

    private fun scheduleAirborne(flights: List<TrackedFlight>) {
        if (!skyTrackingEnabled()) {
            OpenSkyPollWorker.cancel(appContext)
            return
        }
        val now = System.currentTimeMillis()
        val next = flights.filter { it.canLocate() }.mapNotNull {
            FlightPolling.nextSkyWake(it, readFlightPollState(it), now)
        }.minOrNull()
        if (next == null) {
            OpenSkyPollWorker.cancel(appContext)
            return
        }
        OpenSkyPollWorker.schedule(appContext, next.coerceAtLeast(now + 1000L))
    }

    internal suspend fun pollAirborne() = refreshMutex.withLock {
        if (!skyTrackingEnabled()) return@withLock
        val snapshot = getSavedFlights()
        val updated = snapshot.map { flight ->
            val now = System.currentTimeMillis()
            val state = readFlightPollState(flight)
            if (!flight.canLocate() || !FlightPolling.openSkyDue(flight, state, now, false)) return@map flight
            saveFlightPollState(flight, state.copy(openSkyAttemptedAt = now))
            locateAirborne(flight)
        }
        val saved = if (updated == snapshot) snapshot else mergeIntoSaved(snapshot, updated, detectChanges = false).first
        scheduleAirborne(saved)
    }

    private suspend fun lookupViaAdsbLol(
        flight: TrackedFlight,
        knownHex: String?,
        aircraftLookup: Boolean,
        now: Long,
    ): TrackedFlight? {
        val blocked = mutableSetOf<Boolean>()
        var limited = false
        var success = false
        var receiver: SkyFix? = null
        var unverified: SkyFix? = null
        val queries = flight.skyQueries(knownHex)
        val misses = (flight.skyAttempt?.misses ?: 0).coerceAtLeast(0)
        val hexQ = queries.firstOrNull { it.kind == "hex" }
        val regQ = queries.firstOrNull { it.kind == "reg" }
        val csQs = queries.filter { it.kind == "callsign" }
        val enabledProviders = listOf(true, false).filter { (if (it) Feed.FI else Feed.ADSB).enabled }
        val plan: List<Pair<SkyQuery, List<Boolean>>> = when {
            enabledProviders.isEmpty() || queries.isEmpty() -> emptyList()
            flight.hasManualTracker -> queries.map { it to enabledProviders }
            misses == 0 -> buildList {
                val capped = buildList {
                    add(queries.first())
                    var csCount = if (queries.first().kind == "callsign") 1 else 0
                    for (q in queries.drop(1)) {
                        if (q.kind == "callsign") {
                            if (csCount >= 2) continue
                            csCount++
                        }
                        add(q)
                        if (size >= 4) break
                    }
                }
                capped.forEachIndexed { idx, q ->
                    add(q to if (idx == 0) enabledProviders else listOf(enabledProviders.first()))
                }
            }
            hexQ != null -> if (misses == 1) {
                listOf(hexQ to enabledProviders)
            } else {
                val pick = listOf(enabledProviders[misses % enabledProviders.size])
                buildList {
                    add(hexQ to pick)
                    if (misses % 4 == 0 && csQs.isNotEmpty()) add(csQs.first() to pick)
                }
            }
            regQ != null -> if (misses == 1) {
                listOf(regQ to enabledProviders)
            } else {
                val pick = listOf(enabledProviders[misses % enabledProviders.size])
                listOf((if (misses % 3 == 0 && csQs.isNotEmpty()) csQs.first() else regQ) to pick)
            }
            else -> {
                val pick = listOf(enabledProviders[misses % enabledProviders.size])
                buildList {
                    csQs.firstOrNull()?.let { add(it to pick) }
                    if (misses % 3 == 0 && csQs.size > 1) add(csQs[1] to pick)
                }
            }
        }
        for ((q, stepProviders) in plan) {
            val allowFallback = stepProviders.size == 1 && enabledProviders.size > 1
            val candidates = if (allowFallback) stepProviders + enabledProviders.filter { it !in stepProviders } else stepProviders
            var attemptedOk = false
            for (fi in candidates) {
                if (allowFallback && attemptedOk) break
                if (fi in blocked || !(if (fi) Feed.FI else Feed.ADSB).enabled) continue
                val name = if (fi) "adsb.fi" else "adsb.lol"
                val result = call("$name (${q.kind})") {
                    when (q.kind) {
                        "hex" -> if (fi) adsbFiApi.byHex(q.value) else adsbLolApi.byHex(q.value)
                        "reg" -> if (fi) adsbFiApi.byRegistration(q.value) else adsbLolApi.byRegistration(q.value)
                        else -> if (fi) adsbFiApi.byCallsign(q.value) else adsbLolApi.byCallsign(q.value)
                    }
                }
                val data = result.value
                if (result.error != null || data == null) {
                    if (result.statusCode == 429) limited = true
                    blocked.add(fi)
                    continue
                }
                success = true
                attemptedOk = true
                val fix = flight.selectSkyFix(q, data, fi, System.currentTimeMillis()) ?: continue
                if (fix.point.receiverArea) {
                    if (fix.point.fetchedAt > (receiver?.point?.fetchedAt ?: 0)) receiver = fix
                    continue
                }
                if (aircraftLookup && !flight.hasManualTracker && q.kind != "callsign") {
                    unverified = fix
                    continue
                }
                val changed = flight.aircraftModeS.openSkyHex()?.let { it != fix.hex } == true
                val assigned = flight.copy(
                    aircraftModeS = fix.hex,
                    aircraftReg = fix.row.r?.trim()?.takeIf(String::isNotBlank) ?: flight.aircraftReg.takeUnless { changed },
                    aircraftModel = flight.aircraftModel.takeUnless { changed } ?: fix.row.desc ?: fix.row.t,
                    skyPath = flight.skyPath.takeUnless { changed },
                    lastOpenSky = flight.lastOpenSky.takeUnless { changed },
                    live = flight.live.takeUnless { changed },
                )
                return assigned.copy(
                    live = preferredPosition(assigned.live, fix.point, System.currentTimeMillis()),
                    skyPath = assigned.appendSample(fix.point),
                    skyAttempt = SkyAttempt(now, "ok", fix.hex),
                    skyRetryAt = null,
                )
            }
        }
        // Aircraft-only information is useful in the detail sheet, never in a track.
        (unverified ?: receiver)?.let {
            return flight.copy(skyAttempt = SkyAttempt(now, "unverified", it.hex, it.point))
        }
        if (success || blocked.isEmpty()) return null
        return flight.copy(skyAttempt = SkyAttempt(now, if (limited) "quota" else "network", knownHex))
    }

    private suspend fun locateAirborne(
        flight: TrackedFlight,
        aircraftLookup: Boolean = false,
        paidLookup: Boolean = false,
    ): TrackedFlight {
        if (!skyTrackingEnabled()) return flight
        val time = System.currentTimeMillis()
        val hex = flight.effectiveModeS ?: lookupTrackingHex(flight, paidLookup)
        var openSkyReason: String? = null
        var openSkyPoint: LiveTelemetry? = null
        val previous = flight.skyAttempt
        var openSkyAt = previous?.openSkyAt ?: 0L
        // Extra acquisition and recovery attempts only use the public ADS-B APIs.
        val skyDue = openSkyAt <= 0 || time < openSkyAt ||
            time - openSkyAt >= FlightPolling.openSkyIntervalMillis(flight, time)
        if (openSkyEnabled() && hex != null && (skyDue || paidLookup)) {
            openSkyAt = time
            val current = flight.copy(aircraftModeS = hex)
            val response = fetchOpenSkyState(current, aircraftLookup)
            val state = response?.value
            val observation = state?.aircraftObservation(hex, System.currentTimeMillis())
            val manual = flight.manualModeS.openSkyHex()
            val manualCs = cleanManualCallsign(flight.manualCallsign)
            openSkyReason = when {
                response == null -> "network"
                response.diagnostic == "wrongHex" -> "wrongHex"
                state == null -> if (response.statusCode == 403) "forbidden" else skyError(response.statusCode)
                state.icao24.openSkyHex() != hex -> "wrongHex"
                state.observedAt == null || System.currentTimeMillis() / 1000 - state.observedAt !in 0..120 -> "stale"
                observation == null || !current.plausibleFix(observation) -> "invalid"
                manual != null -> null
                manualCs != null -> if (cleanManualCallsign(state.callsign) == manualCs) null else "callsign"
                aircraftLookup || state.callsign.isNullOrBlank() && !current.continuousFix(observation) -> "unverified"
                !current.acceptsSkyCallsign(state.callsign) -> "callsign"
                else -> null
            }
            if (openSkyReason == null && observation != null) {
                return current.copy(
                    live = preferredPosition(current.live, observation, System.currentTimeMillis()),
                    skyPath = current.appendSample(observation),
                    lastOpenSky = observation,
                    skyRetryAt = null,
                    skyAttempt = SkyAttempt(time, "ok", hex, openSkyAt = openSkyAt,
                        recovered = previous != null && previous.misses > 0 && flight.live != null),
                )
            }
            if (openSkyReason in listOf("unverified", "callsign")) openSkyPoint = observation
        }
        val result = lookupViaAdsbLol(flight, hex, aircraftLookup, time) ?: flight.copy(
            skyAttempt = SkyAttempt(time, openSkyReason ?: "empty", hex, openSkyPoint),
        )
        val attempt = result.skyAttempt ?: return result
        val misses = if (attempt.result == "ok") 0 else ((previous?.misses ?: 0) + 1).coerceIn(1, 10)
        val updated = result.copy(skyAttempt = attempt.copy(misses = misses, openSkyAt = openSkyAt,
            recovered = misses == 0 && previous != null && previous.misses > 0 && flight.live != null))
        return updated.copy(skyRetryAt = if (misses == 0) null else time + FlightPolling.trackingInterval(updated, time))
    }

    suspend fun checkAssignedAircraft(id: String): List<TrackedFlight> = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val snapshot = getSavedFlights()
            val flight = snapshot.firstOrNull { it.id == id } ?: return@withLock snapshot
            val now = System.currentTimeMillis()
            if (!flight.canLocate() || flight.status?.isFinal == true ||
                flight.hasLandedAtDestination(now) ||
                (flight.skyAttempt?.let { now - it.time in 0 until 15_000L } == true && flight.manualModeS == null && flight.manualCallsign == null))
                return@withLock snapshot
            val airborne = flight.hasDeparted(now)
            if (airborne) {
                val poll = readFlightPollState(flight)
                saveFlightPollState(flight, poll.copy(openSkyAttemptedAt = now))
            }
            val update = locateAirborne(flight, aircraftLookup = !airborne, paidLookup = true)
            mergeIntoSaved(snapshot, listOf(update), detectChanges = false).first.also { scheduleAirborne(it) }
        }
    }

    /** Background polling without OpenSky skips the paid lookup: adsb.lol also searches by registration. */
    private suspend fun lookupTrackingHex(flight: TrackedFlight, paid: Boolean): String? {
        flight.effectiveModeS?.let { return it }

        val reg = flight.aircraftReg?.let(::normalizeRegKey)?.takeIf { it.matches(Regex("[A-Z0-9]{3,10}")) }
        if (paid && reg != null && keys.skyLinkKey.isNotBlank() && allocationCandidate(flight.aircraftReg) == null &&
            !hasSkyLinkClientStream(appContext, flight)) {
            lookupTrackingHex(flight, paid = false)?.let { return it }
            val registration = flight.aircraftReg?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-Z0-9-]{3,12}")) }
            if (registration != null) try {
                skyLinkApi.aircraft(keys.skyLinkKey, registration).body()?.let { data ->
                    skyLinkAircraftHex(data, registration)?.let { return it }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) { /* continue with the existing fallback */ }
        }
        if (paid && reg != null && keys.rapidApi.isNotBlank() && allocationCandidate(flight.aircraftReg) == null) {
            val quota = requestBudget.aeroDataBoxQuota(keys.rapidApi, System.currentTimeMillis())
            if (quota != ProviderQuota.LOW && quota != ProviderQuota.EXHAUSTED) {
                val aircraft = runCatching {
                    call("AeroDataBox (Aircraft)") { aeroApi.aircraft("reg", reg) }.value
                }.getOrNull()
                val hex = aircraft?.hexIcao.openSkyHex()?.takeIf { normalizeRegKey(aircraft?.reg.orEmpty()) == reg }
                if (hex != null) return hex
            }
        }

        if (reg == null) return null
        val numeric = allocationCandidate(flight.aircraftReg)
        val index = ensureOpenSkyDbIndex() ?: return numeric
        if (System.currentTimeMillis() - index.lastModified() !in 0L..TAR1090_MAX_AGE_MS) return numeric
        return runCatching { index.useLines { lines ->
            val matches = lines.filter { it.startsWith(reg + "\t") }.toList()
            if (matches.isEmpty()) numeric else uniqueRegistrationHex(matches.asSequence(), reg)
        } }.getOrNull()
    }

    suspend fun refreshSingleTracked(
        flightId: String,
        force: Boolean = true,
    ): Pair<List<TrackedFlight>, List<FlightChange>> = refreshTracked(force = force, targetFlightId = flightId)

    suspend fun refreshTracked(
        force: Boolean,
        targetFlightId: String? = null,
    ): Pair<List<TrackedFlight>, List<FlightChange>> =
        withContext(Dispatchers.IO) {
            val pending = mutableSetOf<String>()
            val (published, changes) = refreshTrackedLocked(force, pending, targetFlightId)
            scheduleAirborne(published)
            // Publish status and radar first. Weather must never block the radar lock.
            val work = published.filter { it.id in pending }
            if (work.isEmpty()) return@withContext published to changes
            val weather = work.map { enrichFlight(it) }.associateBy { it.id }
            val original = work.associateBy { it.id }
            val latest = updateFlights { saved ->
                saved.map { item ->
                    val before = original[item.id] ?: return@map item
                    val result = weather[item.id] ?: return@map item
                    if (item.departure != before.departure || item.arrival != before.arrival ||
                        item.aircraftReg != before.aircraftReg || item.aircraftModeS != before.aircraftModeS ||
                        item.depWeather != before.depWeather || item.arrWeather != before.arrWeather ||
                        item.lastUpdated != before.lastUpdated) return@map item
                    item.copy(departure = result.departure, arrival = result.arrival,
                        depWeather = result.depWeather, arrWeather = result.arrWeather,
                        arrivalOutlook = result.arrivalOutlook, outlookEta = result.outlookEta)
                }
            }
            latest to changes
        }

    private suspend fun refreshTrackedLocked(
        force: Boolean,
        pending: MutableSet<String>,
        targetFlightId: String? = null,
    ): Pair<List<TrackedFlight>, List<FlightChange>> {
        refreshMutex.withLock {
            val snapshot = getSavedFlights()
            var queried = false
            val targets = selectTrackedRefreshTargets(snapshot, targetFlightId)
            val targetIds = targets.mapTo(mutableSetOf()) { it.id }
            val nearest = Economy.nearestFlight(snapshot, System.currentTimeMillis())
            val refreshedTargets = statusRefreshOrder(targets, System.currentTimeMillis()).map { flight ->
                val now = System.currentTimeMillis()
                val quota = requestBudget.aeroDataBoxQuota(keys.rapidApi, now)
                val state = readFlightPollState(flight)
                val pollingQuota = if (keys.oagKey.isNotBlank() || quota == ProviderQuota.HIGH) ProviderQuota.UNKNOWN else quota
                val statusDue = FlightPolling.due(flight, state, now, force, pollingQuota)
                val scheduleDue = FlightPolling.scheduleDue(flight, state, now, force)
                val oagEarly = statusDue && !force && (keys.oagKey.isNotBlank() || keys.oagEnabled) &&
                    !isLiveWindow(flight) && FlightPolling.oagEarlyDue(flight, state, now)
                val stage = if (statusDue && !flight.isDemo && keys.skyLinkKey.isNotBlank() &&
                    (flight.status?.isFinal != true || flight.needsArrivalDetails(now))) {
                    val landed = flight.hasLandedAtDestination(now)
                    skyLinkStage(now, flight.departure?.expectedInstant?.toEpochMilli(),
                        if (landed) flight.landingAnchor(now) else flight.arrival?.expectedInstant?.toEpochMilli(),
                        landed || flight.hasDeparted(now), flight.departure?.displayGate, flight.arrival?.baggageBelt)
                } else null
                val trySkyLink = stage != null && stage !in state.skyLinkStages.orEmpty() && requestBudget.skyLinkAvailable(now) &&
                    !hasSkyLinkClientStream(appContext, flight)
                val skyLink = if (trySkyLink) skyLinkUpdate(flight) else null
                val stateAfterDue = state.copy(
                    skyLinkStages = if (trySkyLink) state.skyLinkStages.orEmpty() + requireNotNull(stage) else state.skyLinkStages,
                    oagAttemptedAt = if (oagEarly && skyLink == null) now else state.oagAttemptedAt,
                    attemptedAt = if (statusDue) now else state.attemptedAt,
                    scheduleAttemptedAt = if (scheduleDue) now else state.scheduleAttemptedAt,
                )
                if (stateAfterDue != state) {
                    queried = true
                    saveFlightPollState(flight, stateAfterDue)
                }
                val fetched = skyLink ?: if (statusDue || scheduleDue) refreshSchedule(
                    flight, trackedRefresh = true, manual = force, refreshStatus = true, oagEarly = oagEarly,
                    nearest = flight.id == nearest,
                ) else flight.copy(live = freshLive(flight))
                val refreshed = if (flight.hasLandedAtDestination(now)) fetched.copy(
                    status = flight.status, statusRaw = flight.statusRaw, statusUpdatedAt = flight.statusUpdatedAt,
                    arrivalAnchor = flight.arrivalAnchor ?: flight.landingAnchor(now),
                    takeoffUtc = flight.takeoffUtc ?: fetched.takeoffUtc,
                    touchdownUtc = flight.touchdownUtc ?: fetched.touchdownUtc,
                    live = null
                ) else fetched
                val primaryUpdated = fetched !== flight &&
                    fetched.hasRecognizedStatus &&
                    fetched.statusIssue == null &&
                    (fetched.statusUpdatedAt ?: 0L) >= now
                // VariFlight Universal MCP participates in the regular status enrichment chain
                // (never on radar-only ticks; avoids double paid calls when primary already filled active-window fields).
                val (candidateBeforeCross, pollStateAfterMcp) = if (skyLink == null && statusDue && keys.variFlightMcpDirect != null) {
                    supplementVariFlightMcp(refreshed, now, stateAfterDue, force = force, primaryUpdated = primaryUpdated)
                } else refreshed to stateAfterDue
                val newConflictSource = candidateBeforeCross.statusConflictSource?.takeIf {
                    candidateBeforeCross.statusConflictAt != null &&
                        candidateBeforeCross.statusConflictAt != flight.statusConflictAt
                }
                val (candidate, pollState) = if (newConflictSource != null) {
                    crossCheckStatusConflict(candidateBeforeCross, newConflictSource, now, pollStateAfterMcp)
                } else candidateBeforeCross to pollStateAfterMcp
                if (pollState != stateAfterDue) {
                    queried = true
                    saveFlightPollState(flight, pollState)
                }
                // The same response can establish both departure and the aircraft assignment.
                val checkAt = System.currentTimeMillis()
                val ready = skyTrackingEnabled() && candidate.canLocate()
                val skyState = pollState.forSkyTransition(flight, candidate, checkAt)
                val openSkyDue = ready && FlightPolling.openSkyDue(candidate, skyState, checkAt, force)
                val nextState = if (openSkyDue) skyState.copy(openSkyAttemptedAt = checkAt) else skyState
                if (nextState != stateAfterDue) saveFlightPollState(flight, nextState)
                val updated = if (openSkyDue) {
                    queried = true
                    locateAirborne(candidate, paidLookup = force)
                } else candidate
                if (!statusDue && !scheduleDue && !openSkyDue) return@map updated
                if (updated.hasLandedAtDestination(now)) return@map updated.copy(live = null)
                if (FlightPolling.isDistant(updated, now)) updated.copy(live = null)
                else {
                    pending += updated.id
                    cachedAircraft(updated.copy(live = freshLive(updated)))
                }
            }
            val refreshedById = refreshedTargets.associateBy { it.id }
            val refreshed = snapshot.map { item -> if (item.id in targetIds) (refreshedById[item.id] ?: item) else item }
            refreshNotice = if (force && !queried && targets.isNotEmpty()) {
                tr("Показаны сохранённые данные. Интервал ручного обновления — 2 минуты. Опрос завершённых рейсов остановлен.", "Showing saved data. You can refresh manually every 2 minutes. Finished flights are no longer checked.")
            } else null
            val unchanged = refreshed.associateBy(TrackedFlight::id) == snapshot.associateBy(TrackedFlight::id)
            if (unchanged) {
                val hasArchiveCandidates = withContext(Dispatchers.IO) {
                    flightArchiveCandidates(snapshot, System.currentTimeMillis()).isNotEmpty()
                }
                if (!hasArchiveCandidates) return snapshot to emptyList()
            }
            return mergeIntoSaved(snapshot, refreshed, archiveCompleted = true)
        }
    }

    /**
     * When an incoming source tries to roll back an already confirmed flight stage, keep the confirmed stage
     * and trigger at most one bounded cross-check (cooldown 15 min) via free ADS-B radar and/or an independent source.
     */
    private suspend fun crossCheckStatusConflict(
        flight: TrackedFlight,
        conflictingSource: String,
        now: Long,
        pollState: FlightPollState,
    ): Pair<TrackedFlight, FlightPollState> {
        if (flight.isDemo) return flight to pollState
        if (pollState.conflictCrossCheckAt > 0L && now >= pollState.conflictCrossCheckAt &&
            now - pollState.conflictCrossCheckAt < CONFLICT_CROSS_CHECK_COOLDOWN_MS) {
            return flight to pollState
        }
        val nextState = pollState.copy(conflictCrossCheckAt = now)
        var verified = flight
        val settings = keys
        // 1. Free ADS-B radar confirmation (0 paid credits) when the flight may be airborne.
        if (!verified.hasLandedAtDestination(now) && skyTrackingEnabled() && verified.canLocate()) {
            verified = locateAirborne(verified, paidLookup = false)
        }
        // 2. At most one independent alternative status source (!= conflictingSource), respecting quotas & Play isolation.
        val conflictLower = conflictingSource.trim().lowercase()
        val dep = variFlightIata(verified.departure)
        val arr = variFlightIata(verified.arrival)
        val date = verified.date ?: verified.departure?.scheduledDate
        var altChecked = false
        if (!conflictLower.startsWith("oag") && (settings.oagKey.isNotBlank() || settings.oagEnabled)) {
            val oagResp = findOagStatus(verified, settings)
            val oagData = oagResp?.value
            val designator = OagDesignator.from(normalizeFlightNumber(verified.flightNumber))
            val match = if (oagData?.receivedAt != null && designator != null) {
                selectRefreshLeg(oagData.data.orEmpty().mapNotNull { it.toTrackedFlight(verified, designator, oagData.receivedAt) }, verified)
            } else null
            verified = verified.checked(if (settings.oagKey.isBlank()) "OAG · Docker" else "OAG", oagResp, oagData?.data?.size, match != null)
            if (match != null) verified = mergeFresh(verified, match)
            altChecked = true
        }
        val mcpCfg = settings.variFlightMcpDirect
        if (!altChecked && !Edition.play && !conflictLower.startsWith("variflight") &&
            Feed.VARIFLIGHT_MCP.enabled && mcpCfg != null &&
            dep != null && arr != null && date != null &&
            requestBudget.hasExternalBudget("variflight_mcp")) {
            val number = variFlightQueryNumber(verified)?.let(::variFlightProviderNumber)
            if (number != null) {
                val res = VariFlightDirectClient.lookupStatus(mcpCfg, number, date, dep, arr)
                recordVariFlightUsage(manual = false)
                res.value?.let { verified = it.applyTo(verified, sourceLabel = "VariFlight MCP") }
                altChecked = true
            }
        }
        if (!altChecked && conflictLower != SKY_LINK.lowercase() && settings.skyLinkKey.isNotBlank() &&
            requestBudget.skyLinkAvailable(now) && !hasSkyLinkClientStream(appContext, verified)) {
            skyLinkUpdate(verified)?.let { verified = it; altChecked = true }
        }
        if (!altChecked && conflictLower != "aerodatabox" && settings.rapidApi.isNotBlank() &&
            requestBudget.aeroDataBoxQuota(settings.rapidApi, now) != ProviderQuota.EXHAUSTED && date != null) {
            val num = normalizeFlightNumber(verified.flightNumber)
            val aeroRes = statusSources.findAeroFlights(num, date) { it.sameRoute(verified) }
            val match = selectRefreshLeg(aeroRes.value.orEmpty(), verified)
            verified = verified.checked("AeroDataBox", aeroRes, aeroRes.value?.size, match != null)
            if (match != null) verified = mergeFresh(verified, match.preserveUnknownStatusAsMissing())
        }
        Log.i(TAG_NET, "Status conflict cross-check ${flight.flightNumber}: blocked=$conflictingSource kept=${flight.status} verified=${verified.statusSource}/${verified.status}")
        return verified to nextState
    }

    private suspend fun supplementVariFlightMcp(
        flight: TrackedFlight,
        now: Long,
        pollState: FlightPollState,
        force: Boolean,
        primaryUpdated: Boolean = false,
    ): Pair<TrackedFlight, FlightPollState> {
        val mcpCfg = keys.variFlightMcpDirect ?: return flight to pollState
        if (!Feed.VARIFLIGHT_MCP.enabled || flight.isDemo || flight.status == FlightStatus.CANCELED) return flight to pollState
        if (flight.hasLandedAtDestination(now) && !flight.needsArrivalDetails(now)) return flight to pollState
        // Enforce user's configured VariFlight MCP monthly budget even on manual force refresh.
        if (!requestBudget.hasExternalBudget("variflight_mcp")) {
            return flight to pollState
        }
        val gaps = flightDataGaps(flight, now)
        if (!gaps.needsScheduleOrStatus && !flight.needsArrivalDetails(now)) return flight to pollState
        if (primaryUpdated && !gaps.needsGate && !gaps.needsAircraft && !gaps.needsBaggage) return flight to pollState
        if (!force && !isLiveWindow(flight) && !flight.needsArrivalDetails(now) && flight.hasRecognizedStatus) {
            return flight to pollState
        }
        val cooldownElapsed = pollState.variFlightAttemptedAt == 0L ||
            now < pollState.variFlightAttemptedAt ||
            now - pollState.variFlightAttemptedAt >= VARIFLIGHT_FOLLOW_UP_INTERVAL_MS
        if (!force && !cooldownElapsed) return flight to pollState
        val dep = variFlightIata(flight.departure) ?: return flight to pollState
        val arr = variFlightIata(flight.arrival) ?: return flight to pollState
        val number = variFlightQueryNumber(flight)?.let(::variFlightProviderNumber) ?: return flight to pollState
        val date = flight.date ?: flight.departure?.scheduledDate ?: return flight to pollState
        val res = VariFlightDirectClient.lookupStatus(mcpCfg, number, date, dep, arr)
        recordVariFlightUsage(manual = force)
        Log.i(TAG_NET, "VariFlight MCP enrich $number $dep->$arr code=${res.statusCode} ok=${res.value != null}")
        val nextState = pollState.copy(variFlightAttemptedAt = now)
        val obs = res.value ?: return flight to nextState
        return obs.applyTo(flight, sourceLabel = "VariFlight MCP") to nextState
    }

    private suspend fun supplementVariFlight(
        flight: TrackedFlight,
        now: Long,
        pollState: FlightPollState,
    ): Pair<TrackedFlight, FlightPollState> {
        val settings = keys
        val scheduled = flight.departure?.scheduledInstant?.epochSecond ?: return flight to pollState
        val phase = variFlightPhase(flight, pollState, now) ?: return flight to pollState
        val dep = variFlightIata(flight.departure) ?: return flight to pollState
        val arr = variFlightIata(flight.arrival) ?: return flight to pollState
        val number = variFlightQueryNumber(flight)?.let(::variFlightProviderNumber) ?: return flight to pollState
        val date = flight.date ?: flight.departure?.scheduledDate ?: return flight to pollState
        val directConfig = settings.variFlightDirect
        val config = settings.variFlightProxy
        if (directConfig == null && config == null) return flight to pollState
        val observation: VariFlightObservation?
        val statusCode: Int?
        if (directConfig != null) {
            val directRes = VariFlightDirectClient.lookupStatus(directConfig, number, date, dep, arr)
            recordVariFlightUsage(manual = false)
            observation = directRes.value
            statusCode = directRes.statusCode
        } else {
            val result = call("VariFlight") {
                openSkyApi(config!!).variFlight(config.authorization, number, date, dep, arr, scheduled, phase.wireValue)
            }
            recordVariFlightUsage(manual = false)
            observation = result.value
            statusCode = result.statusCode
        }
        val nextAttemptAt = now + VARIFLIGHT_FOLLOW_UP_INTERVAL_MS
        if (observation == null) {
            return flight to pollState.copy(
                variFlightAttemptedAt = now,
                variFlightNextAttemptAt = if (pollState.variFlightFollowUp) nextAttemptAt else pollState.variFlightNextAttemptAt,
            )
        }
        val updated = observation.applyTo(flight)
        val hasDeparted = updated.hasDeparted(now) || updated.status?.isFinal == true
        val followUp = !hasDeparted && (pollState.variFlightFollowUp ||
            (phase == VariFlightPhase.CONTROL && observation.hasMaterialChanges(flight)))
        return updated to pollState.copy(
            variFlightAttemptedAt = now,
            variFlightControlChecked = pollState.variFlightControlChecked || phase == VariFlightPhase.CONTROL,
            variFlightFollowUp = followUp,
            variFlightNextAttemptAt = if (followUp) nextAttemptAt else 0,
        )
    }

    suspend fun refreshRadarOnly(flightId: String): List<TrackedFlight> = withContext(Dispatchers.IO) {
        refreshRadarLocked(flightId)
    }

    /**
     * Agent-only one-tap cascade: checks OAG/AeroDataBox -> VariFlight (manual bypass for
     * pay-as-you-go non-expiring credits) -> ADSB.lol/OpenSky strictly for missing fields.
     */
    /** Records real VariFlight proxy calls (manual Boost vs automatic slots) for pay-as-you-go tracking. */
    private fun recordVariFlightUsage(manual: Boolean) {
        val total = prefs.getInt(KEY_VF_TOTAL, 0) + 1
        val manualTotal = prefs.getInt(KEY_VF_MANUAL, 0) + if (manual) 1 else 0
        prefs.edit {
            putInt(KEY_VF_TOTAL, total)
            putInt(KEY_VF_MANUAL, manualTotal)
            putLong(KEY_VF_LAST_AT, System.currentTimeMillis())
        }
    }

    fun variFlightUsage(): Pair<Int, Int> =
        prefs.getInt(KEY_VF_TOTAL, 0) to prefs.getInt(KEY_VF_MANUAL, 0)

    suspend fun boostFlightData(flightId: String): String = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val snapshot = getSavedFlights()
            val original = snapshot.firstOrNull { it.id == flightId }
                ?: return@withLock tr("Рейс не найден в активном списке.", "The flight isn't in the active list.")
            val now = System.currentTimeMillis()
            val gaps = flightDataGaps(original, now)
            if (!gaps.any) {
                return@withLock tr("Все ключевые данные уже свежие — платные запросы не тратились.", "All key data is already fresh, so no paid requests were used.")
            }
            val sourcesUsed = mutableListOf<String>()
            var current = original
            val settings = keys

            // Personal MCP is queried at most once in this manual cascade. Play keeps its primary provider.
            suspend fun tryMcp() {
                val dep = variFlightIata(current.departure) ?: return
                val arr = variFlightIata(current.arrival) ?: return
                val number = variFlightQueryNumber(current)?.let(::variFlightProviderNumber) ?: return
                val date = current.date ?: current.departure?.scheduledDate ?: return
                settings.variFlightMcpDirect?.let { mcpCfg ->
                    val mcpRes = VariFlightDirectClient.lookupStatus(mcpCfg, number, date, dep, arr)
                    recordVariFlightUsage(manual = true)
                    if (mcpRes.value != null) {
                        sourcesUsed += "VariFlight MCP"
                        current = mcpRes.value.applyTo(current, sourceLabel = "VariFlight MCP")
                    } else {
                        val err = mcpRes.statusCode?.let { "HTTP $it" } ?: tr("ошибка сети", "network error")
                        sourcesUsed += "VariFlight MCP ($err)"
                    }
                }
            }
            if (!Edition.play && gaps.needsScheduleOrStatus) tryMcp()
            if (settings.skyLinkKey.isNotBlank() && !hasSkyLinkClientStream(appContext, current) &&
                flightDataGaps(current, System.currentTimeMillis()).let { it.needsStatus || it.needsGate }) {
                skyLinkUpdate(current)?.let { current = it; sourcesUsed += SKY_LINK }
            }

            // 1. OAG / AeroDataBox (only when status, gate or aircraft is missing/stale)
            if (flightDataGaps(current, now = System.currentTimeMillis()).needsScheduleOrStatus && (settings.oagKey.isNotBlank() || settings.oagEnabled || settings.rapidApi.isNotBlank())) {
                val afterPrimary = refreshSchedule(current, trackedRefresh = true, manual = true, refreshStatus = true)
                if (afterPrimary != current) {
                    if (settings.oagKey.isNotBlank() || settings.oagEnabled) sourcesUsed += "OAG"
                    if (settings.rapidApi.isNotBlank()) sourcesUsed += "AeroDataBox"
                    current = afterPrimary
                }
            }

            // 2. VariFlight manual cascade (emergency enrichment): try Universal MCP first, then Aviation API / Docker proxy
            val afterPrimaryGaps = flightDataGaps(current, System.currentTimeMillis())
            if (afterPrimaryGaps.needsScheduleOrStatus) {
                val dep = variFlightIata(current.departure)
                val arr = variFlightIata(current.arrival)
                val number = variFlightQueryNumber(current)?.let(::variFlightProviderNumber)
                val date = current.date ?: current.departure?.scheduledDate
                if (dep != null && arr != null && number != null && date != null) {
                    if (Edition.play) tryMcp()
                    if (flightDataGaps(current, System.currentTimeMillis()).needsScheduleOrStatus) {
                        val apiCfg = settings.variFlightAviationDirect
                        val proxyCfg = settings.variFlightProxy
                        val scheduled = current.departure?.scheduledInstant?.epochSecond
                        if (apiCfg != null) {
                            val apiRes = VariFlightDirectClient.lookupStatus(apiCfg, number, date, dep, arr)
                            recordVariFlightUsage(manual = true)
                            if (apiRes.value != null) {
                                sourcesUsed += "VariFlight API"
                                current = apiRes.value.applyTo(current, sourceLabel = "VariFlight API")
                            } else {
                                val err = apiRes.statusCode?.let { "HTTP $it" } ?: tr("ошибка сети", "network error")
                                sourcesUsed += "VariFlight API ($err)"
                            }
                        } else if (proxyCfg != null && scheduled != null) {
                            val result = call("VariFlight") {
                                openSkyApi(proxyCfg).variFlight(
                                    proxyCfg.authorization, number, date, dep, arr, scheduled, VariFlightPhase.CONTROL.wireValue,
                                )
                            }
                            recordVariFlightUsage(manual = true)
                            if (result.value != null) {
                                sourcesUsed += "VariFlight"
                                current = result.value.applyTo(current, sourceLabel = "VariFlight").checked("VariFlight", result, result.providerDiagnostic?.parsedRows, true)
                            } else {
                                val err = result.statusCode?.let { "HTTP $it" } ?: tr("ошибка сети", "network error")
                                sourcesUsed += "VariFlight ($err)"
                            }
                        }
                    }
                }
            }

            // 3. Free/configured live position (ADSB.lol / ADSB.fi / OpenSky)
            if (flightDataGaps(current, System.currentTimeMillis()).needsLive && current.canLocate()) {
                current = locateAirborne(current, aircraftLookup = !current.hasDeparted(System.currentTimeMillis()), paidLookup = true)
                sourcesUsed += "ADS-B"
            }

            val filled = diffBoostFields(original, current)
            if (current != original) {
                mergeIntoSaved(snapshot, listOf(current), detectChanges = false)
            }
            BoostReport(sourcesUsed.distinct(), filled).summary()
        }
    }

    private suspend fun refreshRadarLocked(flightId: String): List<TrackedFlight> = refreshMutex.withLock {
        val snapshot = getSavedFlights()
        val refreshed = snapshot.map { flight ->
            if (flight.id != flightId) return@map flight
            val updated = if (isLiveWindow(flight)) refreshRadar(flight) else flight.copy(live = null)
            cachedAircraft(updated)
        }
        mergeIntoSaved(snapshot, refreshed, detectChanges = false).first
    }

    /** Metadata publishes independently from status polling and never holds the refresh lock. */
    suspend fun enrichAircraftDetails(
        flightId: String,
        onUpdate: (List<TrackedFlight>) -> Unit = {},
    ): List<TrackedFlight> {
        val original = getSavedFlights().firstOrNull { it.id == flightId } ?: return getSavedFlights()
        suspend fun publish(resolved: TrackedFlight) {
            val saved = updateFlights { current ->
                current.map { flight ->
                    if (flight.id != flightId || flight.hasLandedAtDestination() || !sameAircraftIdentity(flight, original)) flight
                    else flight.copy(
                        aircraftAgeText = resolved.aircraftAgeText?.takeIf(String::isNotBlank) ?: flight.aircraftAgeText,
                        aircraftMsn = resolved.aircraftMsn?.takeIf(String::isNotBlank) ?: flight.aircraftMsn,
                        aircraftModel = flight.aircraftModel?.takeIf(String::isNotBlank) ?: resolved.aircraftModel,
                        aircraftPhotoUrl = resolved.aircraftPhotoUrl ?: flight.aircraftPhotoUrl,
                        aircraftReferenceYear = resolved.aircraftReferenceYear ?: flight.aircraftReferenceYear,
                        aircraftFirstFlightDate = resolved.aircraftFirstFlightDate ?: flight.aircraftFirstFlightDate,
                        aircraftAgeSource = resolved.aircraftAgeSource ?: flight.aircraftAgeSource,
                        aircraftMetadataUpdatedAt = resolved.aircraftMetadataUpdatedAt ?: flight.aircraftMetadataUpdatedAt,
                    )
                }
            }
            onUpdate(saved)
        }
        if (needsAircraftDetails(original)) publish(enrichAircraft(original, allowAdsb = true, onUpdate = ::publish))
        return getSavedFlights()
    }

    suspend fun notifyKnownAircraft() = withContext(Dispatchers.IO) {
        aircraftNoticeMutex.withLock {
            val now = System.currentTimeMillis()
            for (flight in getSavedFlights()) {
                if (flight.isDemo || flight.hasLandedAtDestination(now)) continue
                val notice = SkyGuardNotifications.aircraftAssignment(flight, appContext) ?: continue
                val registration = normalizeRegKey(flight.aircraftReg.orEmpty())
                val key = "notified_aircraft_${flight.id}"
                val sent = prefs.getStringSet(key, emptySet()).orEmpty()
                if (registration !in sent && SkyGuardNotifications.postAircraftAssignment(appContext, notice)) {
                    prefs.edit { putStringSet(key, sent + registration) }
                }
            }
        }
    }

    private fun freshLive(flight: TrackedFlight): LiveTelemetry? =
        flight.currentPosition(System.currentTimeMillis())

    private fun readFlightPollState(flight: TrackedFlight): FlightPollState {
        val key = "poll_${FlightPolling.key(flight)}"
        val legacyKey = "poll_${FlightPolling.legacyKey(flight)}"
        val current = prefs.getString(key, null)
        val legacy = if (current == null && key != legacyKey) prefs.getString(legacyKey, null) else null
        if (legacy != null) {
            prefs.edit {
                putString(key, legacy)
                remove(legacyKey)
            }
        }
        val json = current ?: legacy
        return json?.let { runCatching { gson.fromJson(it, FlightPollState::class.java) }.getOrNull() }
            ?: FlightPollState()
    }

    private fun saveFlightPollState(flight: TrackedFlight, state: FlightPollState) {
        prefs.edit { putString("poll_${FlightPolling.key(flight)}", gson.toJson(state)) }
    }

    suspend fun routeRecoveryCandidates(
        flight: TrackedFlight,
        allowAeroDataBox: () -> Boolean = { true },
    ): List<TrackedFlight> = withContext(Dispatchers.IO) {
        if (flight.hasCompleteLeg) return@withContext emptyList()
        val number = normalizeFlightNumber(flight.flightNumber)
        val departureDay = flight.date?.takeUnless { flight.pendingArrivalLookup == true }
            ?: dateOf(flight.departure?.scheduled)
        val arrivalDay = dateOf(flight.arrival?.scheduled)?.let(LocalDate::parse)
        val dates = departureDay?.let(::listOf)
            ?: arrivalDay?.let { day -> (0L..2).map { day.minusDays(it).toString() } }
            ?: return@withContext emptyList()

        val candidates = mutableListOf<TrackedFlight>()
        candidates += (getSavedFlights() + getArchivedFlights()).filter { it.canComplete(flight) }
        val from = flight.departure.airportKey()?.takeIf(AviationRegistry::isValidIata)
        val to = flight.arrival.airportKey()?.takeIf(AviationRegistry::isValidIata)
        for (day in dates) {
            if (candidates.any { it.date == day && it.canComplete(flight) }) continue
            if (keys.oagKey.isNotBlank()) {
                candidates += findOagFlights(keys.oagKey, number, day).value.orEmpty().filter { it.canComplete(flight) }
            }
            // With only an arrival date there are up to three possible days. Do not spend three status calls guessing.
            if (day == departureDay && keys.skyLinkKey.isNotBlank() && candidates.none { it.canComplete(flight) } &&
                !hasSkyLinkClientStream(appContext, flight)) {
                val route = if (from != null && to != null) from to to else null
                candidates += findSkyLink(keys.skyLinkKey, number, day, route).value.orEmpty().filter { it.canComplete(flight) }
            }
            if (keys.rapidApi.isNotBlank() && allowAeroDataBox() &&
                candidates.none { it.date == day && it.canComplete(flight) }
            ) {
                candidates += findAeroFlights(number, day, allowNetwork = allowAeroDataBox).value.orEmpty()
            }
        }
        candidates.filter { it.canComplete(flight) }.distinctBy { it.legKey }
    }

    suspend fun restoreFlightLeg(id: String, chosen: TrackedFlight): List<TrackedFlight> = updateFlights { list ->
        val original = list.firstOrNull { it.id == id }?.takeIf(chosen::canComplete) ?: return@updateFlights list
        val existing = list.firstOrNull { it.id != id && it.legKey == chosen.legKey }
        val corrected = (existing ?: mergeFresh(original, chosen)).copy(
            id = original.id,
            date = chosen.date,
            pendingArrivalLookup = false,
            isPinnedForWidget = original.isPinnedForWidget || existing?.isPinnedForWidget == true,
            history = existing?.history,
        )
        list.filterNot { it.id == existing?.id }.map { if (it.id == id) corrected else it }
    }

    suspend fun prepareScheduledFlight(flight: TrackedFlight): TrackedFlight =
        refreshSchedule(flight, reusePublishedSchedule = flight.preferYandexSchedule == true)

    private val pendingStatus = PendingRequests<Fetch<OagFlightResponse>?>()

    private suspend fun findOagStatus(flight: TrackedFlight, settings: ApiKeys): Fetch<OagFlightResponse>? =
        pendingStatus.get(listOf(flight.flightNumber, flight.date, flight.departure?.iata, flight.arrival?.iata,
            settings.oagKey.isNotBlank(), settings.openSkyProxyUrl).joinToString("|")) {
            requestOagStatus(flight, settings)
        }

    private suspend fun requestOagStatus(flight: TrackedFlight, settings: ApiKeys): Fetch<OagFlightResponse>? {
        val designator = OagDesignator.from(flight.flightNumber) ?: return null
        val date = flight.date ?: return null
        val departure = flight.departure?.iata?.takeIf(AviationRegistry::isValidIata) ?: return null
        val arrival = flight.arrival?.iata?.takeIf(AviationRegistry::isValidIata) ?: return null
        if (settings.oagKey.isNotBlank()) {
            return statusSources.askOag(settings.oagKey, designator, date, departure, arrival)
        }
        val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken) ?: return null
        return call(OAG_SOURCE) {
            openSkyApi(config).oagStatus(config.authorization, designator.carrier, designator.number, date, departure, arrival)
        }
    }

    private suspend fun refreshSchedule(
        flight: TrackedFlight,
        reusePublishedSchedule: Boolean = false,
        trackedRefresh: Boolean = false,
        manual: Boolean = false,
        refreshStatus: Boolean = true,
        oagEarly: Boolean = false,
        nearest: Boolean = true,
    ): TrackedFlight {
        if (flight.isDemo) return flight
        if ((flight.hasLandedAtDestination() && !flight.needsArrivalDetails(System.currentTimeMillis())) || flight.status == FlightStatus.CANCELED) return flight
        val now = System.currentTimeMillis()
        val keys = keys
        val aeroStamp = "adb_auto_" + FlightPolling.key(flight)
        val automatic = trackedRefresh && !manual
        val aeroDue = !automatic || aeroStatusDue(flight, now, prefs.getLong(aeroStamp, 0L))
        val allowAeroDataBox = {
            val quota = requestBudget.aeroDataBoxQuota(keys.rapidApi, System.currentTimeMillis())
            !trackedRefresh || (if (manual) quota != ProviderQuota.EXHAUSTED else aeroDue && quota.allowsAutomaticStatus(flight, now) &&
                (nearest || !Economy.on || !Economy.inReserve(requestBudget.aeroDataBoxObservation(keys.rapidApi))))
        }
        if (!flight.hasCompleteLeg) {
            val match = routeRecoveryCandidates(flight, allowAeroDataBox).singleOrNull() ?: return flight
            return mergeFresh(flight, match.preserveUnknownStatusAsMissing()).copy(pendingArrivalLookup = false)
        }
        var original = flight
        val date = flight.date ?: return flight
        val number = normalizeFlightNumber(original.flightNumber).ifBlank { return original }
        val preferYandex = original.preferYandexSchedule ?: original.dataSource.orEmpty().startsWith("Яндекс")
        val reuseSchedule = reusePublishedSchedule || hasRecentPublishedSchedule(original, now)
        if (preferYandex && !reuseSchedule && keys.yandex.isNotBlank()) {
            val from = flight.departure?.iata
            val to = flight.arrival?.iata
            if (from != null && to != null && AviationRegistry.isValidIata(from) && AviationRegistry.isValidIata(to)) {
                val answer = findYandexFlights(number, date, from to to)
                val published = answer.value.orEmpty().singleOrNull()
                original = original.checked("Яндекс", answer, answer.value?.size, published != null)
                if (published != null) original = mergeFresh(original, published.copy(preferYandexSchedule = true))
            }
        }
        val oagEligible = refreshStatus && (keys.oagKey.isNotBlank() || keys.oagEnabled) && (manual || oagEarly || original.needsArrivalDetails(now) || isLiveWindow(original))
        if (!aeroDue && !oagEligible) return original
        return statusSources.refresh(
            onAeroAttempt = { prefs.edit { putLong(aeroStamp, now) } },
            flight = original, number = number, date = date, now = now,
            oagChannel = if (keys.oagKey.isBlank()) "OAG · Docker" else "OAG",
            oagConfigured = keys.oagKey.isNotBlank() || keys.oagEnabled,
            aeroConfigured = keys.rapidApi.isNotBlank(),
            refreshStatus = refreshStatus, preferYandex = preferYandex, reuseSchedule = reuseSchedule,
            askOag = if (oagEligible) { { findOagStatus(it, keys) } } else null,
            allowAero = allowAeroDataBox,
            pausedUntil = {
                listOfNotNull(
                    requestBudget.statusPause(keys.rapidApi, keys.oagKey, now),
                    if (keys.oagEnabled && keys.oagKey.isBlank()) requestBudget.proxyPause("oag_status") else null
                ).minOrNull()
            },
        )
    }

    private suspend fun directSkyState(settings: ApiKeys, hex: String): Fetch<OpenSkyProxyState> {
        val address = hex.openSkyHex() ?: return Fetch(null, statusCode = 400)
        var token: String? = null
        if (settings.skyChannel == SkyChannel.PERSONAL) {
            val auth = authorizeOpenSky(settings)
            token = auth.value ?: return Fetch(null, auth.error, auth.statusCode)
        } else if (settings.skyChannel != SkyChannel.PUBLIC) return Fetch(null, statusCode = 400)
        var response = call(OPEN_SKY_SOURCE) { openSkyPersonal.states(token, address) }
        if (response.statusCode == 401 && token != null) {
            OpenSkyPersonalSession.invalidate(token)
            val auth = authorizeOpenSky(settings)
            val replacement = auth.value ?: return Fetch(null, auth.error, auth.statusCode)
            response = call(OPEN_SKY_SOURCE) { openSkyPersonal.states(replacement, address) }
        }
        val state = response.value?.stateFor(address)
        return Fetch(state, response.error, response.statusCode, response.receivedAt,
            diagnostic = "wrongHex".takeIf { state == null && !response.value?.states.isNullOrEmpty() })
    }

    private val pendingStates = PendingRequests<Fetch<OpenSkyProxyState>?>()

    private suspend fun fetchOpenSkyState(flight: TrackedFlight, aircraftLookup: Boolean): Fetch<OpenSkyProxyState>? {
        val now = System.currentTimeMillis()
        if (!aircraftLookup && FlightPolling.nextOpenSky(flight, FlightPollState(), now) == null) return null
        val settings = keys
        if (!settings.openSkyLicenseConfirmed) return null
        val hex = flight.effectiveModeS ?: return null
        val key = listOf(settings.skyChannel, settings.openSkyClientId, settings.openSkyProxyUrl, hex).joinToString("|")
        return pendingStates.get(key) {
            if (settings.skyChannel != SkyChannel.PROXY) return@get directSkyState(settings, hex)
            val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken) ?: return@get null
            call(OPEN_SKY_SOURCE) { openSkyApi(config).state(config.authorization, hex) }
        }
    }

    private suspend fun refreshRadar(flight: TrackedFlight): TrackedFlight {
        val now = System.currentTimeMillis()
        if (!flight.canLocate()) return flight.copy(live = freshLive(flight))
        val poll = readFlightPollState(flight)
        if (!FlightPolling.openSkyDue(flight, poll, now, false)) return flight
        saveFlightPollState(flight, poll.copy(openSkyAttemptedAt = now))
        return locateAirborne(flight)
    }

    private fun isLiveWindow(f: TrackedFlight): Boolean {
        if (f.status?.isFinal == true || f.hasLandedAtDestination()) return false
        val departure = f.departure
        val arrival = f.arrival
        val start = departure?.bestInstant?.toEpochMilli()
        val end = arrival?.expectedInstant?.toEpochMilli()
        val now = System.currentTimeMillis()
        val earliest = (start ?: end?.minus(TimeUnit.HOURS.toMillis(12))) ?: return false
        val latest = end?.takeIf { it >= earliest } ?: earliest + TimeUnit.HOURS.toMillis(10)
        return now in (earliest - TimeUnit.HOURS.toMillis(2))..(latest + TimeUnit.HOURS.toMillis(2))
    }

    private fun radarCallsign(f: TrackedFlight): String? = FlightIdentity.callsign(
        f.operationalCallsign ?: f.callsign,
        FlightIdentity.withCarrier(f.flightNumber, f.operatingCarrierIata) ?: f.flightNumber,
    )

    internal suspend fun loadPhoto(original: TrackedFlight, refresh: Boolean): List<TrackedFlight> =
        withContext(Dispatchers.IO) {
            val result = photos.resolve(original, refresh)
            updateFlights { flights ->
                flights.map { item ->
                    if (original.id != item.id || item.hasLandedAtDestination() ||
                        !sameAircraftIdentity(original, item) || original.aircraftModeS.openSkyHex() != item.aircraftModeS.openSkyHex() ||
                        original.aircraftReg?.let(::normalizeRegKey) != item.aircraftReg?.let(::normalizeRegKey)) item
                    else item.copy(aircraftPicture = result.picture, photoIssue = result.issue)
                }
            }
        }

    data class AircraftMeta(
        val ageLabel: String? = null,
        val msn: String? = null,
        val model: String? = null,
        val referenceYear: Int? = null,
        val sourceUrl: String? = null,
        val checkedAt: Long? = null,
        val firstFlightDate: String? = null,
    ) {
        val resolvedAge: String? get() = ageFromFirstFlight(firstFlightDate) ?: ageFromYear(referenceYear) ?: ageLabel?.takeIf(String::isNotBlank)

        /** A partial answer cannot erase earlier fields or terminate the source chain. */
        fun supplementedBy(other: AircraftMeta?): AircraftMeta {
            if (other == null) return this
            if (!msn.isNullOrBlank() && !other.msn.isNullOrBlank() && !msn.equals(other.msn, true)) return this
            val ageOwner = if (resolvedAge != null) this else other
            return copy(
                ageLabel = ageOwner.resolvedAge,
                referenceYear = ageOwner.referenceYear,
                firstFlightDate = ageOwner.firstFlightDate,
                sourceUrl = ageOwner.sourceUrl,
                checkedAt = ageOwner.checkedAt,
                msn = msn?.takeIf(String::isNotBlank) ?: other.msn?.takeIf(String::isNotBlank),
                model = model?.takeIf(String::isNotBlank) ?: other.model?.takeIf(String::isNotBlank),
            )
        }
    }

    private fun cacheAircraftMeta(key: String, meta: AircraftMeta) {
        if (meta.ageLabel.isNullOrBlank() && meta.msn.isNullOrBlank() && meta.model.isNullOrBlank()) return
        val normalizedKey = normalizeRegKey(key)
        val combined = meta.supplementedBy(readCachedAircraftMeta(key))
        prefs.edit {
            putString("aircraft_meta_v2_$normalizedKey", gson.toJson(combined))
        }
    }

    private fun readCachedAircraftMeta(key: String): AircraftMeta? {
        (prefs.getString("aircraft_meta_v2_${normalizeRegKey(key)}", null)
            ?: prefs.getString("aircraft_meta_v2_$key", null))?.let { json ->
            runCatching { gson.fromJson(json, AircraftMeta::class.java) }.getOrNull()
                ?.takeIf { !it.sourceUrl.isNullOrBlank() }?.let { return it }
        }
        return null
    }

    private suspend fun throttleAeroDataBox() {
        aeroMutex.withLock {
            val now = System.currentTimeMillis()
            val waitMs = 1100L - (now - lastAeroRequestAt)
            if (waitMs > 0) delay(waitMs)
            lastAeroRequestAt = System.currentTimeMillis()
        }
    }

    private suspend fun enrichAircraft(
        f: TrackedFlight,
        allowAdsb: Boolean = false,
        onUpdate: suspend (TrackedFlight) -> Unit = {},
    ): TrackedFlight = coroutineScope {
        val registration = f.aircraftReg?.trim()?.uppercase()?.takeIf(String::isNotBlank)
        val modeS = f.aircraftModeS?.trim()?.lowercase()?.takeIf(String::isNotBlank)
        if (registration == null && modeS == null) return@coroutineScope f
        val metadata = async {
            aircraftMetaMutex.withLock {
                val identity = registration?.let(::normalizeRegKey) ?: modeS.orEmpty()
                val cached = localAircraftMeta(f).supplementedBy(readAircraftCache(registration, modeS))
                onUpdate(applyAircraftMeta(f, cached))
                val attemptKey = "aircraft_meta_attempt_v4_$identity"
                val now = System.currentTimeMillis()
                val attemptedAt = prefs.getLong(attemptKey, 0)
                if (cached.resolvedAge != null || f.ageLabel != null) return@withLock cached
                if (attemptedAt > 0 && now - attemptedAt in 0 until 15 * 60_000L) return@withLock cached
                prefs.edit { putLong(attemptKey, now) }
                fetchAircraftMeta(registration, modeS, cached, allowAdsb) { meta -> onUpdate(applyAircraftMeta(f, meta)) }
            }
        }
        applyAircraftMeta(f, metadata.await())
    }

    suspend fun getAirportWeatherSummary(code: String?, title: String? = null): AirportWeatherSummary? {
        val ap = AviationRegistry.findAirport(code, title) ?: return null
        val iata = ap.iata
        val status = runCatching { fetchAirportsStatus(onlyIata = iata).firstOrNull() }.getOrNull() ?: return null
        return AirportWeatherSummary(
            iata = iata,
            tempC = status.temperatureC,
            temperatureFromMetar = status.temperatureFromMetar,
            weatherGlyph = status.weatherGlyph,
            weatherDescription = status.forecastSummary ?: status.phenomenaRu,
            severity = status.weatherSeverity,
            windMs = status.windMs,
            gustMs = status.gustMs,
            reportedAt = status.metarObservedAt,
            precipitation = Regex("""(?:^|\s)[+-]?(?:SH|FZ|TS)?(SN|RA)(?:\s|$)""").find(status.metarRaw.orEmpty())?.groupValues?.get(1),
            visibilityMeters = status.visibilityMeters,
            phenomenaRu = status.phenomenaRu,
            metarReading = status.metarReading,
            forecastReading = status.forecastReading,
        )
    }

    private fun readAircraftCache(reg: String?, modeS: String?): AircraftMeta =
        listOfNotNull(reg, modeS).mapNotNull(::readCachedAircraftMeta)
            .fold(AircraftMeta()) { acc, next -> acc.supplementedBy(next) }

    private suspend fun localAircraftMeta(flight: TrackedFlight): AircraftMeta = withContext(Dispatchers.IO) {
        AircraftFleetRegistry.find(flight.aircraftReg)?.let { row ->
            return@withContext AircraftMeta(ageLabel = row.ageLabel, msn = row.msn, model = row.model,
                referenceYear = row.firstFlightYear, sourceUrl = row.sourceUrl, firstFlightDate = row.firstFlightDate)
        }
        val match = runCatching { FaaAircraftRegistry.find(appContext, flight.aircraftReg,
            flight.aircraftModeS, flight.aircraftModel, flight.aircraftMsn) }.getOrNull()
        if (match == null || dateOf(flight.date)?.take(4)?.toIntOrNull()?.let { it < match.year } == true) {
            AircraftMeta()
        } else AircraftMeta(msn = match.serial, model = "${match.manufacturer} ${match.model}",
            referenceYear = match.year, sourceUrl = FaaAircraftRegistry.SOURCE)
    }

    private suspend fun cachedAircraft(flight: TrackedFlight): TrackedFlight =
        applyAircraftMeta(flight, localAircraftMeta(flight)
            .supplementedBy(readAircraftCache(flight.aircraftReg, flight.aircraftModeS)))

    suspend fun enrichFlight(f: TrackedFlight): TrackedFlight {
        val withAc = cachedAircraft(f.withNormalizedFlightIdentity())
        if (f.hasLandedAtDestination()) return withAc.copy(live = null)

        val depAp = AviationRegistry.findAirport(
            withAc.departure?.iata, withAc.departure?.icao, withAc.departure?.airportName,
        )
        val depIata = depAp?.iata ?: withAc.departure?.iata?.takeIf(AviationRegistry::isValidIata)
        val depCity = depAp?.cityRu ?: withAc.departure?.city
        val depName = depAp?.nameRu ?: withAc.departure?.airportName

        val arrAp = AviationRegistry.findAirport(
            withAc.arrival?.iata, withAc.arrival?.icao, withAc.arrival?.airportName,
        )
        val arrIata = arrAp?.iata ?: withAc.arrival?.iata?.takeIf(AviationRegistry::isValidIata)
        val arrCity = arrAp?.cityRu ?: withAc.arrival?.city
        val arrName = arrAp?.nameRu ?: withAc.arrival?.airportName

        val (depWeather,arrWeather) = coroutineScope {
            val dep = async { depIata?.let { getAirportWeatherSummary(it, depName) } ?: f.depWeather }
            val arr = async { arrIata?.let { getAirportWeatherSummary(it, arrName) } ?: f.arrWeather }
            dep.await() to arr.await()
        }
        val eta = withAc.arrival?.expectedInstant
        val outlook = if (arrAp != null && eta != null && arrAp.timeZoneId != null) {
            val day = runCatching { eta.atZone(java.time.ZoneId.of(arrAp.timeZoneId)).toLocalDate().toString() }.getOrNull()
            boardingPassWeather(arrAp, day, false)?.window(eta)
        } else null

        val updatedDep = withAc.departure?.copy(
            iata = depIata,
            icao = depAp?.icao ?: withAc.departure.icao?.takeIf(AviationRegistry::isValidIcao),
            city = depCity,
            airportName = depName,
            lat = withAc.departure.lat ?: depAp?.lat,
            lon = withAc.departure.lon ?: depAp?.lon,
        )
        val updatedArr = withAc.arrival?.copy(
            iata = arrIata,
            icao = arrAp?.icao ?: withAc.arrival.icao?.takeIf(AviationRegistry::isValidIcao),
            city = arrCity,
            airportName = arrName,
            lat = withAc.arrival.lat ?: arrAp?.lat,
            lon = withAc.arrival.lon ?: arrAp?.lon,
        )

        return withAc.copy(
            departure = updatedDep,
            arrival = updatedArr,
            depWeather = depWeather,
            arrWeather = arrWeather,
            arrivalOutlook = outlook, outlookEta = eta?.toEpochMilli(),
        )
    }

    /**
     * Per-registration persistent registry. Partial answers are merged, never used as a
     * reason to stop looking for age. Aircraft metadata does not consume flight-status polls.
     */
    private suspend fun fetchAircraftMeta(
        reg: String?,
        modeS: String? = null,
        initial: AircraftMeta,
        allowAdsb: Boolean = false,
        onUpdate: suspend (AircraftMeta) -> Unit = {},
    ): AircraftMeta = withContext(Dispatchers.IO) {
        val cleanReg = reg?.trim()?.uppercase()?.takeIf(String::isNotBlank)
        val cleanModeS = modeS?.trim()?.lowercase()?.takeIf(String::isNotBlank)
        val cacheKeys = listOfNotNull(cleanReg, cleanModeS)
        var combined = initial
        suspend fun accept(meta: AircraftMeta?) {
            combined = combined.supplementedBy(meta)
            cacheKeys.forEach { cacheAircraftMeta(it, combined) }
            onUpdate(combined)
        }
        if (cleanReg != null && !Edition.play) accept(fetchFromAirfleets(cleanReg))
        if (combined.resolvedAge == null && allowAdsb) accept(fetchFromOpenAdsb(cleanReg, cleanModeS))
        if (combined.resolvedAge == null) accept(lookupInOpenSkyDb(cleanReg, cleanModeS))
        if (combined.resolvedAge == null) accept(lookupInTar1090Db(cleanReg, cleanModeS))
        if (combined.resolvedAge == null && cleanReg != null && !Edition.play) accept(fetchFromPlanespotters(cleanReg))
        if (combined.resolvedAge != null) return@withContext combined
        if (keys.rapidApi.isNotBlank() && !Economy.inReserve(requestBudget.aeroDataBoxObservation(keys.rapidApi))) {
            val queries = buildList {
                cleanReg?.let { add("reg" to it) }
                cleanModeS?.let { add("icao24" to it) }
            }
            for ((searchBy, param) in queries) {
                throttleAeroDataBox()
                val dto = call("AeroDataBox (Aircraft)") { aeroApi.aircraft(searchBy, param) }.value ?: continue
                if (!dto.reg.isNullOrBlank() && cleanReg != null && normalizeRegKey(dto.reg) != normalizeRegKey(cleanReg)) continue
                if (!dto.hexIcao.isNullOrBlank() && cleanModeS != null && !dto.hexIcao.equals(cleanModeS, true)) continue
                // Delivery can be years after construction. It is not an aircraft birth date.
                val year = listOf(dto.firstFlightDate, dto.rolloutDate).firstNotNullOfOrNull { raw ->
                    raw?.take(4)?.toIntOrNull()?.takeIf { it in 1950..Year.now().value }
                }
                accept(AircraftMeta(
                    ageLabel = year?.let(::ageFromYear) ?: dto.ageYears?.takeIf { it.isFinite() && it in 0.0..100.0 }
                        ?.toInt()?.let { formatAircraftAge(it) },
                    msn = dto.serial?.takeIf(String::isNotBlank),
                    model = dto.model?.takeIf(String::isNotBlank),
                    referenceYear = year,
                    sourceUrl = "https://aerodatabox.com/",
                    checkedAt = System.currentTimeMillis(),
                ))
                if (combined.resolvedAge != null) break
            }
        }
        combined
    }

    private suspend fun fetchFromOpenAdsb(cleanReg: String?, cleanModeS: String?): AircraftMeta? {
        val candidates = mutableListOf<AdsbAircraftDto>()
        if (cleanReg != null) {
            call("adsb.lol (reg)") { adsbLolApi.byRegistration(cleanReg) }.value?.ac?.let { candidates += it.filterNotNull() }
        }
        if (candidates.isEmpty() && cleanModeS != null) {
            call("adsb.lol (hex)") { adsbLolApi.byHex(cleanModeS) }.value?.ac?.let { candidates += it.filterNotNull() }
        }
        val match = candidates.firstOrNull {
            !it.year.isNullOrBlank() &&
                (cleanReg == null || normalizeRegKey(it.r.orEmpty()) == normalizeRegKey(cleanReg)) &&
                (cleanModeS == null || it.hex.equals(cleanModeS, true))
        } ?: return null
        val ageLabel = ageFromYear(match.year?.trim()?.toIntOrNull()) ?: return null
        return AircraftMeta(ageLabel = ageLabel, model = match.desc?.takeIf(String::isNotBlank),
            referenceYear = match.year?.toIntOrNull(), sourceUrl = "https://www.adsb.lol/",
            checkedAt = System.currentTimeMillis())
    }

    private suspend fun lookupInTar1090Db(cleanReg: String?, cleanModeS: String?): AircraftMeta? {
        val indexFile = ensureTar1090Index() ?: return null
        val normTargetReg = cleanReg?.let(::normalizeRegKey)
        val normTargetHex = cleanModeS?.lowercase()
        return runCatching {
            indexFile.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val parts = line.split('\t')
                    if (parts.size < 3) continue
                    val normReg = parts[0]
                    val hex = parts[1]
                    val matchesReg = normTargetReg != null && normReg == normTargetReg
                    val matchesHex = normTargetHex != null && hex == normTargetHex
                    if (matchesReg || matchesHex) {
                        val year = parts[2].toIntOrNull()
                        val model = parts.getOrNull(3)?.takeIf(String::isNotBlank)
                        if (normTargetReg != null && !matchesReg) continue
                        return@useLines AircraftMeta(ageLabel = ageFromYear(year), model = model,
                            referenceYear = year, sourceUrl = "https://github.com/wiedehopf/tar1090-db",
                            checkedAt = indexFile.lastModified())
                    }
                }
                null
            }
        }.onFailure { Log.w(TAG_NET, "tar1090-db lookup failed", it) }.getOrNull()
    }

    private suspend fun lookupInOpenSkyDb(cleanReg: String?, cleanModeS: String?): AircraftMeta? {
        val indexFile = ensureOpenSkyDbIndex() ?: return null
        if (cleanReg != null && cleanModeS == null) {
            val key = normalizeRegKey(cleanReg)
            val ambiguous = indexFile.useLines { lines ->
                lines.filter { it.startsWith(key + "\t") }
                    .mapNotNull { it.substringAfter('\t').substringBefore('\t').openSkyHex() }
                    .distinct().take(2).count() > 1
            }
            if (ambiguous) return null
        }
        val normTargetReg = cleanReg?.let(::normalizeRegKey)
        val normTargetHex = cleanModeS?.lowercase()
        return runCatching {
            indexFile.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val parts = line.split('\t')
                    if (parts.size < 3) continue
                    val normReg = parts[0]
                    val hex = parts[1]
                    val matchesReg = normTargetReg != null && normReg == normTargetReg
                    val matchesHex = normTargetHex != null && hex == normTargetHex
                    if (matchesReg || matchesHex) {
                        val year = parts[2].toIntOrNull()
                        val model = parts.getOrNull(3)?.takeIf(String::isNotBlank)
                        if (normTargetReg != null && !matchesReg) continue
                        if (normTargetHex != null && !matchesHex) continue
                        return@useLines AircraftMeta(ageLabel = ageFromYear(year), model = model,
                            firstFlightDate = parts.getOrNull(4)?.takeIf(String::isNotBlank),
                            referenceYear = year, sourceUrl = "https://opensky-network.org/",
                            checkedAt = indexFile.lastModified())
                    }
                }
                null
            }
        }.onFailure { Log.w(TAG_NET, "opensky-db lookup failed", it) }.getOrNull()
    }

    private suspend fun ensureOpenSkyDbIndex(): File? {
        if (Edition.play && !keys.hasPersonalOpenSky) return null
        val indexFile = File(appContext.filesDir, OPENSKY_INDEX_FILE)
        val now = System.currentTimeMillis()
        if (indexFile.exists() && indexFile.length() > 0 && now - indexFile.lastModified() < TAR1090_MAX_AGE_MS) {
            return indexFile
        }
        return openDbMutex.withLock {
            val currentNow = System.currentTimeMillis()
            if (indexFile.exists() && indexFile.length() > 0 && currentNow - indexFile.lastModified() < TAR1090_MAX_AGE_MS) {
                return@withLock indexFile
            }
            if (currentNow - lastOpenSkyDbFailAt < TAR1090_FAIL_COOLDOWN_MS) {
                return@withLock indexFile.takeIf { it.exists() && it.length() > 0 }
            }
            val tmpFile = File(appContext.filesDir, "$OPENSKY_INDEX_FILE.tmp")
            val downloaded = runCatching {
                val req = Request.Builder()
                    .url(OPENSKY_DB_URL)
                    .header("User-Agent", Edition.userAgent(BROWSER_UA))
                    .build()
                baseClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty body")
                    body.charStream().buffered().use { reader ->
                        tmpFile.bufferedWriter().use { writer ->
                            val schema = SkyRegistrySchema(requireNotNull(reader.readLine()))
                            var written = 0
                            reader.lineSequence().forEach { line ->
                                schema.row(line)?.let { writer.appendLine(it); written++ }
                            }
                            require(written >= 1000)
                        }
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 0) {
                    java.nio.file.Files.move(tmpFile.toPath(), indexFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    true
                } else {
                    false
                }
            }.onFailure {
                lastOpenSkyDbFailAt = System.currentTimeMillis()
                tmpFile.delete()
                Log.w(TAG_NET, "opensky-db download failed", it)
            }.getOrDefault(false)
            if (downloaded) indexFile else indexFile.takeIf { it.exists() && it.length() > 0 }
        }
    }

    private suspend fun ensureTar1090Index(): File? {
        if (!PlayConfig.allowed(appContext, "tar1090-db")) return null
        val indexFile = File(appContext.filesDir, TAR1090_INDEX_FILE)
        val now = System.currentTimeMillis()
        if (indexFile.exists() && indexFile.length() > 0 && now - indexFile.lastModified() < TAR1090_MAX_AGE_MS) {
            return indexFile
        }
        return openDbMutex.withLock {
            val currentNow = System.currentTimeMillis()
            if (indexFile.exists() && indexFile.length() > 0 && currentNow - indexFile.lastModified() < TAR1090_MAX_AGE_MS) {
                return@withLock indexFile
            }
            if (currentNow - lastTar1090FailAt < TAR1090_FAIL_COOLDOWN_MS) {
                return@withLock indexFile.takeIf { it.exists() && it.length() > 0 }
            }
            val tmpFile = File(appContext.filesDir, "$TAR1090_INDEX_FILE.tmp")
            val downloaded = runCatching {
                val req = Request.Builder()
                    .url(TAR1090_CSV_GZ_URL)
                    .header("User-Agent", Edition.userAgent(BROWSER_UA))
                    .build()
                baseClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty body")
                    GZIPInputStream(body.byteStream()).bufferedReader().use { reader ->
                        tmpFile.bufferedWriter().use { writer ->
                            reader.lineSequence().forEach { line ->
                                parseTar1090CsvLine(line)?.let { (normReg, hex, year, model) ->
                                    writer.append(normReg).append('\t')
                                        .append(hex).append('\t')
                                        .append(year?.toString().orEmpty()).append('\t')
                                        .append(model.orEmpty())
                                        .append('\n')
                                }
                            }
                        }
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 0) {
                    java.nio.file.Files.move(tmpFile.toPath(), indexFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    true
                } else {
                    false
                }
            }.onFailure {
                lastTar1090FailAt = System.currentTimeMillis()
                tmpFile.delete()
                Log.w(TAG_NET, "tar1090-db download failed", it)
            }.getOrDefault(false)
            if (downloaded) indexFile else indexFile.takeIf { it.exists() && it.length() > 0 }
        }
    }

    /** Uses the same HTTP budget/backoff as API calls. No retries around an access denial. */
    private fun aircraftDocument(url: String): org.jsoup.nodes.Document? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", Edition.userAgent("SkyGuardFlight/2.7 (aircraft metadata)"))
            .header("Accept-Language", "en-US,en;q=0.9").build()
        aircraftWebClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            // Bound memory even if a site unexpectedly sends a large page.
            if (body.source().request(2_000_001)) return@use null
            Jsoup.parse(body.string(), response.request.url.toString())
        }
    }.onFailure { Log.w(TAG_NET, "Aircraft detail page unavailable: $url", it) }.getOrNull()

    private fun fetchFromAirfleets(registration: String): AircraftMeta? {
        var found: AircraftMeta? = null
        for (host in listOf("www.airfleets.fr", "www.airfleets.es")) {
            val details = fetchAircraftWebDetail(registration, "https://$host/recherche/?key=$registration",
                host, "/ficheapp/plane")
            if (details?.resolvedAge != null) return details.supplementedBy(found)
            found = found ?: details
        }
        return found
    }

    private fun fetchFromPlanespotters(registration: String): AircraftMeta? =
        fetchAircraftWebDetail(registration, "https://www.planespotters.net/search?q=$registration",
            "www.planespotters.net", "/airframe/")

    private fun fetchAircraftWebDetail(
        registration: String, searchUrl: String, host: String, detailPath: String,
    ): AircraftMeta? {
        if (!registration.matches(Regex("[A-Z0-9-]{3,12}"))) return null
        val search = aircraftDocument(searchUrl) ?: return null
        val links = search.select("a[href]").filter { AircraftMetadataParser.matchesRegistration(it.text(), registration) }
            .mapNotNull { anchor ->
                val url = runCatching { java.net.URI(anchor.absUrl("href")) }.getOrNull() ?: return@mapNotNull null
                if (url.scheme == "https" && url.host == host && url.path.startsWith(detailPath)) url.toString() else null
            }.distinct()
        // Ambiguous results require a more precise source, not an arbitrary neighbouring airframe.
        val url = links.singleOrNull() ?: return null
        val detail = aircraftDocument(url) ?: return null
        return AircraftMetadataParser.parseDetail(detail, registration, url)
    }

    private data class InboundCache(val key: String, val storedAt: Long, val leg: InboundAircraftLeg?)

    internal fun cachedInboundAircraftLeg(flight: TrackedFlight, now: Long = System.currentTimeMillis()): InboundAircraftLeg? {
        val query = flight.inboundQuery() ?: return null
        val cached = prefs.getString("aircraft_inbound_v1_${flight.id}", null)?.let { raw ->
            runCatching { gson.fromJson(raw, InboundCache::class.java) }.getOrNull()
        }?.takeIf { it.key == query.key && now - it.storedAt in 0..7_200_000L }
        return cached?.leg ?: selectInboundAircraftLeg(flight, getSavedFlights(), localSource = true)
    }

    suspend fun lookupInboundAircraft(flight: TrackedFlight, requestNetwork: Boolean): InboundAircraftUi? =
        withContext(Dispatchers.IO) {
            val query = flight.inboundQuery() ?: return@withContext null
            val cacheKey = "aircraft_inbound_v1_${flight.id}"
            inboundMutex.withLock {
                val cached = prefs.getString(cacheKey, null)?.let { raw ->
                    runCatching { gson.fromJson(raw, InboundCache::class.java) }.getOrNull()
                }?.takeIf { it.key == query.key && System.currentTimeMillis() - it.storedAt in 0..3_600_000L }
                val local = selectInboundAircraftLeg(flight, getSavedFlights() + getArchivedFlights(), localSource = true)
                var match = cached?.leg ?: local
                var checkedAt = cached?.storedAt
                var message: String? = null
                val fresh = cached != null && System.currentTimeMillis() - cached.storedAt < 15 * 60_000
                if (requestNetwork && !fresh) {
                    val settings = keys
                    val openSky = if (local == null) lookupOpenSkyInbound(flight, settings) else null
                    val openSkyLeg = openSky?.value
                    val primary = if (openSkyLeg == null) query.registration?.takeIf { settings.rapidApi.isNotBlank() }?.let { registration ->
                        throttleAeroDataBox()
                        call("AeroDataBox") { aeroApi.flightsByRegistration(registration, query.firstDay, query.lastDay) }
                    } else null
                    val providerMatches = primary?.value.orEmpty().filterNotNull().map { it.toTracked(query.firstDay) }
                    val primaryInbound = openSkyLeg ?: selectInboundAircraftLeg(flight, providerMatches, localSource = false)
                    val vfRotation = if (primaryInbound == null && Feed.VARIFLIGHT_MCP.enabled && requestBudget.hasExternalBudget("variflight_mcp")) {
                        settings.variFlightMcpDirect?.let { cfg ->
                            VariFlightDirectClient.lookupAircraftRotation(
                                cfg,
                                query.registration.orEmpty(),
                                query.firstDay,
                                flightNumber = variFlightQueryNumber(flight)?.let(::variFlightProviderNumber),
                            ).also { recordVariFlightUsage(manual = true) }
                        }
                    } else null
                    val vfMatches = vfRotation?.value.orEmpty().mapNotNull { it.toTrackedFlight(it.flightNumber.orEmpty(), query.firstDay, sourceLabel = "VariFlight MCP") }
                    val inbound = primaryInbound ?: selectInboundAircraftLeg(flight, vfMatches, localSource = false)
                    val completed = inbound != null || openSky?.completedInboundLookup() == true ||
                        primary?.completedInboundLookup() == true || vfRotation?.statusCode in setOf(200, 204)
                    if (completed) {
                        val fetchedAt = System.currentTimeMillis()
                        checkedAt = fetchedAt
                        match = inbound ?: local
                        prefs.edit { putString(cacheKey, gson.toJson(InboundCache(query.key, fetchedAt, match))) }
                    } else if (match == null) {
                        message = openSky?.error ?: primary?.error ?: if (primary == null && openSky == null) {
                            appContext.getString(R.string.inbound_key_missing)
                        } else null
                    }
                }
                if (requestNetwork && match == null && message == null) message = appContext.getString(R.string.inbound_no_match)
                InboundAircraftUi(query.key, flightNumber = match?.number, from = match?.from, to = match?.to,
                    status = match?.status, statusRaw = match?.statusRaw, arrivalClock = match?.arrivalClock,
                    actual = match?.actual == true, fromSaved = match?.localSource == true, checkedAt = checkedAt,
                    turnaroundMinutes = match?.turnaroundMinutes, message = message, observation = match?.observation, openSkyObservation = match?.openSkyObservation == true)
            }
        }

    private fun Fetch<*>.completedInboundLookup(): Boolean =
        value != null || statusCode == 204 || statusCode == 404

    private suspend fun lookupOpenSkyInbound(flight: TrackedFlight, settings: ApiKeys): Fetch<InboundAircraftLeg>? {
        if (!settings.openSkyLicenseConfirmed) return null
        val hex = flight.effectiveModeS ?: return null
        val departure = flight.departure ?: return null
        val airport = departure.icao?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIcao)
            ?: AviationRegistry.findAirport(departure.iata)?.icao?.takeIf(AviationRegistry::isValidIcao)
            ?: return null
        val before = departure.scheduledInstant?.epochSecond ?: return null
        val now = System.currentTimeMillis()
        if (settings.skyChannel !in listOf(SkyChannel.PERSONAL, SkyChannel.PROXY)) return null
        if (settings.skyChannel == SkyChannel.PERSONAL) {
            val begin = Math.floorDiv(before - 86_400, 86_400) * 86_400
            val end = minOf(Math.floorDiv(now / 1_000, 86_400) * 86_400, begin + 172_800) - 1
            if (end < before - 86_400) return Fetch(null, statusCode = 204)
            val response = openSkyArrivals(settings, airport, begin, end)
            val match = response.value.orEmpty().sortedByDescending { it.lastSeen }.firstNotNullOfOrNull {
                it.inbound().legFor(flight, airport, now)
            }
            return Fetch(match, response.error, response.statusCode, response.receivedAt)
        }
        val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken) ?: return null
        val response = call(OPEN_SKY_SOURCE) { openSkyApi(config).inbound(config.authorization, hex, airport, before) }
        return Fetch(response.value?.legFor(flight, airport, now), response.error, response.statusCode, response.receivedAt)
    }

    // ---------------- OAG Connections & Master Data ----------------

    /** Есть ли такая пара рейсов среди стыковок OAG. Возвращает текст ошибки или null. */
    internal suspend fun checkOagPair(pair: OagPair, force: Boolean = false): String? {
        val key = keys.oagConnectionsKey.takeIf(String::isNotBlank) ?: return null
        val now = System.currentTimeMillis()
        if (!force && OagConnectionStore.get(appContext, pair)?.checkIsFresh(now) == true) return null
        val response = call(OAG_CONNECTIONS_SOURCE) {
            oagConnectionsApi.connections(key, pair.date, pair.from, pair.to, pair.via, pair.first.carrier, pair.second.carrier,
                minMinutes = (pair.plannedMinutes - OAG_PAIR_TOLERANCE).coerceAtLeast(0),
                maxMinutes = pair.plannedMinutes + OAG_PAIR_TOLERANCE)
        }
        if (!response.answered) return response.error
        val match = response.value?.data.orEmpty().firstOrNull { it?.matches(pair) == true }
        OagConnectionStore.update(appContext, pair) {
            it.copy(checkedAt = now, confirmed = match != null, selfConnection = match?.isSelfConnection == true)
        }
        return null
    }

    /** Другие варианты в тот же день. На бесплатном тарифе в ответе 10 строк, поэтому не больше трёх страниц. */
    internal suspend fun findOagOptions(pair: OagPair, search: OagOptionSearch): String? {
        val key = keys.oagConnectionsKey.takeIf(String::isNotBlank) ?: return null
        val now = System.currentTimeMillis()
        if (OagConnectionStore.get(appContext, pair)?.optionsAreFresh(now, search) == true) return null
        val rows = mutableListOf<OagConnection?>()
        var cursor: String? = null
        for (page in 1..3) {
            val response = call(OAG_CONNECTIONS_SOURCE) {
                if (search.departed) oagConnectionsApi.connections(key, pair.date, pair.from, pair.to, pair.arrivesAt,
                    pair.first.carrier, minMinutes = search.minimumMinutes, cursor = cursor)
                else oagConnectionsApi.connections(key, pair.date, pair.from, pair.to, cursor = cursor)
            }
            if (!response.answered) {
                if (rows.isEmpty()) return response.error
                break
            }
            rows += response.value?.data.orEmpty()
            cursor = response.value?.paging?.nextCursor()
            if (cursor == null || oagOptions(rows, pair, search, now).size >= 3) break
        }
        OagConnectionStore.update(appContext, pair) {
            it.copy(options = oagOptions(rows, pair, search, now).take(5), optionsAt = now,
                optionsAfterDeparture = search.departed, optionsMinimum = search.minimumMinutes)
        }
        return null
    }

    /** Код 204 и 404 у OAG означают «ничего не найдено», а не сбой. */
    private val Fetch<*>.answered: Boolean get() = value != null || statusCode == 204 || statusCode == 404

    /** Один запрос на код и не больше пяти за раз. True, если справочник пополнился. */
    internal suspend fun fillUnknownCodes(flights: List<TrackedFlight>): Boolean {
        val key = keys.oagMasterDataKey.takeIf(String::isNotBlank) ?: return false
        if (!AviationRegistry.hasImportedAirlines || !AviationRegistry.hasImportedAirports) return false
        return oagCodesMutex.withLock {
            val now = System.currentTimeMillis()
            val catalog = withContext(Dispatchers.IO) {
                runCatching { appContext.assets.open("journal-aircraft.tsv").bufferedReader().useLines { JournalAircraftCatalog(it) } }.getOrNull()
            }
            var added = false
            for (code in unknownOagCodes(flights, { OagCodeBook.answered(it, now) }, { catalog?.classify(it)?.family != null || catalog == null }).take(5)) {
                val response = call(OAG_MASTER_SOURCE) { oagMaster(key, code) }
                if (!response.answered) break
                val found = readOagCode(code, response.value, now)
                OagCodeBook.save(code, found)
                added = added || found.name != null
            }
            added
        }
    }

    private suspend fun oagMaster(key: String, code: OagUnknownCode): Response<JsonElement> = when (code.kind) {
        OagCodeKind.CARRIER -> oagMasterDataApi.carriers(key, code.code, code.type)
        OagCodeKind.AIRPORT -> oagMasterDataApi.locations(key, code.code, code.type)
        OagCodeKind.AIRCRAFT -> oagMasterDataApi.equipment(key, code.code, code.type)
    }

    /** Пробный запрос из настроек: одна строка ответа, ничего не сохраняется. */
    internal suspend fun checkOagConnectionsKey(key: String): String {
        val response = call(OAG_CONNECTIONS_SOURCE) {
            oagConnectionsApi.connections(key.trim(), java.time.LocalDate.now().plusDays(1).toString(), "AMS", "SIN", limit = 1)
        }
        val row = response.value?.data.orEmpty().firstOrNull { it?.leg1 != null && it.leg2 != null }
        return when {
            row != null -> tr("Ключ работает, ответ прочитан. Пример стыковки:", "The key works and the answer was read. Sample connection:") +
                " " + listOf(row.leg1, row.leg2).joinToString(" + ") { it?.carrierCode?.iata.orEmpty() + " " + (it?.flightNumber ?: "") }
            response.answered -> tr("Ключ принят, но стыковок в ответе нет.", "The key was accepted, but the answer has no connections.")
            else -> response.error ?: tr("OAG не ответил", "OAG didn't answer")
        }
    }

    internal suspend fun checkOagMasterKey(key: String): String {
        val wanted = OagUnknownCode(OagCodeKind.CARRIER, "AF")
        val response = call(OAG_MASTER_SOURCE) { oagMaster(key.trim(), wanted) }
        val name = readOagCode(wanted, response.value, 0).name
        return when {
            name != null -> tr("Ключ работает, ответ прочитан. Код AF:", "The key works and the answer was read. Code AF:") + " " + name
            response.answered -> tr("Ключ принят, но ответ не удалось прочитать.", "The key was accepted, but the answer couldn't be read.")
            else -> response.error ?: tr("OAG не ответил", "OAG didn't answer")
        }
    }

    internal suspend fun archivedPath(leg: ObservedLeg): Fetch<List<List<PastPoint>>> {
        val settings = keys
        if (!settings.openSkyLicenseConfirmed || settings.skyChannel != SkyChannel.PERSONAL)
            return Fetch(null, tr("Нужен личный доступ OpenSky", "Your own OpenSky access is needed"))
        val now = System.currentTimeMillis() / 1000
        val second = leg.trackSecond(now) ?: return Fetch(null, tr("Нет идентификатора или прошло более 30 дней", "No identifier, or more than 30 days have passed"))
        val hex = leg.icao24.openSkyHex() ?: return Fetch(null, tr("Нет HEX", "No HEX code"))
        val auth = authorizeOpenSky(settings)
        val bearer = auth.value ?: return Fetch(null, auth.error)
        val response = call(OPEN_SKY_SOURCE) { openSkyPersonal.track(bearer, hex, second) }
        val lines = response.value?.segments(leg, now)
        if (lines.isNullOrEmpty()) return Fetch(null, response.error ?: tr("Нет подтверждённого трека для этого участка", "No confirmed track for this leg"))
        return Fetch(lines)
    }

    suspend fun loadHistory(flight: TrackedFlight): Fetch<FlightHistory> {
        val route = flight.routeKey ?: return Fetch(null, tr("Для истории сначала уточните маршрут рейса", "Set the flight's route first to see its history"))
        val now = System.currentTimeMillis()
        val cached = flight.historyForRoute
        val cacheMinutes = when {
            cached?.total == 0 -> 15L
            cached?.partial == true -> 60L
            else -> 24L * 60L
        }
        val cachedIsFresh = cached != null && now - cached.loadedAt in 0 until TimeUnit.MINUTES.toMillis(cacheMinutes)
        val openSkyConfigured = openSkyEnabled() && keys.skyChannel != SkyChannel.PUBLIC
        val aeroDataBoxConfigured = keys.rapidApi.isNotBlank()
        if (cachedIsFresh && (cached.total > 0 &&
                (!openSkyConfigured || cached.source == OPEN_SKY_HISTORY_SOURCE) ||
                cached.total == 0 && !openSkyConfigured &&
                (cached.source != OPEN_SKY_HISTORY_SOURCE || !aeroDataBoxConfigured))
        ) return Fetch(cached)

        val cachedEmptyOpenSky = cachedIsFresh && cached?.total == 0 && cached.source == OPEN_SKY_HISTORY_SOURCE
        val openSkyHistory = if (!openSkyConfigured) null else if (cachedEmptyOpenSky) {
            Fetch(cached, diagnostic = appContext.getString(R.string.text_opensky_history_no_matches))
        } else loadOpenSkyHistory(flight, route, now)
        openSkyHistory?.takeIf { (it.value?.total ?: 0) > 0 }?.let { return it }
        if (cachedIsFresh && cached.source != OPEN_SKY_HISTORY_SOURCE) {
            return Fetch(cached, openSkyHistory?.error, diagnostic = openSkyHistory?.diagnostic)
        }
        if (keys.rapidApi.isBlank()) {
            val unavailable = if (openSkyHistory == null) appContext.getString(R.string.text_history_source_missing) else null
            return Fetch(openSkyHistory?.value ?: cached, openSkyHistory?.error ?: unavailable,
                diagnostic = openSkyHistory?.diagnostic)
        }
        val days = 30
        val zone = flight.departure?.effectiveTimeZoneId
            ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneOffset.UTC
        val end = LocalDate.now(zone).minusDays(1)
        val start = end.minusDays(days.toLong() - 1)
        val all = mutableListOf<TrackedFlight>()
        var error: String? = null
        var aeroRequestCount = 0
        var aeroRowCount = 0
        var aeroMatchCount = 0
        val aeroStatuses = mutableListOf<Int>()
        var from = start
        while (!from.isAfter(end)) {
            val to = minOf(from.plusDays(6), end)
            throttleAeroDataBox()
            val response = call("AeroDataBox") {
                aeroApi.flightHistory(providerFlightNumber(flight.flightNumber), from.toString(), to.toString())
            }
            aeroRequestCount++
            response.statusCode?.let(aeroStatuses::add)
            val rows = response.value.orEmpty().filterNotNull()
            aeroRowCount += rows.size
            val matchingRows = rows.mapNotNull { dto ->
                dto.toTracked(from.toString()).takeIf { row ->
                    row.routeKey == route && dto.isCargo != true &&
                        dateOf(row.departure?.scheduled)?.let { it >= start.toString() && it <= end.toString() } == true
                }
            }
            aeroMatchCount += matchingRows.size
            all += matchingRows
            if (response.error != null && response.statusCode != 204) {
                error = response.error
                break
            }
            from = to.plusDays(1)
        }
        val diagnostics = listOfNotNull(
            openSkyHistory?.diagnostic,
            if (BuildConfig.DEBUG && aeroRequestCount > 0) appContext.getString(
                R.string.text_aerodatabox_history_diagnostic,
                aeroStatuses.distinct().joinToString("/"),
                aeroRowCount,
                aeroMatchCount,
            ) else null,
        ).joinToString("\n").ifBlank { null }
        if (all.isEmpty() && error != null) {
            val errors = listOfNotNull(openSkyHistory?.error, error).distinct().joinToString("\n").ifBlank { null }
            return Fetch(openSkyHistory?.value ?: cached, errors, diagnostic = diagnostics)
        }
        val entries = all.distinctBy { it.legKey }.map { row ->
            HistoryEntry(
                date = row.date.orEmpty(),
                status = row.status,
                statusRaw = row.statusRaw,
                route = "${row.departure.airportKey()} → ${row.arrival.airportKey()}",
                depDelayMinutes = row.departure?.delayMinutes,
                arrDelayMinutes = row.arrival?.delayMinutes,
            )
        }.sortedByDescending { it.date }
        val errors = listOfNotNull(openSkyHistory?.error, error).distinct().joinToString("\n").ifBlank { null }
        return Fetch(
            FlightHistory(entries, days, now, routeKey = route, partial = error != null, source = "aerodatabox"),
            errors,
            diagnostic = diagnostics,
        )
    }

    private suspend fun loadOpenSkyHistory(flight: TrackedFlight, route: String, now: Long): Fetch<FlightHistory>? {
        val settings = keys
        if (!settings.openSkyLicenseConfirmed) return null
        val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken)
        if (settings.skyChannel !in listOf(SkyChannel.PERSONAL, SkyChannel.PROXY)) return null
        val departure = flight.departure ?: return Fetch(null, tr("Для истории OpenSky нужен аэропорт вылета", "OpenSky history needs a departure airport"))
        val arrival = flight.arrival ?: return Fetch(null, tr("Для истории OpenSky нужен аэропорт прилёта", "OpenSky history needs an arrival airport"))
        val origin = departure.icao?.uppercase()?.takeIf(AviationRegistry::isValidIcao)
            ?: AviationRegistry.findAirport(departure.iata)?.icao?.takeIf(AviationRegistry::isValidIcao)
            ?: return Fetch(null, tr("Для истории OpenSky нужен ICAO-код аэропорта вылета", "OpenSky history needs the ICAO code of the departure airport"))
        val destination = arrival.icao?.uppercase()?.takeIf(AviationRegistry::isValidIcao)
            ?: AviationRegistry.findAirport(arrival.iata)?.icao?.takeIf(AviationRegistry::isValidIcao)
            ?: return Fetch(null, tr("Для истории OpenSky нужен ICAO-код аэропорта прилёта", "OpenSky history needs the ICAO code of the arrival airport"))
        val callsign = radarCallsign(flight)?.trim()?.uppercase()?.filter(Char::isLetterOrDigit)
            ?.takeIf { it.matches(Regex("[A-Z0-9]{2,8}")) }
            ?: return Fetch(null, tr("Не удалось определить ICAO-callsign рейса для поиска в OpenSky", "Couldn't work out the flight's ICAO callsign for the OpenSky search"))
        val days = 30
        val observations = mutableListOf<OpenSkyProxyHistoryFlight>()
        var error: String? = null
        val api = config?.let(::openSkyApi)
        for (window in openSkyHistoryWindows(now, days)) {
            val response = if (settings.skyChannel == SkyChannel.PERSONAL) {
                val direct = openSkyArrivals(settings, destination, window.begin, window.end)
                Fetch(direct.value?.map { it.history() }, direct.error, direct.statusCode)
            } else {
                val proxy = api ?: return null
                val authorization = config?.authorization ?: return null
                call(OPEN_SKY_SOURCE) {
                    proxy.history(authorization, destination, origin, callsign, window.begin, window.end)
                }
            }
            if (response.value != null) {
                observations += response.value.filterNotNull()
            } else if (response.statusCode != 204) {
                error = response.error
                break
            }
        }
        val history = openSkyFlightHistory(
            observations = observations,
            expectedCallsign = callsign,
            departureIcao = origin,
            arrivalIcao = destination,
            routeKey = route,
            days = days,
            loadedAt = now,
            departureTimeZone = departure.effectiveTimeZoneId,
        )
        return Fetch(history.copy(partial = error != null), error)
    }

    suspend fun saveHistory(flightId: String, history: FlightHistory): List<TrackedFlight> =
        updateFlights { list ->
            list.map { if (it.id == flightId && it.routeKey == history.routeKey) it.copy(history = history) else it }
        }

    // ---------------- Табло / Яндекс ----------------

    private val yandexCopyrightMutex = Mutex()
    private var scheduleKey: String? = null
    private var activeSchedule: ScheduleBoardProvider? = null

    private var boardProxy: Pair<ProxyConfig, AirportBoardProvider>? = null
    private fun sharedBoard(settings: ApiKeys): AirportBoardProvider? {
        val config = ProxyConfig.from(settings.openSkyProxyUrl, settings.openSkyProxyToken) ?: return null
        boardProxy?.let { (old, provider) ->
            if (old.baseUrl == config.baseUrl && old.authorization == config.authorization) return provider
        }
        return AeroBoardProvider(
            quota = { ProviderQuota.UNKNOWN },
            fetch = { airport ->
                val response = call("AeroDataBox") { openSkyApi(config).board(config.authorization, airport) }
                Fetch(response.value?.board, response.error, response.statusCode, response.value?.receivedAt)
            },
            message = { appContext.getString(it) },
        ).also { boardProxy = config to it }
    }

    private var pilotKey: String? = null
    private var pilotProvider: AirportBoardProvider? = null

    internal fun aeroBoard(): AirportBoardProvider? = synchronized(this) {
        val key = keys.rapidApi
        if (key != pilotKey) {
            pilotKey = key
            pilotProvider = if (key.isBlank()) null else AeroBoardProvider(
                quota = { requestBudget.aeroDataBoxQuota(key, System.currentTimeMillis()) },
                fetch = { airport ->
                    throttleAeroDataBox()
                    call("AeroDataBox") { aeroApi.airportFids(airport) }
                },
                message = { appContext.getString(it) },
            )
        }
        pilotProvider ?: sharedBoard(keys)
    }

    internal fun hasVariFlightUniversalBoard(): Boolean =
        keys.variFlightMcpDirect != null

    internal suspend fun variFlightAirportBoard(
        iata: String,
        date: String,
        isDeparture: Boolean,
    ): VariFlightDirectResult<AirportBoardPage> {
        val cfg = keys.variFlightMcpDirect ?: return VariFlightDirectResult(null, 401, null)
        val res = VariFlightDirectClient.lookupAirportBoard(cfg, iata, date, isDeparture)
        recordVariFlightUsage(manual = true)
        return res
    }

    internal val schedules: ScheduleBoardProvider
        get() = synchronized(this) {
            val key = keys.yandex
            activeSchedule?.takeIf { key == scheduleKey } ?: YandexScheduleProvider(
                apiKey = key,
                api = yandexApi,
                request = { block -> call("Яндекс", block) },
                message = { id -> appContext.getString(id, sourceName("Яндекс")) },
                log = { Log.i(TAG_NET, it) },
            ).also {
                scheduleKey = key
                activeSchedule = it
            }
        }

    suspend fun fetchYandexCopyright(): YandexCopyright? = yandexCopyrightMutex.withLock {
        val now = System.currentTimeMillis()
        val cached = prefs.getString(KEY_YANDEX_COPYRIGHT, null)?.let { json ->
            runCatching { gson.fromJson(json, YandexCopyrightResponse::class.java)?.copyright }.getOrNull()
        }
        val cachedAt = prefs.getLong(KEY_YANDEX_COPYRIGHT_AT, 0L)
        val cacheLifetime = if (cached == null) YANDEX_COPYRIGHT_RETRY_MS else YANDEX_COPYRIGHT_CACHE_MS
        if (now - cachedAt in 0 until cacheLifetime) return@withLock cached
        val apiKey = keys.yandex.takeIf(String::isNotBlank) ?: return@withLock cached
        val result = call(tr("Яндекс Расписания", "Yandex Schedules")) { yandexApi.copyright(apiKey) }
        val copyright = result.value?.copyright?.takeIf { !it.text.isNullOrBlank() } ?: run {
            prefs.edit { putLong(KEY_YANDEX_COPYRIGHT_AT, now) }
            return@withLock cached
        }
        prefs.edit {
            putString(KEY_YANDEX_COPYRIGHT, gson.toJson(YandexCopyrightResponse(copyright)))
            putLong(KEY_YANDEX_COPYRIGHT_AT, now)
        }
        copyright
    }

    // ---------------- Хранение ----------------

    private val unprotectedDamagedKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    internal fun isWriteBlockedByDamaged(key: String): Boolean = key in unprotectedDamagedKeys

    /** A record that cannot be read is skipped and kept as text, so the next save does not erase it. */
    private fun <T : Any> readStored(key: String, type: Class<T>, accept: (T) -> T?): List<T> {
        val json = prefs.getString(key, null) ?: run {
            unprotectedDamagedKeys.remove(key)
            return emptyList()
        }
        val stored = decodeStored(json, type, gson, accept)
        val keepRes = DamagedRecords.keep(prefs, key, stored.damaged, rawOriginal = json)
        if (keepRes.kept) unprotectedDamagedKeys.remove(key) else unprotectedDamagedKeys.add(key)
        return stored.rows
    }

    private fun readFlights(key: String): List<TrackedFlight> {
        val allowOpenSkyData = prefs.getBoolean(KEY_OPENSKY_LICENSE, false)
        return readStored(key, TrackedFlight::class.java) { stored ->
            if (stored.id.isBlank() || stored.flightNumber.isBlank()) return@readStored null
            val flight = stored.withNormalizedFlightIdentity().withNormalizedAviationStackTimes().let {
                if (it.preferYandexSchedule == true && it.status == FlightStatus.EXPECTED &&
                    it.statusSource == null && it.statusUpdatedAt == null) it.copy(status = null) else it
            }.let(AircraftFleetRegistry::withoutUnverifiedAge)
            (if (allowOpenSkyData) flight else flight.withoutOpenSky()).withoutExpiredPicture()
        }
    }

    fun getSavedFlights(): List<TrackedFlight> =
        readFlights(KEY_FLIGHTS).sortedBy { f -> f.departure?.scheduledInstant?.toEpochMilli() ?: 0L }

    fun getArchivedFlights(): List<TrackedFlight> = readFlights(KEY_ARCHIVED_FLIGHTS)

    /** Saved tracks do not name their source, so withdrawing the OpenSky licence clears them once. */
    suspend fun forgetOpenSkyTracks() = withContext(Dispatchers.IO) {
        storeMutex.withLock {
            val active = getSavedFlights().map { it.copy(skyPath = null, skyAttempt = null) }
            val archived = getArchivedFlights().map { it.copy(skyPath = null, skyAttempt = null) }
            prefs.edit {
                if (!isWriteBlockedByDamaged(KEY_FLIGHTS)) putString(KEY_FLIGHTS, gson.toJson(active))
                if (!isWriteBlockedByDamaged(KEY_ARCHIVED_FLIGHTS)) putString(KEY_ARCHIVED_FLIGHTS, gson.toJson(archived))
            }
        }
    }

    fun getNotifyAirports(): Boolean = prefs.getBoolean(KEY_NOTIFY_AIRPORTS, true)
    fun setNotifyAirports(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_NOTIFY_AIRPORTS, enabled) }
        SkyGuardWorker.syncMonitorSchedule(appContext, this)
    }

    fun getLiveMetricStyle(): Boolean = prefs.getBoolean(KEY_LIVE_METRIC_STYLE, false)
    fun setLiveMetricStyle(enabled: Boolean) = prefs.edit { putBoolean(KEY_LIVE_METRIC_STYLE, enabled) }

    fun getLiveStatusBarEnabled(): Boolean = prefs.getBoolean(SkyGuardNotifications.KEY_LIVE_STATUS_BAR, true)
    fun setLiveStatusBarEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(SkyGuardNotifications.KEY_LIVE_STATUS_BAR, enabled) }
        FlightLiveNotifications.syncLiveWorkerSchedule(appContext, if (enabled) getSavedFlights() else emptyList(), liveEnabled = enabled)
    }

    fun getFlightAlertMode(): FlightAlertMode =
        FlightAlertMode.fromPref(prefs.getString(SkyGuardNotifications.KEY_FLIGHT_ALERT_MODE, null))
    fun setFlightAlertMode(mode: FlightAlertMode) =
        prefs.edit { putString(SkyGuardNotifications.KEY_FLIGHT_ALERT_MODE, mode.prefValue) }

    fun getAlertVibrationEnabled(): Boolean = prefs.getBoolean(SkyGuardNotifications.KEY_ALERT_VIBRATION, true)
    fun setAlertVibrationEnabled(enabled: Boolean) = prefs.edit { putBoolean(SkyGuardNotifications.KEY_ALERT_VIBRATION, enabled) }

    private data class AppBackup(
        val flights: List<TrackedFlight?>?,
        val archivedFlights: List<TrackedFlight?>?,
        val boardingPasses: List<BoardingPass?>?,
        val subscribedAirports: List<String?>?,
        val profileLoungeCodes: List<ProfileLoungeCode?>? = null,
        val travelWalletItems: List<TravelWalletItem?>? = null,
        val baggageItems: List<BaggageItem?>? = null,
        val trips: List<PassengerTrip?>? = null,
        val favoriteAirports: List<String?>? = null,
        val reminders: List<TripReminder?>? = null,
        /** Client links with their owner keys. Without them a link cannot be changed after a reinstall. */
        val clientLinks: Map<String, String?>? = null,
        /** Records the app could not read, as raw text. Import ignores them. */
        val damaged: Map<String, List<String>>? = null,
        val schemaVersion: Int? = 6,
        val timestamp: Long = System.currentTimeMillis(),
    )

    fun exportBackupJson(): String {
        val journeys = getTrips()
        return gson.toJson(
        AppBackup(
            flights = getSavedFlights(),
            archivedFlights = getArchivedFlights(),
            boardingPasses = getSavedBoardingPasses(),
            subscribedAirports = getSubscribedAirports().toList(),
            profileLoungeCodes = getProfileLoungeCodes(),
            travelWalletItems = TravelWalletStore.load(appContext),
            baggageItems = BaggageStore.loadAll(appContext),
            trips = journeys,
            reminders = getTripReminders().filter { reminder -> journeys.any { it.id == reminder.tripId } },
            favoriteAirports = getFavoriteAirports().toList(),
            clientLinks = exportClientLinks(appContext).takeIf { it.isNotEmpty() },
            damaged = DamagedRecords.all(appContext).takeIf { it.isNotEmpty() },
        )
    )
    }

    private fun parseBackup(json: String): AppBackup? {
        val backup = runCatching { gson.fromJson(json, AppBackup::class.java) }.getOrNull() ?: return null
        if (backup.schemaVersion != null && backup.schemaVersion !in 1..6) return null
        val rawFlights = backup.flights ?: return null
        val rawArchived = backup.archivedFlights ?: return null
        val rawPasses = backup.boardingPasses ?: return null
        val subscriptions = backup.subscribedAirports ?: return null
        val flights = BackupSanitizer.sanitizeFlights(rawFlights) ?: return null
        val archived = BackupSanitizer.sanitizeFlights(rawArchived) ?: return null
        val passes = BackupSanitizer.sanitizePasses(rawPasses) ?: return null
        if (subscriptions.any { !AviationRegistry.isValidIata(it) } ||
            backup.favoriteAirports?.any { !AviationRegistry.isValidAirportCode(it) } == true
        ) return null
        val cleanLounges = BackupSanitizer.sanitizeLounges(backup.profileLoungeCodes)
        val trips = backup.trips
        if (trips != null && (trips.size > 100 || trips.any { trip ->
                trip == null || !runCatching { trip.isValidTrip() }.getOrDefault(false)
            } || trips.map { it?.id }.distinct().size != trips.size)
        ) return null
        val cleanReminders = backup.reminders?.let { reminders ->
            @Suppress("SENSELESS_COMPARISON")
            if (reminders.size > 250 || reminders.map { it?.id }.distinct().size != reminders.size ||
                reminders.any { row -> row == null || row.id.isNullOrBlank() || row.kind == null || row.basis == null ||
                    trips.orEmpty().none { it?.id == row.tripId } }) return null
            reminders
        }
        return backup.copy(
            flights = flights,
            archivedFlights = archived,
            boardingPasses = passes,
            profileLoungeCodes = cleanLounges,
            reminders = cleanReminders,
        )
    }

    fun inspectBackup(json: String): String? = parseBackup(json)?.let { backup ->
        listOfNotNull(
            appContext.getString(R.string.backup_items, backup.flights.orEmpty().size,
                backup.archivedFlights.orEmpty().size, backup.boardingPasses.orEmpty().size),
            backup.profileLoungeCodes?.let { appContext.getString(R.string.backup_lounge_items, it.size) },
            backup.travelWalletItems?.let { appContext.getString(R.string.tw_backup_items, it.size) },
            backup.baggageItems?.let { appContext.getString(R.string.backup_baggage_items, it.size) },
            backup.reminders?.let { tr("Напоминания · ", "Reminders · ") + it.size },
            backup.trips?.let { appContext.getString(R.string.backup_trip_items, it.size) },
            validClientLinks(backup.clientLinks).size.takeIf { it > 0 && !Edition.play }?.let { tr("Ссылки клиентов · ", "Client links · ") + it },
        ).joinToString(" · ")
    }

    suspend fun importBackupJson(json: String): Boolean = withContext(Dispatchers.IO) {
        val backup = parseBackup(json) ?: return@withContext false
        // A track in the file may come from OpenSky, so it needs the licence confirmed on this phone.
        val keepTracks = prefs.getBoolean(KEY_OPENSKY_LICENSE, false)
        fun imported(list: List<TrackedFlight?>?) = list.orEmpty().filterNotNull().map {
            if (keepTracks) it else it.withoutOpenSky().copy(skyPath = null, skyAttempt = null)
        }
        val flights = imported(backup.flights)
        val archived = imported(backup.archivedFlights)
        val passes = backup.boardingPasses.orEmpty()
        val subscriptions = backup.subscribedAirports.orEmpty()
        val loungeCodes = backup.profileLoungeCodes

        storeMutex.withLock {
            prefs.edit {
                putString(KEY_FLIGHTS, gson.toJson(flights))
                putString(KEY_ARCHIVED_FLIGHTS, gson.toJson(archived))
                putString(KEY_BOARDING_PASSES, gson.toJson(passes))
                putStringSet(KEY_SUBS, subscriptions.filterNotNull().toSet())
                // Старые файлы не содержат этот раздел. Локальный профиль нужно сохранить.
                backup.favoriteAirports?.let { favs ->
                    putStringSet(KEY_FAVORITE_AIRPORTS, favs.filterNotNull().map { it.trim().uppercase() }.toSet())
                }
                if (loungeCodes != null) putString(KEY_PROFILE_LOUNGE_CODES, gson.toJson(loungeCodes))
                backup.travelWalletItems?.let { raw ->
                    TravelWalletStore.replaceAll(appContext, raw.filterNotNull())
                }
                backup.baggageItems?.let { raw ->
                    BaggageStore.saveAll(appContext, raw.filterNotNull())
                }
                backup.trips?.let { putString(KEY_TRIPS, gson.toJson(it)) }
                backup.reminders?.let { putString(KEY_TRIP_REMINDERS, gson.toJson(it)) }
            }
        }
        runCatching { restoreClientLinks(appContext, backup.clientLinks) }
            .onFailure { Log.w("SkyObs", "Client links were not restored", it) }
        runCatching { scheduleClientLinks(appContext) }
        runCatching { updateSkyWidgets(appContext) }
        true
    }

    fun getAirportPersonal(iata: String): AirportPersonal {
        val raw = prefs.getString("airport_personal_$iata", null) ?: return AirportPersonal()
        return runCatching { gson.fromJson(raw, AirportPersonal::class.java) }.getOrNull() ?: AirportPersonal()
    }

    suspend fun updateAirportPersonal(iata: String, transform: (AirportPersonal) -> AirportPersonal): AirportPersonal =
        withContext(Dispatchers.IO) {
            if (!AviationRegistry.isValidIata(iata)) return@withContext AirportPersonal()
            storeMutex.withLock {
                val updated = transform(getAirportPersonal(iata))
                prefs.edit { putString("airport_personal_$iata", gson.toJson(updated)) }
                updated
            }
        }

    @Suppress("SENSELESS_COMPARISON")
    fun getTripReminders(): List<TripReminder> = readStored(KEY_TRIP_REMINDERS, TripReminder::class.java) { row ->
        row.takeIf { it.id.isNotBlank() && it.tripId.isNotBlank() && it.kind != null && it.basis != null }
    }

    suspend fun updateTripReminders(transform: (List<TripReminder>) -> List<TripReminder>): List<TripReminder> =
        withContext(Dispatchers.IO) {
            storeMutex.withLock {
                val previous = getTripReminders()
                val updated = transform(previous).distinctBy(TripReminder::id)
                if (updated.size > 250) return@withLock previous
                if (updated != previous) prefs.edit { putString(KEY_TRIP_REMINDERS, gson.toJson(updated)) }
                updated
            }
        }

    suspend fun syncTripReminders() = TripReminderScheduler.sync(appContext)

    fun getTrips(): List<PassengerTrip> =
        readStored(KEY_TRIPS, PassengerTrip::class.java) { trip -> trip.takeIf { it.isValidTrip() } }

    suspend fun updateTrips(transform: (List<PassengerTrip>) -> List<PassengerTrip>): List<PassengerTrip> =
        withContext(Dispatchers.IO) {
            storeMutex.withLock {
                val previous = getTrips()
                val updated = transform(previous)
                if (updated.size > 100 || updated.any { !it.isValidTrip() } ||
                    updated.map(PassengerTrip::id).distinct().size != updated.size
                ) return@withLock previous
                if (updated != previous) {
                    prefs.edit { putString(KEY_TRIPS, gson.toJson(updated)) }
                    runCatching { SkyGuardTransferWidget().updateAll(appContext) }
                }
                updated
            }
        }

    internal suspend fun importTrackedFlights(chosen: List<TrackedFlight>) = withContext(Dispatchers.IO) {
        storeMutex.withLock {
            require(chosen.size in 1..64)
            val archive = getArchivedFlights()
            val flights = getSavedFlights().toMutableList()
            for (input in chosen) {
                val matches = (flights + archive).filter { it.importMatches(input) }
                val saved = matches.singleOrNull { it.id == input.id } ?: matches.singleOrNull()
                val flight = saved ?: run {
                    require(matches.isEmpty())
                    input.withUniqueInstanceId((flights + archive).mapTo(mutableSetOf(), TrackedFlight::id))
                        .also { flights.add(it) }
                }
            }
            prefs.edit { putString(KEY_FLIGHTS, gson.toJson(flights)) }
            flights.toList() to archive
        }
    }

    internal suspend fun syncJournal(before: List<JournalLeg>, after: List<JournalLeg>, undo: List<JournalLeg>?): List<TrackedFlight> =
        withContext(Dispatchers.IO) {
            val incoming = after.filter { it.planned == true }.mapNotNull { it.trackingFlight() }
            val wanted = incoming.map { it.legKey }.toSet()
            val removed = before.filter { it.planned == true }.mapNotNull { it.trackingFlight()?.legKey }.toSet() - wanted
            val records = after.map { gson.toJson(it) }.toSet()
            require(records.size == after.size)
            val snapshot = undo?.map { gson.toJson(it) }?.toSet()
            val plansChanged = before.filter { it.planned == true }.toSet() != after.filter { it.planned == true }.toSet()
            updateFlights(journalWrite = records to snapshot) { list ->
                if (!plansChanged) return@updateFlights list
                val tripIds = getTrips().flatMap { it.legs }.map { it.id }.toSet()
                val now = System.currentTimeMillis()
                val kept = list.filterNot { flight ->
                    flight.journalOwner != null && flight.journalOwner == flight.legKey &&
                        flight.legKey in removed && !flight.isPinnedForWidget && flight.id !in tripIds &&
                        flight.passengerDeadlines == null && flight.departure?.scheduledInstant?.toEpochMilli()?.let { it > now } == true &&
                        flight.status?.isFinal != true && !flight.hasDeparted(now)
                }
                val byId = incoming.associateBy { it.legKey }
                val updated = kept.map { saved ->
                    val next = byId[saved.legKey]
                    if (next != null && saved.journalOwner == saved.legKey && saved.scheduleSource == MANUAL_SCHEDULE_SOURCE &&
                        saved.statusUpdatedAt == null && saved.id !in tripIds && !saved.isPinnedForWidget && !saved.hasDeparted(now))
                        saved.copy(departure = next.departure, arrival = next.arrival)
                    else saved
                }
                val known = updated.mapTo(mutableSetOf()) { it.legKey }
                updated + incoming.filter { f -> known.add(f.legKey) && updated.none { it.sameFlightMovement(f) } }
            }.also { scheduleAirborne(it) }
        }

    suspend fun addFlight(flight: TrackedFlight): List<TrackedFlight> =
        withContext(Dispatchers.IO) {
            val initialReg = normalizeRegKey(flight.aircraftReg.orEmpty())
            if (initialReg.isNotBlank() && !flight.isDemo) {
                val key = "notified_aircraft_${flight.id}"
                val sent = prefs.getStringSet(key, emptySet()).orEmpty()
                if (initialReg !in sent) prefs.edit { putStringSet(key, sent + initialReg) }
            }
            updateFlights { list -> upsertFlight(list, flight).map { saved ->
                if (saved.journalOwner != null && saved.legKey == flight.legKey) saved.copy(journalOwner = null) else saved
            } }.also {
                scheduleAirborne(it)
                SkyGuardWorker.syncMonitorSchedule(appContext, this@SkyGuardRepository)
            }
        }

    suspend fun enrichDocumentFlight(targetIdOrKey: String, candidate: TrackedFlight): List<TrackedFlight> =
        updateFlights { list ->
            list.map { saved ->
                if (saved.id == targetIdOrKey || (saved.legKey == targetIdOrKey && saved.sameFlightIdentity(candidate))) {
                    mergeFresh(saved, candidate)
                } else saved
            }
        }

    suspend fun setManualTracking(
        flightId: String,
        modeS: String?,
        callsign: String?,
    ): List<TrackedFlight> = updateFlights { flights ->
        flights.map { flight ->
            if (flight.id == flightId) {
                flight.copy(
                    manualModeS = modeS.openSkyHex(),
                    manualCallsign = cleanManualCallsign(callsign),
                    skyRetryAt = null,
                    skyAttempt = null,
                )
            } else flight
        }
    }

    suspend fun setPassengerDeadlines(
        flightId: String,
        airport: String,
        deadlines: PassengerDeadlineOverrides?,
    ): List<TrackedFlight> = updateFlights { flights ->
        flights.map { flight ->
            if (flight.id == flightId && flight.departure.airportKey() == airport) {
                flight.copy(passengerDeadlines = deadlines)
            } else flight
        }
    }

    suspend fun deleteFlight(id: String): List<TrackedFlight> = updateFlights { list ->
        list.filterNot { it.id == id }
    }.also { remaining ->
        scheduleAirborne(remaining)
        SkyGuardWorker.syncMonitorSchedule(appContext, this)
        FlightLiveNotifications.syncLiveWorkerSchedule(appContext, remaining, liveEnabled = getLiveStatusBarEnabled())
    }

    suspend fun togglePin(id: String): List<TrackedFlight> = updateFlights { list ->
        val pinNow = list.firstOrNull { it.id == id }?.isPinnedForWidget != true
        list.map { it.copy(isPinnedForWidget = if (it.id == id) pinNow else false) }
    }

    /** Применяет ответ только к той записи, с которой начиналось обновление. */
    private suspend fun mergeIntoSaved(
        snapshot: List<TrackedFlight>,
        refreshed: List<TrackedFlight>,
        detectChanges: Boolean = true,
        archiveCompleted: Boolean = false,
    ): Pair<List<TrackedFlight>, List<FlightChange>> {
        val originalById = snapshot.associateBy { it.id }
        val refreshedById = refreshed.associateBy { it.id }
        val changes = mutableListOf<FlightChange>()
        val flights = updateFlights(archiveCompleted) { current ->
            val merged = current.map { saved ->
                val original = originalById[saved.id] ?: return@map saved
                val update = refreshedById[saved.id] ?: return@map saved
                val originalWithUserFields = original.copy(
                    isPinnedForWidget = saved.isPinnedForWidget,
                    history = saved.history,
                    passengerDeadlines = saved.passengerDeadlines,
                )
                if (originalWithUserFields.withAircraftFieldsOf(saved) != saved) return@map saved
                var accepted = update.copy(
                    isPinnedForWidget = saved.isPinnedForWidget,
                    history = saved.history ?: update.history,
                    passengerDeadlines = saved.passengerDeadlines,
                )
                if (sameAircraftIdentity(saved, accepted)) {
                    accepted = accepted.copy(
                        aircraftPhotoUrl = accepted.aircraftPhotoUrl ?: saved.aircraftPhotoUrl,
                        aircraftPicture = saved.matchedPicture ?: accepted.matchedPicture,
                        photoIssue = saved.photoIssue,
                        aircraftAgeText = saved.aircraftAgeText ?: accepted.aircraftAgeText,
                        aircraftMsn = saved.aircraftMsn ?: accepted.aircraftMsn,
                        aircraftReferenceYear = saved.aircraftReferenceYear ?: accepted.aircraftReferenceYear,
                        aircraftFirstFlightDate = saved.aircraftFirstFlightDate ?: accepted.aircraftFirstFlightDate,
                        aircraftAgeSource = saved.aircraftAgeSource ?: accepted.aircraftAgeSource,
                        aircraftMetadataUpdatedAt = saved.aircraftMetadataUpdatedAt ?: accepted.aircraftMetadataUpdatedAt,
                        aircraftModel = accepted.aircraftModel ?: saved.aircraftModel,
                    )
                }
                if (detectChanges) changes += FlightChangeDetector.detect(saved, accepted, appContext).filterNot {
                    it.kind == FlightChange.Kind.STATUS && accepted.status in setOf(
                        FlightStatus.EXPECTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING, FlightStatus.CHECK_IN,
                    )
                }
                accepted
            }
            if (detectChanges) {
                val now = System.currentTimeMillis()
                val transferArchive = getArchivedFlights()
                val before = automaticAlerts(current,now,transferArchive).map { it.key }.toSet()
                automaticAlerts(merged,now,transferArchive).filter { it.key !in before }.forEach { alert ->
                    changes += FlightChange(alert.outbound.id, FlightChange.Kind.CONNECTION,
                        alert.inbound.flightNumber + " → " + alert.outbound.flightNumber,
                        appContext.getString(R.string.conn_risk, alert.outbound.flightNumber, alert.minutes))
                }
            }
            merged
        }
        return flights to changes
    }

    private suspend fun updateFlights(
        archiveCompleted: Boolean = false,
        journalWrite: Pair<Set<String>,Set<String>?>? = null,
        transform: (List<TrackedFlight>) -> List<TrackedFlight>,
    ): List<TrackedFlight> {
        val result = withContext(Dispatchers.IO) {
            storeMutex.withLock {
                val updated = transform(getSavedFlights())
                if (isWriteBlockedByDamaged(KEY_FLIGHTS)) return@withLock updated
                if (journalWrite != null) {
                    // One XML transaction for the journal, undo point and tracked plans.
                    val oldFlights = prefs.getString(KEY_FLIGHTS,null)
                    val oldJournal = prefs.getStringSet("journal",null)
                    val oldUndo = prefs.getStringSet("beforeImport",null)
                    fun write(flights:String?, rows:Set<String>?, undo:Set<String>?) = prefs.edit()
                        .putString(KEY_FLIGHTS,flights).putStringSet("journal",rows)
                        .putStringSet("beforeImport",undo).commit()
                    commitJournalSnapshot(
                        { write(gson.toJson(updated),journalWrite.first,journalWrite.second) },
                        { write(oldFlights,oldJournal,oldUndo) }
                    )
                    return@withLock updated
                }
                if (!archiveCompleted) {
                    prefs.edit { putString(KEY_FLIGHTS, gson.toJson(updated)) }
                    return@withLock updated
                }
                val archived = getArchivedFlights()
                val candidates = flightArchiveCandidates(updated, System.currentTimeMillis())
                val (completed, active) = updated.partition { it.id in candidates }
                prefs.edit {
                    putString(KEY_FLIGHTS, gson.toJson(active))
                    if (completed.isNotEmpty() && !isWriteBlockedByDamaged(KEY_ARCHIVED_FLIGHTS)) {
                        val additions = completed.map { flight ->
                            flight.copy(live = null, archivedByEstimate = true.takeIf {
                                candidates[flight.id] == FlightArchiveReason.ESTIMATED
                            })
                        }
                        putString(KEY_ARCHIVED_FLIGHTS, gson.toJson((additions + archived).distinctBy { it.id }))
                    }
                }
                active
            }
        }
        runCatching { updateSkyWidgets(appContext) }
        FlightLiveNotifications.sync(appContext, this)
        runCatching { scheduleClientLinks(appContext) }
        return result
    }



    // ---------------- Постоянные lounge-коды профиля ----------------

    fun getProfileLoungeCodes(): List<ProfileLoungeCode> =
        readStored(KEY_PROFILE_LOUNGE_CODES, ProfileLoungeCode::class.java) { code ->
            code.takeIf { it.id.isNotBlank() && it.rawValue.isNotBlank() && it.service.isNotBlank() }
        }

    suspend fun saveProfileLoungeCode(code: ProfileLoungeCode): List<ProfileLoungeCode> = storeMutex.withLock {
        val updated = (getProfileLoungeCodes().filterNot { it.id == code.id || (it.service == code.service && it.rawValue == code.rawValue) } + code).sortedByDescending { it.addedAt }
        prefs.edit { putString(KEY_PROFILE_LOUNGE_CODES, gson.toJson(updated)) }
        updated
    }

    suspend fun deleteProfileLoungeCode(id: String): List<ProfileLoungeCode> = storeMutex.withLock {
        val updated = getProfileLoungeCodes().filterNot { it.id == id }
        prefs.edit { putString(KEY_PROFILE_LOUNGE_CODES, gson.toJson(updated)) }
        updated
    }

    // ---------------- Посадочные талоны (Wallet) ----------------

    fun getSavedBoardingPasses(): List<BoardingPass> =
        readStored(KEY_BOARDING_PASSES, BoardingPass::class.java) { stored ->
            // A pass typed by hand has no barcode text and must survive a restore too.
            val kept = BackupSanitizer.sanitizePasses(listOf(stored))?.firstOrNull() ?: return@readStored null
            val pass = if (kept.rawValue.isBlank()) kept else kept.reparseLegacy()
            pass.copy(
                originalFormat = pass.safeOriginalFormat,
                displayFormat = pass.safeDisplayFormat,
                fastTrackFormat = pass.safeFastTrackFormat,
                loungeFormat = pass.safeLoungeFormat,
                source = pass.safeSource,
                passengerName = if (pass.isIataBcbp) normalizedBcbpPassengerName(pass.passengerName) else pass.passengerName,
            )
        }

    suspend fun saveBoardingPass(pass: BoardingPass): List<BoardingPass> =
        saveBoardingPasses(listOf(pass))

    suspend fun saveBoardingPasses(passes: List<BoardingPass>): List<BoardingPass> =
        updateBoardingPasses { existing ->
            val map = existing.associateBy { it.id }.toMutableMap()
            passes.forEach { fresh ->
                val prev = map[fresh.id] ?: map.values.firstOrNull { it.sameImportedPass(fresh) }
                map[prev?.id ?: fresh.id] = if (prev != null) {
                    val imported = if (prev.pkPassEncoding != null && fresh.pkPassEncoding == null) prev else fresh
                    imported.copy(
                        id = prev.id,
                        displayFormat = prev.safeDisplayFormat,
                        addedAt = prev.addedAt,
                        archivedAt = prev.archivedAt,
                        fastTrackCode = prev.fastTrackCode,
                        fastTrackFormat = prev.safeFastTrackFormat,
                        loungeAccessCode = prev.loungeAccessCode,
                        loungeFormat = prev.safeLoungeFormat,
                        loungeProvider = prev.loungeProvider,
                        previousFlightNumber = prev.previousFlightNumber,
                        previousRoute = prev.previousRoute,
                    )
                } else {
                    fresh
                }
            }
            map.values.sortedByDescending { it.addedAt }
        }

    suspend fun cycleBoardingPassFormat(id: String): List<BoardingPass> = updateBoardingPasses { list ->
        list.map { pass ->
            if (pass.id == id) pass.copy(displayFormat = pass.safeDisplayFormat.next()) else pass
        }
    }

    suspend fun setBoardingPassFormat(id: String, format: BarcodeDisplayFormat): List<BoardingPass> =
        updateBoardingPasses { list ->
            list.map { pass -> if (pass.id == id) pass.copy(displayFormat = format) else pass }
        }

    suspend fun deleteBoardingPass(id: String): List<BoardingPass> =
        updateBoardingPasses { list -> list.filterNot { it.id == id } }

    suspend fun updateBoardingPassField(id: String, transform: (BoardingPass) -> BoardingPass): List<BoardingPass> =
        updateBoardingPasses { list ->
            list.map { pass -> if (pass.id == id) transform(pass) else pass }
        }

    private suspend fun updateBoardingPasses(transform: (List<BoardingPass>) -> List<BoardingPass>): List<BoardingPass> {
        val result = storeMutex.withLock {
            val updated = transform(getSavedBoardingPasses())
            if (isWriteBlockedByDamaged(KEY_BOARDING_PASSES)) return@withLock updated
            prefs.edit { putString(KEY_BOARDING_PASSES, gson.toJson(updated)) }
            updated
        }
        FlightLiveNotifications.sync(appContext, this)
        runCatching { scheduleClientLinks(appContext) }
        return result
    }

    /** Фолбэк-модель рейса из BCBP посадочного талона (если API не вернул данные). */
    fun boardingPassToTracked(pass: BoardingPass): TrackedFlight? {
        val num = pass.flightNumber?.let(::normalizeFlightNumber)?.ifBlank { null } ?: return null
        val date = pass.flightDateIso ?: return null
        if (!AviationRegistry.isValidIata(pass.fromIata) || !AviationRegistry.isValidIata(pass.toIata)) return null
        val depAp = AviationRegistry.findAirport(pass.fromIata)
        val arrAp = AviationRegistry.findAirport(pass.toIata)
        val airline = AviationRegistry.findAirline(pass.carrierCode)
        val pk = pass.pkPassFlightFields
        // Never treat boardingTime as scheduled departure, and never fabricate an arrival time.
        val clockRegex = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
        val depClock = pk?.departureTime?.trim()?.takeIf(clockRegex::matches)
        val arrClock = pk?.arrivalTime?.trim()?.takeIf(clockRegex::matches)
        val depScheduled = depClock?.let { "${date}T$it" }
        val arrScheduled = if (depClock != null && arrClock != null) {
            val arrDay = if (arrClock <= depClock) runCatching { LocalDate.parse(date).plusDays(1).toString() }.getOrDefault(date) else date
            "${arrDay}T$arrClock"
        } else null
        return TrackedFlight(
            id = flightLegId(num, date, pass.fromIata, pass.toIata),
            flightNumber = num,
            date = date,
            airlineName = airline?.nameRu ?: pk?.carrierName,
            operatingCarrierIata = airline?.iata ?: pass.carrierCode?.takeIf { it.length == 2 },
            departure = pass.fromIata?.let {
                FlightEndpoint(
                    iata = it,
                    icao = depAp?.icao,
                    airportName = depAp?.nameRu,
                    city = depAp?.cityRu,
                    lat = depAp?.lat,
                    lon = depAp?.lon,
                    timeZoneId = depAp?.timeZoneId,
                    scheduled = depScheduled,
                    terminal = pk?.departureTerminal?.trim()?.takeIf(String::isNotBlank),
                    gate = pk?.departureGate?.trim()?.takeIf(String::isNotBlank),
                )
            },
            arrival = pass.toIata?.let {
                FlightEndpoint(
                    iata = it,
                    icao = arrAp?.icao,
                    airportName = arrAp?.nameRu,
                    city = arrAp?.cityRu,
                    lat = arrAp?.lat,
                    lon = arrAp?.lon,
                    timeZoneId = arrAp?.timeZoneId,
                    scheduled = arrScheduled,
                    terminal = pk?.arrivalTerminal?.trim()?.takeIf(String::isNotBlank),
                    gate = pk?.arrivalGate?.trim()?.takeIf(String::isNotBlank),
                )
            },
            dataSource = "Посадочный талон",
            lastUpdated = System.currentTimeMillis(),
        )
    }

    // ---------------- Открытые локальные реестры аэропортов ----------------

    private val airportRegistryMutex = AIRPORT_REGISTRY_MUTEX
    private val oagCodesMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun loadCachedAirportRegistry() = airportRegistryMutex.withLock {
        // Полный справочник читается долго, а время рейса без часового пояса аэропорта не разобрать.
        if (!AviationRegistry.airportTimeZonesLoaded.value) withContext(Dispatchers.IO) {
            runCatching { AirportSnapshot.loadCurated(appContext) }
                .onSuccess { AviationRegistry.replaceAirportData(it, complete = false) }
                .onFailure { Log.w(TAG_NET, "Bundled airport time zones unavailable", it) }
        }
        withContext(Dispatchers.IO) { OagCodeBook.load(appContext) }
        if (!AviationRegistry.hasImportedAirlines) withContext(Dispatchers.IO) {
            val airlines = runCatching { AirlineSnapshot.load(appContext) }
                .onFailure { Log.w(TAG_NET, "Bundled airline registry unavailable", it) }.getOrDefault(emptyList())
            if (airlines.isNotEmpty()) AviationRegistry.replaceAirlineData(airlines)
        }
        if (AviationRegistry.airlineBrandAccents.value.isEmpty()) withContext(Dispatchers.IO) {
            runCatching { AirlineSnapshot.loadBrandAccents(appContext) }
                .onSuccess(AviationRegistry::replaceAirlineBrandAccents)
                .onFailure { Log.w(TAG_NET, "Bundled airline accents unavailable", it) }
        }
        if (!AviationRegistry.hasImportedAirports) withContext(Dispatchers.IO) {
            val entries = loadAirportEntries()
            if (entries.isNotEmpty()) AviationRegistry.replaceAirportData(entries)
        }
    }

    private fun loadAirportEntries(): List<AirportEntry> {
        val bundled = runCatching { AirportSnapshot.load(appContext) }
            .onFailure { Log.w(TAG_NET, "Bundled airport registry unavailable", it) }.getOrDefault(emptyList())
        val cached = readAirportEntries(airportDataFile, readRunwayCounts(airportRunwaysFile))
        return AirportSnapshot.merge(cached, bundled)
    }

    private val airportDataFile = File(appContext.filesDir, "ourairports_registry.csv")
    private val airportRunwaysFile = File(appContext.filesDir, "airport_runways.csv")
    private val airportRegistryTtlMs = TimeUnit.DAYS.toMillis(180)

    suspend fun refreshAirportRegistry(): Int = airportRegistryMutex.withLock {
        if (Edition.play) withContext(Dispatchers.IO) { PlayConfig.refresh(appContext, baseClient) }
        withContext(Dispatchers.IO) {
            val airportsFresh = airportDataFile.exists() &&
                System.currentTimeMillis() - airportDataFile.lastModified() < airportRegistryTtlMs
            var updated = false
            if (!airportsFresh) {
                updated = downloadRegistryFile(
                    airportDataFile,
                    "https://davidmegginson.github.io/ourairports-data/airports.csv",
                )
            }
            val runwaysFresh = airportRunwaysFile.exists() &&
                System.currentTimeMillis() - airportRunwaysFile.lastModified() < airportRegistryTtlMs
            if (!runwaysFresh) {
                updated = downloadRegistryFile(
                    airportRunwaysFile,
                    "https://raw.githubusercontent.com/davidmegginson/ourairports-data/main/runways.csv",
                ) || updated
            }

            if (!updated && AviationRegistry.hasImportedAirports) return@withContext 0
            val entries = loadAirportEntries()
            if (entries.isNotEmpty()) AviationRegistry.replaceAirportData(entries)
            entries.size
        }
    }

    private fun downloadRegistryFile(destination: File, url: String): Boolean {
        var installed = false
        val temporary = File(destination.parentFile, destination.name + ".download")
        runCatching {
            val request = Request.Builder().url(url).get().build()
            baseClient.newCall(request).execute().use { response ->
                val body = response.body ?: return@use
                if (!response.isSuccessful) return@use
                temporary.outputStream().use { output -> body.byteStream().copyTo(output) }
                val valid = if (destination == airportDataFile) readAirportEntries(temporary, emptyMap()).isNotEmpty()
                    else readRunwayCounts(temporary).isNotEmpty()
                if (valid) {
                    java.nio.file.Files.move(
                        temporary.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    )
                    installed = true
                }
            }
        }.onFailure { Log.w(TAG_NET, "Open airport registry unavailable", it) }
        if (temporary.exists()) temporary.delete()
        return installed
    }

    private fun readRunwayCounts(file: File): Map<String, Int> =
        AirportRegistryParsers.readRunwayCounts(file)

    private fun readAirportEntries(file: File, runwayCounts: Map<String, Int>): List<AirportEntry> =
        AirportRegistryParsers.readAirportEntries(file, runwayCounts)

    // ---------------- Аэропорты: METAR + @favt_info ----------------

    fun getSubscribedAirports(): Set<String> {
        val stored = prefs.getStringSet(KEY_SUBS, DEFAULT_SUBSCRIPTIONS) ?: DEFAULT_SUBSCRIPTIONS
        return stored.mapNotNull { raw ->
            val code = raw.trim().uppercase().takeIf(AviationRegistry::isValidAirportCode) ?: return@mapNotNull null
            AviationRegistry.findAirport(code)?.lookupCode
                ?.takeIf(AviationRegistry::isValidAirportCode)
                ?: code
        }.toSet()
    }

    fun toggleAirportSubscription(iata: String): Set<String> {
        val code = iata.trim().uppercase()
        val airport = AviationRegistry.findAirport(code) ?: return getSubscribedAirports()
        val current = getSubscribedAirports().toMutableSet()
        if (!current.add(airport.lookupCode)) current.remove(airport.lookupCode)
        prefs.edit { putStringSet(KEY_SUBS, current) }
        return current
    }

    fun getFavoriteAirports(): Set<String> {
        val stored = prefs.getStringSet(KEY_FAVORITE_AIRPORTS, emptySet()).orEmpty()
        return stored.mapNotNull { raw ->
            val code = raw.trim().uppercase().takeIf(AviationRegistry::isValidAirportCode) ?: return@mapNotNull null
            AviationRegistry.findAirport(code)?.lookupCode
                ?.takeIf(AviationRegistry::isValidAirportCode)
                ?: code
        }.toSet()
    }

    fun toggleFavoriteAirport(iata: String): Set<String> {
        val code = iata.trim().uppercase()
        if (!AviationRegistry.isValidAirportCode(code)) return getFavoriteAirports()
        val normalized = AviationRegistry.findAirport(code)?.lookupCode
            ?.takeIf(AviationRegistry::isValidAirportCode)
            ?: code
        val current = getFavoriteAirports().toMutableSet()
        if (!current.add(normalized)) current.remove(normalized)
        prefs.edit { putStringSet(KEY_FAVORITE_AIRPORTS, current) }
        return current
    }

    private val airportWeatherPrefs = appContext.getSharedPreferences("skyguard_airport_weather", Context.MODE_PRIVATE)
    private data class WeatherResult<T>(val value: T?, val reading: WeatherReading)

    internal suspend fun boardingPassWeather(
        airport: AirportEntry,
        date: String?,
        includeCurrent: Boolean,
    ): BoardingAirportWeather? {
        val forecastDate = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val localToday = AirportSunCalculator.localNowForAirport(airport.timeZoneId)?.toLocalDate()
            ?: LocalDate.now(java.time.ZoneOffset.UTC)
        val availableDate = forecastDate?.takeIf { it in localToday..localToday.plusDays(4) }
        if (availableDate == null && !includeCurrent) return null
        val forecast = openMeteoFor(airport)
        if (forecast.reading.isExpired(System.currentTimeMillis())) return null
        val response = forecast.value ?: return null
        return BoardingAirportWeather(
            forecast = availableDate?.let { day ->
                response.daily.toForecastItems().firstOrNull { it.date == day.toString() }
            },
            current = response.current.takeIf { includeCurrent },
            hourly = response.hourly.takeIf { availableDate != null },
            forecastZone = response.timezone ?: airport.timeZoneId,
        )
    }

    private suspend fun openMeteoFor(airport: AirportEntry): WeatherResult<OpenMeteoForecastResponse> =
        WEATHER_CACHE_MUTEX.withLock {
            val cacheKey = "forecast_hourly_${(airport.lat * 10_000).roundToInt()}_${(airport.lon * 10_000).roundToInt()}_${airport.timeZoneId.orEmpty()}"
            val cached = airportWeatherPrefs.getString(cacheKey, null)?.let { json ->
                runCatching { gson.fromJson(json, CachedOpenMeteoForecast::class.java) }.getOrNull()
            }
            val now = System.currentTimeMillis()
            val lastAttempt = airportWeatherPrefs.getLong("attempt_$cacheKey", cached?.attemptedAt ?: 0L)
            val missing = cached?.response?.current == null || cached.issue != null
            val entry = if (!weatherDue(lastAttempt, missing, now)) {
                cached ?: CachedOpenMeteoForecast(0, null, lastAttempt, SourceIssue.UNAVAILABLE)
            } else {
                val response = try {
                    OpenMeteoClient.api.getForecast(airport.lat, airport.lon, timezone = "auto")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val received = System.currentTimeMillis()
                val entry = when {
                    response == null -> CachedOpenMeteoForecast(
                        cached?.fetchedAt ?: 0, cached?.response, now, SourceIssue.UNAVAILABLE,
                    )
                    response.current == null && response.daily?.time.isNullOrEmpty() ->
                        CachedOpenMeteoForecast(0, null, now, SourceIssue.NO_DATA)
                    else -> CachedOpenMeteoForecast(received, response, now)
                }
                airportWeatherPrefs.edit {
                    putString(cacheKey, gson.toJson(entry))
                    putLong("attempt_$cacheKey", now)
                }
                entry
            }
            val issue = entry.issue ?: SourceIssue.UNAVAILABLE.takeIf { entry.attemptedAt > entry.fetchedAt }
            val reading = weatherReading(entry.fetchedAt.takeIf { entry.response != null }, issue, System.currentTimeMillis())
            WeatherResult(entry.response.takeIf { reading.receivedAt != null }, reading)
        }

    /** Persistent per-ICAO cache shared by app refreshes and WorkManager. */
    private suspend fun fetchCachedMetars(icaoCodes: List<String>): Map<String, WeatherResult<MetarDto>> =
        WEATHER_CACHE_MUTEX.withLock {
            val validIcaoCodes = icaoCodes.filter(AviationRegistry::isValidIcao).distinct()
            if (validIcaoCodes.isEmpty()) return@withLock emptyMap()
            val now = System.currentTimeMillis()
            val reports = validIcaoCodes.associateWith { icao ->
                airportWeatherPrefs.getString("metar_$icao", null)?.let { json ->
                    runCatching { gson.fromJson(json, CachedMetarReport::class.java) }.getOrNull()
                }
            }.toMutableMap()
            val expiredCodes = reports.filterValues { cached ->
                cached == null || weatherDue(cached.attemptedAt, cached.report == null || cached.issue != null, now)
            }.keys
            if (expiredCodes.isNotEmpty()) {
                val fetched = call("AviationWeather") { weatherApi.metar(expiredCodes.joinToString(",")) }
                val failed = fetched.value == null && fetched.statusCode != 204
                val freshByIcao = fetched.value.orEmpty().filterNotNull().mapNotNull { report ->
                    report.icaoId?.trim()?.uppercase()?.let { it to report }
                }.toMap()
                airportWeatherPrefs.edit {
                    expiredCodes.forEach { icao ->
                        val previous = reports[icao]
                        val fresh = freshByIcao[icao]
                        val cache = when {
                            failed -> CachedMetarReport(now, previous?.fetchedAt ?: 0, previous?.report, SourceIssue.UNAVAILABLE)
                            fresh == null -> CachedMetarReport(now, previous?.fetchedAt ?: 0, previous?.report, SourceIssue.NO_DATA)
                            else -> CachedMetarReport(now, fetched.receivedAt ?: System.currentTimeMillis(), fresh)
                        }
                        putString("metar_$icao", gson.toJson(cache))
                        reports[icao] = cache
                    }
                }
            }
            val resultNow = System.currentTimeMillis()
            reports.mapValues { (_, cached) ->
                val issue = cached?.issue ?: SourceIssue.UNAVAILABLE.takeIf {
                    cached?.report != null && cached.attemptedAt > cached.fetchedAt
                }
                val reading = weatherReading(cached?.fetchedAt?.takeIf { cached.report != null }, issue, resultNow)
                WeatherResult(cached?.report.takeIf { reading.receivedAt != null }, reading)
            }
        }

    suspend fun fetchAirportsStatus(
        onlyIata: String? = null,
        subscribedRussianOnly: Boolean = false,
        registryAirport: AirportEntry? = null,
    ): List<AirportMonitorState> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val airportIatas = when {
            subscribedRussianOnly -> (getSubscribedAirports() + getSavedFlights()
                .filter {
                    val depMs = it.departure?.bestInstant?.toEpochMilli()
                    it.status != FlightStatus.CANCELED &&
                        !it.hasDeparted(now) &&
                        !it.hasLandedAtDestination(now) &&
                        depMs != null && depMs in now..(now + 24L * 3_600_000L)
                }
                .mapNotNull { it.departure?.iata?.trim()?.uppercase() }
                ).toList()
            onlyIata != null -> listOf(onlyIata.trim().uppercase())
            else -> (DEFAULT_AIRPORTS.map { it.iata } + getSubscribedAirports() + getFavoriteAirports()).distinct()
        }
        val airportsToFetch = airportIatas.mapNotNull { iata ->
            val explicit = registryAirport?.takeIf { it.lookupCode == iata }
            explicit?.let { ap -> AirportRef(ap.lookupCode, ap.icao, ap.cityRu, ap.nameRu, FavtNotices.russianNames(ap.lookupCode, ap.nameRu, ap.cityRu), ap.country) }
                ?: airportRef(iata)
        }.filter { !subscribedRussianOnly || it.isRussian }
        if (airportsToFetch.isEmpty()) return@withContext emptyList()

        val metars = fetchCachedMetars(airportsToFetch.map { it.icao })
        val posts = if (airportsToFetch.any { it.isRussian }) fetchFavtPosts() else null

        airportsToFetch.map { ap ->
            val metarResult = metars[ap.icao]
            val metar = metarResult?.value
            val registryEntry = registryAirport?.takeIf { it.lookupCode == ap.iata }
                ?: AviationRegistry.findAirport(ap.iata, ap.icao, ap.name)
            val forecast = registryEntry?.let { openMeteoFor(it) }
            val openMeteo = forecast?.value

            val notice = if (ap.isRussian && posts != null) FavtNotices.latest(posts, ap.russianNames) else null
            val post = notice?.first?.text
            val airspace = notice?.second
            val reopening = airspace == AirspaceStatus.OPEN
            val windMs = metar?.wspd?.let { (it * 0.5144).roundToInt() } ?: openMeteo?.current?.windSpeed?.roundToInt()
            val gustMs = metar?.wgst?.let { (it * 0.5144).roundToInt() }
            val visibility = metar?.let { parseVisibilityMeters(it.visib, it.rawOb.orEmpty()) }
            val ceiling = metar?.rawOb?.let { parseCloudCeilingMeters(it) }
            val wx = metar?.wxString?.takeIf { it.isNotBlank() }
            val wxRu = decodeMetarPhenomenaRu(wx) ?: openMeteo?.current?.weatherCode?.let { WuWeatherUtils.weatherCodeLabel(it) }

            val dailyItems = openMeteo?.daily.toForecastItems()

            val zoneId = registryEntry?.timeZoneId ?: openMeteo?.timezone
            val localNow = AirportSunCalculator.localNowForAirport(zoneId)
            val sunTimes = if (registryEntry != null && localNow != null) {
                AirportSunCalculator.forDate(registryEntry.lat, registryEntry.lon, localNow.toLocalDate(), zoneId)
            } else null
            val sunriseClock = sunTimes?.sunrise?.toString()?.take(5)
            val sunsetClock = sunTimes?.sunset?.toString()?.take(5)
            val daylightMinutes = sunTimes?.daylightMinutes
            val daylight = daylightMinutes?.let { tr("%1\$s ч %2\$s мин", "%1\$s h %2\$s min").format(java.util.Locale.ROOT, it / 60, it % 60) }
            val dayProgress = localNow?.let {
                (it.toLocalTime().toSecondOfDay() / 86_400f).coerceIn(0f, 1f)
            }

            AirportMonitorState(
                iata = registryEntry?.lookupCode ?: ap.iata,
                icao = ap.icao,
                cityName = ap.city,
                airportName = ap.name,
                airspaceStatus = airspace,
                hasAirspaceReopeningNotice = reopening,
                koverDetails = post.takeIf { airspace == AirspaceStatus.CLOSED || airspace == AirspaceStatus.RESTRICTED },
                weatherSeverity = metar?.let { weatherSeverity(wx.orEmpty(), windMs, gustMs, visibility, ceiling) },
                metarRaw = metar?.rawOb,
                metarObservedAt = metar?.reportTime,
                temperatureC = metar?.temp?.roundToInt() ?: openMeteo?.current?.temperature?.roundToInt(),
                temperatureFromMetar = metar?.temp != null,
                apparentTempC = openMeteo?.current?.apparentTemperature?.roundToInt(),
                humidityPercent = openMeteo?.current?.humidity,
                pressureHpa = openMeteo?.current?.pressure?.roundToInt(),
                windMs = windMs,
                gustMs = gustMs,
                visibilityMeters = visibility,
                cloudCeilingMeters = ceiling,
                phenomena = wx,
                phenomenaRu = wxRu,
                sunrise = sunriseClock,
                sunset = sunsetClock,
                daylightHours = daylight,
                daylightMinutes = daylightMinutes,
                forecastSummary = openMeteo?.current?.weatherCode?.let { WuWeatherUtils.weatherCodeLabel(it) },
                weatherCode = openMeteo?.current?.weatherCode,
                maxTempC = openMeteo?.daily?.temperatureMax?.firstOrNull()?.roundToInt(),
                minTempC = openMeteo?.daily?.temperatureMin?.firstOrNull()?.roundToInt(),
                weatherGlyph = openMeteo?.current?.weatherCode?.let(WuWeatherUtils::weatherCodeToGlyph),
                dailyForecast = dailyItems,
                runwaysCount = registryEntry?.runwaysCount,
                elevationMeters = registryEntry?.elevationMeters,
                timeZoneId = zoneId,
                countryCode = ap.countryCode,
                latitude = registryEntry?.lat,
                longitude = registryEntry?.lon,
                localTime = localNow?.toLocalTime()?.toString()?.take(5),
                daylightProgress = dayProgress,
                metarReading = metarResult?.reading ?: WeatherReading(issue = SourceIssue.NO_DATA),
                forecastReading = forecast?.reading ?: WeatherReading(issue = SourceIssue.NO_DATA),
            )
        }
    }

    private fun airportRef(iata: String): AirportRef? = DEFAULT_AIRPORTS.firstOrNull { it.iata == iata }
        ?: AviationRegistry.findAirport(iata)?.let { ap ->
            AirportRef(ap.lookupCode, ap.icao, ap.cityRu, ap.nameRu, FavtNotices.russianNames(ap.lookupCode, ap.nameRu, ap.cityRu), ap.country)
        }

    /**
     * Краткие статусы российских аэропортов для карточек рейсов, без запроса погоды.
     * Значение null — данных канала нет; отсутствие сообщений об аэропорте за сутки — ограничений нет.
     */
    suspend fun fetchAirspaceBriefs(codes: Collection<String>): Map<String, AirspaceStatus?> = withContext(Dispatchers.IO) {
        val airports = codes.map { it.trim().uppercase() }.distinct().mapNotNull(::airportRef).filter { it.isRussian }
        if (airports.isEmpty()) return@withContext emptyMap()
        val posts = fetchFavtPosts()
        airports.associate { ap ->
            ap.iata to posts?.takeIf { ap.russianNames.any(FavtNotices::isRussianName) }
                ?.let { FavtNotices.latest(it, ap.russianNames)?.second ?: AirspaceStatus.OPEN }
        }
    }

    /** Читает активные ограничения Росавиации только из свежего локального кэша (без сетевых запросов). */
    internal fun cachedFavtRestriction(iata: String?): AirspaceStatus? {
        val code = iata?.trim()?.uppercase()?.takeIf { it.length == 3 } ?: return null
        val posts = favtPostsCache?.takeIf { System.currentTimeMillis() - favtPostsFetchedAt in 0..TimeUnit.MINUTES.toMillis(60) }
            ?: return null
        val ap = AviationRegistry.findAirport(code)?.let {
            AirportRef(it.lookupCode, it.icao, it.cityRu, it.nameRu, FavtNotices.russianNames(it.lookupCode, it.nameRu, it.cityRu), it.country)
        } ?: airportRef(code) ?: return null
        if (!ap.isRussian) return null
        val status = FavtNotices.latest(posts, ap.russianNames)?.second ?: return null
        return status.takeIf { it == AirspaceStatus.CLOSED || it == AirspaceStatus.RESTRICTED }
    }

    /** Страницы канала до суток назад: за одну ночь сообщений бывает больше, чем помещается на первой. */
    private fun loadFavtPages(now: Long): List<FavtPost> {
        val result = mutableListOf<FavtPost>()
        var before: Long? = null
        for (page in 0 until 5) {
            val doc = runCatching {
                requestBudget.recordExternalRequest("t.me")
                Jsoup.connect("https://t.me/s/favt_info" + (before?.let { "?before=$it" } ?: ""))
                    .userAgent(Edition.userAgent("Mozilla/5.0 (Linux; Android 15)"))
                    .timeout(10_000)
                    .get()
            }.getOrElse { if (page == 0) throw it else return result }
            result += FavtNotices.parse(doc)
            val oldestId = doc.select("div.tgme_widget_message[data-post]")
                .mapNotNull { it.attr("data-post").substringAfterLast('/').toLongOrNull() }.minOrNull() ?: break
            val oldestAt = result.lastOrNull { it.at != null }?.at ?: break
            if (now - oldestAt >= TimeUnit.HOURS.toMillis(24) || oldestId <= 1 || oldestId == before) break
            before = oldestId
        }
        return result
    }

    private suspend fun fetchFavtPosts(): List<FavtPost>? = favtPostsMutex.withLock {
        val now = System.currentTimeMillis()
        val cacheAge = now - favtPostsFetchedAt
        val cached = favtPostsCache
        val fallback = cached?.takeIf { cacheAge in 0..TimeUnit.MINUTES.toMillis(30) }
        val attemptAge = now - favtPostsAttemptedAt
        if (favtPostsAttemptedAt > 0 && attemptAge in 0..TimeUnit.MINUTES.toMillis(10)) return@withLock fallback
        favtPostsAttemptedAt = now

        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                loadFavtPages(now).takeIf { it.isNotEmpty() }
            }.onFailure { Log.w(TAG_NET, "favt_info unavailable", it) }.getOrNull()
        }
        if (fresh != null) {
            favtPostsCache = fresh
            favtPostsFetchedAt = now
            fresh
        } else fallback
    }

    private fun weatherSeverity(wx: String, windMs: Int?, gustMs: Int?, visM: Int?, ceilingM: Int?): WeatherSeverity =
        WeatherParsers.weatherSeverity(wx, windMs, gustMs, visM, ceilingM)

    private fun parseVisibilityMeters(visib: Any?, raw: String): Int? =
        WeatherParsers.parseVisibilityMeters(visib, raw)

    /** Нижняя граница облачности в метрах из METAR (BKN005 -> 150м, OVC003 -> 90м, VV002 -> 60м). */
    private fun parseCloudCeilingMeters(raw: String): Int? =
        WeatherParsers.parseCloudCeilingMeters(raw)

    data class AirportRef(
        val iata: String,
        val icao: String,
        val city: String,
        val name: String,
        val russianNames: List<String>,
        val countryCode: String = "RU",
    ) {
        val isRussian: Boolean get() = countryCode.equals("RU", ignoreCase = true)
    }

    companion object {
        private val WEATHER_CACHE_MUTEX = Mutex()
        private val AIRPORT_REGISTRY_MUTEX = Mutex()
        private val favtPostsMutex = Mutex()
        private var favtPostsCache: List<FavtPost>? = null
        private var favtPostsFetchedAt = 0L
        private var favtPostsAttemptedAt = 0L
        private val refreshMutex = Mutex()
        private val inboundMutex = Mutex()
        private const val TAG_NET = "SkyGuardNet"
        private const val KEY_FLIGHTS = "tracked_flights_v2"
        private const val KEY_ARCHIVED_FLIGHTS = "archived_flights_v1"
        private const val KEY_NOTIFY_AIRPORTS = "key_notify_airports"
        private const val KEY_LIVE_METRIC_STYLE = "key_live_metric_style"
        private const val KEY_BOARDING_PASSES = "boarding_passes_v1"
        private const val KEY_TRIPS = "passenger_trips_v1"
        private const val KEY_TRIP_REMINDERS = "trip_reminders_v1"
        private const val KEY_PROFILE_LOUNGE_CODES = "profile_lounge_codes_v1"
        private const val KEY_VF_TOTAL = "variflight_calls_total_v1"
        private const val KEY_VF_MANUAL = "variflight_calls_manual_v1"
        private const val KEY_VF_LAST_AT = "variflight_calls_last_at_v1"
        private const val KEY_SUBS = "subscribed_airports_set"
        private const val KEY_FAVORITE_AIRPORTS = "favorite_airports_set"
        private const val KEY_RAPID = "key_rapidapi"
        private const val KEY_OAG = "key_oag_flight_info"
        private const val KEY_OAG_CONNECTIONS = "key_oag_connections"
        private const val KEY_OAG_MASTER = "key_oag_master"
        private const val KEY_YANDEX = "key_yandex"
        private const val KEY_YANDEX_COPYRIGHT = "yandex_copyright_json"
        private const val KEY_YANDEX_COPYRIGHT_AT = "yandex_copyright_fetched_at"
        private const val YANDEX_COPYRIGHT_CACHE_MS = 30L * 24 * 60 * 60 * 1000
        private const val YANDEX_COPYRIGHT_RETRY_MS = 6L * 60 * 60 * 1000
        internal const val KEY_OPENSKY_URL = "opensky_proxy_url"
        internal const val KEY_OPENSKY_TOKEN = "opensky_proxy_token"
        private const val KEY_OPENSKY_LICENSE = "opensky_written_license_confirmed"
        internal const val KEY_VARIFLIGHT_URL = "variflight_proxy_url"
        internal const val KEY_VARIFLIGHT_KEY = "variflight_direct_key"
        internal const val KEY_VARIFLIGHT_MCP_KEY = "variflight_mcp_key"
        internal const val KEY_VARIFLIGHT_MCP_SPLIT = "variflight_mcp_split_v1"
        internal const val KEY_VARIFLIGHT_USE_PROXY = "variflight_use_proxy"
        internal const val KEY_VARIFLIGHT_TOKEN = "variflight_proxy_token"
        internal const val OPEN_SKY_STATISTICS = "opensky_proxy"
        private const val MINUTE = 60_000L
        const val SOURCE_ADSB = "airplanes.live (ADS-B)"


        private val DEFAULT_SUBSCRIPTIONS = emptySet<String>()
        private val storeMutex = Mutex()
        private val aeroMutex = Mutex()
        private val aircraftMetaMutex = Mutex()
        private val aircraftNoticeMutex = Mutex()
        private val openDbMutex = Mutex()
        private var lastAeroRequestAt = 0L
        private var lastTar1090FailAt = 0L
        private var lastOpenSkyDbFailAt = 0L

        private const val OPENSKY_DB_URL = "https://opensky-network.org/datasets/metadata/aircraftDatabase.csv"
        private const val OPENSKY_INDEX_FILE = "opensky_aircraft_metadata_v2.tsv"
        private const val TAR1090_CSV_GZ_URL = "https://github.com/wiedehopf/tar1090-db/raw/refs/heads/csv/aircraft.csv.gz"
        private const val TAR1090_INDEX_FILE = "tar1090_aircraft_metadata_v2.tsv"
        private const val TAR1090_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val TAR1090_FAIL_COOLDOWN_MS = 15L * 60 * 1000
        private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        internal data class Tar1090Row(val normReg: String, val hex: String, val year: Int?, val model: String?)

        internal fun normalizeRegKey(raw: String): String =
            java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
                .uppercase(java.util.Locale.ROOT).replace(Regex("[^A-Z0-9]"), "")

        internal fun parseTar1090CsvLine(line: String): Tar1090Row? {
            if (line.isBlank()) return null
            val parts = line.split(';')
            if (parts.size < 6) return null
            val hex = parts[0].trim().lowercase()
            val normReg = normalizeRegKey(parts[1])
            if (normReg.isBlank() && hex.isBlank()) return null
            val year = parts[5].trim().take(4).toIntOrNull()?.takeIf { it in 1950..Year.now().value }
            val model = parts[4].trim().replace('\t', ' ').takeIf { it.isNotBlank() }
            return Tar1090Row(normReg = normReg, hex = hex, year = year, model = model)
        }

        internal fun parseAirfleetsText(text: String): AircraftMeta? {
            if (text.isBlank()) return null
            val msn = Regex("""(?:MSN|Serial number)\s*:?\s*([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)?.takeIf { it.any(Char::isDigit) }

            val flightYear = Regex("""First flight(?:\s+date)?\s*:?\s*(?:\d{1,2}/\d{1,2}/)?(\d{4})""", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val ageYears = Regex("""Age\s*:?\s*(\d+(?:\.\d+)?)\s*years?""", RegexOption.IGNORE_CASE)
                .find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt()
                ?: Regex("""(\d+(?:\.\d+)?)\s*years?""", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt()

            val ageLabel = when {
                flightYear != null && flightYear in 1950..Year.now().value -> ageFromYear(flightYear)
                ageYears != null && ageYears in 0..60 -> formatAircraftAge(ageYears)
                else -> null
            } ?: return null

            return AircraftMeta(ageLabel = ageLabel, msn = msn)
        }

        val DEFAULT_AIRPORTS = listOf(
            AirportRef("SVO", "UUEE", "Москва", "Шереметьево", listOf("Шереметьево")),
            AirportRef("DME", "UUDD", "Москва", "Домодедово", listOf("Домодедово")),
            AirportRef("VKO", "UUWW", "Москва", "Внуково", listOf("Внуково")),
            AirportRef("ZIA", "UUBW", "Москва", "Жуковский", listOf("Жуковский", "Раменское")),
            AirportRef("LED", "ULLI", "Санкт-Петербург", "Пулково", listOf("Пулково", "Санкт-Петербург")),
            AirportRef("AER", "URSS", "Сочи", "Адлер", listOf("Сочи", "Адлер")),
            AirportRef("MRV", "URMM", "Минеральные Воды", "Минеральные Воды", listOf("Минеральные Воды", "Минводы")),
            AirportRef("KZN", "UWKD", "Казань", "Казань", listOf("Казань")),
            AirportRef("SVX", "USSS", "Екатеринбург", "Кольцово", listOf("Екатеринбург", "Кольцово")),
            AirportRef("OVB", "UNNT", "Новосибирск", "Толмачево", listOf("Новосибирск", "Толмачево")),
            AirportRef("KUF", "UWWW", "Самара", "Курумоч", listOf("Самара", "Курумоч")),
            AirportRef("UFA", "UWUU", "Уфа", "Мустая Карима", listOf("Уфа")),
            AirportRef("KJA", "UNKL", "Красноярск", "Емельяново", listOf("Красноярск", "Емельяново")),
            AirportRef("TJM", "USTR", "Тюмень", "Рощино", listOf("Тюмень", "Рощино")),
            AirportRef("KGD", "UMKK", "Калининград", "Храброво", listOf("Калининград", "Храброво")),
            AirportRef("VOG", "URWW", "Волгоград", "Гумрак", listOf("Волгоград", "Гумрак")),
            AirportRef("CEK", "USCC", "Челябинск", "Баландино", listOf("Челябинск", "Баландино")),
            AirportRef("OMS", "UNOO", "Омск", "Центральный", listOf("Омск")),
            AirportRef("IRK", "UIII", "Иркутск", "Иркутск", listOf("Иркутск")),
            AirportRef("VVO", "UHWW", "Владивосток", "Кневичи", listOf("Владивосток", "Кневичи")),
        )



        /** Свежие данные + сохраняем пользовательские поля и то, чего новый источник не прислал. */
        internal fun sameAircraftIdentity(a: TrackedFlight, b: TrackedFlight): Boolean {
            val aReg = a.aircraftReg?.let(::normalizeRegKey)?.takeIf(String::isNotBlank)
            val bReg = b.aircraftReg?.let(::normalizeRegKey)?.takeIf(String::isNotBlank)
            val aHex = a.aircraftModeS.openSkyHex()
            val bHex = b.aircraftModeS.openSkyHex()
            if (aReg != null && bReg != null && aReg != bReg) return false
            if (aHex != null && bHex != null && aHex != bHex) return false
            return (aReg != null && aReg == bReg) || (aHex != null && aHex == bHex)
        }

        internal fun applyRadarObservation(flight: TrackedFlight, observation: AdsbAircraftDto, now: Long): TrackedFlight {
            val lat = observation.lat ?: return flight
            val lon = observation.lon ?: return flight
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return flight
            val altitude = observation.altBaro
            val onGround = (altitude as? String)?.equals("ground", true) == true
            val updated = TrackedFlight(
                id = flight.id,
                flightNumber = flight.flightNumber,
                aircraftReg = observation.r?.trim()?.takeIf(String::isNotBlank),
                aircraftModeS = observation.hex?.trim()?.lowercase()?.takeIf { it.matches(Regex("[a-f0-9]{6}")) },
                aircraftModel = observation.desc?.takeIf(String::isNotBlank) ?: observation.t,
                live = LiveTelemetry(
                    lat = lat,
                    lon = lon,
                    altitudeM = if (onGround) 0 else (altitude as? Number)?.toDouble()?.let { (it * 0.3048).roundToInt() },
                    speedKmh = observation.gs?.let { (it * 1.852).roundToInt() },
                    headingDeg = observation.track,
                    squawk = observation.squawk,
                    onGround = onGround,
                    source = SOURCE_ADSB,
                    fetchedAt = now,
                ),
            )
            val merged = mergeFresh(flight, updated)
            val year = observation.year?.trim()?.toIntOrNull()
            return if (merged.ageLabel == null && ageFromYear(year) != null) {
                merged.copy(aircraftReferenceYear = year, aircraftAgeSource = "https://airplanes.live/",
                    aircraftMetadataUpdatedAt = now)
            } else merged
        }

        internal fun needsAircraftDetails(flight: TrackedFlight): Boolean =
            !flight.hasLandedAtDestination() &&
            (!flight.aircraftReg.isNullOrBlank() || !flight.aircraftModeS.isNullOrBlank()) &&
                (flight.ageLabel.isNullOrBlank() ||
                    (flight.aircraftAgeSource.isNullOrBlank() && flight.aircraftDetails?.sourceUrl != null) ||
                    (!flight.aircraftReg.isNullOrBlank() && flight.matchedPicture == null && flight.providerPhoto == null))

        internal fun applyAircraftMeta(flight: TrackedFlight, meta: AircraftMeta): TrackedFlight =
            flight.copy(
                aircraftAgeText = meta.resolvedAge ?: flight.aircraftAgeText?.takeIf(String::isNotBlank),
                aircraftReferenceYear = meta.referenceYear ?: flight.aircraftReferenceYear,
                aircraftFirstFlightDate = meta.firstFlightDate ?: flight.aircraftFirstFlightDate,
                aircraftAgeSource = meta.sourceUrl ?: flight.aircraftAgeSource,
                aircraftMetadataUpdatedAt = meta.checkedAt ?: flight.aircraftMetadataUpdatedAt,
                aircraftMsn = flight.aircraftMsn?.takeIf(String::isNotBlank) ?: meta.msn,
                aircraftModel = flight.aircraftModel?.takeIf(String::isNotBlank) ?: meta.model,
            )

        private fun TrackedFlight.withAircraftFieldsOf(other: TrackedFlight): TrackedFlight = copy(
            aircraftModel = other.aircraftModel,
            aircraftPhotoUrl = other.aircraftPhotoUrl,
            photoIssue = other.photoIssue,
            aircraftPicture = other.matchedPicture,
            aircraftAgeText = other.aircraftAgeText,
            aircraftMsn = other.aircraftMsn,
            aircraftReferenceYear = other.aircraftReferenceYear,
            aircraftFirstFlightDate = other.aircraftFirstFlightDate,
            aircraftAgeSource = other.aircraftAgeSource,
            aircraftMetadataUpdatedAt = other.aircraftMetadataUpdatedAt,
        )

        internal fun upsertFlight(flights: List<TrackedFlight>, incoming: TrackedFlight): List<TrackedFlight> {
            val normalizedIncoming = incoming.withNormalizedFlightIdentity()
            val candidates = (flights.filter { it.sameFlightInstanceCandidate(normalizedIncoming) } +
                flights.filter { it.canComplete(normalizedIncoming) || normalizedIncoming.canComplete(it) })
                .distinctBy(TrackedFlight::id)
            val existing = candidates.singleOrNull()
            if (existing == null) {
                val unique = normalizedIncoming.withUniqueInstanceId(flights.mapTo(mutableSetOf(), TrackedFlight::id))
                return flights + unique
            }
            val update = mergeFresh(existing, normalizedIncoming)
            return flights.map { saved ->
                if (saved.id == existing.id) update.copy(
                    pendingArrivalLookup = if (update.hasCompleteLeg) false else existing.pendingArrivalLookup,
                ) else saved
            }
        }

        internal fun selectTrackedRefreshTargets(
            snapshot: List<TrackedFlight>,
            targetFlightId: String?,
        ): List<TrackedFlight> {
            val cleanId = targetFlightId?.trim()?.takeIf(String::isNotEmpty) ?: return snapshot
            return snapshot.filter { it.id == cleanId }
        }

        internal fun mergeFresh(old: TrackedFlight, fresh: TrackedFlight): TrackedFlight {
            val hasFreshIdentity = !fresh.aircraftReg.isNullOrBlank() || fresh.aircraftModeS.openSkyHex() != null
            val hasOldIdentity = !old.aircraftReg.isNullOrBlank() || !old.aircraftModeS.isNullOrBlank()
            val delayed = fresh.isOlderSnapshotThan(old)
            val conflict = hasFreshIdentity && hasOldIdentity && !sameAircraftIdentity(old, fresh)
            val aircraft = if (delayed && conflict) old else fresh
            val replaced = conflict && !delayed
            val previous = old.takeUnless { replaced }
            val latestAttempt = listOfNotNull(aircraft.skyAttempt, previous?.skyAttempt).maxByOrNull { it.time }
            val decision = decideStatus(old, fresh)
            val statusObservations = decision.observations
            val winningStatus = decision.winner
            val freshStatusWins = decision.incomingWins
            val freshStatusCheckSucceeded = fresh.statusUpdatedAt != null &&
                (old.statusUpdatedAt == null || fresh.statusUpdatedAt >= old.statusUpdatedAt) && fresh.statusIssue == null

            fun schedulePriority(source: String?): Int = when (source?.trim()?.lowercase()) {
                MANUAL_SCHEDULE_SOURCE.lowercase() -> 100
                "yandex.расписания", "yandex", "oag flight info" -> 80
                "variflight" -> 70
                "aerodatabox" -> 60
                "aviationstack" -> 50
                else -> 10
            }
            val freshHasSchedule = fresh.scheduleSource != null || fresh.scheduleUpdatedAt != null
            val scheduleIsNewer = when {
                !freshHasSchedule -> false
                old.scheduleUpdatedAt == null && fresh.scheduleUpdatedAt != null -> true
                old.scheduleUpdatedAt != null && fresh.scheduleUpdatedAt != null && fresh.scheduleUpdatedAt != old.scheduleUpdatedAt ->
                    fresh.scheduleUpdatedAt > old.scheduleUpdatedAt
                else -> schedulePriority(fresh.scheduleSource) >= schedulePriority(old.scheduleSource)
            }
            val oldIsYandexSchedule = old.preferYandexSchedule == true || old.dataSource.orEmpty().startsWith("Яндекс")
            val keepPublishedTimes = fresh.preferYandexSchedule != true && fresh.statusSource != null &&
                oldIsYandexSchedule && old.sameRoute(fresh)
            val keepManualSchedule = old.scheduleSource == MANUAL_SCHEDULE_SOURCE &&
                fresh.scheduleSource != MANUAL_SCHEDULE_SOURCE
            val preserveScheduledTimes = keepPublishedTimes || keepManualSchedule || (freshHasSchedule && !scheduleIsNewer)
            fun mergeEndpoint(saved: FlightEndpoint?, incoming: FlightEndpoint?): FlightEndpoint? {
                val registrySaved = saved.withRegistryAirportCodes()
                val registryIncoming = incoming.withRegistryAirportCodes()
                if (registryIncoming == null || registrySaved == null) return registryIncoming ?: registrySaved
                if (registryIncoming.hasAirportIdentityConflict()) return registrySaved
                if (registrySaved.hasAirportIdentityConflict()) return registryIncoming
                val savedAirport = registrySaved.airportKey()
                val incomingAirport = registryIncoming.airportKey()
                if (savedAirport != null && incomingAirport != null && savedAirport != incomingAirport) return if (delayed && !scheduleIsNewer) registrySaved else registryIncoming
                var merged = registryIncoming.mergeMissingFrom(registrySaved, protectLegacyAssignments = old.statusSource != null)
                if (preserveScheduledTimes && (!registrySaved.scheduled.isNullOrBlank() || !registrySaved.scheduledUtc.isNullOrBlank())) {
                    merged = merged.copy(scheduled = registrySaved.scheduled, scheduledUtc = registrySaved.scheduledUtc)
                }
                if (delayed) merged = merged.copy(
                    gate = registrySaved.displayGate ?: merged.gate,
                    gateEvidence = if (registrySaved.displayGate != null) registrySaved.gateEvidence else merged.gateEvidence,
                    terminal = knownTerminal(registrySaved.terminal) ?: merged.terminal,
                    terminalEvidence = if (knownTerminal(registrySaved.terminal) != null) registrySaved.terminalEvidence else merged.terminalEvidence,
                    baggageBelt = registrySaved.baggageBelt?.takeIf(String::isNotBlank) ?: merged.baggageBelt,
                    checkInDesk = registrySaved.checkInDesk?.takeIf(String::isNotBlank) ?: merged.checkInDesk,
                )
                val incomingStatusUnknown = fresh.status == null || fresh.status == FlightStatus.UNKNOWN
                val savedWasDelayed = old.status == FlightStatus.DELAYED ||
                    (registrySaved.delayMinutes ?: 0) > 0 ||
                    (registrySaved.revisedInstant != null && registrySaved.scheduledInstant != null &&
                        registrySaved.revisedInstant!!.isAfter(registrySaved.scheduledInstant))
                val keepSavedDelay = savedWasDelayed &&
                    registrySaved.revisedInstant != null &&
                    registryIncoming.actualInstant == null &&
                    (incomingStatusUnknown || registryIncoming.revisedInstant == null)
                if (!freshStatusWins || keepSavedDelay) {
                    merged = merged.copy(
                        revised = if (registrySaved.revisedInstant != null) registrySaved.revised else merged.revised,
                        revisedUtc = if (registrySaved.revisedInstant != null) registrySaved.revisedUtc else merged.revisedUtc,
                        actual = if (registrySaved.actualInstant != null) registrySaved.actual else merged.actual,
                        actualUtc = if (registrySaved.actualInstant != null) registrySaved.actualUtc else merged.actualUtc,
                        apiDelayMinutes = registrySaved.apiDelayMinutes ?: merged.apiDelayMinutes,
                    )
                }
                return merged
            }
            return fresh.copy(
                id = old.id,
                flightNumber = old.flightNumber,
                date = fresh.date ?: old.date,
                dataSource = fresh.dataSource ?: old.dataSource,
                lastUpdated = listOfNotNull(old.lastUpdated, fresh.lastUpdated).maxOrNull(),
                scheduleUpdatedAt = if (preserveScheduledTimes) old.scheduleUpdatedAt ?: fresh.scheduleUpdatedAt else fresh.scheduleUpdatedAt ?: old.scheduleUpdatedAt,
                scheduleSource = if (preserveScheduledTimes) old.scheduleSource ?: fresh.scheduleSource else fresh.scheduleSource ?: old.scheduleSource,
                statusSource = winningStatus?.source ?: fresh.statusSource ?: old.statusSource,
                statusUpdatedAt = winningStatus?.observedAt ?: fresh.statusUpdatedAt ?: old.statusUpdatedAt,
                statusIssue = if (freshStatusWins || freshStatusCheckSucceeded) fresh.statusIssue else old.statusIssue ?: fresh.statusIssue,
                statusAttemptedAt = listOfNotNull(old.statusAttemptedAt, fresh.statusAttemptedAt).maxOrNull(),
                statusErrorDetail = if (freshStatusWins || freshStatusCheckSucceeded) fresh.statusErrorDetail else fresh.statusErrorDetail ?: old.statusErrorDetail,
                statusObservations = statusObservations.takeIf { it.isNotEmpty() },
                statusConflictSource = if (decision.regressionBlocked) decision.conflictingSource else if (freshStatusWins) null else old.statusConflictSource,
                statusConflictAt = if (decision.regressionBlocked) (fresh.statusUpdatedAt ?: fresh.lastUpdated ?: System.currentTimeMillis()) else if (freshStatusWins) null else old.statusConflictAt,
                pendingArrivalLookup = fresh.pendingArrivalLookup ?: old.pendingArrivalLookup,
                preferYandexSchedule = if (preserveScheduledTimes) {
                    old.preferYandexSchedule ?: oldIsYandexSchedule
                } else fresh.preferYandexSchedule ?: old.preferYandexSchedule ?: oldIsYandexSchedule,
                status = winningStatus?.status ?: if (fresh.preferYandexSchedule == true) old.status ?: fresh.status else fresh.status ?: old.status,
                statusRaw = winningStatus?.statusRaw ?: if (freshStatusWins) fresh.statusRaw ?: old.statusRaw else old.statusRaw ?: fresh.statusRaw,
                airlineName = fresh.airlineName ?: old.airlineName,
                operatingCarrierIata = fresh.operatingCarrierIata ?: old.operatingCarrierIata,
                identityHistory = (old.identityHistory.orEmpty() + fresh.identityHistory.orEmpty())
                    .distinctBy { listOf(it.rawFlightNumber, it.rawCallsign, it.operatingCarrierIata, it.source) }
                    .takeLast(32),
                passengerDeadlines = fresh.passengerDeadlines ?: old.passengerDeadlines,
                aircraftReg = aircraft.aircraftReg?.takeIf(String::isNotBlank) ?: previous?.aircraftReg,
                aircraftModel = if (aircraft.preferYandexSchedule == true) {
                    previous?.aircraftModel ?: aircraft.aircraftModel
                } else aircraft.aircraftModel ?: previous?.aircraftModel,
                isPinnedForWidget = old.isPinnedForWidget,
                history = old.history,
                aircraftModeS = aircraft.aircraftModeS?.takeIf { it.openSkyHex() != null } ?: previous?.aircraftModeS,
                aircraftPhotoUrl = aircraft.aircraftPhotoUrl ?: previous?.aircraftPhotoUrl,
                locationIssue = if (aircraft.dataSource == "AeroDataBox") aircraft.locationIssue else previous?.locationIssue,
                photoIssue = aircraft.photoIssue ?: previous?.photoIssue,
                aircraftPicture = aircraft.matchedPicture ?: previous?.matchedPicture,
                aircraftAgeText = aircraft.aircraftAgeText ?: previous?.aircraftAgeText,
                aircraftMsn = aircraft.aircraftMsn ?: previous?.aircraftMsn,
                aircraftReferenceYear = aircraft.aircraftReferenceYear ?: previous?.aircraftReferenceYear,
                aircraftFirstFlightDate = aircraft.aircraftFirstFlightDate ?: previous?.aircraftFirstFlightDate,
                aircraftAgeSource = aircraft.aircraftAgeSource ?: previous?.aircraftAgeSource,
                aircraftMetadataUpdatedAt = aircraft.aircraftMetadataUpdatedAt ?: previous?.aircraftMetadataUpdatedAt,
                operationalCallsign = aircraft.operationalCallsign ?: previous?.operationalCallsign,
                callsign = aircraft.callsign ?: previous?.callsign,
                manualModeS = old.manualModeS ?: fresh.manualModeS,
                manualCallsign = old.manualCallsign ?: fresh.manualCallsign,
                live = preferredPosition(previous?.live, aircraft.live, System.currentTimeMillis()),
                lastOpenSky = listOfNotNull(aircraft.lastOpenSky, previous?.lastOpenSky).maxByOrNull { it.fetchedAt },
                skyRetryAt = if (latestAttempt != null && latestAttempt === previous?.skyAttempt) previous?.skyRetryAt else aircraft.skyRetryAt,
                skyAttempt = latestAttempt,
                journalOwner = old.journalOwner ?: fresh.journalOwner,
                skyPath = combineSamples(previous?.skyPath, aircraft.skyPath,
                    aircraft.aircraftModeS.openSkyHex() ?: previous?.aircraftModeS.openSkyHex()),
                checks = mergeChannelChecks(old.checks, fresh.checks),
                arrivalAnchor = run {
                    val nowMs = System.currentTimeMillis()
                    val resolvedStatus = winningStatus?.status ?: fresh.status ?: old.status
                    old.arrivalAnchor
                        ?: fresh.arrivalAnchor
                        ?: if (resolvedStatus == FlightStatus.ARRIVED) {
                            fresh.arrival?.actualInstant?.toEpochMilli()?.takeIf { it > 0L }
                                ?: sourceUtc(fresh.touchdownUtc, nowMs)
                                ?: sourceUtc(fresh.atGateUtc, nowMs)
                                ?: if (old.status != FlightStatus.ARRIVED && old.hasDeparted(nowMs)) {
                                    fresh.statusUpdatedAt?.takeIf { it > 0L } ?: nowMs
                                } else null
                        } else null
                },
                takeoffUtc = old.takeoffUtc ?: fresh.takeoffUtc,
                touchdownUtc = old.touchdownUtc ?: fresh.touchdownUtc,
                atGateUtc = fresh.atGateUtc ?: old.atGateUtc,
                departure = if (decision.regressionBlocked) old.departure.withRegistryAirportCodes() ?: mergeEndpoint(old.departure, fresh.departure) else mergeEndpoint(old.departure, fresh.departure),
                arrival = (if (decision.regressionBlocked) old.arrival.withRegistryAirportCodes() ?: mergeEndpoint(old.arrival, fresh.arrival) else mergeEndpoint(old.arrival, fresh.arrival))?.let { arr ->
                    val resolvedStatus = winningStatus?.status ?: fresh.status ?: old.status
                    if (resolvedStatus == FlightStatus.DIVERTED) {
                        arr.copy(
                            baggageBelt = null,
                            terminal = null,
                            terminalEvidence = null,
                            gate = null,
                            gateEvidence = null,
                            revised = null,
                            revisedUtc = null,
                            actual = null,
                            actualUtc = null,
                        )
                    } else arr
                },
                depWeather = fresh.depWeather ?: old.depWeather,
                arrWeather = fresh.arrWeather ?: old.arrWeather,
                arrivalOutlook = fresh.arrivalOutlook ?: old.arrivalOutlook,
                outlookEta = fresh.outlookEta ?: old.outlookEta,
            ).let { it.copy(changes = it.revisionsSince(old)) }
        }
    
        internal fun boardRouteHint(
            airport: String,
            boardDay: String,
            isDeparture: Boolean,
            row: AdbFidsItemDto,
            requestedDepartureDay: String,
        ): Pair<String, String>? {
            val station = airport.trim().uppercase()
            val movement = row.movement ?: return null
            val otherAirport = movement.airport ?: return null
            val other = otherAirport.iata?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata) ?: return null
            if (!AviationRegistry.isValidIata(station) || station == other) return null

            val departureDay = if (isDeparture) {
                val scheduled = movement.scheduledTime
                val zone = AviationRegistry.findAirport(station)?.timeZoneId
                airportLocalDate(scheduled?.local, scheduled?.utc, zone) ?: boardDay
            } else {
                val zone = AviationRegistry.findAirport(other)?.timeZoneId ?: otherAirport.timeZone
                airportLocalDate(row.oppositeScheduledTime, null, zone)
            }
            if (departureDay != requestedDepartureDay) return null
            return if (isDeparture) station to other else other to station
        }

        internal fun hasRecentPublishedSchedule(flight: TrackedFlight, now: Long): Boolean =
            flight.scheduleSource?.startsWith("Яндекс") == true &&
                flight.scheduleUpdatedAt?.let { now - it in 0 until FlightPolling.MANUAL_COOLDOWN } == true &&
                flight.departure?.scheduledInstant != null && flight.arrival?.scheduledInstant != null

        internal fun selectRefreshLeg(candidates: List<TrackedFlight>, original: TrackedFlight): TrackedFlight? {
            val origDep = original.departure.airportKey() ?: return null
            val origArr = original.arrival.airportKey() ?: return null
            val origDate = original.departure?.scheduledDate ?: original.date
            val origScheduled = original.departure?.scheduledInstant

            val identityPool = candidates.filter { c ->
                c.sameFlightIdentity(original) &&
                    c.departure.airportKey() == origDep &&
                    (c.arrival.airportKey() == origArr || c.status == FlightStatus.DIVERTED)
            }.distinctBy { it.movementKey() }
            if (identityPool.isEmpty()) return null

            val sameRoute = identityPool.filter { it.arrival.airportKey() == origArr }

            // 1. Exact scheduled departure match on same route
            if (origScheduled != null) {
                val exact = sameRoute.filter { it.departure?.scheduledInstant == origScheduled }
                if (exact.isNotEmpty()) return exact.singleOrNull()
            }

            // 2. Unknown scheduled departure -> unique match on same local departure date
            if (origScheduled == null) {
                val onDay = sameRoute.filter { c ->
                    val cDate = c.departure?.scheduledDate ?: c.date
                    origDate == null || cDate == origDate
                }
                if (onDay.isNotEmpty()) return onDay.singleOrNull()
            } else {
                // 3. Same local departure date, rescheduled shift (<=12h unique, or unique within 3h with >=3h margin)
                val onDay = sameRoute.filter { c ->
                    val cDate = c.departure?.scheduledDate ?: c.date
                    val cDep = c.departure?.scheduledInstant
                    origDate != null && cDate == origDate && cDep != null &&
                        java.time.Duration.between(origScheduled, cDep).abs() <= java.time.Duration.ofHours(12)
                }
                if (onDay.size == 1) return onDay.single()
                if (onDay.size > 1) {
                    val sorted = onDay.sortedBy { java.time.Duration.between(origScheduled, it.departure!!.scheduledInstant!!).abs() }
                    val d0 = java.time.Duration.between(origScheduled, sorted[0].departure!!.scheduledInstant!!).abs()
                    val d1 = java.time.Duration.between(origScheduled, sorted[1].departure!!.scheduledInstant!!).abs()
                    return if (d0 <= java.time.Duration.ofHours(3) && d1.minus(d0) >= java.time.Duration.ofHours(3)) sorted[0] else null
                }

                // 4. Cross-midnight reschedule (+-1 operating day, <=6h absolute shift -> never mixes yesterday & today 24h apart)
                val origLocalDate = origDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (origLocalDate != null) {
                    val crossMidnight = sameRoute.filter { c ->
                        val cDate = (c.departure?.scheduledDate ?: c.date)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        val cDep = c.departure?.scheduledInstant
                        cDate != null && cDep != null &&
                            kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(origLocalDate, cDate)) == 1L &&
                            java.time.Duration.between(origScheduled, cDep).abs() <= java.time.Duration.ofHours(6)
                    }
                    if (crossMidnight.size == 1) return crossMidnight.single()
                    if (crossMidnight.size > 1) return null
                }
            }

            // 5. Confirmed diversion (origin matches, destination changed with DIVERTED status)
            val diverted = identityPool.filter { c ->
                c.arrival.airportKey() != origArr && c.status == FlightStatus.DIVERTED &&
                    if (origScheduled == null) {
                        val cDate = c.departure?.scheduledDate ?: c.date
                        origDate == null || cDate == origDate
                    } else {
                        c.departure?.scheduledInstant?.let {
                            java.time.Duration.between(origScheduled, it).abs() <= java.time.Duration.ofHours(6)
                        } == true
                    }
            }
            if (diverted.size == 1) return diverted.single()
            return null
        }

        internal fun selectBoardFlight(
            candidates: List<TrackedFlight>,
            board: TrackedFlight,
            isDeparture: Boolean,
        ): TrackedFlight? {
            val known = (if (isDeparture) board.departure else board.arrival) ?: return null
            val expectedTime = known.scheduledInstant ?: return null
            val number = normalizeFlightNumber(board.flightNumber)
            if (number.isBlank()) return null

            val matches = candidates.filter { candidate ->
                val event = if (isDeparture) candidate.departure else candidate.arrival
                candidate.matchesFlightNumber(number) &&
                    AviationRegistry.isValidIata(candidate.departure?.iata) &&
                    AviationRegistry.isValidIata(candidate.arrival?.iata) &&
                    candidate.hasCompleteLeg &&
                    event.airportKey() == known.airportKey() &&
                    (board.departure.airportKey()?.let { it == candidate.departure.airportKey() } != false) &&
                    (board.arrival.airportKey()?.let { it == candidate.arrival.airportKey() } != false) &&
                    (board.date == null || board.date == candidate.date)
            }.distinctBy { it.movementKey() }
            fun event(flight: TrackedFlight) = if (isDeparture) flight.departure else flight.arrival

            val exact = matches.filter { event(it)?.scheduledInstant == expectedTime }
            if (exact.isNotEmpty()) return exact.singleOrNull()
            if (board.departure.airportKey() == null || board.arrival.airportKey() == null) return null

            return matches.filter { candidate ->
                val endpoint = event(candidate)
                endpoint?.scheduledDate == known.scheduledDate && endpoint?.scheduledInstant?.let {
                    java.time.Duration.between(expectedTime, it).abs() <= java.time.Duration.ofMinutes(5)
                } == true
            }.singleOrNull()
        }

        /** IATA and ICAO designators map to one canonical IATA flight number. */
        fun normalizeFlightNumber(raw: String): String = FlightIdentity.normalize(raw)

        fun flightTrackingKey(id: String): String {
            val carrierAndNumber = normalizeFlightNumber(id.substringBefore('_'))
            return if (carrierAndNumber.isEmpty()) id else carrierAndNumber + id.substringAfter('_', "").let { "_$it" }
        }

        private fun providerFlightNumber(raw: String): String =
            providerFlightNumberVariants(raw).firstOrNull() ?: raw
    }
}

internal data class TrialFeedback(val message: String, val verified: Boolean)
