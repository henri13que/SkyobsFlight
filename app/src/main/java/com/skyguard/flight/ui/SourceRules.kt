package com.skyguard.flight.ui

import com.skyguard.flight.Feed
import com.skyguard.flight.FeedGroup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

/** Главные правила источника словами из его опубликованных условий. Проверены 24.12.2026, список в docs/play/sources.md. */
internal data class SourceRules(val name: String, val access: String, val rules: List<String>, val terms: String)

/** Источники, которым нужен ключ или аккаунт самого пользователя. */
internal val keyedSources = listOf(ApiSource.RAPID, ApiSource.SKYLINK, ApiSource.YANDEX, ApiSource.OAG, ApiSource.VARIFLIGHT_MCP, ApiSource.VARIFLIGHT, ApiSource.OPENSKY)

internal fun sourceRules(source: ApiSource): SourceRules? = when (source) {
    ApiSource.SKYLINK -> SourceRules("SkyLink", "Direct API", listOf(tr("Статус рейса, терминалы, выход, стойки и лента багажа.", "Flight status, terminals, gate, check-in desks and baggage belt."), tr("Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.", "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request.")), "https://skylinkapi.com/terms/")
    ApiSource.RAPID -> SourceRules("AeroDataBox", tr("ключ RapidAPI", "RapidAPI key"), listOf(
        tr("Данные бесплатного тарифа нельзя использовать в коммерческих целях.", "Data from the free plan can't be used commercially."),
        tr("Ключ нельзя передавать другим людям.", "You can't share the key with other people."),
        tr("Данные нельзя перепродавать и раздавать.", "You can't resell or redistribute the data."),
    ), "https://aerodatabox.com/terms")
    ApiSource.YANDEX -> SourceRules(tr("Яндекс Расписания", "Yandex Schedules"), tr("ключ API", "API key"), listOf(
        tr("Данные можно использовать только в бесплатном и открытом для всех приложении.", "The data can be used only in an app that is free and open to everyone."),
        tr("Рядом с данными нужна ссылка на Яндекс Расписания.", "The data must be shown with a link to Yandex Schedules."),
        tr("Хранить данные можно только временно.", "The data can be stored only temporarily."),
    ), "https://yandex.ru/legal/rasp_api/ru/")
    ApiSource.OAG, ApiSource.EXTRAS -> SourceRules("OAG", tr("ключ подписки", "subscription key"), listOf(
        tr("Сервис и данные предоставляются только бизнесу, не частным лицам.", "The service and data are available to businesses only, not to consumers."),
        tr("Аккаунт личный, доступ к нему нельзя передавать.", "The account is personal, and you can't share access to it."),
        tr("Данные нельзя перепродавать и передавать другим.", "You can't resell the data or pass it on."),
    ), "https://developers.oag.com/terms-and-conditions")
    ApiSource.VARIFLIGHT_MCP -> SourceRules("VariFlight MCP", tr("Bearer-токен Universal MCP", "Universal MCP Bearer token"), listOf(
        tr("Данные нельзя публиковать, перепродавать и раздавать без письменного разрешения.", "You can't publish, resell or redistribute the data without written permission."),
        tr("Токен нужно беречь: запросы с ним считаются вашими, и платите за них вы.", "Keep the token safe: requests made with it count as yours, and you pay for them."),
    ), "https://cmcp.variflight.com/en/")
    ApiSource.VARIFLIGHT -> SourceRules("VariFlight API", tr("ключ API", "API key"), listOf(
        tr("Данные нельзя публиковать, перепродавать и раздавать без письменного разрешения.", "You can't publish, resell or redistribute the data without written permission."),
        tr("Ключ нужно беречь: запросы с ним считаются вашими, и платите за них вы.", "Keep the key safe: requests made with it count as yours, and you pay for them."),
    ), "https://ai.variflight.com/terms")
    ApiSource.OPENSKY -> SourceRules("OpenSky Network", tr("аккаунт и API Client", "account and API client"), listOf(
        tr("Для регулярного использования API нужна письменная лицензия OpenSky, даже некоммерческим проектам.", "Regular use of the API requires a written OpenSky license, even for non-profits."),
        tr("Без неё данные предназначены для некоммерческих исследований и обучения.", "Without one, the data is meant for non-profit research and education."),
        tr("У одного человека может быть только один аккаунт.", "One person can have only one account."),
    ), "https://opensky-network.org/about/terms-of-use")
    ApiSource.ADSB -> null
}

internal fun sourceDisclaimer(): String = tr(
    "SkyObs не предоставляет эти данные и не связан с источником. Вы сами получаете ключ, принимаете условия источника и отвечаете за его использование. Запросы идут с вашего телефона прямо к источнику.",
    "SkyObs does not provide this data and is not affiliated with the source. You get the key yourself, accept the source's terms and are responsible for how you use it. Requests go from your phone straight to the source.",
)

/** Правила и отказ от ответственности перед полем ключа. */
@Composable
internal fun SourceRulesCard(source: ApiSource) {
    val rules = sourceRules(source) ?: return
    val uri = LocalUriHandler.current
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = SkyTheme.colors.warnBg, contentColor = SkyTheme.colors.onWarnBg, border = BorderStroke(1.dp, SkyTheme.colors.warn)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Правила %1\$s", "%1\$s rules").format(java.util.Locale.ROOT, rules.name), fontWeight = FontWeight.Bold)
            rules.rules.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            Text(sourceDisclaimer(), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { runCatching { uri.openUri(rules.terms) } }, shape = MaterialTheme.shapes.small) {
                Text(tr("Полные условия ↗", "Full terms ↗"))
            }
        }
    }
}

/** Список источников со своим ключом в начале раздела «API и ключи». */
@Composable
internal fun KeyedSourcesList() {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Нужен ваш ключ", "Your own key needed"), fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
            keyedSources.sortedBy { it.feed.ordinal }.mapNotNull(::sourceRules).forEach { Text("${it.name}: ${it.access}", style = MaterialTheme.typography.bodyMedium) }
            Text(tr("Погода, карта, фотографии и ADSB.lol работают без ключа.", "Weather, the map, photos and ADSB.lol work without a key."),
                style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
        }
    }
}
