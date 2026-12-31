package com.skyguard.flight

import java.util.concurrent.TimeUnit

enum class AirportAssignmentSource {
    AERODATABOX, AVIATIONSTACK, YANDEX, VARIFLIGHT, OAG, SKYLINK;

    internal val isOperational: Boolean get() = this != YANDEX
}

data class AirportAssignmentEvidence(
    val source: AirportAssignmentSource? = null,
    val confirmedAt: Long? = null,
    val missingAt: Long? = null,
) {
    internal fun isLastKnown(now: Long): Boolean = missingAt != null ||
        (source?.isOperational == true && confirmedAt?.let { now - it >= TimeUnit.HOURS.toMillis(1) } == true)
}

internal fun FlightEndpoint.withAssignmentObservation(source: AirportAssignmentSource, observedAt: Long): FlightEndpoint {
    fun evidence(value: String?): AirportAssignmentEvidence =
        if (value != null) AirportAssignmentEvidence(source, confirmedAt = observedAt)
        else AirportAssignmentEvidence(source, missingAt = observedAt)

    val terminal = knownTerminal(terminal)
    val gate = displayGate
    return copy(terminal = terminal, gate = gate, terminalEvidence = evidence(terminal), gateEvidence = evidence(gate))
}

/** A missing field never revokes an assignment unless a provider explicitly defines that signal. */
internal fun mergeAirportAssignment(
    value: String?,
    evidence: AirportAssignmentEvidence?,
    savedValue: String?,
    savedEvidence: AirportAssignmentEvidence?,
    protectLegacyValue: Boolean,
): Pair<String?, AirportAssignmentEvidence?> {
    if (savedValue == null) return value to evidence
    if (value == null) {
        val missing = evidence?.missingAt ?: return savedValue to savedEvidence
        val sameOrLiveSource = evidence.source?.isOperational == true || evidence.source == savedEvidence?.source
        if (!sameOrLiveSource || missing < (savedEvidence?.confirmedAt ?: 0L)) return savedValue to savedEvidence
        val previous = savedEvidence ?: AirportAssignmentEvidence()
        return savedValue to previous.copy(missingAt = maxOf(previous.missingAt ?: missing, missing))
    }

    val incomingIsSchedule = evidence?.source == AirportAssignmentSource.YANDEX
    val previousIsOperational = savedEvidence?.source?.isOperational == true
    if (incomingIsSchedule && (previousIsOperational || savedEvidence?.source == null && protectLegacyValue)) {
        return savedValue to savedEvidence
    }
    if (savedEvidence?.source == AirportAssignmentSource.YANDEX && evidence?.source?.isOperational == true) return value to evidence

    val incomingTime = evidence?.confirmedAt
    val savedTime = savedEvidence?.confirmedAt
    if (incomingTime == null && evidence == null && savedEvidence != null) return savedValue to savedEvidence
    if (incomingTime != null && savedTime != null) {
        val latestSaved = maxOf(savedTime, savedEvidence.missingAt ?: 0L)
        if (incomingTime < latestSaved) return savedValue to savedEvidence
    }
    return value to evidence
}
