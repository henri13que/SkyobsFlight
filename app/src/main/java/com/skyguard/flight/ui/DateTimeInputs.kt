package com.skyguard.flight.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.skyguard.flight.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val ISO_DATE_STRICT = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val CLOCK_STRICT = Regex("^\\d{2}:\\d{2}$")

internal fun isoDateToDigits(raw: String): String = raw.filter(Char::isDigit).take(8)

internal fun digitsToIsoDate(digits: String): String {
    val d = digits.filter(Char::isDigit).take(8)
    return when {
        d.length > 6 -> "${d.substring(0, 4)}-${d.substring(4, 6)}-${d.substring(6)}"
        d.length > 4 -> "${d.substring(0, 4)}-${d.substring(4)}"
        else -> d
    }
}

internal fun isValidIsoDate(value: String): Boolean {
    val trimmed = value.trim()
    if (!ISO_DATE_STRICT.matches(trimmed)) return false
    val parsed = runCatching { LocalDate.parse(trimmed) }.getOrNull() ?: return false
    return parsed.year in 1950..2100
}

internal fun clockToDigits(raw: String): String = raw.filter(Char::isDigit).take(4)

internal fun digitsToClock(digits: String): String {
    val d = digits.filter(Char::isDigit).take(4)
    return if (d.length > 2) "${d.substring(0, 2)}:${d.substring(2)}" else d
}

internal fun isValidClock(value: String): Boolean {
    val trimmed = value.trim()
    if (!CLOCK_STRICT.matches(trimmed)) return false
    val hh = trimmed.substring(0, 2).toIntOrNull() ?: return false
    val mm = trimmed.substring(3, 5).toIntOrNull() ?: return false
    return hh in 0..23 && mm in 0..59
}

/** Formats 8 raw digits as YYYY-MM-DD without shifting the cursor or swapping digits. */
internal class IsoDateVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text.take(8)
        val out = buildString {
            raw.forEachIndexed { idx, ch ->
                append(ch)
                if ((idx == 3 || idx == 5) && idx < raw.lastIndex) append('-')
            }
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val c = offset.coerceIn(0, raw.length)
                return when {
                    c <= 4 -> c
                    c <= 6 -> c + 1
                    else -> c + 2
                }.coerceAtMost(out.length)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val c = offset.coerceIn(0, out.length)
                return when {
                    c <= 4 -> c
                    c <= 7 -> c - 1
                    else -> c - 2
                }.coerceIn(0, raw.length)
            }
        }
        return TransformedText(AnnotatedString(out), mapping)
    }
}

/** Formats 4 raw digits as HH:mm without shifting the cursor or swapping digits. */
internal class ClockVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text.take(4)
        val out = if (raw.length > 2) "${raw.substring(0, 2)}:${raw.substring(2)}" else raw
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                val c = offset.coerceIn(0, raw.length)
                return (if (c <= 2) c else c + 1).coerceAtMost(out.length)
            }

            override fun transformedToOriginal(offset: Int): Int {
                val c = offset.coerceIn(0, out.length)
                return (if (c <= 2) c else c - 1).coerceIn(0, raw.length)
            }
        }
        return TransformedText(AnnotatedString(out), mapping)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IsoDateField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val digits = isoDateToDigits(value)
    val invalid = digits.isNotEmpty() && (digits.length < 8 || !isValidIsoDate(digitsToIsoDate(digits)))
    var showPicker by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = digits,
        onValueChange = { raw -> onValueChange(digitsToIsoDate(isoDateToDigits(raw))) },
        label = { Text(label) },
        placeholder = { Text(tr("ГГГГ-ММ-ДД", "YYYY-MM-DD")) },
        visualTransformation = remember { IsoDateVisualTransformation() },
        isError = invalid,
        supportingText = if (invalid) {
            { Text(tr("Формат: ГГГГ-ММ-ДД", "Format: YYYY-MM-DD")) }
        } else null,
        trailingIcon = {
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Outlined.DateRange, contentDescription = tr("Выбрать дату", "Pick date"))
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier,
    )

    if (showPicker) {
        val initialMillis = runCatching {
            LocalDate.parse(digitsToIsoDate(digits)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrElse { System.currentTimeMillis() }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onValueChange(picked.toString())
                    }
                    showPicker = false
                }) { Text(tr("Готово", "Done")) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(tr("Отмена", "Cancel")) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClockTimeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val digits = clockToDigits(value)
    val invalid = digits.isNotEmpty() && (digits.length < 4 || !isValidClock(digitsToClock(digits)))
    var showPicker by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = digits,
        onValueChange = { raw -> onValueChange(digitsToClock(clockToDigits(raw))) },
        label = { Text(label) },
        placeholder = { Text(tr("ЧЧ:ММ", "HH:mm")) },
        visualTransformation = remember { ClockVisualTransformation() },
        isError = invalid,
        supportingText = if (invalid) {
            { Text(tr("От 00:00 до 23:59", "00:00 to 23:59")) }
        } else null,
        trailingIcon = {
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Outlined.Schedule, contentDescription = tr("Выбрать время", "Pick time"))
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier,
    )

    if (showPicker) {
        val currentClock = digitsToClock(digits)
        val initH = if (isValidClock(currentClock)) currentClock.substring(0, 2).toInt() else 12
        val initM = if (isValidClock(currentClock)) currentClock.substring(3, 5).toInt() else 0
        val timeState = rememberTimePickerState(initialHour = initH, initialMinute = initM, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text(label, style = MaterialTheme.typography.titleMedium) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    val h = timeState.hour.toString().padStart(2, '0')
                    val m = timeState.minute.toString().padStart(2, '0')
                    onValueChange("$h:$m")
                    showPicker = false
                }) { Text(tr("Готово", "Done")) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(tr("Отмена", "Cancel")) }
            },
        )
    }
}
