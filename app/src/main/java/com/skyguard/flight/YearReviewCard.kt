package com.skyguard.flight

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class YearReviewData(
    val periodLabel: String,
    val flightsCount: Int,
    val totalKm: Long,
    val earthLaps: Double,
    val totalMinutes: Long,
    val airportsCount: Int,
    val countriesCount: Int,
    val airlinesCount: Int,
    val longestRoute: String?,
    val longestKm: Int?,
    val topAirline: String?,
    val topAirport: String?,
    val topAircraft: String?,
)

private fun haversineKmReview(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return (2 * r * atan2(sqrt(a), sqrt(1 - a))).roundToInt()
}

internal fun buildYearReviewData(
    legs: List<JournalLeg>,
    periodLabel: String,
    registry: Map<String, AirportEntry?>,
): YearReviewData {
    var kmTotal = 0L
    var longestRoute: String? = null
    var longestKm = 0
    for (leg in legs) {
        val a = registry[leg.from]
        val b = registry[leg.to]
        if (a != null && b != null) {
            val d = haversineKmReview(a.lat, a.lon, b.lat, b.lon)
            kmTotal += d
            if (d > longestKm) {
                longestKm = d
                longestRoute = "${leg.from} \u2192 ${leg.to}"
            }
        }
    }
    val totalMinutes = legs.mapNotNull { it.minutes?.takeIf { m -> m > 0 }?.toLong() }.sum()
    val airports = legs.flatMap { listOf(it.from, it.to) }.filter(String::isNotBlank)
    val countries = airports.mapNotNull { registry[it]?.country?.takeIf(String::isNotBlank) }.distinct()
    val airlines = legs.mapNotNull { journalCarrier(it, false)?.takeIf(String::isNotBlank) }
    val models = legs.mapNotNull { it.model?.trim()?.takeIf(String::isNotBlank) }

    val topAirlineEntry = airlines.groupingBy { it }.eachCount().maxByOrNull { it.value }
    val topAirlineLabel = topAirlineEntry?.let { (code, cnt) ->
        val name = if (code.length in 2..3) AviationRegistry.findAirline(code)?.nameEn?.takeIf(String::isNotBlank) ?: code else code
        "$name · $cnt"
    }
    val topAirportEntry = airports.groupingBy { it }.eachCount().maxByOrNull { it.value }
    val topAirportLabel = topAirportEntry?.let { (code, cnt) ->
        val city = registry[code]?.let { if (englishUi()) it.cityEn.ifBlank { it.cityRu } else it.cityRu.ifBlank { it.cityEn } }
        listOfNotNull(code, city?.takeIf(String::isNotBlank)).joinToString(" · ") + " · $cnt"
    }
    val topAircraftEntry = models.groupingBy { it }.eachCount().maxByOrNull { it.value }
    val topAircraftLabel = topAircraftEntry?.let { (m, cnt) -> "$m · $cnt" }

    return YearReviewData(
        periodLabel = periodLabel,
        flightsCount = legs.size,
        totalKm = kmTotal,
        earthLaps = kmTotal / 40_075.0,
        totalMinutes = totalMinutes,
        airportsCount = airports.distinct().size,
        countriesCount = countries.size,
        airlinesCount = airlines.distinct().size,
        longestRoute = longestRoute,
        longestKm = longestKm.takeIf { it > 0 },
        topAirline = topAirlineLabel,
        topAirport = topAirportLabel,
        topAircraft = topAircraftLabel,
    )
}

internal fun renderYearReviewBitmap(data: YearReviewData, portrait9x16: Boolean): Bitmap {
    val w = 1080
    val h = if (portrait9x16) 1920 else 1080
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bgTop = android.graphics.Color.parseColor("#07111F")
    val bgMid = android.graphics.Color.parseColor("#0F2442")
    val bgBot = android.graphics.Color.parseColor("#081527")
    val accent = android.graphics.Color.parseColor("#38BDF8")
    val accent2 = android.graphics.Color.parseColor("#A855F7")
    val gold = android.graphics.Color.parseColor("#FBBF24")
    val white = android.graphics.Color.WHITE
    val soft = android.graphics.Color.parseColor("#94A3B8")
    val cardFill = android.graphics.Color.parseColor("#142640")
    val cardStroke = android.graphics.Color.parseColor("#25436B")

    // Background gradient
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(bgTop, bgMid, bgBot), null, Shader.TileMode.CLAMP)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

    // Subtle radial sky glow
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(w * 0.85f, h * 0.16f, w * 0.7f, android.graphics.Color.argb(65, 56, 189, 248), 0, Shader.TileMode.CLAMP)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glowPaint)

    // Top rainbow/sky accent strip (Metro 0px)
    val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(accent, accent2, gold), null, Shader.TileMode.CLAMP)
    }
    c.drawRect(0f, 0f, w.toFloat(), 14f, stripPaint)

    // Decorative flight arcs in background
    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = android.graphics.Color.argb(36, 56, 189, 248)
    }
    val arcPath = Path().apply {
        moveTo(-40f, h * 0.72f)
        quadTo(w * 0.45f, h * 0.48f, w + 40f, h * 0.62f)
        moveTo(-20f, h * 0.82f)
        quadTo(w * 0.52f, h * 0.58f, w + 20f, h * 0.76f)
    }
    c.drawPath(arcPath, arcPaint)

    val pad = 72f
    val topY = if (portrait9x16) 150f else 92f

    // Brand + period header
    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        textSize = 36f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.16f
    }
    c.drawText("SKYOBS", pad, topY, brandPaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = white
        textSize = if (portrait9x16) 76f else 62f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val headerTitle = tr("Обзор полётов", "Flight Review")
    c.drawText(headerTitle, pad, topY + (if (portrait9x16) 96f else 78f), titlePaint)

    val periodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = gold
        textSize = if (portrait9x16) 44f else 38f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    c.drawText(data.periodLabel, pad, topY + (if (portrait9x16) 156f else 130f), periodPaint)

    // KPI tiles (2 columns x 3 rows)
    val gridTop = topY + (if (portrait9x16) 225f else 172f)
    val gap = 22f
    val colW = (w - pad * 2 - gap) / 2f
    val rowH = if (portrait9x16) 200f else 142f
    val kmStr = if (data.totalKm > 0) String.format(Locale.US, "%,d", data.totalKm).replace(',', ' ') + tr(" км", " km") else "\u2014"
    val lapsHint = if (data.earthLaps >= 0.05) {
        String.format(Locale.US, "%.1f\u00d7 ", data.earthLaps) + tr("вокруг Земли", "around Earth")
    } else tr("По дуге", "Great circle")
    val timeStr = if (data.totalMinutes > 0) profileTime(data.totalMinutes) else "\u2014"

    val tiles = listOf(
        Triple(data.flightsCount.toString(), tr("Перелёты", "Flights"), white),
        Triple(kmStr, lapsHint, accent),
        Triple(timeStr, tr("Время в пути", "Travel time"), white),
        Triple(data.airportsCount.toString(), tr("Аэропорты", "Airports"), accent),
        Triple(data.countriesCount.toString(), tr("Страны", "Countries"), gold),
        Triple(data.airlinesCount.toString(), tr("Авиакомпании", "Airlines"), white),
    )

    val tileBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardFill }
    val tileBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = cardStroke }
    val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = if (portrait9x16) 56f else 44f
    }
    val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = soft
        textSize = if (portrait9x16) 28f else 24f
    }

    tiles.forEachIndexed { idx, (mainVal, sub, tint) ->
        val col = idx % 2
        val row = idx / 2
        val x = pad + col * (colW + gap)
        val y = gridTop + row * (rowH + gap)
        val rect = RectF(x, y, x + colW, y + rowH)
        c.drawRect(rect, tileBg)
        c.drawRect(rect, tileBorder)
        valPaint.color = tint
        c.drawText(mainVal, x + 28f, y + (if (portrait9x16) 96f else 72f), valPaint)
        c.drawText(sub, x + 28f, y + (if (portrait9x16) 148f else 112f), lblPaint)
    }

    // Highlights card
    val hiTop = gridTop + 3 * (rowH + gap) + (if (portrait9x16) 28f else 12f)
    val hiRows = listOfNotNull(
        data.longestRoute?.let { r ->
            val km = data.longestKm?.let { " · ${String.format(Locale.US, "%,d", it).replace(',', ' ')}${tr(" км", " km")}" }.orEmpty()
            tr("Самый длинный маршрут", "Longest route") to "$r$km"
        },
        data.topAirline?.let { tr("Любимая авиакомпания", "Top airline") to it },
        data.topAirport?.let { tr("Частый аэропорт", "Top airport") to it },
        data.topAircraft?.let { tr("Частый самолёт", "Top aircraft") to it },
    )
    if (hiRows.isNotEmpty()) {
        val lineStep = if (portrait9x16) 108f else 62f
        val hiH = (hiRows.size * lineStep + 40f).coerceAtMost(h - hiTop - 108f)
        val hiRect = RectF(pad, hiTop, w - pad, hiTop + hiH)
        c.drawRect(hiRect, tileBg)
        c.drawRect(hiRect, tileBorder)
        val hiLbl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = soft; textSize = if (portrait9x16) 25f else 21f }
        val hiVal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = white
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = if (portrait9x16) 34f else 27f
        }
        hiRows.forEachIndexed { i, (k, v) ->
            val ly = hiTop + 44f + i * lineStep
            if (ly + 30f < hiTop + hiH) {
                if (portrait9x16) {
                    c.drawText(k, pad + 28f, ly, hiLbl)
                    c.drawText(v.take(36), pad + 28f, ly + 42f, hiVal)
                } else {
                    c.drawText(k, pad + 28f, ly + 8f, hiLbl)
                    val trimmed = v.take(30)
                    val tw = hiVal.measureText(trimmed)
                    c.drawText(trimmed, w - pad - 28f - tw, ly + 8f, hiVal)
                }
            }
        }
    }

    // Footer
    val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = soft
        textSize = 24f
    }
    c.drawText("skyobs.fly · " + tr("Личный журнал перелётов", "Personal flight logbook"), pad, h - 48f, footPaint)
    return bmp
}

private fun shareReviewBitmap(context: Context, bmp: Bitmap, periodLabel: String): Boolean = runCatching {
    val dir = File(context.cacheDir, "cards").apply { mkdirs() }
    val safeName = periodLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "all" }
    val outFile = File(dir, "SkyObs_Review_$safeName.png")
    FileOutputStream(outFile).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, tr("Поделиться обзором года", "Share Year in Review")))
    true
}.getOrDefault(false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YearReviewDialog(
    data: YearReviewData,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var portrait by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val bitmap = remember(data, portrait) { renderYearReviewBitmap(data, portrait) }
    DisposableEffect(bitmap) {
        onDispose { if (!bitmap.isRecycled) bitmap.recycle() }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val fresh = renderYearReviewBitmap(data, portrait)
                    try {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                            fresh.compress(Bitmap.CompressFormat.PNG, 100, out)
                        }
                    } finally {
                        fresh.recycle()
                    }
                    true
                }.getOrDefault(false)
            }
            status = if (ok) tr("\u2713 Карточка PNG сохранена", "\u2713 PNG card saved")
            else tr("Не удалось сохранить PNG", "Could not save PNG")
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(tr("Обзор года · карточка", "Year in Review · card")) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, stringResource(R.string.ui_close))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        shape = MaterialTheme.shapes.small,
                        selected = !portrait,
                        onClick = { portrait = false },
                        label = { Text(tr("1:1 Квадрат", "1:1 Square")) },
                    )
                    FilterChip(
                        shape = MaterialTheme.shapes.small,
                        selected = portrait,
                        onClick = { portrait = true },
                        label = { Text(tr("9:16 Сторис", "9:16 Stories")) },
                    )
                }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = tr("Предпросмотр карточки обзора года", "Year in Review card preview"),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(if (portrait) 0.72f else 1f)
                        .aspectRatio(if (portrait) 9f / 16f else 1f),
                )
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val ok = shareReviewBitmap(context, bitmap, data.periodLabel)
                            if (!ok) status = tr("Не удалось открыть меню отправки", "Could not open share sheet")
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Поделиться", "Share"))
                    }
                    OutlinedButton(
                        onClick = {
                            val suffix = if (portrait) "9x16" else "1x1"
                            saveLauncher.launch("SkyObs_Review_${data.periodLabel.replace(' ', '_')}_$suffix.png")
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Сохранить PNG", "Save PNG"))
                    }
                }
            }
        }
    }
}
