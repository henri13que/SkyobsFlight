package com.skyguard.flight

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal enum class AddSource(val title: Int, val icon: ImageVector, val detail: Int? = null) {
    BOOKING(R.string.add_booking, Icons.Outlined.ConfirmationNumber, R.string.add_booking_hint),
    NUMBER(R.string.add_number, Icons.Outlined.Flight),
    ROUTE(R.string.add_route, Icons.Outlined.Route),
    SCAN(R.string.add_scan, Icons.Outlined.QrCodeScanner),
    PDF(R.string.add_pdf, Icons.Outlined.PictureAsPdf, R.string.add_pdf_hint),
    FILE(R.string.imp_open, Icons.Outlined.FileOpen, R.string.add_file_hint),
    CALENDAR(R.string.add_calendar, Icons.Outlined.CalendarMonth, R.string.add_calendar_hint),
    MANUAL(R.string.add_manual, Icons.Outlined.Edit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddFlightSheet(close: () -> Unit, choose: (AddSource) -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Text(stringResource(R.string.add_title), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge)
            AddSource.entries.forEach { option ->
                if (option == AddSource.SCAN || option == AddSource.MANUAL)
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                ListItem(
                    modifier = Modifier.clickable { choose(option) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    leadingContent = { Icon(option.icon, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(stringResource(option.title)) },
                    supportingContent = option.detail?.let { id -> { Text(stringResource(id)) } },
                )
            }
        }
    }
}
