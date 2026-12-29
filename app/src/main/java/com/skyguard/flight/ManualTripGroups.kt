package com.skyguard.flight

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Пользовательская ручная группа рейсов (поездка). */
internal data class ManualTripGroup(
    val id: String,
    val title: String,
    val flightIds: List<String>,
)

/** Сохранённые правила группировки: ручные поездки + рейсы, отделённые от автоцепочек. */
internal data class TripGroupingPrefs(
    val groups: List<ManualTripGroup> = emptyList(),
    val detachedIds: Set<String> = emptySet(),
)

/** Итоговая отображаемая группа (одиночный рейс, автоцепочка пересадки, туда-обратно или ручная поездка). */
internal data class DisplayTripGroup(
    val key: String,
    val title: String?,
    val legs: List<TrackedFlight>,
    val manualGroupId: String? = null,
    val isAutoGrouped: Boolean = false,
    val isRoundTrip: Boolean = false,
)

/** Предложение объединить пару туда-обратно, если разрыв больше 30 дней. */
internal data class RoundTripPrompt(
    val outbound: TrackedFlight,
    val inbound: TrackedFlight,
    val gapDays: Long,
    val label: String,
)

private const val ROUND_TRIP_AUTO_MAX_MS = 30L * 86_400_000L

private val METRO_GROUPS: List<Set<String>> = listOf(
    setOf("SVO", "DME", "VKO", "ZIA"),
    setOf("LHR", "LGW", "STN", "LTN", "LCY", "SEN"),
    setOf("CDG", "ORY", "BVA"),
    setOf("CTU", "TFU"),
    setOf("PEK", "PKX"),
    setOf("PVG", "SHA"),
    setOf("HND", "NRT"),
    setOf("ICN", "GMP"),
    setOf("JFK", "EWR", "LGA"),
    setOf("ORD", "MDW"),
    setOf("IAD", "DCA", "BWI"),
    setOf("FCO", "CIA"),
    setOf("MXP", "LIN", "BGY"),
    setOf("IST", "SAW"),
    setOf("BKK", "DMK"),
    setOf("ARN", "BMA", "NYO", "VST"),
    setOf("OSL", "TRF"),
    setOf("EZE", "AEP"),
    setOf("GRU", "CGH", "VCP"),
    setOf("GIG", "SDU"),
    setOf("DXB", "DWC"),
    setOf("TPE", "TSA"),
    setOf("KIX", "ITM"),
    setOf("DFW", "DAL"),
    setOf("IAH", "HOU"),
)

internal fun isMultiAirportCity(iata: String?): Boolean {
    val code = iata?.trim()?.uppercase().orEmpty()
    if (code.length != 3) return false
    if (METRO_GROUPS.any { code in it }) return true
    val entry = AviationRegistry.findAirport(code) ?: return false
    val cityKey = entry.cityEn.trim().lowercase()
    if (cityKey.isBlank()) return false
    return AviationRegistry.searchAirports(entry.cityEn, standardCodesOnly = true).count {
        it.lookupCode.length == 3 &&
            it.country.equals(entry.country, ignoreCase = true) &&
            it.cityEn.trim().lowercase() == cityKey
    } > 1
}

internal fun tripEndpointLabel(context: Context, endpoint: FlightEndpoint?): String {
    val code = endpoint?.iata?.trim()?.uppercase().orEmpty()
    val city = context.localizedAirportCity(endpoint)?.trim().orEmpty()
    if (city.isBlank()) return code
    if (code.length == 3 && isMultiAirportCity(code)) return "$city ($code)"
    return city
}

internal fun tripRouteHeaderLabel(context: Context, legs: List<TrackedFlight>, isRoundTrip: Boolean = false): String {
    if (legs.isEmpty()) return ""
    val first = legs.first()
    val last = legs.last()
    val start = tripEndpointLabel(context, first.departure)
    val end = if (isRoundTrip) tripEndpointLabel(context, first.arrival) else tripEndpointLabel(context, last.arrival)
    val sep = if (isRoundTrip) " \u21c4 " else " \u2192 "
    return listOf(start, end).filter(String::isNotBlank).joinToString(sep)
}

internal fun sameMetroArea(a: FlightEndpoint?, b: FlightEndpoint?): Boolean {
    val c1 = a?.iata?.uppercase().orEmpty()
    val c2 = b?.iata?.uppercase().orEmpty()
    if (c1.isBlank() || c2.isBlank()) return false
    if (c1 == c2) return true
    if (METRO_GROUPS.any { c1 in it && c2 in it }) return true
    val city1 = a?.city?.trim()?.lowercase().orEmpty()
    val city2 = b?.city?.trim()?.lowercase().orEmpty()
    if (city1.isNotBlank() && city1 == city2) return true
    val lat1 = a?.lat; val lon1 = a?.lon; val lat2 = b?.lat; val lon2 = b?.lon
    if (lat1 != null && lon1 != null && lat2 != null && lon2 != null) {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val s1 = Math.sin(dLat / 2); val s2 = Math.sin(dLon / 2)
        val h = s1 * s1 + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * s2 * s2
        if (2.0 * 6371.0 * Math.asin(Math.sqrt(h.coerceIn(0.0, 1.0))) <= 150.0) return true
    }
    return false
}

private fun isRoundTripPair(a: TrackedFlight, b: TrackedFlight): Boolean {
    if (a.isDemo || b.isDemo || a.isTripLegDisrupted || b.isTripLegDisrupted) return false
    val aDep = a.departure ?: return false
    val aArr = a.arrival ?: return false
    val bDep = b.departure ?: return false
    val bArr = b.arrival ?: return false
    if (sameMetroArea(aDep, aArr)) return false
    return sameMetroArea(aArr, bDep) && sameMetroArea(aDep, bArr)
}

private fun roundTripGapMs(a: TrackedFlight, b: TrackedFlight): Long? {
    val endA = (a.arrival?.expectedInstant ?: a.departure?.expectedInstant)?.toEpochMilli() ?: return null
    val startB = b.departure?.expectedInstant?.toEpochMilli() ?: return null
    val gap = startB - endA
    return if (gap >= 0L) gap else null
}

/**
 * Возвращает предложения объединить пары туда-обратно с интервалом более 30 дней,
 * между которыми нет других рейсов по хронологии и которые пользователь ещё не разделял.
 */
internal fun findLongRoundTripPrompts(
    flights: List<TrackedFlight>,
    autoPairs: Map<String, TransferItem>,
    prefs: TripGroupingPrefs,
): List<RoundTripPrompt> {
    val ordered = flights.sortedBy { it.departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
    val manualIds = prefs.groups.filter { it.flightIds.size >= 2 }.flatMap { it.flightIds }.toSet()
    val transferIds = autoPairs.values.flatMap { listOf(it.inbound.reference.id, it.outbound.reference.id) }.toSet()
    val prompts = mutableListOf<RoundTripPrompt>()
    var i = 0
    while (i + 1 < ordered.size) {
        val a = ordered[i]
        val b = ordered[i + 1]
        val busy = a.id in manualIds || b.id in manualIds ||
            a.id in transferIds || b.id in transferIds ||
            a.id in prefs.detachedIds || b.id in prefs.detachedIds
        if (!busy && isRoundTripPair(a, b)) {
            val gap = roundTripGapMs(a, b)
            if (gap != null && gap > ROUND_TRIP_AUTO_MAX_MS) {
                val from = a.departure?.iata?.uppercase().orEmpty()
                val to = a.arrival?.iata?.uppercase().orEmpty()
                prompts += RoundTripPrompt(
                    outbound = a,
                    inbound = b,
                    gapDays = (gap / 86_400_000L).coerceAtLeast(31L),
                    label = if (from.isNotBlank() && to.isNotBlank()) "$from \u21c4 $to" else "${a.flightNumber} \u21c4 ${b.flightNumber}",
                )
                i += 2
                continue
            }
        }
        i += 1
    }
    return prompts
}

internal object ManualTripGroupStore {
    private const val PREFS = "skyobs_trip_groups_v1"
    private const val KEY_GROUPS = "groups_json"
    private const val KEY_DETACHED = "detached_ids"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun load(context: Context): TripGroupingPrefs {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_GROUPS, "[]").orEmpty()
        val groups = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifBlank { return@mapNotNull null }
                val idsArr = o.optJSONArray("flightIds") ?: return@mapNotNull null
                val ids = (0 until idsArr.length()).mapNotNull { j ->
                    idsArr.optString(j).takeIf(String::isNotBlank)
                }.distinct()
                if (ids.size < 2) return@mapNotNull null
                ManualTripGroup(id = id, title = o.optString("title").trim(), flightIds = ids)
            }
        }.getOrDefault(emptyList())
        val detached = prefs.getStringSet(KEY_DETACHED, emptySet()).orEmpty().toSet()
        return TripGroupingPrefs(groups = groups, detachedIds = detached)
    }

    private fun save(context: Context, prefsData: TripGroupingPrefs) {
        val arr = JSONArray()
        prefsData.groups.filter { it.flightIds.size >= 2 }.forEach { g ->
            val ids = JSONArray()
            g.flightIds.distinct().forEach { ids.put(it) }
            arr.put(
                JSONObject()
                    .put("id", g.id)
                    .put("title", g.title.trim().take(60))
                    .put("flightIds", ids),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_GROUPS, arr.toString())
            .putStringSet(KEY_DETACHED, prefsData.detachedIds)
            .apply()
        _revision.value++
    }

    fun createGroup(context: Context, title: String, flightIds: List<String>) {
        val cleanIds = flightIds.distinct()
        if (cleanIds.size < 2) return
        val cur = load(context)
        val picked = cleanIds.toSet()
        val pruned = cur.groups.mapNotNull { g ->
            val rest = g.flightIds.filterNot { it in picked }
            if (rest.size >= 2) g.copy(flightIds = rest) else null
        }
        val created = ManualTripGroup(
            id = "tg-" + UUID.randomUUID().toString().take(8),
            title = title.trim().take(60),
            flightIds = cleanIds,
        )
        save(context, TripGroupingPrefs(groups = pruned + created, detachedIds = cur.detachedIds - picked))
    }

    fun ungroup(context: Context, groupId: String) {
        val cur = load(context)
        val removed = cur.groups.firstOrNull { it.id == groupId } ?: return
        val nextGroups = cur.groups.filterNot { it.id == groupId }
        // Also detach those legs so an underlying auto-chain doesn't immediately snap them back together.
        save(context, TripGroupingPrefs(groups = nextGroups, detachedIds = cur.detachedIds + removed.flightIds))
    }

    fun detachAutoChain(context: Context, flightIds: List<String>) {
        if (flightIds.isEmpty()) return
        val cur = load(context)
        save(context, cur.copy(detachedIds = cur.detachedIds + flightIds))
    }
}

/**
 * Собирает отображаемые группы рейсов:
 * 1) сначала ручные поездки (если в них осталось >= 2 рейсов),
 * 2) затем автоматические пересадочные цепочки (кроме рейсов, разделённых пользователем),
 * 3) оставшиеся рейсы — одиночные карточки.
 */
internal fun buildDisplayTripGroups(
    flights: List<TrackedFlight>,
    autoPairs: Map<String, TransferItem>,
    prefs: TripGroupingPrefs,
): List<DisplayTripGroup> {
    val ordered = flights.sortedBy { it.departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
    val byId = ordered.associateBy { it.id }
    val visited = mutableSetOf<String>()
    val result = mutableListOf<DisplayTripGroup>()

    // 1. Manual groups
    for (g in prefs.groups) {
        val legs = g.flightIds.mapNotNull { id -> byId[id]?.takeIf { id !in visited } }
            .sortedBy { it.departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
        if (legs.size >= 2) {
            legs.forEach { visited += it.id }
            result += DisplayTripGroup(
                key = "manual_${g.id}",
                title = g.title.takeIf(String::isNotBlank),
                legs = legs,
                manualGroupId = g.id,
                isAutoGrouped = false,
            )
        }
    }

    // 2. Auto transfer chains (excluding manual-group flights and user-detached flights)
    val allowedPairs = autoPairs.values.filter { pair ->
        val inId = pair.inbound.reference.id
        val outId = pair.outbound.reference.id
        inId !in visited && outId !in visited &&
            inId !in prefs.detachedIds && outId !in prefs.detachedIds
    }
    val nextByInbound = allowedPairs.associate { it.inbound.reference.id to it.outbound.reference.id }
    val hasInbound = allowedPairs.mapTo(mutableSetOf()) { it.outbound.reference.id }

    for (f in ordered) {
        if (f.id in visited || f.id in hasInbound || f.id !in nextByInbound) continue
        val chain = mutableListOf<TrackedFlight>()
        var cur: TrackedFlight? = f
        while (cur != null && cur.id !in visited) {
            visited += cur.id
            chain += cur
            val nextId = nextByInbound[cur.id]
            cur = if (nextId != null) byId[nextId] else null
        }
        if (chain.size > 1) {
            result += DisplayTripGroup(
                key = "auto_${chain.first().id}",
                title = null,
                legs = chain,
                manualGroupId = null,
                isAutoGrouped = true,
            )
        }
    }

    // 3. Auto round-trip grouping (chronologically adjacent A->B and B->A, incl. same-city airports, gap <= 30 days)
    val transferIds = allowedPairs.flatMap { listOf(it.inbound.reference.id, it.outbound.reference.id) }.toSet()
    var idx = 0
    while (idx + 1 < ordered.size) {
        val a = ordered[idx]
        val b = ordered[idx + 1]
        val eligible = a.id !in visited && b.id !in visited &&
            a.id !in transferIds && b.id !in transferIds &&
            a.id !in prefs.detachedIds && b.id !in prefs.detachedIds
        if (eligible && isRoundTripPair(a, b)) {
            val gap = roundTripGapMs(a, b)
            if (gap != null && gap <= ROUND_TRIP_AUTO_MAX_MS) {
                visited += a.id
                visited += b.id
                val from = a.departure?.iata?.uppercase().orEmpty()
                val to = a.arrival?.iata?.uppercase().orEmpty()
                result += DisplayTripGroup(
                    key = "rt_${a.id}_${b.id}",
                    title = if (from.isNotBlank() && to.isNotBlank()) "$from \u21c4 $to" else null,
                    legs = listOf(a, b),
                    manualGroupId = null,
                    isAutoGrouped = true,
                    isRoundTrip = true,
                )
                idx += 2
                continue
            }
        }
        idx += 1
    }

    // 4. Any remaining unvisited flights
    for (f in ordered) {
        if (f.id !in visited) {
            visited += f.id
            result += DisplayTripGroup(key = f.id, title = null, legs = listOf(f))
        }
    }

    return result.sortedBy { it.legs.first().departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
}
