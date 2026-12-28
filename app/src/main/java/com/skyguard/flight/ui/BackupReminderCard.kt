package com.skyguard.flight.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skyguard.flight.BackupKind
import com.skyguard.flight.tr
import com.skyguard.flight.ui.theme.SkyTheme

@Composable
internal fun BackupReminderCard(missing: List<BackupKind>, onOpen: () -> Unit, onLater: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = SkyTheme.colors.card, border = BorderStroke(1.dp, SkyTheme.colors.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Сохраните резервную копию", "Save a backup"), style = MaterialTheme.typography.titleSmall)
            Text(tr("Нет свежей копии: ", "No recent backup: ") + missing.joinToString { it.title } +
                tr(". При смене телефона без копии эти данные пропадут.", ". Without a backup they will be lost when you change phones."),
                style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOpen, shape = MaterialTheme.shapes.small) { Text(tr("Сохранить", "Save")) }
                TextButton(onClick = onLater, shape = MaterialTheme.shapes.small) { Text(tr("Напомнить позже", "Remind me later")) }
            }
        }
    }
}
