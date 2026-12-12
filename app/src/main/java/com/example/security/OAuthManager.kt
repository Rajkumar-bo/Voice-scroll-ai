package com.example.security

import android.util.Base64
import com.example.data.AppStateRegistry
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthPendingApproval
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * On-device OAuth 2.1 + PKCE (S256) + Dynamic Client Registration manager with
 * 2-digit on-device approval verification matching ARC MCP for Claude.ai and ChatGPT Connectors.
 */
object OAuthManager {

    private data class RegisteredClient(
        val clientId: String,
        val clientName: String,
        val redirectUris: List<String>
    )

    private data class IssuedAuthCode(
        val code: String,
        val clientId: String,
        val clientName: String,
        val redirectUri: String,
        val codeChallenge: String?,
        val codeChallengeMethod: String?,
        val expiresAtMs: Long
    )

    private val secureRandom = SecureRandom()
    private val registeredClients = ConcurrentHashMap<String, RegisteredClient>()
    private val pendingApprovals = ConcurrentHashMap<String, OAuthPendingApproval>()
    private val approvalDecisions = ConcurrentHashMap<String, String>() // requestId -> "APPROVED:<code>" or "DENIED"
    private val authCodes = ConcurrentHashMap<String, IssuedAuthCode>()
    private val activeTokens = ConcurrentHashMap<String, OAuthAuthorizedClient>()

    fun registerClient(clientName: String, redirectUris: List<String>): Pair<String, String> {
        val clientId = "mcp_client_${randomHex(8)}"
        val resolvedName = clientName.ifBlank { "External MCP Client" }
        registeredClients[clientId] = RegisteredClient(clientId, resolvedName, redirectUris)
        return clientId to resolvedName
    }

    fun createAuthorizationRequest(
        clientId: String,
        redirectUri: String,
        state: String?,
        codeChallenge: String?,
        codeChallengeMethod: String?
    ): OAuthPendingApproval {
        val requestId = UUID.randomUUID().toString()
        val twoDigitCode = "%02d".format(secureRandom.nextInt(100))
        val clientName = registeredClients[clientId]?.clientName ?: inferClientName(clientId, redirectUri)

        val request = OAuthPendingApproval(
            requestId = requestId,
            clientId = clientId,
            clientName = clientName,
            redirectUri = redirectUri,
            state = state,
            codeChallenge = codeChallenge,
            codeChallengeMethod = codeChallengeMethod,
            verificationCode = twoDigitCode
        )
        pendingApprovals[requestId] = request
        syncPendingToUi()
        return request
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

    /**
     * Polled by the OAuth consent page to detect when the phone user approves or denies.
     * Returns null if still pending, "DENIED" if denied, or redirect URL with auth code if approved.
     */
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

    fun getPendingRequest(requestId: String): OAuthPendingApproval? = pendingApprovals[requestId]

    fun exchangeCodeForToken(
        code: String,
        clientId: String?,
        codeVerifier: String?
    ): Result<OAuthAuthorizedClient> {
        val issued = authCodes.remove(code)
            ?: return Result.failure(IllegalArgumentException("Invalid or expired authorization code"))

        if (System.currentTimeMillis() > issued.expiresAtMs) {
            return Result.failure(IllegalArgumentException("Authorization code expired"))
        }
        if (!clientId.isNullOrBlank() && clientId != issued.clientId) {
            return Result.failure(IllegalArgumentException("client_id mismatch"))
        }
        if (!issued.codeChallenge.isNullOrBlank()) {
            if (codeVerifier.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("Missing PKCE code_verifier"))
            }
            val method = issued.codeChallengeMethod ?: "S256"
            val valid = when (method.uppercase()) {
                "S256" -> computeS256(codeVerifier) == issued.codeChallenge
                "PLAIN" -> codeVerifier == issued.codeChallenge
                else -> false
            }
            if (!valid) {
                return Result.failure(IllegalArgumentException("PKCE code_verifier validation failed"))
            }
        }

        val accessToken = "arc_at_${randomHex(24)}"
        val refreshToken = "arc_rt_${randomHex(24)}"
        val authorized = OAuthAuthorizedClient(
            clientId = issued.clientId,
            clientName = issued.clientName,
            accessToken = accessToken,
            refreshToken = refreshToken
        )
        activeTokens[accessToken] = authorized
        syncAuthorizedToUi()
        return Result.success(authorized)
    }

    fun exchangeRefreshToken(refreshToken: String): Result<OAuthAuthorizedClient> {
        val existing = activeTokens.values.firstOrNull { it.refreshToken == refreshToken }
            ?: return Result.failure(IllegalArgumentException("Unknown refresh token"))
        activeTokens.remove(existing.accessToken)
        val rotated = existing.copy(
            accessToken = "arc_at_${randomHex(24)}",
            refreshToken = "arc_rt_${randomHex(24)}",
            grantedAtMs = System.currentTimeMillis()
        )
        activeTokens[rotated.accessToken] = rotated
        syncAuthorizedToUi()
        return Result.success(rotated)
    }

    fun validateAccessToken(token: String): OAuthAuthorizedClient? = activeTokens[token]

    fun revokeClient(clientId: String) {
        val toRemove = activeTokens.values.filter { it.clientId == clientId }.map { it.accessToken }
        toRemove.forEach { activeTokens.remove(it) }
        syncAuthorizedToUi()
    }

    fun simulateDemoApprovalRequest() {
        createAuthorizationRequest(
            clientId = "claude_ai_connector",
            redirectUri = "https://claude.ai/api/mcp/auth_callback",
            state = "demo_state_${randomHex(4)}",
            codeChallenge = null,
            codeChallengeMethod = null
        )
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
}
