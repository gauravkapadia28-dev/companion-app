package com.companionapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.companionapp.core.Measurements
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun HeightField(
    heightCm: Int?,
    unit: String,
    onHeightChange: (Int?) -> Unit,
    onUnitChange: (String) -> Unit,
) {
    val feetIn = unit == Measurements.UNIT_FT_IN
    var cmDraft by remember { mutableStateOf(heightCm?.toString().orEmpty()) }
    var feetDraft by remember {
        mutableStateOf(heightCm?.let { Measurements.cmToFtIn(it).first.toString() }.orEmpty())
    }
    var inchesDraft by remember {
        mutableStateOf(heightCm?.let { Measurements.cmToFtIn(it).second.toString() }.orEmpty())
    }
    var emitted by remember { mutableStateOf(heightCm) }
    var syncedUnit by remember { mutableStateOf(unit) }

    fun cmFromFeetIn(feet: Int?, inches: Int?): Int? =
        if (feet == null && inches == null) null else Measurements.ftInToCm(feet ?: 0, inches ?: 0)

    val cmValue = cmDraft.toIntOrNull()
    val feetValue = feetDraft.toIntOrNull()
    val inchesValue = inchesDraft.toIntOrNull()
    val ftInValue = cmFromFeetIn(feetValue, inchesValue)
    val problem = (if (feetIn) ftInValue else cmValue)?.let { Measurements.validateHeightCm(it) }

    LaunchedEffect(heightCm, unit) {
        if (heightCm != emitted || unit != syncedUnit) {
            if (unit == Measurements.UNIT_FT_IN) {
                val (feet, inches) = heightCm?.let { Measurements.cmToFtIn(it) } ?: (null to null)
                feetDraft = feet?.toString().orEmpty()
                inchesDraft = inches?.toString().orEmpty()
            } else {
                cmDraft = heightCm?.toString().orEmpty()
            }
            emitted = heightCm
            syncedUnit = unit
        }
    }

    fun changeFeetIn(feet: String, inches: String) {
        feetDraft = feet.filter(Char::isDigit)
        inchesDraft = inches.filter(Char::isDigit)
        val next = cmFromFeetIn(feetDraft.toIntOrNull(), inchesDraft.toIntOrNull())
        emitted = next
        onHeightChange(next)
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        ChipGroup {
            FilterChip(
                selected = unit == Measurements.UNIT_CM,
                onClick = { onUnitChange(Measurements.UNIT_CM) },
                label = { Text("cm") },
            )
            FilterChip(
                selected = unit == Measurements.UNIT_FT_IN,
                onClick = { onUnitChange(Measurements.UNIT_FT_IN) },
                label = { Text("ft + in") },
            )
        }
        if (feetIn) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = feetDraft,
                    onValueChange = { changeFeetIn(it, inchesDraft) },
                    label = { Text("Feet") },
                    singleLine = true,
                    isError = problem != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = inchesDraft,
                    onValueChange = { changeFeetIn(feetDraft, it) },
                    label = { Text("Inches") },
                    singleLine = true,
                    isError = problem != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            OutlinedTextField(
                value = cmDraft,
                onValueChange = { input ->
                    val digits = input.filter(Char::isDigit)
                    cmDraft = digits
                    val next = digits.toIntOrNull()
                    emitted = next
                    onHeightChange(next)
                },
                label = { Text("Height (cm)") },
                singleLine = true,
                isError = problem != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        if (problem != null) {
            Text(
                problem,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = {
                cmDraft = ""
                feetDraft = ""
                inchesDraft = ""
                emitted = null
                onHeightChange(null)
            }) { Text("Clear") }
            if (heightCm != null && Measurements.isValidHeightCm(heightCm)) {
                Column(Modifier.weight(1f)) {
                    Text(Measurements.format(heightCm, unit), style = MaterialTheme.typography.bodyMedium)
                    Note(Measurements.heightBand(heightCm))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    label: String,
    value: String, // ISO YYYY-MM-DD or ""
    onChange: (String) -> Unit,
    optional: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: " + value.ifBlank { "Not set" })
        }
        if (optional && value.isNotBlank()) {
            TextButton(onClick = { onChange("") }) { Text("Clear") }
        }
    }
    if (open) {
        val initialMillis = if (value.isBlank()) null else runCatching {
            LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = state.selectedDateMillis
                    if (ms != null) {
                        onChange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }
}

private val WEEKDAY_ORDER = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
fun WeekdayChips(
    label: String,
    csvDays: String, // e.g. "Mon,Tue,Wed,Thu,Fri"
    onChange: (String) -> Unit,
) {
    val selected = csvDays.split(',')
        .map { it.trim().take(3).lowercase() }
        .mapNotNull { key -> WEEKDAY_ORDER.firstOrNull { it.lowercase() == key } }
        .toSet()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        ChipGroup {
            WEEKDAY_ORDER.forEach { day ->
                FilterChip(
                    selected = day in selected,
                    onClick = {
                        val next = if (day in selected) selected - day else selected + day
                        onChange(WEEKDAY_ORDER.filter { it in next }.joinToString(","))
                    },
                    label = { Text(day) },
                )
            }
            TextButton(onClick = { onChange("Mon,Tue,Wed,Thu,Fri") }) { Text("Weekdays") }
            TextButton(onClick = { onChange("") }) { Text("Clear") }
        }
    }
}

@Composable
fun WordRangeField(
    minWords: Int,
    maxWords: Int,
    maxBubbles: Int = 3,
    onMinChange: (Int) -> Unit,
    onMaxChange: (Int) -> Unit,
    onBubblesChange: (Int) -> Unit = {},
    showBubbles: Boolean = true,
) {
    var minDraft by remember { mutableStateOf(minWords.toString()) }
    var maxDraft by remember { mutableStateOf(maxWords.toString()) }
    var bubblesDraft by remember { mutableStateOf(maxBubbles.toString()) }
    var lastMin by remember { mutableStateOf(minWords) }
    var lastMax by remember { mutableStateOf(maxWords) }
    var lastBubbles by remember { mutableStateOf(maxBubbles) }

    LaunchedEffect(minWords) {
        if (minWords != lastMin) {
            minDraft = minWords.toString()
            lastMin = minWords
        }
    }
    LaunchedEffect(maxWords) {
        if (maxWords != lastMax) {
            maxDraft = maxWords.toString()
            lastMax = maxWords
        }
    }
    LaunchedEffect(maxBubbles) {
        if (maxBubbles != lastBubbles) {
            bubblesDraft = maxBubbles.toString()
            lastBubbles = maxBubbles
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Field("Usual words per message, fewest", minDraft, { typed ->
            val digits = typed.filter(Char::isDigit)
            minDraft = digits
            val raw = digits.toIntOrNull()
            if (raw != null) {
                val committed = raw.coerceIn(1, 60).coerceAtMost(maxWords.coerceIn(1, 60))
                lastMin = committed
                if (committed != minWords) onMinChange(committed)
            }
        })
        Field("Usual words per message, most", maxDraft, { typed ->
            val digits = typed.filter(Char::isDigit)
            maxDraft = digits
            val raw = digits.toIntOrNull()
            if (raw != null) {
                val committed = raw.coerceIn(1, 120).coerceAtLeast(minWords.coerceIn(1, 120))
                lastMax = committed
                if (committed != maxWords) onMaxChange(committed)
            }
        })
        if (showBubbles) {
            Field("Most bubbles in a row", bubblesDraft, { typed ->
                val digits = typed.filter(Char::isDigit)
                bubblesDraft = digits
                val raw = digits.toIntOrNull()
                if (raw != null) {
                    val committed = raw.coerceIn(1, 10)
                    lastBubbles = committed
                    if (committed != maxBubbles) onBubblesChange(committed)
                }
            })
        }
    }
}
