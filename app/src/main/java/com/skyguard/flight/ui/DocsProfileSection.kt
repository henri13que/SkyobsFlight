package com.skyguard.flight.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.skyguard.flight.DocsProfile
import com.skyguard.flight.DocsProfileStore
import com.skyguard.flight.IATA_TIMATIC_URL
import com.skyguard.flight.MrzDocument
import com.skyguard.flight.MrzParser
import com.skyguard.flight.RuPassportType
import com.skyguard.flight.VisaBenefits
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val visaOptions = listOf(
    "SCHENGEN" to "Шенген",
    "US" to "США",
    "GB" to "GB",
    "CA" to "Канада",
    "JP" to "Япония",
    "AU" to "AU",
    "NZ" to "NZ",
)

private val citizenshipQuickOptions = listOf(
    "RU" to "🇷🇺 РФ",
    "BY" to "🇧🇾 BY",
    "KZ" to "🇰🇿 KZ",
    "AM" to "🇦🇲 AM",
    "GE" to "🇬🇪 GE",
    "RS" to "🇷🇸 RS",
    "IL" to "🇮🇱 IL",
    "TR" to "🇹🇷 TR",
    "DE" to "🇩🇪 DE",
    "FR" to "🇫🇷 FR",
    "US" to "🇺🇸 US",
)

private val monthNamesRu = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)

private fun formatExpiryRu(yyyyMm: String): String {
    val m = Regex("""^(\d{4})-(\d{2})$""").matchEntire(yyyyMm) ?: return "не указано"
    val year = m.groupValues[1]
    val month = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return "не указано"
    return "${monthNamesRu[month - 1]} $year"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocsProfileSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by DocsProfileStore.observe(context).collectAsState()
    var open by remember { mutableStateOf(false) }
    var manualOpen by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var busyPhoto by remember { mutableStateOf(false) }

    var citizenships by remember(saved) { mutableStateOf(saved.citizenships) }
    var showOtherCit by remember { mutableStateOf(false) }
    var otherCitText by remember { mutableStateOf("") }
    var ruType by remember(saved) { mutableStateOf(saved.ruPassportType) }
    var visas by remember(saved) { mutableStateOf(saved.visas) }

    val now = remember { LocalDate.now() }
    val years = remember(now) { (now.year..(now.year + 15)).toList() }
    val parsedExp = remember(saved.expiryMonth) {
        Regex("""^(\d{4})-(\d{2})$""").matchEntire(saved.expiryMonth)?.let {
            it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
    }
    var hasExpiry by remember(saved.expiryMonth) { mutableStateOf(parsedExp != null) }
    var selectedYear by remember(saved.expiryMonth) { mutableIntStateOf(parsedExp?.first?.coerceIn(years.first(), years.last()) ?: (now.year + 5)) }
    var selectedMonth by remember(saved.expiryMonth) { mutableIntStateOf(parsedExp?.second?.coerceIn(1, 12) ?: now.monthValue) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var benefitCode by remember { mutableStateOf<String?>(null) }

    // Privacy-first: keep ONLY ISO2 citizenship, YYYY-MM expiry, or visa flag. Never keep name/number/photo!
    fun applyScannedMrz(mrz: MrzDocument) {
        if (mrz.isVisa) {
            val flag = MrzParser.visaFlagForIssuer(mrz.issuer)
            if (flag != null) {
                visas = visas + flag
                DocsProfileStore.save(
                    context,
                    DocsProfile(
                        enabled = saved.enabled,
                        citizenships = citizenships,
                        ruPassportType = ruType,
                        expiryMonth = if (hasExpiry) "%04d-%02d".format(selectedYear, selectedMonth) else "",
                        visas = visas,
                    ),
                )
                feedback = "Виза распознана и добавлена: $flag (номер и ФИО не сохраняются)."
                benefitCode = flag
            } else {
                feedback = "Виза распознана (${mrz.issuerIso2.ifBlank { mrz.issuer }}), выберите флаг вручную ниже."
                manualOpen = true
            }
        } else {
            benefitCode = null // Справка показывается только для виз и ВНЖ, НЕ для паспорта.
            val nat = mrz.nationalityIso2.ifBlank { mrz.issuerIso2 }
            val nextCits = if (nat.length == 2) setOf(nat) + (citizenships - "RU").takeIf { nat != "RU" }.orEmpty() else citizenships
            val expY = mrz.expiryDate.year.coerceIn(years.first(), years.last())
            val expM = mrz.expiryDate.monthValue
            citizenships = nextCits
            selectedYear = expY
            selectedMonth = expM
            hasExpiry = true
            DocsProfileStore.save(
                context,
                DocsProfile(
                    enabled = saved.enabled,
                    citizenships = nextCits,
                    ruPassportType = ruType,
                    expiryMonth = "%04d-%02d".format(expY, expM),
                    visas = visas,
                ),
            )
            feedback = "Паспорт считан: ${nextCits.joinToString("/")} · до ${monthNamesRu[expM - 1]} $expY. ФИО и номер не сохраняются." +
                (if ("RU" in nextCits && ruType == RuPassportType.UNKNOWN) " Ниже укажите тип паспорта РФ (10 л. био / 5 л.)." else "")
            if ("RU" in nextCits && ruType == RuPassportType.UNKNOWN) manualOpen = true
        }
    }

    val camPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanning = true
        else feedback = "Нет доступа к камере. Выберите фото паспорта или визы."
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyPhoto = true
        feedback = null
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val img = InputImage.fromFilePath(context, uri)
                    val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try { Tasks.await(reader.process(img)).text } finally { reader.close() }
                }.getOrDefault("")
            }
            val mrz = MrzParser.parse(text)
            if (mrz != null) applyScannedMrz(mrz)
            else feedback = "MRZ не распознана. Наведите на нижние 2–3 строки паспорта или визы."
            busyPhoto = false
        }
    }

    val typeShort = when (saved.ruPassportType) {
        RuPassportType.BIOMETRIC -> "10 л. био"
        RuPassportType.NON_BIOMETRIC -> "5 л. небио"
        RuPassportType.UNKNOWN -> "тип не указан"
    }
    val summary = saved.citizenships.joinToString("/") +
        (if ("RU" in saved.citizenships) " · $typeShort" else "") +
        (if (saved.expiryMonth.isNotBlank()) " · до ${formatExpiryRu(saved.expiryMonth)}" else "") +
        (if (saved.visas.isNotEmpty()) " · визы: ${saved.visas.joinToString(", ")}" else "")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("Визы и документы", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (saved.enabled) "Показаны подсказки на рейсах, пересадках и талонах"
                        else "Скрыто из интерфейса. Включите для доступа к проверке виз и MRZ.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = saved.enabled,
                    onCheckedChange = { checked ->
                        DocsProfileStore.save(context, saved.copy(enabled = checked))
                        if (!checked) {
                            open = false
                            scanning = false
                            benefitCode = null
                        }
                    },
                )
            }
            if (saved.enabled) {
                MetroFold("Мои документы и визы", open, summary) { open = !open }
                if (open) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF132A23),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "🔒 Считывание нужно только для удобства ввода. Сканер просто смотрит цифры в нижней строчке, чтобы подставить страну, месяц/год окончания или тип визы — само фото, ФИО, дата рождения и номер документа не сохраняются и никуда не отправляются.",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA6E9CA),
                        lineHeight = 16.sp,
                    )
                }

                // PRIMARY: scanner-first entry
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busyPhoto,
                        onClick = {
                            if (scanning) scanning = false
                            else camPermission.launch(Manifest.permission.CAMERA)
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (scanning) "Стоп" else "Сканер MRZ", fontSize = 13.sp) }
                    OutlinedButton(
                        enabled = !busyPhoto && !scanning,
                        onClick = { runCatching { photoPicker.launch("image/*") } },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (busyPhoto) "Читаю…" else "Фото", fontSize = 13.sp) }
                }

                if (scanning) {
                    val lifecycleOwner = LocalLifecycleOwner.current
                    val controller = remember { LifecycleCameraController(context) }
                    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { scanning = false }
                    DisposableEffect(controller, lifecycleOwner) {
                        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        val executor = ContextCompat.getMainExecutor(context)
                        var lastKey: String? = null
                        var active = true
                        controller.setImageAnalysisAnalyzer(
                            executor,
                            MlKitAnalyzer(listOf(reader), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, executor) { frame ->
                                if (!active) return@MlKitAnalyzer
                                val raw = frame.getValue(reader)?.text.orEmpty()
                                val mrz = MrzParser.parse(raw) ?: return@MlKitAnalyzer
                                val key = "${mrz.format}|${mrz.nationality}|${mrz.expiryDate}"
                                if (key == lastKey) {
                                    active = false
                                    scanning = false
                                    applyScannedMrz(mrz)
                                } else {
                                    lastKey = key
                                }
                            },
                        )
                        runCatching { controller.bindToLifecycle(lifecycleOwner) }.onFailure {
                            scanning = false
                            feedback = "Камера недоступна."
                        }
                        onDispose {
                            active = false
                            controller.clearImageAnalysisAnalyzer()
                            controller.unbind()
                            reader.close()
                        }
                    }
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                this.controller = controller
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Text(
                        "Наведите на 2–3 нижние строки (2 совпадающих кадра). Кадр обрабатывается в памяти и сразу удаляется — сохраняется только страна / срок.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                feedback?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }

                // Shown ONLY for visas & residence permits (NOT passports).
                benefitCode?.let { VisaBenefits.forCode(it) }?.let { guide ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF12253A),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(guide.title, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF8DD8FF))
                            guide.points.forEach { pt ->
                                Text("• $pt", fontSize = 11.5.sp, color = Color(0xFFDCEBFA), lineHeight = 15.sp)
                            }
                            Text(
                                "Сведения носят справочный характер: условия въезда зависят от кратности визы, типа ВНЖ и конкретного маршрута. Рекомендуется уточнить актуальные требования в системе IATA Timatic.",
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // SECONDARY: manual entry with circular wheels & chips
                MetroFold("Указать / поправить вручную (ролеты)", manualOpen) { manualOpen = !manualOpen }
                if (manualOpen) {
                    Text("Гражданство", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        citizenshipQuickOptions.forEach { (code, label) ->
                            val active = code in citizenships
                            FilterChip(
                                selected = active,
                                onClick = {
                                    val next = if (active) citizenships - code else citizenships + code
                                    citizenships = next.ifEmpty { setOf(code) }
                                },
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                        FilterChip(
                            selected = showOtherCit,
                            onClick = { showOtherCit = !showOtherCit },
                            label = { Text("+ другое", fontSize = 12.sp) },
                        )
                    }
                    if (showOtherCit) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = otherCitText,
                                onValueChange = { otherCitText = it.uppercase().take(2) },
                                label = { Text("ISO2 (напр. CY)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                val code = otherCitText.trim().uppercase()
                                if (code.length == 2 && code.all(Char::isLetter)) {
                                    citizenships = citizenships + code
                                    otherCitText = ""
                                    showOtherCit = false
                                }
                            }) { Text("Добавить") }
                        }
                    }

                    if ("RU" in citizenships) {
                        Text("Тип паспорта РФ", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                RuPassportType.UNKNOWN to "Не указано",
                                RuPassportType.BIOMETRIC to "10 л. био",
                                RuPassportType.NON_BIOMETRIC to "5 л. небио",
                            ).forEach { (type, lbl) ->
                                FilterChip(
                                    selected = ruType == type,
                                    onClick = { ruType = type },
                                    label = { Text(lbl, fontSize = 12.sp) },
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Срок действия: " + if (hasExpiry) "${monthNamesRu[selectedMonth - 1]} $selectedYear" else "не указано",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                        TextButton(onClick = { hasExpiry = !hasExpiry }) {
                            Text(if (hasExpiry) "Сбросить" else "Выбрать", fontSize = 12.sp)
                        }
                    }

                    if (hasExpiry) {
                        MonthYearWheelPicker(
                            month = selectedMonth,
                            year = selectedYear,
                            years = years,
                            onMonthChange = { selectedMonth = it },
                            onYearChange = { selectedYear = it },
                        )
                    }

                    Text("Действующие визы / ВНЖ", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        visaOptions.forEach { (code, label) ->
                            val active = code in visas
                            FilterChip(
                                selected = active,
                                onClick = {
                                if (active) {
                                    visas = visas - code
                                    if (benefitCode == code) benefitCode = null
                                } else {
                                    visas = visas + code
                                    benefitCode = code
                                }
                            },
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = {
                            val expStr = if (hasExpiry) "%04d-%02d".format(selectedYear, selectedMonth) else ""
                            DocsProfileStore.save(
                                context,
                                DocsProfile(
                                    enabled = saved.enabled,
                                    citizenships = citizenships,
                                    ruPassportType = ruType,
                                    expiryMonth = expStr,
                                    visas = visas,
                                ),
                            )
                            feedback = "Сохранено локально"
                        }) { Text("Сохранить", fontWeight = FontWeight.Bold) }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(IATA_TIMATIC_URL)))
                            }
                        }) { Text("IATA Timatic ↗") }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonthYearWheelPicker(
    month: Int,
    year: Int,
    years: List<Int>,
    onMonthChange: (Int) -> Unit,
    onYearChange: (Int) -> Unit,
) {
    val itemHeight = 38.dp
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.fillMaxWidth().height(itemHeight * 3).padding(horizontal = 8.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircularMonthWheel(
                    selectedMonth = month,
                    itemHeight = itemHeight,
                    onSelect = onMonthChange,
                    modifier = Modifier.weight(1.2f),
                )
                YearWheel(
                    years = years,
                    selectedYear = year,
                    itemHeight = itemHeight,
                    onSelect = onYearChange,
                    modifier = Modifier.weight(0.8f),
                )
            }
            Box(
                Modifier.fillMaxWidth().height(itemHeight).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(surfaceColor.copy(alpha = 0.85f), Color.Transparent))),
            )
            Box(
                Modifier.fillMaxWidth().height(itemHeight).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, surfaceColor.copy(alpha = 0.85f)))),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CircularMonthWheel(
    selectedMonth: Int,
    itemHeight: androidx.compose.ui.unit.Dp,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalCount = 12 * 100
    val startBase = (totalCount / 2) - ((totalCount / 2) % 12) + (selectedMonth - 1).coerceIn(0, 11)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = startBase)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val scope = rememberCoroutineScope()
    val centerMonth by remember {
        derivedStateOf { (state.firstVisibleItemIndex % 12) + 1 }
    }
    LaunchedEffect(centerMonth) {
        if (centerMonth != selectedMonth) onSelect(centerMonth)
    }

    LazyColumn(
        state = state,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(totalCount) { idx ->
            val m = (idx % 12) + 1
            val active = idx == state.firstVisibleItemIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable { scope.launch { state.animateScrollToItem(idx) } },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = monthNamesRu[m - 1],
                    fontSize = if (active) 16.sp else 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YearWheel(
    years: List<Int>,
    selectedYear: Int,
    itemHeight: androidx.compose.ui.unit.Dp,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initIdx = years.indexOf(selectedYear).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = initIdx)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val scope = rememberCoroutineScope()
    val centerYear by remember {
        derivedStateOf { years.getOrNull(state.firstVisibleItemIndex) ?: selectedYear }
    }
    LaunchedEffect(centerYear) {
        if (centerYear != selectedYear) onSelect(centerYear)
    }

    LazyColumn(
        state = state,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(years.size) { idx ->
            val y = years[idx]
            val active = idx == state.firstVisibleItemIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable { scope.launch { state.animateScrollToItem(idx) } },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = y.toString(),
                    fontSize = if (active) 16.sp else 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
