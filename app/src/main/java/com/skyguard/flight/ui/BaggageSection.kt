package com.skyguard.flight.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Luggage
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.skyguard.flight.BaggageItem
import com.skyguard.flight.BaggageKind
import com.skyguard.flight.BaggageStatus
import com.skyguard.flight.BaggageStore
import com.skyguard.flight.BaggageTagPhoto
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.baggageRulesFor
import com.skyguard.flight.formatBaggageAllowance
import com.skyguard.flight.parseBagTag
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.uiLocale
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BaggageSection(
    pass: BoardingPass,
    trackedFlight: TrackedFlight?,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val english = context.uiLocale().language == "en"

    var expanded by remember(pass.id) { mutableStateOf(false) }
    var items by remember(pass.id) { mutableStateOf(BaggageStore.loadForPass(context, pass.id)) }
    var editing by remember(pass.id) { mutableStateOf<BaggageItem?>(null) }
    var adding by remember(pass.id) { mutableStateOf(false) }
    var viewingPhotoId by remember(pass.id) { mutableStateOf<String?>(null) }
    var photoTargetId by remember(pass.id) { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = photoTargetId ?: return@rememberLauncherForActivityResult
        if (uri != null && BaggageTagPhoto.save(context, "bag_$target", uri)) {
            val found = items.firstOrNull { it.id == target }
            if (found != null) {
                BaggageStore.upsert(context, found.copy(hasPhoto = true, updatedAt = System.currentTimeMillis()))
                items = BaggageStore.loadForPass(context, pass.id)
            }
        }
        photoTargetId = null
    }

    val totalWeight = remember(items) { BaggageStore.totalWeightKg(items) }
    val summary = remember(items, totalWeight, english) {
        if (items.isEmpty()) null
        else listOfNotNull(
            context.getString(R.string.bag_summary_count, items.size),
            totalWeight.takeIf { it > 0.0 }?.let {
                context.getString(R.string.bag_summary_weight, String.format(Locale.US, "%.1f", it))
            },
        ).joinToString(" · ")
    }

    MetroFold(stringResource(R.string.bag_section_title), expanded, summary) { expanded = !expanded }
    if (expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val allowance = formatBaggageAllowance(pass.baggageInfo, english)
            Text(
                stringResource(R.string.bag_allowance_line, allowance),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            trackedFlight?.arrival?.baggageBelt?.takeIf(String::isNotBlank)?.let { belt ->
                Text(
                    stringResource(R.string.bag_carousel_hint, belt),
                    style = MaterialTheme.typography.bodySmall,
                    color = SkyTheme.colors.good,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            val rulesUrl = (pass.flightNumber ?: trackedFlight?.flightNumber)?.let(::baggageRulesFor)
            if (rulesUrl != null) {
                TextButton(onClick = { runCatching { uriHandler.openUri(rulesUrl) } }, shape = MaterialTheme.shapes.small) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(
                            R.string.trip_baggage_rules,
                            (pass.flightNumber ?: trackedFlight?.flightNumber.orEmpty()).take(2).uppercase(),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.bag_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEach { item ->
                    BaggageItemCard(
                        item = item,
                        onCycleStatus = {
                            BaggageStore.upsert(
                                context,
                                item.copy(status = item.status.next(), updatedAt = System.currentTimeMillis()),
                            )
                            items = BaggageStore.loadForPass(context, pass.id)
                        },
                        onEdit = { editing = item },
                        onDelete = {
                            BaggageStore.delete(context, item.id)
                            items = BaggageStore.loadForPass(context, pass.id)
                        },
                        onAddPhoto = {
                            photoTargetId = item.id
                            photoPicker.launch("image/*")
                        },
                        onViewPhoto = { viewingPhotoId = item.id },
                    )
                }
                Text(
                    stringResource(R.string.bag_status_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FilledTonalButton(
                onClick = { adding = true },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.bag_add))
            }
        }
    }

    if (adding || editing != null) {
        BaggageEditDialog(
            passId = pass.id,
            existing = editing,
            onSave = { saved ->
                BaggageStore.upsert(context, saved)
                items = BaggageStore.loadForPass(context, pass.id)
                adding = false
                editing = null
            },
            onDismiss = {
                adding = false
                editing = null
            },
        )
    }

    viewingPhotoId?.let { bagId ->
        val file = BaggageTagPhoto.existing(context, "bag_$bagId")
        val bitmap = remember(bagId, file?.lastModified()) {
            file?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
        }
        Dialog(onDismissRequest = { viewingPhotoId = null }) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.trip_baggage_show_photo),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Text(stringResource(R.string.trip_baggage_photo_error))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            BaggageTagPhoto.delete(context, "bag_$bagId")
                            items.firstOrNull { it.id == bagId }?.let {
                                BaggageStore.upsert(context, it.copy(hasPhoto = false))
                                items = BaggageStore.loadForPass(context, pass.id)
                            }
                            viewingPhotoId = null
                        }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_baggage_remove_photo)) }
                        TextButton(onClick = { viewingPhotoId = null }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BaggageItemCard(
    item: BaggageItem,
    onCycleStatus: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddPhoto: () -> Unit,
    onViewPhoto: () -> Unit,
) {
    val context = LocalContext.current
    val hasPhotoFile = remember(item.id, item.hasPhoto) {
        item.hasPhoto && BaggageTagPhoto.existing(context, "bag_${item.id}") != null
    }
    val statusColor = when (item.status) {
        BaggageStatus.RECEIVED -> SkyTheme.colors.good
        BaggageStatus.DELAYED -> SkyTheme.colors.bad
        BaggageStatus.IN_TRANSIT, BaggageStatus.DROPPED -> SkyTheme.colors.warn
        BaggageStatus.AT_HOME -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val defaultTitle = stringResource(
        when (item.kind) {
            BaggageKind.CHECKED -> R.string.bag_default_checked
            BaggageKind.CABIN -> R.string.bag_default_cabin
            BaggageKind.SPECIAL -> R.string.bag_default_special
        },
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Luggage, null, Modifier.size(18.dp), tint = statusColor)
                Column(Modifier.weight(1f)) {
                    Text(item.label.ifBlank { defaultTitle }, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        listOfNotNull(
                            stringResource(item.kind.labelRes),
                            item.weightKg?.let { stringResource(R.string.bag_summary_weight, String.format(Locale.US, "%.1f", it)) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(17.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(17.dp))
                }
            }

            item.parsedTag?.let { parsed ->
                val tagText = if (parsed.airlineName != null) {
                    stringResource(R.string.bag_tag_decoded, parsed.formattedPlate, parsed.airlineName)
                } else {
                    stringResource(R.string.bag_tag_unknown_carrier, parsed.formattedPlate, parsed.airlineCode)
                }
                Text(tagText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            } ?: item.tagNumber?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }

            item.notes?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    onClick = onCycleStatus,
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.55f)),
                ) {
                    Text(
                        stringResource(item.status.labelRes),
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                if (hasPhotoFile) {
                    TextButton(onClick = onViewPhoto, shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.trip_baggage_show_photo), style = MaterialTheme.typography.labelSmall)
                    }
                } else {
                    TextButton(onClick = onAddPhoto, shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.trip_baggage_add_photo), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BaggageEditDialog(
    passId: String,
    existing: BaggageItem?,
    onSave: (BaggageItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(existing?.kind ?: BaggageKind.CHECKED) }
    var status by remember { mutableStateOf(existing?.status ?: BaggageStatus.DROPPED) }
    var label by remember { mutableStateOf(existing?.label.orEmpty()) }
    var tag by remember { mutableStateOf(existing?.tagNumber.orEmpty()) }
    var weight by remember { mutableStateOf(existing?.weightKg?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var scanning by remember { mutableStateOf(false) }

    val parsedTag = remember(tag) { parseBagTag(tag) }

    if (scanning) {
        BoardingPassScannerDialog(
            onScanned = { raw, _ ->
                tag = parseBagTag(raw)?.plate ?: raw.filter(Char::isDigit).take(10)
                scanning = false
            },
            onImportUri = { scanning = false },
            onDismiss = { scanning = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.bag_add_title else R.string.bag_edit_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BaggageKind.entries.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text(stringResource(k.labelRes), maxLines = 1) },
                            shape = MaterialTheme.shapes.small,
                        )
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BaggageStatus.entries.forEach { s ->
                        FilterChip(
                            selected = status == s,
                            onClick = { status = s },
                            label = { Text(stringResource(s.labelRes), maxLines = 1) },
                            shape = MaterialTheme.shapes.small,
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(80) },
                    label = { Text(stringResource(R.string.bag_field_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it.take(24) },
                    label = { Text(stringResource(R.string.bag_field_tag)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = { scanning = true }) {
                            Icon(Icons.Outlined.QrCodeScanner, stringResource(R.string.bag_scan_tag))
                        }
                    },
                )
                if (parsedTag != null) {
                    Text(
                        if (parsedTag.airlineName != null) stringResource(R.string.bag_tag_decoded, parsedTag.formattedPlate, parsedTag.airlineName)
                        else stringResource(R.string.bag_tag_unknown_carrier, parsedTag.formattedPlate, parsedTag.airlineCode),
                        style = MaterialTheme.typography.bodySmall,
                        color = SkyTheme.colors.good,
                    )
                } else if (tag.isNotBlank()) {
                    Text(stringResource(R.string.bag_tag_invalid), style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.warn)
                }
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it.replace(',', '.').take(8) },
                    label = { Text(stringResource(R.string.bag_field_weight)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(180) },
                    label = { Text(stringResource(R.string.bag_field_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val base = existing ?: BaggageItem(passId = passId)
                onSave(
                    base.copy(
                        kind = kind,
                        status = status,
                        label = label,
                        tagNumber = parsedTag?.plate ?: tag.trim().ifBlank { null },
                        weightKg = weight.toDoubleOrNull(),
                        notes = notes.ifBlank { null },
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.bag_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.bag_cancel)) }
        },
    )
}
