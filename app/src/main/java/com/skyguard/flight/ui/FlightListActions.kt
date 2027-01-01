package com.skyguard.flight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skyguard.flight.*
import com.skyguard.flight.R
import com.skyguard.flight.ui.theme.SkyTheme

internal fun List<TrackedFlight>.focusFlight(now: Long): TrackedFlight? {
    val pending = filter { it.status?.isFinal != true && !it.hasLandedAtDestination(now) }
    return pending.filter { it.liveWindow(now) != null }
        .minByOrNull { it.departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE }
        ?: pending.filter { (it.departure?.expectedInstant?.toEpochMilli() ?: 0L) >= now }
            .minByOrNull { it.departure!!.expectedInstant!! }
        ?: pending.firstOrNull { it.departure?.expectedInstant == null }
}

internal fun TrackedFlight.passOptions(passes: List<BoardingPass>): List<FlightPassShortcut> =
    passes.filter { it.archivedAt == null }.flatMap { pass ->
        (0 until (pass.segments?.size?.coerceAtLeast(1) ?: 1)).mapNotNull { index ->
            if (matchesBoardingPass(pass.forSegment(index))) FlightPassShortcut(pass.id, index) else null
        }
    }

// PKPASS fields belong to the primary leg. A connecting barcode may cover other flights.
internal fun TrackedFlight.boardingFields(passes: List<BoardingPass>): PkPassFlightFields? {
    val match = passOptions(passes).singleOrNull() ?: return null
    val pass = passes.first { it.id == match.passId }
    return pass.pkPassFlightFields?.takeIf { match.segment == 0 && matchesBoardingPass(pass) }
}

@Composable
internal fun FlightOptions(flight: TrackedFlight, onDelete: () -> Unit) {
    var expanded by remember(flight.id) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.sg_actions, flight.flightNumber))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.text_delete_flight, flight.flightNumber)) },
                onClick = { expanded = false; onDelete() })
        }
    }
}

@Composable
private fun BlurredMiniQrBadge(tint: Color) {
    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .size(22.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(3.5.dp),
    ) {
        val u = size.width / 5f
        val r = androidx.compose.ui.geometry.CornerRadius(u * 0.35f)
        // Stylized soft 3-corner QR finders + micro data modules
        val finder = tint.copy(alpha = 0.78f)
        val soft = tint.copy(alpha = 0.42f)
        drawRoundRect(finder, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Size(u * 2f, u * 2f), r)
        drawRoundRect(finder, androidx.compose.ui.geometry.Offset(u * 3f, 0f), androidx.compose.ui.geometry.Size(u * 2f, u * 2f), r)
        drawRoundRect(finder, androidx.compose.ui.geometry.Offset(0f, u * 3f), androidx.compose.ui.geometry.Size(u * 2f, u * 2f), r)
        drawRoundRect(soft, androidx.compose.ui.geometry.Offset(u * 2.3f, u * 2.3f), androidx.compose.ui.geometry.Size(u * 1.2f, u * 1.2f), r)
        drawRoundRect(soft, androidx.compose.ui.geometry.Offset(u * 3.8f, u * 3.6f), androidx.compose.ui.geometry.Size(u * 1.2f, u * 1.4f), r)
    }
}

@Composable
internal fun PassengerShortcuts(
    flight: TrackedFlight,
    passes: List<BoardingPass>,
    open: (String, Int) -> Unit,
    brandBg: Color? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    val options = remember(flight, passes) { flight.passOptions(passes) }
    if (options.isEmpty()) return
    var choose by remember(flight.id) { mutableStateOf(false) }
    val sky = SkyTheme.colors
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val tintBase = brandBg?.takeUnless { isDark && it.luminance() < 0.04f } ?: sky.accent
    val pillBg = tintBase.copy(alpha = if (isDark) 0.22f else 0.12f)
    val pillBorder = tintBase.copy(alpha = if (isDark) 0.44f else 0.30f)
    val pillInk = if (isDark) MaterialTheme.colorScheme.onSurface else if (tintBase.luminance() < 0.35f) tintBase else sky.heading
    val onlyPass = options.singleOrNull()?.let { opt ->
        passes.firstOrNull { it.id == opt.passId }?.forSegment(opt.segment)
    }
    val seatRaw = onlyPass?.seat?.takeIf(String::isNotBlank)
    val seatConfirmedWindow = seatRaw != null && com.skyguard.flight.SeatHint.isConfirmedWindowSeat(seatRaw, flight.effectiveAircraftModel)
    val label = if (options.size == 1) {
        listOfNotNull(tr("Талон", "Pass"), seatRaw).joinToString(" · ")
    } else {
        stringResource(R.string.sg_pick_pass) + " · ×${options.size}"
    }
    Box(modifier) {
        Surface(
            onClick = {
                val only = options.singleOrNull()
                if (only == null) choose = true else open(only.passId, only.segment)
            },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            color = pillBg,
            contentColor = pillInk,
            border = androidx.compose.foundation.BorderStroke(0.85.dp, pillBorder),
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                BlurredMiniQrBadge(tint = pillInk)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (seatConfirmedWindow) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.ic_seat_porthole),
                        contentDescription = tr("Иллюминатор", "Window seat"),
                        tint = pillInk.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        DropdownMenu(choose, onDismissRequest = { choose = false }) {
            options.forEachIndexed { index, option ->
                val pass = passes.first { it.id == option.passId }.forSegment(option.segment)
                DropdownMenuItem(
                    text = { Text(listOfNotNull(pass.passengerName, pass.seat).joinToString(" · ")
                        .ifBlank { stringResource(R.string.ui_boarding_pass) + " " + (index + 1) }) },
                    onClick = { choose = false; open(option.passId, option.segment) },
                )
            }
        }
    }
}

@Composable
internal fun CompactFlight(
    flight: TrackedFlight,
    airspace: Map<String, AirspaceStatus?>,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)? = null,
    featured: Boolean = false,
    passes: List<BoardingPass> = emptyList(),
    onPass: ((String, Int) -> Unit)? = null,
) {
    val now = sourceClock()
    val accents by AviationRegistry.airlineBrandAccents.collectAsState()
    val brand = remember(flight.flightNumber, flight.airlineName, accents) { flight.brandStyle(accents) }
    val sky = SkyTheme.colors
    val neutralBg = remember(sky) { androidx.compose.ui.graphics.Brush.linearGradient(sky.header) }
    val headerBg = brand?.background ?: sky.header[1]
    val headerFg = brand?.foreground ?: sky.onHeader
    val headerPrefix = remember(flight.flightNumber) { carrierPrefix(flight.flightNumber) }
    val context = LocalContext.current
    val number = displayFlightNumber(flight.flightNumber)
    val route = context.flightHeaderRoute(flight)
    val headerBrush = remember(brand) { brand?.headerBrush() }
    val glowBrush = remember(brand, sky) {
        brand?.background?.let { bg ->
            androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(bg.copy(alpha = 0.09f), Color.Transparent),
                endY = 180f,
            )
        }
    }
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = sky.card),
        border = androidx.compose.foundation.BorderStroke(0.7.dp, (if (featured) sky.outline else sky.line).copy(alpha = 0.55f)),
    ) {
        Column(if (glowBrush != null) Modifier.background(glowBrush) else Modifier) {
            CompositionLocalProvider(LocalContentColor provides headerFg) {
                Row(
                    Modifier.fillMaxWidth()
                        .then(
                            when {
                                headerBrush != null -> Modifier.background(headerBrush)
                                brand != null -> Modifier.background(headerBg)
                                else -> Modifier.background(neutralBg)
                            }
                        )
                        .drawBehind {
                            val stripe = brand?.accent
                            if (stripe != null && stripe != headerFg) {
                                drawRect(stripe, size = androidx.compose.ui.geometry.Size(5.dp.toPx(), size.height))
                            }
                            if (brand == null) {
                                drawRect(
                                    sky.accent.copy(alpha = 0.35f),
                                    topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                                )
                            }
                        }
                        .padding(start = if (brand?.accent != null && brand.accent != headerFg) 15.dp else 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CarrierLogo(
                        code = brand?.brandCode ?: headerPrefix,
                        vector = brand?.mark,
                        tint = headerFg,
                        onBrand = if (brand != null) headerFg else null,
                        transparentLightStrip = brand == null,
                        forceKnockout = brand?.knockoutLogo,
                        brandBg = brand?.background,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(number.takeIf(String::isNotBlank), route).joinToString(" · "),
                            style = MaterialTheme.typography.titleMedium,
                            color = headerFg,
                        )
                        operatingCarrierSubtitle(flight)?.let { opLine ->
                            Text(
                                opLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = headerFg.copy(alpha = 0.84f),
                            )
                        }
                    }
                    if (onDelete != null) FlightOptions(flight, onDelete)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val depDate = flight.departure?.scheduledDate ?: flight.date
                val depClock = flight.departure?.departureClock()
                val arrClock = flight.arrival?.let { arr ->
                    airportClock(arr.actual ?: arr.revised ?: arr.scheduled, arr.actualUtc ?: arr.revisedUtc ?: arr.scheduledUtc, arr.effectiveTimeZoneId)
                }
                val arrRaw = flight.arrival?.let { arr ->
                    airportDisplayTime(arr.actual ?: arr.revised ?: arr.scheduled, arr.bestInstant, arr.effectiveTimeZoneId)
                }
                val arrMark = dayMark(arrRaw, depDate)
                val timeRange = when {
                    depClock != null && arrClock != null -> "$depClock → $arrClock$arrMark"
                    else -> depClock
                }
                if (featured) {
                    val outbound = flight.departure
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FlightPoint(outbound?.iata, depClock, Modifier.weight(1f), Alignment.Start)
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowForward, null, tint = sky.accent)
                        FlightPoint(flight.arrival?.iata, arrClock?.plus(arrMark), Modifier.weight(1f), Alignment.End)
                    }
                }
                Text(listOfNotNull(uiDate(depDate), timeRange.takeUnless { featured },
                    LocalContext.current.flightStatus(flight.status, flight.statusRaw)
                        ?: stringResource(R.string.plan321),
                    stringResource(R.string.source_saved).takeIf { flight.isSavedStatus(now) }
                ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                if (featured && !flight.hasDeparted(now)) {
                    val issued = remember(flight, passes) { flight.boardingFields(passes) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoTile(stringResource(R.string.ui_terminal),
                            flight.departure?.displayTerminal ?: issued?.departureTerminal ?: "—", Modifier.weight(1f))
                        InfoTile(stringResource(R.string.ui_gate),
                            flight.departure?.displayGate ?: issued?.departureGate ?: "—", Modifier.weight(1f), sky.accent)
                        InfoTile(stringResource(R.string.wallet_boarding_time),
                            issued?.boardingTime ?: "—", Modifier.weight(1f))
                    }
                }
                AirspaceBriefRow(flight, airspace, now)
                val showPassPill = onPass != null && flight.status?.isFinal != true && !flight.hasLandedAtDestination(now) &&
                    remember(flight, passes) { flight.passOptions(passes).isNotEmpty() }
                if (showPassPill || featured) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showPassPill && onPass != null) {
                            PassengerShortcuts(
                                flight = flight,
                                passes = passes,
                                open = onPass,
                                brandBg = brand?.background,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (featured) {
                            Surface(
                                onClick = onOpen,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                contentColor = sky.heading,
                                border = androidx.compose.foundation.BorderStroke(0.75.dp, sky.line),
                                modifier = (if (showPassPill) Modifier else Modifier.fillMaxWidth()).heightIn(min = 42.dp),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = (if (showPassPill) tr("Детали", "Details") else tr("Детали рейса", "Flight details")) + " ›",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                if (flight.hasLandedAtDestination(now)) {
                    val arrived = flight.arrival?.actualInstant?.toEpochMilli() ?: flight.statusUpdatedAt ?: flight.lastUpdated
                    if (arrived != null) Text(stringResource(R.string.archive321,
                        flightSourceTimestamp(arrived + 3_600_000L, flight.arrival?.effectiveTimeZoneId)),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun FlightPoint(code: String?, time: String?, modifier: Modifier, alignment: Alignment.Horizontal) {
    Column(modifier, horizontalAlignment = alignment) {
        Text(code ?: "—", style = MaterialTheme.typography.headlineLarge)
        Text(time ?: "—", style = MaterialTheme.typography.titleMedium)
    }
}
