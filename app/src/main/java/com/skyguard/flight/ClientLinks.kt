package com.skyguard.flight

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.*
import com.google.gson.Gson
import com.skyguard.flight.ui.theme.OnUrgentAction
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.ui.theme.UrgentAction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal fun TrackedFlight.clientConciergeSnapshot(
    now: Long,
    all: Collection<TrackedFlight> = emptyList(),
    serviceFacts: Map<String, Double>? = null,
    punctualFacts: Map<String, Double>? = null,
    operationsFacts: Map<String, Double>? = null,
): Map<String, Any>? {
    val d = departure ?: return null
    val a = arrival ?: return null
    val fromIata = d.iata.orEmpty()
    val toIata = a.iata.orEmpty()
    val out = linkedMapOf<String, Any>()
    val cleanNum = skyLinkNumber(flightNumber).orEmpty()
    val svc = serviceFacts ?: if (!Edition.play && date != null && cleanNum.isNotBlank() && fromIata.isNotBlank() && toIata.isNotBlank()) {
        VariFlightDirectClient.peekInsight(Insight.SERVICE, InsightTarget(cleanNum, date, fromIata, toIata))
    } else null
    val punct = punctualFacts ?: if (!Edition.play && date != null && cleanNum.isNotBlank() && fromIata.isNotBlank() && toIata.isNotBlank()) {
        VariFlightDirectClient.peekInsight(Insight.PUNCTUAL, InsightTarget(cleanNum, date, fromIata, toIata))
    } else null
    val ops = operationsFacts ?: if (!Edition.play && fromIata.isNotBlank()) {
        VariFlightDirectClient.peekInsight(Insight.OPERATIONS, InsightTarget(station = fromIata))
    } else null

    svc?.get("wifi")?.let { out["wifi"] = it == 1.0 }
    svc?.get("meal")?.let { out["meal"] = it == 1.0 }
    punct?.get("rate")?.let { r -> if (r in 0.0..100.0) out["onTimePct"] = kotlin.math.round(r).toInt() }
    punct?.get("delay")?.let { m -> if (m in 0.0..600.0) out["avgDelayMin"] = kotlin.math.round(m).toInt() }
    ops?.get("rate")?.let { r -> if (r in 0.0..100.0) out["airportOnTimePct"] = kotlin.math.round(r).toInt() }
    ops?.get("cancel")?.let { c -> if (c in 0.0..9999.0) out["airportCancelled"] = kotlin.math.round(c).toInt() }

    val depScheduled = d.scheduledInstant?.toEpochMilli()
    if (all.isNotEmpty() && !hasDeparted(now) && depScheduled != null && fromIata.isNotBlank()) {
        val hex = effectiveModeS?.trim()?.lowercase()?.takeIf { it.length == 6 }
        val reg = aircraftReg?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")?.takeIf { it.length >= 4 }
        if (hex != null || reg != null) {
            val inbound = all.firstOrNull { other ->
                val otherArrival = other.arrival
                if (other.id == id || otherArrival == null || otherArrival.iata != fromIata) return@firstOrNull false
                val otherArr = otherArrival.expectedInstant?.toEpochMilli() ?: otherArrival.scheduledInstant?.toEpochMilli() ?: return@firstOrNull false
                val gap = depScheduled - otherArr
                if (gap < -30 * 60_000L || gap > 24 * 3_600_000L) return@firstOrNull false
                val otherHex = other.effectiveModeS?.trim()?.lowercase()?.takeIf { it.length == 6 }
                val otherReg = other.aircraftReg?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")?.takeIf { it.length >= 4 }
                (hex != null && otherHex == hex) || (reg != null && otherReg == reg)
            }
            if (inbound != null) {
                val num = inbound.flightNumber.uppercase().replace(" ", "")
                if (num.isNotBlank()) {
                    out["inboundNumber"] = num
                    inbound.departure?.iata?.takeIf { it.length in 3..4 }?.let { out["inboundFrom"] = it }
                    val inPlan = inbound.arrival?.scheduledInstant?.toEpochMilli()
                    val inEst = inbound.arrival?.actualInstant?.toEpochMilli() ?: inbound.arrival?.revisedInstant?.toEpochMilli()
                    if (inPlan != null && inEst != null) {
                        val delayMin = ((inEst - inPlan) / 60_000L).toInt()
                        if (delayMin in -120..1440 && delayMin != 0) out["inboundDelayMin"] = delayMin
                    }
                }
            }
        }
    }

    if (!hasLandedAtDestination(now)) {
        val outlookAtArrival = arrivalOutlook?.firstOrNull {
            it.startsWith("\u041a \u043f\u0440\u0438\u043b\u0451\u0442\u0443") || it.startsWith("On arrival")
        }
        val outlookTemp = outlookAtArrival?.let { Regex("([+-]?\\d+)\\s*°C").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        val outlookPrecip = outlookAtArrival?.let { Regex("(\\d+)\\s*%").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        val outlookWind = outlookAtArrival?.let { Regex("(\\d+)\\s*(?:\\u043c/\\u0441|m/s)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        val hasOutlook = outlookTemp != null
        val arrTemp = if (hasOutlook) outlookTemp else arrWeather?.tempC
        val depTemp = depWeather?.tempC
        val desc = arrWeather?.weatherDescription.orEmpty()
        // Use current airport weather ONLY as fallback when arrival-time forecast is absent (Android ↔ Web parity).
        val hasRain = if (hasOutlook) {
            (outlookPrecip ?: 0) >= 40
        } else {
            Regex("дожд|ливень|морос|гроз|rain|shower|drizzle|storm", RegexOption.IGNORE_CASE).containsMatchIn(desc) ||
                !arrWeather?.precipitation.isNullOrBlank()
        }
        val arrWind = if (hasOutlook) (outlookWind ?: 0) else (arrWeather?.windMs ?: 0)
        val tip = when {
            arrTemp != null && hasRain && arrTemp > 1 -> "rain"
            arrTemp != null && (arrTemp <= 5 || (depTemp != null && arrTemp <= depTemp - 8)) -> "warm_layer"
            arrWind >= 10 -> "wind"
            arrTemp != null && depTemp != null && arrTemp >= depTemp + 8 -> "lighter"
            else -> null
        }
        if (tip != null) out["arrivalTip"] = tip
    }

    val eta = a.expectedInstant ?: a.scheduledInstant
    if (eta != null) {
        shiftMinutes(eta, d.effectiveTimeZoneId, a.effectiveTimeZoneId)?.let { shift ->
            out["tzShiftMin"] = shift
        }
    }
    return out.takeIf { it.isNotEmpty() }
}

internal fun TrackedFlight.clientFields(now:Long, all: Collection<TrackedFlight> = emptyList()):Map<String,Any?> {
    val d=requireNotNull(departure)
    val a=requireNotNull(arrival)
    val signal=routeObservation(now)
    fun weather(w:AirportWeatherSummary?)=w?.tempC?.let { temp ->
        listOfNotNull(w.weatherGlyph,"$temp °C",w.weatherDescription,w.windMs?.let { "$it м/с" }).joinToString(" ")
    }
    fun report(w:AirportWeatherSummary?)=if(w?.temperatureFromMetar==true)w.metarReading?.receivedAt else w?.forecastReading?.receivedAt
    val photo=matchedPicture
    val map = linkedMapOf<String, Any?>("number" to flightNumber.uppercase().replace(" ",""),"from" to d.iata,"to" to a.iata,
        "zone" to d.effectiveTimeZoneId,"destinationZone" to a.effectiveTimeZoneId,
        "departure" to d.scheduledInstant?.toEpochMilli(),"arrival" to a.scheduledInstant?.toEpochMilli(),
        "depEstimate" to d.revisedInstant?.toEpochMilli(),"arrEstimate" to a.revisedInstant?.toEpochMilli(),
        "depActual" to d.actualInstant?.toEpochMilli(),"arrActual" to a.actualInstant?.toEpochMilli(),
        "status" to status?.title,"updated" to (statusUpdatedAt ?: scheduleUpdatedAt ?: lastUpdated),
        "gate" to d.displayGate,"departureTerminal" to d.displayTerminal,"arrivalTerminal" to a.displayTerminal,
        "checkIn" to d.checkInDesk,"baggage" to a.baggageBelt,"model" to aircraftModel,
        "photo" to photo?.url,"credit" to photo?.author,"photoPage" to photo?.page,"license" to photo?.license,
        "originWeatherAt" to report(depWeather),"destinationWeatherAt" to report(arrWeather),
        "age" to aircraftAgeText,"registration" to aircraftReg,"airline" to airlineName,"operatingCarrier" to operatingCarrierIata,
        "heading" to signal?.headingDeg,"airborne" to (hasDeparted(now) && !hasLandedAtDestination(now)),"signal" to signal?.fetchedAt,"lat" to signal?.lat,"lon" to signal?.lon,
        "originWeather" to weather(depWeather),"destinationWeather" to weather(arrWeather))
    clientConciergeSnapshot(now, all)?.let { map["concierge"] = it }
    return map
}

private const val base="https://skyobs.fly"
private const val AGENT_DAY_MS = 86_400_000L
private const val LINK_MAX_MS = 31L * AGENT_DAY_MS
private const val LINK_MAX_DELAY_MS = 7L * AGENT_DAY_MS

internal enum class ClientPublishStatus {
    SENT,
    SENT_WITH_STALE_LEG,
    UP_TO_DATE,
    SCHEDULE_OR_ROUTE_CHANGED,
    MISSING_LEG,
}

internal data class ClientRouteBuild(
    val card: Map<String, Any?>?,
    val status: ClientPublishStatus? = null,
    val staleLegCount: Int = 0,
    val shiftedLegLabels: List<String> = emptyList(),
    val missingLegLabels: List<String> = emptyList(),
)

/** Matches server agent-api.mjs linkExpiry(last, now) down to the exact millisecond. */
internal fun previewLinkExpiry(last: TrackedFlight, now: Long = System.currentTimeMillis()): Long {
    val depPlan = last.departure?.scheduledInstant?.toEpochMilli() ?: return now + AGENT_DAY_MS
    val arrPlan = last.arrival?.scheduledInstant?.toEpochMilli() ?: return now + AGENT_DAY_MS
    val departs = last.departure.actualInstant?.toEpochMilli()
        ?: last.departure.revisedInstant?.toEpochMilli()
        ?: depPlan
    val arrActual = last.arrival.actualInstant?.toEpochMilli()
    val arrEst = last.arrival.revisedInstant?.toEpochMilli() ?: arrPlan
    val expArr = arrActual ?: maxOf(arrEst, departs + (arrPlan - depPlan))
    return minOf(now + LINK_MAX_MS, arrPlan + LINK_MAX_DELAY_MS, expArr + AGENT_DAY_MS)
}

internal data class Stream(
    val owner: String,
    val identity: String,
    val signature: String,
    val links: List<String>,
    val revision: Int,
    val expires: Long,
    val published: Long,
    val previous: String,
    val following: List<String>? = null,
    val boardingBoost: Boolean = false,
    val followingIds: List<String>? = null,
)
private val streamGson=Gson()
private val secretPattern=Regex("[a-f0-9]{64}")
/** Finds the access key in a pasted client link. */
internal fun linkToken(text:String):String?=text.trim().substringAfterLast('#').takeIf(secretPattern::matches)
/** Gson can leave a required field empty, so every field is checked before the record is used. */
@Suppress("SENSELESS_COMPARISON","USELESS_ELVIS")
internal fun validClientLinks(saved:Map<String,String?>?,now:Long=System.currentTimeMillis()):Map<String,Stream> =
    saved.orEmpty().mapNotNull { (id,raw) ->
        val s=runCatching { streamGson.fromJson(raw,Stream::class.java) }.getOrNull() ?: return@mapNotNull null
        val sound=s.owner!=null && secretPattern.matches(s.owner) && s.identity!=null && s.signature!=null && s.previous!=null &&
            !s.links.isNullOrEmpty() && s.links.all { (it as String?)!=null && secretPattern.matches(it) } && s.expires>now
        if(sound && id.isNotBlank()) id to s else null
    }.toMap()
internal fun exportClientLinks(c:Context):Map<String,String> =
    validClientLinks(ClientStreams.prefs(c).all.mapValues { it.value as? String }).mapValues { streamGson.toJson(it.value) }
/** Links already on this phone are newer than the ones in the file and stay as they are. */
internal suspend fun restoreClientLinks(c:Context,saved:Map<String,String?>?):Unit=ClientStreams.lock.withLock {
    if(Edition.play)return@withLock
    val present=validClientLinks(ClientStreams.prefs(c).all.mapValues { it.value as? String })
    val owners=present.values.map { it.owner }.toSet()
    validClientLinks(saved).filter { (id,s) -> id !in present && s.owner !in owners }.forEach { (id,s) -> ClientStreams.save(c,id,s) }
}
private fun token()=ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
internal fun streamIdentity(f:TrackedFlight)=listOf(f.flightNumber,f.departure?.iata,f.arrival?.iata,f.departure?.scheduledInstant).joinToString("/")
private fun identity(f:TrackedFlight)=streamIdentity(f)

internal data class PublishReceipt(
    val revision: Int,
    val expires: Long,
    val published: Long,
)

private fun normalizeJsonValue(v: Any?): Any? = when (v) {
    is Double -> if (v.isFinite() && v == kotlin.math.floor(v) && v >= -9_007_199_254_740_991.0 && v <= 9_007_199_254_740_991.0) v.toLong() else v
    is Map<*, *> -> v.entries.associate { (k, item) -> k.toString() to normalizeJsonValue(item) }
    is List<*> -> v.map(::normalizeJsonValue)
    else -> v
}

@Suppress("UNCHECKED_CAST")
private fun parsePreviousLegs(previousJson: String): List<Map<String, Any?>> {
    val parsed = runCatching { streamGson.fromJson(previousJson, Map::class.java) as? Map<String, Any?> }.getOrNull()
        ?: return emptyList()
    val rawLegs = parsed["legs"] as? List<*> ?: return emptyList()
    return rawLegs.mapNotNull { item ->
        (item as? Map<*, *>)?.entries?.associate { (k, v) -> k.toString() to normalizeJsonValue(v) }
    }
}

private fun isPreviousLegFinished(leg: Map<String, Any?>, now: Long): Boolean {
    val arrActual = (leg["arrActual"] as? Number)?.toLong()
    if (arrActual != null && arrActual > 0L) return true
    val arrPlan = (leg["arrival"] as? Number)?.toLong()
    return arrPlan != null && arrPlan < now
}

internal fun buildClientRoute(
    root: TrackedFlight,
    stream: Stream,
    all: Collection<TrackedFlight>,
    now: Long = System.currentTimeMillis(),
): ClientRouteBuild {
    if (identity(root) != stream.identity) {
        return ClientRouteBuild(
            card = null,
            status = ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED,
            shiftedLegLabels = listOf(root.flightNumber),
        )
    }
    val baseCard = root.clientFields(now, all)
    val following = stream.following.orEmpty()
    if (following.isEmpty()) {
        return ClientRouteBuild(card = baseCard)
    }
    val prevLegs = parsePreviousLegs(stream.previous)
    val followingIds = stream.followingIds.orEmpty()
    val shiftedLabels = mutableListOf<String>()
    val missingLabels = mutableListOf<String>()
    var staleCount = 0
    val legsOut = mutableListOf<Map<String, Any?>>()
    following.forEachIndexed { index, expectedKey ->
        val live = all.firstOrNull { identity(it) == expectedKey }
        if (live != null) {
            legsOut += live.clientFields(now, all)
            return@forEachIndexed
        }
        val expectedId = followingIds.getOrNull(index)
        val shifted = expectedId?.let { id -> all.firstOrNull { it.id == id } }
        val prevLeg = prevLegs.getOrNull(index)
        if (shifted != null) {
            shiftedLabels += shifted.flightNumber
            if (prevLeg == null) {
                return ClientRouteBuild(
                    card = null,
                    status = ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED,
                    shiftedLegLabels = shiftedLabels,
                )
            }
            legsOut += prevLeg + ("staleBinding" to true)
            staleCount++
        } else if (prevLeg != null) {
            if (isPreviousLegFinished(prevLeg, now)) {
                legsOut += prevLeg
            } else {
                missingLabels += (prevLeg["number"]?.toString() ?: expectedKey.substringBefore("/"))
                legsOut += prevLeg + ("staleBinding" to true)
                staleCount++
            }
        } else {
            missingLabels += expectedKey.substringBefore("/")
            return ClientRouteBuild(
                card = null,
                status = ClientPublishStatus.MISSING_LEG,
                missingLegLabels = missingLabels,
            )
        }
    }
    return ClientRouteBuild(
        card = baseCard + ("legs" to legsOut),
        staleLegCount = staleCount,
        shiftedLegLabels = shiftedLabels,
        missingLegLabels = missingLabels,
    )
}

internal fun evaluateClientPublish(
    root: TrackedFlight,
    stream: Stream,
    all: Collection<TrackedFlight>,
    clickedFlight: TrackedFlight = root,
    now: Long = System.currentTimeMillis(),
    sendPublish: (card: Map<String, Any?>, revision: Int) -> PublishReceipt,
): Pair<ClientPublishStatus, Pair<PublishReceipt, String>?> {
    if (clickedFlight.id != root.id && identity(clickedFlight) !in stream.following.orEmpty()) {
        return ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED to null
    }
    val built = buildClientRoute(root, stream, all, now)
    if (built.status != null || built.card == null) {
        return (built.status ?: ClientPublishStatus.MISSING_LEG) to null
    }
    val value = streamGson.toJson(built.card)
    if (value == stream.previous) {
        return when {
            built.shiftedLegLabels.isNotEmpty() -> ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED to null
            built.missingLegLabels.isNotEmpty() -> ClientPublishStatus.MISSING_LEG to null
            else -> ClientPublishStatus.UP_TO_DATE to null
        }
    }
    val response = sendPublish(built.card, stream.revision)
    val status = if (built.staleLegCount > 0) ClientPublishStatus.SENT_WITH_STALE_LEG else ClientPublishStatus.SENT
    return status to (response to value)
}

internal fun clientPublishMessage(status: ClientPublishStatus): String = when (status) {
    ClientPublishStatus.SENT -> tr("Данные переданы клиенту", "Data sent to the client")
    ClientPublishStatus.SENT_WITH_STALE_LEG -> tr(
        "Изменения переданы, но расписание другого участка изменилось — перевыпустите ссылку.",
        "Changes sent, but another leg's schedule changed — reissue the link.",
    )
    ClientPublishStatus.UP_TO_DATE -> tr("У клиента уже актуальные данные", "The client already has the latest data")
    ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED -> tr(
        "Расписание или маршрут изменились — данные не отправлены. Отзовите и создайте ссылку заново.",
        "The schedule or route has changed — data was not sent. Revoke and create the link again.",
    )
    ClientPublishStatus.MISSING_LEG -> tr(
        "Участок недоступен. Проверьте маршрут и создайте ссылку заново.",
        "This leg is unavailable. Check the route and create the link again.",
    )
}

// A personal SkyLink account must not be used to power a client feed.
internal fun hasSkyLinkClientStream(context: Context, flight: TrackedFlight) =
    runCatching { ClientStreams.findForFlight(context, flight) != null }.getOrDefault(true)

internal fun clientLinksRevision(): StateFlow<Int> = ClientStreams.revision
internal fun activeClientStreams(c: Context, now: Long = System.currentTimeMillis()): Map<String, Stream> =
    if (Edition.play) emptyMap() else validClientLinks(ClientStreams.prefs(c).all.mapValues { it.value as? String }, now)

private object ClientStreams {
    val lock=Mutex()
    val revision = MutableStateFlow(0)
    val gson=Gson()
    val http=OkHttpClient.Builder().followRedirects(false).callTimeout(15,TimeUnit.SECONDS).build()
    fun prefs(c:Context)=c.getSharedPreferences("skyobs.streams",0)
    fun get(c:Context,id:String)=prefs(c).getString(id,null)?.let { gson.fromJson(it,Stream::class.java) }
    fun findForFlight(c:Context,f:TrackedFlight,now:Long=System.currentTimeMillis()):Pair<String,Stream>? {
        get(c,f.id)?.takeIf { it.expires>now }?.let { return f.id to it }
        val key=identity(f)
        return prefs(c).all.keys.firstNotNullOfOrNull { id ->
            get(c,id)?.takeIf {
                it.expires>now && (it.identity==key || key in it.following.orEmpty() || f.id in it.followingIds.orEmpty())
            }?.let { id to it }
        }
    }
    fun save(c:Context,id:String,s:Stream?) {
        check(prefs(c).edit().putString(id,s?.let { gson.toJson(it) }).commit())
        revision.value += 1
    }
    fun send(op:String,owner:String?,link:String?=null,card:Map<String,Any?>?=null,revision:Int?=null,signature:String?=null,code:String?=null,message:String?=null,contact:String?=null,boardingBoost:Boolean?=null,brief:Boolean?=null):JSONObject {
        val data=mapOf("message" to message,"contact" to contact,"op" to op,"owner" to owner,"token" to link,"card" to card,"revision" to revision,"signature" to signature,"boardingBoost" to boardingBoost,"brief" to brief,"code" to code?.let { raw -> java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } })
        val req=Request.Builder().url("$base/api/v1/agent").post(gson.toJson(data).toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use {
            if (it.code == 409 && op == "publish" && revision != null) {
                val latest = JSONObject(it.body!!.string()).optInt("revision")
                if (latest > revision) throw RevisionChanged(latest)
            }
            if (!it.isSuccessful) throw java.io.IOException(it.code.toString())
            JSONObject(it.body!!.string())
        }
    }
    private class RevisionChanged(val latest:Int):java.io.IOException("409")
    fun route(f:TrackedFlight,following:List<String>,all:Collection<TrackedFlight>):Map<String,Any?> {
        val now=System.currentTimeMillis()
        val card=f.clientFields(now, all)
        if(following.isEmpty())return card
        return card+("legs" to following.map { key ->
            val leg=all.firstOrNull { identity(it)==key } ?: throw java.io.IOException("missing")
            leg.clientFields(now, all)
        })
    }
    fun publish(
        c: Context,
        f: TrackedFlight,
        s: Stream,
        all: Collection<TrackedFlight>,
        storeKey: String = f.id,
        clickedFlight: TrackedFlight = f,
    ): ClientPublishStatus {
        val (status, result) = evaluateClientPublish(
            root = f,
            stream = s,
            all = all,
            clickedFlight = clickedFlight,
            sendPublish = { card, rev ->
                val raw = try {
                    send("publish", s.owner, card = card, revision = rev)
                } catch (e: RevisionChanged) {
                    // The server may have committed a previous request before a network interruption.
                    send("publish", s.owner, card = card, revision = e.latest)
                }
                PublishReceipt(
                    revision = raw.getInt("revision"),
                    expires = raw.getLong("expires"),
                    published = raw.getLong("published"),
                )
            },
        )
        if (result != null) {
            val (response, value) = result
            save(
                c,
                storeKey,
                s.copy(
                    revision = response.revision,
                    expires = response.expires,
                    published = response.published,
                    previous = value,
                ),
            )
        }
        return status
    }
}

internal fun scheduleClientLinks(c:Context) {
    if(Edition.play || ClientStreams.prefs(c).all.isEmpty())return
    val job=OneTimeWorkRequestBuilder<ClientLinkWorker>().setConstraints(Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
    WorkManager.getInstance(c).enqueueUniqueWork("skyobs-publish",ExistingWorkPolicy.APPEND_OR_REPLACE,job)
}

class ClientLinkWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        val repo=SkyGuardRepository(applicationContext)
        var retry=false
        ClientStreams.lock.withLock {
            val flights=repo.getArchivedFlights().associateBy { it.id } + repo.getSavedFlights().associateBy { it.id }
            ClientStreams.prefs(applicationContext).all.keys.forEach { id ->
                val s=ClientStreams.get(applicationContext,id) ?: return@forEach
                if(s.expires<=System.currentTimeMillis())ClientStreams.save(applicationContext,id,null)
                else try { flights[id]?.let { ClientStreams.publish(applicationContext,it,s,flights.values) } }
                catch(e:java.io.IOException) {
                    if(e.message=="410")ClientStreams.save(applicationContext,id,null)
                    else retry=true
                }
            }
        }
        if(retry && runAttemptCount<5)Result.retry() else Result.success()
    }
}

@Composable
private fun AgentFoldCard(
    title: String,
    subtitle: String? = null,
    expanded: Boolean,
    accent: Color = SkyTheme.colors.accent,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        color = SkyTheme.colors.card,
        border = BorderStroke(1.dp, SkyTheme.colors.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = SkyTheme.colors.heading)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (expanded) {
                HorizontalDivider(color = SkyTheme.colors.line)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun AgentPill(
    text: String,
    bg: Color = SkyTheme.colors.infoBg,
    fg: Color = SkyTheme.colors.accent,
    border: Color = SkyTheme.colors.infoLine,
) {
    Surface(
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AgentUrlCard(
    index: Int,
    url: String,
    stream: Stream,
    tokenKey: String,
    busy: Boolean,
    onShare: () -> Unit,
    onRevoke: () -> Unit,
) {
    val c = LocalContext.current
    var opensText by remember(tokenKey) { mutableStateOf("…") }
    var subscribed by remember(tokenKey) { mutableStateOf<Boolean?>(null) }
    Surface(
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        color = SkyTheme.colors.card,
        border = BorderStroke(1.dp, SkyTheme.colors.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    tr("Ссылка № %1\$s · …%2\$s", "Link %1\$s · …%2\$s").format(java.util.Locale.ROOT, index + 1, tokenKey.takeLast(5)),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = SkyTheme.colors.heading,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (subscribed != null) {
                        AgentPill(
                            text = if (subscribed == true) tr("Подписан", "Subscribed") else tr("Не подписан", "Not subscribed"),
                            bg = if (subscribed == true) SkyTheme.colors.goodBg else SkyTheme.colors.track,
                            fg = if (subscribed == true) SkyTheme.colors.good else SkyTheme.colors.muted,
                            border = if (subscribed == true) SkyTheme.colors.good else SkyTheme.colors.outline,
                        )
                    }
                    AgentPill(text = opensText)
                }
            }
            Surface(
                shape = androidx.compose.material3.MaterialTheme.shapes.small,
                color = SkyTheme.colors.screen,
                border = BorderStroke(1.dp, SkyTheme.colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("SkyObs", url))
                        Toast.makeText(c, c.getString(R.string.agent_copied), Toast.LENGTH_SHORT).show()
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = url,
                        color = SkyTheme.colors.accent,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.agent_copy),
                        tint = SkyTheme.colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onShare,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.agent_share), fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = onRevoke,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, SkyTheme.colors.bad),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SkyTheme.colors.bad),
                    modifier = Modifier.heightIn(min = 36.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.agent_revoke), fontSize = 12.sp)
                }
            }
            LinkControls(stream, tokenKey, onOpensLoaded = { opensText = it }, onSubscribedLoaded = { subscribed = it })
        }
    }
}

@Composable
internal fun ClientLinks(
    f: TrackedFlight,
    onBoostFlight: (suspend (String) -> String)? = null,
    linksEnabled: Boolean = true,
) {
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var open by remember(f.id){mutableStateOf(false)}
    var choices by remember { mutableStateOf(emptyList<TrackedFlight>()) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var found by remember(f.id){mutableStateOf(ClientStreams.findForFlight(c,f))}
    val stream=found?.second
    val streamKey=found?.first ?: f.id
    val isSecondaryLeg=stream!=null && identity(f)!=stream.identity && identity(f) in stream.following.orEmpty()
    val matchesStream=stream!=null && (identity(f)==stream.identity || isSecondaryLeg)
    var code by remember{mutableStateOf("")}
    var name by remember{mutableStateOf(stream?.signature.orEmpty())}
    var consent by remember{mutableStateOf(false)}
    var boardingBoost by remember{mutableStateOf(true)}
    var busy by remember{mutableStateOf(false)}
    var msg by remember{mutableStateOf("")}
    var routeFoldOpen by remember(f.id) { mutableStateOf(false) }
    var createFoldOpen by remember(f.id) { mutableStateOf(true) }
    val formatter=DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of(f.departure?.effectiveTimeZoneId ?: "UTC"))
    fun date(ms:Long)=formatter.format(Instant.ofEpochMilli(ms))
    fun act(remove:String?=null,update:Boolean=false){
        busy=true
        scope.launch {
            try {
                var publishStatus: ClientPublishStatus? = null
                found=withContext(Dispatchers.IO) {
                    ClientStreams.lock.withLock {
                        val existing=ClientStreams.findForFlight(c,f)
                        val sKey=existing?.first ?: f.id
                        val s=existing?.second
                        if(remove!=null && s!=null){
                            ClientStreams.send("revoke",s.owner,remove)
                            val rest=s.links-remove
                            ClientStreams.save(c,sKey,if(rest.isEmpty())null else s.copy(links=rest))
                        }else if(s!=null&&update){
                            val repo=SkyGuardRepository(c)
                            val all=repo.getSavedFlights()+repo.getArchivedFlights()
                            val root=all.firstOrNull { it.id==sKey || identity(it)==s.identity } ?: throw java.io.IOException("missing")
                            publishStatus=ClientStreams.publish(c,root,s,all,sKey,clickedFlight=f)
                        }
                        else if(remove==null && !update){
                            val link=token()
                            val next=if(s==null){
                                val owner=token()
                                val ordered=choices.filter { identity(it) in selected }
                                if (ordered.zipWithNext().any { (a, b) -> b.departure!!.scheduledInstant!! < a.arrival!!.scheduledInstant!! }) {
                                    throw java.io.IOException("overlap")
                                }
                                val following=ordered.map(::identity)
                                val followingIds=ordered.map { it.id }
                                val fields=ClientStreams.route(f,following,choices)
                                val response=ClientStreams.send("create",owner,link,fields,signature=name,code=code.trim(),boardingBoost=boardingBoost)
                                Stream(owner,identity(f),name,listOf(link),1,response.getLong("expires"),
                                    response.getLong("published"),ClientStreams.gson.toJson(fields),following,boardingBoost,followingIds)
                            }else{
                                require(identity(f)==s.identity || identity(f) in s.following.orEmpty())
                                ClientStreams.send("add",s.owner,link)
                                s.copy(links=s.links+link)
                            }
                            ClientStreams.save(c,sKey,next)
                        }
                        ClientStreams.findForFlight(c,f)
                    }
                }
                code=""
                msg=when{
                    remove!=null->tr("Доступ отозван", "Access revoked")
                    update && publishStatus!=null->clientPublishMessage(publishStatus!!)
                    else->tr("Сохранено", "Saved")
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){msg=when(e.message){
                "403"->tr("Проверьте код агента", "Check the agent code")
                "overlap"->tr("Выбранные рейсы пересекаются по времени. Проверьте порядок маршрута.", "The selected flights overlap in time. Check the order of the route.")
                "missing"->tr("Участок недоступен. Проверьте маршрут и создайте ссылку заново.", "This leg is unavailable. Check the route and create the link again.")
                "409"->tr("Данные устарели. Обновите рейс и повторите.", "The data is out of date. Refresh the flight and try again.")
                "410"->tr("Срок ссылки истёк", "The link has expired")
                "400"->tr("Проверьте аэропорты и времена рейса", "Check the flight's airports and times")
                else->tr("Не удалось подтвердить публикацию. Повторите позже.", "Couldn't confirm that the link was published. Try again later.")
            }}
            finally{busy=false}
        }
    }
    fun runBoost() {
        busy = true
        msg = ""
        scope.launch {
            try {
                msg = onBoostFlight?.invoke(f.id) ?: withContext(Dispatchers.IO) { SkyGuardRepository(c).boostFlightData(f.id) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                msg = tr("Не удалось усилить данные", "Couldn't boost the data")
            } finally {
                busy = false
            }
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
        FlowRow(
            horizontalArrangement=Arrangement.spacedBy(8.dp),
            verticalArrangement=Arrangement.spacedBy(4.dp),
            itemVerticalAlignment=Alignment.CenterVertically,
        ){
            if(linksEnabled)TextButton(onClick={open=true},shape=androidx.compose.material3.MaterialTheme.shapes.small){Text(tr("Отслеживание для клиента", "Client tracking"))}
            val active=stream?.takeIf { it.expires>System.currentTimeMillis() }
            if(linksEnabled && active!=null && matchesStream){
                FilledTonalButton(
                    enabled=!busy,
                    shape=androidx.compose.material3.MaterialTheme.shapes.small,
                    contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp),
                    onClick={act(update=true)},
                ){Text(if(busy)tr("Передача…", "Sending…") else tr("Передать изменения", "Send changes"))}
            }
            if(onBoostFlight!=null)Button(
                enabled=!busy,
                shape=androidx.compose.material3.MaterialTheme.shapes.small,
                colors=ButtonDefaults.buttonColors(
                    containerColor=UrgentAction,
                    contentColor=OnUrgentAction,
                ),
                contentPadding=PaddingValues(horizontal=12.dp,vertical=6.dp),
                onClick={runBoost()},
            ){Text(stringResource(R.string.agent_boost_data),fontWeight=FontWeight.SemiBold)}
        }
        if(!open && msg.isNotBlank()){
            Text(msg,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(start=12.dp))
        }
    }
    if(!open)return
    LaunchedEffect(f.id) {
        choices=withContext(Dispatchers.IO){SkyGuardRepository(c).getSavedFlights()}.filter {
            val start=it.departure?.scheduledInstant
            val end=f.arrival?.scheduledInstant
            it.id!=f.id && start!=null && end!=null && start>=end && it.hasCompleteLeg && !it.isTripLegDisrupted
        }.sortedBy { it.departure?.scheduledInstant }
    }
    AlertDialog(
        onDismissRequest={if(!busy)open=false},
        title={Text(stringResource(R.string.agent_access_title),fontWeight=FontWeight.SemiBold)},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                // Header summary card
                Surface(
                    shape=androidx.compose.material3.MaterialTheme.shapes.small,
                    color=SkyTheme.colors.raised,
                    border=BorderStroke(1.dp,SkyTheme.colors.line),
                    modifier=Modifier.fillMaxWidth(),
                ){
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(
                            "${f.flightNumber} · ${f.departure?.iata} → ${f.arrival?.iata}",
                            fontWeight=FontWeight.Bold,
                            fontSize=16.sp,
                            color=SkyTheme.colors.accent,
                        )
                        val metaLine=listOfNotNull(
                            f.statusLabel,
                            f.departure?.bestInstant?.toEpochMilli()?.let(::date),
                            f.arrival?.bestInstant?.toEpochMilli()?.let(::date),
                        ).joinToString(" · ")
                        if(metaLine.isNotBlank())Text(metaLine,style=MaterialTheme.typography.bodySmall,color=SkyTheme.colors.body)
                        val sHeader=stream
                        if(sHeader!=null){
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AgentPill(text=stringResource(R.string.agent_links_count,sHeader.links.size))
                                AgentPill(
                                    text=tr("до %1\$s", "until %1\$s").format(java.util.Locale.ROOT, date(sHeader.expires)),
                                    bg=SkyTheme.colors.track,
                                    fg=SkyTheme.colors.body,
                                    border=SkyTheme.colors.outline,
                                )
                                if(sHeader.signature.isNotBlank()){
                                    AgentPill(
                                        text=sHeader.signature,
                                        bg=SkyTheme.colors.track,
                                        fg=SkyTheme.colors.heading,
                                        border=SkyTheme.colors.outline,
                                    )
                                }
                            }
                        }
                        Text(
                            tr("Время по аэропорту вылета. Любой получатель ссылки увидит статус, аэропорты, борт, позицию и погоду.", "Times are local to the departure airport. Anyone with the link can see the status, airports, aircraft, position and weather."),
                            style=MaterialTheme.typography.labelSmall,
                            color=SkyTheme.colors.muted,
                        )
                    }
                }
                val s=stream
                if(s==null){
                    if(choices.isNotEmpty()){
                        AgentFoldCard(
                            title=if(selected.isEmpty())tr("Продолжить маршрут (до 4 рейсов)", "Continue the route (up to 4 flights)") else tr("Продолжить маршрут · выбрано %1\$s из 4", "Continue the route · %1\$s of 4 selected").format(java.util.Locale.ROOT, selected.size+1),
                            subtitle=tr("Добавьте следующие сегменты в одну ссылку", "Add the next legs to the same link"),
                            expanded=routeFoldOpen,
                            onToggle={routeFoldOpen=!routeFoldOpen},
                        ){
                            choices.forEach { leg ->
                                val key=identity(leg)
                                Row(
                                    modifier=Modifier.fillMaxWidth().clickable(enabled=!busy&&(key in selected||selected.size<3)){
                                        selected=if(key in selected)selected-key else selected+key
                                    },
                                    verticalAlignment=Alignment.CenterVertically,
                                ){
                                    Checkbox(
                                        checked=key in selected,
                                        enabled=!busy&&(key in selected||selected.size<3),
                                        onCheckedChange={selected=if(it)selected+key else selected-key},
                                    )
                                    Text(
                                        "${leg.flightNumber} · ${leg.departure?.iata} → ${leg.arrival?.iata} · ${date(leg.departure!!.scheduledInstant!!.toEpochMilli())}",
                                        fontSize=13.sp,
                                    )
                                }
                            }
                        }
                    }
                    AgentFoldCard(
                        title=stringResource(R.string.agent_create_fold_title),
                        subtitle=stringResource(R.string.agent_create_fold_sub),
                        expanded=createFoldOpen,
                        onToggle={createFoldOpen=!createFoldOpen},
                    ){
                        OutlinedTextField(
                            value=name,
                            onValueChange={name=it.take(48)},
                            label={Text(stringResource(R.string.agent_signature_label))},
                            singleLine=true,
                            modifier=Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value=code,
                            onValueChange={code=it.take(80)},
                            visualTransformation=PasswordVisualTransformation(),
                            label={Text(stringResource(R.string.agent_code_label))},
                            singleLine=true,
                            modifier=Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier=Modifier.fillMaxWidth().clickable{consent=!consent},
                            verticalAlignment=Alignment.CenterVertically,
                        ){
                            Checkbox(consent,{consent=it})
                            Text(stringResource(R.string.agent_consent),fontSize=12.sp)
                        }
                        Row(
                            modifier=Modifier.fillMaxWidth().clickable{boardingBoost=!boardingBoost},
                            verticalAlignment=Alignment.CenterVertically,
                        ){
                            Checkbox(boardingBoost,{boardingBoost=it})
                            Text(
                                tr("Автоуведомления клиенту (VariFlight MCP / OAG · только если клиент подписался)", "Automatic client alerts (VariFlight MCP / OAG · only if the client subscribes)"),
                                fontSize=12.sp,
                            )
                        }
                        Button(
                            enabled=!busy,
                            shape=androidx.compose.material3.MaterialTheme.shapes.small,
                            colors=ButtonDefaults.buttonColors(
                                containerColor=UrgentAction,
                                contentColor=OnUrgentAction,
                            ),
                            onClick={runBoost()},
                            modifier=Modifier.fillMaxWidth(),
                        ){Text(stringResource(R.string.agent_boost_data),fontWeight=FontWeight.SemiBold)}
                        val previewLastLeg = choices.filter { identity(it) in selected }.lastOrNull() ?: f
                        Text(
                            tr("Доступ до %1\$s", "Available until %1\$s").format(
                                java.util.Locale.ROOT,
                                date(previewLinkExpiry(previewLastLeg)),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyTheme.colors.muted,
                        )
                        Button(
                            enabled=!busy&&consent&&code.isNotBlank(),
                            shape=androidx.compose.material3.MaterialTheme.shapes.small,
                            onClick={act()},
                            modifier=Modifier.fillMaxWidth(),
                        ){Text(stringResource(if(busy)R.string.agent_creating else R.string.agent_create_link))}
                    }
                }else{
                    if(isSecondaryLeg){
                        val prevNums=remember(s.previous){
                            runCatching{
                                val obj=JSONObject(s.previous)
                                val legs=obj.optJSONArray("legs")
                                (listOf(obj.optString("number"))+List(legs?.length()?:0){legs!!.getJSONObject(it).optString("number")}).filter(String::isNotBlank).joinToString(" → ")
                            }.getOrDefault("")
                        }
                        AgentPill(
                            text=if(prevNums.isNotBlank())tr("Общая ссылка маршрута: %1\$s", "Shared route link: %1\$s").format(java.util.Locale.ROOT, prevNums) else tr("Общая ссылка маршрута включает этот рейс", "The shared route link includes this flight"),
                            bg=SkyTheme.colors.infoBg,
                            fg=SkyTheme.colors.accent,
                            border=SkyTheme.colors.infoLine,
                        )
                    }
                    if(!matchesStream){
                        Surface(
                            shape=androidx.compose.material3.MaterialTheme.shapes.small,
                            color=SkyTheme.colors.badBg,
                            border=BorderStroke(1.dp,SkyTheme.colors.bad),
                            modifier=Modifier.fillMaxWidth(),
                        ){
                            Text(tr("Участок изменился. Отзовите прежние ссылки.", "The leg has changed. Revoke the old links."),Modifier.padding(10.dp),color=SkyTheme.colors.onBadBg,fontSize=13.sp)
                        }
                    }else{
                        val vfUsage=remember(f.id,busy){SkyGuardRepository(c).variFlightUsage()}
                        FlowRow(
                            horizontalArrangement=Arrangement.spacedBy(8.dp),
                            verticalArrangement=Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment=Alignment.CenterVertically,
                        ){
                            Button(
                                enabled=!busy,
                                shape=androidx.compose.material3.MaterialTheme.shapes.small,
                                onClick={act(update=true)},
                                contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
                            ){Text(stringResource(R.string.agent_push_changes),fontSize=13.sp)}
                            Button(
                                enabled=!busy,
                                shape=androidx.compose.material3.MaterialTheme.shapes.small,
                                colors=ButtonDefaults.buttonColors(
                                    containerColor=UrgentAction,
                                    contentColor=OnUrgentAction,
                                ),
                                contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp),
                                onClick={runBoost()},
                            ){Text(stringResource(R.string.agent_boost_data),fontSize=13.sp,fontWeight=FontWeight.SemiBold)}
                            OutlinedButton(
                                enabled=!busy,
                                shape=androidx.compose.material3.MaterialTheme.shapes.small,
                                onClick={act()},
                                contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp),
                            ){Text(stringResource(R.string.agent_add_link),fontSize=13.sp)}
                        }
                        if(vfUsage.first>0){
                            AgentPill(
                                text=stringResource(R.string.variflight_calls_badge,vfUsage.first,vfUsage.second),
                                bg=SkyTheme.colors.infoBg,
                                fg=SkyTheme.colors.accent,
                                border=SkyTheme.colors.infoLine,
                            )
                        }
                        Row(
                            modifier=Modifier.fillMaxWidth().clickable(enabled=!busy){
                                val targetBoost=!s.boardingBoost
                                busy=true
                                scope.launch {
                                    try {
                                        found=withContext(Dispatchers.IO){
                                            ClientStreams.lock.withLock {
                                                ClientStreams.send("boost",s.owner,boardingBoost=targetBoost)
                                                val latest=ClientStreams.get(c,streamKey) ?: s
                                                ClientStreams.save(c,streamKey,latest.copy(boardingBoost=targetBoost))
                                                ClientStreams.findForFlight(c,f)
                                            }
                                        }
                                        msg=if(targetBoost)tr("Автоуведомления включены","Automatic alerts enabled") else tr("Автоуведомления отключены","Automatic alerts turned off")
                                    }catch(e:CancellationException){throw e}
                                    catch(_:Exception){msg=tr("Не удалось обновить настройку уведомлений","Could not update the alert setting")}
                                    finally{busy=false}
                                }
                            },
                            verticalAlignment=Alignment.CenterVertically,
                        ){
                            Checkbox(checked=s.boardingBoost,enabled=!busy,onCheckedChange=null)
                            Text(
                                tr("Автоуведомления клиенту (VariFlight MCP / OAG · только если клиент подписался)", "Automatic client alerts (VariFlight MCP / OAG · only if the client subscribes)"),
                                fontSize=12.sp,
                                color=SkyTheme.colors.body,
                            )
                        }
                    }
                    s.links.forEachIndexed { i,key->
                        key(key) {
                            val url="$base/track#$key"
                            AgentUrlCard(
                                index=i,
                                url=url,
                                stream=s,
                                tokenKey=key,
                                busy=busy,
                                onShare={
                                    val share=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url)
                                    c.startActivity(Intent.createChooser(share,tr("Отправить клиенту", "Send to the client")))
                                },
                                onRevoke={act(key)},
                            )
                        }
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(msg.isNotBlank()&&!busy){
                    Text(msg,style=MaterialTheme.typography.bodySmall,color=SkyTheme.colors.body)
                }
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick={open=false}, shape = MaterialTheme.shapes.small){Text(tr("Закрыть", "Close"))}},
    )
}

// Publication controls stay available after an archived flight leaves the main list.
@Composable
private fun LinkControls(s:Stream,key:String,onOpensLoaded:(String)->Unit={},onSubscribedLoaded:(Boolean)->Unit={}) {
    val scope=rememberCoroutineScope()
    var message by remember(key){mutableStateOf("")}
    var contact by remember(key){mutableStateOf("")}
    var result by remember(key){mutableStateOf(tr("Загрузка…", "Loading…"))}
    var ready by remember(key){mutableStateOf(false)}
    var editing by remember(key){mutableStateOf(false)}
    suspend fun request(save:Boolean){
        ready=false
        try {
            val info=withContext(Dispatchers.IO){
                if(save)ClientStreams.send("edit",s.owner,key,message=message.trim(),contact=contact.trim())
                else ClientStreams.send("inspect",s.owner,key)
            }
            message=info.optString("message","")
            contact=info.optString("contact","")
            val opensText=tr("Открытий: ", "Opens: ")+info.optInt("opens")
            result=opensText
            onOpensLoaded(opensText)
            if (info.has("subscribed")) onSubscribedLoaded(info.optBoolean("subscribed", false))
            ready=true
            if(save)editing=false
        }catch(e:CancellationException){throw e}
        catch(_:Exception){
            result=if(save)tr("Проверьте сеть и формат контакта", "Check your connection and the contact format") else tr("Нет связи", "No connection")
            onOpensLoaded(tr("Нет связи", "No connection"))
            ready=save
        }
    }
    LaunchedEffect(key){request(false)}
    AgentFoldCard(
        title=stringResource(R.string.agent_msg_fold_title),
        subtitle=when{
            !ready && result==tr("Загрузка…", "Loading…") -> tr("Загрузка…", "Loading…")
            !ready -> result
            message.isNotBlank() || contact.isNotBlank() -> stringResource(R.string.agent_msg_filled_hint)
            else -> stringResource(R.string.agent_msg_hidden_hint)
        },
        expanded=editing,
        accent=SkyTheme.colors.accent,
        onToggle={if(ready)editing=!editing else if(result!=tr("Загрузка…", "Loading…"))scope.launch{request(false)}},
    ){
        OutlinedTextField(
            value=message,
            onValueChange={message=it.take(480)},
            label={Text(tr("Сообщение только по этой ссылке", "Message for this link only"))},
            modifier=Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value=contact,
            onValueChange={contact=it.take(80)},
            label={Text(tr("https://t.me/… или https://wa.me/…", "https://t.me/… or https://wa.me/…"))},
            singleLine=true,
            modifier=Modifier.fillMaxWidth(),
        )
        Text(tr("Оставьте поле пустым, чтобы убрать его.", "Leave a field empty to remove it."),style=MaterialTheme.typography.bodySmall,color=SkyTheme.colors.muted)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(enabled=ready,onClick={scope.launch{request(true)}}, shape = MaterialTheme.shapes.small){Text(stringResource(R.string.agent_save))}
            TextButton(onClick={editing=false}, shape = MaterialTheme.shapes.small){Text(stringResource(R.string.agent_hide))}
        }
    }
}

/** Closes a link whose owner key was lost with the old phone or a reinstall. */
@Composable
private fun RevokeByLink(onRevoked:(String)->Unit) {
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var open by remember {mutableStateOf(false)}
    var address by remember {mutableStateOf("")}
    var code by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    AgentFoldCard(
        title=tr("Отозвать старую ссылку", "Revoke an old link"),
        subtitle=tr("Создана на другом телефоне или до переустановки", "Created on another phone or before a reinstall"),
        expanded=open,
        onToggle={open=!open},
    ){
        OutlinedTextField(address,{address=it.take(300)},label={Text(tr("Ссылка из переписки с клиентом", "Link from your chat with the client"))},
            singleLine=true,modifier=Modifier.fillMaxWidth())
        OutlinedTextField(code,{code=it.take(80)},label={Text(stringResource(R.string.agent_code_label))},
            visualTransformation=PasswordVisualTransformation(),singleLine=true,modifier=Modifier.fillMaxWidth())
        Button(enabled=!busy&&address.isNotBlank()&&code.isNotBlank(),shape=MaterialTheme.shapes.small,onClick={
            val token=linkToken(address)
            if(token==null)message=tr("Вставьте ссылку целиком, вместе с частью после #.", "Paste the whole link, including the part after #.")
            else {
                busy=true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO){ClientStreams.lock.withLock{
                            ClientStreams.send("revoke",null,token,code=code.trim())
                            ClientStreams.prefs(c).all.keys.toList().forEach { id ->
                                val s=ClientStreams.get(c,id)
                                if(s!=null&&token in s.links)ClientStreams.save(c,id,s.copy(links=s.links-token).takeIf{it.links.isNotEmpty()})
                            }
                        }}
                        onRevoked(token)
                        address=""
                        code=""
                        message=tr("Доступ по ссылке закрыт", "The link no longer works")
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){message=when(e.message){
                        "403"->tr("Проверьте код агента", "Check the agent code")
                        "410"->tr("Ссылка уже не действует", "The link is already inactive")
                        else->tr("Не удалось подтвердить отзыв", "Couldn't confirm the revocation")
                    }}
                    finally{busy=false}
                }
            }
        }){Text(stringResource(R.string.agent_revoke))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall,color=SkyTheme.colors.body)
    }
}

@Composable
internal fun ClientLinksHubCard(
    streamId: String,
    stream: Stream,
    matchedFlight: TrackedFlight?,
    allFlights: Collection<TrackedFlight>,
    onOpenFlight: ((TrackedFlight) -> Unit)?,
    onManageAll: () -> Unit,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val card = remember(stream.previous) { runCatching { JSONObject(stream.previous) }.getOrNull() }
    val legs = card?.optJSONArray("legs")
    val numbers = if (card == null) listOf(tr("Рейс", "Flight")) else listOf(card.optString("number")) + List(legs?.length() ?: 0) { legs!!.getJSONObject(it).optString("number") }
    val routeStr = remember(card) {
        if (card == null) "" else {
            val from = card.optString("from")
            val to = if (legs != null && legs.length() > 0) legs.getJSONObject(legs.length() - 1).optString("to") else card.optString("to")
            if (from.isNotBlank() && to.isNotBlank()) "$from → $to" else ""
        }
    }
    val updated = card?.optLong("updated") ?: 0L
    val isStale = updated == 0L || System.currentTimeMillis() - updated > 1_800_000L
    val statusText = card?.optString("status").orEmpty()
    val primaryToken = stream.links.firstOrNull().orEmpty()
    val primaryUrl = if (primaryToken.isNotBlank()) "$base/track#$primaryToken" else ""
    var opensText by remember(primaryToken) { mutableStateOf<String?>(null) }
    var subscribed by remember(primaryToken) { mutableStateOf<Boolean?>(null) }
    var pushing by remember(streamId) { mutableStateOf(false) }
    var feedback by remember(streamId) { mutableStateOf("") }

    LaunchedEffect(primaryToken, stream.owner) {
        if (primaryToken.isBlank()) return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { ClientStreams.send("inspect", stream.owner, primaryToken, brief = true) }
        }.onSuccess { info ->
            opensText = tr("Открытий: ", "Opens: ") + info.optInt("opens")
            if (info.has("subscribed")) subscribed = info.optBoolean("subscribed", false)
        }
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = SkyTheme.colors.card,
        border = BorderStroke(1.dp, if (isStale) SkyTheme.colors.warn else SkyTheme.colors.line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOf(numbers.joinToString(" → "), routeStr).filter(String::isNotBlank).joinToString(" · "),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = SkyTheme.colors.heading,
                    )
                    if (stream.signature.isNotBlank()) {
                        Text(stream.signature, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                    }
                }
                if (statusText.isNotBlank()) {
                    AgentPill(text = statusText)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AgentPill(text = stringResource(R.string.agent_links_count, stream.links.size))
                if (stream.boardingBoost) {
                    AgentPill(
                        text = tr("Автоуведомления", "Auto alerts"),
                        bg = SkyTheme.colors.infoBg,
                        fg = SkyTheme.colors.accent,
                        border = SkyTheme.colors.infoLine,
                    )
                }
                if (subscribed != null) {
                    AgentPill(
                        text = if (subscribed == true) tr("Подписан", "Subscribed") else tr("Не подписан", "Not subscribed"),
                        bg = if (subscribed == true) SkyTheme.colors.goodBg else SkyTheme.colors.track,
                        fg = if (subscribed == true) SkyTheme.colors.good else SkyTheme.colors.muted,
                        border = if (subscribed == true) SkyTheme.colors.good else SkyTheme.colors.outline,
                    )
                }
                opensText?.let {
                    AgentPill(
                        text = it,
                        bg = SkyTheme.colors.track,
                        fg = SkyTheme.colors.body,
                        border = SkyTheme.colors.outline,
                    )
                }
                if (isStale) {
                    AgentPill(
                        text = tr("Проверьте актуальность данных", "Check that the data is up to date"),
                        bg = SkyTheme.colors.warnBg,
                        fg = SkyTheme.colors.warn,
                        border = SkyTheme.colors.warn,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (primaryUrl.isNotBlank()) {
                    FilledTonalButton(
                        onClick = {
                            val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("SkyObs", primaryUrl))
                            Toast.makeText(c, c.getString(R.string.agent_copied), Toast.LENGTH_SHORT).show()
                        },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.agent_copy), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, primaryUrl)
                            c.startActivity(Intent.createChooser(share, tr("Отправить клиенту", "Send to the client")))
                        },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.agent_share), fontSize = 12.sp)
                    }
                }
                if (matchedFlight != null) {
                    OutlinedButton(
                        enabled = !pushing,
                        onClick = {
                            pushing = true
                            feedback = ""
                            scope.launch {
                                try {
                                    val status = withContext(Dispatchers.IO) {
                                        ClientStreams.lock.withLock {
                                            ClientStreams.publish(c, matchedFlight, stream, allFlights, streamId)
                                        }
                                    }
                                    feedback = clientPublishMessage(status)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    feedback = tr("Не удалось подтвердить публикацию. Повторите позже.", "Couldn't confirm that the link was published. Try again later.")
                                } finally {
                                    pushing = false
                                }
                            }
                        },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (pushing) tr("Передача…", "Sending…") else tr("Обновить клиенту", "Update client"), fontSize = 12.sp)
                    }
                    if (onOpenFlight != null) {
                        TextButton(
                            onClick = { onOpenFlight(matchedFlight) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(tr("Открыть рейс", "Open flight"), fontSize = 12.sp)
                        }
                    }
                }
                TextButton(
                    onClick = onManageAll,
                    shape = MaterialTheme.shapes.small,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(tr("Управление", "Manage"), fontSize = 12.sp)
                }
            }
            if (feedback.isNotBlank()) {
                Text(feedback, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.body)
            }
        }
    }
}

@Composable
internal fun AgentDashboard(){
    var open by remember {mutableStateOf(false)}
    IconButton(onClick={open=true}){Icon(Icons.Default.Share,tr("Клиентские ссылки", "Client links"))}
    if(open)ClientLinksDialog{open=false}
}

@Composable
internal fun ClientLinksDialog(onDismiss:()->Unit){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var list by remember {mutableStateOf(emptyMap<String,Stream>())}
    var expandedRoutes by remember {mutableStateOf(setOf<String>())}
    var confirm by remember {mutableStateOf<Pair<String,String>?>(null)}
    var warning by remember {mutableStateOf("")}
    var loading by remember {mutableStateOf(true)}
    LaunchedEffect(Unit){
        list=withContext(Dispatchers.IO){ ClientStreams.prefs(c).all.keys.mapNotNull { id ->
            ClientStreams.get(c,id)?.takeIf{it.expires>System.currentTimeMillis()}?.let{id to it}
        }.toMap() }
        expandedRoutes=if(list.size<=2) list.keys else emptySet()
        loading=false
    }
    AlertDialog(
        onDismissRequest=onDismiss,
        title={Text(stringResource(R.string.agent_links_dashboard_title),fontWeight=FontWeight.SemiBold)},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AgentPill(text=stringResource(R.string.agent_routes_count,list.size))
                    AgentPill(
                        text=stringResource(R.string.agent_active_links_count,list.values.sumOf { it.links.size }),
                        bg=SkyTheme.colors.track,
                        fg=SkyTheme.colors.body,
                        border=SkyTheme.colors.outline,
                    )
                }
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                else if(list.isEmpty())Text(tr("Откройте рейс → Отслеживание для клиента", "Open a flight → Client tracking"),color=SkyTheme.colors.muted)
                RevokeByLink { token -> list=list.mapNotNull { (id,s) ->
                    s.copy(links=s.links-token).takeIf { it.links.isNotEmpty() }?.let { id to it }
                }.toMap() }
                if(warning.isNotBlank())Text(warning,color=SkyTheme.colors.bad,fontSize=13.sp)
                list.entries.sortedByDescending { it.value.published }.forEach { (id,s) ->
                    val card=remember(s.previous) { runCatching { JSONObject(s.previous) }.getOrNull() }
                    val legs=card?.optJSONArray("legs")
                    val numbers=if(card==null) listOf(tr("Рейс", "Flight")) else listOf(card.optString("number"))+List(legs?.length()?:0){legs!!.getJSONObject(it).optString("number")}
                    val updated=card?.optLong("updated") ?: 0L
                    val isStale=updated==0L||System.currentTimeMillis()-updated>1800000
                    val publishedText=java.text.DateFormat.getDateTimeInstance(3,3,uiTextLocale()).format(java.util.Date(s.published))
                    AgentFoldCard(
                        title=numbers.joinToString(" → "),
                        subtitle=tr("Ссылок: %1\$s · %2\$s", "Links: %1\$s · %2\$s").format(java.util.Locale.ROOT, s.links.size, publishedText) + (if(isStale)tr(" · проверить данные", " · check the data") else ""),
                        expanded=id in expandedRoutes,
                        accent=if(isStale) SkyTheme.colors.warn else SkyTheme.colors.accent,
                        onToggle={expandedRoutes=if(id in expandedRoutes)expandedRoutes-id else expandedRoutes+id},
                    ){
                        if(isStale){
                            AgentPill(
                                text=tr("Проверьте актуальность данных", "Check that the data is up to date"),
                                bg=SkyTheme.colors.warnBg,
                                fg=SkyTheme.colors.warn,
                                border=SkyTheme.colors.warn,
                            )
                        }
                        s.links.forEachIndexed { i,key ->
                            key(key){
                                val url="$base/track#$key"
                                AgentUrlCard(
                                    index=i,
                                    url=url,
                                    stream=s,
                                    tokenKey=key,
                                    busy=false,
                                    onShare={
                                        c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),tr("Поделиться", "Share")))
                                    },
                                    onRevoke={confirm=id to key},
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick=onDismiss, shape = MaterialTheme.shapes.small){Text(stringResource(R.string.agent_close))}},
    )
    confirm?.let { (id,k) ->
        AlertDialog(onDismissRequest={confirm=null},title={Text(tr("Отозвать доступ · ", "Revoke access · ")+k.takeLast(5)+"?")},
            confirmButton={TextButton(onClick={
                confirm=null
                scope.launch {
                    try{
                        val next=withContext(Dispatchers.IO){ClientStreams.lock.withLock{
                            val current=ClientStreams.get(c,id)?:return@withLock null
                            if(k !in current.links)return@withLock current
                            ClientStreams.send("revoke",current.owner,k)
                            val remainder=current.copy(links=current.links-k).takeIf{it.links.isNotEmpty()}
                            ClientStreams.save(c,id,remainder)
                            remainder
                        }}
                        list=if(next==null)list-id else list+(id to next)
                    }catch(_:java.io.IOException){warning=tr("Не удалось подтвердить отзыв", "Couldn't confirm the revocation")}
                }
            }, shape = MaterialTheme.shapes.small){Text(tr("Отозвать", "Revoke"))}},dismissButton={TextButton(onClick={confirm=null}, shape = MaterialTheme.shapes.small){Text(tr("Отмена", "Cancel"))}})
    }
}
