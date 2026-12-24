package com.skyguard.flight.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skyguard.flight.AirportGuides
import com.skyguard.flight.AirportLinkKind
import com.skyguard.flight.AirportPersonal
import com.skyguard.flight.R

@Composable
internal fun AirportGuideSection(
    iata: String,
    personal: AirportPersonal,
    onToggle: (AirportLinkKind) -> Unit,
    onSaveNote: (String) -> Unit,
) {
    val guide = AirportGuides.find(iata)
    val uriHandler = LocalUriHandler.current
    var editing by rememberSaveable(iata) { mutableStateOf(false) }
    var draft by rememberSaveable(iata) { mutableStateOf("") }
    var openFailed by rememberSaveable(iata) { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.airport_guide)) {
        guide?.links?.sortedByDescending { it.kind in personal.savedLinks }?.forEach { link ->
            val label = stringResource(when (link.kind) {
                AirportLinkKind.WEBSITE -> R.string.airport_link_official
                AirportLinkKind.TRANSPORT -> R.string.airport_link_transport
                AirportLinkKind.TERMINAL_MAP -> R.string.airport_link_map
            })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    openFailed = runCatching { uriHandler.openUri(link.url) }.isFailure
                }, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(label) }
                TextButton(onClick = { onToggle(link.kind) }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(if (link.kind in personal.savedLinks) R.string.airport_link_saved else R.string.ui_save))
                }
            }
        }
        if (guide != null) Text(stringResource(R.string.airport_link_source, uiDate(guide.checkedOn) ?: guide.checkedOn),
            style = MaterialTheme.typography.bodySmall)
        if (openFailed) Text(stringResource(R.string.airport_link_unavailable), color = MaterialTheme.colorScheme.error)
        if (personal.note.isNotBlank()) Text(personal.note)
        TextButton(onClick = { draft = personal.note; editing = true }, shape = MaterialTheme.shapes.small) {
            Text(stringResource(if (personal.note.isBlank()) R.string.airport_note else R.string.airport_edit_note))
        }
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.airport_note)) },
            text = { OutlinedTextField(draft, { draft = it.take(2000) }, minLines = 3) },
            confirmButton = { TextButton(onClick = { onSaveNote(draft); editing = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_save)) } },
            dismissButton = { TextButton(onClick = { editing = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }
}
