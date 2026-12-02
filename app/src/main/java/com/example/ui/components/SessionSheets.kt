package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.repository.WfoRepository
import com.example.ui.theme.AppTheme
import com.example.ui.theme.SurfaceGroupShape
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun formatMillisClock12(millis: Long): String {
    return SimpleDateFormat("h:mm a", Locale.US).format(Date(millis)).lowercase(Locale.US)
}

private fun formatTime24Clock12(time24: String): String {
    return try {
        val parsed = SimpleDateFormat("HH:mm", Locale.US).parse(time24) ?: return time24
        SimpleDateFormat("h:mm a", Locale.US).format(parsed).lowercase(Locale.US)
    } catch (_: Exception) {
        time24
    }
}

private fun formatDayShort(millis: Long): String {
    return SimpleDateFormat("EEE d MMM", Locale.US).format(Date(millis))
}

private fun formatHoursLabel(hours: Double): String {
    val num = if (hours % 1.0 == 0.0) {
        hours.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", hours)
    }
    val unit = if (hours == 1.0) "hour" else "hours"
    return "$num $unit"
}

private fun buildMillisOnCalendarDay(referenceDayMillis: Long, hhMm: String): Long? {
    val parts = hhMm.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return Calendar.getInstance().apply {
        timeInMillis = referenceDayMillis
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun endOfDayMillis(referenceDayMillis: Long): Long {
    return Calendar.getInstance().apply {
        timeInMillis = referenceDayMillis
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun validateStaleEndMillis(
    startMillis: Long,
    endMillis: Long,
    nowMillis: Long = System.currentTimeMillis()
): String? {
    return when {
        endMillis <= startMillis -> "Punch-out time must be after start time."
        endMillis > nowMillis -> "Punch-out time cannot be in the future."
        !WfoRepository.isSameCalendarDay(startMillis, endMillis) -> "Punch-out time must be on the same day. Choose a custom time."
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaleSessionBottomSheet(
    startMillis: Long,
    minHours: Double,
    departureReminderHours: Double,
    hasExistingLogForDate: Boolean,
    onSavePunchOut: (endMillis: Long) -> Unit,
    onDiscardSession: () -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val dayTitle = remember(startMillis) { formatDayShort(startMillis) }
    val startTimeFormatted = remember(startMillis) { formatMillisClock12(startMillis) }

    val targetEndMillis = remember(startMillis, minHours) {
        startMillis + (minHours * 3600 * 1000L).toLong()
    }
    val departureEndMillis = remember(startMillis, departureReminderHours) {
        startMillis + (departureReminderHours * 3600 * 1000L).toLong()
    }

    var selectedOption by remember(startMillis) { mutableIntStateOf(0) }
    var customTime24 by remember(startMillis) { mutableStateOf("") }
    var errorMsg by remember(startMillis) { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember(startMillis) { mutableStateOf(false) }

    fun openCustomPicker() {
        val nowMillis = System.currentTimeMillis()
        val maxAllowed = minOf(endOfDayMillis(startMillis), nowMillis)
        val clampedDefault = targetEndMillis.coerceIn(startMillis + 60_000L, maxOf(startMillis + 60_000L, maxAllowed))
        val initialPickerTime = customTime24.ifBlank {
            SimpleDateFormat("HH:mm", Locale.US).format(Date(clampedDefault))
        }
        showNativeTimePicker(context, initialPickerTime) { picked ->
            customTime24 = picked
            val pickedMillis = buildMillisOnCalendarDay(startMillis, picked)
            errorMsg = if (pickedMillis == null) {
                "Choose a valid punch-out time."
            } else {
                validateStaleEndMillis(startMillis, pickedMillis)
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            shape = SurfaceGroupShape,
            containerColor = AppTheme.colors.sheet,
            title = {
                Text(
                    text = "Discard this session?",
                    style = MaterialTheme.typography.titleMedium,
                    color = AppTheme.colors.ink,
                    fontWeight = FontWeight.Medium
                )
            },
            text = {
                Text(
                    text = "This clears the session from $dayTitle without saving an attendance entry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppTheme.colors.muted
                )
            },
            confirmButton = {
                WfoTextButton(
                    text = "Discard",
                    isDanger = true,
                    onClick = {
                        showDiscardConfirm = false
                        onDiscardSession()
                    },
                    modifier = Modifier.testTag("stale_discard_confirm_button")
                )
            },
            dismissButton = {
                WfoTextButton(
                    text = "Cancel",
                    onClick = { showDiscardConfirm = false },
                    modifier = Modifier.testTag("stale_discard_cancel_button")
                )
            }
        )
    }

    WfoBottomSheet(
        onDismissRequest = onDismissRequest,
        title = "You didn't punch out on $dayTitle"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Started at $startTimeFormatted. Choose when you left.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppTheme.colors.ink
            )

            if (hasExistingLogForDate) {
                Text(
                    text = "This replaces the existing entry for that day.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppTheme.colors.muted
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StaleSessionRadioRow(
                    label = "At target hours, ${formatMillisClock12(targetEndMillis)}",
                    selected = selectedOption == 0,
                    onClick = {
                        selectedOption = 0
                        errorMsg = null
                    },
                    modifier = Modifier.testTag("stale_option_target")
                )

                StaleSessionRadioRow(
                    label = "After ${formatHoursLabel(departureReminderHours)}, ${formatMillisClock12(departureEndMillis)}",
                    selected = selectedOption == 1,
                    onClick = {
                        selectedOption = 1
                        errorMsg = null
                    },
                    modifier = Modifier.testTag("stale_option_departure")
                )

                val customLabel = if (customTime24.isNotBlank()) {
                    "Custom time, ${formatTime24Clock12(customTime24)}"
                } else {
                    "Custom time"
                }
                StaleSessionRadioRow(
                    label = customLabel,
                    selected = selectedOption == 2,
                    onClick = {
                        selectedOption = 2
                        openCustomPicker()
                    },
                    modifier = Modifier.testTag("stale_option_custom")
                )
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppTheme.colors.danger
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WfoPrimaryButton(
                    text = "Save punch-out",
                    onClick = {
                        val chosenMillis = when (selectedOption) {
                            0 -> targetEndMillis
                            1 -> departureEndMillis
                            else -> {
                                if (customTime24.isBlank()) {
                                    openCustomPicker()
                                    return@WfoPrimaryButton
                                }
                                buildMillisOnCalendarDay(startMillis, customTime24)
                            }
                        }
                        if (chosenMillis == null) {
                            errorMsg = "Choose a valid punch-out time."
                            return@WfoPrimaryButton
                        }
                        val validationError = validateStaleEndMillis(startMillis, chosenMillis)
                        if (validationError != null) {
                            errorMsg = validationError
                            return@WfoPrimaryButton
                        }
                        onSavePunchOut(chosenMillis)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stale_save_punch_out_button")
                )

                WfoTextButton(
                    text = "Discard this session",
                    isDanger = true,
                    onClick = { showDiscardConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stale_discard_session_button")
                )
            }
        }
    }
}

@Composable
private fun StaleSessionRadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = AppTheme.colors.presentDeep,
                unselectedColor = AppTheme.colors.muted
            )
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = AppTheme.colors.ink,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditActiveStartBottomSheet(
    currentStartMillis: Long,
    onSaveStartMillis: (Long) -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    var selectedTime24 by remember(currentStartMillis) {
        mutableStateOf(SimpleDateFormat("HH:mm", Locale.US).format(Date(currentStartMillis)))
    }
    var errorMsg by remember(currentStartMillis) { mutableStateOf<String?>(null) }

    fun parseTodayMillis(hhMm: String): Long? {
        return buildMillisOnCalendarDay(System.currentTimeMillis(), hhMm)
    }

    WfoBottomSheet(
        onDismissRequest = onDismissRequest,
        title = "Edit start time"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Change when your current session started today.",
                style = MaterialTheme.typography.bodyMedium,
                color = AppTheme.colors.muted
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AppTheme.colors.sheet,
                border = BorderStroke(
                    1.dp,
                    if (errorMsg != null) AppTheme.colors.danger else AppTheme.colors.rule
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable {
                        showNativeTimePicker(context, selectedTime24) { picked ->
                            selectedTime24 = picked
                            val nowMillis = System.currentTimeMillis()
                            val pickedMillis = parseTodayMillis(picked)
                            errorMsg = when {
                                pickedMillis == null -> "Choose a valid start time."
                                pickedMillis > nowMillis -> "Start time cannot be in the future."
                                !WfoRepository.isSameCalendarDay(pickedMillis, nowMillis) -> "Start time must be today."
                                else -> null
                            }
                        }
                    }
                    .testTag("edit_active_start_picker_field")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = AppTheme.colors.muted,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = formatTime24Clock12(selectedTime24),
                        style = MaterialTheme.typography.bodyLarge,
                        color = AppTheme.colors.ink,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppTheme.colors.danger
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WfoPrimaryButton(
                    text = "Save",
                    onClick = {
                        val nowMillis = System.currentTimeMillis()
                        val pickedMillis = parseTodayMillis(selectedTime24)
                        when {
                            pickedMillis == null -> {
                                errorMsg = "Choose a valid start time."
                            }
                            pickedMillis > nowMillis -> {
                                errorMsg = "Start time cannot be in the future."
                            }
                            !WfoRepository.isSameCalendarDay(pickedMillis, nowMillis) -> {
                                errorMsg = "Start time must be today."
                            }
                            else -> {
                                onSaveStartMillis(pickedMillis)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_active_start_save_button")
                )

                WfoTextButton(
                    text = "Cancel",
                    onClick = onDismissRequest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_active_start_cancel_button")
                )
            }
        }
    }
}
