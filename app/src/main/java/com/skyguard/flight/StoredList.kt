package com.skyguard.flight

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.StringReader

internal class StoredList<T>(val rows: List<T>, val damaged: List<String>)

/**
 * Reads a saved list one record at a time, so a record that cannot be read never hides the others.
 * [accept] returns the record to use, or null when it is unusable. Unreadable records come back as raw text.
 */
internal fun <T : Any> decodeStored(json: String, type: Class<T>, gson: Gson, accept: (T) -> T?): StoredList<T> {
    val rows = mutableListOf<T>()
    val damaged = mutableListOf<String>()
    if (json.isBlank() || json.trim() == "null") return StoredList(rows, damaged)
    try {
        val reader = JsonReader(StringReader(json))
        reader.beginArray()
        while (reader.hasNext()) {
            val element = JsonParser.parseReader(reader)
            if (element.isJsonNull) continue
            val row = runCatching { gson.fromJson(element, type)?.let(accept) }.getOrNull()
            if (row != null) rows += row else damaged += element.toString()
        }
        reader.endArray()
    } catch (_: Exception) {
        damaged += json
    }
    return StoredList(rows, damaged)
}

/** Raw text of records that could not be read. It stays on the phone and goes into the full backup. */
internal object DamagedRecords {
    private const val PREFIX = "damaged_"
    private const val PREFIX_RAW = "damaged_raw_"
    internal const val LIMIT = 50
    private val files = listOf("skyguard_prefs", "skyobs.personal", "skyobs_baggage_v1", "skyobs_travel_wallet_v1")

    internal data class KeepResult(
        val kept: Boolean,
        val overflow: Boolean,
        val totalUnique: Int,
        val rawPreserved: Boolean,
    )

    fun merged(kept: Set<String>, found: List<String>): Set<String> =
        kept + found.filterNot(kept::contains).distinct().take((LIMIT - kept.size).coerceAtLeast(0))

    /**
     * Persists unreadable records synchronously before the caller may overwrite the main list.
     * - Keeps the UI-facing StringSet bounded at 50 items.
     * - On >50 unique damaged items (F09), preserves the full raw snapshot separately under `damaged_raw_<key>`
     *   and returns `kept = false, overflow = true` so automatic overwrites stop until exported locally.
     * - On commit failure (F08), returns `kept = false` so callers refuse to overwrite the intact raw list.
     */
    fun keep(prefs: SharedPreferences, key: String, found: List<String>, rawOriginal: String? = null): KeepResult {
        if (found.isEmpty()) return KeepResult(kept = true, overflow = false, totalUnique = 0, rawPreserved = false)
        val keptSet = prefs.getStringSet(PREFIX + key, null).orEmpty()
        val newUnique = found.filterNot(keptSet::contains).distinct()
        val totalUnique = keptSet.size + newUnique.size
        val overflow = totalUnique > LIMIT
        val next = merged(keptSet, found)
        val setSaved = if (next != keptSet) {
            runCatching { prefs.edit().putStringSet(PREFIX + key, next).commit() }.getOrDefault(false)
        } else {
            true
        }
        if (!setSaved) {
            return KeepResult(kept = false, overflow = overflow, totalUnique = totalUnique, rawPreserved = false)
        }
        if (overflow) {
            val snapshot = rawOriginal?.takeIf(String::isNotBlank) ?: found.joinToString(prefix = "[", postfix = "]")
            val prevRaw = prefs.getStringSet(PREFIX_RAW + key, null).orEmpty()
            val nextRaw = if (snapshot in prevRaw) prevRaw else prevRaw + snapshot
            val rawSaved = if (nextRaw != prevRaw) {
                runCatching { prefs.edit().putStringSet(PREFIX_RAW + key, nextRaw).commit() }.getOrDefault(false)
            } else {
                true
            }
            return KeepResult(kept = false, overflow = true, totalUnique = totalUnique, rawPreserved = rawSaved)
        }
        return KeepResult(kept = true, overflow = false, totalUnique = totalUnique, rawPreserved = false)
    }

    fun all(context: Context): Map<String, List<String>> = files.flatMap { file ->
        context.getSharedPreferences(file, Context.MODE_PRIVATE).all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(PREFIX)) return@mapNotNull null
            key.removePrefix(PREFIX) to (value as? Set<*>).orEmpty().filterIsInstance<String>()
        }
    }.filter { it.second.isNotEmpty() }.toMap()
}
