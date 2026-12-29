package com.skyguard.flight.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyguard.flight.ApiKeys
import com.skyguard.flight.Economy
import com.skyguard.flight.ProviderQuotaObservation
import com.skyguard.flight.TrialSource
import com.skyguard.flight.formatClock
import com.skyguard.flight.today
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.launch

internal const val AERODATABOX_SIGN_UP = "https://rapidapi.com/aedbx-aedbx/api/AeroDataBox/pricing"

/** Подключение первого и единственного обязательного ключа: открыть страницу, вставить, проверить. */
@Composable
internal fun ConnectKeyDialog(
    keys: ApiKeys,
    onSave: (ApiKeys) -> Unit,
    onTrial: suspend (TrialSource, ApiKeys, String, String) -> com.skyguard.flight.TrialFeedback,
    onDismiss: () -> Unit,
) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(keys.rapidApi) }
    var number by rememberSaveable { mutableStateOf("TK2") }
    var result by remember(key,number) { mutableStateOf<com.skyguard.flight.TrialFeedback?>(null) }
    var running by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        Surface(Modifier.fillMaxSize(), color = SkyTheme.colors.screen, contentColor = SkyTheme.colors.body) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Подключить AeroDataBox", "Connect AeroDataBox"), Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall, color = SkyTheme.colors.heading)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, tr("Закрыть", "Close"), tint = SkyTheme.colors.accent) }
                }
                Text(tr("Это источник статуса, выхода и борта. Ключ оформляете вы сами, он хранится только на телефоне и отправляется только в AeroDataBox.",
                    "This source provides status, gate and aircraft. You get the key yourself. It is stored only on your phone and sent only to AeroDataBox."),
                    style = MaterialTheme.typography.bodyMedium)
                SetupStep(1, tr("Получите ключ", "Get a key")) {
                    Text(tr("Создайте аккаунт RapidAPI и выберите бесплатный тариф AeroDataBox. Он только для личного некоммерческого использования.",
                        "Create a RapidAPI account and choose the free AeroDataBox plan. It is for personal, non-commercial use only."),
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { runCatching { uri.openUri(AERODATABOX_SIGN_UP) } }, shape = MaterialTheme.shapes.small) {
                        Text(tr("Открыть страницу тарифов ↗", "Open the pricing page ↗"))
                    }
                }
                SetupStep(2, tr("Вставьте ключ", "Paste the key")) {
                    Text(tr("На странице AeroDataBox в примере запроса скопируйте значение X-RapidAPI-Key.",
                        "On the AeroDataBox page, copy the X-RapidAPI-Key value from the sample request."), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = key, onValueChange = { key = it.trim().take(256); result = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("X-RapidAPI-Key") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                SetupStep(3, tr("Проверьте на рейсе", "Check it with a flight")) {
                    Text(tr("Введите номер любого сегодняшнего рейса. Проверка тратит один запрос.", "Enter the number of any flight today. The check uses one request."),
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = number, onValueChange = { number = it.take(10) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Номер рейса · TK2", "Flight number · TK2")) },
                    )
                    OutlinedButton(
                        onClick = {
                            running = true
                            result = null
                            scope.launch {
                                try { result = onTrial(TrialSource.RAPID, keys.copy(rapidApi = key), number, today()) } finally { running = false }
                            }
                        },
                        enabled = !running && key.isNotBlank() && number.isNotBlank(), shape = MaterialTheme.shapes.small,
                    ) { Text(if (running) tr("Проверяю…", "Checking…") else tr("Проверить ключ", "Check the key")) }
                    result?.let { feedback ->
            Text((if (feedback.verified) "✓ " else "× ") + feedback.message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (feedback.verified) SkyTheme.colors.onGoodBg else androidx.compose.material3.MaterialTheme.colorScheme.error)
        }
                }
                SourceRulesCard(ApiSource.RAPID)
                Button(onClick = { onSave(keys.copy(rapidApi = key)); onDismiss() }, enabled = key.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) { Text(tr("Сохранить ключ", "Save the key")) }
                Text(tr("Яндекс Расписания, OAG, VariFlight и OpenSky можно добавить позже в настройках. Рейсы вручную, талоны, погода и карта работают без ключей.",
                    "You can add Yandex Schedules, OAG, VariFlight and OpenSky later in Settings. Manual flights, passes, weather and the map work without keys."),
                    style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
            }
        }
    }
}

@Composable
private fun SetupStep(number: Int, title: String, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$number. $title", fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
            content()
        }
    }
}

/** Главное условие версии для Google Play: ключи и ответственность за них у пользователя. */
@Composable
internal fun OwnKeysNotice() {
    Text(ownKeysNotice(), Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(SkyTheme.colors.infoBg).padding(12.dp),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.onInfoBg)
}

internal fun ownKeysNotice(): String = tr(
    "SkyObs работает как браузер: своих ключей у него нет, запрос с вашим ключом идёт с телефона прямо поставщику. Вы сами получаете ключ, принимаете условия поставщика и отвечаете за их соблюдение.",
    "SkyObs works like a browser. It has no keys of its own, and a request with your key goes from your phone straight to the provider. You get the key yourself, accept the provider's terms and are responsible for following them.",
)

/** Первые шаги на пустом экране «Рейсы». */
@Composable
internal fun FirstSteps(hasKey: Boolean, onConnect: () -> Unit, onDemo: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (!hasKey) OutlinedButton(onClick = onConnect, shape = MaterialTheme.shapes.small) {
            Text(tr("Подключить ключ AeroDataBox", "Connect an AeroDataBox key"))
        }
        TextButton(onClick = onDemo, shape = MaterialTheme.shapes.small) { Text(tr("Показать демо-рейс", "Show a demo flight")) }
    }
}

@Composable
internal fun DemoNotice(onClear: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(SkyTheme.colors.warnBg).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            tr(
                "Показан пример. Запросы к API не отправляются, ваши реальные рейсы не затрагиваются.",
                "Sample mode. No API requests are sent, and your real flights stay untouched.",
            ),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = SkyTheme.colors.onWarnBg,
        )
        if (onClear != null) {
            Button(
                onClick = onClear,
                shape = MaterialTheme.shapes.small,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = SkyTheme.colors.bad,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ),
            ) {
                Text(tr("Очистить пример", "Clear sample"), maxLines = 1)
            }
        }
    }
}

/** AeroDataBox просит видимую ссылку рядом со своими данными. */
@Composable
internal fun AeroDataBoxAttribution() {
    val uri = LocalUriHandler.current
    TextButton(onClick = { runCatching { uri.openUri("https://aerodatabox.com/") } }, shape = MaterialTheme.shapes.small) {
        Text(tr("Данные: AeroDataBox ↗", "Data: AeroDataBox ↗"), style = MaterialTheme.typography.labelSmall)
    }
}

/** Остаток лимита AeroDataBox, прогноз и режим «Экономно». */
@Composable
internal fun QuotaCard(limit: ProviderQuotaObservation?, hasKey: Boolean) {
    val context = LocalContext.current
    var economy by remember { mutableStateOf(Economy.on) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Лимит AeroDataBox", "AeroDataBox quota"), style = MaterialTheme.typography.titleSmall)
            when {
                !hasKey -> Text(tr("Остаток появится после подключения ключа и первого запроса.", "The remaining quota appears after you connect a key and make the first request."),
                    style = MaterialTheme.typography.bodyMedium)
                limit == null -> Text(tr("Остаток появится после первого запроса.", "The remaining quota appears after the first request."),
                    style = MaterialTheme.typography.bodyMedium)
                else -> {
                    val flights = Economy.flightsLeft(limit.remaining, economy)
                    Text(tr("Осталось ${limit.remaining} из ${limit.limit}", "${limit.remaining} of ${limit.limit} left"),
                        fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
                    LinearProgressIndicator(progress = { limit.remaining.toFloat() / limit.limit }, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall))
                    Text(tr("Примерно хватит на рейсов: $flights. Расчёт для рейса на 3 часа, данные на ${formatClock(limit.observedAt).orEmpty()}.",
                        "Enough for about $flights flights. Estimated for a 3-hour flight, as of ${formatClock(limit.observedAt).orEmpty()}."),
                        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                }
            }
            Row(
                Modifier.fillMaxWidth().toggleable(economy, role = Role.Checkbox) { economy = it; Economy.save(context, it) }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = economy, onCheckedChange = null)
                Column {
                    Text(tr("Экономно", "Save quota"), style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.heading)
                    Text(tr("Частые проверки только в день вылета. Последняя четверть лимита остаётся ближайшему рейсу. Кнопка обновления работает всегда.",
                        "Frequent checks only on the day of departure. The last quarter of the quota is kept for your next flight. Manual refresh always works."),
                        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                }
            }
        }
    }
}

internal data class LicenceEntry(val title: String, val text: String, val links: List<Pair<String, String>>)

/** Откуда данные и на каких условиях. Порядок: рейсы, карта и погода, справочники, Росавиация. */
internal fun licences(): List<LicenceEntry> {
    val terms = tr("Условия ↗", "Terms ↗")
    val site = tr("Сайт ↗", "Website ↗")
    return listOfNotNull(
        LicenceEntry("AeroDataBox", tr("Статус, выход и борт по вашему ключу. Бесплатный тариф только для некоммерческого использования.",
            "Status, gate and aircraft with your key. The free plan is for non-commercial use only."),
            listOf(site to "https://aerodatabox.com/", terms to "https://aerodatabox.com/terms")),
        LicenceEntry(tr("Яндекс Расписания", "Yandex Schedules"), tr("Данные предоставлены сервисом Яндекс.Расписания.", "Data provided by the Yandex Schedules service."),
            listOf("rasp.yandex.ru ↗" to "http://rasp.yandex.ru/", terms to "https://yandex.ru/legal/rasp_api/ru/")),
        LicenceEntry("VariFlight", tr("Уточнение рейса по вашему ключу, только по кнопке «Усилить данные».", "Extra flight details with your key, only when you tap Boost data."),
            listOf(terms to "https://ai.variflight.com/terms")),
        LicenceEntry("OAG", tr("Статус рейса, пересадки и справочник по вашим ключам. По условиям OAG сервис предоставляется только бизнесу. Проверьте, подходит ли ваш случай.",
            "Flight status, connections and reference data with your keys. OAG's terms make the service available to businesses only. Check whether your case qualifies."),
            listOf(terms to "https://developers.oag.com/terms-and-conditions")),
        LicenceEntry("OpenSky Network", tr("Положение и история самолётов через ваш аккаунт. По условиям OpenSky для регулярного использования нужна письменная лицензия.",
            "Aircraft positions and history through your account. OpenSky's terms require a written license for regular use."),
            listOf("opensky-network.org ↗" to "https://opensky-network.org/", terms to "https://opensky-network.org/about/terms-of-use")),
        LicenceEntry("adsb.lol, adsb.fi", tr("Положение самолётов от сети добровольцев. adsb.fi разрешает личное некоммерческое использование, данные adsb.lol открыты по лицензии ODbL.",
            "Aircraft positions from volunteer networks. adsb.fi allows personal, non-commercial use, and adsb.lol data is open under the ODbL."),
            listOf("adsb.lol ↗" to "https://www.adsb.lol/", "adsb.fi ↗" to "https://adsb.fi/")),
        LicenceEntry(tr("Карта OpenStreetMap", "OpenStreetMap map"), tr("© участники OpenStreetMap, лицензия ODbL.", "© OpenStreetMap contributors, ODbL."),
            listOf("openstreetmap.org/copyright ↗" to "https://www.openstreetmap.org/copyright")),
        LicenceEntry(tr("Погода", "Weather"), tr("Прогноз Open-Meteo, лицензия CC BY 4.0. Сводки METAR от AviationWeather.gov.",
            "Forecast by Open-Meteo, CC BY 4.0. METAR reports from AviationWeather.gov."),
            listOf("Open-Meteo ↗" to "https://open-meteo.com/", "AviationWeather ↗" to "https://aviationweather.gov/")),
        LicenceEntry(tr("Аэропорты и авиакомпании", "Airports and airlines"), tr("Справочники OurAirports и OpenTravelData (CC BY 4.0).", "OurAirports and OpenTravelData (CC BY 4.0) directories."),
            listOf("OurAirports ↗" to "https://ourairports.com/data/", "OpenTravelData ↗" to "https://github.com/opentraveldata/opentraveldata")),
        LicenceEntry(tr("Логотипы авиакомпаний", "Airline logos"), tr("Логотипы и названия принадлежат авиакомпаниям и помогают узнать рейс. SkyObs не связан с авиакомпаниями.",
            "Logos and names belong to the airlines and help you recognize a flight. SkyObs is not affiliated with any airline."), emptyList()),
        LicenceEntry(tr("Самолёты", "Aircraft"), tr("Реестр FAA и база tar1090-db. Фотографии Planespotters, Airport-Data и Wikimedia Commons принадлежат авторам: имя указано рядом со снимком, нажатие открывает оригинал.",
            "The FAA registry and tar1090-db. Photos from Planespotters, Airport-Data and Wikimedia Commons belong to their authors: the name is shown next to the photo, and a tap opens the original."),
            listOf("tar1090-db ↗" to "https://github.com/wiedehopf/tar1090-db", "Planespotters ↗" to "https://www.planespotters.net/", "Airport-Data ↗" to "https://airport-data.com/", "Wikimedia Commons ↗" to "https://commons.wikimedia.org/")),
        LicenceEntry(tr("Ограничения в аэропортах России", "Restrictions at Russian airports"), tr("Источник: официальный канал Росавиации. SkyObs не представляет Росавиацию или другой государственный орган.",
            "Source: the official Rosaviatsia channel. SkyObs does not represent Rosaviatsia or any other government body."),
            listOf("t.me/favt_info ↗" to "https://t.me/favt_info")),
        if (!com.skyguard.flight.visaAvailable()) null else LicenceEntry(tr("Визовые подсказки", "Visa hints"), com.skyguard.flight.visaScope() + ". " + tr("Справочная информация, а не официальный ответ. SkyObs не представляет государственные органы. Перед поездкой проверьте правила на сайте консульства.",
            "For reference only, not an official answer. SkyObs does not represent any government body. Check the consulate's website before you travel."), emptyList()),
    )
}

@Composable
internal fun LicencesSection() {
    val uri = LocalUriHandler.current
    OwnKeysNotice()
    Text(tr("SkyObs показывает данные этих источников. Они неофициальные и не подходят для навигации. Время вылета проверяйте у авиакомпании.",
        "SkyObs shows data from these sources. It is unofficial and not for navigation. Check departure times with your airline."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    licences().forEach { entry ->
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
                Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                FlowRow {
                    entry.links.forEach { (label, url) ->
                        TextButton(onClick = { runCatching { uri.openUri(url) } }, shape = MaterialTheme.shapes.small) { Text(label) }
                    }
                }
            }
        }
    }
}
