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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.skyguard.flight.R
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.uiLocale
import androidx.compose.ui.res.stringResource
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val visaOptionSpecs = listOf(
    "SCHENGEN" to R.string.dp_visa_schengen,
    "US" to R.string.dp_visa_us,
    "GB" to null,
    "CA" to R.string.dp_visa_ca,
    "JP" to R.string.dp_visa_jp,
    "AU" to null,
    "NZ" to null,
)

private val citizenshipQuickCodes = listOf(
    "RU" to null,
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

private fun monthNames(english: Boolean): List<String> = if (english) listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
) else listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)

private fun formatExpiry(yyyyMm: String, english: Boolean, notSet: String): String {
    val m = Regex("""^(\d{4})-(\d{2})$""").matchEntire(yyyyMm) ?: return notSet
    val year = m.groupValues[1]
    val month = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return notSet
    return "${monthNames(english)[month - 1]} $year"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocsProfileSection(showSwitch: Boolean = true) {
    val context = LocalContext.current
    val isEnglish = context.uiLocale().language.equals("en", ignoreCase = true)
    val months = remember(isEnglish) { monthNames(isEnglish) }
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
                feedback = context.getString(R.string.dp_visa_added, flag)
                benefitCode = flag
            } else {
                feedback = context.getString(R.string.dp_visa_pick_manual, mrz.issuerIso2.ifBlank { mrz.issuer })
                manualOpen = true
            }
        } else {
            benefitCode = null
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
            feedback = context.getString(R.string.dp_passport_read, nextCits.joinToString("/"), months[expM - 1], expY) +
                (if ("RU" in nextCits && ruType == RuPassportType.UNKNOWN) context.getString(R.string.dp_passport_pick_ru_type) else "")
            if ("RU" in nextCits && ruType == RuPassportType.UNKNOWN) manualOpen = true
        }
    }

    val camPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanning = true
        else feedback = context.getString(R.string.dp_no_camera)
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
            else feedback = context.getString(R.string.dp_mrz_not_found)
            busyPhoto = false
        }
    }

    val typeShort = stringResource(when (saved.ruPassportType) {
        RuPassportType.BIOMETRIC -> R.string.dp_ru_bio
        RuPassportType.NON_BIOMETRIC -> R.string.dp_ru_nonbio
        RuPassportType.UNKNOWN -> R.string.dp_ru_unknown
    })
    val notSetText = stringResource(R.string.dp_not_set)
    val summary = saved.citizenships.joinToString("/") +
        (if ("RU" in saved.citizenships) " · $typeShort" else "") +
        (if (saved.expiryMonth.isNotBlank()) stringResource(R.string.dp_until_part, formatExpiry(saved.expiryMonth, isEnglish, notSetText)) else "") +
        (if (saved.visas.isNotEmpty()) stringResource(R.string.dp_visas_part, saved.visas.joinToString(", ")) else "")

    val sky = SkyTheme.colors
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (saved.enabled) sky.goodBg else sky.card,
        border = BorderStroke(
            width = if (saved.enabled) 2.dp else 1.5.dp,
            color = if (saved.enabled) sky.good else sky.outline,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showSwitch) Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val next = !saved.enabled
                        DocsProfileStore.save(context, saved.copy(enabled = next))
                        if (!next) {
                            open = false
                            scanning = false
                            benefitCode = null
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.dp_toggle_title),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (saved.enabled) sky.onGoodBg else sky.heading,
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (saved.enabled) sky.good else sky.track,
                        ) {
                            Text(
                                text = if (saved.enabled) "ON" else "OFF",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (saved.enabled) sky.onAccent else sky.body,
                                letterSpacing = 0.6.sp,
                            )
                        }
                    }
                    Text(
                        stringResource(if (saved.enabled) R.string.dp_toggle_on else R.string.dp_toggle_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (saved.enabled) sky.onGoodBg else sky.muted,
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
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = sky.onAccent,
                        checkedTrackColor = sky.good,
                        checkedBorderColor = sky.good,
                        uncheckedThumbColor = sky.body,
                        uncheckedTrackColor = sky.track,
                        uncheckedBorderColor = sky.outline,
                    ),
                )
            }
            if (saved.enabled) {
                Text(com.skyguard.flight.visaScope() + ". " + stringResource(R.string.visa_scope_notice), style = MaterialTheme.typography.titleSmall)
                MetroFold(stringResource(R.string.dp_fold_title), open, summary) { open = !open }
                if (open) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = sky.infoBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.dp_privacy_note),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = sky.onInfoBg,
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
                        shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(if (scanning) R.string.dp_stop else R.string.dp_scanner_btn), fontSize = 13.sp) }
                    OutlinedButton(
                        enabled = !busyPhoto && !scanning,
                        onClick = { runCatching { photoPicker.launch("image/*") } },
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(if (busyPhoto) R.string.dp_reading else R.string.dp_photo_btn), fontSize = 13.sp) }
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
                            feedback = context.getString(R.string.dp_cam_unavailable)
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
                        modifier = Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.small),
                    )
                    Text(
                        stringResource(R.string.dp_cam_hint),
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
                        shape = MaterialTheme.shapes.small,
                        color = sky.infoBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(guide.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = sky.onInfoBg)
                            guide.points.forEach { pt ->
                                Text("• $pt", fontSize = 12.sp, color = sky.body, lineHeight = 16.sp)
                            }
                            Text(
                                stringResource(R.string.dp_benefits_disclaimer),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // SECONDARY: manual entry with circular wheels & chips
                MetroFold(stringResource(R.string.dp_manual_fold), manualOpen) { manualOpen = !manualOpen }
                if (manualOpen) {
                    Text(stringResource(R.string.dp_citizenship), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        citizenshipQuickCodes.forEach { (code, fixedLabel) ->
                            val label = fixedLabel ?: stringResource(R.string.dp_cit_ru)
                            val active = code in citizenships
                            FilterChip(
                                selected = active,
                                onClick = {
                                    val next = if (active) citizenships - code else citizenships + code
                                    citizenships = next.ifEmpty { setOf(code) }
                                },
                                label = { Text(label, fontSize = 12.sp) },
                                shape = MaterialTheme.shapes.small,
                            )
                        }
                        FilterChip(
                            selected = showOtherCit,
                            onClick = { showOtherCit = !showOtherCit },
                            label = { Text(stringResource(R.string.dp_other_cit), fontSize = 12.sp) },
                            shape = MaterialTheme.shapes.small,
                        )
                    }
                    if (showOtherCit) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = otherCitText,
                                onValueChange = { otherCitText = it.uppercase().take(2) },
                                label = { Text(stringResource(R.string.dp_iso2_label)) },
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
                            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.dp_add)) }
                        }
                    }

                    if ("RU" in citizenships) {
                        Text(stringResource(R.string.dp_ru_type_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                RuPassportType.UNKNOWN to R.string.dp_not_set_cap,
                                RuPassportType.BIOMETRIC to R.string.dp_ru_bio,
                                RuPassportType.NON_BIOMETRIC to R.string.dp_ru_nonbio,
                            ).forEach { (type, lblRes) ->
                                FilterChip(
                                    selected = ruType == type,
                                    onClick = { ruType = type },
                                    label = { Text(stringResource(lblRes), fontSize = 12.sp) },
                                    shape = MaterialTheme.shapes.small,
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
                            stringResource(
                                R.string.dp_expiry_label,
                                if (hasExpiry) "${months[selectedMonth - 1]} $selectedYear" else notSetText,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                        TextButton(onClick = { hasExpiry = !hasExpiry }, shape = MaterialTheme.shapes.small) {
                            Text(stringResource(if (hasExpiry) R.string.fl_reset else R.string.dp_choose), fontSize = 12.sp)
                        }
                    }

                    if (hasExpiry) {
                        MonthYearWheelPicker(
                            month = selectedMonth,
                            year = selectedYear,
                            years = years,
                            months = months,
                            onMonthChange = { selectedMonth = it },
                            onYearChange = { selectedYear = it },
                        )
                    }

                    Text(stringResource(R.string.dp_visas_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        visaOptionSpecs.forEach { (code, lblRes) ->
                            val label = lblRes?.let { stringResource(it) } ?: code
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
                                shape = MaterialTheme.shapes.small,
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
                            feedback = context.getString(R.string.dp_saved_local)
                        }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_save), fontWeight = FontWeight.Bold) }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(IATA_TIMATIC_URL)))
                            }
                        }, shape = MaterialTheme.shapes.small) { Text("IATA Timatic ↗") }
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
    months: List<String>,
    onMonthChange: (Int) -> Unit,
    onYearChange: (Int) -> Unit,
) {
    val itemHeight = 38.dp
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        shape = MaterialTheme.shapes.small,
        color = surfaceColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.fillMaxWidth().height(itemHeight * 3).padding(horizontal = 8.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .align(Alignment.Center)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircularMonthWheel(
                    selectedMonth = month,
                    months = months,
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
    months: List<String>,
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
                    text = months[m - 1],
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
