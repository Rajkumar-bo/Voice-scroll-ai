package com.example.security

import android.util.Base64
import com.example.data.AppStateRegistry
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthClientCredential
import com.example.data.OAuthClientType
import com.example.data.OAuthPendingApproval
import com.example.data.OAuthReauthNotice
import com.example.data.OAuthScope
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class CreatedClientResult(
    val credential: OAuthClientCredential,
    val oneTimePlainSecret: String?
)

/**
 * On-device OAuth 2.1 + PKCE (S256) + Dynamic Client Registration + Confidential Client Credentials
 * + RFC 7009 Token Revocation manager with 2-digit on-device approval verification.
 */
object OAuthManager {

    private data class IssuedAuthCode(
        val code: String,
        val clientId: String,
        val clientName: String,
        val redirectUri: String,
        val codeChallenge: String?,
        val codeChallengeMethod: String?,
        val grantedScopes: Set<OAuthScope>,
        val expiresAtMs: Long
    )

    private val secureRandom = SecureRandom()
    private val registeredClients = ConcurrentHashMap<String, OAuthClientCredential>()
    private val pendingApprovals = ConcurrentHashMap<String, OAuthPendingApproval>()
    private val approvalDecisions = ConcurrentHashMap<String, String>() // requestId -> "APPROVED:<code>" or "DENIED"
    private val authCodes = ConcurrentHashMap<String, IssuedAuthCode>()
    private val activeTokens = ConcurrentHashMap<String, OAuthAuthorizedClient>()
    private val reauthNotices = ConcurrentHashMap<String, OAuthReauthNotice>()

    @Volatile
    private var onSessionsChanged: ((List<OAuthAuthorizedClient>) -> Unit)? = null

    fun setSessionPersistenceCallback(callback: (List<OAuthAuthorizedClient>) -> Unit) {
        onSessionsChanged = callback
    }

    fun loadPersistedClients(clients: List<OAuthClientCredential>) {
        clients.forEach { c ->
            registeredClients.putIfAbsent(c.clientId, c)
        }
        syncRegisteredClientsToUi()
    }

    fun loadPersistedSessions(sessions: List<OAuthAuthorizedClient>) {
        val now = System.currentTimeMillis()
        sessions.forEach { s ->
            if (s.expiresAtMs > now || !s.refreshToken.isNullOrBlank()) {
                activeTokens.putIfAbsent(s.accessToken, s)
            }
        }
        AppStateRegistry.setAuthorizedClients(
            activeTokens.values.sortedByDescending { it.grantedAtMs }
        )
    }

    fun getActiveSessions(): List<OAuthAuthorizedClient> =
        activeTokens.values.sortedByDescending { it.grantedAtMs }

    fun getRegisteredClients(): List<OAuthClientCredential> =
        registeredClients.values.sortedByDescending { it.createdAtMs }

    fun isValidRedirectUri(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        return when (scheme) {
            "https" -> host.isNotBlank()
            "http" -> host == "localhost" || host == "127.0.0.1" || host == "[::1]"
            else -> false
        }
    }

    fun registerClient(clientName: String, redirectUris: List<String>): Result<CreatedClientResult> {
        val policy = AppStateRegistry.config.value.oauthSecurity
        if (!policy.allowDynamicRegistration) {
            return Result.failure(SecurityException("Dynamic Client Registration is disabled by server security policy."))
        }
        val cleanUris = redirectUris.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanUris.any { !isValidRedirectUri(it) }) {
            return Result.failure(IllegalArgumentException("Redirect URIs must use https:// or http://localhost."))
        }
        return createClientCredential(
            clientName = clientName.ifBlank { "External MCP Client" },
            clientType = OAuthClientType.PUBLIC_PKCE,
            redirectUris = cleanUris,
            allowedScopes = policy.defaultScopes,
            isDynamicRegistration = true
        )
    }

    fun createClientCredential(
        clientName: String,
        clientType: OAuthClientType,
        redirectUris: List<String>,
        allowedScopes: Set<OAuthScope>,
        isDynamicRegistration: Boolean = false
    ): Result<CreatedClientResult> {
        val resolvedName = clientName.trim().take(64).ifBlank { "MCP OAuth Client" }
        val cleanUris = redirectUris.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanUris.any { !isValidRedirectUri(it) }) {
            return Result.failure(IllegalArgumentException("All redirect URIs must use https:// or http://localhost."))
        }
        val effectiveScopes = allowedScopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) }
        val clientId = "mcp_client_${randomHex(8)}"
        var plainSecret: String? = null
        var secretHash: String? = null
        var secretPreview: String? = null

        if (clientType == OAuthClientType.CONFIDENTIAL) {
            val rawSecret = "arc_cs_${randomHex(24)}"
            plainSecret = rawSecret
            secretHash = sha256Hex(rawSecret)
            secretPreview = "arc_cs_••••${rawSecret.takeLast(6)}"
        }

        val credential = OAuthClientCredential(
            clientId = clientId,
            clientName = resolvedName,
            clientType = clientType,
            clientSecretHash = secretHash,
            secretPreview = secretPreview,
            redirectUris = cleanUris,
            allowedScopes = effectiveScopes,
            enabled = true,
            isDynamicRegistration = isDynamicRegistration,
            createdAtMs = System.currentTimeMillis()
        )
        registeredClients[clientId] = credential
        syncRegisteredClientsToUi()
        return Result.success(CreatedClientResult(credential, plainSecret))
    }

    fun rotateClientSecret(clientId: String, revokeExistingSessions: Boolean = true): Result<CreatedClientResult> {
        val existing = registeredClients[clientId]
            ?: return Result.failure(IllegalArgumentException("OAuth client not found."))
        if (existing.clientType != OAuthClientType.CONFIDENTIAL) {
            return Result.failure(IllegalArgumentException("Public PKCE clients do not use a client secret."))
        }
        val rawSecret = "arc_cs_${randomHex(24)}"
        val updated = existing.copy(
            clientSecretHash = sha256Hex(rawSecret),
            secretPreview = "arc_cs_••••${rawSecret.takeLast(6)}"
        )
        registeredClients[clientId] = updated
        if (revokeExistingSessions) {
            val hadSessions = activeTokens.values.filter { it.clientId == clientId }
            revokeClient(clientId)
            if (hadSessions.isNotEmpty()) {
                recordReauthNotice(
                    clientId = clientId,
                    clientName = updated.clientName,
                    tokenFingerprint = hadSessions.first().tokenFingerprint,
                    reason = "Client secret rotated — manual re-authentication required.",
                    canReissueLocally = true
                )
            }
        }
        syncRegisteredClientsToUi()
        return Result.success(CreatedClientResult(updated, rawSecret))
    }

    fun updateClientScopes(clientId: String, scopes: Set<OAuthScope>): OAuthClientCredential? {
        val existing = registeredClients[clientId] ?: return null
        val updated = existing.copy(allowedScopes = scopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) })
        registeredClients[clientId] = updated
        syncRegisteredClientsToUi()
        return updated
    }

    fun setClientEnabled(clientId: String, enabled: Boolean): OAuthClientCredential? {
        val existing = registeredClients[clientId] ?: return null
        val updated = existing.copy(enabled = enabled)
        registeredClients[clientId] = updated
        if (!enabled) {
            revokeClient(clientId)
        }
        syncRegisteredClientsToUi()
        return updated
    }

    fun deleteClientCredential(clientId: String): Boolean {
        val removed = registeredClients.remove(clientId) != null
        revokeClient(clientId)
        if (reauthNotices.remove(clientId) != null) {
            syncReauthNoticesToUi()
        }
        syncRegisteredClientsToUi()
        return removed
    }

    fun createAuthorizationRequest(
        clientId: String,
        redirectUri: String,
        state: String?,
        codeChallenge: String?,
        codeChallengeMethod: String?,
        requestedScopeRaw: String? = null
    ): Result<OAuthPendingApproval> {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val registered = registeredClients[clientId]
        if (registered != null && !registered.enabled) {
            return Result.failure(SecurityException("This OAuth client has been disabled by the device owner."))
        }
        if (redirectUri.isBlank() || !isValidRedirectUri(redirectUri)) {
            return Result.failure(IllegalArgumentException("A valid https:// or http://localhost redirect_uri is required."))
        }
        if (registered != null && registered.redirectUris.isNotEmpty() && redirectUri !in registered.redirectUris) {
            return Result.failure(SecurityException("redirect_uri does not match registered client redirect URIs."))
        }
        if (policy.requirePkceS256) {
            val method = codeChallengeMethod?.uppercase().orEmpty()
            if (codeChallenge.isNullOrBlank() || method != "S256") {
                return Result.failure(SecurityException("OAuth 2.1 policy requires PKCE code_challenge with method S256."))
            }
        }

        val resolvedScopes = resolveEffectiveScopes(
            requestedRaw = requestedScopeRaw,
            clientAllowed = registered?.allowedScopes,
            policyDefaults = policy.defaultScopes
        )

        val requestId = UUID.randomUUID().toString()
        val twoDigitCode = "%02d".format(secureRandom.nextInt(100))
        val clientName = registered?.clientName ?: inferClientName(clientId, redirectUri)

        val request = OAuthPendingApproval(
            requestId = requestId,
            clientId = clientId,
            clientName = clientName,
            redirectUri = redirectUri,
            state = state,
            codeChallenge = codeChallenge,
            codeChallengeMethod = codeChallengeMethod,
            verificationCode = twoDigitCode,
            requestedScopes = resolvedScopes
        )
        pendingApprovals[requestId] = request
        syncPendingToUi()
        return Result.success(request)
    }

    fun approveRequest(requestId: String): Boolean {
        val req = pendingApprovals.remove(requestId) ?: return false
        val code = "arc_code_${randomHex(16)}"
        authCodes[code] = IssuedAuthCode(
            code = code,
            clientId = req.clientId,
            clientName = req.clientName,
            redirectUri = req.redirectUri,
            codeChallenge = req.codeChallenge,
            codeChallengeMethod = req.codeChallengeMethod,
            grantedScopes = req.requestedScopes,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L
        )
        approvalDecisions[requestId] = "APPROVED:$code"
        syncPendingToUi()
        return true
    }

    fun denyRequest(requestId: String): Boolean {
        val removed = pendingApprovals.remove(requestId) != null
        approvalDecisions[requestId] = "DENIED"
        syncPendingToUi()
        return removed
    }

    fun pollDecisionRedirect(requestId: String): Pair<String, String?> {
        val decision = approvalDecisions[requestId] ?: return "pending" to null
        if (decision == "DENIED") {
            approvalDecisions.remove(requestId)
            return "denied" to null
        }
        if (decision.startsWith("APPROVED:")) {
            val code = decision.removePrefix("APPROVED:")
            val issued = authCodes[code]
            approvalDecisions.remove(requestId)
            if (issued != null) {
                val sep = if (issued.redirectUri.contains("?")) "&" else "?"
                val redirect = buildString {
                    append(issued.redirectUri)
                    append(sep)
                    append("code=").append(code)
                }
                return "approved" to redirect
            }
        }
        return "pending" to null
    }

    fun exchangeCodeForToken(
        code: String,
        clientId: String?,
        clientSecret: String?,
        codeVerifier: String?
    ): Result<OAuthAuthorizedClient> {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val issued = authCodes.remove(code)
            ?: return Result.failure(IllegalArgumentException("Invalid or expired authorization code"))

        if (System.currentTimeMillis() > issued.expiresAtMs) {
            return Result.failure(IllegalArgumentException("Authorization code expired"))
        }
        if (!clientId.isNullOrBlank() && clientId != issued.clientId) {
            return Result.failure(IllegalArgumentException("client_id mismatch"))
        }

        val registered = registeredClients[issued.clientId]
        if (registered != null) {
            if (!registered.enabled) {
                return Result.failure(SecurityException("OAuth client is disabled"))
            }
            if (registered.clientType == OAuthClientType.CONFIDENTIAL) {
                if (!verifyClientSecret(registered, clientSecret)) {
                    return Result.failure(SecurityException("Invalid client_secret for confidential client"))
                }
            }
        }

        if (policy.requirePkceS256 || !issued.codeChallenge.isNullOrBlank()) {
            if (codeVerifier.isNullOrBlank() || issued.codeChallenge.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("Missing PKCE code_verifier"))
            }
            val method = (issued.codeChallengeMethod ?: "S256").uppercase()
            val valid = when (method) {
                "S256" -> constantTimeEquals(computeS256(codeVerifier), issued.codeChallenge)
                "PLAIN" -> !policy.requirePkceS256 && constantTimeEquals(codeVerifier, issued.codeChallenge)
                else -> false
            }
            if (!valid) {
                return Result.failure(IllegalArgumentException("PKCE code_verifier validation failed"))
            }
        }

        return Result.success(
            mintSession(
                clientId = issued.clientId,
                clientName = issued.clientName,
                grantType = "authorization_code",
                grantedScopes = issued.grantedScopes
            )
        )
    }

    fun exchangeClientCredentials(
        clientId: String?,
        clientSecret: String?,
        requestedScopeRaw: String?
    ): Result<OAuthAuthorizedClient> {
        val policy = AppStateRegistry.config.value.oauthSecurity
        if (!policy.allowClientCredentialsGrant) {
            return Result.failure(SecurityException("client_credentials grant is disabled in Security Policy."))
        }
        val id = clientId?.trim().orEmpty()
        val client = registeredClients[id]
            ?: return Result.failure(SecurityException("Unknown client_id"))
        if (!client.enabled) {
            return Result.failure(SecurityException("OAuth client is disabled"))
        }
        if (client.clientType != OAuthClientType.CONFIDENTIAL) {
            return Result.failure(SecurityException("client_credentials requires a Confidential OAuth client"))
        }
        if (!verifyClientSecret(client, clientSecret)) {
            return Result.failure(SecurityException("Invalid client_secret"))
        }

        val scopes = resolveEffectiveScopes(
            requestedRaw = requestedScopeRaw,
            clientAllowed = client.allowedScopes,
            policyDefaults = policy.defaultScopes
        ) - OAuthScope.OFFLINE_ACCESS

        return Result.success(
            mintSession(
                clientId = client.clientId,
                clientName = client.clientName,
                grantType = "client_credentials",
                grantedScopes = scopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) }
            )
        )
    }

    fun exchangeRefreshToken(
        refreshToken: String,
        clientId: String? = null,
        clientSecret: String? = null
    ): Result<OAuthAuthorizedClient> {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val existing = activeTokens.values.firstOrNull {
            !it.refreshToken.isNullOrBlank() && constantTimeEquals(it.refreshToken, refreshToken)
        } ?: return Result.failure(IllegalArgumentException("Unknown or revoked refresh token"))

        if (!clientId.isNullOrBlank() && clientId != existing.clientId) {
            return Result.failure(SecurityException("client_id mismatch for refresh token"))
        }
        val registered = registeredClients[existing.clientId]
        if (registered != null) {
            if (!registered.enabled) {
                revokeClient(existing.clientId)
                return Result.failure(SecurityException("OAuth client is disabled"))
            }
            if (registered.clientType == OAuthClientType.CONFIDENTIAL && !verifyClientSecret(registered, clientSecret)) {
                return Result.failure(SecurityException("Invalid client_secret"))
            }
        }
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        if (System.currentTimeMillis() - existing.grantedAtMs > refreshMaxAgeMs) {
            activeTokens.remove(existing.accessToken)
            syncAuthorizedToUi()
            recordReauthNotice(
                clientId = existing.clientId,
                clientName = existing.clientName,
                tokenFingerprint = existing.tokenFingerprint,
                reason = "Refresh token expired — manual re-authentication required.",
                canReissueLocally = registeredClients[existing.clientId]?.enabled == true
            )
            return Result.failure(IllegalArgumentException("Refresh token expired"))
        }

        val now = System.currentTimeMillis()
        val keepSameToken = !policy.rotateRefreshTokens
        if (!keepSameToken) {
            activeTokens.remove(existing.accessToken)
        }
        val nextAccess = if (keepSameToken) existing.accessToken else "arc_at_${randomHex(24)}"
        val nextRefresh = if (keepSameToken) existing.refreshToken else "arc_rt_${randomHex(24)}"
        val updated = existing.copy(
            accessToken = nextAccess,
            refreshToken = nextRefresh,
            tokenFingerprint = "arc_at_••••${nextAccess.takeLast(6)}",
            grantedAtMs = now,
            expiresAtMs = now + policy.accessTokenTtlMinutes.toLong() * 60_000L
        )
        activeTokens[updated.accessToken] = updated
        clearReauthNotice(updated.clientId)
        syncAuthorizedToUi()
        return Result.success(updated)
    }

    /**
     * Refreshes an active OAuth 2.1 session directly by sessionId (used by the visual
     * expiration banner and Sessions tab). Enforces refresh-token presence & lifetime policy.
     */
    fun refreshSessionById(
        sessionId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Result<OAuthAuthorizedClient> {
        val existing = activeTokens.values.firstOrNull { it.sessionId == sessionId }
            ?: return Result.failure(IllegalArgumentException("OAuth session is no longer active."))
        val refreshToken = existing.refreshToken
            ?: return Result.failure(IllegalStateException("This session has no refresh token and requires manual re-authentication."))
        val policy = AppStateRegistry.config.value.oauthSecurity
        val registered = registeredClients[existing.clientId]
        if (registered != null && !registered.enabled) {
            revokeClient(existing.clientId)
            return Result.failure(SecurityException("OAuth client is disabled."))
        }
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        if (nowMs - existing.grantedAtMs > refreshMaxAgeMs) {
            activeTokens.remove(existing.accessToken)
            syncAuthorizedToUi()
            recordReauthNotice(
                clientId = existing.clientId,
                clientName = existing.clientName,
                tokenFingerprint = existing.tokenFingerprint,
                reason = "Refresh token expired — manual re-authentication required.",
                canReissueLocally = registered?.enabled == true
            )
            return Result.failure(IllegalStateException("Refresh token expired. Please re-authenticate manually."))
        }

        val keepSameToken = !policy.rotateRefreshTokens
        if (!keepSameToken) {
            activeTokens.remove(existing.accessToken)
        }
        val nextAccess = if (keepSameToken) existing.accessToken else "arc_at_${randomHex(24)}"
        val nextRefresh = if (keepSameToken) refreshToken else "arc_rt_${randomHex(24)}"
        val updated = existing.copy(
            accessToken = nextAccess,
            refreshToken = nextRefresh,
            tokenFingerprint = "arc_at_••••${nextAccess.takeLast(6)}",
            grantedAtMs = nowMs,
            expiresAtMs = nowMs + policy.accessTokenTtlMinutes.toLong() * 60_000L
        )
        activeTokens[updated.accessToken] = updated
        clearReauthNotice(updated.clientId)
        syncAuthorizedToUi()
        return Result.success(updated)
    }

    /**
     * One-tap session extension that pushes expiresAtMs forward without changing the
     * existing access/refresh token strings, keeping connected AI clients running smoothly.
     */
    fun extendSessionById(
        sessionId: String,
        extendMinutes: Long? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Result<OAuthAuthorizedClient> {
        val existing = activeTokens.values.firstOrNull { it.sessionId == sessionId }
            ?: return Result.failure(IllegalArgumentException("OAuth session is no longer active."))
        val policy = AppStateRegistry.config.value.oauthSecurity
        val registered = registeredClients[existing.clientId]
        if (registered != null && !registered.enabled) {
            revokeClient(existing.clientId)
            return Result.failure(SecurityException("OAuth client is disabled."))
        }
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        if (!existing.refreshToken.isNullOrBlank() && nowMs - existing.grantedAtMs > refreshMaxAgeMs) {
            return Result.failure(IllegalStateException("Refresh token expired. Please re-authenticate manually."))
        }
        val extensionMs = ((extendMinutes ?: maxOf(60L, policy.accessTokenTtlMinutes.toLong()))
            .coerceIn(15L, 24L * 60L)) * 60_000L
        val baseMs = maxOf(existing.expiresAtMs, nowMs)
        val maxExpiresAtMs = if (!existing.refreshToken.isNullOrBlank()) {
            existing.grantedAtMs + refreshMaxAgeMs
        } else {
            baseMs + extensionMs
        }
        val nextExpiresAtMs = minOf(baseMs + extensionMs, maxOf(maxExpiresAtMs, baseMs))
        val updated = existing.copy(expiresAtMs = nextExpiresAtMs)
        activeTokens[updated.accessToken] = updated
        clearReauthNotice(updated.clientId)
        syncAuthorizedToUi()
        return Result.success(updated)
    }

    /**
     * Rotates an active OAuth 2.1 session token pair immediately (revoking the old access token
     * and optionally rotating the refresh token per policy).
     */
    fun rotateSessionToken(sessionId: String): Result<OAuthAuthorizedClient> {
        val existing = activeTokens.values.firstOrNull { it.sessionId == sessionId }
            ?: return Result.failure(IllegalArgumentException("OAuth session is no longer active."))
        val policy = AppStateRegistry.config.value.oauthSecurity
        activeTokens.remove(existing.accessToken)
        val now = System.currentTimeMillis()
        val newAccess = "arc_at_${randomHex(24)}"
        val newRefresh = when {
            existing.refreshToken.isNullOrBlank() -> null
            policy.rotateRefreshTokens -> "arc_rt_${randomHex(24)}"
            else -> existing.refreshToken
        }
        val rotated = existing.copy(
            accessToken = newAccess,
            refreshToken = newRefresh,
            tokenFingerprint = "arc_at_••••${newAccess.takeLast(6)}",
            grantedAtMs = now,
            expiresAtMs = now + policy.accessTokenTtlMinutes.toLong() * 60_000L
        )
        activeTokens[rotated.accessToken] = rotated
        clearReauthNotice(rotated.clientId)
        syncAuthorizedToUi()
        return Result.success(rotated)
    }

    fun rotateAllActiveTokens(): Int {
        val snapshot = activeTokens.values.toList()
        var rotatedCount = 0
        for (session in snapshot) {
            if (rotateSessionToken(session.sessionId).isSuccess) {
                rotatedCount++
            }
        }
        return rotatedCount
    }

    /**
     * Proactively rotates expiring OAuth 2.1 sessions that have a valid refresh token
     * inside the configured lead window before expiry when auto-rotation is enabled.
     */
    fun autoRotateExpiringSessions(nowMs: Long = System.currentTimeMillis()): Int {
        val policy = AppStateRegistry.config.value.oauthSecurity
        if (!policy.autoRotateExpiringTokens) return 0
        val leadMs = policy.rotationLeadMinutes.coerceIn(5, 60).toLong() * 60_000L
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        var rotatedCount = 0
        for (session in activeTokens.values.toList()) {
            val hasValidRefresh = !session.refreshToken.isNullOrBlank() &&
                (nowMs - session.grantedAtMs) <= refreshMaxAgeMs
            val remainingMs = session.expiresAtMs - nowMs
            if (hasValidRefresh && remainingMs in 1L..leadMs) {
                if (refreshSessionById(session.sessionId, nowMs).isSuccess) {
                    rotatedCount++
                }
            }
        }
        return rotatedCount
    }

    /**
     * Scans active OAuth 2.1 sessions and transitions expired tokens into explicit
     * manual re-authentication notices so users are immediately alerted.
     */
    fun checkExpiredSessions(nowMs: Long = System.currentTimeMillis()): Int {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        var expiredCount = 0
        val snapshot = activeTokens.values.toList()
        for (session in snapshot) {
            if (nowMs >= session.expiresAtMs) {
                val hasValidRefresh = !session.refreshToken.isNullOrBlank() &&
                    (nowMs - session.grantedAtMs) <= refreshMaxAgeMs
                if (!hasValidRefresh) {
                    if (activeTokens.remove(session.accessToken) != null) {
                        expiredCount++
                    }
                    val reason = if (session.refreshToken.isNullOrBlank()) {
                        "Access token expired without offline_access refresh token — manual re-authentication required."
                    } else {
                        "Access and refresh tokens expired — manual re-authentication required."
                    }
                    recordReauthNotice(
                        clientId = session.clientId,
                        clientName = session.clientName,
                        tokenFingerprint = session.tokenFingerprint,
                        reason = reason,
                        canReissueLocally = registeredClients[session.clientId]?.enabled == true
                    )
                }
            }
        }
        if (expiredCount > 0) {
            syncAuthorizedToUi()
        }
        return expiredCount
    }

    /**
     * Starts manual re-authentication for a client whose token expired or cannot auto-refresh.
     * For registered enabled local clients, mints a fresh scoped session; for external PKCE
     * connectors (e.g. Claude.ai / ChatGPT), opens a fresh 2-digit on-device approval flow.
     */
    fun startManualReauthentication(clientId: String, clientName: String): Result<String> {
        val registered = registeredClients[clientId]
        if (registered != null && registered.enabled) {
            val minted = issueLocalScopedSession(clientId)
            return minted.map { session ->
                clearReauthNotice(clientId)
                "Re-authenticated ${session.clientName} with fresh token (${session.tokenFingerprint})."
            }
        }
        val policy = AppStateRegistry.config.value.oauthSecurity
        val challenge = computeS256("reauth_pkce_${randomHex(12)}")
        val redirectUri = registered?.redirectUris?.firstOrNull()
            ?: "https://claude.ai/api/mcp/auth_callback"
        return createAuthorizationRequest(
            clientId = clientId.ifBlank { "claude_ai_connector" },
            redirectUri = redirectUri,
            state = "reauth_${randomHex(4)}",
            codeChallenge = challenge,
            codeChallengeMethod = "S256",
            requestedScopeRaw = policy.defaultScopes.joinToString(" ") { it.id }
        ).map { req ->
            clearReauthNotice(clientId)
            "Manual re-authentication started for ${clientName.ifBlank { req.clientName }} (2-digit code ${req.verificationCode})."
        }
    }

    fun dismissReauthNotice(clientId: String) {
        if (reauthNotices.remove(clientId) != null) {
            syncReauthNoticesToUi()
        }
    }

    /**
     * Mints a genuine short-lived OAuth 2.1 access token (90 seconds remaining) so the user
     * can test live expiration countdown banners and manual re-authentication transitions.
     */
    fun issueShortLivedSessionForPreview(
        allowRefresh: Boolean = true,
        remainingSeconds: Long = 90L
    ): OAuthAuthorizedClient {
        val now = System.currentTimeMillis()
        val accessToken = "arc_at_${randomHex(24)}"
        val refreshToken = if (allowRefresh) "arc_rt_${randomHex(24)}" else null
        val scopes = if (allowRefresh) {
            setOf(OAuthScope.TOOLS_READ, OAuthScope.TOOLS_WRITE, OAuthScope.OFFLINE_ACCESS)
        } else {
            setOf(OAuthScope.TOOLS_READ, OAuthScope.TOOLS_WRITE)
        }
        val safeRemainingMs = (remainingSeconds.coerceIn(20L, 600L)) * 1000L
        val session = OAuthAuthorizedClient(
            sessionId = UUID.randomUUID().toString(),
            clientId = if (allowRefresh) "claude_ai_connector" else "mcp_m2m_agent",
            clientName = if (allowRefresh) "Claude.ai Connector" else "Headless MCP Client",
            accessToken = accessToken,
            refreshToken = refreshToken,
            grantType = if (allowRefresh) "authorization_code" else "client_credentials",
            grantedScopes = scopes,
            tokenFingerprint = "arc_at_••••${accessToken.takeLast(6)}",
            grantedAtMs = now - (10 * 60_000L - safeRemainingMs).coerceAtLeast(0L),
            expiresAtMs = now + safeRemainingMs,
            lastUsedAtMs = now,
            requestCount = 1
        )
        activeTokens[accessToken] = session
        clearReauthNotice(session.clientId)
        syncAuthorizedToUi()
        return session
    }

    fun issueLocalScopedSession(clientId: String): Result<OAuthAuthorizedClient> {
        val client = registeredClients[clientId]
            ?: return Result.failure(IllegalArgumentException("OAuth client not found."))
        if (!client.enabled) {
            return Result.failure(IllegalStateException("Enable this client before issuing a session token."))
        }
        val policy = AppStateRegistry.config.value.oauthSecurity
        val scopes = (client.allowedScopes intersect policy.defaultScopes).ifEmpty { client.allowedScopes }
        return Result.success(
            mintSession(
                clientId = client.clientId,
                clientName = client.clientName,
                grantType = if (client.clientType == OAuthClientType.CONFIDENTIAL) "client_credentials" else "local_issued",
                grantedScopes = scopes
            )
        )
    }

    fun validateAccessToken(token: String): OAuthAuthorizedClient? {
        var session = activeTokens[token] ?: return null
        val now = System.currentTimeMillis()
        if (now > session.expiresAtMs) {
            val policy = AppStateRegistry.config.value.oauthSecurity
            val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
            val hasValidRefresh = !session.refreshToken.isNullOrBlank() &&
                (now - session.grantedAtMs) <= refreshMaxAgeMs
            if (hasValidRefresh && policy.autoRotateExpiringTokens && !policy.rotateRefreshTokens) {
                // Seamlessly extend the same token so connected AI clients are never halted mid-run.
                session = session.copy(
                    grantedAtMs = now,
                    expiresAtMs = now + policy.accessTokenTtlMinutes.toLong() * 60_000L
                )
                activeTokens[token] = session
                clearReauthNotice(session.clientId)
            } else {
                if (!hasValidRefresh) {
                    activeTokens.remove(token)
                    syncAuthorizedToUi()
                    recordReauthNotice(
                        clientId = session.clientId,
                        clientName = session.clientName,
                        tokenFingerprint = session.tokenFingerprint,
                        reason = "Rejected expired access token — manual re-authentication required.",
                        canReissueLocally = registeredClients[session.clientId]?.enabled == true
                    )
                }
                return null
            }
        }
        val registered = registeredClients[session.clientId]
        if (registered != null && !registered.enabled) {
            activeTokens.remove(token)
            syncAuthorizedToUi()
            return null
        }
        val touched = session.copy(
            lastUsedAtMs = now,
            requestCount = session.requestCount + 1
        )
        activeTokens[token] = touched
        syncAuthorizedToUi()
        return touched
    }

    fun revokeSession(sessionId: String): Boolean {
        val match = activeTokens.values.firstOrNull { it.sessionId == sessionId } ?: return false
        val removed = activeTokens.remove(match.accessToken) != null
        if (removed) syncAuthorizedToUi()
        return removed
    }

    fun revokeToken(rawToken: String): Boolean {
        if (rawToken.isBlank()) return false
        val direct = activeTokens.remove(rawToken)
        if (direct != null) {
            syncAuthorizedToUi()
            return true
        }
        val byRefresh = activeTokens.values.firstOrNull {
            !it.refreshToken.isNullOrBlank() && constantTimeEquals(it.refreshToken, rawToken)
        }
        if (byRefresh != null) {
            activeTokens.remove(byRefresh.accessToken)
            syncAuthorizedToUi()
            return true
        }
        return false
    }

    fun revokeClient(clientId: String): Int {
        val toRemove = activeTokens.values.filter { it.clientId == clientId }.map { it.accessToken }
        toRemove.forEach { activeTokens.remove(it) }
        if (toRemove.isNotEmpty()) syncAuthorizedToUi()
        return toRemove.size
    }

    fun revokeAllSessions(): Int {
        val count = activeTokens.size
        activeTokens.clear()
        authCodes.clear()
        syncAuthorizedToUi()
        return count
    }

    fun simulateDemoApprovalRequest() {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val demoChallenge = computeS256("demo_pkce_verifier_${randomHex(8)}")
        createAuthorizationRequest(
            clientId = "claude_ai_connector",
            redirectUri = "https://claude.ai/api/mcp/auth_callback",
            state = "demo_state_${randomHex(4)}",
            codeChallenge = demoChallenge,
            codeChallengeMethod = "S256",
            requestedScopeRaw = policy.defaultScopes.joinToString(" ") { it.id }
        )
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    private fun mintSession(
        clientId: String,
        clientName: String,
        grantType: String,
        grantedScopes: Set<OAuthScope>
    ): OAuthAuthorizedClient {
        val policy = AppStateRegistry.config.value.oauthSecurity
        val now = System.currentTimeMillis()
        val accessToken = "arc_at_${randomHex(24)}"
        val refreshToken = if (OAuthScope.OFFLINE_ACCESS in grantedScopes && grantType != "client_credentials") {
            "arc_rt_${randomHex(24)}"
        } else {
            null
        }
        val authorized = OAuthAuthorizedClient(
            sessionId = UUID.randomUUID().toString(),
            clientId = clientId,
            clientName = clientName,
            accessToken = accessToken,
            refreshToken = refreshToken,
            grantType = grantType,
            grantedScopes = grantedScopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) },
            tokenFingerprint = "arc_at_••••${accessToken.takeLast(6)}",
            grantedAtMs = now,
            expiresAtMs = now + policy.accessTokenTtlMinutes.toLong() * 60_000L,
            lastUsedAtMs = null,
            requestCount = 0
        )
        activeTokens[accessToken] = authorized
        clearReauthNotice(clientId)
        syncAuthorizedToUi()
        return authorized
    }

    private fun verifyClientSecret(client: OAuthClientCredential, providedSecret: String?): Boolean {
        val expectedHash = client.clientSecretHash ?: return false
        if (providedSecret.isNullOrBlank()) return false
        return constantTimeEquals(sha256Hex(providedSecret.trim()), expectedHash)
    }

    private fun resolveEffectiveScopes(
        requestedRaw: String?,
        clientAllowed: Set<OAuthScope>?,
        policyDefaults: Set<OAuthScope>
    ): Set<OAuthScope> {
        val ceiling = if (clientAllowed != null) {
            (clientAllowed intersect policyDefaults).ifEmpty { setOf(OAuthScope.TOOLS_READ) }
        } else {
            policyDefaults.ifEmpty { setOf(OAuthScope.TOOLS_READ) }
        }
        val requested = OAuthScope.parseScopeString(requestedRaw)
        return if (requested.isEmpty()) {
            ceiling
        } else {
            (requested intersect ceiling).ifEmpty { setOf(OAuthScope.TOOLS_READ) intersect ceiling }
        }
    }

    private fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun computeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun inferClientName(clientId: String, redirectUri: String): String {
        val combined = "$clientId $redirectUri".lowercase()
        return when {
            "claude" in combined || "anthropic" in combined -> "Claude.ai Connector"
            "openai" in combined || "chatgpt" in combined -> "ChatGPT Connector"
            "gemini" in combined || "google" in combined -> "Gemini Client"
            "cursor" in combined -> "Cursor IDE"
            else -> clientId.take(24)
        }
    }

    private fun randomHex(bytes: Int): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }

    private fun recordReauthNotice(
        clientId: String,
        clientName: String,
        tokenFingerprint: String,
        reason: String,
        canReissueLocally: Boolean
    ) {
        reauthNotices[clientId] = OAuthReauthNotice(
            clientId = clientId,
            clientName = clientName,
            tokenFingerprint = tokenFingerprint,
            reason = reason,
            expiredAtMs = System.currentTimeMillis(),
            canReissueLocally = canReissueLocally
        )
        syncReauthNoticesToUi()
    }

    private fun clearReauthNotice(clientId: String) {
        if (reauthNotices.remove(clientId) != null) {
            syncReauthNoticesToUi()
        }
    }

    private fun syncPendingToUi() {
        AppStateRegistry.setPendingApprovals(
            pendingApprovals.values.sortedByDescending { it.createdAtMs }
        )
    }

    private fun syncAuthorizedToUi() {
        val sorted = activeTokens.values.sortedByDescending { it.grantedAtMs }
        AppStateRegistry.setAuthorizedClients(sorted)
        onSessionsChanged?.invoke(sorted)
    }

    private fun syncRegisteredClientsToUi() {
        AppStateRegistry.setRegisteredOAuthClients(
            registeredClients.values.sortedByDescending { it.createdAtMs }
        )
    }

    private fun syncReauthNoticesToUi() {
        AppStateRegistry.setOAuthReauthNotices(
            reauthNotices.values.sortedByDescending { it.expiredAtMs }
        )
    }
}
