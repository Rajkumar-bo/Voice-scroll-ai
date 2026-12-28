package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AutonomousWorkflowRun
import com.example.data.WorkflowRunStatus
import com.example.ui.theme.MonoFontFamily

private val WORKFLOW_PRESETS = listOf(
    "Scaffold demo web app & zip it",
    "Check device health & battery",
    "Inspect active screen",
    "Open Wi-Fi settings",
    "Summarize active notifications"
)

@Composable
fun AutonomousWorkflowCard(
    workflowRuns: List<AutonomousWorkflowRun>,
    readOnlyMode: Boolean,
    workflowBackend: AutonomousWorkflowEngine.WorkflowBackend,
    firebaseImportFeedback: String?,
    onLaunchWorkflow: (goal: String, dryRun: Boolean) -> Unit,
    onCancelWorkflow: (runId: String?) -> Unit,
    onClearFinished: () -> Unit,
    onImportGoogleServicesJson: (String) -> Unit,
    onDismissFirebaseFeedback: () -> Unit,
    onOpenAiKeys: () -> Unit,
    modifier: Modifier = Modifier
) {
    var goalInput by rememberSaveable { mutableStateOf("") }
    var dryRun by rememberSaveable { mutableStateOf(false) }
    var expandedRunId by remember { mutableStateOf<String?>(null) }
    var showFirebaseImportEditor by rememberSaveable { mutableStateOf(false) }
    var googleServicesInput by rememberSaveable { mutableStateOf("") }

    val activeRuns = remember(workflowRuns) {
        workflowRuns.filter { it.status == WorkflowRunStatus.QUEUED || it.status == WorkflowRunStatus.RUNNING }
    }
    val hasFinishedRuns = remember(workflowRuns) {
        workflowRuns.any { it.status != WorkflowRunStatus.QUEUED && it.status != WorkflowRunStatus.RUNNING }
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 3),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        borderColor = if (activeRuns.isNotEmpty()) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        accentColor = if (activeRuns.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        tiltMultiplier = 1.0f,
        maxTiltDeg = 8.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AiNeural3DSphere(
                        isActive = activeRuns.isNotEmpty(),
                        modifier = Modifier
                            .size(52.dp)
                            .depthLayer3D(elevationLevel = 3.0f)
                            .floating3D(phaseOffset = 0.8f, amplitudeDp = 3.dp)
                    )
                    Column(modifier = Modifier.depthLayer3D(elevationLevel = 1.65f)) {
                        Text(
                            text = stringResource(R.string.workflow_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.workflow_card_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    modifier = Modifier.depthLayer3D(elevationLevel = 1.85f),
                    shape = RoundedCornerShape(50),
                    color = if (activeRuns.isNotEmpty()) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeRuns.isNotEmpty()) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.8.dp
                            )
                        }
                        Text(
                            text = when {
                                activeRuns.isNotEmpty() -> "${activeRuns.size} ACTIVE"
                                workflowBackend == AutonomousWorkflowEngine.WorkflowBackend.FIREBASE_GEMINI -> "GEMINI AI"
                                workflowBackend == AutonomousWorkflowEngine.WorkflowBackend.CLAUDE_API -> "CLAUDE AI"
                                workflowBackend == AutonomousWorkflowEngine.WorkflowBackend.OPENAI_API -> "OPENAI AI"
                                else -> "NEEDS CONFIG"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                activeRuns.isNotEmpty() -> MaterialTheme.colorScheme.onPrimaryContainer
                                workflowBackend == AutonomousWorkflowEngine.WorkflowBackend.UNAVAILABLE -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
            }

            if (!firebaseImportFeedback.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = firebaseImportFeedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onDismissFirebaseFeedback,
                            modifier = Modifier.testTag("workflow_dismiss_fb_feedback")
                        ) {
                            Text(stringResource(R.string.vfs_close_desc))
                        }
                    }
                }
            }

            if (workflowBackend == AutonomousWorkflowEngine.WorkflowBackend.UNAVAILABLE) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.workflow_firebase_missing_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = stringResource(R.string.workflow_firebase_missing_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showFirebaseImportEditor = !showFirebaseImportEditor },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("workflow_paste_google_services_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.workflow_paste_google_services),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenAiKeys,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("workflow_open_ai_keys_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.workflow_open_ai_keys),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        AnimatedVisibility(visible = showFirebaseImportEditor) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = googleServicesInput,
                                    onValueChange = { googleServicesInput = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("workflow_google_services_input"),
                                    label = { Text("google-services.json") },
                                    placeholder = { Text("{\"project_info\":{...},\"client\":[...]}") },
                                    minLines = 3,
                                    maxLines = 6,
                                    shape = MaterialTheme.shapes.medium
                                )
                                Button(
                                    onClick = {
                                        onImportGoogleServicesJson(googleServicesInput)
                                        googleServicesInput = ""
                                        showFirebaseImportEditor = false
                                    },
                                    enabled = googleServicesInput.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("workflow_save_google_services_button")
                                ) {
                                    Text(stringResource(R.string.workflow_activate_firebase))
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = goalInput,
                onValueChange = { goalInput = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 0.9f)
                    .testTag("workflow_goal_input"),
                label = { Text(stringResource(R.string.workflow_goal_label)) },
                placeholder = { Text(stringResource(R.string.workflow_goal_placeholder)) },
                minLines = 1,
                maxLines = 3,
                shape = MaterialTheme.shapes.medium
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WORKFLOW_PRESETS.forEachIndexed { idx, preset ->
                    AssistChip(
                        onClick = { goalInput = preset },
                        label = { Text(preset, maxLines = 1) },
                        modifier = Modifier.testTag("workflow_preset_$idx")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.75f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = dryRun || readOnlyMode,
                    onClick = { if (!readOnlyMode) dryRun = !dryRun },
                    label = {
                        Text(
                            text = if (readOnlyMode) stringResource(R.string.workflow_dry_run_readonly)
                            else stringResource(R.string.workflow_dry_run)
                        )
                    },
                    modifier = Modifier.testTag("workflow_dry_run_chip")
                )

                val effectiveDryRun = dryRun || readOnlyMode
                Button(
                    onClick = {
                        val trimmed = goalInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onLaunchWorkflow(trimmed, effectiveDryRun)
                            goalInput = ""
                        }
                    },
                    enabled = goalInput.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("workflow_run_button"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (effectiveDryRun) R.string.workflow_plan_action else R.string.workflow_run_action
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (activeRuns.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { onCancelWorkflow(null) },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("workflow_stop_all_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.workflow_stop_all),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (workflowRuns.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.workflow_recent_runs, workflowRuns.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasFinishedRuns) {
                        TextButton(
                            onClick = onClearFinished,
                            modifier = Modifier.testTag("workflow_clear_finished_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.workflow_clear_finished))
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    workflowRuns.take(5).forEach { run ->
                        val isExpanded = expandedRunId == run.runId ||
                            (expandedRunId == null && (
                                run.status == WorkflowRunStatus.RUNNING ||
                                    run.status == WorkflowRunStatus.QUEUED ||
                                    run.status == WorkflowRunStatus.FAILED
                                ))
                        WorkflowRunItem(
                            run = run,
                            expanded = isExpanded,
                            onToggleExpand = {
                                expandedRunId = if (expandedRunId == run.runId) null else run.runId
                            },
                            onCancel = { onCancelWorkflow(run.runId) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkflowRunItem(
    run: AutonomousWorkflowRun,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val isActive = run.status == WorkflowRunStatus.QUEUED || run.status == WorkflowRunStatus.RUNNING
    val statusColor = when (run.status) {
        WorkflowRunStatus.RUNNING, WorkflowRunStatus.QUEUED -> MaterialTheme.colorScheme.primary
        WorkflowRunStatus.COMPLETED -> MaterialTheme.colorScheme.secondary
        WorkflowRunStatus.FAILED -> MaterialTheme.colorScheme.error
        WorkflowRunStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onToggleExpand)
            .testTag("workflow_run_${run.runId}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (isActive) statusColor.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isActive) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = statusColor
                    )
                } else {
                    Icon(
                        imageVector = when (run.status) {
                            WorkflowRunStatus.COMPLETED -> Icons.Rounded.CheckCircle
                            WorkflowRunStatus.FAILED -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.Close
                        },
                        contentDescription = run.status.name,
                        tint = statusColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = run.goal,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${run.activeStepSummary} • ${run.source}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = buildString {
                                append(run.modelUsed)
                                if (run.dryRun) append(" • DRY RUN")
                                append(" • ${run.steps.size}/${run.maxSteps} steps")
                            },
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (isActive) {
                            TextButton(
                                onClick = onCancel,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.workflow_cancel),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    run.steps.forEach { step ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${step.stepNumber} ${step.toolName ?: "plan"}",
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.5.sp,
                                        color = if (step.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                    )
                                    if (step.durationMs > 0) {
                                        Text(
                                            text = "${step.durationMs}ms",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (step.thought.isNotBlank()) {
                                    Text(
                                        text = step.thought,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (step.outputPreview.isNotBlank()) {
                                    Text(
                                        text = step.outputPreview,
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.5.sp,
                                        color = if (step.success) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = if (!step.success) {
                                            Modifier.combinedClickable(
                                                onClick = {},
                                                onLongClick = {
                                                    ErrorReportBuilder.copyToClipboard(
                                                        context = context,
                                                        title = "Workflow Step #${step.stepNumber} Error (${step.toolName ?: "plan"})",
                                                        message = step.outputPreview,
                                                        source = "AutonomousWorkflow"
                                                    )
                                                }
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (run.finalSummary.isNotBlank()) {
                        Text(
                            text = run.finalSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!run.errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        ErrorReportBuilder.copyToClipboard(
                                            context = context,
                                            title = "Autonomous Workflow Failed (${run.runId})",
                                            message = run.errorMessage,
                                            source = "AutonomousWorkflow"
                                        )
                                    }
                                )
                                .testTag("workflow_error_banner_${run.runId}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = run.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                CopyErrorButton(
                                    title = "Autonomous Workflow Failed (${run.runId})",
                                    message = run.errorMessage,
                                    source = "AutonomousWorkflow",
                                    testTag = "workflow_copy_error_${run.runId}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
