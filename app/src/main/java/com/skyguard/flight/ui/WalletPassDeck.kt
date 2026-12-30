package com.skyguard.flight.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.WalletTicket
import com.skyguard.flight.carrierPalette
import com.skyguard.flight.matchesBoardingPass
import com.skyguard.flight.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Где лежат карты колоды. [progress] 0 — стопка, 1 — раскрытый веер.
 * В стопке видны края не больше [PEEKS] карт, остальные спрятаны под самой дальней.
 */
internal class DeckGeometry(
    private val count: Int,
    private val peek: Float,
    minimumStep: Float,
    expandedContentHeight: Float = 0f,
) {
    private val step = maxOf(minimumStep, expandedContentHeight)
    private val shown = count.coerceAtMost(PEEKS)

    /** Верх карты; [slot] 0 — самая дальняя. Дробный slot нужен, пока карта переезжает на новое место. */
    fun cardTop(slot: Float, progress: Float): Float {
        val rest = (slot - (count - shown)).coerceAtLeast(0f) * peek
        return rest + (slot * step - rest) * progress
    }

    /** Верх передней карты, она лежит ниже всех краёв. */
    fun frontTop(progress: Float): Float = shown * peek + travel * progress

    /** Сколько проходит передняя карта от стопки до веера. */
    val travel: Float get() = count * step - shown * peek

    /** Наклон карты: появляется на ходу, как в руке с картами, и исчезает в покое. */
    fun tilt(slot: Float, progress: Float): Float {
        val side = if (count > 1) slot / (count - 1) * 2f - 1f else -1f
        return side * MAX_TILT * sin(PI.toFloat() * progress.coerceIn(0f, 1f))
    }

    companion object {
        const val PEEKS = 5
        const val MAX_TILT = 5f
    }
}

private val PeekStep = 30.dp
private val FanStep = 76.dp
private val RearCardHeight = 132.dp
private val DeckSpring = spring<Float>(dampingRatio = 0.74f, stiffness = Spring.StiffnessMediumLow)

/** Больше карт на экран не помещается: раскрытую колоду тогда листают, а сворачивают крестиком. */
private const val DRAG_CLOSE_LIMIT = 6

/**
 * Колода посадочных. Стопка раскрывается за пальцем, любую карту можно вытянуть вбок
 * или нажать, и она ляжет вперёд. [active] — открытый талон, он всегда спереди.
 */
@Composable
internal fun WalletPassDeck(
    rearGroups: List<List<WalletTicket>>,
    trackedFlights: List<TrackedFlight>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onOverscroll: (Float) -> Unit,
    active: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val expandedRowHeights = remember { mutableStateMapOf<String, Int>() }
    val tallestRow = expandedRowHeights.values.maxOrNull()?.toFloat() ?: 0f
    // A short neighbour must still reach under a taller row when the deck fans out.
    val rearHeight = with(density) {
        maxOf(RearCardHeight * fontScale.coerceAtLeast(1f), tallestRow.toDp() + 12.dp)
    }
    val geometry = remember(rearGroups.size, density, tallestRow) {
        with(density) {
            val scale = fontScale.coerceAtLeast(1f)
            DeckGeometry(rearGroups.size, PeekStep.toPx() * scale, FanStep.toPx() * scale, tallestRow)
        }
    }
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    LaunchedEffect(expanded) { progress.animateTo(if (expanded) 1f else 0f, DeckSpring) }
    // Сдвиг выбранной карты от её места в колоде до места впереди.
    var entrance by remember { mutableFloatStateOf(0f) }

    fun select(index: Int, id: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        entrance = geometry.cardTop(index.toFloat(), progress.value) - geometry.frontTop(progress.value)
        onSelect(id)
        scope.launch { animate(entrance, 0f, animationSpec = DeckSpring) { value, _ -> entrance = value } }
    }

    val fan = rememberDraggableState { delta ->
        val now = progress.value
        if (now <= 0f && delta < 0f || now >= 1f && delta > 0f) onOverscroll(delta)
        else scope.launch { progress.snapTo((progress.value + delta / geometry.travel).coerceIn(0f, 1f)) }
    }
    val settle: (Float) -> Unit = { velocity ->
        val open = if (abs(velocity) > 600f) velocity > 0f else progress.value > 0.5f
        if (open != expanded) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onExpandedChange(open)
        } else scope.launch { progress.animateTo(if (open) 1f else 0f, DeckSpring) }
    }

    Box(Modifier.fillMaxWidth()) {
        rearGroups.forEachIndexed { index, group ->
            val id = group.first().ticket.id
            key(id) {
                DisposableEffect(id) {
                    onDispose { expandedRowHeights.remove(id) }
                }
                val slot by animateFloatAsState(index.toFloat(), DeckSpring, label = "deckSlot")
                val pull = remember { Animatable(0f) }
                RearPassCard(
                    group = group,
                    trackedFlights = trackedFlights,
                    progress = { progress.value.coerceIn(0f, 1f) },
                    minimumHeight = rearHeight,
                    onExpandedRowMeasured = { expandedRowHeights[id] = it },
                    modifier = Modifier
                        .zIndex(index.toFloat())
                        .offset { IntOffset(pull.value.roundToInt(), geometry.cardTop(slot, progress.value).roundToInt()) }
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 1.8f)
                            rotationZ = geometry.tilt(slot, progress.value) + pull.value / size.width * 12f
                            shape = RearShape
                            clip = true
                            shadowElevation = 5.dp.toPx()
                        }
                        .draggable(
                            state = fan, orientation = Orientation.Vertical,
                            enabled = !expanded || rearGroups.size <= DRAG_CLOSE_LIMIT,
                            onDragStopped = { settle(it) },
                        )
                        .draggable(
                            state = rememberDraggableState { delta -> scope.launch { pull.snapTo(pull.value + delta) } },
                            orientation = Orientation.Horizontal,
                            enabled = expanded,
                            onDragStopped = {
                                if (abs(pull.value) > with(density) { 96.dp.toPx() }) select(index, id)
                                scope.launch { pull.animateTo(0f, DeckSpring) }
                            },
                        )
                        .clickable(
                            onClickLabel = if (expanded) tr("Открыть этот талон", "Open this pass") else tr("Раскрыть колоду", "Fan out the passes"),
                            role = Role.Button,
                        ) { if (expanded) select(index, id) else onExpandedChange(true) },
                )
            }
        }
        Box(
            Modifier
                .zIndex(rearGroups.size.toFloat())
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val top = if (rearGroups.isEmpty()) 0 else geometry.frontTop(progress.value).roundToInt()
                    layout(placeable.width, placeable.height + top) { placeable.place(0, top) }
                }
                .graphicsLayer { translationY = entrance },
        ) { active() }
    }
}

private val RearShape = RoundedCornerShape(18.dp)

@Composable
private fun RearPassCard(
    group: List<WalletTicket>,
    trackedFlights: List<TrackedFlight>,
    progress: () -> Float,
    minimumHeight: Dp,
    onExpandedRowMeasured: (Int) -> Unit,
    modifier: Modifier,
) {
    val pass = group.first().ticket
    val matched = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
    val (background, ink, brandCode) = resolvePassBrandColors(pass, matched)
    val palette = remember(brandCode, matched?.airlineName) { carrierPalette(brandCode, matched?.airlineName) }
    val brush = remember(palette) { palette?.headerBrush() }
    val title = listOfNotNull(pass.flightNumber, pass.routeLabel).joinToString(" · ").ifBlank { stringResource(R.string.wallet_pass_fallback) }
    val date = uiDate(pass.flightDateIso)
    val count = if (group.size > 1) "×${group.size}" else null
    Box(
        modifier.fillMaxWidth().heightIn(min = minimumHeight)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(background))
            .border(0.75.dp, ink.copy(alpha = 0.22f), RearShape),
    ) {
        // Край карты в стопке. Те же сведения есть в полной строке, поэтому экранный диктор читает только её.
        Row(
            Modifier.fillMaxWidth().graphicsLayer { alpha = (1f - progress() * 2f).coerceIn(0f, 1f) }
                .clearAndSetSemantics {}.padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (count ?: date)?.let { Text(it, color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
        }
        Row(
            Modifier.fillMaxWidth()
                // Include padding so the next card cannot cover the last line.
                .onSizeChanged { onExpandedRowMeasured(it.height) }
                .graphicsLayer { alpha = (progress() * 2f - 0.2f).coerceIn(0f, 1f) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CarrierLogo(brandCode, palette?.mark, ink, onBrand = ink, forceKnockout = palette?.knockoutLogo, brandBg = background)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val details = listOfNotNull(
                    date,
                    matched?.departure?.displayGate?.let { stringResource(R.string.wallet_gate_short, it) },
                    if (group.size > 1) stringResource(R.string.wallet_pax_count, group.size)
                    else pass.seat?.let { stringResource(R.string.wallet_seat_short, it) },
                ).joinToString(" · ")
                if (details.isNotBlank()) Text(details, color = ink, style = MaterialTheme.typography.bodySmall)
            }
            count?.let { Text(it, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
        }
    }
}
