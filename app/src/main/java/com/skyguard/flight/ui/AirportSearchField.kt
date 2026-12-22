package com.skyguard.flight.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R
import com.skyguard.flight.displayCity
import com.skyguard.flight.displayName
import com.skyguard.flight.scheduleAirportLabel
import com.skyguard.flight.uiLocale
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.AirportEntry
import com.skyguard.flight.AviationRegistry

@Composable
internal fun airportSuggestions(input: String, codesOnly: Boolean): List<AirportEntry> {
    val revision by AviationRegistry.airportRevision.collectAsState()
    val query = input.trim()
    if (query.length < 2) return emptyList()
    return key(query, revision, codesOnly) {
        val results by produceState<List<AirportEntry>>(emptyList()) {
            delay(180)
            value = withContext(Dispatchers.Default) { AviationRegistry.searchAirports(query, codesOnly) }
        }
        results
    }
}

@Composable
fun AirportSearchField(
    selectedAirport: AirportEntry?,
    onSelect: (String) -> Unit,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val query = value.trim()
    val locale = LocalContext.current.uiLocale()
    val suggestions = airportSuggestions(if (selectedAirport == null) query else "", true)
        .filter { AviationRegistry.isValidIata(it.iata) && AviationRegistry.findAirport(it.iata)?.registryKey == it.registryKey }
        .take(6)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text(stringResource(R.string.text_airport_search_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )

        if (selectedAirport != null) {
            Text(
                scheduleAirportLabel(selectedAirport, locale).orEmpty(),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
            )
        } else {
            if (suggestions.isNotEmpty()) {
                Text(
                    stringResource(R.string.confirm_airport),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (suggestions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    suggestions.forEach { airport ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(airport.iata) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "${airport.iata} · ${airport.displayCity(locale)} · ${airport.displayName(locale)}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                fontSize = 12.sp,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }
}
