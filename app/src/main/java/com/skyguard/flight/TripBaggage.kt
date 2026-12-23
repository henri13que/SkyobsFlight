package com.skyguard.flight

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.math.roundToInt

data class TripBaggage(
    val passenger: String?,
    val carryOn: String?,
    val checked: String?,
    val fromBooking: Boolean,
    val recordedAt: Long,
) {
    internal fun valid(): Boolean =
        (passenger?.length ?: 0) <= 80 && (carryOn?.length ?: 0) <= 160 &&
            (checked?.length ?: 0) <= 160 && recordedAt > 0
}

internal object BaggageTagPhoto {
    private fun path(context: Context, tripId: String): File? {
        if (!tripId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) return null
        return File(File(context.noBackupFilesDir, "baggage-tags"), "$tripId.jpg")
    }

    fun existing(context: Context, tripId: String): File? =
        path(context, tripId)?.takeIf { it.isFile && it.length() > 0 }

    fun save(context: Context, tripId: String, source: Uri): Boolean {
        val file = path(context, tripId) ?: return false
        val directory = file.parentFile ?: return false
        if (!directory.exists() && !directory.mkdirs()) return false
        val temporary = File(directory, "${UUID.randomUUID()}.tmp")
        return runCatching {
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
                val width = info.size.width
                val height = info.size.height
                require(width in 1..16000 && height in 1..16000 && width.toLong() * height <= 80_000_000)
                val factor = minOf(1f, 2200f / maxOf(width, height))
                decoder.setTargetSize((width * factor).roundToInt().coerceAtLeast(1), (height * factor).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            try {
                temporary.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
            } finally {
                bitmap.recycle()
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure { temporary.delete() }.isSuccess
    }

    fun delete(context: Context, tripId: String): Boolean = path(context, tripId)?.delete() == true
}

internal fun baggageRulesFor(flightNumber: String): String? =
    when (SkyGuardRepository.normalizeFlightNumber(flightNumber).take(2)) {
        "SU" -> "https://www.aeroflot.ru/info/baggage/"
        "S7" -> "https://www.s7.ru/info/baggage/"
        "DP" -> "https://www.pobeda.aero/information/transport_rules/baggage"
        "U6" -> "https://www.uralairlines.ru/passengers-info/about/baggage/"
        "B2" -> "https://belavia.by/baggage/"
        "LH" -> "https://www.lufthansa.com/us/en/baggage"
        "TK" -> "https://www.turkishairlines.com/en-int/any-questions/?faqKey=Turkish+Airlines+baggage+policy"
        "EK" -> "https://www.emirates.com/english/before-you-fly/baggage/"
        "QR" -> "https://www.qatarairways.com/en/baggage/allowance.html"
        "EY" -> "https://www.etihad.com/en/fly-etihad/baggage"
        "AF" -> "https://wwws.airfrance.com/information/bagages"
        "KL" -> "https://www.klm.com/information/baggage"
        "BA" -> "https://www.britishairways.com/content/information/baggage-essentials"
        "W6", "W9" -> "https://wizzair.com/en-gb/help-centre/booking-information-and-services/baggage"
        "FR", "RK" -> "https://help.ryanair.com/hc/en-gb/categories/12489112419089-Bag-Rules"
        "U2" -> "https://www.easyjet.com/en/help/baggage/cabin-bags"
        "FZ" -> "https://www.flydubai.com/en/flying-with-us/baggage/"
        "G9" -> "https://www.airarabia.com/en/baggage-allowance"
        "JU" -> "https://www.airserbia.com/en/information/baggage"
        "VJ" -> "https://www.vietjetair.com/en/pages/baggage-service-1600049642029"
        else -> null
    }
