package com.skyguard.flight.ui

import androidx.compose.foundation.layout.size

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyguard.flight.ApiKeys
import com.skyguard.flight.ApiKeysBackupPanel
import com.skyguard.flight.AppModule
import com.skyguard.flight.AppModules
import com.skyguard.flight.AppTab
import com.skyguard.flight.AppTheme
import com.skyguard.flight.BuildConfigInfo
import com.skyguard.flight.ClientLinksDialog
import com.skyguard.flight.DocsProfileStore
import com.skyguard.flight.Edition
import com.skyguard.flight.FlightDashboardViewModel
import com.skyguard.flight.JournalBackupPanel
import com.skyguard.flight.ModulePreset
import com.skyguard.flight.R
import com.skyguard.flight.TesterKeysTabPanel
import com.skyguard.flight.WalletBackupPanel
import com.skyguard.flight.BackupKind
import com.skyguard.flight.BackupReminder
import com.skyguard.flight.DamagedRecords
import com.skyguard.flight.loadStoredJournal
import com.skyguard.flight.saveStoredJournal
import com.skyguard.flight.today
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

private enum class HubSection {
    MODULES, KEYS, AGENT, DATA, GUIDE, LICENCES;

    val tab: String get() = when (this) {
        MODULES -> tr("Модули", "Modules")
        KEYS -> tr("API и ключи", "APIs & keys")
        AGENT -> tr("Сервер Docker", "Docker server")
        DATA -> tr("Данные и копии", "Data & backups")
        GUIDE -> tr("Справочник", "Guide")
        LICENCES -> tr("Источники и лицензии", "Sources & licenses")
    }
    val title: String get() = when (this) {
        MODULES -> tr("Мой SkyObs", "My SkyObs")
        KEYS -> tr("Мои API", "My APIs")
        AGENT -> tr("Сервер Docker", "Docker server")
        DATA -> tr("Данные и копии", "Data & backups")
        GUIDE -> tr("Справочник источников", "Source guide")
        LICENCES -> tr("Источники и лицензии", "Sources & licenses")
    }
}

/** Настройки с теми же разделами и порядком действий, что на сайте: Модули, API и ключи, Данные и копии, Справочник, Ссылки. */
@Composable
internal fun SettingsHub(
    startAtSources: Boolean,
    startAtData: Boolean,
    viewModel: FlightDashboardViewModel,
    keys: ApiKeys,
    backupPreview: String?,
    onSave: (ApiKeys) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var section by rememberSaveable { mutableStateOf(when {
        startAtData -> HubSection.DATA
        startAtSources -> HubSection.KEYS
        else -> HubSection.MODULES
    }) }
    var draftKeys by remember(keys) { mutableStateOf(keys) }
    val savedModules by AppModules.observe(context).collectAsState()
    val docs by DocsProfileStore.observe(context).collectAsState()
    var alerts by remember { mutableStateOf(viewModel.getNotifyAirports()) }
    val current = (savedModules + listOfNotNull(AppModule.VISA.takeIf { docs.enabled }, AppModule.ALERTS.takeIf { alerts })) intersect com.skyguard.flight.selectableModules().toSet()
    var picks by rememberSaveable(current.map { it.name }.sorted().joinToString()) { mutableStateOf(ArrayList(current)) }
    val agent by AppModules.agent.collectAsState()
    var links by rememberSaveable { mutableStateOf(false) }

    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::exportBackup)
    }
    if (backupPreview != null) {
        RestoreDialog(backupPreview, { exportBackup.launch("SkyObs_Backup_${today()}.json") }, viewModel::confirmBackupImport, viewModel::dismissBackupImport)
        return
    }
    if (links) {
        ClientLinksDialog { links = false }
        return
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        Surface(Modifier.fillMaxSize(), color = SkyTheme.colors.screen, contentColor = SkyTheme.colors.body) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = SkyTheme.colors.heading)
                    if (section == HubSection.MODULES) Text(tr("%1\$s из %2\$s", "%1\$s of %2\$s").format(java.util.Locale.ROOT, picks.count { it in com.skyguard.flight.selectableModules() }, com.skyguard.flight.selectableModules().size),
                        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, tr("Закрыть", "Close"), tint = SkyTheme.colors.accent) }
                }
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HubSection.entries.filter { (it != HubSection.AGENT || agent) && (it != HubSection.LICENCES || Edition.play) }.forEach { item -> HubTab(item.tab, item == section) { section = item } }
                    if (AppModule.GUEST in savedModules) HubTab(tr("Ссылки", "Links"), false) { links = true }
                }
                HorizontalDivider(color = SkyTheme.colors.line)
                androidx.compose.runtime.key(section) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (section) {
                            HubSection.MODULES -> ModulesSection(viewModel, picks.toSet(), docs.enabled, agent, { AppModules.saveAgent(context, it) }) { picks = ArrayList(it) }
                            HubSection.KEYS -> KeysSection(viewModel, keys, draftKeys, savedModules) { draftKeys = it }
                            HubSection.AGENT -> AgentServerSettings(draftKeys, { draftKeys = it }, viewModel::checkOpenSkyProxy, viewModel::checkVariFlightProxy)
                            HubSection.DATA -> DataSection(viewModel, keys, { exportBackup.launch("SkyObs_Backup_${today()}.json") },
                                { section = HubSection.KEYS }, { onDismiss(); viewModel.selectTab(AppTab.STATS) })
                            HubSection.GUIDE -> SourceDirectory()
                            HubSection.LICENCES -> LicencesSection()
                        }
                        Text(stringResource(R.string.text_version, BuildConfigInfo.versionName), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                        TextButton(onClick = { uriHandler.openUri("https://github.com/henri13que/SkyobsFlight/issues") }, shape = MaterialTheme.shapes.small) {
                            Text(tr("Сообщить об ошибке (GitHub Issues)", "Report an issue (GitHub Issues)"))
                        }
                    }
                }
                if (section == HubSection.MODULES || section == HubSection.KEYS || section == HubSection.AGENT) {
                    HorizontalDivider(color = SkyTheme.colors.line)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (section == HubSection.MODULES) {
                            Button(onClick = {
                                viewModel.saveModules(picks.toSet())
                                alerts = AppModule.ALERTS in picks
                                onDismiss()
                            }, Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(tr("Сохранить модули", "Save modules")) }
                            OutlinedButton(onClick = onDismiss, Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(tr("Отменить выбор", "Discard selection")) }
                        } else Button(onClick = { onSave(draftKeys) }, Modifier.weight(1f), shape = MaterialTheme.shapes.small) {
                            Text(tr("Применить и закрыть", "Apply and close"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val sky = SkyTheme.colors
    val shape = MaterialTheme.shapes.small
    Text(
        label,
        Modifier.clip(shape).background(if (selected) sky.accent else sky.card)
            .border(1.dp, if (selected) sky.accent else sky.outline, shape)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        color = if (selected) sky.onAccent else sky.body,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** Ряд равных прямоугольных кнопок, из которых выбрана одна. */
@Composable
internal fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val sky = SkyTheme.colors
    val stack = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.35f && options.size > 2
    if (stack) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, label) ->
                val on = value == selected
                Text(
                    label,
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (on) sky.accentSoft else sky.card)
                        .border(1.dp, if (on) sky.accent else sky.outline, MaterialTheme.shapes.small)
                        .selectable(on, role = Role.RadioButton) { onSelect(value) }
                        .heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    color = if (on) sky.accent else sky.body,
                    style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                )
            }
        }
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, label) ->
                val on = value == selected
                Text(
                    label,
                    Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.small).background(if (on) sky.accentSoft else sky.card)
                        .border(1.dp, if (on) sky.accent else sky.outline, MaterialTheme.shapes.small)
                        .selectable(on, role = Role.RadioButton) { onSelect(value) }
                        .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 12.dp),
                    color = if (on) sky.accent else sky.body,
                    style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private data class ModuleText(val title: String, val about: String, val badge: String)

@Composable
private fun AppModule.text(): ModuleText {
    val noKey = tr("Без ключа", "No key")
    return when (this) {
        AppModule.MAP -> ModuleText(tr("Схема пути", "Route map"), tr("Карта маршрута и расстояние на карточке. Это не трек самолёта.", "Route map and distance on the card. This is not the aircraft's track."), tr("Встроено", "Built in"))
        AppModule.WEATHER -> ModuleText(tr("Погода", "Weather"), tr("Температура и ветер в обоих аэропортах рейса.", "Temperature and wind at both airports."), noKey)
        AppModule.GUEST -> ModuleText(tr("Встреча", "Meeting"), tr("Ссылка на рейс для клиента или встречающего.", "A flight link for a client or the person meeting you."), noKey)
        AppModule.LOGOS -> ModuleText(tr("Логотипы", "Logos"), tr("Эмблема авиакомпании рядом с номером рейса.", "The airline's emblem next to the flight number."), noKey)
        AppModule.YANDEX -> ModuleText(tr("Табло аэропорта", "Airport board"), tr("Вылеты и прилёты на выбранный день по расписанию.", "Scheduled departures and arrivals for a chosen day."), tr("Яндекс · личный ключ", "Yandex · your own key"))
        AppModule.SKY -> ModuleText(tr("Где самолёт", "Aircraft position"), tr("Последняя точка борта, если есть покрытие.", "The aircraft's last position, where coverage exists."), tr("ADSB.lol или OpenSky", "ADSB.lol or OpenSky"))
        AppModule.OAG -> ModuleText(tr("Поиск и табло", "Flight search"), tr("Поиск рейса, статус и обновлённое время.", "Flight search, status and updated times."), "OAG, AeroDataBox, VariFlight")
        AppModule.VISA -> ModuleText(
            stringResource(R.string.visa_scope_title),
            stringResource(R.string.visa_scope_citizens) + ". " + stringResource(R.string.visa_scope_languages),
            stringResource(R.string.visa_scope_notice),
        )
        AppModule.ALERTS -> ModuleText(tr("Уведомления", "Alerts"), tr("Ограничения и погода в аэропортах России.", "Restrictions and weather at Russian airports."), noKey)
    }
}

@Composable
private fun ModulesSection(viewModel: FlightDashboardViewModel, picks: Set<AppModule>, docsOn: Boolean, agent: Boolean, onAgent: (Boolean) -> Unit, onPicks: (Set<AppModule>) -> Unit) {
    Text(tr("Оформление и язык меняются сразу. Кнопки внизу относятся к модулям.", "Appearance and language change immediately. The buttons below apply to modules."),
        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    AppearanceBlock(viewModel)
    Text(tr("Ручное добавление рейсов, местное время, пересадки и импорт CSV доступны всегда. Выберите, чем дополнить карточку.",
        "Adding flights manually, local time, connections and CSV import are always available. Choose what to add to the card."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    val visible = com.skyguard.flight.selectableModules().toSet()
    val preset = ModulePreset.entries.firstOrNull { it.available.intersect(visible) == picks.intersect(visible) }
    ChoiceRow(listOf(
        ModulePreset.MINIMUM to tr("Минимум", "Minimum"),
        ModulePreset.TRAVEL to tr("В дороге", "Traveling"),
        ModulePreset.ALL to tr("Все модули", "All modules"),
    ), preset) { choice -> choice?.let { onPicks(it.available.intersect(visible)) } }
    Edition.modules.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { module ->
                ModuleTile(module.text(), module in visible && module in picks, Modifier.weight(1f).fillMaxHeight(), enabled = module in visible) { on -> onPicks(if (on) picks + module else picks - module) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (com.skyguard.flight.visaAvailable() && docsOn && AppModule.VISA in picks) DocsProfileSection(showSwitch = false)
    if (!Edition.play) ModuleTile(ModuleText(
        tr("Режим агента", "Agent mode"),
        tr("Свой сервер Docker для VariFlight и OpenSky. Добавляет вкладку «Сервер Docker», пассажиру не нужен.",
            "Your own Docker server for VariFlight and OpenSky. Adds the Docker server tab. Passengers don't need it."),
        tr("Включается сразу", "Takes effect at once"),
    ), agent, Modifier.fillMaxWidth(), onChange = onAgent)
}

@Composable
private fun ModuleTile(text: ModuleText, on: Boolean, modifier: Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val sky = SkyTheme.colors
    Column(
        modifier.clip(MaterialTheme.shapes.medium).background(if (on) sky.infoBg else sky.card)
            .border(if (on) 1.5.dp else 1.dp, if (on) sky.accent else sky.line, MaterialTheme.shapes.medium)
            .toggleable(on, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text.title, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = if (on) sky.onInfoBg else sky.heading)
            Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(4.dp), enabled = enabled)
        }
        Text(text.about, style = MaterialTheme.typography.bodySmall, color = if (on) sky.onInfoBg else sky.body)
        Spacer(Modifier.weight(1f))
        Text(text.badge, style = MaterialTheme.typography.labelMedium, color = if (on) sky.onInfoBg else sky.warn)
    }
}

@Composable
private fun AppearanceBlock(viewModel: FlightDashboardViewModel) {
    val context = LocalContext.current
    val locales = if (android.os.Build.VERSION.SDK_INT >= 33) context.getSystemService(android.app.LocaleManager::class.java) else null
    val rawLangTag = if (android.os.Build.VERSION.SDK_INT >= 33) {
        locales?.applicationLocales?.toLanguageTags()?.substringBefore(',').orEmpty()
    } else ""
    val language = when {
        rawLangTag.equals("sr-Latn", ignoreCase = true) || rawLangTag.startsWith("sr-Latn-", ignoreCase = true) -> "sr-Latn"
        rawLangTag.equals("bs-ME", ignoreCase = true) || rawLangTag.equals("cnr-Latn", ignoreCase = true) ||
            rawLangTag.startsWith("cnr-Latn-", ignoreCase = true) || rawLangTag.equals("cnr", ignoreCase = true) -> "bs-ME"
        rawLangTag.equals("sr-ME", ignoreCase = true) || rawLangTag.equals("cnr-Cyrl", ignoreCase = true) ||
            rawLangTag.startsWith("cnr-Cyrl-", ignoreCase = true) -> "sr-ME"
        else -> rawLangTag.substringBefore('-')
    }
    var theme by remember { mutableStateOf(AppTheme.current(context)) }
    HubCard {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val langOptions = listOf(
                "" to stringResource(R.string.language_system),
                "ru" to stringResource(R.string.language_russian),
                "en" to stringResource(R.string.language_english),
                "hr" to stringResource(R.string.language_croatian),
                "bs" to stringResource(R.string.language_bosnian),
                "bs-ME" to stringResource(R.string.language_montenegrin_latin),
                "sr-ME" to stringResource(R.string.language_montenegrin_cyrillic),
                "sr-Latn" to stringResource(R.string.language_serbian_latin),
                "sr" to stringResource(R.string.language_serbian),
                "de" to stringResource(R.string.language_german),
                "es" to stringResource(R.string.language_spanish),
            )
            var langMenu by remember { mutableStateOf(false) }
            val currentLabel = langOptions.firstOrNull { it.first == language }?.second ?: langOptions.first().second
            Text(stringResource(R.string.language), style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.Box {
                OutlinedButton(onClick = { langMenu = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                    Text(currentLabel, Modifier.weight(1f), color = SkyTheme.colors.heading)
                    Icon(androidx.compose.material.icons.Icons.Default.ExpandMore, null, tint = SkyTheme.colors.accent)
                }
                androidx.compose.material3.DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                    langOptions.forEach { (tag, label) ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                langMenu = false
                                if (tag != language) locales?.applicationLocales = android.os.LocaleList.forLanguageTags(tag)
                            },
                        )
                    }
                }
            }
        }
        Text(com.skyguard.flight.tr("Форма интерфейса", "Interface shape"), style = MaterialTheme.typography.titleSmall)
        val setForms = com.skyguard.flight.ui.theme.LocalSetSoftForms.current
        ChoiceRow(
            listOf(
                false to com.skyguard.flight.tr("Чёткие линии", "Clean lines"),
                true to com.skyguard.flight.tr("Мягкие формы", "Soft curves"),
            ),
            com.skyguard.flight.ui.theme.LocalSoftForms.current,
        ) { setForms(it) }
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleSmall)
        ChoiceRow(listOf(AppTheme.SYSTEM to stringResource(R.string.theme_system), AppTheme.LIGHT to stringResource(R.string.theme_light),
            AppTheme.DARK to stringResource(R.string.theme_dark)), theme) { choice ->
            if (choice != theme) {
                theme = choice
                viewModel.selectTheme(choice)
            }
        }
        val currentIcon = com.skyguard.flight.ui.theme.LocalAppIconStyle.current
        val setIcon = com.skyguard.flight.ui.theme.LocalSetAppIconStyle.current
        Text(tr("Иконка приложения", "App icon"), style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            com.skyguard.flight.AppIconStyle.entries.forEach { opt ->
                val on = opt == currentIcon
                val sky = SkyTheme.colors
                Column(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(if (on) sky.accentSoft else sky.card)
                        .border(1.dp, if (on) sky.accent else sky.outline, MaterialTheme.shapes.small)
                        .selectable(on, role = Role.RadioButton) { setIcon(opt) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(opt.markDrawable),
                        contentDescription = opt.title(),
                        modifier = Modifier.size(34.dp).clip(MaterialTheme.shapes.small),
                    )
                    Text(
                        opt.title(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (on) sky.accent else sky.body,
                    )
                }
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 37) {
            var metrics by rememberSaveable { mutableStateOf(viewModel.getLiveMetricStyle()) }
            Row(Modifier.fillMaxWidth().clickable { metrics = !metrics; viewModel.setLiveMetricStyle(metrics) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = metrics, onCheckedChange = { metrics = it; viewModel.setLiveMetricStyle(it) })
                Column {
                    Text(stringResource(R.string.live_metric_style_setting), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.live_metric_style_hint), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                }
            }
        }
    }
    HubCard {
        Text(tr("Уведомления и статус-бар", "Notifications and status bar"), style = MaterialTheme.typography.titleSmall)
        var liveBar by rememberSaveable { mutableStateOf(viewModel.getLiveStatusBarEnabled()) }
        Row(
            Modifier.fillMaxWidth().clickable { liveBar = !liveBar; viewModel.setLiveStatusBarEnabled(liveBar) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = liveBar, onCheckedChange = { liveBar = it; viewModel.setLiveStatusBarEnabled(it) })
            Column {
                Text(tr("Статус-бар рейса (Live)", "Live flight status bar"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr("За 3 ч до вылета: таймер посадки, гейт, быстрый талон и погода прилёта.", "From 3h before departure: boarding timer, gate, quick pass and arrival weather."),
                    style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted,
                )
            }
        }
        var alertMode by remember { mutableStateOf(viewModel.getFlightAlertMode()) }
        Text(tr("Пуш-уведомления по рейсам", "Flight push alerts"), style = MaterialTheme.typography.titleSmall)
        ChoiceRow(
            listOf(
                com.skyguard.flight.FlightAlertMode.CRITICAL_ONLY to tr("Только важные", "Critical only"),
                com.skyguard.flight.FlightAlertMode.STATUS_BAR_ONLY to tr("Только статус-бар", "Status bar only"),
                com.skyguard.flight.FlightAlertMode.ALL to tr("Все события", "All updates"),
            ),
            alertMode,
        ) { chosen ->
            alertMode = chosen
            viewModel.setFlightAlertMode(chosen)
        }
        Text(
            when (alertMode) {
                com.skyguard.flight.FlightAlertMode.CRITICAL_ONLY -> tr(
                    "Гейт, терминал, задержка > 15 мин, отмена и пересадка. Рутина идёт в статус-бар.",
                    "Gate, terminal, delay > 15 min, cancellation and connection. Routine states stay in status bar.",
                )
                com.skyguard.flight.FlightAlertMode.STATUS_BAR_ONLY -> tr(
                    "Пуш-уведомления по рейсам отключены — вся информация в статус-баре.",
                    "Flight push alerts are off — all updates stay in the status bar.",
                )
                com.skyguard.flight.FlightAlertMode.ALL -> tr(
                    "Пуши приходят на любые изменения статуса, включая посадку и вылет.",
                    "Push alerts fire for all status changes, including boarding and departure.",
                )
            },
            style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted,
        )
        if (alertMode != com.skyguard.flight.FlightAlertMode.STATUS_BAR_ONLY) {
            var vibrate by rememberSaveable { mutableStateOf(viewModel.getAlertVibrationEnabled()) }
            Row(
                Modifier.fillMaxWidth().clickable { vibrate = !vibrate; viewModel.setAlertVibrationEnabled(vibrate) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = vibrate, onCheckedChange = { vibrate = it; viewModel.setAlertVibrationEnabled(it) })
                Column {
                    Text(tr("Вибрация для пушей", "Vibrate on alerts"), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        tr("Отключите, если нужны тихие баннеры без вибрации.", "Turn off for quiet banners without vibration."),
                        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted,
                    )
                }
            }
        }
        OutlinedButton(
            onClick = {
                val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                runCatching { context.startActivity(intent) }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
        ) {
            Text(tr("Системные каналы Android", "Android notification channels"))
        }
    }
}

@Composable
private fun KeysSection(viewModel: FlightDashboardViewModel, saved: ApiKeys, draft: ApiKeys, modules: Set<AppModule>, onDraft: (ApiKeys) -> Unit) {
    Text(tr("Состав списка меняется в «Модулях». Выберите источник, введите ключ и нажмите «Применить».",
        "The list depends on Modules. Choose a source, enter its key and tap Apply."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    if (Edition.play) KeyedSourcesList()
    if (Edition.play) QuotaCard(remember(saved) { viewModel.aeroDataBoxLimit() }, saved.rapidApi.isNotBlank())
    ApiSourceSettings(
        saved = saved, draft = draft, modules = modules, onChange = onDraft,
        onApply = { viewModel.saveKeys(it, close = false) },
        onCheckOpenSky = viewModel::checkOpenSkyProxy,
        onCheckVariFlight = viewModel::checkVariFlightProxy,
        onCheckConnections = viewModel::checkOagConnectionsKey,
        onCheckMaster = viewModel::checkOagMasterKey,
        onTrial = viewModel::trialSearch,
    )
    var transfer by rememberSaveable { mutableStateOf(false) }
    MetroFold(if (Edition.play) tr("Загрузить ключи из файла", "Load keys from a file")
        else tr("Загрузить ключи или выдать клиенту", "Load keys or give them to a client"), transfer, ".skyobs-keys") { transfer = !transfer }
    if (transfer) TesterKeysTabPanel(currentKeys = draft, onApplyImportedKeys = { viewModel.saveKeys(it, close = false) })
    var quotasOpen by rememberSaveable { mutableStateOf(!Edition.play) }
    MetroFold(tr("Квоты источников", "Source quotas"), quotasOpen, tr("Месяц / день", "Monthly / daily")) { quotasOpen = !quotasOpen }
    if (quotasOpen) {
        var quotaTick by remember { mutableStateOf(0) }
        val quotaRows = remember(saved, quotaTick) { viewModel.monthlyQuotaRows() }
        var editingRow by remember { mutableStateOf<com.skyguard.flight.SourceQuotaRow?>(null) }
        var limitInput by remember { mutableStateOf("") }
        var usedInput by remember { mutableStateOf("") }
        var resetDayInput by remember { mutableStateOf("") }
        HubCard {
            Text(
                tr("Нажмите на источник, чтобы задать свой расширенный лимит.", "Tap a source to set your own custom limit."),
                style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted,
            )
            quotaRows.forEach { row ->
                val frac = (row.used.toFloat() / row.limit.coerceAtLeast(1)).coerceIn(0f, 1f)
                val barColor = when {
                    frac >= 0.95f -> SkyTheme.colors.bad
                    frac >= 0.8f -> SkyTheme.colors.warn
                    else -> MaterialTheme.colorScheme.primary
                }
                val period = if (row.isDaily) tr("/день", "/day") else tr("/мес", "/mo")
                val metaSuffix = listOfNotNull(
                    row.serverRemaining?.let { tr("ост. %1\$s", "left %1\$s").format(java.util.Locale.ROOT, it) },
                    row.resetDay?.let { tr("сброс %1\$s-го", "resets day %1\$s").format(java.util.Locale.ROOT, it) },
                ).joinToString(" · ")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            editingRow = row
                            limitInput = row.limit.toString()
                            usedInput = row.used.toString()
                            resetDayInput = row.resetDay?.toString().orEmpty()
                        }
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(row.label, style = MaterialTheme.typography.bodyMedium)
                            if (metaSuffix.isNotBlank()) {
                                Text(metaSuffix, style = MaterialTheme.typography.labelSmall, color = SkyTheme.colors.muted)
                            }
                        }
                        Text(
                            "${row.used} / ${row.limit}$period" + if (row.customLimit != null) " *" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = barColor,
                        )
                    }
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.fillMaxWidth(),
                        color = barColor,
                    )
                }
            }
        }
        editingRow?.let { target ->
            AlertDialog(
                onDismissRequest = { editingRow = null },
                title = { Text(target.label) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedTextField(
                            value = limitInput,
                            onValueChange = { limitInput = it.filter(Char::isDigit).take(7) },
                            label = { Text(if (target.isDaily) tr("Лимит в день", "Daily limit") else tr("Лимит в месяц", "Monthly limit")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        androidx.compose.material3.OutlinedTextField(
                            value = usedInput,
                            onValueChange = { usedInput = it.filter(Char::isDigit).take(7) },
                            label = { Text(tr("Уже потрачено в этом периоде", "Already used this period")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!target.isDaily) {
                            androidx.compose.material3.OutlinedTextField(
                                value = resetDayInput,
                                onValueChange = { resetDayInput = it.filter(Char::isDigit).take(2) },
                                label = { Text(tr("День сброса месяца (1–28)", "Monthly reset day (1–28)")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        val parsedLimit = limitInput.toIntOrNull()?.takeIf { it > 0 }
                        val parsedUsed = usedInput.toIntOrNull()?.takeIf { it >= 0 }
                        val parsedReset = resetDayInput.toIntOrNull()?.takeIf { it in 1..28 }
                        viewModel.setQuotaSettings(target.key, parsedLimit, parsedUsed, parsedReset)
                        quotaTick++
                        editingRow = null
                    }) { Text(tr("Сохранить", "Save")) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        viewModel.setQuotaSettings(target.key, null, null, null)
                        quotaTick++
                        editingRow = null
                    }) { Text(tr("Сбросить", "Reset")) }
                },
            )
        }
    }
    var usage by rememberSaveable { mutableStateOf(false) }
    MetroFold(stringResource(R.string.ui_request_stats), usage) { usage = !usage }
    if (usage) {
        val (total, manual) = remember(saved) { viewModel.variFlightUsage() }
        if (total > 0) Text(stringResource(R.string.variflight_calls_badge, total, manual), style = MaterialTheme.typography.bodyMedium)
        val stats by produceState(viewModel.requestStatistics(), viewModel) {
            while (true) {
                kotlinx.coroutines.delay(3_000L)
                value = viewModel.requestStatistics()
            }
        }
        Text(stats, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
}

@Composable
private fun DataSection(viewModel: FlightDashboardViewModel, keys: ApiKeys, onExport: () -> Unit, onOpenKeys: () -> Unit, onOpenStats: () -> Unit) {
    val context = LocalContext.current
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::prepareBackupImport) }
    val lounges = remember { viewModel.getProfileLoungeCodes() }
    var journal by remember { mutableStateOf(loadStoredJournal(context)) }
    var status by remember { mutableStateOf("") }
    Text(tr("Все резервные копии в одном месте. Файлы .skyobs, .skyobs-wallet и .skyobs-keys зашифрованы и открываются на сайте.",
        "All backups in one place. The .skyobs, .skyobs-wallet and .skyobs-keys files are encrypted and open on the website."),
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.muted)
    HubCard {
        Text(tr("Какой файл за что отвечает?", "Which file is for what?"), style = MaterialTheme.typography.titleSmall)
        Text(
            tr(
                "• .skyobs / .json — полная копия: рейсы, архив, талоны, багаж → Данные и копии\n• .skyobs-wallet — только кошелёк (талоны, багаж, лаунж-карты, с паролем) → Кошелёк\n• .skyobs-keys — только личные API-ключи → API и ключи\n• .csv — таблица истории (в т.ч. myFR24 / Flightradar24) → Итоги → CSV\n• .pkpass / PDF — посадочный талон → Кошелёк",
                "• .skyobs / .json — full backup: flights, archive, passes, baggage → Data & backups\n• .skyobs-wallet — wallet only (passes, baggage, lounge cards, password-protected) → Wallet\n• .skyobs-keys — personal API keys only → API & keys\n• .csv — flight history table (incl. myFR24 / Flightradar24) → Stats → CSV\n• .pkpass / PDF — boarding pass → Wallet",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = SkyTheme.colors.muted,
        )
    }
    val backupChanges by BackupReminder.changes.collectAsState()
    val missing by produceState(emptyList<BackupKind>(), backupChanges, journal) { value = viewModel.missingBackups() }
    if (missing.isNotEmpty()) Text(tr("Нет свежей копии: ", "No recent backup: ") + missing.joinToString { it.title },
        style = MaterialTheme.typography.bodyMedium, color = SkyTheme.colors.accent)
    val damaged = remember(journal) { DamagedRecords.all(context).values.sumOf { it.size } }
    if (damaged > 0) Text(tr("Не удалось прочитать записей: %1\$s. Остальные на месте, а эти сохранены отдельно и попадут в полную копию JSON.", "Records that could not be read: %1\$s. The rest are in place. These are kept separately and go into the full JSON backup.").format(java.util.Locale.ROOT, damaged),
        style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    HubCard {
        Text(stringResource(R.string.data_hub_journal_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.data_hub_journal_desc, journal.size), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            JournalBackupPanel(rows = journal, blocked = false, report = { status = it }, restore = { restored ->
                saveStoredJournal(context, restored)
                journal = restored.sortedByDescending { it.day }
                status = context.getString(R.string.data_hub_journal_restored, restored.size)
            })
            TextButton(onClick = onOpenStats, shape = MaterialTheme.shapes.small) { Text(tr("CSV и статистика", "CSV & stats")) }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.accent)
    }
    HubCard { WalletBackupPanel(lounges, onRestored = viewModel::reloadWalletFromStorage) }
    HubCard {
        ApiKeysBackupPanel(keys)
        TextButton(onClick = onOpenKeys, shape = MaterialTheme.shapes.small) { Text(tr("Открыть «Мои API»", "Open My APIs")) }
    }
    HubCard {
        Text(stringResource(R.string.data_hub_json_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.data_hub_json_desc), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onExport, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_export_backup)) }
            OutlinedButton(onClick = { importBackup.launch(arrayOf("application/json", "*/*")) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_import_backup)) }
        }
        Text(stringResource(R.string.backup_private_data_notice), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
}

@Composable
private fun HubCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun RestoreDialog(preview: String, onExport: () -> Unit, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_restore_data)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preview)
                Text(tr("Копия включает личные данные, посадочные и коды залов. JSON без шифрования.", "The backup includes personal data, boarding passes and lounge codes. The JSON is not encrypted."))
                Text(stringResource(R.string.ui_restore_notice))
                OutlinedButton(onClick = onExport, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_backup_current)) }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm() }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_restore)) } },
        dismissButton = { TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
    )
}
