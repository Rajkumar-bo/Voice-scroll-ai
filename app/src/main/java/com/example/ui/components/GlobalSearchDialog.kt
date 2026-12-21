package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.search.GlobalAppSearchEngine
import com.example.ui.search.GlobalSearchItem
import com.example.ui.search.GlobalSearchSnapshot
import com.example.ui.search.SearchActionTarget
import com.example.ui.search.SearchCategory
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlobalSearchDialog(
    snapshot: GlobalSearchSnapshot,
    onSelectTarget: (SearchActionTarget) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(SearchCategory.ALL) }
    val focusRequester = remember { FocusRequester() }

    val fullIndex = remember(snapshot) { GlobalAppSearchEngine.buildIndex(snapshot) }
    val categoryCounts = remember(fullIndex, query) {
        GlobalAppSearchEngine.countByCategory(fullIndex, query)
    }
    val results = remember(fullIndex, query, selectedCategory) {
        GlobalAppSearchEngine.search(
            query = query,
            categoryFilter = selectedCategory,
            index = fullIndex,
            limit = 80
        )
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
                .testTag("global_search_dialog")
        ) {
            CyberGrid3DBackground(isServerLive = snapshot.isServerRunning)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
            ) {
                // Header + Search Input Bar
                Surface(
                    color = glassChromeContainerColor(),
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Emoji3DAnimated(
                                emoji = "🔎",
                                size = 28.dp,
                                fontSize = 14.sp,
                                accentColor = MaterialTheme.colorScheme.primary
                            )
                            Text3DAnimated(
                                text = stringResource(R.string.global_search_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                depthColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = "${results.size} found",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .press3D()
                                    .testTag("global_search_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.global_search_close_desc)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("global_search_input"),
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.global_search_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            trailingIcon = {
                                AnimatedVisibility(
                                    visible = query.isNotEmpty(),
                                    enter = fadeIn(),
                                    exit = fadeOut()
                                ) {
                                    IconButton(
                                        onClick = { query = "" },
                                        modifier = Modifier.testTag("global_search_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.global_search_clear_desc)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    results.firstOrNull()?.let { first ->
                                        onSelectTarget(first.target)
                                        onDismiss()
                                    }
                                }
                            )
                        )

                        // Category Filter Chips
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(SearchCategory.entries) { cat ->
                                val count = categoryCounts[cat] ?: 0
                                val isSelected = selectedCategory == cat
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedCategory = cat },
                                    modifier = Modifier.testTag("global_search_chip_${cat.name.lowercase()}"),
                                    label = {
                                        Text(
                                            text = "${cat.emoji} ${cat.label} ($count)",
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Body Results List
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("global_search_results_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (query.isBlank() && selectedCategory == SearchCategory.ALL) {
                        item(key = "quick_suggestions") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.global_search_quick_suggestions),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlobalAppSearchEngine.quickSuggestions.forEach { term ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = glassInnerPanelColor(),
                                            border = glassBorderStroke(),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { query = term }
                                                .testTag("global_search_suggestion_$term")
                                        ) {
                                            Text(
                                                text = term,
                                                fontFamily = MonoFontFamily,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (results.isEmpty()) {
                        item(key = "empty_state") {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = glassInnerPanelColor(),
                                border = glassBorderStroke(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SearchOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.global_search_empty_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.global_search_empty_tip),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (selectedCategory != SearchCategory.ALL) {
                                            OutlinedButton(
                                                onClick = { selectedCategory = SearchCategory.ALL },
                                                modifier = Modifier.press3D()
                                            ) {
                                                Text(stringResource(R.string.global_search_reset_filter))
                                            }
                                        }
                                        if (query.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    onSelectTarget(SearchActionTarget.RunPhoneSearch(query.trim()))
                                                    onDismiss()
                                                },
                                                modifier = Modifier
                                                    .press3D()
                                                    .testTag("global_search_phone_files_empty_btn")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.FolderOpen,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.global_search_phone_files_btn))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(results, key = { it.id }) { item ->
                            GlobalSearchResultRow(
                                item = item,
                                onClick = {
                                    onSelectTarget(item.target)
                                    onDismiss()
                                }
                            )
                        }

                        if (query.isNotBlank()) {
                            item(key = "search_phone_files_footer") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .press3D()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable {
                                            onSelectTarget(SearchActionTarget.RunPhoneSearch(query.trim()))
                                            onDismiss()
                                        }
                                        .testTag("global_search_phone_files_footer")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(
                                                    R.string.global_search_deep_file_title,
                                                    query.trim()
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = stringResource(R.string.global_search_deep_file_sub),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchResultRow(
    item: GlobalSearchItem,
    onClick: () -> Unit
) {
    val accent = when (item.category) {
        SearchCategory.SCREENS -> MaterialTheme.colorScheme.primary
        SearchCategory.ACTIONS -> MaterialTheme.colorScheme.secondary
        SearchCategory.TOOLS -> MaterialTheme.colorScheme.tertiary
        SearchCategory.PLAYBOOKS -> Color(0xFF10B981)
        SearchCategory.MACROS -> Color(0xFFF59E0B)
        SearchCategory.LOGS -> if (item.isErrorEntry) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        SearchCategory.FILES -> Color(0xFF38BDF8)
        SearchCategory.SECURITY -> Color(0xFFA855F7)
        SearchCategory.TERMINAL -> if (item.isErrorEntry) MaterialTheme.colorScheme.error else Color(0xFF22D3EE)
        SearchCategory.ALL -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = glassInnerPanelColor(),
        border = glassBorderStroke(),
        modifier = Modifier
            .fillMaxWidth()
            .press3D()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("global_search_result_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Emoji3DAnimated(
                emoji = item.emoji,
                size = 36.dp,
                fontSize = 17.sp,
                accentColor = accent
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = item.badge,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (item.isErrorEntry) {
                CopyErrorIconButton(
                    title = item.title,
                    message = item.subtitle,
                    source = item.errorSource.ifBlank { "GlobalSearch" },
                    tint = MaterialTheme.colorScheme.error,
                    testTag = "global_search_copy_err_${item.id}"
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
