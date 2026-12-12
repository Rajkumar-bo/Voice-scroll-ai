package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.remoteMcpDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "remote_mcp_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PORT = intPreferencesKey("server_port")
        val BIND_ALL = booleanPreferencesKey("bind_all_interfaces")
        val AUTH_MODE = stringPreferencesKey("auth_mode")
        val BEARER_TOKEN = stringPreferencesKey("bearer_token")
        val TUNNEL_MODE = stringPreferencesKey("tunnel_mode")
        val CUSTOM_PUBLIC_URL = stringPreferencesKey("custom_public_url")
        val TUNNEL_SUBDOMAIN = stringPreferencesKey("tunnel_subdomain")
        val TOKEN_OPTIMIZATION = stringPreferencesKey("token_optimization")
        val READ_ONLY_MODE = booleanPreferencesKey("read_only_mode")
        val DISABLED_TOOLS = stringSetPreferencesKey("disabled_tools")

        val PRIVACY_ENABLED = booleanPreferencesKey("privacy_enabled")
        val PRIVACY_RESTORE = booleanPreferencesKey("privacy_restore_on_type")
        val PRIVACY_CATEGORIES = stringSetPreferencesKey("privacy_categories")
        val PRIVACY_KEYWORDS = stringPreferencesKey("privacy_keywords_csv")

        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val CLAUDE_API_KEY = stringPreferencesKey("claude_api_key")
        val CLAUDE_MODEL = stringPreferencesKey("claude_model")
        val OPENAI_API_KEY = stringPreferencesKey("openai_api_key")
        val OPENAI_MODEL = stringPreferencesKey("openai_model")

        val GITHUB_UPDATE_REPO = stringPreferencesKey("github_update_repo")
        val GITHUB_UPDATE_TOKEN = stringPreferencesKey("github_update_token")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }

    val configFlow: Flow<ServerConfig> = context.remoteMcpDataStore.data.map { prefs ->
        val defaultToken = prefs[Keys.BEARER_TOKEN]
            ?: "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val authMode = prefs[Keys.AUTH_MODE]?.let { runCatching { AuthMode.valueOf(it) }.getOrNull() }
            ?: AuthMode.OAUTH_2_1
        val tunnelMode = prefs[Keys.TUNNEL_MODE]?.let { runCatching { TunnelMode.valueOf(it) }.getOrNull() }
            ?: TunnelMode.BUILT_IN_HTTPS
        val tokenOpt = prefs[Keys.TOKEN_OPTIMIZATION]
            ?.let { runCatching { TokenOptimizationLevel.valueOf(it) }.getOrNull() }
            ?: TokenOptimizationLevel.BALANCED
        val categories = prefs[Keys.PRIVACY_CATEGORIES]?.mapNotNull { id ->
            PiiCategory.entries.find { it.id == id }
        }?.toSet() ?: PiiCategory.entries.toSet()
        val keywords = prefs[Keys.PRIVACY_KEYWORDS]
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val provider = prefs[Keys.AI_PROVIDER]?.let { id ->
            AiProvider.entries.find { it.id == id }
        } ?: AiProvider.GEMINI_BUILT_IN

        ServerConfig(
            port = (prefs[Keys.PORT] ?: 8080).coerceIn(1024, 65535),
            bindAllInterfaces = prefs[Keys.BIND_ALL] ?: true,
            authMode = authMode,
            bearerToken = defaultToken,
            tunnelMode = tunnelMode,
            customPublicUrl = prefs[Keys.CUSTOM_PUBLIC_URL] ?: "",
            tunnelSubdomain = prefs[Keys.TUNNEL_SUBDOMAIN] ?: "",
            tokenOptimization = tokenOpt,
            readOnlyMode = prefs[Keys.READ_ONLY_MODE] ?: false,
            disabledTools = prefs[Keys.DISABLED_TOOLS] ?: emptySet(),
            privacy = PrivacySettings(
                enabled = prefs[Keys.PRIVACY_ENABLED] ?: true,
                restoreOnType = prefs[Keys.PRIVACY_RESTORE] ?: true,
                enabledCategories = categories,
                customKeywords = keywords
            ),
            activeAiProvider = provider,
            claudeApiKey = prefs[Keys.CLAUDE_API_KEY] ?: "",
            claudeModel = prefs[Keys.CLAUDE_MODEL] ?: "claude-sonnet-4-20250514",
            openAiApiKey = prefs[Keys.OPENAI_API_KEY] ?: "",
            openAiModel = prefs[Keys.OPENAI_MODEL] ?: "gpt-4o-mini",
            githubUpdateRepo = (prefs[Keys.GITHUB_UPDATE_REPO] ?: "").ifBlank { BuildConfig.DEFAULT_GITHUB_REPO },
            githubUpdateToken = prefs[Keys.GITHUB_UPDATE_TOKEN] ?: "",
            autoCheckUpdatesOnLaunch = prefs[Keys.AUTO_CHECK_UPDATES] ?: true
        )
    }

    suspend fun ensureInitialized(): ServerConfig {
        val current = context.remoteMcpDataStore.data.first()
        if (current[Keys.BEARER_TOKEN] == null) {
            val generated = "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
            context.remoteMcpDataStore.edit { it[Keys.BEARER_TOKEN] = generated }
        }
        val config = configFlow.first()
        AppStateRegistry.updateConfig(config)
        return config
    }

    suspend fun saveConfig(transform: (ServerConfig) -> ServerConfig) {
        val current = configFlow.first()
        val updated = transform(current)
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.PORT] = updated.port.coerceIn(1024, 65535)
            prefs[Keys.BIND_ALL] = updated.bindAllInterfaces
            prefs[Keys.AUTH_MODE] = updated.authMode.name
            prefs[Keys.BEARER_TOKEN] = updated.bearerToken
            prefs[Keys.TUNNEL_MODE] = updated.tunnelMode.name
            prefs[Keys.CUSTOM_PUBLIC_URL] = updated.customPublicUrl
            prefs[Keys.TUNNEL_SUBDOMAIN] = updated.tunnelSubdomain
            prefs[Keys.TOKEN_OPTIMIZATION] = updated.tokenOptimization.name
            prefs[Keys.READ_ONLY_MODE] = updated.readOnlyMode
            prefs[Keys.DISABLED_TOOLS] = updated.disabledTools
            prefs[Keys.PRIVACY_ENABLED] = updated.privacy.enabled
            prefs[Keys.PRIVACY_RESTORE] = updated.privacy.restoreOnType
            prefs[Keys.PRIVACY_CATEGORIES] = updated.privacy.enabledCategories.map { it.id }.toSet()
            prefs[Keys.PRIVACY_KEYWORDS] = updated.privacy.customKeywords.joinToString("\n")
            prefs[Keys.AI_PROVIDER] = updated.activeAiProvider.id
            prefs[Keys.CLAUDE_API_KEY] = updated.claudeApiKey
            prefs[Keys.CLAUDE_MODEL] = updated.claudeModel
            prefs[Keys.OPENAI_API_KEY] = updated.openAiApiKey
            prefs[Keys.OPENAI_MODEL] = updated.openAiModel
            prefs[Keys.GITHUB_UPDATE_REPO] = updated.githubUpdateRepo
            prefs[Keys.GITHUB_UPDATE_TOKEN] = updated.githubUpdateToken
            prefs[Keys.AUTO_CHECK_UPDATES] = updated.autoCheckUpdatesOnLaunch
        }
        AppStateRegistry.updateConfig(updated)
    }

    suspend fun regenerateBearerToken(): String {
        val fresh = "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        saveConfig { it.copy(bearerToken = fresh) }
        return fresh
    }
}
