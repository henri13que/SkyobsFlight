package com.skyguard.flight.ui

import com.skyguard.flight.Feed
import com.skyguard.flight.FeedGroup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skyguard.flight.Economy
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

/** Дата, когда лимиты сверены со страницами поставщиков. Менять вместе с текстами. */
internal const val LIMITS_CHECKED = "24.12.2026"

internal data class FreeLimit(val name: String, val limit: String, val page: String)

internal fun freeLimits(): List<FreeLimit> = listOf(
    FreeLimit("ADSB.lol", tr("Без ключа. Точный лимит не опубликован.", "No key. No exact limit is published."), "https://www.adsb.lol/docs/open-data/api/"),
    FreeLimit("adsb.fi", tr("Без ключа, не чаще 1 запроса в секунду.", "No key, up to 1 request per second."), "https://github.com/adsbfi/opendata/blob/main/README.md"),
    FreeLimit("Open-Meteo", tr("Без ключа, меньше 10 000 запросов в день.", "No key, fewer than 10,000 requests a day."), "https://open-meteo.com/en/terms"),
    FreeLimit("SkyLink", tr("Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.", "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request."), "https://skylinkapi.com/docs/rate-limits/"),
    FreeLimit(tr("Яндекс Расписания", "Yandex Schedules"), tr("API бесплатный. Число запросов на открытых страницах не указано, смотрите его в своём кабинете.",
        "The API is free. The public pages don't state a request limit, so check it in your console."), "https://yandex.ru/dev/rasp/raspapi"),
    FreeLimit("OpenSky Network", tr("С аккаунтом 4000 баллов в день отдельно на позиции, треки и рейсы. Позиция одного самолёта стоит от 1 балла, трек за сегодня 4.",
        "With an account, 4,000 credits a day each for positions, tracks and flights. One aircraft's position costs from 1 credit, today's track costs 4."), "https://openskynetwork.github.io/opensky-api/rest.html"),
    FreeLimit("AeroDataBox", tr("400 единиц в месяц, не чаще 1 запроса в секунду. Статус рейса и табло стоят 2 единицы, данные о самолёте 1.",
        "400 units a month, up to 1 request per second. Flight status and airport boards cost 2 units, aircraft details cost 1."), "https://aerodatabox.com/pricing"),
    FreeLimit("OAG", tr("За 30 дней: Flight Info 1000 запросов, Connections 1000, Master Data 100.",
        "Per 30 days: 1,000 Flight Info requests, 1,000 Connections and 100 Master Data."), "https://developers.oag.com/"),
    FreeLimit("VariFlight MCP", tr("Универсальный MCP (cmcp.variflight.com): кредиты или подписка, живые табло и обогащение рейсов.",
        "Universal MCP (cmcp.variflight.com): credits or subscription, live airport boards and flight enrichment."), "https://cmcp.variflight.com/en/"),
    FreeLimit("VariFlight API", tr("Новому аккаунту дают 50 юаней, это 5000 баллов. Поиск рейса по номеру стоит 50 баллов, то есть около 100 проверок. Дальше платно.",
        "A new account gets 50 yuan, which is 5,000 credits. A search by flight number costs 50 credits, so that is about 100 checks. After that it is paid."), "https://ai.variflight.com/docs/aviation"),
)

/** Как приложение на самом деле выбирает источник. Менять вместе с StatusSources, FlightPolling и Economy. */
internal fun savingSteps(): List<String> = listOf(
    tr("SkyLink проверяет выход перед вылетом, затем отправление, прибытие и ленту багажа. На каждом этапе возможна одна автоматическая проверка.", "SkyLink checks the gate before departure, then departure, arrival and the baggage belt. Each stage allows one automatic check."),
    "AeroDataBox — " + tr("Модель и регистрация самолёта. Повторные автоматические проверки статуса ограничены для экономии единиц.", "Aircraft model and registration. Repeated automatic status checks are limited to save units."),
    tr("Возраст и модель самолёта сначала ищутся в открытых реестрах. AeroDataBox спрашивается, только если там ответа нет.",
        "Aircraft age and type are looked up in open registries first. AeroDataBox is asked only when they have no answer."),
    tr("Положение самолёта: с вашим аккаунтом первым спрашивается OpenSky. Если его нет или он не ответил, работают бесплатные ADSB.lol и adsb.fi.",
        "Aircraft position: with your account, OpenSky is asked first. Without one, or if it doesn't answer, the free ADSB.lol and adsb.fi are used."),
    tr("VariFlight MCP участвует в цепочке обогащения (с паузой 15 мин), в «Усилить данные» и по кнопке «Живое табло». VariFlight API тратит баллы только вручную.",
        "VariFlight MCP runs in the enrichment chain (15-min cooldown), Boost data and on-demand Live boards. VariFlight API uses credits only manually."),
    tr("На Android поиск по номеру объединяет ответы подключённых источников. На сайте вы выбираете один источник.", "On Android, flight number search combines results from connected sources. On the web, you choose one source."),
    tr("В режиме «Экономно» рейс проверяется раз в сутки, пока до вылета больше суток, и чаще ближе к вылету и посадке. Последняя четверть лимита AeroDataBox остаётся ближайшему рейсу.",
        "In Save quota mode a flight is checked once a day until 24 hours before departure, then more often closer to departure and landing. The last quarter of the AeroDataBox quota is kept for your next flight."),
    tr("Обновить вручную можно раз в 2 минуты. После ошибки или превышения лимита источник ставится на паузу.",
        "You can refresh manually every 2 minutes. After an error or a used-up limit, the source is paused."),
)

internal fun freeCoverage(): String {
    val flights = Economy.flightsLeft(400, true)
    return tr("Нескольких бесплатных источников хватает на большинство обычных задач: статус, терминал и выход, задержка, табло, положение самолёта, погода и карта. По нашему расчёту 400 единиц AeroDataBox в режиме «Экономно» хватит примерно на %1\$s трёхчасовых рейсов в месяц. Полнота данных зависит от аэропорта и авиакомпании.", "A few free sources cover most everyday needs: status, terminal and gate, delays, airport boards, aircraft position, weather and the map. By our estimate, 400 AeroDataBox units in Save quota mode last for about %1\$s three-hour flights a month. How complete the data is depends on the airport and airline.").format(java.util.Locale.ROOT, flights)
}

/** Два раздела в начале справочника. */
@Composable
internal fun FreeLimitsGuide() {
    var limits by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    MetroFold(tr("Лимиты источников", "Source limits"), limits, tr("Проверены $LIMITS_CHECKED", "Checked on December 24, 2026")) { limits = !limits }
    if (limits) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        freeLimits().forEach { entry ->
            Text(entry.name, fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
            Text(entry.limit, style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.body)
            TextButton(onClick = { runCatching { uri.openUri(entry.page) } }, shape = MaterialTheme.shapes.small) { Text(tr("Страница источника ↗", "Source page ↗")) }
        }
        Text(tr("Поставщики могут менять лимиты. Точные цифры смотрите на их страницах.", "Providers can change their limits. See their pages for the exact numbers."),
            style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
    MetroFold(tr("Как приложение бережёт лимиты", "How the app saves your limits"), saving, tr("Порядок источников и режим «Экономно»", "Source order and Save quota mode")) { saving = !saving }
    if (saving) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(freeCoverage(), style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.heading)
        savingSteps().forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.body) }
    }
}
