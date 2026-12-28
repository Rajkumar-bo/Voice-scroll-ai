package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthScope
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class TokenVaultStatus(
    val isEncrypted: Boolean = true,
    val backedByAndroidKeystore: Boolean = true,
    val algorithm: String = "AES-256-GCM",
    val keyVersion: Int = 1,
    val persistedSessionCount: Int = 0,
    val lastKeyRotationAtMs: Long? = null,
    val lastTokenRotationAtMs: Long? = null
)

/**
 * Hardware-backed Android Keystore (AES-256-GCM) vault for encrypting persisted
 * OAuth 2.1 access/refresh token sessions and supporting versioned master-key rotation.
 */
object EncryptedTokenVault {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS_PREFIX = "remote_mcp_oauth_vault_v"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private data class KeyResolution(
        val key: SecretKey,
        val hardwareKeystore: Boolean
    )

    @Volatile
    private var lastKnownHardwareKeystore: Boolean = true

    fun isHardwareKeystoreActive(): Boolean = lastKnownHardwareKeystore

    fun encrypt(plaintext: String, keyVersion: Int = 1): Pair<String, Boolean> {
        val safeVer = keyVersion.coerceAtLeast(1)
        val resolved = getOrCreateKey(safeVer)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, resolved.key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val cipherB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "v$safeVer:$ivB64:$cipherB64" to resolved.hardwareKeystore
    }

    fun decrypt(blob: String): String? {
        if (blob.isBlank()) return null
        val parts = blob.split(":")
        if (parts.size != 3 || !parts[0].startsWith("v")) return null
        val keyVersion = parts[0].removePrefix("v").toIntOrNull()?.coerceAtLeast(1) ?: return null
        val iv = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return null
        val ciphertext = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return null
        return runCatching {
            val resolved = getExistingOrFallbackKey(keyVersion)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, resolved.key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private const val ENCRYPTED_SECRET_PREFIX = "enc:"

    /**
     * Encrypts a sensitive credential (tunnel auth token, bearer token, API key) using the
     * Android Keystore AES-256-GCM key. Blank strings remain blank.
     */
    fun encryptSecretIfNeeded(plaintext: String, keyVersion: Int = 1): String {
        val clean = plaintext.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith(ENCRYPTED_SECRET_PREFIX)) return clean
        val (blob, _) = encrypt(clean, keyVersion)
        return "$ENCRYPTED_SECRET_PREFIX$blob"
    }

    /**
     * Decrypts a prefixed secret blob stored in Preferences; transparently falls back to
     * raw plaintext if migrating from an older unencrypted preference entry.
     */
    fun decryptSecretOrPlaintext(stored: String?): String {
        val clean = stored?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        if (!clean.startsWith(ENCRYPTED_SECRET_PREFIX)) return clean
        val blob = clean.removePrefix(ENCRYPTED_SECRET_PREFIX)
        return decrypt(blob).orEmpty()
    }

    /**
     * Rotates the vault master key to [currentVersion + 1], re-encrypts [sessions],
     * removes the retired Keystore alias, and returns (newEncryptedBlob, newVersion, hardwareBacked).
     */
    fun rotateMasterKeyAndReencrypt(
        currentVersion: Int,
        sessions: List<OAuthAuthorizedClient>
    ): Triple<String, Int, Boolean> {
        val prevVer = currentVersion.coerceAtLeast(1)
        val nextVer = prevVer + 1
        val serialized = encodeSessionsJson(sessions)
        val (encrypted, hw) = encrypt(serialized, nextVer)
        deleteKeyAliasQuietly(prevVer)
        return Triple(encrypted, nextVer, hw)
    }

    fun encodeSessionsJson(sessions: List<OAuthAuthorizedClient>): String {
        val arr = JSONArray()
        sessions.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("sessionId", s.sessionId)
                    put("clientId", s.clientId)
                    put("clientName", s.clientName)
                    put("accessToken", s.accessToken)
                    if (!s.refreshToken.isNullOrBlank()) put("refreshToken", s.refreshToken)
                    put("grantType", s.grantType)
                    put("grantedScopes", JSONArray(s.grantedScopes.map { it.id }))
                    put("tokenFingerprint", s.tokenFingerprint)
                    put("grantedAtMs", s.grantedAtMs)
                    put("expiresAtMs", s.expiresAtMs)
                    s.lastUsedAtMs?.let { put("lastUsedAtMs", it) }
                    put("requestCount", s.requestCount)
                }
            )
        }
        return arr.toString()
    }

    fun decodeSessionsJson(rawJson: String): List<OAuthAuthorizedClient> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sessionId = obj.optString("sessionId").trim()
                    val accessToken = obj.optString("accessToken").trim()
                    if (sessionId.isEmpty() || accessToken.isEmpty()) continue
                    val scopesArr = obj.optJSONArray("grantedScopes")
                    val scopes = linkedSetOf<OAuthScope>()
                    if (scopesArr != null) {
                        for (j in 0 until scopesArr.length()) {
                            OAuthScope.fromId(scopesArr.optString(j))?.let { scopes.add(it) }
                        }
                    }
                    add(
                        OAuthAuthorizedClient(
                            sessionId = sessionId,
                            clientId = obj.optString("clientId").ifBlank { "external_client" },
                            clientName = obj.optString("clientName").ifBlank { "MCP Client" },
                            accessToken = accessToken,
                            refreshToken = obj.optString("refreshToken").ifBlank { null },
                            grantType = obj.optString("grantType").ifBlank { "authorization_code" },
                            grantedScopes = scopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) },
                            tokenFingerprint = obj.optString("tokenFingerprint")
                                .ifBlank { "arc_at_••••${accessToken.takeLast(6)}" },
                            grantedAtMs = obj.optLong("grantedAtMs", System.currentTimeMillis()),
                            expiresAtMs = obj.optLong("expiresAtMs", System.currentTimeMillis() + 3_600_000L),
                            lastUsedAtMs = if (obj.has("lastUsedAtMs") && !obj.isNull("lastUsedAtMs")) {
                                obj.optLong("lastUsedAtMs")
                            } else {
                                null
                            },
                            requestCount = obj.optInt("requestCount", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun getOrCreateKey(version: Int): KeyResolution {
        val alias = "$KEY_ALIAS_PREFIX$version"
        val keystoreRes = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) {
                KeyResolution(existing, true)
            } else {
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
                keyGen.init(spec)
                KeyResolution(keyGen.generateKey(), true)
            }
        }.getOrNull()

        if (keystoreRes != null) {
            lastKnownHardwareKeystore = true
            return keystoreRes
        }
        lastKnownHardwareKeystore = false
        return KeyResolution(deriveSoftwareFallbackKey(alias), false)
    }

    private fun getExistingOrFallbackKey(version: Int): KeyResolution {
        val alias = "$KEY_ALIAS_PREFIX$version"
        val keystoreRes = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            if (existing != null) KeyResolution(existing, true) else null
        }.getOrNull()
        if (keystoreRes != null) {
            lastKnownHardwareKeystore = true
            return keystoreRes
        }
        lastKnownHardwareKeystore = false
        return KeyResolution(deriveSoftwareFallbackKey(alias), false)
    }

    private fun deleteKeyAliasQuietly(version: Int) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val alias = "$KEY_ALIAS_PREFIX$version"
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    private fun deriveSoftwareFallbackKey(alias: String): SecretKey {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("android-remote-mcp-vault:$alias".toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }
}
