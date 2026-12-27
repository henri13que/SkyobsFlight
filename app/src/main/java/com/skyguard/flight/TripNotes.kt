package com.skyguard.flight

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ChecklistEntry(
    val id: String,
    val text: String,
    val done: Boolean,
)

internal object TripNotesStore {
    private const val PREFS = "skyobs_trip_notes_v1"
    private const val KEY_NOTE = "note"
    private const val KEY_ITEMS = "checklist"

    fun loadNote(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NOTE, "").orEmpty()

    fun saveNote(context: Context, note: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_NOTE, note).apply()
    }

    fun loadChecklist(context: Context): List<ChecklistEntry> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]").orEmpty()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val text = o.optString("text").ifBlank { return@mapNotNull null }
            ChecklistEntry(
                id = o.optString("id").ifBlank { "cl-" + idx },
                text = text,
                done = o.optBoolean("done", false),
            )
        }
    }.getOrDefault(emptyList())

    fun saveChecklist(context: Context, items: List<ChecklistEntry>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("done", item.done),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }
}

/** Локальные заметки к поездке и чек-лист вещей (хранятся только на устройстве). */
@Composable
internal fun TripNotesSection() {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf(TripNotesStore.loadNote(context)) }
    var items by remember { mutableStateOf(TripNotesStore.loadChecklist(context)) }
    var draft by rememberSaveable { mutableStateOf("") }

    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Заметки и чек-лист вещей", "Trip notes & packing list"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val doneCount = items.count { it.done }
                    Text(
                        if (items.isNotEmpty()) tr("Собрано: $doneCount из ${items.size}", "Packed: $doneCount of ${items.size}")
                        else tr("Трансфер, отель, паспорт, зарядка — хранятся локально.", "Transfer, hotel, passport, charger — stored locally."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (expanded) {
                OutlinedTextField(
                    value = note,
                    onValueChange = {
                        note = it.take(2000)
                        TripNotesStore.saveNote(context, note)
                    },
                    label = { Text(tr("Заметки о поездке", "Trip notes")) },
                    placeholder = { Text(tr("Встреча у выхода B, адрес отеля…", "Meeting at exit B, hotel address…")) },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(100) },
                        label = { Text(tr("Добавить пункт", "Add item")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            val clean = draft.trim()
                            if (clean.isNotEmpty()) {
                                val next = items + ChecklistEntry("cl-" + UUID.randomUUID().toString().take(8), clean, false)
                                TripNotesStore.saveChecklist(context, next)
                                items = next
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank(),
                        shape = RoundedCornerShape(0.dp),
                    ) { Icon(Icons.Default.Add, tr("Добавить", "Add")) }
                }
                items.forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val next = items.map { if (it.id == entry.id) it.copy(done = !it.done) else it }
                            TripNotesStore.saveChecklist(context, next)
                            items = next
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = entry.done,
                            onCheckedChange = { checked ->
                                val next = items.map { if (it.id == entry.id) it.copy(done = checked) else it }
                                TripNotesStore.saveChecklist(context, next)
                                items = next
                            },
                        )
                        Text(
                            entry.text,
                            Modifier.weight(1f),
                            textDecoration = if (entry.done) TextDecoration.LineThrough else TextDecoration.None,
                            color = if (entry.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(onClick = {
                            val next = items.filterNot { it.id == entry.id }
                            TripNotesStore.saveChecklist(context, next)
                            items = next
                        }) { Icon(Icons.Default.Delete, tr("Удалить", "Delete")) }
                    }
                }
            }
        }
    }
}
