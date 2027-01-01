package com.skyguard.flight

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun Context.hasFlightInternet(): Boolean = runCatching {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return true
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}.getOrDefault(true)

internal fun TrackedFlight.liveDataNote(online: Boolean, now: Long): String? {
    val note = when {
        !online -> tr("Без сети", "Offline")
        statusIssue == SourceIssue.UNAVAILABLE -> tr("Нет ответа от источника", "No response from source")
        isSavedStatus(now) -> tr("Сохранённый статус", "Saved status")
        else -> return null
    }
    return listOfNotNull(note, formatClock(statusUpdatedAt ?: scheduleUpdatedAt)).joinToString(" · ")
}

internal fun AirportWeatherSummary.liveWords(now: Long, offline: Boolean): String? {
    val observation = metarReading?.receivedAt?.takeIf { now - it in 0..WEATHER_MAX_AGE_MS }
    val forecast = forecastReading?.receivedAt?.takeIf { now - it in 0..WEATHER_MAX_AGE_MS }
    val metar = observation != null && !phenomenaRu.isNullOrBlank()
    val at = (if (metar) observation else forecast) ?: return null
    val words = WuWeatherUtils.localizeWeatherText(if (metar) phenomenaRu?.substringBefore(',') else weatherDescription)
        ?.takeIf { it.isNotBlank() } ?: return null
    val temp = tempC?.takeIf { if (temperatureFromMetar == true) observation != null else forecast != null }
    return listOfNotNull(words, temp?.let { "$it°C" }, formatClock(at).takeIf { offline || now - at >= WEATHER_INTERVAL_MS }).joinToString(" · ")
}

internal fun boardingSeatChip(gate: String?, seat: String?, boarding: Boolean): String? {
    if (!boarding || gate.isNullOrBlank() || gate.trim().length > 7) return null
    val clean = seat?.trim()?.uppercase(java.util.Locale.ROOT)?.trimStart('0') ?: return null
    if (!clean.matches(Regex("[1-9][0-9]{0,2}[A-Z]"))) return null
    return "\uD83D\uDCBA$clean"
}

/** Only while the device is in use. No wake lock, alarms, repository loads or API calls per frame. */
internal object LiveChipRotation {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = mutableMapOf<String, Job>()

    @Synchronized fun cancel(tag: String) { jobs.remove(tag)?.cancel() }
    @Synchronized fun clear() { jobs.values.toList().forEach { it.cancel() }; jobs.clear() }

    @android.annotation.SuppressLint("MissingPermission")
    @Synchronized fun start(context: Context, manager: NotificationManager, tag: String, id: Int,
                            base: Notification, seat: String?, until: Long) {
        cancel(tag)
        if (Build.VERSION.SDK_INT < 36 || seat == null) return
        val app = context.applicationContext
        val power = app.getSystemService(PowerManager::class.java) ?: return
        val guard = app.getSystemService(KeyguardManager::class.java) ?: return
        val job = scope.launch {
            var showingSeat = false
            while (true) {
                delay(if (power.isInteractive) 4_000L else 30_000L)
                val expired = System.currentTimeMillis() >= until
                val showSeat = !expired && !showingSeat && power.isInteractive && !guard.isKeyguardLocked
                if (showSeat != showingSeat) {
                    synchronized(this@LiveChipRotation) {
                        if (jobs[tag] != coroutineContext[Job]) return@launch
                        val ok = runCatching {
                            if (manager.activeNotifications.none { it.tag == tag && it.id == id }) return@launch
                            val next = if (showSeat) Notification.Builder.recoverBuilder(app, base.clone())
                                .setShortCriticalText(seat).setOnlyAlertOnce(true).build() else base
                            manager.notify(tag, id, next)
                        }.isSuccess
                        if (!ok) return@launch
                        showingSeat = showSeat
                    }
                }
                if (expired) return@launch
            }
        }
        jobs[tag] = job
        job.invokeOnCompletion { synchronized(this) { if (jobs[tag] === job) jobs.remove(tag) } }
    }
}

/** A change of network only redraws existing notifications from disk. */
internal object LiveConnectivity {
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized fun watch(context: Context, enabled: Boolean) {
        if (enabled == (callback != null)) return
        val app = context.applicationContext
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        if (!enabled) {
            callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
            callback = null
            return
        }
        var online = app.hasFlightInternet()
        val cb = object : ConnectivityManager.NetworkCallback() {
            private fun update() {
                val validated = app.hasFlightInternet()
                if (validated == online) return
                online = validated
                enqueueLiveNotificationRebuild(app)
            }
            override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) = update()
            override fun onLost(network: android.net.Network) = update()
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { callback = cb }
    }
}
