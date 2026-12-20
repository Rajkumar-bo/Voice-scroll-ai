package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthClientCredential
import com.example.data.OAuthClientType
import com.example.data.OAuthScope
import com.example.data.OAuthSecurityPolicy
import com.example.security.OAuthManager
import com.example.security.OAuthTokenLifecycleHelper
import com.example.ui.components.AnimatedTokenTtlProgressBar
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun OneTimeSecretBanner(
    clientName: String,
    clientId: String,
    plainSecret: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var revealed by remember(plainSecret) { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.tertiary),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(
            accent = MaterialTheme.colorScheme.tertiary,
            base = MaterialTheme.colorScheme.tertiaryContainer
        ),
        border = glassBorderStroke(
            accent = MaterialTheme.colorScheme.tertiary,
            isHighlighted = true,
            width = 1.5.dp
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "ONE-TIME CLIENT SECRET • $clientName",
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "Copy and store this client secret now. Only its SHA-256 hash is kept on your device — it cannot be recovered later without rotating.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = glassInnerPanelColor(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "client_id: $clientId",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (revealed) plainSecret else "arc_cs_••••••••••••••••••••••••${plainSecret.takeLast(6)}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(onClick = { revealed = !revealed }) {
                            Icon(
                                imageVector = if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealed) "Hide secret" else "Reveal secret",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { copySecurityClipboard(context, "OAuth Client ID", clientId) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_copy_new_client_id")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy ID", fontSize = 12.sp)
                }
                Button(
                    onClick = { copySecurityClipboard(context, "OAuth Client Secret", plainSecret) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_copy_new_client_secret")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Secret", fontSize = 12.sp)
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("security_dismiss_onetime_secret")
            ) {
                Text("I've Stored This Secret")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OAuthClientCredentialCard(
    client: OAuthClientCredential,
    activeSessionCount: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onEditScopes: () -> Unit,
    onIssueToken: () -> Unit,
    onRotateSecret: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(
                cornerRadius = 20.dp,
                accentColor = if (client.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            .testTag("oauth_client_card_${client.clientId}"),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(
            accent = if (client.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        ),
        border = glassBorderStroke(
            accent = if (client.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            isHighlighted = !client.enabled
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = client.clientName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (client.clientType == OAuthClientType.CONFIDENTIAL) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = if (client.clientType == OAuthClientType.CONFIDENTIAL) "SECRET" else "PKCE",
                                fontFamily = MonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (client.clientType == OAuthClientType.CONFIDENTIAL) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (client.isDynamicRegistration) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = "DCR",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = client.clientId,
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(
                            onClick = { copySecurityClipboard(context, "Client ID", client.clientId) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = "Copy client ID",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Switch(
                    checked = client.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("oauth_client_toggle_${client.clientId}")
                )
            }

            if (!client.secretPreview.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = glassBorderStroke()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Secret Hash Stored • ${client.secretPreview}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$activeSessionCount active",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            color = if (activeSessionCount > 0) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (client.redirectUris.isNotEmpty()) {
                Text(
                    text = "Redirect URIs: ${client.redirectUris.joinToString(", ")}",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Allowed Scope Pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                client.allowedScopes.forEach { scope ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (scope.isElevated) {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        }
                    ) {
                        Text(
                            text = scope.id,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Action Strip
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TextButton(
                    onClick = onEditScopes,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("oauth_client_edit_scopes_${client.clientId}")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Scopes", fontSize = 12.sp)
                }
                TextButton(
                    onClick = onIssueToken,
                    enabled = client.enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("oauth_client_mint_token_${client.clientId}")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mint Token", fontSize = 12.sp)
                }
                if (client.clientType == OAuthClientType.CONFIDENTIAL) {
                    TextButton(
                        onClick = onRotateSecret,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("oauth_client_rotate_${client.clientId}")
                    ) {
                        Icon(Icons.Rounded.LockReset, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate Secret", fontSize = 12.sp)
                    }
                }
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("oauth_client_delete_${client.clientId}")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActiveOAuthSessionCard(
    session: OAuthAuthorizedClient,
    policy: OAuthSecurityPolicy = OAuthSecurityPolicy(),
    onRefreshSession: () -> Unit,
    onRotateSession: () -> Unit = onRefreshSession,
    onRevokeSession: () -> Unit
) {
    val context = LocalContext.current
    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.US) }
    var nowMs by remember(session.sessionId, session.expiresAtMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(session.sessionId, session.expiresAtMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val snapshot = remember(session, policy, nowMs) {
        OAuthTokenLifecycleHelper.computeSnapshot(
            session = session,
            policy = policy,
            nowMs = nowMs
        )
    }
    val remainingMs = snapshot.remainingMs
    val isExpired = snapshot.isExpired
    val isExpiringSoon = snapshot.isInWarningWindow

    val statusAccent = when {
        isExpired -> MaterialTheme.colorScheme.error
        isExpiringSoon -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    val statusContainer = when {
        isExpired -> MaterialTheme.colorScheme.errorContainer
        isExpiringSoon -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val onStatusContainer = when {
        isExpired -> MaterialTheme.colorScheme.onErrorContainer
        isExpiringSoon -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = statusAccent)
            .testTag("oauth_session_card_${session.sessionId}"),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = statusAccent),
        border = glassBorderStroke(
            accent = statusAccent,
            isHighlighted = isExpired || isExpiringSoon,
            width = if (isExpired || isExpiringSoon) 1.4.dp else 1.dp
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VpnKey,
                        contentDescription = null,
                        tint = statusAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = session.clientName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${session.tokenFingerprint} • ${session.grantType}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusContainer
                    ) {
                        Text(
                            text = if (isExpired) {
                                stringResource(R.string.oauth_banner_status_expired)
                            } else {
                                stringResource(
                                    R.string.oauth_banner_countdown_left,
                                    OAuthTokenLifecycleHelper.formatDetailedCountdown(remainingMs)
                                )
                            },
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = onStatusContainer,
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("oauth_session_countdown_${session.sessionId}")
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = when {
                                snapshot.autoRefreshArmed -> "AUTO @ ${policy.rotationLeadMinutes}m"
                                snapshot.hasValidRefresh -> "MANUAL"
                                else -> "NO REFRESH"
                            },
                            fontFamily = MonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snapshot.autoRefreshArmed) statusAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            AnimatedTokenTtlProgressBar(
                progressFraction = snapshot.progressFraction,
                leadThresholdFraction = snapshot.leadThresholdFraction,
                showLeadMarker = snapshot.autoRefreshArmed,
                accentColor = statusAccent,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("oauth_session_progress_${session.sessionId}")
            )

            // Session Scopes
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                session.grantedScopes.forEach { scope ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = scope.id,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Text(
                text = buildString {
                    append("Issued ${timeFmt.format(Date(session.grantedAtMs))}")
                    append(" • ${session.requestCount} calls")
                    if (session.refreshToken != null) {
                        append(if (policy.autoRotateExpiringTokens) " • Auto-Refresh ON" else " • Refreshable")
                    }
                    session.lastUsedAtMs?.let { append(" • Last used ${timeFmt.format(Date(it))}") }
                },
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = if (session.refreshToken != null) onRefreshSession else onRotateSession,
                    border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_refresh_session_${session.sessionId}")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = statusAccent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            if (session.refreshToken != null) R.string.oauth_session_refresh_btn
                            else R.string.oauth_session_rotate_btn
                        ),
                        fontSize = 12.sp,
                        color = statusAccent
                    )
                }
                OutlinedButton(
                    onClick = { copySecurityClipboard(context, "OAuth Access Token", session.accessToken) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_copy_session_token_${session.sessionId}")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy", fontSize = 12.sp)
                }
                Button(
                    onClick = onRevokeSession,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_revoke_session_${session.sessionId}")
                ) {
                    Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Revoke", fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateOAuthClientDialog(
    defaultScopes: Set<OAuthScope>,
    onDismiss: () -> Unit,
    onCreate: (name: String, type: OAuthClientType, redirectUrisRaw: String, scopes: Set<OAuthScope>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var clientType by remember { mutableStateOf(OAuthClientType.CONFIDENTIAL) }
    var redirectUris by remember { mutableStateOf("https://claude.ai/api/mcp/auth_callback") }
    var selectedScopes by remember { mutableStateOf(defaultScopes) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Register OAuth 2.1 Client") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Client Name") },
                    placeholder = { Text("e.g. Claude Desktop, CI Agent, Cursor") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_client_name_input")
                )

                Text("Client Authentication Type", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OAuthClientType.entries.forEach { type ->
                        FilterChip(
                            selected = clientType == type,
                            onClick = { clientType = type },
                            label = {
                                Text(
                                    text = if (type == OAuthClientType.CONFIDENTIAL) "Confidential" else "Public PKCE",
                                    fontSize = 11.5.sp
                                )
                            },
                            modifier = Modifier.testTag("create_client_type_${type.name.lowercase()}")
                        )
                    }
                }
                Text(
                    text = clientType.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = redirectUris,
                    onValueChange = {
                        redirectUris = it
                        validationError = null
                    },
                    label = { Text("Allowed Redirect URIs (optional for M2M)") },
                    placeholder = { Text("https://... or http://localhost:...") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_client_redirects_input")
                )

                Text("Allowed OAuth 2.1 Scopes", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OAuthScope.entries.forEach { scope ->
                        val active = scope in selectedScopes
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedScopes = if (active) {
                                    (selectedScopes - scope).ifEmpty { setOf(OAuthScope.TOOLS_READ) }
                                } else {
                                    selectedScopes + scope
                                }
                            },
                            label = { Text(scope.label, fontSize = 11.sp) }
                        )
                    }
                }

                AnimatedVisibility(visible = validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val uris = redirectUris.split("\n", ",").map { it.trim() }.filter { it.isNotEmpty() }
                    val invalid = uris.firstOrNull { !OAuthManager.isValidRedirectUri(it) }
                    if (invalid != null) {
                        validationError = "Invalid redirect URI: $invalid (must be https:// or http://localhost)"
                    } else {
                        onCreate(name.ifBlank { "Custom MCP Client" }, clientType, redirectUris, selectedScopes)
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("create_client_confirm_button")
            ) {
                Text("Register Client")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditClientScopesDialog(
    client: OAuthClientCredential,
    onDismiss: () -> Unit,
    onSave: (Set<OAuthScope>) -> Unit
) {
    var selected by remember(client.clientId) { mutableStateOf(client.allowedScopes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scopes • ${client.clientName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Select which OAuth 2.1 capabilities this client may request when minting tokens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                OAuthScope.entries.forEach { scope ->
                    val isChecked = scope in selected
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = glassBorderStroke()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(scope.id, fontFamily = MonoFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                Text(scope.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    selected = if (checked) {
                                        selected + scope
                                    } else {
                                        (selected - scope).ifEmpty { setOf(OAuthScope.TOOLS_READ) }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(selected)
                    onDismiss()
                },
                modifier = Modifier.testTag("edit_scopes_save_button")
            ) {
                Text("Save Scopes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

internal fun copySecurityClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
