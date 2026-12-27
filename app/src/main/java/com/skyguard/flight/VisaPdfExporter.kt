package com.skyguard.flight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Экспорт выбранных архивных посадочных талонов в единый PDF A4 (например, для визового центра). */
internal object VisaPdfExporter {

    private const val PAGE_WIDTH = 595 // A4 pt (72 dpi)
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CARD_GAP = 18f
    private const val CARDS_PER_PAGE = 2

    suspend fun writePdf(
        context: Context,
        uri: Uri,
        passes: List<BoardingPass>,
        locale: Locale,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ordered = passes.sortedBy { it.flightDateIso.orEmpty() }
            if (ordered.isEmpty()) error("No boarding passes selected")
            val english = locale.language.lowercase().startsWith("en")
            val dateFmt = DateTimeFormatter.ofPattern(if (english) "dd MMM yyyy" else "dd.MM.yyyy", locale)
            val generatedOn = LocalDate.now().format(dateFmt)
            val pdf = PdfDocument()
            try {
                val pages = ordered.chunked(CARDS_PER_PAGE)
                pages.forEachIndexed { pageIndex, chunk ->
                    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex + 1).create()
                    val page = pdf.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    var y = MARGIN
                    y = drawHeader(canvas, y, generatedOn, ordered.size)
                    val footerReserve = 34f
                    val available = PAGE_HEIGHT - y - MARGIN - footerReserve
                    val cardHeight = (available - CARD_GAP * (CARDS_PER_PAGE - 1)) / CARDS_PER_PAGE

                    chunk.forEachIndexed { idx, pass ->
                        val top = y + idx * (cardHeight + CARD_GAP)
                        drawPassCard(canvas, pass, MARGIN, top, PAGE_WIDTH - MARGIN * 2, cardHeight, dateFmt, locale)
                    }

                    drawFooter(canvas, pageIndex + 1, pages.size)
                    pdf.finishPage(page)
                }

                context.contentResolver.openOutputStream(uri)?.use { out ->
                    pdf.writeTo(out)
                } ?: error("Cannot open output stream")
                ordered.size
            } finally {
                pdf.close()
            }
        }
    }

    private fun drawHeader(canvas: Canvas, top: Float, generatedOn: String, total: Int): Float {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 42, 67)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(82, 96, 109)
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val linePaint = Paint().apply {
            color = Color.rgb(0, 119, 182)
            strokeWidth = 2f
        }
        val title = tr("SkyObs · Архив посадочных талонов", "SkyObs · Boarding Pass Archive")
        val sub = tr("Перелётов: $total · Сформировано: $generatedOn · Локальный экспорт", "Flights: $total · Generated: $generatedOn · Local offline export")
        canvas.drawText(title, MARGIN, top + 16f, titlePaint)
        canvas.drawText(sub, MARGIN, top + 32f, subPaint)
        canvas.drawLine(MARGIN, top + 42f, PAGE_WIDTH - MARGIN, top + 42f, linePaint)
        return top + 58f
    }

    private fun drawFooter(canvas: Canvas, pageNum: Int, totalPages: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 134, 148)
            textSize = 9f
        }
        val linePaint = Paint().apply {
            color = Color.rgb(217, 226, 236)
            strokeWidth = 1f
        }
        val y = PAGE_HEIGHT - MARGIN
        canvas.drawLine(MARGIN, y - 16f, PAGE_WIDTH - MARGIN, y - 16f, linePaint)
        val note = tr("Сформировано на устройстве в SkyObs Flight", "Generated on device with SkyObs Flight")
        val pageLabel = tr("Стр. $pageNum из $totalPages", "Page $pageNum of $totalPages")
        canvas.drawText(note, MARGIN, y - 2f, paint)
        val pageWidth = paint.measureText(pageLabel)
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN - pageWidth, y - 2f, paint)
    }

    private fun drawPassCard(
        canvas: Canvas,
        pass: BoardingPass,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        dateFmt: DateTimeFormatter,
        locale: Locale,
    ) {
        val right = left + width
        val bottom = top + height
        val rect = RectF(left, top, right, bottom)

        val bgPaint = Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint().apply {
            color = Color.rgb(188, 204, 220)
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        val accentPaint = Paint().apply {
            color = Color.rgb(0, 119, 182)
            style = Paint.Style.FILL
        }
        canvas.drawRect(rect, bgPaint)
        canvas.drawRect(rect, borderPaint)
        canvas.drawRect(RectF(left, top, right, top + 6f), accentPaint)

        val textLeft = left + 16f
        val barcodeAreaWidth = 165f
        val infoMaxRight = right - barcodeAreaWidth - 18f

        val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 42, 67)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(72, 101, 129)
            textSize = 10.5f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 134, 148)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 42, 67)
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(82, 96, 109)
            textSize = 9.5f
        }

        val from = pass.fromIata?.uppercase().orEmpty().ifBlank { "—" }
        val to = pass.toIata?.uppercase().orEmpty().ifBlank { "—" }
        val routeText = "$from → $to"
        var curY = top + 36f
        canvas.drawText(routeText, textLeft, curY, routePaint)

        val fromCity = pass.fromIata?.let { AviationRegistry.findAirport(it)?.displayCity(locale) }.orEmpty()
        val toCity = pass.toIata?.let { AviationRegistry.findAirport(it)?.displayCity(locale) }.orEmpty()
        val cities = listOfNotNull(fromCity.takeIf(String::isNotBlank), toCity.takeIf(String::isNotBlank)).joinToString(" → ")
        if (cities.isNotBlank()) {
            curY += 16f
            canvas.drawText(clipText(cities, cityPaint, infoMaxRight - textLeft), textLeft, curY, cityPaint)
        }

        val formattedDate = pass.flightDateIso?.let {
            runCatching { LocalDate.parse(it).format(dateFmt) }.getOrDefault(it)
        } ?: "—"

        val col1 = textLeft
        val col2 = textLeft + 165f
        curY += 28f

        fun drawField(x: Float, y: Float, label: String, value: String, maxW: Float) {
            canvas.drawText(label.uppercase(locale), x, y, labelPaint)
            canvas.drawText(clipText(value.ifBlank { "—" }, valuePaint, maxW), x, y + 15f, valuePaint)
        }

        val flightLabel = pass.flightNumber?.takeIf(String::isNotBlank) ?: pass.carrierCode.orEmpty().ifBlank { "—" }
        drawField(col1, curY, tr("Рейс", "Flight"), flightLabel, 150f)
        drawField(col2, curY, tr("Дата", "Date"), formattedDate, infoMaxRight - col2)

        curY += 44f
        val pax = pass.passengerName?.takeIf(String::isNotBlank) ?: "—"
        drawField(col1, curY, tr("Пассажир", "Passenger"), pax, infoMaxRight - col1)

        curY += 44f
        drawField(col1, curY, "PNR", pass.pnr.orEmpty(), 150f)
        drawField(col2, curY, tr("Место", "Seat"), pass.seat.orEmpty(), 75f)
        val seqX = col2 + 85f
        if (seqX < infoMaxRight - 20f) {
            drawField(seqX, curY, tr("Рег.", "Seq"), pass.sequence.orEmpty(), infoMaxRight - seqX)
        }

        curY += 44f
        val cabin = pass.cabinTitle?.takeIf(String::isNotBlank) ?: pass.cabinCode.orEmpty()
        drawField(col1, curY, tr("Класс", "Cabin"), cabin, 150f)
        drawField(col2, curY, tr("Источник", "Source"), pass.safeSource, infoMaxRight - col2)

        // Small footer info line inside card
        val segCount = pass.segments?.size ?: 1
        val segNote = if (segCount > 1) {
            tr("Сегментов: $segCount", "Segments: $segCount")
        } else {
            if (pass.isIataBcbp) "IATA BCBP" else pass.safeOriginalFormat.name
        }
        canvas.drawText(segNote, textLeft, bottom - 16f, metaPaint)

        // Barcode area on the right side
        val bcLeft = right - barcodeAreaWidth - 10f
        val bcBoxTop = top + 28f
        val bcBoxSize = barcodeAreaWidth - 10f
        val bcRect = RectF(bcLeft, bcBoxTop, bcLeft + bcBoxSize, bcBoxTop + bcBoxSize)
        val bcBg = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val bcBorder = Paint().apply { color = Color.rgb(217, 226, 236); style = Paint.Style.STROKE; strokeWidth = 1f }
        canvas.drawRect(bcRect, bcBg)
        canvas.drawRect(bcRect, bcBorder)

        val format = pass.safeOriginalFormat
        val encoding = pass.pkPassEncoding?.takeIf(String::isNotBlank) ?: "UTF-8"
        val bmp = BarcodeCodec.renderBarcodeBitmap(pass.rawValue, format, encoding)
        if (bmp != null) {
            val pad = 8f
            val availW = bcBoxSize - pad * 2
            val availH = bcBoxSize - pad * 2
            val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val dstLeft = bcLeft + pad + (availW - drawW) / 2f
            val dstTop = bcBoxTop + pad + (availH - drawH) / 2f
            canvas.drawBitmap(
                bmp,
                Rect(0, 0, bmp.width, bmp.height),
                RectF(dstLeft, dstTop, dstLeft + drawW, dstTop + drawH),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            bmp.recycle()
        }
        val formatCaption = tr("Код: ${format.name}", "Scan format: ${format.name}")
        val capW = metaPaint.measureText(formatCaption)
        canvas.drawText(formatCaption, bcLeft + (bcBoxSize - capW) / 2f, bcBoxTop + bcBoxSize + 18f, metaPaint)
    }

    private fun clipText(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 8f || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
