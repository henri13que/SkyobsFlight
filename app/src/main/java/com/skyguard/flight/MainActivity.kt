package com.skyguard.flight

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.skyguard.flight.ui.theme.SkyGuardFlightTheme
import java.util.concurrent.TimeUnit

/** Версия приложения для экрана настроек. */
object BuildConfigInfo {
    var versionName: String = ""
}

class MainActivity : ComponentActivity() {

    private val viewModel: FlightDashboardViewModel by viewModels()

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) lifecycleScope.launch {
            FlightLiveNotifications.sync(applicationContext, SkyGuardRepository(applicationContext))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )

        BuildConfigInfo.versionName = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L)).versionName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0).versionName
            }
        }.getOrNull().orEmpty()

        SkyGuardNotifications.ensureChannels(this)
        lifecycleScope.launch { updateSkyWidgets(applicationContext) }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            val prefs = getSharedPreferences("skyobs_ui_prompts", MODE_PRIVATE)
            if (!prefs.getBoolean("notif_prompted_v1", false)) {
                prefs.edit().putBoolean("notif_prompted_v1", true).apply()
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "SkyGuardMonitorWork",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SkyGuardWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val themeRev by AppTheme.revision.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val dark = remember(themeRev, systemDark) { AppTheme.isDark(this) }
            SideEffect {
                val barStyle = if (dark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            SkyGuardFlightTheme(dark = dark) {
                DashboardScreen(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setForeground(true)
    }

    override fun onStop() {
        viewModel.setForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun sharedBoardingPassInput(intent: Intent): Pair<Uri, Boolean>? {
        val uri = runCatching {
            if (intent.action == Intent.ACTION_VIEW) intent.data
            else androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
        }.getOrNull() ?: return null
        val readable = uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
        if (!readable) return null

        val mime = (intent.type ?: contentResolver.getType(uri))
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
        val displayName = BarcodeCodec.queryDisplayName(this, uri)
        val displayNameLooksPkPass = displayName?.endsWith(".pkpass", ignoreCase = true) == true
        val isBookingEmailOrHtml = mime in setOf("text/html", "message/rfc822") ||
            displayName?.endsWith(".html", ignoreCase = true) == true ||
            displayName?.endsWith(".htm", ignoreCase = true) == true ||
            displayName?.endsWith(".eml", ignoreCase = true) == true
        if (isBookingEmailOrHtml) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val bytes = runCatching { TripEventStore.readBoundedBytes(applicationContext, uri) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty() && TripEventStore.hasValidDocSignature(bytes, displayName, mime)) {
                    val events = TripDocumentParser.parseDocumentBytes(bytes, displayName, mime)
                    if (events.isNotEmpty()) {
                        events.forEach { ev ->
                            val savedFile = TripEventStore.saveDocBytes(applicationContext, ev.id, bytes, displayName, mime)
                            TripEventStore.upsert(
                                applicationContext,
                                if (savedFile != null) ev else ev.copy(docFileName = null, docMime = null),
                            )
                        }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            viewModel.selectTab(AppTab.FLIGHTS)
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                tr("Добавлено броней: %1\$d", "Imported bookings: %1\$d").format(java.util.Locale.ROOT, events.size),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
            return null
        }
        val isPkPass = mime == PkPassImport.MIME_TYPE ||
            (mime in setOf("", "application/octet-stream", "application/zip", "*/*") && displayNameLooksPkPass)
        val supported = isPkPass || mime == "application/pdf" || mime.startsWith("image/")
        return if (supported) uri to isPkPass else null
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND, Intent.ACTION_VIEW -> sharedBoardingPassInput(intent)?.let { (uri, isPkPass) ->
                viewModel.importSharedBoardingPass(uri, isPkPass)
            }
            "com.skyguard.flight.ACTION_ADD_FLIGHT" -> viewModel.openSearch()
            SkyGuardNotifications.ACTION_OPEN_FLIGHT -> intent.getStringExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID)
                ?.let(viewModel::openFlightFromNotification)
            FlightLiveNotifications.ACTION_OPEN_PASS -> {
                val flightId = intent.getStringExtra(SkyGuardNotifications.EXTRA_FLIGHT_ID) ?: return
                val passId = intent.getStringExtra(FlightLiveNotifications.EXTRA_PASS_ID) ?: return
                val segment = intent.getIntExtra(FlightLiveNotifications.EXTRA_SEGMENT, -1)
                viewModel.openFlightPassFromNotification(flightId, passId, segment)
            }
            SkyGuardNotifications.ACTION_OPEN_TRIP -> viewModel.selectTab(AppTab.FLIGHTS)
        }
    }
}
