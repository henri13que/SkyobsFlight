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
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "SkyGuardMonitorWork",
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SkyGuardWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "SkyGuardFlightLiveWork",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<FlightLiveWorker>(15, TimeUnit.MINUTES).build(),
        )
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            SkyGuardFlightTheme(dark = AppTheme.isDark(this)) {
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
        val displayNameLooksPkPass = BarcodeCodec.queryDisplayName(this, uri)
            ?.endsWith(".pkpass", ignoreCase = true) == true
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
