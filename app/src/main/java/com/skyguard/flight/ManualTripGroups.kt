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

/** Итоговая отображаемая группа (одиночный рейс, автоцепочка пересадки или ручная поездка). */
internal data class DisplayTripGroup(
    val key: String,
    val title: String?,
    val legs: List<TrackedFlight>,
    val manualGroupId: String? = null,
    val isAutoGrouped: Boolean = false,
)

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
        if (f.id in visited || f.id in hasInbound) continue
        val chain = mutableListOf<TrackedFlight>()
        var cur: TrackedFlight? = f
        while (cur != null && cur.id !in visited) {
            visited += cur.id
            chain += cur
            val nextId = nextByInbound[cur.id]
            cur = if (nextId != null) byId[nextId] else null
        }
        if (chain.isNotEmpty()) {
            result += DisplayTripGroup(
                key = if (chain.size > 1) "auto_${chain.first().id}" else chain.first().id,
                title = null,
                legs = chain,
                manualGroupId = null,
                isAutoGrouped = chain.size > 1,
            )
        }
    }

    // 3. Any remaining unvisited flights (e.g. broken cycle)
    for (f in ordered) {
        if (f.id !in visited) {
            visited += f.id
            result += DisplayTripGroup(key = f.id, title = null, legs = listOf(f))
        }
    }

    return result.sortedBy { it.legs.first().departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
}
