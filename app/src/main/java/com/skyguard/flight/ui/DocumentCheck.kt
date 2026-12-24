package com.skyguard.flight.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.skyguard.flight.*
import com.skyguard.flight.R
import kotlinx.coroutines.*

@Composable
internal fun DocumentCheck(leg: TripLegView, returnDate: String?) = key(leg.reference.id) {
    val app = LocalContext.current.applicationContext
    val names = leg.passes.mapNotNull { it.passenger }.distinct()
    var passenger by remember(names) { mutableStateOf(names.firstOrNull()) }
    if (names.size > 1) names.forEach { name ->
        FilterChip(selected = name == passenger, onClick = { passenger = name }, shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp), label = { Text(name) })
    }
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        generation++
        result = null
        busy = false
    }
    var scanning by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        if (!it) result = app.getString(R.string.dc_cam_denied)
    }
    TextButton(enabled = !busy, onClick = { permission.launch(android.Manifest.permission.CAMERA) }, shape = MaterialTheme.shapes.small) {
        Text(stringResource(R.string.dc_scan_mrz))
    }
    if (scanning) {
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val controller = remember { LifecycleCameraController(context) }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { scanning = false }
        DisposableEffect(controller,owner) {
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val executor = ContextCompat.getMainExecutor(context)
            var previous: List<String?>? = null
            var active = true
            controller.setImageAnalysisAnalyzer(executor, MlKitAnalyzer(listOf(reader),
                androidx.camera.core.ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,executor) { frame ->
                if (!active) return@MlKitAnalyzer
                val text = frame.getValue(reader)?.text.orEmpty()
                val fields = verifiedFields(text)
                if (fields != null && fields == previous) {
                    active = false
                    scanning = false
                    result = app.getString(R.string.dc_check_date, returnDate ?: leg.reference.date ?: "—") +
                        "\n" + documentSummary(text,returnDate ?: leg.reference.date)
                }
                previous = fields
            })
            runCatching { controller.bindToLifecycle(owner) }.onFailure {
                scanning = false
                result = app.getString(R.string.ui_camera_unavailable)
            }
            onDispose {
                active = false
                previous = null
                controller.clearImageAnalysisAnalyzer()
                controller.unbind()
                reader.close()
            }
        }
        androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
            PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                this.controller = controller
            }
        },modifier = Modifier.fillMaxWidth().height(230.dp))
        TextButton(onClick = { scanning = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.dc_close_cam)) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val id = ++generation
            busy = true
            scope.launch {
                val text = try {
                    withContext(Dispatchers.IO) {
                        val image = InputImage.fromFilePath(app, uri)
                        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        try {
                            com.google.android.gms.tasks.Tasks.await(reader.process(image)).text
                        } finally { reader.close() }
                    }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { "" }
                if (generation == id) {
                    result = documentSummary(text, returnDate ?: leg.reference.date)
                    if (returnDate != null) result = app.getString(R.string.dc_last_leg, returnDate) + "\n$result"
                    busy = false
                }
            }
        }
    }
    TextButton(enabled = !busy && !scanning, onClick = {
        result = null
        runCatching { picker.launch("image/*") }.onFailure { result = app.getString(R.string.dc_photo_err) }
    }, shape = MaterialTheme.shapes.small) { Text(stringResource(if (busy) R.string.dc_reading else R.string.dc_check_photo)) }
    result?.let { summary ->
        AlertDialog(onDismissRequest = { result = null }, title = { Text(stringResource(R.string.dc_dialog_title)) },
            text = { Text(listOf(summary, passenger.orEmpty().takeIf { it.isNotEmpty() }?.let { app.getString(R.string.dc_in_passes, it) }.orEmpty(),
                app.getString(R.string.dc_disclaimer))
                .filter { it.isNotEmpty() }.joinToString("\n\n")) },
            confirmButton = { TextButton(onClick = { result = null }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) } })
    }
}
