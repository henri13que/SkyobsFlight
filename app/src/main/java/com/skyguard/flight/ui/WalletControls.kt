package com.skyguard.flight.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import android.view.WindowManager
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        name?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(count) { dotIndex ->
                val selected = dotIndex == index
                val width by animateDpAsState(
                    targetValue = if (selected) 20.dp else 7.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                    label = "passengerDotWidth",
                )
                Box(
                    modifier = Modifier
                        .size(width = width, height = 7.dp)
                        .clip(CircleShape)
                        .background(ink.copy(alpha = if (selected) 0.95f else 0.34f))
                        .clickable { if (!selected) change(dotIndex) },
                )
            }
        }
    }
}

@Composable
internal fun PassControls(pass: BoardingPass, flight: TrackedFlight?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pass.rawValue.isNotBlank()) {
            Text(stringResource(R.string.sg_offline, pass.safeOriginalFormat.title),
                style = MaterialTheme.typography.bodySmall)
        }
        val changes = pass.passDifferences(flight)
        if (changes.isNotEmpty()) {
            Text(stringResource(R.string.sg_mismatch), color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.labelLarge)
            changes.forEach { (field, values) ->
                Text(stringResource(R.string.sg_difference, stringResource(field), values.first, values.second),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
