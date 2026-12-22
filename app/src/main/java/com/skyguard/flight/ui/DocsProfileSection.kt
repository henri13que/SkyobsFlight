package com.skyguard.flight.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.DocsProfile
import com.skyguard.flight.DocsProfileStore
import com.skyguard.flight.IATA_TIMATIC_URL
import com.skyguard.flight.RuPassportType

private val visaOptions = listOf(
    "SCHENGEN" to "Шенген",
    "US" to "США",
    "GB" to "GB",
    "CA" to "Канада",
    "JP" to "Япония",
    "AU" to "AU",
    "NZ" to "NZ",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocsProfileSection() {
    val context = LocalContext.current
    val saved by DocsProfileStore.observe(context).collectAsState()
    var open by remember { mutableStateOf(false) }
    var citizenshipsText by remember(saved) { mutableStateOf(saved.citizenships.joinToString(", ")) }
    var expiryText by remember(saved) { mutableStateOf(saved.expiryMonth) }
    var ruType by remember(saved) { mutableStateOf(saved.ruPassportType) }
    var visas by remember(saved) { mutableStateOf(saved.visas) }
    var feedback by remember { mutableStateOf<String?>(null) }

    val typeShort = when (saved.ruPassportType) {
        RuPassportType.BIOMETRIC -> "10 л. био"
        RuPassportType.NON_BIOMETRIC -> "5 л. небио"
        RuPassportType.UNKNOWN -> "тип не указан"
    }
    val summary = saved.citizenships.joinToString("/") +
        (if ("RU" in saved.citizenships) " · $typeShort" else "") +
        (if (saved.visas.isNotEmpty()) " · визы: ${saved.visas.joinToString(", ")}" else "")

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroFold("Мои документы и визы", open, summary) { open = !open }
            if (open) {
                Text(
                    "Хранится только локально (без ФИО и номера паспорта). Правило РФ: «лучше перебдеть».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = citizenshipsText,
                    onValueChange = { citizenshipsText = it },
                    label = { Text("Гражданства (ISO2, напр. RU, RS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Тип паспорта РФ", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        RuPassportType.UNKNOWN to "Не указано",
                        RuPassportType.BIOMETRIC to "10 л. био",
                        RuPassportType.NON_BIOMETRIC to "5 л. небио",
                    ).forEach { (type, lbl) ->
                        FilterChip(
                            selected = ruType == type,
                            onClick = { ruType = type },
                            label = { Text(lbl, fontSize = 12.sp) },
                        )
                    }
                }
                OutlinedTextField(
                    value = expiryText,
                    onValueChange = { expiryText = it },
                    label = { Text("Окончание паспорта (ГГГГ-ММ)") },
                    placeholder = { Text("2030-05") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Действующие визы / ВНЖ", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    visaOptions.forEach { (code, label) ->
                        val active = code in visas
                        FilterChip(
                            selected = active,
                            onClick = { visas = if (active) visas - code else visas + code },
                            label = { Text(label, fontSize = 12.sp) },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = {
                        val cits = citizenshipsText.split(Regex("[\\s,;]+")).filter(String::isNotBlank).toSet()
                        DocsProfileStore.save(
                            context,
                            DocsProfile(
                                citizenships = cits,
                                ruPassportType = ruType,
                                expiryMonth = expiryText.trim(),
                                visas = visas,
                            ),
                        )
                        feedback = "Сохранено локально"
                    }) { Text("Сохранить") }
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(IATA_TIMATIC_URL)))
                        }
                    }) { Text("IATA Timatic ↗") }
                }
                feedback?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}
