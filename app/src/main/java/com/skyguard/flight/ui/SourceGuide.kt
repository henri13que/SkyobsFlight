package com.skyguard.flight.ui

import com.skyguard.flight.Feed
import com.skyguard.flight.FeedGroup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.skyguard.flight.Edition
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

internal data class GuideEntry(
    val source: ApiSource?,
    val title: String,
    val note: String,
    val steps: List<String>,
    val links: List<Pair<String, String>> = emptyList(),
    val group: FeedGroup = source?.feed?.group ?: FeedGroup.OTHER,
)

/** Справочник источников: тексты сайта, исправленные под приложение. */
internal fun sourceGuides(play: Boolean = Edition.play): List<GuideEntry> =
    allSourceGuides(play).filter { it.source == null || it.source in ApiSource.offered(play) }
        .sortedWith(compareBy<GuideEntry> { it.group }.thenBy { it.source?.feed?.ordinal ?: Int.MAX_VALUE })

private fun allSourceGuides(play: Boolean): List<GuideEntry> {
    val access = tr("Инструкция и доступ ↗", "Instructions and access ↗")
    return listOfNotNull(
        GuideEntry(ApiSource.OAG, tr("Статус рейса · OAG Flight Info", "Flight status · OAG Flight Info"), tr("Ключ подписки", "Subscription key"), listOfNotNull(
            tr("Войдите на портал OAG и запросите доступ к Flight Info. Проверьте стоимость и квоту.", "Sign in to the OAG portal and request access to Flight Info. Check the price and quota."),
            tr("В подписках скопируйте Subscription Key. Ключи Connections и Master Data относятся к другим продуктам.", "Copy the Subscription Key from your subscriptions. Connections and Master Data keys belong to other products."),
            tr("Вставьте ключ, нажмите «Применить», затем укажите номер и дату в пробном поиске.", "Paste the key, tap Apply, then enter a flight number and date in the trial search."),
            if (play) tr("По условиям OAG сервис предоставляется только бизнесу. Проверьте, подходит ли ваш случай.", "OAG's terms make the service available to businesses only. Check whether your case qualifies.") else null,
        ), listOf(access to "https://developers.oag.com/")),
        GuideEntry(ApiSource.SKYLINK, "SkyLink", tr("Статус рейса, терминалы, выход, стойки и лента багажа.", "Flight status, terminals, gate, check-in desks and baggage belt."), listOf(
            tr("Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.", "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request."),
            tr("Введите личный ключ Direct API, номер рейса и дату вылета.", "Enter your personal Direct API key, flight number and departure date."),
        ), listOf(access to "https://skylinkapi.com/docs/getting-started/")),
        GuideEntry(ApiSource.RAPID, tr("Борт и статус · AeroDataBox", "Aircraft and status · AeroDataBox"), tr("RapidAPI · личный ключ", "RapidAPI · your own key"), listOf(
            tr("Создайте аккаунт RapidAPI, откройте AeroDataBox и выберите подписку.", "Create a RapidAPI account, open AeroDataBox and choose a subscription."),
            tr("В примере запроса найдите X-RapidAPI-Key, вставьте его и нажмите «Применить».", "Find X-RapidAPI-Key in the sample request, paste it and tap Apply."),
            tr("Проверьте ключ пробным поиском и сверьте расход в кабинете.", "Check the key with a trial search and compare the usage in your account."),
            tr("По отзывам пользователей, в РФ доступ к RapidAPI может требовать VPN.", "According to users, access to RapidAPI from Russia may require a VPN."),
        ), listOf(access to "https://rapidapi.com/aedbx-aedbx/api/AeroDataBox/pricing")),
        GuideEntry(ApiSource.YANDEX, tr("Табло аэропорта · Яндекс Расписания", "Airport board · Yandex Schedules"), tr("API-ключ", "API key"), listOf(
            tr("Войдите с Яндекс ID в кабинет разработчика и выберите «API Яндекс Расписаний».", "Sign in to the developer console with a Yandex ID and choose the Yandex Schedules API."),
            tr("Заполните заявку и скопируйте ключ из кабинета.", "Complete the application and copy the key from the console."),
            tr("Вставьте ключ и нажмите «Применить». Расписание показывает план и не подтверждает вылет.", "Paste the key and tap Apply. The schedule shows planned times and doesn't confirm departure."),
        ), listOf(access to "https://yandex.ru/dev/rasp/doc/ru/concepts/access", tr("Кабинет ↗", "Console ↗") to "https://developer.tech.yandex.ru/")),
        GuideEntry(ApiSource.VARIFLIGHT_MCP, tr("Обогащение и живое табло · VariFlight MCP", "Enrichment & live board · VariFlight MCP"), tr("Bearer-токен (vf_usr_…)", "Bearer token (vf_usr_…)"), listOf(
            tr("Создайте Universal MCP токен (vf_usr_…) в консоли cmcp.variflight.com и нажмите «Применить».", "Create a Universal MCP token (vf_usr_…) in the cmcp.variflight.com console and tap Apply."),
            tr("«Проверить подключение» проверяет tools/list на c-gw.variflight.com. Пробный поиск принимает код аэропорта (TGD) или номер рейса (TK2).", "Check connection verifies tools/list on c-gw.variflight.com. Trial search accepts an airport code (TGD) or flight number (TK2)."),
            tr("Участвует в цепочке обогащения рейсов, кнопке «Усилить данные» и живом табло аэропортов по кнопке.", "Participates in flight enrichment, Boost data, and on-demand live airport boards."),
        ), listOf(access to "https://cmcp.variflight.com/en/")),
        GuideEntry(ApiSource.VARIFLIGHT, tr("Ручное уточнение · VariFlight API", "Manual check · VariFlight API"), tr("Личный ключ (ai.variflight.com)", "Personal key (ai.variflight.com)"), listOf(
            tr("Вставьте X-API-Key из кабинета ai.variflight.com и нажмите «Применить».", "Paste your X-API-Key from ai.variflight.com and tap Apply."),
            tr("«Проверить подключение» проверяет ключ. Пробный поиск запрашивает настоящий рейс и расходует один вызов.", "Check connection tests the key. The trial search looks up a real flight and uses one call."),
            tr("Используется в ручном поиске и как резерв в «Усилить данные». Положение самолёта обновляется без VariFlight.", "Used for manual search and as fallback in Boost data. Position updates do not use VariFlight."),
        ), listOf(access to "https://ai.variflight.com/docs/aviation")),
        GuideEntry(ApiSource.ADSB, tr("Позиция по адресу борта · ADSB.lol", "Position by aircraft address · ADSB.lol"), tr("Без ключа · публичная квота", "No key · public quota"), listOf(
            tr("Введите адрес ICAO24 из шести знаков. Отсутствие точки не доказывает посадку.", "Enter a six-character ICAO24 address. A missing position doesn't prove that the aircraft has landed."),
        ), listOf(tr("ADSB.lol · данные и лимиты ↗", "ADSB.lol · data and limits ↗") to "https://www.adsb.lol/docs/open-data/api/")),
        GuideEntry(ApiSource.OPENSKY, tr("Позиция борта · OpenSky Network", "Aircraft position · OpenSky Network"), if (play) tr("Личный аккаунт", "Your own account") else tr("Работает и без ключа", "Works without a key too"), listOfNotNull(
            if (play) null else tr("Оставьте оба поля пустыми, чтобы получать только текущие позиции.", "Leave both fields empty to get current positions only."),
            tr("Для личной квоты создайте API Client в профиле OpenSky и заполните оба поля: Client ID и Client Secret. С одним полем подключение не работает.", "For your own quota, create an API Client in your OpenSky profile and fill in both fields: Client ID and Client Secret. The connection doesn't work with only one of them."),
            if (play) tr("По условиям OpenSky для регулярного использования нужна письменная лицензия. Проверьте, подходит ли ваш случай. Без аккаунта позиции берутся из ADSB.lol.",
                "OpenSky's terms require a written license for regular use. Check whether your case qualifies. Without an account, positions come from ADSB.lol.")
            else tr("Для регулярного использования нужна письменная лицензия OpenSky. Без неё источник выключен, позиции берутся из ADSB.lol.", "Regular use requires a written OpenSky license. Without it the source is off and positions come from ADSB.lol."),
        ), listOf(access to "https://openskynetwork.github.io/opensky-api/rest.html", tr("Аккаунт ↗", "Account ↗") to "https://opensky-network.org/")),
        GuideEntry(ApiSource.EXTRAS, tr("Пересадки · OAG Connections и Master Data", "Connections · OAG Connections and Master Data"), tr("Отдельные ключи", "Separate keys"), listOf(
            tr("Запросите продукт в кабинете OAG и вставьте его Subscription Key в своё поле.", "Request the product in your OAG account and paste its Subscription Key into its own field."),
            tr("Connections проверяет вашу пару рейсов в карточке пересадки, а если времени мало, ищет другие варианты в этот день. Бесплатно 1000 запросов за 30 дней.", "Connections checks your pair of flights in the connection card and, when time is short, looks for other options that day. 1,000 free requests per 30 days."),
            tr("Master Data спрашивается, только если кода авиакомпании, аэропорта или самолёта нет во встроенных справочниках. Бесплатно 100 запросов за 30 дней.", "Master Data is asked only when an airline, airport or aircraft code is missing from the built-in directories. 100 free requests per 30 days."),
        ), listOf(access to "https://developers.oag.com/")),
        GuideEntry(null, tr("Погода и METAR", "Weather and METAR"), tr("Без личного ключа", "No key needed"), listOf(
            tr("Open-Meteo даёт прогноз по координатам аэропорта, AviationWeather показывает наблюдение METAR. Бесплатный Open-Meteo предназначен для некоммерческого использования.", "Open-Meteo provides a forecast for the airport's coordinates, and AviationWeather shows the METAR observation. Free Open-Meteo access is for non-commercial use."),
        ), listOf("Open-Meteo ↗" to "https://open-meteo.com/en/terms", "AviationWeather ↗" to "https://aviationweather.gov/data/metar/"), group = FeedGroup.PUBLIC),
        GuideEntry(null, tr("Карта, аэропорты и авиакомпании", "Map, airports and airlines"), tr("Встроенные данные", "Built-in data"), listOf(
            tr("Карта OpenStreetMap. Справочники OurAirports и OpenTravelData дают коды, часовые пояса и координаты. Данные неофициальные и не подходят для навигации.", "OpenStreetMap map. OurAirports and OpenTravelData provide codes, time zones and coordinates. The data is unofficial and not for navigation."),
        ), listOf("OpenTravelData ↗" to "https://github.com/opentraveldata/opentraveldata", "CC BY 4.0 ↗" to "https://creativecommons.org/licenses/by/4.0/", "OurAirports ↗" to "https://ourairports.com/data/"), group = FeedGroup.PUBLIC),
        GuideEntry(null, tr("Фотографии самолётов", "Aircraft photos"), tr("Автоматически", "Automatic"), listOf(
            if (play) tr("Снимок ищется в Planespotters, затем в Airport-Data и Wikimedia Commons. Права принадлежат авторам: имя указано рядом, нажатие открывает оригинал. Для неизвестного борта фотографии может не быть.", "The photo is looked up on Planespotters, then Airport-Data and Wikimedia Commons. Photos belong to their authors: the name is shown next to the photo, and a tap opens the original. An unknown aircraft may have no photo.")
            else tr("По регистрации проверяется Planespotters, по адресу борта Airport-Data, затем AeroDataBox и Wikimedia Commons. Для неизвестного борта фотографии может не быть.", "Planespotters is checked by registration and Airport-Data by aircraft address, then AeroDataBox and Wikimedia Commons. An unknown aircraft may have no photo."),
        ), group = FeedGroup.PUBLIC),
        GuideEntry(null, tr("Личная статистика · myFlightradar24", "Personal statistics · myFlightradar24"), tr("Импорт CSV без ключа", "CSV import, no key"), listOf(
            tr("Скачайте CSV в своём профиле и откройте «Итоги» → «Данные».", "Download the CSV from your profile and open Stats → Data."),
        ), listOf(tr("Скачать CSV ↗", "Download CSV ↗") to "https://my.flightradar24.com/settings/export")),
        if (play) null else GuideEntry(null, tr("Режим агента · свой Docker", "Agent mode · your own Docker"), tr("Для своего сервера", "For your own server"), listOf(
            tr("Включите «Режим агента» внизу раздела «Модули». Появится вкладка «Сервер Docker» с адресом и токеном для VariFlight и OpenSky.", "Turn on Agent mode at the bottom of Modules. A Docker server tab appears with an address and token for VariFlight and OpenSky."),
            tr("Ключ VariFlight в этом случае хранится на сервере, а в приложение вводится только токен доступа.", "In this case the VariFlight key is stored on the server, and only the access token goes into the app."),
        )),
        GuideEntry(null, tr("Ошибки подключения", "Connection errors"), "401 · 403 · 429", listOf(
            tr("401: проверьте ключ. 403: проверьте доступ к продукту. 429: дождитесь восстановления лимита. Не повторяйте платную проверку подряд.", "401: check the key. 403: check your access to the product. 429: wait for the limit to reset. Don't repeat a paid check several times in a row."),
        )),
    )
}

@Composable
internal fun SourceGuideText(source: ApiSource) {
    sourceGuides().firstOrNull { it.source == source }?.let { GuideBody(it) }
}

@Composable
private fun GuideBody(entry: GuideEntry) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        entry.steps.forEachIndexed { index, step ->
            Text(if (entry.steps.size > 1) "${index + 1}. $step" else step, style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.body)
        }
        entry.links.forEach { (label, url) ->
            TextButton(onClick = { runCatching { uri.openUri(url) } }, shape = MaterialTheme.shapes.small) { Text(label) }
        }
    }
}

@Composable
internal fun SourceDirectory() {
    var filter by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf("") }
    val query = filter.trim()
    val entries = sourceGuides().filter { entry ->
        query.isEmpty() || (listOf(entry.title, entry.note, entry.source?.feed?.benefit().orEmpty(), entry.group.title()) + entry.steps).any { it.contains(query, ignoreCase = true) }
    }
    Text(tr("Для ручного ввода, импорта и статистики ключи не нужны. Чтобы подключить источник, включите его в «Модулях» и введите ключ в разделе «API и ключи».",
        "You don't need keys for manual entry, import or statistics. To connect a source, turn it on in Modules and enter its key in APIs & keys."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    OutlinedTextField(
        value = filter, onValueChange = { filter = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        label = { Text(tr("Например, погода или OAG", "For example, weather or OAG")) },
    )
    if (query.isEmpty()) {
        SourceControls()
        EnrichmentGuide()
        FreeLimitsGuide()
    }
    entries.forEachIndexed { index, entry ->
        if (index == 0 || entries[index - 1].group != entry.group) {
            Text(entry.group.title(), style = MaterialTheme.typography.titleSmall)
        }
        MetroFold(entry.title, open == entry.title, entry.note) { open = if (open == entry.title) "" else entry.title }
        if (open == entry.title) {
            entry.source?.let { Text(it.feed.benefit(), style = MaterialTheme.typography.bodyMedium) }
            GuideBody(entry)
        }
    }
    if (entries.isEmpty()) Text(tr("Совпадений нет. Попробуйте название сервиса.", "No matches. Try the name of the service."))
}

@Composable
internal fun EnrichmentGuide() {
    var open by rememberSaveable { mutableStateOf(false) }
    MetroFold(tr("Как уточняются данные рейса", "How flight details are updated"), open) { open = !open }
    if (open) com.skyguard.flight.enrichmentSteps().forEach {
        Text("• $it", style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.body)
    }
}
