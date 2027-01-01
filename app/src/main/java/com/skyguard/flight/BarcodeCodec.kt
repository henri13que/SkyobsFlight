package com.skyguard.flight

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.graphics.createBitmap
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DecodedBarcode(
    val rawValue: String,
    val format: BarcodeDisplayFormat,
    val pageDetails: ExtractedPassDetails? = null,
)

data class BarcodeImportResult(
    val codes: List<DecodedBarcode>,
    val unscannedPages: Int = 0,
    val pkPass: BoardingPass? = null,
    val extractedDetails: ExtractedPassDetails? = null,
)

object BarcodeCodec {

    private val allFormatsOptions = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
        .build()

    /**
     * Генерирует чёткий Bitmap в формате QR, PDF417 или Aztec для конвертации прямо в приложении.
     */
    fun renderBarcodeBitmap(payload: String, format: BarcodeDisplayFormat, encoding: String = "UTF-8"): Bitmap? {
        if (payload.isBlank()) return null
        val (zxingFormat, width, height, hints) = when (format) {
            BarcodeDisplayFormat.QR -> Quad(
                BarcodeFormat.QR_CODE,
                720,
                720,
                mapOf(
                    EncodeHintType.CHARACTER_SET to encoding,
                    EncodeHintType.MARGIN to 4,
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                ),
            )
            BarcodeDisplayFormat.PDF417 -> Quad(
                BarcodeFormat.PDF_417,
                960,
                340,
                mapOf(
                    EncodeHintType.CHARACTER_SET to encoding,
                    EncodeHintType.MARGIN to 8,
                ),
            )
            BarcodeDisplayFormat.AZTEC -> Quad(
                BarcodeFormat.AZTEC,
                720,
                720,
                mapOf(
                    EncodeHintType.CHARACTER_SET to encoding,
                    EncodeHintType.MARGIN to 1,
                ),
            )
        }
        return runCatching {
            val matrix: BitMatrix = MultiFormatWriter().encode(payload, zxingFormat, width, height, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            createBitmap(w, h).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    /**
     * Извлекает текст из PDF (до 4 страниц) или изображения через локальный ML Kit OCR для формы «Из брони / билета».
     */
    suspend fun extractTextFromDocument(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val ocrReader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            if (isPdfUri(context, uri)) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext ""
                pfd.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        val pages = minOf(renderer.pageCount, 4)
                        val sb = StringBuilder()
                        for (i in 0 until pages) {
                            renderer.openPage(i).use { page ->
                                val (bmpW, bmpH) = documentBitmapSize(page.width, page.height, 2000, 2800)
                                val bitmap = createBitmap(bmpW, bmpH)
                                try {
                                    Canvas(bitmap).drawColor(Color.WHITE)
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val txt = runCatching { ocrReader.awaitText(InputImage.fromBitmap(bitmap, 0)) }.getOrDefault("")
                                    if (txt.isNotBlank()) sb.appendLine(txt)
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }
                        sb.toString().trim()
                    }
                }
            } else {
                val direct = runCatching { ocrReader.awaitText(InputImage.fromFilePath(context, uri)) }.getOrDefault("")
                if (direct.isNotBlank()) return@withContext direct.trim()
                val bitmap = decodeSampledBitmap(context, uri, maxDim = 2200) ?: return@withContext ""
                try {
                    runCatching { ocrReader.awaitText(InputImage.fromBitmap(bitmap, 0)) }.getOrDefault("").trim()
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            runCatching { ocrReader.close() }
        }
    }

    /**
     * Считывает штрих-коды (QR, PDF417, Aztec, 1D) из выбранного изображения или PDF-документа.
     */
    suspend fun decodeFromUri(context: Context, uri: Uri): List<DecodedBarcode> = decodeDocument(context, uri).codes

    suspend fun decodeDocument(
        context: Context,
        uri: Uri,
        allowPkPass: Boolean = false,
        pkPassMime: Boolean = false,
    ): BarcodeImportResult = withContext(Dispatchers.IO) {
        if (allowPkPass && (
                pkPassMime || context.contentResolver.getType(uri)?.substringBefore(';')?.trim()
                    ?.equals(PkPassImport.MIME_TYPE, ignoreCase = true) == true ||
                    queryDisplayName(context, uri)?.endsWith(".pkpass", ignoreCase = true) == true
                )
        ) {
            val pass = context.contentResolver.openInputStream(uri)?.use(PkPassImport::read) ?: throw PkPassImport.Invalid()
            return@withContext BarcodeImportResult(listOf(DecodedBarcode(pass.rawValue, pass.safeOriginalFormat)), pkPass = pass)
        }
        val scanner = BarcodeScanning.getClient(allFormatsOptions)
        val ocrReader = if (allowPkPass) TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) else null
        try {
            val found = mutableListOf<DecodedBarcode>()
            val extractedHolder = arrayOfNulls<ExtractedPassDetails>(1)
            val unscanned = if (isPdfUri(context, uri)) {
                decodePdf(context, uri, scanner, ocrReader, found, extractedHolder)
            } else {
                decodeImage(context, uri, scanner, ocrReader, found, extractedHolder)
                0
            }
            BarcodeImportResult(
                codes = found.distinctBy { it.rawValue },
                unscannedPages = unscanned,
                extractedDetails = extractedHolder[0],
            )
        } finally {
            runCatching { scanner.close() }
            runCatching { ocrReader?.close() }
        }
    }

    private suspend fun decodePdf(
        context: Context,
        uri: Uri,
        scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
        ocrReader: com.google.mlkit.vision.text.TextRecognizer?,
        out: MutableList<DecodedBarcode>,
        extractedHolder: Array<ExtractedPassDetails?>,
    ): Int {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return 0
        return pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val maxPages = minOf(renderer.pageCount, 24)
                var ocrPages = 0
                for (i in 0 until maxPages) {
                    renderer.openPage(i).use { page ->
                        val (bmpW, bmpH) = documentBitmapSize(page.width, page.height, 2400, 3400)
                        val bitmap = createBitmap(bmpW, bmpH)
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val pageCodes = mutableListOf<DecodedBarcode>()
                            extractBarcodesFromBitmap(bitmap, scanner, pageCodes)
                            if (pageCodes.isNotEmpty()) {
                                // Read surrounding text strictly per page so multi-segment PDFs never bleed boarding time / terminal across pages.
                                val pageDetails = if (ocrReader != null && ocrPages < 12) {
                                    ocrPages++
                                    extractDetailsFromBitmap(bitmap, ocrReader)
                                } else null
                                if (pageDetails != null) {
                                    extractedHolder[0] = extractedHolder[0]?.mergeWith(pageDetails) ?: pageDetails
                                }
                                out += pageCodes.map { it.copy(pageDetails = pageDetails) }
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
                renderer.pageCount - maxPages
            }
        }
    }

    private suspend fun decodeImage(
        context: Context,
        uri: Uri,
        scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
        ocrReader: com.google.mlkit.vision.text.TextRecognizer?,
        out: MutableList<DecodedBarcode>,
        extractedHolder: Array<ExtractedPassDetails?>,
    ) {
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val barcodes = scanner.awaitProcess(image)
            barcodes.mapNotNullTo(out) { b ->
                b.rawValue?.takeIf { it.isNotBlank() }?.let { raw ->
                    DecodedBarcode(raw, BarcodeDisplayFormat.fromMlKitFormat(b.format))
                }
            }
            if (out.isNotEmpty() && ocrReader != null) {
                extractDetailsFromImage(image, ocrReader)?.let { details ->
                    extractedHolder[0] = extractedHolder[0]?.mergeWith(details) ?: details
                }
            }
        }
        if (out.isNotEmpty()) return

        val bitmap = decodeSampledBitmap(context, uri, maxDim = 2400) ?: return
        try {
            extractBarcodesFromBitmap(bitmap, scanner, out)
            if (out.isNotEmpty() && ocrReader != null) {
                extractDetailsFromBitmap(bitmap, ocrReader)?.let { details ->
                    extractedHolder[0] = extractedHolder[0]?.mergeWith(details) ?: details
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun extractDetailsFromBitmap(
        bitmap: Bitmap,
        ocrReader: com.google.mlkit.vision.text.TextRecognizer,
    ): ExtractedPassDetails? = extractDetailsFromImage(InputImage.fromBitmap(bitmap, 0), ocrReader)

    private suspend fun extractDetailsFromImage(
        image: InputImage,
        ocrReader: com.google.mlkit.vision.text.TextRecognizer,
    ): ExtractedPassDetails? = runCatching {
        val text = ocrReader.awaitText(image)
        PassTextExtractor.extract(text)
    }.getOrNull()

    private suspend fun extractBarcodesFromBitmap(
        bitmap: Bitmap,
        scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
        out: MutableList<DecodedBarcode>,
    ) {
        runCatching {
            val mlResults = scanner.awaitProcess(InputImage.fromBitmap(bitmap, 0))
            mlResults.mapNotNullTo(out) { b ->
                b.rawValue?.takeIf { it.isNotBlank() }?.let { raw ->
                    DecodedBarcode(raw, BarcodeDisplayFormat.fromMlKitFormat(b.format))
                }
            }
        }
        if (out.isNotEmpty()) return

        // Резервный поиск через ZXing (особенно полезно для плотных PDF417/Aztec на скриншотах и PDF)
        decodeWithZxing(bitmap)?.let { out += it }
    }

    private fun decodeWithZxing(bitmap: Bitmap): DecodedBarcode? = runCatching {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.AZTEC,
                BarcodeFormat.PDF_417,
                BarcodeFormat.QR_CODE,
                BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.CODE_128,
            ),
        )
        val result = MultiFormatReader().decode(binary, hints)
        val text = result.text?.takeIf { it.isNotBlank() } ?: return@runCatching null
        DecodedBarcode(text, BarcodeDisplayFormat.fromZxingName(result.barcodeFormat?.name))
    }.getOrNull()

    private fun decodeSampledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun isPdfUri(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        if (mime == "application/pdf") return true
        val name = queryDisplayName(context, uri)?.lowercase() ?: uri.toString().lowercase()
        return name.endsWith(".pdf")
    }

    internal fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private suspend fun com.google.mlkit.vision.barcode.BarcodeScanner.awaitProcess(image: InputImage): List<Barcode> =
        suspendCancellableCoroutine { cont ->
            process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }

    private suspend fun com.google.mlkit.vision.text.TextRecognizer.awaitText(image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result.text.orEmpty())
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}

// Fit both axes with one scale. Independently clamping them distorts square QR modules.
internal fun documentBitmapSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
    val scale = minOf(4.0, maxWidth.toDouble() / width.coerceAtLeast(1), maxHeight.toDouble() / height.coerceAtLeast(1))
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}
