package com.skyguard.flight.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skyguard.flight.BarcodeCodec
import com.skyguard.flight.BarcodeDisplayFormat
import com.skyguard.flight.R
import com.skyguard.flight.TravelWalletItem
import com.skyguard.flight.TravelWalletKind
import com.skyguard.flight.TravelWalletStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun TravelWalletKind.icon(): ImageVector = when (this) {
    TravelWalletKind.LOYALTY -> Icons.Outlined.CardMembership
    TravelWalletKind.TRANSIT -> Icons.Outlined.Train
    TravelWalletKind.INSURANCE -> Icons.Outlined.HealthAndSafety
    TravelWalletKind.STAY -> Icons.Outlined.Hotel
    TravelWalletKind.ENTRY_DOC -> Icons.Outlined.QrCode2
    TravelWalletKind.ESIM -> Icons.Outlined.SimCard
}

private fun TravelWalletKind.tint(): Color = when (this) {
    TravelWalletKind.LOYALTY -> Color(0xFF1D4ED8)
    TravelWalletKind.TRANSIT -> Color(0xFF0F766E)
    TravelWalletKind.INSURANCE -> Color(0xFFB91C1C)
    TravelWalletKind.STAY -> Color(0xFF6D28D9)
    TravelWalletKind.ENTRY_DOC -> Color(0xFF0369A1)
    TravelWalletKind.ESIM -> Color(0xFF334155)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TravelWalletSection() {
    val context = LocalContext.current
    var items by remember { mutableStateOf(TravelWalletStore.load(context)) }
    var filterKind by remember { mutableStateOf<TravelWalletKind?>(null) }
    var addSheetOpen by remember { mutableStateOf(false) }
    var addInitialKind by remember { mutableStateOf(TravelWalletKind.LOYALTY) }
    var editingItem by remember { mutableStateOf<TravelWalletItem?>(null) }
    var viewingItem by remember { mutableStateOf<TravelWalletItem?>(null) }

    val shown = remember(items, filterKind) {
        if (filterKind == null) items else items.filter { it.kind == filterKind }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.tw_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.tw_section_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = {
                    addInitialKind = filterKind ?: TravelWalletKind.LOYALTY
                    addSheetOpen = true
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.tw_add_btn), maxLines = 1)
            }
        }

        // Category filter chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = filterKind == null,
                onClick = { filterKind = null },
                label = { Text(stringResource(R.string.ui_airports_all)) },
                shape = MaterialTheme.shapes.small,
            )
            TravelWalletKind.entries.forEach { kind ->
                val count = items.count { it.kind == kind }
                FilterChip(
                    selected = filterKind == kind,
                    onClick = { filterKind = if (filterKind == kind) null else kind },
                    leadingIcon = { Icon(kind.icon(), null, Modifier.size(16.dp)) },
                    label = {
                        val base = stringResource(kind.labelRes)
                        Text(if (count > 0) "$base · $count" else base, maxLines = 1)
                    },
                    shape = MaterialTheme.shapes.small,
                )
            }
        }

        if (shown.isEmpty()) {
            Surface(
                shape = androidx.compose.material3.MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    addInitialKind = filterKind ?: TravelWalletKind.LOYALTY
                    addSheetOpen = true
                },
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        (filterKind ?: TravelWalletKind.LOYALTY).icon(),
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.tw_empty_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource((filterKind ?: TravelWalletKind.LOYALTY).hintRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.forEach { item ->
                    TravelWalletCardRow(item = item, onClick = { viewingItem = item })
                }
            }
        }
    }

    if (addSheetOpen || editingItem != null) {
        TravelWalletAddSheet(
            initialKind = editingItem?.kind ?: addInitialKind,
            existing = editingItem,
            onDismiss = {
                addSheetOpen = false
                editingItem = null
            },
            onSave = { newItem ->
                items = TravelWalletStore.save(context, newItem)
                addSheetOpen = false
                editingItem = null
            },
        )
    }

    viewingItem?.let { item ->
        TravelWalletDetailDialog(
            item = item,
            onDismiss = { viewingItem = null },
            onEdit = {
                editingItem = item
                viewingItem = null
            },
            onDelete = {
                items = TravelWalletStore.delete(context, item.id)
                viewingItem = null
            },
            onCall = item.phone?.let { rawPhone ->
                {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${rawPhone.filter { it.isDigit() || it == '+' }}")))
                    }
                }
            },
        )
    }
}

@Composable
private fun TravelWalletCardRow(item: TravelWalletItem, onClick: () -> Unit) {
    val accent = item.kind.tint()
    Surface(
        onClick = onClick,
        shape = androidx.compose.material3.MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(accent.copy(alpha = 0.16f), androidx.compose.material3.MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) {
                Icon(item.kind.icon(), null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    item.subtitle,
                    item.code,
                    item.validUntil,
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!item.qrPayload.isNullOrBlank()) {
                Icon(
                    Icons.Outlined.QrCode2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            } else if (!item.phone.isNullOrBlank()) {
                Icon(
                    Icons.Outlined.Call,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TravelWalletAddSheet(
    initialKind: TravelWalletKind,
    existing: TravelWalletItem? = null,
    onDismiss: () -> Unit,
    onSave: (TravelWalletItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember(existing?.id, initialKind) { mutableStateOf(existing?.kind ?: initialKind) }
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var subtitle by remember(existing?.id) { mutableStateOf(existing?.subtitle.orEmpty()) }
    var code by remember(existing?.id) { mutableStateOf(existing?.code.orEmpty()) }
    var validUntil by remember(existing?.id) { mutableStateOf(existing?.validUntil.orEmpty()) }
    var phone by remember(existing?.id) { mutableStateOf(existing?.phone.orEmpty()) }
    var qrPayload by remember(existing?.id) { mutableStateOf(existing?.qrPayload.orEmpty()) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var scanStatus by remember { mutableStateOf<String?>(null) }

    val qrPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scanStatus = context.getString(R.string.ui_loading)
        scope.launch {
            val res = runCatching { BarcodeCodec.decodeDocument(context, uri) }.getOrNull()
            val first = res?.codes?.firstOrNull()?.rawValue
            if (!first.isNullOrBlank()) {
                qrPayload = first
                if (code.isBlank()) code = first.take(32)
                scanStatus = context.getString(R.string.tw_qr_loaded)
            } else {
                scanStatus = context.getString(R.string.ui_code_not_found)
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(if (existing == null) R.string.tw_add_title else R.string.tw_edit_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TravelWalletKind.entries.forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        leadingIcon = { Icon(k.icon(), null, Modifier.size(16.dp)) },
                        label = { Text(stringResource(k.labelRes), maxLines = 1) },
                        shape = MaterialTheme.shapes.small,
                    )
                }
            }
            Text(
                stringResource(kind.hintRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (kind == TravelWalletKind.ENTRY_DOC || kind == TravelWalletKind.INSURANCE) {
                Text(
                    stringResource(R.string.tw_privacy_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.tw_field_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = subtitle,
                onValueChange = { subtitle = it },
                label = { Text(stringResource(R.string.tw_field_subtitle)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text(stringResource(R.string.tw_field_code)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = validUntil,
                onValueChange = { validUntil = it },
                label = { Text(stringResource(R.string.tw_field_valid)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (kind == TravelWalletKind.INSURANCE || kind == TravelWalletKind.STAY) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.tw_field_phone)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = qrPayload,
                onValueChange = { qrPayload = it },
                label = { Text(stringResource(R.string.tw_field_qr)) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { qrPicker.launch(arrayOf("image/*", "application/pdf")) }) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = stringResource(R.string.tw_scan_qr_file))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            scanStatus?.let { msg ->
                Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.tw_field_notes)) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.ui_cancel))
                }
                Button(
                    onClick = {
                        onSave(
                            TravelWalletItem(
                                id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                                kind = kind,
                                title = title,
                                subtitle = subtitle,
                                code = code,
                                validUntil = validUntil,
                                phone = phone,
                                qrPayload = qrPayload,
                                notes = notes,
                                addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                            ),
                        )
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.ui_save))
                }
            }
        }
    }
}

@Composable
private fun TravelWalletDetailDialog(
    item: TravelWalletItem,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCall: (() -> Unit)?,
) {
    val qrBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, item.qrPayload) {
        value = withContext(Dispatchers.Default) {
            item.qrPayload?.takeIf(String::isNotBlank)?.let {
                BarcodeCodec.renderBarcodeBitmap(it, BarcodeDisplayFormat.QR)?.asImageBitmap()
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(item.kind.icon(), null, tint = item.kind.tint()) },
        title = { Text(item.title) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(item.kind.labelRes), style = MaterialTheme.typography.labelMedium, color = item.kind.tint())
                item.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                item.code?.let { KeyValueRow(stringResource(R.string.tw_field_code), it) }
                item.validUntil?.let { KeyValueRow(stringResource(R.string.tw_field_valid), it) }
                item.phone?.let { KeyValueRow(stringResource(R.string.tw_field_phone), it) }
                item.notes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                qrBitmap?.let { bmp ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Color.White, androidx.compose.material3.MaterialTheme.shapes.small)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bmp,
                            contentDescription = stringResource(R.string.ui_qr_code),
                            modifier = Modifier.size(180.dp),
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                        )
                    }
                }
                if (onCall != null) {
                    Button(onClick = onCall, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Outlined.Call, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tw_call_assistance))
                    }
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.ui_delete))
                }
                TextButton(onClick = onEdit, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.tw_edit_btn))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) }
        },
    )
}
