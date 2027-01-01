package com.skyguard.flight

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Модули «Мой SkyObs»: тот же набор, что на сайте, кроме календаря, которого в приложении нет. */
internal fun visaAvailable(lang: String = activeUiLang()) = lang == "ru" || lang == "en"
internal fun visaScope() = tr("Только для граждан России", "For Russian citizens only")
internal fun DocsProfile.showVisaHints() = visaAvailable() && enabled && "RU" in citizenships
internal fun selectableModules() = Edition.modules.filter { it != AppModule.VISA || visaAvailable() }

internal enum class AppModule { MAP, WEATHER, GUEST, LOGOS, YANDEX, SKY, OAG, SKYLINK, VARIFLIGHT, VISA, ALERTS }

/** Источники, которые можно проверить одним запросом из настроек. */
internal enum class TrialSource { OAG, RAPID, SKYLINK, YANDEX, VARIFLIGHT, VARIFLIGHT_MCP, ADSB }

internal enum class ModulePreset(val modules: Set<AppModule>) {
    MINIMUM(emptySet()),
    TRAVEL(setOf(AppModule.MAP, AppModule.WEATHER, AppModule.GUEST, AppModule.LOGOS, AppModule.OAG, AppModule.SKYLINK, AppModule.VARIFLIGHT, AppModule.YANDEX, AppModule.SKY, AppModule.ALERTS)),
    ALL(AppModule.entries.toSet());

    /** Состав набора в этой версии приложения. */
    val available: Set<AppModule> get() = modules intersect Edition.modules.toSet()
}

/** Ключи выключенного модуля остаются в памяти телефона, но в запросах не участвуют. */
internal fun ApiKeys.forModules(on: Set<AppModule>, agent: Boolean): ApiKeys {
    var result = if (agent) this else copy(openSkyUseProxy = false, variFlightUseProxy = false)
    if (AppModule.SKYLINK !in on) result = result.copy(skyLinkKey = "")
    if (AppModule.YANDEX !in on) result = result.copy(yandex = "")
    if (AppModule.OAG !in on) result = result.copy(
        rapidApi = "", oagKey = "", oagConnectionsKey = "", oagMasterDataKey = "", oagEnabled = false,
    )
    if (AppModule.VARIFLIGHT !in on) result = result.copy(variFlightKey = "", variFlightMcpKey = "", variFlightUseProxy = false)
    if (AppModule.SKY !in on) result = result.copy(openSkyLicenseConfirmed = false)
    return result
}

/**
 * Визы и уведомления давно хранятся в своих настройках, поэтому здесь лежат только остальные модули.
 * Пока человек ничего не менял, включено всё, что работало раньше.
 */
internal object AppModules {
    private const val PREFS = "skyobs_modules"
    private const val KEY = "enabled"
    private const val AGENT = "agent"
    private val external = setOf(AppModule.VISA, AppModule.ALERTS)
    private val state = MutableStateFlow<Set<AppModule>>(Edition.modules.toSet() - external)
    @Volatile private var loaded = false

    fun parse(saved: Set<String>?): Set<AppModule> =
        saved?.mapNotNull { name -> AppModule.entries.firstOrNull { it.name == name } }?.toSet()?.minus(external)?.intersect(Edition.modules.toSet())
            ?: (Edition.modules.toSet() - external)

    fun observe(context: Context): StateFlow<Set<AppModule>> {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                val settings = prefs(context)
                val saved = settings.getStringSet(KEY, null)
                // Until 4.0.40 VariFlight used the OAG toggle. Migrate exactly once.
                val modules = parse(saved).let {
                    if (!settings.contains("independent_vf") && AppModule.OAG in it) it + AppModule.VARIFLIGHT else it
                }.let {
                    if (!settings.contains("independent_skylink") && AppModule.OAG in it) it + AppModule.SKYLINK else it
                }
                if (!settings.contains("independent_vf") || !settings.contains("independent_skylink")) settings.edit()
                    .putStringSet(KEY, modules.map { it.name }.toSet()).putBoolean("independent_vf", true).putBoolean("independent_skylink", true).apply()
                state.value = modules
                loaded = true
            }
        }
        return state.asStateFlow()
    }

    fun current(context: Context): Set<AppModule> = observe(context).value

    private val agentState = MutableStateFlow(false)
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Режим агента: свой сервер Docker. Без него сохранённые адреса и токены Docker не используются. */
    val agent: StateFlow<Boolean> = agentState.asStateFlow()

    /** Вызывается при создании репозитория. При первом запуске режим включён у тех, кто уже работал через Docker. */
    fun startAgent(context: Context, usesDocker: Boolean) {
        if (Edition.play) return
        val prefs = prefs(context)
        if (prefs.contains(AGENT)) agentState.value = prefs.getBoolean(AGENT, false) else saveAgent(context, usesDocker)
    }

    fun saveAgent(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(AGENT, on).apply()
        agentState.value = on
    }

    fun save(context: Context, modules: Set<AppModule>) {
        val own = modules - external
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY, own.map { it.name }.toSet()).putBoolean("independent_vf", true).putBoolean("independent_skylink", true).apply()
        loaded = true
        state.value = own
    }
}

@Composable
internal fun moduleOn(module: AppModule): Boolean {
    val modules by AppModules.observe(LocalContext.current).collectAsState()
    return module in modules
}
