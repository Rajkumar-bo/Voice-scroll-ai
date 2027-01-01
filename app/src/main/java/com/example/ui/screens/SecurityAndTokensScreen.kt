package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuthMode
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthClientCredential
import com.example.data.OAuthClientType
import com.example.data.OAuthPendingApproval
import com.example.data.OAuthScope
import com.example.data.OAuthSecurityPolicy
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.security.TokenVaultStatus
import com.example.ui.components.AnimatedContent3D
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.LiquidBottomTab
import com.example.ui.components.LiquidBottomTabs
import com.example.ui.components.Media3DAnimatedFrame
import com.example.ui.components.OAuthTokenCountdownCard
import com.example.ui.components.SecurityShield3DPrism
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.floating3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SecurityAndTokensScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    registeredClients: List<OAuthClientCredential>,
    activeSessions: List<OAuthAuthorizedClient>,
    pendingApprovals: List<OAuthPendingApproval>,
    vaultStatus: TokenVaultStatus = TokenVaultStatus(),
    oneTimeSecret: Triple<String, String, String>?,
    feedbackMessage: String?,
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    onBack: () -> Unit,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateBearerToken: () -> Unit,
    onCreateClient: (String, OAuthClientType, String, Set<OAuthScope>) -> Unit,
    onRotateClientSecret: (String) -> Unit,
    onUpdateClientScopes: (String, Set<OAuthScope>) -> Unit,
    onToggleClientEnabled: (String, Boolean) -> Unit,
    onDeleteClient: (String) -> Unit,
    onIssueLocalSession: (String) -> Unit,
    onApproveOAuth: (String) -> Unit,
    onDenyOAuth: (String) -> Unit,
    onTriggerDemoApproval: () -> Unit,
    onTriggerExpiringTokenPreview: () -> Unit,
    onRefreshSession: (String) -> Unit,
    onRotateSessionToken: (String) -> Unit = {},
    onRotateVaultKey: () -> Unit = {},
    onRotateAllTokens: () -> Unit = {},
    onRevokeSession: (String) -> Unit,
    onRevokeAllSessions: () -> Unit,
    onToggleDefaultScope: (OAuthScope) -> Unit,
    onUpdatePolicy: ((OAuthSecurityPolicy) -> OAuthSecurityPolicy) -> Unit,
    onToggleAutoRefresh: (Boolean) -> Unit = { checked ->
        onUpdatePolicy { it.copy(autoRotateExpiringTokens = checked) }
    },
    onSelectLeadMinutes: (Int) -> Unit = { mins ->
        onUpdatePolicy { it.copy(rotationLeadMinutes = mins.coerceIn(5, 60)) }
    },
    lastAutoRefreshAtMs: Long? = null,
    onDismissOneTimeSecret: () -> Unit,
    onDismissFeedback: () -> Unit,
    onOpenConnectorDiagnostics: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showCreateClientDialog by remember { mutableStateOf(false) }
    var editingScopesClient by remember { mutableStateOf<OAuthClientCredential?>(null) }
    var showRevokeAllConfirm by remember { mutableStateOf(false) }

    val baseUrl = config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            // Dedicated Screen Header Bar
            SecurityScreenTopHeader(
                config = config,
                clientCount = registeredClients.size,
                sessionCount = activeSessions.size,
                pendingCount = pendingApprovals.size,
                onOpenConnectorDiagnostics = onOpenConnectorDiagnostics,
                onBack = onBack
            )

            // Inline Feedback Banner
            AnimatedVisibility(visible = feedbackMessage != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissFeedback) {
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss message", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Segmented Sub-Sections: Clients | Scopes & Policy | Sessions
            LiquidBottomTabs(
                selectedTabIndex = { selectedSubTab },
                onTabSelected = { onSelectSubTab(it) },
                tabsCount = 3,
                accentColor = MaterialTheme.colorScheme.primary,
                capsuleHeight = 56.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                LiquidBottomTab(
                    selected = selectedSubTab == 0,
                    onClick = { onSelectSubTab(0) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("security_tab_clients"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.AdminPanelSettings, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = "Clients (${registeredClients.size})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                LiquidBottomTab(
                    selected = selectedSubTab == 1,
                    onClick = { onSelectSubTab(1) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("security_tab_scopes"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.Security, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = "Scopes",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                LiquidBottomTab(
                    selected = selectedSubTab == 2,
                    onClick = { onSelectSubTab(2) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("security_tab_sessions"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.VerifiedUser, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = "Sessions (${activeSessions.size})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            AnimatedContent3D(
                targetState = selectedSubTab,
                directionOf = { a, b -> b.compareTo(a) },
                label = "security_subtab_3d"
            ) { tab ->
                when (tab) {
                    0 -> ClientsAndCredentialsTab(
                        config = config,
                        baseUrl = baseUrl,
                        registeredClients = registeredClients,
                        activeSessions = activeSessions,
                        oneTimeSecret = oneTimeSecret,
                        onUpdateAuthMode = onUpdateAuthMode,
                        onRegenerateBearerToken = onRegenerateBearerToken,
                        onOpenCreateClient = { showCreateClientDialog = true },
                        onToggleClientEnabled = onToggleClientEnabled,
                        onEditClientScopes = { editingScopesClient = it },
                        onIssueLocalSession = { clientId ->
                            onIssueLocalSession(clientId)
                            onSelectSubTab(2)
                        },
                        onRotateClientSecret = onRotateClientSecret,
                        onDeleteClient = onDeleteClient,
                        onDismissOneTimeSecret = onDismissOneTimeSecret
                    )

                    1 -> ScopesAndPolicyTab(
                        policy = config.oauthSecurity,
                        vaultStatus = vaultStatus,
                        activeSessionCount = activeSessions.size,
                        onToggleDefaultScope = onToggleDefaultScope,
                        onUpdatePolicy = onUpdatePolicy,
                        onRotateVaultKey = onRotateVaultKey,
                        onRotateAllTokens = onRotateAllTokens
                    )

                    else -> ActiveSessionsTab(
                        activeSessions = activeSessions,
                        pendingApprovals = pendingApprovals,
                        policy = config.oauthSecurity,
                        lastAutoRefreshAtMs = lastAutoRefreshAtMs,
                        onApproveOAuth = onApproveOAuth,
                        onDenyOAuth = onDenyOAuth,
                        onTriggerDemoApproval = onTriggerDemoApproval,
                        onTriggerExpiringTokenPreview = onTriggerExpiringTokenPreview,
                        onRefreshSession = onRefreshSession,
                        onRotateSessionToken = onRotateSessionToken,
                        onToggleAutoRefresh = onToggleAutoRefresh,
                        onSelectLeadMinutes = onSelectLeadMinutes,
                        onRevokeSession = onRevokeSession,
                        onRequestRevokeAll = { showRevokeAllConfirm = true }
                    )
                }
            }
        }
    }

    if (showCreateClientDialog) {
        CreateOAuthClientDialog(
            defaultScopes = config.oauthSecurity.defaultScopes,
            onDismiss = { showCreateClientDialog = false },
            onCreate = onCreateClient
        )
    }

    editingScopesClient?.let { client ->
        EditClientScopesDialog(
            client = client,
            onDismiss = { editingScopesClient = null },
            onSave = { updated -> onUpdateClientScopes(client.clientId, updated) }
        )
    }

    if (showRevokeAllConfirm) {
        AlertDialog(
            onDismissRequest = { showRevokeAllConfirm = false },
            title = { Text("Revoke All Active Sessions?") },
            text = {
                Text(
                    "All ${activeSessions.size} active OAuth 2.1 access and refresh tokens will be invalidated immediately. Connected AI clients will need to re-authenticate."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRevokeAllConfirm = false
                        onRevokeAllSessions()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("security_confirm_revoke_all_dialog")
                ) {
                    Text("Revoke All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevokeAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SecurityScreenTopHeader(
    config: ServerConfig,
    clientCount: Int,
    sessionCount: Int,
    pendingCount: Int,
    onOpenConnectorDiagnostics: () -> Unit,
    onBack: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = glassChromeContainerColor(),
        border = glassBorderStroke(accent = accent)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (size.width <= 1f || size.height <= 1f) return@drawBehind
                    val r = (size.width * 0.5f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.14f), accent.copy(alpha = 0f)),
                            center = Offset(size.width * 0.88f, size.height * 0.3f),
                            radius = r
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.3f),
                        radius = r
                    )
                }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .press3D()
                    .testTag("security_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back"
                )
            }
            SecurityShield3DPrism(
                isProtected = config.oauthSecurity.requirePkceS256,
                modifier = Modifier
                    .size(42.dp)
                    .floating3D(amplitudeDp = 2.5.dp, maxRotationDeg = 5f)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text3DAnimated(
                    text = "Security & Token Vault",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    layers = 2,
                    depthStepDp = 0.8.dp
                )
                Text(
                    text = "${config.authMode.label} • $clientCount clients • $sessionCount sessions" +
                        if (pendingCount > 0) " • $pendingCount pending" else "",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (config.oauthSecurity.requirePkceS256) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = if (config.oauthSecurity.requirePkceS256) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                    )
                    Text(
                        text = if (config.oauthSecurity.requirePkceS256) "PKCE S256" else "CUSTOM",
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (config.oauthSecurity.requirePkceS256) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                    )
                }
            }
            IconButton(
                onClick = onOpenConnectorDiagnostics,
                modifier = Modifier
                    .press3D()
                    .testTag("security_open_connector_diag_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Science,
                    contentDescription = stringResource(R.string.connector_diag_open_btn),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClientsAndCredentialsTab(
    config: ServerConfig,
    baseUrl: String,
    registeredClients: List<OAuthClientCredential>,
    activeSessions: List<OAuthAuthorizedClient>,
    oneTimeSecret: Triple<String, String, String>?,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateBearerToken: () -> Unit,
    onOpenCreateClient: () -> Unit,
    onToggleClientEnabled: (String, Boolean) -> Unit,
    onEditClientScopes: (OAuthClientCredential) -> Unit,
    onIssueLocalSession: (String) -> Unit,
    onRotateClientSecret: (String) -> Unit,
    onDeleteClient: (String) -> Unit,
    onDismissOneTimeSecret: () -> Unit
) {
    val context = LocalContext.current
    var revealBearer by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (oneTimeSecret != null) {
            item(key = "one_time_secret") {
                OneTimeSecretBanner(
                    clientName = oneTimeSecret.first,
                    clientId = oneTimeSecret.second,
                    plainSecret = oneTimeSecret.third,
                    onDismiss = onDismissOneTimeSecret
                )
            }
        }

        // 3D Crystal Shield Vault Visual Banner
        item(key = "security_3d_vault_banner") {
            val shieldAccent = if (config.oauthSecurity.requirePkceS256) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.primary
            }
            Media3DAnimatedFrame(
                drawableResId = R.drawable.img_3d_media_shield,
                contentDescription = "3D crystal OAuth security shield",
                height = 114.dp,
                cornerRadius = 18.dp,
                accentColor = shieldAccent,
                secondaryColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("security_3d_vault_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text3DAnimated(
                            text = "Zero-Trust 3D Vault",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = androidx.compose.ui.graphics.Color.White,
                            depthColor = shieldAccent.copy(alpha = 0.7f),
                            layers = 2,
                            depthStepDp = 0.9.dp
                        )
                        Text(
                            text = "${registeredClients.size} OAuth Clients • ${activeSessions.size} Active Sessions",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Emoji3DAnimated(
                        emoji = "🛡️",
                        size = 34.dp,
                        fontSize = 17.sp,
                        accentColor = shieldAccent,
                        showOrbitGlow = config.oauthSecurity.requirePkceS256
                    )
                }
            }
        }

        // Auth Mode & Static Bearer Token Card
        item(key = "auth_mode_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Server Authentication Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AuthMode.entries.forEach { mode ->
                            FilterChip(
                                selected = config.authMode == mode,
                                onClick = { onUpdateAuthMode(mode) },
                                label = { Text(mode.label, fontSize = 11.5.sp) },
                                modifier = Modifier.testTag("security_auth_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Text(
                        text = config.authMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // Masked Static Bearer Token + Reveal/Copy/Rotate
                    Text("Static Bearer Token (CLI & Loopback)", style = MaterialTheme.typography.labelLarge)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = glassInnerPanelColor(),
                        border = glassBorderStroke()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (revealBearer) config.bearerToken else "arc_mcp_••••••••••••${config.bearerToken.takeLast(6)}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { revealBearer = !revealBearer }) {
                                Icon(
                                    imageVector = if (revealBearer) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (revealBearer) "Mask bearer token" else "Reveal bearer token",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { copySecurityClipboard(context, "Bearer Token", config.bearerToken) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy bearer token", modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = onRegenerateBearerToken,
                                modifier = Modifier.testTag("security_rotate_bearer_token")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Rotate bearer token", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // OAuth 2.1 Discovery Endpoints Reference Card
        item(key = "oauth_endpoints") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("OAuth 2.1 Discovery & Endpoints", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    EndpointCopyRow("Metadata", "$baseUrl/.well-known/oauth-authorization-server")
                    EndpointCopyRow("Authorize", "$baseUrl/oauth/authorize")
                    EndpointCopyRow("Token", "$baseUrl/oauth/token")
                    EndpointCopyRow("Revoke (RFC 7009)", "$baseUrl/oauth/revoke")
                }
            }
        }

        // Registered OAuth 2.1 Client Credentials Header + Create CTA
        item(key = "clients_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("OAuth 2.1 Client Credentials", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Manage Confidential & PKCE clients with per-client scopes",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onOpenCreateClient,
                    modifier = Modifier.testTag("security_create_client_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Client", fontSize = 12.sp)
                }
            }
        }

        if (registeredClients.isEmpty()) {
            item(key = "empty_clients") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = glassBorderStroke()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            modifier = Modifier.size(36.dp)
                        )
                        Text("No OAuth 2.1 clients registered yet", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Tap 'New Client' to provision a Confidential client_id + client_secret or PKCE client, or let Claude/ChatGPT auto-register via /oauth/register.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(registeredClients, key = { it.clientId }) { client ->
                val count = activeSessions.count { it.clientId == client.clientId }
                OAuthClientCredentialCard(
                    client = client,
                    activeSessionCount = count,
                    onToggleEnabled = { enabled -> onToggleClientEnabled(client.clientId, enabled) },
                    onEditScopes = { onEditClientScopes(client) },
                    onIssueToken = { onIssueLocalSession(client.clientId) },
                    onRotateSecret = { onRotateClientSecret(client.clientId) },
                    onDelete = { onDeleteClient(client.clientId) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopesAndPolicyTab(
    policy: OAuthSecurityPolicy,
    vaultStatus: TokenVaultStatus,
    activeSessionCount: Int,
    onToggleDefaultScope: (OAuthScope) -> Unit,
    onUpdatePolicy: ((OAuthSecurityPolicy) -> OAuthSecurityPolicy) -> Unit,
    onRotateVaultKey: () -> Unit,
    onRotateAllTokens: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Global Scope Policy Matrix
        item(key = "scopes_matrix") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Server OAuth 2.1 Scope Ceiling", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Only enabled scopes are advertised in /.well-known metadata and permitted during MCP tool & resource calls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OAuthScope.entries.forEach { scope ->
                        val enabled = scope in policy.defaultScopes
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                            border = glassBorderStroke()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = scope.id,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (scope.isElevated) {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            }
                                        ) {
                                            Text(
                                                text = if (scope.isElevated) "ELEVATED" else "READ",
                                                fontFamily = MonoFontFamily,
                                                fontSize = 9.sp,
                                                color = if (scope.isElevated) {
                                                    MaterialTheme.colorScheme.onTertiaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = scope.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { onToggleDefaultScope(scope) },
                                    modifier = Modifier.testTag("security_scope_${scope.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // OAuth 2.1 Security Hardening Switches
        item(key = "oauth_hardening") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("OAuth 2.1 Protocol Guardrails", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    PolicySwitchRow(
                        title = "Enforce PKCE (S256 Required)",
                        subtitle = "Reject authorization requests missing SHA-256 PKCE challenges or attempting plain downgrade.",
                        checked = policy.requirePkceS256,
                        testTag = "security_pkce_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(requirePkceS256 = checked) } }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PolicySwitchRow(
                        title = "Dynamic Client Registration",
                        subtitle = "Allow Claude.ai & ChatGPT Connectors to register via POST /oauth/register.",
                        checked = policy.allowDynamicRegistration,
                        testTag = "security_dcr_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(allowDynamicRegistration = checked) } }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PolicySwitchRow(
                        title = "Client Credentials Grant (M2M)",
                        subtitle = "Allow Confidential clients to exchange client_id + client_secret for scoped access tokens.",
                        checked = policy.allowClientCredentialsGrant,
                        testTag = "security_client_creds_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(allowClientCredentialsGrant = checked) } }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PolicySwitchRow(
                        title = "Rotate Tokens on Refresh",
                        subtitle = "Off (recommended): keep the same authorization token when refreshing so the server never halts.",
                        checked = policy.rotateRefreshTokens,
                        testTag = "security_rotate_refresh_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(rotateRefreshTokens = checked) } }
                    )
                }
            }
        }

        // Token Lifetimes (TTL)
        item(key = "token_lifetimes") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Token Expiration Policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Text("Access Token Lifetime", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            60 to "1 hr",
                            1_440 to "24 hrs",
                            10_080 to "7 days",
                            43_200 to "30 days",
                            129_600 to "90 days",
                            525_600 to "1 year"
                        ).forEach { (mins, label) ->
                            FilterChip(
                                selected = policy.accessTokenTtlMinutes == mins,
                                onClick = { onUpdatePolicy { it.copy(accessTokenTtlMinutes = mins) } },
                                label = { Text(label, fontSize = 11.5.sp) },
                                modifier = Modifier.testTag("security_access_ttl_$mins")
                            )
                        }
                    }

                    Text("Refresh Token Lifetime", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            14 to "14 days",
                            30 to "30 days",
                            90 to "90 days",
                            180 to "180 days",
                            365 to "1 year",
                            1_825 to "5 years"
                        ).forEach { (days, label) ->
                            FilterChip(
                                selected = policy.refreshTokenTtlDays == days,
                                onClick = { onUpdatePolicy { it.copy(refreshTokenTtlDays = days) } },
                                label = { Text(label, fontSize = 11.5.sp) },
                                modifier = Modifier.testTag("security_refresh_ttl_$days")
                            )
                        }
                    }
                }
            }
        }

        // Encrypted Keystore Token Vault & Rotation Settings
        item(key = "keystore_token_vault") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.primary)
                    .testTag("security_keystore_vault_card"),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(accent = MaterialTheme.colorScheme.primary),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary, isHighlighted = true)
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.oauth_vault_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (policy.encryptTokenVault) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (policy.encryptTokenVault) {
                                    "${vaultStatus.algorithm} • v${policy.vaultKeyVersion}"
                                } else {
                                    "MEMORY ONLY"
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (policy.encryptTokenVault) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.oauth_vault_subtitle),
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
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val keystoreSource = if (vaultStatus.backedByAndroidKeystore) {
                                "Hardware-Backed AndroidKeyStore"
                            } else {
                                "App-Scoped AES-GCM Key"
                            }
                            val keyRotatedLabel = policy.lastVaultKeyRotationAtMs?.let {
                                timeFmt.format(Date(it))
                            } ?: "Initial key"
                            Text(
                                text = "Storage: $keystoreSource • ${vaultStatus.persistedSessionCount} encrypted session(s)",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Last vault key rotation: $keyRotatedLabel",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val keystoreTag = if (vaultStatus.backedByAndroidKeystore) "Hardware Keystore" else "App Keystore"
                    PolicySwitchRow(
                        title = stringResource(R.string.oauth_vault_encrypt_switch_title),
                        subtitle = stringResource(R.string.oauth_vault_encrypt_switch_subtitle, policy.vaultKeyVersion, keystoreTag),
                        checked = policy.encryptTokenVault,
                        testTag = "security_vault_encrypt_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(encryptTokenVault = checked) } }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    PolicySwitchRow(
                        title = stringResource(R.string.oauth_vault_auto_rotate_title),
                        subtitle = stringResource(R.string.oauth_vault_auto_rotate_subtitle),
                        checked = policy.autoRotateExpiringTokens,
                        testTag = "security_vault_auto_rotate_switch",
                        onCheckedChange = { checked -> onUpdatePolicy { it.copy(autoRotateExpiringTokens = checked) } }
                    )

                    Text(stringResource(R.string.oauth_vault_lead_window_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5 to "5 min", 15 to "15 min", 30 to "30 min").forEach { (mins, label) ->
                            FilterChip(
                                selected = policy.rotationLeadMinutes == mins,
                                onClick = { onUpdatePolicy { it.copy(rotationLeadMinutes = mins) } },
                                label = { Text(label, fontSize = 11.5.sp) },
                                modifier = Modifier.testTag("security_rotation_lead_$mins")
                            )
                        }
                    }

                    Text(stringResource(R.string.oauth_vault_schedule_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1 to "Daily", 7 to "7 days", 14 to "14 days", 30 to "30 days").forEach { (days, label) ->
                            FilterChip(
                                selected = policy.rotationScheduleDays == days,
                                onClick = { onUpdatePolicy { it.copy(rotationScheduleDays = days) } },
                                label = { Text(label, fontSize = 11.5.sp) },
                                modifier = Modifier.testTag("security_rotation_schedule_$days")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRotateVaultKey,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("security_rotate_vault_key_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.oauth_vault_rotate_key_btn), fontSize = 12.sp, maxLines = 1)
                        }
                        Button(
                            onClick = onRotateAllTokens,
                            enabled = activeSessionCount > 0,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("security_rotate_all_tokens_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.oauth_vault_rotate_tokens_btn), fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ActiveSessionsTab(
    activeSessions: List<OAuthAuthorizedClient>,
    pendingApprovals: List<OAuthPendingApproval>,
    policy: OAuthSecurityPolicy,
    lastAutoRefreshAtMs: Long?,
    onApproveOAuth: (String) -> Unit,
    onDenyOAuth: (String) -> Unit,
    onTriggerDemoApproval: () -> Unit,
    onTriggerExpiringTokenPreview: () -> Unit,
    onRefreshSession: (String) -> Unit,
    onRotateSessionToken: (String) -> Unit,
    onToggleAutoRefresh: (Boolean) -> Unit,
    onSelectLeadMinutes: (Int) -> Unit,
    onRevokeSession: (String) -> Unit,
    onRequestRevokeAll: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "oauth_token_countdown_panel") {
            OAuthTokenCountdownCard(
                activeSessions = activeSessions,
                policy = policy,
                onToggleAutoRefresh = onToggleAutoRefresh,
                onSelectLeadMinutes = onSelectLeadMinutes,
                onRefreshSession = onRefreshSession,
                onRotateSession = onRotateSessionToken,
                onTriggerDemoExpiry = onTriggerExpiringTokenPreview,
                lastAutoRefreshAtMs = lastAutoRefreshAtMs
            )
        }

        // Pending 2-Digit On-Device Approvals
        if (pendingApprovals.isNotEmpty()) {
            items(pendingApprovals, key = { "pending_${it.requestId}" }) { req ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.primary),
                    shape = MaterialTheme.shapes.large,
                    colors = glassCardColors(
                        accent = MaterialTheme.colorScheme.primary,
                        base = MaterialTheme.colorScheme.primaryContainer
                    ),
                    border = glassBorderStroke(
                        accent = MaterialTheme.colorScheme.primary,
                        isHighlighted = true,
                        width = 1.5.dp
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pending OAuth 2.1 Approval", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${req.clientName} • Scopes: ${req.requestedScopes.joinToString(", ") { it.label }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = req.verificationCode,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onDenyOAuth(req.requestId) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Deny") }
                            Button(
                                onClick = { onApproveOAuth(req.requestId) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Approve") }
                        }
                    }
                }
            }
        }

        // Session Revocation Header + Emergency Kill Switch
        item(key = "sessions_header") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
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
                            Text("Active OAuth 2.1 Sessions (${activeSessions.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Revoking a session immediately blocks its access and refresh tokens on /mcp and /sse.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTriggerDemoApproval,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("security_test_approval_button")
                        ) {
                            Text("Test 2-Digit Flow", fontSize = 11.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onTriggerExpiringTokenPreview,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("security_test_expiry_alert_button")
                        ) {
                            Text(
                                text = stringResource(R.string.oauth_session_test_expiring_btn),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 1
                            )
                        }
                    }
                    Button(
                        onClick = onRequestRevokeAll,
                        enabled = activeSessions.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_revoke_all_sessions")
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Revoke All Active Sessions", fontSize = 12.sp)
                    }
                }
            }
        }

        if (activeSessions.isEmpty()) {
            item(key = "empty_sessions") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = glassBorderStroke()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
                            modifier = Modifier.size(36.dp)
                        )
                        Text("No active OAuth 2.1 sessions", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Authorized AI connectors (Claude, ChatGPT) and tokens minted from the Clients tab will appear here with instant revocation controls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(activeSessions, key = { it.sessionId }) { session ->
                ActiveOAuthSessionCard(
                    session = session,
                    policy = policy,
                    onRefreshSession = { onRefreshSession(session.sessionId) },
                    onRotateSession = { onRotateSessionToken(session.sessionId) },
                    onRevokeSession = { onRevokeSession(session.sessionId) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EndpointCopyRow(label: String, url: String) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = url,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = { copySecurityClipboard(context, label, url) }
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy $label URL", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PolicySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
