package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily

@Composable
internal fun ConsoleMonitoringToolbar(
    autoScrollEnabled: Boolean,
    isBatchSelectMode: Boolean,
    totalCount: Int,
    filteredCount: Int,
    passedCount: Int,
    errorAndBlockedCount: Int,
    trimOlderCount: Int,
    onToggleAutoScroll: () -> Unit,
    onClearFilteredBatch: () -> Unit,
    onClearPassedBatch: () -> Unit,
    onClearErrorsBatch: () -> Unit,
    onTrimOlderBatch: () -> Unit,
    onToggleBatchSelectMode: () -> Unit,
    onClearAllLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showBatchMenu by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Auto-Scroll Toggle Pill
            FilterChip(
                selected = autoScrollEnabled,
                onClick = onToggleAutoScroll,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag("playground_autoscroll_toggle"),
                leadingIcon = {
                    Icon(
                        imageVector = if (autoScrollEnabled) {
                            Icons.Rounded.VerticalAlignBottom
                        } else {
                            Icons.Rounded.PauseCircleOutline
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        text = if (autoScrollEnabled) "Auto-Scroll ON" else "Auto-Scroll OFF",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            )

            // Batch Clear Button + Dropdown Menu
            Box {
                FilledTonalButton(
                    onClick = { showBatchMenu = true },
                    enabled = totalCount > 0,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("playground_batch_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isBatchSelectMode) "Batch Clear (Select)" else "Batch Clear",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = "Open batch clear options",
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = showBatchMenu,
                    onDismissRequest = { showBatchMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("Clear Filtered Batch ($filteredCount)", fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "Delete only currently matching entries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        enabled = filteredCount > 0,
                        onClick = {
                            showBatchMenu = false
                            onClearFilteredBatch()
                        },
                        modifier = Modifier.testTag("batch_clear_filtered")
                    )

                    DropdownMenuItem(
                        text = {
                            Text("Clear Passed Logs ($passedCount)")
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        enabled = passedCount > 0,
                        onClick = {
                            showBatchMenu = false
                            onClearPassedBatch()
                        },
                        modifier = Modifier.testTag("batch_clear_passed")
                    )

                    DropdownMenuItem(
                        text = {
                            Text("Clear Errors & Blocked ($errorAndBlockedCount)")
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        enabled = errorAndBlockedCount > 0,
                        onClick = {
                            showBatchMenu = false
                            onClearErrorsBatch()
                        },
                        modifier = Modifier.testTag("batch_clear_errors")
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                if (trimOlderCount > 0) "Keep Latest 10 (Trim $trimOlderCount)"
                                else "Keep Latest 10 (Up to date)"
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        enabled = trimOlderCount > 0,
                        onClick = {
                            showBatchMenu = false
                            onTrimOlderBatch()
                        },
                        modifier = Modifier.testTag("batch_clear_trim_older")
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    DropdownMenuItem(
                        text = {
                            Text(
                                if (isBatchSelectMode) "Exit Multi-Select Mode"
                                else "Select Specific Logs to Clear..."
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.CheckBox, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            showBatchMenu = false
                            onToggleBatchSelectMode()
                        },
                        modifier = Modifier.testTag("batch_clear_select_mode")
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Clear All Logs ($totalCount)",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        enabled = totalCount > 0,
                        onClick = {
                            showBatchMenu = false
                            onClearAllLogs()
                        },
                        modifier = Modifier.testTag("batch_clear_all")
                    )
                }
            }
        }
    }
}

@Composable
internal fun BatchSelectionActionBar(
    visible: Boolean,
    selectedCount: Int,
    filteredCount: Int,
    allFilteredSelected: Boolean,
    onToggleSelectAllFiltered: () -> Unit,
    onClearSelected: () -> Unit,
    onExitSelectMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "$selectedCount selected",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    TextButton(
                        onClick = onToggleSelectAllFiltered,
                        enabled = filteredCount > 0,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("batch_select_all_button")
                    ) {
                        Text(
                            text = if (allFilteredSelected) "Deselect All" else "Select All ($filteredCount)",
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Button(
                        onClick = onClearSelected,
                        enabled = selectedCount > 0,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("batch_confirm_clear_selected")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear ($selectedCount)", fontSize = 11.5.sp)
                    }
                    IconButton(
                        onClick = onExitSelectMode,
                        modifier = Modifier.testTag("batch_exit_select_mode")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Exit batch selection mode",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun JumpToLatestPill(
    visible: Boolean,
    scrollToTop: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shadowElevation = 4.dp,
            modifier = Modifier
                .heightIn(min = 40.dp)
                .clickable(onClick = onClick)
                .testTag("playground_jump_to_latest")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (scrollToTop) Icons.Rounded.VerticalAlignTop else Icons.Rounded.VerticalAlignBottom,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Latest",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
