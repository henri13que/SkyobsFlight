package com.skyguard.flight.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.graphics.Color
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.skyguard.flight.*
import com.skyguard.flight.R

@Composable
internal fun Modifier.passSwipe(index: Int, count: Int, change: (Int) -> Unit): Modifier {
    if (count < 2) return this
    val onChange by rememberUpdatedState(change)
    return pointerInput(index, count) {
        var offset = 0f
        detectHorizontalDragGestures(
            onDragStart = { offset = 0f },
            onDragEnd = {
                val step = when {
                    offset < -64.dp.toPx() -> 1
                    offset > 64.dp.toPx() -> -1
                    else -> 0
                }
                if (step != 0 && index + step in 0 until count) onChange(index + step)
            },
        ) { _, delta -> offset += delta }
    }
}

@Composable
internal fun PassengerPicker(index: Int, count: Int, change: (Int) -> Unit, name: String?, background: Color) {
    val ink = LocalContentColor.current
    @Composable fun arrow(previous: Boolean) {
        val target = index + if (previous) -1 else 1
        FilledIconButton(
            onClick = { change(target) }, enabled = target in 0 until count,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = ink, contentColor = background,
                disabledContainerColor = ink.copy(alpha = .32f), disabledContentColor = background,
            ),
        ) {
            Icon(if (previous) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                stringResource(if (previous) R.string.sg_prev else R.string.sg_next), Modifier.size(30.dp))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        arrow(true)
        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            name?.let { Text(it, style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            Text(stringResource(R.string.sg_passenger, index + 1, count), style = MaterialTheme.typography.labelMedium)
        }
        arrow(false)
    }
}

@Composable
internal fun PassControls(pass: BoardingPass, flight: TrackedFlight?, select: (BarcodeDisplayFormat) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BarcodeDisplayFormat.entries.forEach { fmt ->
                FilterChip(selected = pass.safeDisplayFormat == fmt, onClick = { select(fmt) }, label = { Text(fmt.title) })
            }
        }
        if (pass.rawValue.isNotBlank()) {
            Text(stringResource(R.string.sg_offline, pass.safeOriginalFormat.title),
                style = MaterialTheme.typography.bodySmall)
        }
        val changes = pass.passDifferences(flight)
        if (changes.isNotEmpty()) {
            Text(stringResource(R.string.sg_mismatch), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelLarge)
            changes.forEach { (field, values) ->
                Text(stringResource(R.string.sg_difference, stringResource(field), values.first, values.second),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// Scope the override to the actual dialog window, while the rendered code is visible.
@Composable
internal fun presentationModifier(enabled: Boolean): Modifier {
    if (!enabled) return Modifier
    val view = LocalView.current
    var visible by remember(view) { mutableStateOf(false) }
    if (visible) DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val previous = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        val keep = view.keepScreenOn
        view.keepScreenOn = true
        if (window != null) window.attributes = window.attributes.apply { screenBrightness = 1f }
        onDispose {
            view.keepScreenOn = keep
            if (window != null) window.attributes = window.attributes.apply { screenBrightness = previous }
        }
    }
    return Modifier.onGloballyPositioned { coords ->
        visible = coords.boundsInWindow().height >= coords.size.height * 0.75f && coords.size.height > 0
    }
}
