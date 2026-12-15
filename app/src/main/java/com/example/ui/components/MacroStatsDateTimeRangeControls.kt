package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class StatsTimePreset(val durationMs: Long?) {
    ALL_TIME(null),
    LAST_1H(60L * 60L * 1000L),
    LAST_24H(24L * 60L * 60L * 1000L),
    LAST_7D(7L * 24L * 60L * 60L * 1000L),
    CUSTOM(null)
}

private enum class ActiveDateTimePicker {
    NONE,
    START_DATE,
    START_TIME,
    END_DATE,
    END_TIME
}

object StatsDateTimeHelper {
    fun resolveBounds(
        preset: StatsTimePreset,
        customStartMs: Long,
        customEndMs: Long,
        referenceNowMs: Long
    ): Pair<Long?, Long?> {
        return when (preset) {
            StatsTimePreset.ALL_TIME -> null to null
            StatsTimePreset.LAST_1H,
            StatsTimePreset.LAST_24H,
            StatsTimePreset.LAST_7D -> {
                val span = preset.durationMs ?: 0L
                (referenceNowMs - span).coerceAtLeast(0L) to null
            }
            StatsTimePreset.CUSTOM -> {
                if (customStartMs <= customEndMs) customStartMs to customEndMs
                else customStartMs to customEndMs
            }
        }
    }

    fun startOfDayLocal(millis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun endOfDayLocal(millis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return cal.timeInMillis
    }

    fun localMillisToUtcDatePickerMillis(localMillis: Long): Long {
        val local = Calendar.getInstance().apply { timeInMillis = localMillis }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                local.get(Calendar.YEAR),
                local.get(Calendar.MONTH),
                local.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        return utc.timeInMillis
    }

    fun applyUtcDateToLocalMillis(
        existingLocalMillis: Long,
        utcDatePickerMillis: Long,
        isEndBoundary: Boolean
    ): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcDatePickerMillis
        }
        val local = Calendar.getInstance().apply {
            timeInMillis = existingLocalMillis
            set(Calendar.YEAR, utc.get(Calendar.YEAR))
            set(Calendar.MONTH, utc.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utc.get(Calendar.DAY_OF_MONTH))
            set(Calendar.SECOND, if (isEndBoundary) 59 else 0)
            set(Calendar.MILLISECOND, if (isEndBoundary) 999 else 0)
        }
        return local.timeInMillis
    }

    fun applyTimeToLocalMillis(
        existingLocalMillis: Long,
        hour: Int,
        minute: Int,
        isEndBoundary: Boolean
    ): Long {
        val local = Calendar.getInstance().apply {
            timeInMillis = existingLocalMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, if (isEndBoundary) 59 else 0)
            set(Calendar.MILLISECOND, if (isEndBoundary) 999 else 0)
        }
        return local.timeInMillis
    }

    fun extractHourMinute(localMillis: Long): Pair<Int, Int> {
        val local = Calendar.getInstance().apply { timeInMillis = localMillis }
        return local.get(Calendar.HOUR_OF_DAY) to local.get(Calendar.MINUTE)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroStatsDateTimeRangeControls(
    selectedPreset: StatsTimePreset,
    customStartMs: Long,
    customEndMs: Long,
    matchedCount: Int,
    totalCount: Int,
    onSelectPreset: (StatsTimePreset) -> Unit,
    onUpdateCustomStart: (Long) -> Unit,
    onUpdateCustomEnd: (Long) -> Unit,
    onSwapBounds: () -> Unit,
    onResetCustomRange: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activePicker by remember { mutableStateOf(ActiveDateTimePicker.NONE) }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val isRangeReversed = selectedPreset == StatsTimePreset.CUSTOM && customStartMs > customEndMs

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.macro_stats_range_header),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = primaryColor
            )
            Text(
                text = stringResource(R.string.macro_stats_range_summary, matchedCount, totalCount),
                fontSize = 10.sp,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Preset Date/Time Range Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedPreset == StatsTimePreset.ALL_TIME,
                onClick = { onSelectPreset(StatsTimePreset.ALL_TIME) },
                label = {
                    Text(
                        text = stringResource(R.string.macro_stats_range_all_time),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("stats_range_preset_all_time")
            )
            FilterChip(
                selected = selectedPreset == StatsTimePreset.LAST_1H,
                onClick = { onSelectPreset(StatsTimePreset.LAST_1H) },
                label = {
                    Text(
                        text = stringResource(R.string.macro_stats_range_1h),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("stats_range_preset_1h")
            )
            FilterChip(
                selected = selectedPreset == StatsTimePreset.LAST_24H,
                onClick = { onSelectPreset(StatsTimePreset.LAST_24H) },
                label = {
                    Text(
                        text = stringResource(R.string.macro_stats_range_24h),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("stats_range_preset_24h")
            )
            FilterChip(
                selected = selectedPreset == StatsTimePreset.LAST_7D,
                onClick = { onSelectPreset(StatsTimePreset.LAST_7D) },
                label = {
                    Text(
                        text = stringResource(R.string.macro_stats_range_7d),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("stats_range_preset_7d")
            )
            FilterChip(
                selected = selectedPreset == StatsTimePreset.CUSTOM,
                onClick = { onSelectPreset(StatsTimePreset.CUSTOM) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.DateRange,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                },
                label = {
                    Text(
                        text = stringResource(R.string.macro_stats_range_custom),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("stats_range_preset_custom")
            )
        }

        // Custom Date & Time Picker Controls
        AnimatedVisibility(
            visible = selectedPreset == StatsTimePreset.CUSTOM,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isRangeReversed) tertiaryColor.copy(alpha = 0.7f) else primaryColor.copy(alpha = 0.36f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stats_custom_date_time_panel")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // FROM row (Date + Time)
                    BoundaryDateTimeRow(
                        boundaryLabel = stringResource(R.string.macro_stats_range_from_label),
                        dateText = dateFormatter.format(Date(customStartMs)),
                        timeText = timeFormatter.format(Date(customStartMs)),
                        dateDesc = stringResource(R.string.macro_stats_pick_start_date_desc),
                        timeDesc = stringResource(R.string.macro_stats_pick_start_time_desc),
                        accent = primaryColor,
                        onPickDate = { activePicker = ActiveDateTimePicker.START_DATE },
                        onPickTime = { activePicker = ActiveDateTimePicker.START_TIME },
                        dateTag = "stats_start_date_button",
                        timeTag = "stats_start_time_button"
                    )

                    // TO row (Date + Time)
                    BoundaryDateTimeRow(
                        boundaryLabel = stringResource(R.string.macro_stats_range_to_label),
                        dateText = dateFormatter.format(Date(customEndMs)),
                        timeText = timeFormatter.format(Date(customEndMs)),
                        dateDesc = stringResource(R.string.macro_stats_pick_end_date_desc),
                        timeDesc = stringResource(R.string.macro_stats_pick_end_time_desc),
                        accent = secondaryColor,
                        onPickDate = { activePicker = ActiveDateTimePicker.END_DATE },
                        onPickTime = { activePicker = ActiveDateTimePicker.END_TIME },
                        dateTag = "stats_end_date_button",
                        timeTag = "stats_end_time_button"
                    )

                    if (isRangeReversed) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = tertiaryColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.macro_stats_range_invalid_notice),
                                style = MaterialTheme.typography.labelSmall,
                                color = tertiaryColor
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRangeReversed) {
                            OutlinedButton(
                                onClick = onSwapBounds,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("stats_range_swap_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.macro_stats_range_swap_btn))
                            }
                        }

                        OutlinedButton(
                            onClick = onResetCustomRange,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("stats_range_reset_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.macro_stats_range_reset_btn))
                        }
                    }
                }
            }
        }
    }

    // Native Material 3 Date & Time Pickers
    when (activePicker) {
        ActiveDateTimePicker.START_DATE -> {
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = StatsDateTimeHelper.localMillisToUtcDatePickerMillis(customStartMs)
            )
            DatePickerDialog(
                onDismissRequest = { activePicker = ActiveDateTimePicker.NONE },
                confirmButton = {
                    TextButton(
                        onClick = {
                            datePickerState.selectedDateMillis?.let { pickedUtc ->
                                val nextStart = StatsDateTimeHelper.applyUtcDateToLocalMillis(
                                    existingLocalMillis = customStartMs,
                                    utcDatePickerMillis = pickedUtc,
                                    isEndBoundary = false
                                )
                                onUpdateCustomStart(nextStart)
                            }
                            activePicker = ActiveDateTimePicker.NONE
                        },
                        modifier = Modifier.testTag("stats_date_picker_confirm")
                    ) {
                        Text(stringResource(R.string.macro_stats_picker_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activePicker = ActiveDateTimePicker.NONE }) {
                        Text(stringResource(R.string.macro_stats_picker_cancel))
                    }
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }

        ActiveDateTimePicker.END_DATE -> {
            val datePickerState = rememberDatePickerState(
                initialSelectedDateMillis = StatsDateTimeHelper.localMillisToUtcDatePickerMillis(customEndMs)
            )
            DatePickerDialog(
                onDismissRequest = { activePicker = ActiveDateTimePicker.NONE },
                confirmButton = {
                    TextButton(
                        onClick = {
                            datePickerState.selectedDateMillis?.let { pickedUtc ->
                                val nextEnd = StatsDateTimeHelper.applyUtcDateToLocalMillis(
                                    existingLocalMillis = customEndMs,
                                    utcDatePickerMillis = pickedUtc,
                                    isEndBoundary = true
                                )
                                onUpdateCustomEnd(nextEnd)
                            }
                            activePicker = ActiveDateTimePicker.NONE
                        },
                        modifier = Modifier.testTag("stats_date_picker_confirm")
                    ) {
                        Text(stringResource(R.string.macro_stats_picker_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activePicker = ActiveDateTimePicker.NONE }) {
                        Text(stringResource(R.string.macro_stats_picker_cancel))
                    }
                }
            ) {
                DatePicker(state = datePickerState)
            }
        }

        ActiveDateTimePicker.START_TIME -> {
            val (initHour, initMinute) = StatsDateTimeHelper.extractHourMinute(customStartMs)
            MacroTimePickerDialog(
                title = stringResource(R.string.macro_stats_time_picker_start_title),
                initialHour = initHour,
                initialMinute = initMinute,
                onConfirm = { hour, minute ->
                    onUpdateCustomStart(
                        StatsDateTimeHelper.applyTimeToLocalMillis(
                            existingLocalMillis = customStartMs,
                            hour = hour,
                            minute = minute,
                            isEndBoundary = false
                        )
                    )
                    activePicker = ActiveDateTimePicker.NONE
                },
                onDismiss = { activePicker = ActiveDateTimePicker.NONE }
            )
        }

        ActiveDateTimePicker.END_TIME -> {
            val (initHour, initMinute) = StatsDateTimeHelper.extractHourMinute(customEndMs)
            MacroTimePickerDialog(
                title = stringResource(R.string.macro_stats_time_picker_end_title),
                initialHour = initHour,
                initialMinute = initMinute,
                onConfirm = { hour, minute ->
                    onUpdateCustomEnd(
                        StatsDateTimeHelper.applyTimeToLocalMillis(
                            existingLocalMillis = customEndMs,
                            hour = hour,
                            minute = minute,
                            isEndBoundary = true
                        )
                    )
                    activePicker = ActiveDateTimePicker.NONE
                },
                onDismiss = { activePicker = ActiveDateTimePicker.NONE }
            )
        }

        ActiveDateTimePicker.NONE -> Unit
    }
}

@Composable
private fun BoundaryDateTimeRow(
    boundaryLabel: String,
    dateText: String,
    timeText: String,
    dateDesc: String,
    timeDesc: String,
    accent: androidx.compose.ui.graphics.Color,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    dateTag: String,
    timeTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = accent.copy(alpha = 0.16f),
            modifier = Modifier.width(48.dp)
        ) {
            Text(
                text = boundaryLabel,
                fontSize = 10.sp,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accent,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }

        Surface(
            modifier = Modifier
                .weight(1.25f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onPickDate)
                .semantics { contentDescription = dateDesc }
                .testTag(dateTag),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            modifier = Modifier
                .weight(0.95f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onPickTime)
                .semantics { contentDescription = timeDesc }
                .testTag(timeTag),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccessTime,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MacroTimePickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val timeState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                TimePicker(state = timeState)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.macro_stats_picker_cancel))
                    }
                    Button(
                        onClick = { onConfirm(timeState.hour, timeState.minute) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("stats_time_picker_confirm")
                    ) {
                        Text(stringResource(R.string.macro_stats_picker_confirm))
                    }
                }
            }
        }
    }
}
