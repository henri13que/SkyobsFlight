package com.skyguard.flight

import android.content.Context
import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.google.gson.Gson
import java.util.UUID

@Keep
enum class BaggageKind(@param:StringRes val labelRes: Int) {
    CHECKED(R.string.bag_kind_checked),
    CABIN(R.string.bag_kind_cabin),
    SPECIAL(R.string.bag_kind_special),
}

@Keep
enum class BaggageStatus(@param:StringRes val labelRes: Int) {
    AT_HOME(R.string.bag_status_home),
    DROPPED(R.string.bag_status_dropped),
    IN_TRANSIT(R.string.bag_status_transit),
    RECEIVED(R.string.bag_status_received),
    DELAYED(R.string.bag_status_delayed);

    fun next(): BaggageStatus = when (this) {
        AT_HOME -> DROPPED
        DROPPED -> IN_TRANSIT
        IN_TRANSIT -> RECEIVED
        RECEIVED -> AT_HOME
        DELAYED -> RECEIVED
    }
}

/**
 * Decoded IATA 10-digit License Plate (LP10) baggage tag.
 * Example: "0235123456" -> leading='0', airlineCode="235", serial="123456", airlineName="Turkish Airlines".
 */
data class ParsedBagTag(
    val plate: String,
    val leadingDigit: Char,
    val airlineCode: String,
    val serial: String,
    val airlineName: String?,
) {
    val formattedPlate: String get() = "${plate.substring(0, 4)} ${plate.substring(4)}"
}

/**
 * Parses IATA LP10 (10 digits) or 9-digit carrier+serial (pads leading '0') bag tag numbers.
 * Also handles spaces/dashes and Code 128 prefixes. Returns null if not a valid bag tag.
 */
internal fun parseBagTag(raw: String?): ParsedBagTag? {
    val digits = raw?.filter(Char::isDigit).orEmpty()
    val plate = when (digits.length) {
        10 -> digits
        9 -> "0$digits"
        else -> return null
    }
    val airlineCode = plate.substring(1, 4)
    if (airlineCode == "000") return null
    val serial = plate.substring(4, 10)
    return ParsedBagTag(
        plate = plate,
        leadingDigit = plate[0],
        airlineCode = airlineCode,
        serial = serial,
        airlineName = AirlineTicketPrefix.nameFor(airlineCode),
    )
}

@Keep
data class BaggageItem(
    val id: String = UUID.randomUUID().toString(),
    val passId: String = "",
    val kind: BaggageKind = BaggageKind.CHECKED,
    val status: BaggageStatus = BaggageStatus.DROPPED,
    val label: String = "",
    val tagNumber: String? = null,
    val weightKg: Double? = null,
    val notes: String? = null,
    val hasPhoto: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val parsedTag: ParsedBagTag? get() = parseBagTag(tagNumber)

    fun normalized(): BaggageItem = copy(
        passId = passId.trim().take(128),
        label = label.trim().take(80),
        tagNumber = parseBagTag(tagNumber)?.plate ?: tagNumber?.trim()?.take(24)?.ifBlank { null },
        weightKg = weightKg?.takeIf { it.isFinite() && it > 0.0 && it <= 200.0 },
        notes = notes?.trim()?.take(180)?.ifBlank { null },
        updatedAt = if (updatedAt > 0L) updatedAt else System.currentTimeMillis(),
    )
}

object BaggageStore {
    private const val PREFS_NAME = "skyobs_baggage_v1"
    private const val KEY_ITEMS = "items_json"
    private val gson = Gson()

    fun loadAll(context: Context): List<BaggageItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val stored = decodeStored(raw, BaggageItem::class.java, gson) { item ->
            item.takeIf { it.id.isNotBlank() && it.passId.isNotBlank() }?.normalized()
        }
        DamagedRecords.keep(prefs, "baggage", stored.damaged, rawOriginal = raw)
        return stored.rows
    }

    fun loadForPass(context: Context, passId: String): List<BaggageItem> =
        loadAll(context).filter { it.passId == passId }

    fun saveAll(context: Context, items: List<BaggageItem>): List<BaggageItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null)
        if (raw != null) {
            val stored = decodeStored(raw, BaggageItem::class.java, gson) { item ->
                item.takeIf { it.id.isNotBlank() && it.passId.isNotBlank() }?.normalized()
            }
            if (!DamagedRecords.keep(prefs, "baggage", stored.damaged, rawOriginal = raw).kept) {
                return stored.rows
            }
        }
        val clean = items
            .filter { it.id.isNotBlank() && it.passId.isNotBlank() }
            .distinctBy(BaggageItem::id)
            .map(BaggageItem::normalized)
        prefs.edit {
            putString(KEY_ITEMS, gson.toJson(clean))
        }
        return clean
    }

    fun upsert(context: Context, item: BaggageItem): List<BaggageItem> {
        val clean = item.normalized()
        val current = loadAll(context).toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) current[idx] = clean else current.add(0, clean)
        return saveAll(context, current)
    }

    fun delete(context: Context, id: String): List<BaggageItem> {
        BaggageTagPhoto.delete(context, "bag_$id")
        return saveAll(context, loadAll(context).filterNot { it.id == id })
    }

    fun totalWeightKg(items: List<BaggageItem>): Double =
        items.mapNotNull(BaggageItem::weightKg).sum()
}
