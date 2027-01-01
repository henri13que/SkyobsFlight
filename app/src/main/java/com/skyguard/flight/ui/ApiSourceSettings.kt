package com.skyguard.flight.ui

import com.skyguard.flight.Feed
import com.skyguard.flight.FeedGroup
import com.skyguard.flight.FeedSettings

import com.skyguard.flight.tr
import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.skyguard.flight.AppModule
import com.skyguard.flight.Edition
import com.skyguard.flight.TrialSource
import com.skyguard.flight.today
import com.skyguard.flight.ui.theme.SkyTheme
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.skyguard.flight.BuildConfig
import com.skyguard.flight.OPEN_SKY_LAN_URL
import com.skyguard.flight.ApiKeys
import com.skyguard.flight.skyChannel
import com.skyguard.flight.SkyChannel
import com.skyguard.flight.ProxyConfig
import com.skyguard.flight.requiresLocalNetworkPermission
import com.skyguard.flight.R
import kotlinx.coroutines.launch

/** Источники раздела «API и ключи» в том же порядке, что на сайте. */
internal enum class ApiSource(val module: AppModule, val trial: TrialSource?) {
    OAG(AppModule.OAG, TrialSource.OAG),
    RAPID(AppModule.OAG, TrialSource.RAPID),
    SKYLINK(AppModule.SKYLINK, TrialSource.SKYLINK),
    YANDEX(AppModule.YANDEX, TrialSource.YANDEX),
    VARIFLIGHT_MCP(AppModule.VARIFLIGHT, TrialSource.VARIFLIGHT_MCP),
    VARIFLIGHT(AppModule.VARIFLIGHT, TrialSource.VARIFLIGHT),
    ADSB(AppModule.SKY, TrialSource.ADSB),
    OPENSKY(AppModule.SKY, null),
    EXTRAS(AppModule.OAG, null);

    companion object {
        /** В версии для Google Play первым идёт AeroDataBox: с него начинается подключение. */
        fun offered(play: Boolean = Edition.play): List<ApiSource> =
            if (play) listOf(RAPID) + (entries - RAPID) else entries
    }

    val title: String get() = when (this) {
        OAG -> "OAG Flight Info"
        SKYLINK -> "SkyLink"
        RAPID -> "AeroDataBox · RapidAPI"
        YANDEX -> tr("Яндекс Расписания", "Yandex Schedules")
        VARIFLIGHT_MCP -> "VariFlight MCP"
        VARIFLIGHT -> "VariFlight API"
        ADSB -> tr("ADSB.lol · без ключа", "ADSB.lol · no key")
        OPENSKY -> "OpenSky Network"
        EXTRAS -> "OAG Connections · Master Data"
    }

    fun secret(keys: ApiKeys): String = when (this) {
        OAG -> keys.oagKey
        SKYLINK -> keys.skyLinkKey
        RAPID -> keys.rapidApi
        YANDEX -> keys.yandex
        VARIFLIGHT_MCP -> keys.variFlightMcpKey
        VARIFLIGHT -> keys.variFlightKey
        ADSB -> ""
        OPENSKY -> keys.openSkyClientSecret
        EXTRAS -> keys.oagConnectionsKey + keys.oagMasterDataKey
    }

    fun forget(keys: ApiKeys): ApiKeys = when (this) {
        OAG -> keys.copy(oagKey = "")
        SKYLINK -> keys.copy(skyLinkKey = "")
        RAPID -> keys.copy(rapidApi = "")
        YANDEX -> keys.copy(yandex = "")
        VARIFLIGHT_MCP -> keys.copy(variFlightMcpKey = "")
        VARIFLIGHT -> keys.copy(variFlightKey = "")
        ADSB -> keys
        OPENSKY -> keys.copy(openSkyClientId = "", openSkyClientSecret = "")
        EXTRAS -> keys.copy(oagConnectionsKey = "", oagMasterDataKey = "")
    }
}

/** Раздел «Мои API»: выбор источника, состояние ключа, инструкция, поле ключа и пробный запрос. */
@Composable
internal fun ApiSourceSettings(
    saved: ApiKeys,
    draft: ApiKeys,
    modules: Set<AppModule>,
    onChange: (ApiKeys) -> Unit,
    onApply: (ApiKeys) -> Unit,
    onCheckOpenSky: suspend (ApiKeys) -> Int,
    onCheckVariFlight: suspend (ApiKeys) -> Int,
    onCheckConnections: suspend (String) -> String,
    onCheckMaster: suspend (String) -> String,
    onTrial: suspend (TrialSource, ApiKeys, String, String) -> com.skyguard.flight.TrialFeedback,
) {
    val available = ApiSource.offered().filter { it.module in modules }.sortedBy { it.feed.ordinal }
    SourceControls()
    EnrichmentGuide()
    if (available.isEmpty()) {
        Text(tr("Источники выключены. Включите «Поиск и табло», «Табло аэропорта» или «Где самолёт» в разделе «Модули».",
            "All sources are off. Turn on Flight search, Airport board or Aircraft position in Modules."))
        return
    }
    var chosen by rememberSaveable { mutableStateOf(available.firstOrNull { it != ApiSource.ADSB } ?: available.first()) }
    val source = chosen.takeIf { it in available } ?: available.first()
    var guide by rememberSaveable(source) { mutableStateOf(false) }
    val sky = SkyTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Источник (зелёная галочка — ключ добавлен или не нужен)", "Source (green check — key saved or not required)"), style = MaterialTheme.typography.labelLarge, color = sky.muted)
        available.filterNot { it == ApiSource.ADSB }.groupBy { it.feed.group }.forEach { (group, items) ->
            Text(group.title(), style = MaterialTheme.typography.labelLarge, color = sky.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEach { item ->
                    val selected = item == source
                    val ready = item == ApiSource.ADSB || item.secret(saved).isNotBlank()
                    val chipShape = MaterialTheme.shapes.small
                    Row(
                        Modifier.clip(chipShape).background(if (selected) sky.accent else sky.card)
                            .border(1.dp, if (selected) sky.accent else if (ready) sky.good else sky.outline, chipShape)
                            .selectable(selected, role = Role.Tab) { chosen = item }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (ready) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = tr("Подключён", "Connected"),
                                tint = if (selected) sky.onAccent else sky.good,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            item.title.substringBefore(" · "),
                            color = if (selected) sky.onAccent else sky.body,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        Text(source.feed.benefit(), style = MaterialTheme.typography.bodyMedium, color = sky.body)
        SourceBadge(source, saved, draft)
        MetroFold(tr("Как подключить и проверить", "How to connect and check"), guide) { guide = !guide }
        if (guide) SourceGuideText(source)
        if (Edition.play) SourceRulesCard(source)

        when (source) {
            ApiSource.OAG -> KeyField("OAG · Subscription Key", draft.oagKey) { onChange(draft.copy(oagKey = it)) }
            ApiSource.SKYLINK -> KeyField("SkyLink · x-api-key", draft.skyLinkKey) { onChange(draft.copy(skyLinkKey = it)) }
            ApiSource.RAPID -> KeyField("AeroDataBox · X-RapidAPI-Key", draft.rapidApi) { onChange(draft.copy(rapidApi = it)) }
            ApiSource.YANDEX -> KeyField(tr("Яндекс Расписания · API-ключ", "Yandex Schedules · API key"), draft.yandex) { onChange(draft.copy(yandex = it)) }
            ApiSource.EXTRAS -> {
                KeyField("OAG Connections · Subscription Key", draft.oagConnectionsKey) { onChange(draft.copy(oagConnectionsKey = it)) }
                CheckKey(draft.oagConnectionsKey, onCheckConnections)
                KeyField("OAG Master Data · Subscription Key", draft.oagMasterDataKey) { onChange(draft.copy(oagMasterDataKey = it)) }
                CheckKey(draft.oagMasterDataKey, onCheckMaster)
            }
            ApiSource.VARIFLIGHT_MCP -> VariFlightMcpSourceSettings(draft, onChange, onCheckVariFlight)
            ApiSource.VARIFLIGHT -> VariFlightApiSourceSettings(draft, onChange, onCheckVariFlight)
            ApiSource.OPENSKY -> OpenSkySourceSettings(draft, onChange, onCheckOpenSky)
            ApiSource.ADSB -> Unit
        }
        if (source != ApiSource.ADSB) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onApply(draft) }, enabled = draft != saved, shape = MaterialTheme.shapes.small) { Text(tr("Применить", "Apply")) }
            OutlinedButton(onClick = { onApply(source.forget(draft)) }, enabled = source.secret(saved).isNotBlank(), shape = MaterialTheme.shapes.small) {
                Text(tr("Удалить ключ", "Delete key"))
            }
        }
        source.trial?.let { trial -> TrialSearch(trial, source, draft, onTrial) }
        if (ApiSource.ADSB in available && source != ApiSource.ADSB) {
            var test by rememberSaveable { mutableStateOf(false) }
            MetroFold("ADSB.lol · ICAO24", test) { test = !test }
            if (test) TrialSearch(TrialSource.ADSB, ApiSource.ADSB, draft, onTrial)
        }
    }
}

@Composable
private fun SourceBadge(source: ApiSource, saved: ApiKeys, draft: ApiKeys) {
    val sky = SkyTheme.colors
    val stored = source.secret(saved).isNotBlank()
    val (title, detail) = when {
        source == ApiSource.ADSB -> tr("Работает без ключа", "Works without a key") to tr("Запрос только по адресу ICAO24", "Requests by ICAO24 address only")
        draft != saved -> tr("Изменения не применены", "Changes not applied") to tr("Нажмите «Применить»", "Tap Apply")
        source == ApiSource.OPENSKY && !stored && !Edition.play ->
            tr("Без ключа", "No key") to tr("Доступны только текущие позиции самолётов", "Only current aircraft positions are available")
        stored -> tr("Ключ сохранён на этом устройстве", "Key saved on this device") to tr("Проверьте его пробным запросом ниже", "Check it with a trial request below")
        else -> tr("Ключ не введён", "No key entered") to tr("Ключ сохранится после «Применить»", "The key is saved after you tap Apply")
    }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (stored || source == ApiSource.ADSB) sky.goodBg else sky.infoBg).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (stored || source == ApiSource.ADSB) {
            Icon(Icons.Default.CheckCircle, null, tint = sky.onGoodBg, modifier = Modifier.size(20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = if (stored || source == ApiSource.ADSB) sky.onGoodBg else sky.onInfoBg)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (stored || source == ApiSource.ADSB) sky.onGoodBg else sky.onInfoBg)
        }
    }
}

@Composable
private fun TrialSearch(
    trial: TrialSource,
    source: ApiSource,
    draft: ApiKeys,
    onTrial: suspend (TrialSource, ApiKeys, String, String) -> com.skyguard.flight.TrialFeedback,
) {
    val scope = rememberCoroutineScope()
    val hex = trial == TrialSource.ADSB
    val yandex = trial == TrialSource.YANDEX
    val vfMcp = trial == TrialSource.VARIFLIGHT_MCP
    var advanced by rememberSaveable(source) { mutableStateOf(false) }
    var input by rememberSaveable(source) { mutableStateOf(when {
        hex -> "406531"
        yandex -> "SVO-LED"
        vfMcp -> "TGD"
        else -> "TK2"
    }) }
    var date by rememberSaveable { mutableStateOf(today()) }
    var result by remember(source, draft, input, date) { mutableStateOf<com.skyguard.flight.TrialFeedback?>(null) }
    var running by remember(source) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().border(1.dp, SkyTheme.colors.line).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Пробный поиск", "Trial search"), style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                hex -> tr("Поиск по адресу борта, а не по номеру рейса.", "Searches by aircraft address, not by flight number.")
                yandex -> tr("Яндекс ищет по расписанию аэропортов: введите маршрут (SVO-LED) или номер рейса от хаба. Один запрос расходует квоту.", "Yandex searches airport schedules: enter a route (SVO-LED) or a flight number departing a hub. One request uses quota.")
                vfMcp -> tr("Введите код аэропорта IATA (TGD, IST) для проверки живого табло или номер рейса (TK2). Один запрос расходует лимит VariFlight MCP.", "Enter an airport IATA code (TGD, IST) to test the live board, or a flight number (TK2). One request uses VariFlight MCP quota.")
                else -> tr("Один запрос расходует квоту вашего тарифа. Рейс в список не добавляется.", "One request uses your plan's quota. The flight is not added to your list.")
            },
            style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted,
        )
        MetroFold(tr("Параметры проверки", "Test parameters"), advanced, input) { advanced = !advanced }
        if (advanced) OutlinedTextField(
            value = input, onValueChange = { input = it.take(16) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = {
                Text(when {
                    hex -> "ICAO24 · 406531"
                    yandex -> tr("Маршрут или рейс · SVO-LED / SU18", "Route or flight · SVO-LED / SU18")
                    vfMcp -> tr("Аэропорт или рейс · TGD / TK2", "Airport or flight · TGD / TK2")
                    else -> tr("Номер рейса · TK2", "Flight number · TK2")
                })
            },
        )
        if ((advanced || trial == TrialSource.SKYLINK) && !hex) DateSelector(date, { date = it })
        Button(
            onClick = {
                running = true
                result = null
                scope.launch {
                    val requestedInput = input
                    val requestedDate = date
                    try {
                        val reply = onTrial(trial, draft, requestedInput, requestedDate)
                        if (requestedInput == input && requestedDate == date) result = reply
                    } finally { running = false }
                }
            },
            enabled = !running && input.isNotBlank() && (hex || source.secret(draft).isNotBlank()),
            shape = MaterialTheme.shapes.small,
        ) {
            Text(when {
                running -> tr("Проверяю…", "Checking…")
                hex -> tr("Проверить борт", "Check aircraft")
                else -> tr("Проверить подключение", "Test connection")
            })
        }
        result?.let { feedback ->
            Text((if (feedback.verified) "✓ " else "× ") + feedback.message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (feedback.verified) SkyTheme.colors.onGoodBg else androidx.compose.material3.MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun VariFlightMcpSourceSettings(draft: ApiKeys, onChange: (ApiKeys) -> Unit, onCheck: suspend (ApiKeys) -> Int) {
    KeyField(tr("VariFlight MCP · Bearer-токен (vf_usr_…)", "VariFlight MCP · Bearer token (vf_usr_…)"), draft.variFlightMcpKey) {
        onChange(draft.copy(variFlightMcpKey = it))
    }
    val probeDraft = draft.copy(variFlightKey = "", variFlightUseProxy = false)
    val cfg = probeDraft.variFlightMcpDirect
    Text(
        tr(
            "Узел: c-gw.variflight.com · обогащение рейсов, «Усилить данные», ротация борта и живое табло по кнопке.",
            "Endpoint: c-gw.variflight.com · flight enrichment, Boost data, aircraft rotation and on-demand live boards.",
        ),
        style = MaterialTheme.typography.bodySmall,
        color = SkyTheme.colors.accent,
    )
    CheckConnection(draft.variFlightMcpKey, enabled = cfg != null) { onCheck(probeDraft) }
    if (!Edition.play) {
        val scope = rememberCoroutineScope()
        var catalogLoading by remember(draft.variFlightMcpKey) { mutableStateOf(false) }
        var catalogText by remember(draft.variFlightMcpKey) { mutableStateOf("") }
        OutlinedButton(
            onClick = {
                val targetCfg = cfg ?: return@OutlinedButton
                catalogLoading = true
                catalogText = ""
                scope.launch {
                    try {
                        val report = com.skyguard.flight.VariFlightDirectClient.inspectCatalog(targetCfg)
                        catalogText = if (report != null) com.skyguard.flight.formatMcpCatalogReport(report)
                        else tr("Не удалось получить каталог инструментов MCP. Проверьте ключ и лимит.", "Could not load MCP tool catalog. Check your key and quota.")
                    } finally { catalogLoading = false }
                }
            },
            enabled = cfg != null && !catalogLoading,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(if (catalogLoading) tr("Проверяю…", "Checking…") else tr("Проверить доступные инструменты MCP", "Check available MCP tools"))
        }
        if (catalogText.isNotBlank()) {
            Text(catalogText, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.heading)
        }
    }
}

@Composable
private fun VariFlightApiSourceSettings(draft: ApiKeys, onChange: (ApiKeys) -> Unit, onCheck: suspend (ApiKeys) -> Int) {
    KeyField(tr("VariFlight API · ключ (ai.variflight.com)", "VariFlight API · key (ai.variflight.com)"), draft.variFlightKey) {
        onChange(draft.copy(variFlightKey = it))
    }
    val probeDraft = draft.copy(variFlightMcpKey = "", variFlightUseProxy = false)
    val cfg = probeDraft.variFlightAviationDirect
    Text(
        tr(
            "Узел: ai.variflight.com · X-API-Key · поиск и резерв в «Усилить данные» (1–2 ключа через запятую).",
            "Endpoint: ai.variflight.com · X-API-Key · search and fallback in Boost data (1–2 keys separated by comma).",
        ),
        style = MaterialTheme.typography.bodySmall,
        color = SkyTheme.colors.muted,
    )
    CheckConnection(draft.variFlightKey, enabled = cfg != null) { onCheck(probeDraft) }
}

@Composable
private fun OpenSkySourceSettings(draft: ApiKeys, onChange: (ApiKeys) -> Unit, onCheck: suspend (ApiKeys) -> Int) {
    OutlinedTextField(
        value = draft.openSkyClientId, onValueChange = { onChange(draft.copy(openSkyClientId = it)) },
        label = { Text("OpenSky · Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    KeyField("OpenSky · Client Secret", draft.openSkyClientSecret) { onChange(draft.copy(openSkyClientSecret = it)) }
    OpenSkyLicense(draft, onChange)
    val direct = draft.copy(openSkyUseProxy = false)
    val valid = if (Edition.play) direct.skyChannel == SkyChannel.PERSONAL else direct.skyChannel != SkyChannel.INVALID
    if (!valid) Text(if (Edition.play) tr("Заполните оба поля.", "Fill in both fields.")
        else tr("Заполните оба поля или оставьте оба пустыми.", "Fill in both fields or leave both empty."),
        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.warn)
    CheckConnection(direct, enabled = valid && draft.openSkyLicenseConfirmed) { onCheck(direct) }
}

@Composable
private fun OpenSkyLicense(draft: ApiKeys, onChange: (ApiKeys) -> Unit) {
    CheckLine(stringResource(R.string.api_opensky_license_confirm), draft.openSkyLicenseConfirmed) {
        onChange(draft.copy(openSkyLicenseConfirmed = it))
    }
}

@Composable
private fun CheckLine(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = on, onCheckedChange = null)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CheckConnection(input: Any, enabled: Boolean, check: suspend () -> Int) {
    val scope = rememberCoroutineScope()
    var result by remember(input) { mutableStateOf<Int?>(null) }
    var running by remember(input) { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            running = true
            scope.launch { try { result = check() } finally { running = false } }
        },
        enabled = enabled && !running, shape = MaterialTheme.shapes.small,
    ) { Text(if (running) tr("Проверяю…", "Checking…") else tr("Проверить подключение", "Check connection")) }
    result?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.heading) }
}

/** Проверка ключа OAG одним запросом. Ключ для неё сохранять не нужно. */
@Composable
private fun CheckKey(key: String, check: suspend (String) -> String) {
    val scope = rememberCoroutineScope()
    var result by remember(key) { mutableStateOf("") }
    var running by remember(key) { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            running = true
            scope.launch { try { result = check(key) } finally { running = false } }
        },
        enabled = key.isNotBlank() && !running, shape = MaterialTheme.shapes.small,
    ) { Text(if (running) tr("Проверяю…", "Checking…") else tr("Проверить ключ · 1 запрос", "Check key · 1 request")) }
    if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.heading)
}

/** Вкладка режима агента: всё, что относится к своему серверу Docker. */
@Composable
internal fun AgentServerSettings(
    draft: ApiKeys,
    onChange: (ApiKeys) -> Unit,
    onCheckOpenSky: suspend (ApiKeys) -> Int,
    onCheckVariFlight: suspend (ApiKeys) -> Int,
) {
    Text(tr("Нужно, только если у вас есть свой сервер Docker. Выключенный источник работает по ключу из раздела «API и ключи».",
        "Only needed if you run your own Docker server. A source that is off here uses its key from APIs & keys."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    val viaVariFlight = draft.copy(variFlightUseProxy = true)
    ServerBlock(
        title = "VariFlight", on = draft.variFlightUseProxy, onSwitch = { onChange(draft.copy(variFlightUseProxy = it)) },
        url = draft.variFlightProxyUrl, onUrl = { onChange(draft.copy(variFlightProxyUrl = it)) },
        token = draft.variFlightProxyToken, onToken = { onChange(draft.copy(variFlightProxyToken = it)) },
        hint = tr("Токен VARIFLIGHT_PROXY_TOKEN с сервера, не ключ VariFlight.", "The VARIFLIGHT_PROXY_TOKEN from the server, not your VariFlight key."),
        ready = viaVariFlight.variFlightProxy != null,
    ) { onCheckVariFlight(viaVariFlight) }
    val viaOpenSky = draft.copy(openSkyUseProxy = true)
    ServerBlock(
        title = "OpenSky", on = draft.openSkyUseProxy, onSwitch = { onChange(draft.copy(openSkyUseProxy = it)) },
        url = draft.openSkyProxyUrl, onUrl = { onChange(draft.copy(openSkyProxyUrl = it)) },
        token = draft.openSkyProxyToken, onToken = { onChange(draft.copy(openSkyProxyToken = it)) },
        hint = tr("Источник включится после подтверждения лицензии OpenSky.", "The source turns on after you confirm the OpenSky license."),
        ready = viaOpenSky.skyChannel == SkyChannel.PROXY && draft.openSkyLicenseConfirmed,
        extra = {
            OpenSkyLicense(draft, onChange)
            if (BuildConfig.OPEN_SKY_LAN_TOKEN.isNotEmpty() &&
                (draft.openSkyProxyUrl != OPEN_SKY_LAN_URL || draft.openSkyProxyToken != BuildConfig.OPEN_SKY_LAN_TOKEN)) {
                TextButton(onClick = {
                    onChange(draft.copy(openSkyProxyUrl = OPEN_SKY_LAN_URL, openSkyProxyToken = BuildConfig.OPEN_SKY_LAN_TOKEN))
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_lan_preset)) }
            }
        },
    ) { onCheckOpenSky(viaOpenSky) }
}

@Composable
private fun ServerBlock(
    title: String,
    on: Boolean,
    onSwitch: (Boolean) -> Unit,
    url: String,
    onUrl: (String) -> Unit,
    token: String,
    onToken: (String) -> Unit,
    hint: String,
    ready: Boolean,
    extra: @Composable () -> Unit = {},
    check: suspend () -> Int,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember(url, token) { mutableStateOf<Int?>(null) }
    var running by remember(url, token) { mutableStateOf(false) }
    fun run() {
        running = true
        scope.launch { try { result = check() } finally { running = false } }
    }
    // docker.lan и другие домашние адреса с Android 17 требуют отдельного разрешения.
    val lanPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) run() else result = R.string.api_opensky_lan_permission
    }
    Column(Modifier.fillMaxWidth().border(1.dp, SkyTheme.colors.line).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CheckLine(tr("%1\$s через Docker", "%1\$s via Docker").format(java.util.Locale.ROOT, title), on, onSwitch)
        if (on) {
            OutlinedTextField(
                value = url, onValueChange = onUrl, label = { Text(tr("Адрес сервера, https://…", "Server address, https://…")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            KeyField(tr("Токен доступа к серверу", "Server access token"), token, onToken)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
            extra()
            OutlinedButton(
                onClick = {
                    val host = ProxyConfig.from(url, token)?.baseUrl?.host.orEmpty()
                    if (Build.VERSION.SDK_INT >= 37 && requiresLocalNetworkPermission(host) &&
                        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
                        lanPermission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                    } else run()
                },
                enabled = ready && !running, shape = MaterialTheme.shapes.small,
            ) { Text(if (running) tr("Проверяю…", "Checking…") else tr("Проверить подключение", "Check connection")) }
            result?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.heading) }
            if (result == R.string.api_opensky_lan_permission) TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.api_opensky_lan_settings)) }
        }
    }
}

internal val ApiSource.feed: Feed get() = Feed.valueOf(name)

@Composable
internal fun SourceControls() {
    val context = LocalContext.current
    var disabled by remember { mutableStateOf(FeedSettings.disabled) }
    var open by rememberSaveable { mutableStateOf(false) }
    MetroFold(tr("Настройки доступа", "Access settings"), open, tr("Отключение останавливает новые запросы. Ключи и сохранённые данные остаются на устройстве.", "Turning a source off stops new requests. Keys and saved data stay on this device.")) { open = !open }
    if (open) {
        Feed.entries.groupBy { it.group }.forEach { (group, items) ->
            Text(group.title(), style = MaterialTheme.typography.titleSmall)
            items.forEach { feed ->
                val label = if (feed == Feed.YANDEX) tr("Яндекс Расписания", "Yandex Schedules") else feed.label
                CheckLine(label, feed !in disabled) { on ->
                    FeedSettings.change(context, feed, on)
                    disabled = FeedSettings.disabled
                }
            }
        }
    } else {
        Text(FeedGroup.PUBLIC.title() + " · " + Feed.entries.filter { it.group == FeedGroup.PUBLIC && it !in disabled }
            .joinToString { it.label }.ifEmpty { "—" }, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
}
