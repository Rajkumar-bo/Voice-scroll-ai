package com.example.security

import android.util.Base64
import com.example.data.AppStateRegistry
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthClientCredential
import com.example.data.OAuthClientType
import com.example.data.OAuthPendingApproval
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

    fun loadPersistedClients(clients: List<OAuthClientCredential>) {
        clients.forEach { c ->
            registeredClients.putIfAbsent(c.clientId, c)
        }
        syncRegisteredClientsToUi()
    }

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
            revokeClient(clientId)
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
            return Result.failure(IllegalArgumentException("Refresh token expired"))
        }

        activeTokens.remove(existing.accessToken)
        val now = System.currentTimeMillis()
        val newAccess = "arc_at_${randomHex(24)}"
        val newRefresh = if (policy.rotateRefreshTokens) "arc_rt_${randomHex(24)}" else existing.refreshToken
        val rotated = existing.copy(
            accessToken = newAccess,
            refreshToken = newRefresh,
            tokenFingerprint = "arc_at_••••${newAccess.takeLast(6)}",
            grantedAtMs = now,
            expiresAtMs = now + policy.accessTokenTtlMinutes.toLong() * 60_000L
        )
        activeTokens[rotated.accessToken] = rotated
        syncAuthorizedToUi()
        return Result.success(rotated)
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
        val session = activeTokens[token] ?: return null
        val now = System.currentTimeMillis()
        if (now > session.expiresAtMs) {
            activeTokens.remove(token)
            syncAuthorizedToUi()
            return null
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

    private fun syncPendingToUi() {
        AppStateRegistry.setPendingApprovals(
            pendingApprovals.values.sortedByDescending { it.createdAtMs }
        )
    }

    private fun syncAuthorizedToUi() {
        AppStateRegistry.setAuthorizedClients(
            activeTokens.values.sortedByDescending { it.grantedAtMs }
        )
    }

    private fun syncRegisteredClientsToUi() {
        AppStateRegistry.setRegisteredOAuthClients(
            registeredClients.values.sortedByDescending { it.createdAtMs }
        )
    }
}
