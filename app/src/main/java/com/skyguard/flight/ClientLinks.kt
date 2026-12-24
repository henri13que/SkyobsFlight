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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlinx.coroutines.*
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

internal fun TrackedFlight.clientFields(now:Long):Map<String,Any?> {
    val d=requireNotNull(departure)
    val a=requireNotNull(arrival)
    val signal=routeObservation(now)
    fun weather(w:AirportWeatherSummary?)=w?.tempC?.let { temp ->
        listOfNotNull(w.weatherGlyph,"$temp °C",w.weatherDescription,w.windMs?.let { "$it м/с" }).joinToString(" ")
    }
    fun report(w:AirportWeatherSummary?)=if(w?.temperatureFromMetar==true)w.metarReading?.receivedAt else w?.forecastReading?.receivedAt
    val photo=matchedPicture
    return linkedMapOf("number" to flightNumber.uppercase().replace(" ",""),"from" to d.iata,"to" to a.iata,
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
        "heading" to signal?.headingDeg,"airborne" to hasDeparted(now),"signal" to signal?.fetchedAt,"lat" to signal?.lat,"lon" to signal?.lon,
        "originWeather" to weather(depWeather),"destinationWeather" to weather(arrWeather))
}

private const val base="https://skyobs.pages.dev"
private data class Stream(val owner:String,val identity:String,val signature:String,val links:List<String>,
    val revision:Int,val expires:Long,val published:Long,val previous:String,val following:List<String>?=null)
private fun token()=ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
private fun identity(f:TrackedFlight)=listOf(f.flightNumber,f.departure?.iata,f.arrival?.iata,f.departure?.scheduledInstant).joinToString("/")
private object ClientStreams {
    val lock=Mutex()
    val gson=Gson()
    val http=OkHttpClient.Builder().followRedirects(false).callTimeout(15,TimeUnit.SECONDS).build()
    fun prefs(c:Context)=c.getSharedPreferences("skyobs.streams",0)
    fun get(c:Context,id:String)=prefs(c).getString(id,null)?.let { gson.fromJson(it,Stream::class.java) }
    fun findForFlight(c:Context,f:TrackedFlight,now:Long=System.currentTimeMillis()):Pair<String,Stream>? {
        get(c,f.id)?.takeIf { it.expires>now }?.let { return f.id to it }
        val key=identity(f)
        return prefs(c).all.keys.firstNotNullOfOrNull { id ->
            get(c,id)?.takeIf { it.expires>now && (it.identity==key || key in it.following.orEmpty()) }?.let { id to it }
        }
    }
    fun save(c:Context,id:String,s:Stream?) {
        check(prefs(c).edit().putString(id,s?.let { gson.toJson(it) }).commit())
    }
    fun send(op:String,owner:String,link:String?=null,card:Map<String,Any?>?=null,revision:Int?=null,signature:String?=null,code:String?=null,message:String?=null,contact:String?=null):JSONObject {
        val data=mapOf("message" to message,"contact" to contact,"op" to op,"owner" to owner,"token" to link,"card" to card,"revision" to revision,"signature" to signature,"code" to code?.let { raw -> java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } })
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
        val card=f.clientFields(now)
        if(following.isEmpty())return card
        return card+("legs" to following.map { key ->
            val leg=all.firstOrNull { identity(it)==key } ?: throw java.io.IOException("missing")
            leg.clientFields(now)
        })
    }
    fun publish(c:Context,f:TrackedFlight,s:Stream,all:Collection<TrackedFlight>,storeKey:String=f.id):Boolean {
        if(identity(f)!=s.identity)return false
        val card=route(f,s.following.orEmpty(),all)
        val value=gson.toJson(card)
        if(value==s.previous)return false
        val response=try { send("publish",s.owner,card=card,revision=s.revision) }
        catch (e:RevisionChanged) {
            // The server may have committed a previous request before a network interruption.
            send("publish",s.owner,card=card,revision=e.latest)
        }
        save(c,storeKey,s.copy(revision=response.getInt("revision"),expires=response.getLong("expires"),
            published=response.getLong("published"),previous=value))
        return true
    }
}

internal fun scheduleClientLinks(c:Context) {
    if(ClientStreams.prefs(c).all.isEmpty())return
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
    accent: Color = profileIce,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(0.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFD3DCE8)),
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
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Color(0xFF0C1829))
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF52657F))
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
                HorizontalDivider(color = Color(0xFFD3DCE8))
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
    bg: Color = Color(0xFFE8F1FC),
    fg: Color = profileIce,
    border: Color = Color(0xFFB6D2F2),
) {
    Surface(
        shape = RoundedCornerShape(0.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            fontSize = 11.sp,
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
    Surface(
        shape = RoundedCornerShape(0.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFD3DCE8)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Ссылка № ${index + 1} · …${tokenKey.takeLast(5)}",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = Color(0xFF0C1829),
                )
                AgentPill(text = opensText)
            }
            Surface(
                shape = RoundedCornerShape(0.dp),
                color = Color(0xFFF2F5FA),
                border = BorderStroke(1.dp, Color(0xFFD3DCE8)),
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
                        color = profileIce,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.agent_copy),
                        tint = profileIce,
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
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.agent_share), fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = onRevoke,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, Color(0xFF7D3A42)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFADA6)),
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.agent_revoke), fontSize = 12.sp)
                }
            }
            LinkControls(stream, tokenKey, onOpensLoaded = { opensText = it })
        }
    }
}

@Composable
internal fun ClientLinks(
    f: TrackedFlight,
    onBoostFlight: (suspend (String) -> String)? = null,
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
                var pushed:Boolean?=null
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
                            pushed=ClientStreams.publish(c,root,s,all,sKey)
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
                                val fields=ClientStreams.route(f,following,choices)
                                val response=ClientStreams.send("create",owner,link,fields,signature=name,code=code.trim())
                                Stream(owner,identity(f),name,listOf(link),1,response.getLong("expires"),
                                    response.getLong("published"),ClientStreams.gson.toJson(fields),following)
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
                    remove!=null->"Доступ отозван"
                    update && pushed==true->"Данные переданы клиенту"
                    update && pushed==false->"У клиента уже актуальные данные"
                    else->"Сохранено"
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){msg=when(e.message){
                "403"->"Проверьте код агента"
                "overlap"->"Выбранные рейсы пересекаются по времени. Проверьте порядок маршрута."
                "missing"->"Участок недоступен. Проверьте маршрут и создайте ссылку заново."
                "409"->"Данные устарели. Обновите рейс и повторите."
                "410"->"Срок ссылки истёк"
                "400"->"Проверьте аэропорты и времена рейса"
                else->"Не удалось подтвердить публикацию. Повторите позже."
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
                msg = "Не удалось усилить данные"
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
            TextButton(onClick={open=true},shape=RoundedCornerShape(0.dp)){Text("Отслеживание для клиента")}
            val active=stream?.takeIf { it.expires>System.currentTimeMillis() }
            if(active!=null && matchesStream){
                FilledTonalButton(
                    enabled=!busy,
                    shape=RoundedCornerShape(0.dp),
                    contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp),
                    onClick={act(update=true)},
                ){Text(if(busy)"Передача…" else "Передать изменения")}
                Button(
                    enabled=!busy,
                    shape=RoundedCornerShape(0.dp),
                    colors=ButtonDefaults.buttonColors(
                        containerColor=Color(0xFFD32F2F),
                        contentColor=Color.White,
                    ),
                    contentPadding=PaddingValues(horizontal=12.dp,vertical=6.dp),
                    onClick={runBoost()},
                ){Text(stringResource(R.string.agent_boost_data),fontWeight=FontWeight.SemiBold)}
            }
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
                    shape=RoundedCornerShape(12.dp),
                    color=Color(0xFF10243B),
                    border=BorderStroke(1.dp,Color(0xFF2D557C)),
                    modifier=Modifier.fillMaxWidth(),
                ){
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(
                            "${f.flightNumber} · ${f.departure?.iata} → ${f.arrival?.iata}",
                            fontWeight=FontWeight.Bold,
                            fontSize=16.sp,
                            color=profileIce,
                        )
                        val metaLine=listOfNotNull(
                            f.statusLabel,
                            f.departure?.bestInstant?.toEpochMilli()?.let(::date),
                            f.arrival?.bestInstant?.toEpochMilli()?.let(::date),
                        ).joinToString(" · ")
                        if(metaLine.isNotBlank())Text(metaLine,style=MaterialTheme.typography.bodySmall,color=Color(0xFFD6E6F5))
                        val sHeader=stream
                        if(sHeader!=null){
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AgentPill(text=stringResource(R.string.agent_links_count,sHeader.links.size))
                                AgentPill(
                                    text="до ${date(sHeader.expires)}",
                                    bg=Color(0xFF15243B),
                                    fg=Color(0xFFB3CAE0),
                                    border=Color(0xFF2B4260),
                                )
                                if(sHeader.signature.isNotBlank()){
                                    AgentPill(
                                        text=sHeader.signature,
                                        bg=Color(0xFF15243B),
                                        fg=Color(0xFFD6E6F5),
                                        border=Color(0xFF2B4260),
                                    )
                                }
                            }
                        }
                        Text(
                            "Время по аэропорту вылета. Любой получатель ссылки увидит статус, аэропорты, борт, позицию и погоду.",
                            style=MaterialTheme.typography.labelSmall,
                            color=Color(0xFF8FB0CF),
                        )
                    }
                }
                val s=stream
                if(s==null){
                    if(choices.isNotEmpty()){
                        AgentFoldCard(
                            title=if(selected.isEmpty())"Продолжить маршрут (до 4 рейсов)" else "Продолжить маршрут · выбрано ${selected.size+1} из 4",
                            subtitle="Добавьте следующие сегменты в одну ссылку",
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
                        Button(
                            enabled=!busy,
                            shape=RoundedCornerShape(0.dp),
                            colors=ButtonDefaults.buttonColors(
                                containerColor=Color(0xFFD32F2F),
                                contentColor=Color.White,
                            ),
                            onClick={runBoost()},
                            modifier=Modifier.fillMaxWidth(),
                        ){Text(stringResource(R.string.agent_boost_data),fontWeight=FontWeight.SemiBold)}
                        Button(
                            enabled=!busy&&consent&&code.isNotBlank(),
                            shape=RoundedCornerShape(0.dp),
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
                            text=if(prevNums.isNotBlank())"Общая ссылка маршрута: $prevNums" else "Общая ссылка маршрута включает этот рейс",
                            bg=Color(0xFF132A40),
                            fg=profileIce,
                            border=Color(0xFF2D557C),
                        )
                    }
                    if(!matchesStream){
                        Surface(
                            shape=RoundedCornerShape(10.dp),
                            color=Color(0xFF331B1F),
                            border=BorderStroke(1.dp,Color(0xFF7D3A42)),
                            modifier=Modifier.fillMaxWidth(),
                        ){
                            Text("Участок изменился. Отзовите прежние ссылки.",Modifier.padding(10.dp),color=Color(0xFFFFC1BA),fontSize=13.sp)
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
                                shape=RoundedCornerShape(0.dp),
                                onClick={act(update=true)},
                                contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp),
                            ){Text(stringResource(R.string.agent_push_changes),fontSize=13.sp)}
                            Button(
                                enabled=!busy,
                                shape=RoundedCornerShape(0.dp),
                                colors=ButtonDefaults.buttonColors(
                                    containerColor=Color(0xFFD32F2F),
                                    contentColor=Color.White,
                                ),
                                contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp),
                                onClick={runBoost()},
                            ){Text(stringResource(R.string.agent_boost_data),fontSize=13.sp,fontWeight=FontWeight.SemiBold)}
                            OutlinedButton(
                                enabled=!busy,
                                shape=RoundedCornerShape(0.dp),
                                onClick={act()},
                                contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp),
                            ){Text(stringResource(R.string.agent_add_link),fontSize=13.sp)}
                        }
                        if(vfUsage.first>0){
                            AgentPill(
                                text=stringResource(R.string.variflight_calls_badge,vfUsage.first,vfUsage.second),
                                bg=Color(0xFFE8F1FC),
                                fg=Color(0xFF0062CC),
                                border=Color(0xFFB6D2F2),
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
                                    c.startActivity(Intent.createChooser(share,"Отправить клиенту"))
                                },
                                onRevoke={act(key)},
                            )
                        }
                    }
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(msg.isNotBlank()&&!busy){
                    Text(msg,style=MaterialTheme.typography.bodySmall,color=Color(0xFF7AF2C4))
                }
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick={open=false}){Text("Закрыть")}},
    )
}

// Publication controls stay available after an archived flight leaves the main list.
@Composable
private fun LinkControls(s:Stream,key:String,onOpensLoaded:(String)->Unit={}) {
    val scope=rememberCoroutineScope()
    var message by remember(key){mutableStateOf("")}
    var contact by remember(key){mutableStateOf("")}
    var result by remember(key){mutableStateOf("Загрузка…")}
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
            val opensText="Открытий: "+info.optInt("opens")
            result=opensText
            onOpensLoaded(opensText)
            ready=true
            if(save)editing=false
        }catch(e:CancellationException){throw e}
        catch(_:Exception){
            result=if(save)"Проверьте сеть и формат контакта" else "Нет связи"
            onOpensLoaded("Нет связи")
            ready=save
        }
    }
    LaunchedEffect(key){request(false)}
    AgentFoldCard(
        title=stringResource(R.string.agent_msg_fold_title),
        subtitle=when{
            !ready && result=="Загрузка…" -> "Загрузка…"
            !ready -> result
            message.isNotBlank() || contact.isNotBlank() -> stringResource(R.string.agent_msg_filled_hint)
            else -> stringResource(R.string.agent_msg_hidden_hint)
        },
        expanded=editing,
        accent=Color(0xFF8FB8D8),
        onToggle={if(ready)editing=!editing else if(result!="Загрузка…")scope.launch{request(false)}},
    ){
        OutlinedTextField(
            value=message,
            onValueChange={message=it.take(480)},
            label={Text("Сообщение только по этой ссылке")},
            modifier=Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value=contact,
            onValueChange={contact=it.take(80)},
            label={Text("https://t.me/… или https://wa.me/…")},
            singleLine=true,
            modifier=Modifier.fillMaxWidth(),
        )
        Text("Оставьте поле пустым, чтобы убрать его.",style=MaterialTheme.typography.bodySmall,color=Color(0xFF9EBBD6))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(enabled=ready,onClick={scope.launch{request(true)}}){Text(stringResource(R.string.agent_save))}
            TextButton(onClick={editing=false}){Text(stringResource(R.string.agent_hide))}
        }
    }
}

@Composable
internal fun AgentDashboard(){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var open by remember {mutableStateOf(false)}
    IconButton(onClick={open=true}){Icon(Icons.Default.Share,"Клиентские ссылки")}
    if(!open)return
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
        onDismissRequest={open=false},
        title={Text(stringResource(R.string.agent_links_dashboard_title),fontWeight=FontWeight.SemiBold)},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AgentPill(text=stringResource(R.string.agent_routes_count,list.size))
                    AgentPill(
                        text=stringResource(R.string.agent_active_links_count,list.values.sumOf { it.links.size }),
                        bg=Color(0xFF15243B),
                        fg=Color(0xFFB3CAE0),
                        border=Color(0xFF2B4260),
                    )
                }
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                else if(list.isEmpty())Text("Откройте рейс → Отслеживание для клиента",color=Color(0xFF9EBBD6))
                if(warning.isNotBlank())Text(warning,color=Color(0xFFFFADA6),fontSize=13.sp)
                list.entries.sortedByDescending { it.value.published }.forEach { (id,s) ->
                    val card=remember(s.previous) { runCatching { JSONObject(s.previous) }.getOrNull() }
                    val legs=card?.optJSONArray("legs")
                    val numbers=if(card==null) listOf("Рейс") else listOf(card.optString("number"))+List(legs?.length()?:0){legs!!.getJSONObject(it).optString("number")}
                    val updated=card?.optLong("updated") ?: 0L
                    val isStale=updated==0L||System.currentTimeMillis()-updated>1800000
                    val publishedText=java.text.DateFormat.getDateTimeInstance(3,3).format(java.util.Date(s.published))
                    AgentFoldCard(
                        title=numbers.joinToString(" → "),
                        subtitle="Ссылок: ${s.links.size} · $publishedText" + (if(isStale)" · проверить данные" else ""),
                        expanded=id in expandedRoutes,
                        accent=if(isStale) profileGold else profileIce,
                        onToggle={expandedRoutes=if(id in expandedRoutes)expandedRoutes-id else expandedRoutes+id},
                    ){
                        if(isStale){
                            AgentPill(
                                text="Проверьте актуальность данных",
                                bg=Color(0xFF342611),
                                fg=profileGold,
                                border=Color(0xFF8A6328),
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
                                        c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"Поделиться"))
                                    },
                                    onRevoke={confirm=id to key},
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick={open=false}){Text(stringResource(R.string.agent_close))}},
    )
    confirm?.let { (id,k) ->
        AlertDialog(onDismissRequest={confirm=null},title={Text("Отозвать доступ · "+k.takeLast(5)+"?")},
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
                    }catch(_:java.io.IOException){warning="Не удалось подтвердить отзыв"}
                }
            }){Text("Отозвать")}},dismissButton={TextButton(onClick={confirm=null}){Text("Отмена")}})
    }
}
