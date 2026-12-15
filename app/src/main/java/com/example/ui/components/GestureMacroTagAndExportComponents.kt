package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.service.GestureMacroJsonExporter
import com.example.ui.theme.MonoFontFamily

/**
 * Reusable custom tag category editor shared by the Gesture Macro Recorder and Interactive
 * Timeline Editor. Lets users toggle preset/library tags or add custom tags (up to 8 per macro).
 */
@Composable
fun GestureTagCategoryEditor(
    selectedTags: List<String>,
    existingLibraryTags: List<String>,
    onTagsChanged: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    var draftTag by remember { mutableStateOf("") }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    val suggestions = remember(existingLibraryTags, selectedTags) {
        val selectedLower = selectedTags.map { it.lowercase() }.toSet()
        GestureMacroCodec.sanitizeTags(existingLibraryTags + GestureMacroCodec.DEFAULT_SUGGESTED_TAGS)
            .filter { it.lowercase() !in selectedLower }
    }

    fun addDraftTags() {
        val parts = draftTag.split(",", ";")
            .map { GestureMacroCodec.sanitizeTag(it) }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return
        onTagsChanged(GestureMacroCodec.sanitizeTags(selectedTags + parts))
        draftTag = ""
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("gesture_tag_editor_section"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalOffer,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(
                        R.string.gesture_tag_section_label,
                        selectedTags.size,
                        GestureMacroCodec.MAX_TAGS_PER_MACRO
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor
                )
            }

            // Active tag pills
            if (selectedTags.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    selectedTags.forEach { tag ->
                        InputChip(
                            selected = true,
                            onClick = {
                                onTagsChanged(selectedTags.filterNot { it.equals(tag, ignoreCase = true) })
                            },
                            label = {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.gesture_tag_remove_desc, tag),
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            modifier = Modifier.testTag("selected_tag_chip_${tag.lowercase()}")
                        )
                    }
                }
            }

            // Custom tag input + Add button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftTag,
                    onValueChange = { if (it.length <= GestureMacroCodec.MAX_TAG_LENGTH + 4) draftTag = it },
                    enabled = selectedTags.size < GestureMacroCodec.MAX_TAGS_PER_MACRO,
                    label = { Text(stringResource(R.string.gesture_tag_input_label)) },
                    placeholder = { Text(stringResource(R.string.gesture_tag_input_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addDraftTags() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("gesture_custom_tag_input")
                )
                FilledTonalIconButton(
                    onClick = ::addDraftTags,
                    enabled = draftTag.trim().isNotEmpty() && selectedTags.size < GestureMacroCodec.MAX_TAGS_PER_MACRO,
                    modifier = Modifier
                        .size(48.dp)
                        .press3D()
                        .testTag("gesture_add_tag_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.gesture_tag_add_desc)
                    )
                }
            }

            // Quick suggested / existing tags strip
            if (suggestions.isNotEmpty() && selectedTags.size < GestureMacroCodec.MAX_TAGS_PER_MACRO) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    suggestions.forEach { tag ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                onTagsChanged(GestureMacroCodec.sanitizeTags(selectedTags + tag))
                            },
                            label = {
                                Text(
                                    text = "+ #$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = secondaryColor
                                )
                            },
                            modifier = Modifier.testTag("suggested_tag_chip_${tag.lowercase()}")
                        )
                    }
                }
            }
        }
    }
}

/**
 * 3D-styled export modal allowing users to preview, share via Android Share Sheet (.json file),
 * save to a user-chosen file location (SAF CreateDocument), or copy portable JSON to clipboard.
 */
@Composable
fun GestureMacroExportDialog(
    allMacros: List<GestureMacro>,
    initialSelection: List<GestureMacro>,
    onShareJsonFile: (List<GestureMacro>) -> Unit,
    onSaveJsonFile: (List<GestureMacro>) -> Unit,
    onCopyJson: (String, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val isSingleOrFiltered = initialSelection.size in 1 until allMacros.size
    var useInitialSubset by remember(initialSelection, allMacros) { mutableStateOf(isSingleOrFiltered) }
    val targetMacros = remember(useInitialSubset, initialSelection, allMacros) {
        if (useInitialSubset && initialSelection.isNotEmpty()) initialSelection else allMacros
    }

    val jsonPreview = remember(targetMacros) {
        GestureMacroCodec.encodeShareableExportJson(
            macros = targetMacros,
            appVersion = BuildConfig.VERSION_NAME
        )
    }
    val fileName = remember(targetMacros) {
        GestureMacroJsonExporter.buildSuggestedFileName(targetMacros)
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 580.dp)
                .heightIn(max = 760.dp)
                .testTag("gesture_macro_export_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.5f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = primaryColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f))
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.gesture_export_dialog_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.gesture_export_dialog_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gesture_export_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.gesture_export_dialog_close_desc)
                        )
                    }
                }

                // Scope toggle when exporting a single macro or filtered subset
                if (isSingleOrFiltered) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = useInitialSubset,
                            onClick = { useInitialSubset = true },
                            label = {
                                Text(
                                    text = if (initialSelection.size == 1) {
                                        initialSelection.first().name.take(24)
                                    } else {
                                        stringResource(R.string.gesture_export_scope_filtered, initialSelection.size)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("export_scope_subset_chip")
                        )
                        FilterChip(
                            selected = !useInitialSubset,
                            onClick = { useInitialSubset = false },
                            label = {
                                Text(stringResource(R.string.gesture_export_scope_all, allMacros.size))
                            },
                            modifier = Modifier.testTag("export_scope_all_chip")
                        )
                    }
                }

                // File badge summary
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, secondaryColor.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = secondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${targetMacros.size} macro${if (targetMacros.size == 1) "" else "s"} • ${jsonPreview.toByteArray().size} B",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Scrollable JSON payload preview
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 260.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = jsonPreview,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                    )
                }

                // Primary Share Action
                Button(
                    onClick = { onShareJsonFile(targetMacros) },
                    enabled = targetMacros.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .press3D()
                        .testTag("gesture_export_share_file_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.gesture_export_share_file_btn),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Secondary Save to Files + Copy JSON Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onSaveJsonFile(targetMacros) },
                        enabled = targetMacros.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("gesture_export_save_file_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gesture_export_save_file_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = { onCopyJson(jsonPreview, targetMacros.size) },
                        enabled = targetMacros.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("gesture_export_copy_json_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gesture_export_copy_json_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
