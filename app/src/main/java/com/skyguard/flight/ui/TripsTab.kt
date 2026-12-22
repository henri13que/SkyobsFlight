package com.skyguard.flight.ui

import com.skyguard.flight.TripConnection

internal fun itineraryRoute(legs: List<Pair<String?, String?>>) = buildString {
    legs.forEachIndexed { index, (from, to) ->
        if (index == 0) append(from ?: "—")
        else if (from == null || legs[index - 1].second != from) append(" ⇢ ").append(from ?: "—")
        append(" → ").append(to ?: "—")
    }
}

internal fun TripConnection.isTransfer(): Boolean = (plannedMinutes ?: minutes ?: 0L) < 24L * 60
