package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.playbook.FlowchartAudioDefaults
import com.example.playbook.FlowchartAudioSoundPack
import com.example.security.EncryptedTokenVault
import com.example.security.TokenVaultStatus
import com.example.service.ServerPersistenceHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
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
        val SKIPPED_UPDATE_TAG = stringPreferencesKey("skipped_update_tag")

        val OAUTH_DEFAULT_SCOPES = stringSetPreferencesKey("oauth_default_scopes")
        val OAUTH_REQUIRE_PKCE = booleanPreferencesKey("oauth_require_pkce_s256")
        val OAUTH_ALLOW_DCR = booleanPreferencesKey("oauth_allow_dcr")
        val OAUTH_ALLOW_CLIENT_CREDS = booleanPreferencesKey("oauth_allow_client_creds")
        val OAUTH_ACCESS_TTL_MIN = intPreferencesKey("oauth_access_ttl_minutes")
        val OAUTH_REFRESH_TTL_DAYS = intPreferencesKey("oauth_refresh_ttl_days")
        val OAUTH_ROTATE_REFRESH = booleanPreferencesKey("oauth_rotate_refresh")
        val OAUTH_ENCRYPT_VAULT = booleanPreferencesKey("oauth_encrypt_vault")
        val OAUTH_AUTO_ROTATE_EXPIRING = booleanPreferencesKey("oauth_auto_rotate_expiring")
        val OAUTH_ROTATION_LEAD_MIN = intPreferencesKey("oauth_rotation_lead_min")
        val OAUTH_ROTATION_SCHEDULE_DAYS = intPreferencesKey("oauth_rotation_schedule_days")
        val OAUTH_VAULT_KEY_VERSION = intPreferencesKey("oauth_vault_key_version")
        val OAUTH_LAST_KEY_ROTATION_MS = longPreferencesKey("oauth_last_key_rotation_ms")
        val OAUTH_LAST_TOKEN_ROTATION_MS = longPreferencesKey("oauth_last_token_rotation_ms")
        val OAUTH_ENCRYPTED_SESSIONS_BLOB = stringPreferencesKey("oauth_encrypted_sessions_blob")
        val OAUTH_CLIENTS_JSON = stringPreferencesKey("oauth_registered_clients_json")

        val GESTURE_AUDIO_ENABLED = booleanPreferencesKey("gesture_audio_enabled")
        val GESTURE_HAPTICS_ENABLED = booleanPreferencesKey("gesture_haptics_enabled")
        val GESTURE_HAPTIC_INTENSITY = floatPreferencesKey("gesture_haptic_intensity")
        val GESTURE_CLICK_FREQUENCY_HZ = intPreferencesKey("gesture_click_frequency_hz")
        val SCREEN_GESTURE_OVERLAY_ENABLED = booleanPreferencesKey("screen_gesture_overlay_enabled")
        val GESTURE_TRAILS_ENABLED = booleanPreferencesKey("gesture_trails_enabled")
        val MOUNTED_PHONE_FOLDERS_JSON = stringPreferencesKey("mounted_phone_folders_json")
        val MOUNTED_PHONE_FILES_JSON = stringPreferencesKey("mounted_phone_files_json")
        val DEVICE_DOWNLOADS_INDEX_JSON = stringPreferencesKey("device_downloads_index_json")

        val TERMUX_BRIDGE_ENABLED = booleanPreferencesKey("termux_bridge_enabled")
        val TERMUX_BRIDGE_PORT = intPreferencesKey("termux_bridge_port")
        val TERMUX_BRIDGE_TOKEN = stringPreferencesKey("termux_bridge_token")

        val RENDERER_3D_PRESET = stringPreferencesKey("downloads_3d_lighting_preset")
        val RENDERER_3D_KEY_LIGHT = floatPreferencesKey("downloads_3d_key_light")
        val RENDERER_3D_AZIMUTH = floatPreferencesKey("downloads_3d_light_azimuth")
        val RENDERER_3D_AMBIENT = floatPreferencesKey("downloads_3d_ambient_glow")
        val RENDERER_3D_ORBIT_SENS = floatPreferencesKey("downloads_3d_orbit_sensitivity")
        val RENDERER_3D_AUTO_ORBIT = booleanPreferencesKey("downloads_3d_auto_orbit")

        val TERMUX_COMMAND_HISTORY_JSON = stringPreferencesKey("termux_command_history_json")
        val CONTINUOUS_SERVER_ENABLED = booleanPreferencesKey("continuous_server_enabled")
        val START_ON_BOOT_ENABLED = booleanPreferencesKey("start_on_boot_enabled")
        val CONTINUOUS_ACCESSIBILITY_ENABLED = booleanPreferencesKey("continuous_accessibility_enabled")
        val LOCK_SERVER_URL = booleanPreferencesKey("lock_server_url")
        val AUTO_START_TUNNEL_ON_LAUNCH = booleanPreferencesKey("auto_start_tunnel_on_launch")
        val AUTO_COPY_CLAUDE_URL_ON_CONNECT = booleanPreferencesKey("auto_copy_claude_url_on_connect")
        val UNIVERSAL_SINGLE_URL_MODE = booleanPreferencesKey("universal_single_url_mode")
        val CONNECTOR_LINK_AUDIO_ENABLED = booleanPreferencesKey("connector_link_audio_enabled")
        val CONNECTOR_LINK_HAPTICS_ENABLED = booleanPreferencesKey("connector_link_haptics_enabled")
        val GESTURE_MACROS_JSON = stringPreferencesKey("gesture_macros_json")
        val GESTURE_MACRO_RUN_HISTORY_JSON = stringPreferencesKey("gesture_macro_run_history_json")
        val MACRO_LATENCY_WARNING_ENABLED = booleanPreferencesKey("macro_latency_warning_enabled")
        val MACRO_LATENCY_WARNING_MS = longPreferencesKey("macro_latency_warning_ms")
        val MACRO_LATENCY_CRITICAL_MS = longPreferencesKey("macro_latency_critical_ms")
        val MACRO_LATENCY_AUDIO_ALERT_ENABLED = booleanPreferencesKey("macro_latency_audio_alert_enabled")
        val MACRO_LATENCY_VIBRATION_ALERT_ENABLED = booleanPreferencesKey("macro_latency_vibration_alert_enabled")
        val TURBO_TUNNEL_ENABLED = booleanPreferencesKey("turbo_tunnel_enabled")
        val TURBO_RELAY_REGION_ID = stringPreferencesKey("turbo_relay_region_id")
        val TURBO_RELAY_LABEL = stringPreferencesKey("turbo_relay_label")
        val TURBO_RELAY_HOST = stringPreferencesKey("turbo_relay_host")
        val TURBO_RELAY_IP = stringPreferencesKey("turbo_relay_ip")
        val CUSTOM_RELAY_HOST = stringPreferencesKey("custom_relay_host")
        val AUTO_TURBO_ON_HIGH_WS_PING = booleanPreferencesKey("auto_turbo_on_high_ws_ping")
        val WS_PING_WARNING_THRESHOLD_MS = longPreferencesKey("ws_ping_warning_threshold_ms")
        val AUTO_RECONNECT_ON_WS_DROP = booleanPreferencesKey("auto_reconnect_on_ws_drop")
        val AUTO_RETRY_FAILED_MACROS_ON_SPIKE = booleanPreferencesKey("auto_retry_failed_macros_on_spike")
        val MACRO_MAX_LATENCY_RETRIES = intPreferencesKey("macro_max_latency_retries")
        val MACRO_BACKOFF_STRATEGY = stringPreferencesKey("macro_backoff_strategy")
        val MACRO_INITIAL_BACKOFF_MS = longPreferencesKey("macro_initial_backoff_ms")
        val MACRO_BACKOFF_MULTIPLIER = floatPreferencesKey("macro_backoff_multiplier")
        val MACRO_MAX_BACKOFF_MS = longPreferencesKey("macro_max_backoff_ms")
        val MACRO_BACKOFF_JITTER_PCT = intPreferencesKey("macro_backoff_jitter_pct")
        val MACRO_CUSTOM_BACKOFF_INTERVALS_JSON = stringPreferencesKey("macro_custom_backoff_intervals_json")
        val TELEMETRY_EVENT_LOGS_JSON = stringPreferencesKey("telemetry_event_logs_json")
        val TUNNEL_TRANSPORT_PROFILE = stringPreferencesKey("tunnel_transport_profile")
        val TUNNEL_PROXY_TYPE = stringPreferencesKey("tunnel_proxy_type")
        val TUNNEL_PROXY_HOST = stringPreferencesKey("tunnel_proxy_host")
        val TUNNEL_PROXY_PORT = intPreferencesKey("tunnel_proxy_port")
        val TUNNEL_BACKOFF_BASE_MS = longPreferencesKey("tunnel_backoff_base_ms")
        val TUNNEL_BACKOFF_MAX_MS = longPreferencesKey("tunnel_backoff_max_ms")
        val TUNNEL_BACKOFF_JITTER_PCT = intPreferencesKey("tunnel_backoff_jitter_pct")
        val PERSISTENT_RELAY_URL = stringPreferencesKey("persistent_relay_url")
        val PERSISTENT_RELAY_SECRET = stringPreferencesKey("persistent_relay_secret")
        val TUNNEL_AUTH_TOKEN = stringPreferencesKey("tunnel_auth_token")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val GLASSMORPHISM_STYLE = stringPreferencesKey("glassmorphism_style")
        val FLOWCHART_SOUND_PACK = stringPreferencesKey("flowchart_sound_pack")
        val FLOWCHART_AUDIO_ENABLED = booleanPreferencesKey("flowchart_audio_enabled")
        val FLOWCHART_AUDIO_VOLUME = floatPreferencesKey("flowchart_audio_volume")
        val FLOWCHART_AUDIO_PITCH_MULT = floatPreferencesKey("flowchart_audio_pitch_mult")
        val FLOWCHART_NODE_HAPTICS_ENABLED = booleanPreferencesKey("flowchart_node_haptics_enabled")
        val FLOWCHART_MELODIC_PROGRESSION_ENABLED = booleanPreferencesKey("flowchart_melodic_progression_enabled")
    }

    private fun generateTermuxToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "tmx_$hex"
    }

    fun generateStableSubdomain(): String {
        val bytes = ByteArray(5)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "rmcp-$hex"
    }

    val configFlow: Flow<ServerConfig> = context.remoteMcpDataStore.data.map { prefs ->
        val defaultToken = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.BEARER_TOKEN])
            .ifBlank { "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}" }
        val authMode = prefs[Keys.AUTH_MODE]?.let { runCatching { AuthMode.valueOf(it) }.getOrNull() }
            ?: AuthMode.OPEN_LAN
        val storedCustomUrl = (prefs[Keys.CUSTOM_PUBLIC_URL] ?: "").trim()
        val rawTunnelMode = prefs[Keys.TUNNEL_MODE]?.let { runCatching { TunnelMode.valueOf(it) }.getOrNull() }
        val tunnelMode = when {
            rawTunnelMode == null -> TunnelMode.NGROK
            rawTunnelMode == TunnelMode.BUILT_IN_HTTPS && storedCustomUrl.isNotBlank() && !ServerConfig.isTemporaryTunnelDomain(storedCustomUrl) ->
                StaticDomainHelper.detectProviderFromUrl(storedCustomUrl) ?: TunnelMode.NGROK
            else -> rawTunnelMode
        }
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

        val defaultScopes = prefs[Keys.OAUTH_DEFAULT_SCOPES]?.mapNotNull { id ->
            OAuthScope.fromId(id)
        }?.toSet()?.ifEmpty { setOf(OAuthScope.TOOLS_READ) } ?: OAuthScope.entries.toSet()

        val oauthPolicy = OAuthSecurityPolicy(
            defaultScopes = defaultScopes,
            requirePkceS256 = prefs[Keys.OAUTH_REQUIRE_PKCE] ?: true,
            allowDynamicRegistration = prefs[Keys.OAUTH_ALLOW_DCR] ?: true,
            allowClientCredentialsGrant = prefs[Keys.OAUTH_ALLOW_CLIENT_CREDS] ?: true,
            accessTokenTtlMinutes = (prefs[Keys.OAUTH_ACCESS_TTL_MIN] ?: 43_200).coerceIn(5, 525_600),
            refreshTokenTtlDays = (prefs[Keys.OAUTH_REFRESH_TTL_DAYS] ?: 365).coerceIn(1, 3_650),
            rotateRefreshTokens = prefs[Keys.OAUTH_ROTATE_REFRESH] ?: false,
            encryptTokenVault = prefs[Keys.OAUTH_ENCRYPT_VAULT] ?: true,
            autoRotateExpiringTokens = prefs[Keys.OAUTH_AUTO_ROTATE_EXPIRING] ?: true,
            rotationLeadMinutes = (prefs[Keys.OAUTH_ROTATION_LEAD_MIN] ?: 15).coerceIn(5, 60),
            rotationScheduleDays = (prefs[Keys.OAUTH_ROTATION_SCHEDULE_DAYS] ?: 90).coerceIn(1, 365),
            vaultKeyVersion = (prefs[Keys.OAUTH_VAULT_KEY_VERSION] ?: 1).coerceAtLeast(1),
            lastVaultKeyRotationAtMs = prefs[Keys.OAUTH_LAST_KEY_ROTATION_MS]
        )

        ServerConfig(
            port = (prefs[Keys.PORT] ?: 3080).coerceIn(1024, 65535),
            bindAllInterfaces = prefs[Keys.BIND_ALL] ?: true,
            continuousServerEnabled = prefs[Keys.CONTINUOUS_SERVER_ENABLED] ?: true,
            startOnBootEnabled = prefs[Keys.START_ON_BOOT_ENABLED] ?: true,
            continuousAccessibilityEnabled = prefs[Keys.CONTINUOUS_ACCESSIBILITY_ENABLED] ?: true,
            lockServerUrl = prefs[Keys.LOCK_SERVER_URL] ?: true,
            autoStartTunnelOnLaunch = prefs[Keys.AUTO_START_TUNNEL_ON_LAUNCH] ?: true,
            autoCopyClaudeUrlOnConnect = prefs[Keys.AUTO_COPY_CLAUDE_URL_ON_CONNECT] ?: true,
            universalSingleUrlMode = prefs[Keys.UNIVERSAL_SINGLE_URL_MODE] ?: true,
            connectorLinkAudioEnabled = prefs[Keys.CONNECTOR_LINK_AUDIO_ENABLED] ?: true,
            connectorLinkHapticsEnabled = prefs[Keys.CONNECTOR_LINK_HAPTICS_ENABLED] ?: true,
            authMode = authMode,
            bearerToken = defaultToken,
            tunnelMode = tunnelMode,
            customPublicUrl = prefs[Keys.CUSTOM_PUBLIC_URL] ?: "",
            tunnelSubdomain = prefs[Keys.TUNNEL_SUBDOMAIN] ?: "",
            persistentRelayUrl = (prefs[Keys.PERSISTENT_RELAY_URL] ?: "").trim(),
            persistentRelaySecret = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.PERSISTENT_RELAY_SECRET]).trim(),
            tunnelAuthToken = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.TUNNEL_AUTH_TOKEN]).trim(),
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
            claudeApiKey = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.CLAUDE_API_KEY]),
            claudeModel = prefs[Keys.CLAUDE_MODEL] ?: "claude-sonnet-4-20250514",
            openAiApiKey = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.OPENAI_API_KEY]),
            openAiModel = prefs[Keys.OPENAI_MODEL] ?: "gpt-4o-mini",
            githubUpdateRepo = (prefs[Keys.GITHUB_UPDATE_REPO] ?: "").ifBlank { BuildConfig.DEFAULT_GITHUB_REPO },
            githubUpdateToken = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.GITHUB_UPDATE_TOKEN]),
            autoCheckUpdatesOnLaunch = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            skippedUpdateTag = prefs[Keys.SKIPPED_UPDATE_TAG] ?: "",
            oauthSecurity = oauthPolicy,
            gestureAudioEnabled = prefs[Keys.GESTURE_AUDIO_ENABLED] ?: true,
            gestureHapticsEnabled = prefs[Keys.GESTURE_HAPTICS_ENABLED] ?: true,
            gestureHapticIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(
                prefs[Keys.GESTURE_HAPTIC_INTENSITY] ?: TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY
            ),
            gestureClickFrequencyHz = TouchFeedbackDefaults.normalizeClickFrequencyHz(
                prefs[Keys.GESTURE_CLICK_FREQUENCY_HZ] ?: TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
            ),
            screenGestureOverlayEnabled = prefs[Keys.SCREEN_GESTURE_OVERLAY_ENABLED] ?: true,
            gestureTrailsEnabled = prefs[Keys.GESTURE_TRAILS_ENABLED] ?: true,
            macroLatencyWarningEnabled = prefs[Keys.MACRO_LATENCY_WARNING_ENABLED] ?: true,
            macroLatencyWarningMs = MacroLatencyThresholdDefaults.normalize(
                prefs[Keys.MACRO_LATENCY_WARNING_MS] ?: MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
                prefs[Keys.MACRO_LATENCY_CRITICAL_MS] ?: MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS
            ).first,
            macroLatencyCriticalMs = MacroLatencyThresholdDefaults.normalize(
                prefs[Keys.MACRO_LATENCY_WARNING_MS] ?: MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
                prefs[Keys.MACRO_LATENCY_CRITICAL_MS] ?: MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS
            ).second,
            macroLatencyAudioAlertEnabled = prefs[Keys.MACRO_LATENCY_AUDIO_ALERT_ENABLED] ?: true,
            macroLatencyVibrationAlertEnabled = prefs[Keys.MACRO_LATENCY_VIBRATION_ALERT_ENABLED] ?: true,
            mountedPhoneFolders = parseMountedFolders(prefs[Keys.MOUNTED_PHONE_FOLDERS_JSON].orEmpty()),
            mountedPhoneFiles = parseMountedFiles(prefs[Keys.MOUNTED_PHONE_FILES_JSON].orEmpty()),
            termuxBridge = TermuxBridgeConfig(
                enabled = prefs[Keys.TERMUX_BRIDGE_ENABLED] ?: true,
                port = (prefs[Keys.TERMUX_BRIDGE_PORT] ?: 8765).coerceIn(1024, 65535),
                authToken = EncryptedTokenVault.decryptSecretOrPlaintext(prefs[Keys.TERMUX_BRIDGE_TOKEN])
                    .takeIf { it.isNotBlank() } ?: generateTermuxToken()
            ),
            downloadsRenderer3D = DownloadsRenderer3DConfig(
                lightingPreset = prefs[Keys.RENDERER_3D_PRESET]?.let {
                    runCatching { Lighting3DPreset.valueOf(it) }.getOrNull()
                } ?: Lighting3DPreset.STUDIO_CYAN,
                keyLightIntensity = (prefs[Keys.RENDERER_3D_KEY_LIGHT] ?: 0.78f).coerceIn(0.1f, 1.0f),
                lightAzimuthDeg = (prefs[Keys.RENDERER_3D_AZIMUTH] ?: 42f).coerceIn(0f, 360f),
                ambientGlow = (prefs[Keys.RENDERER_3D_AMBIENT] ?: 0.55f).coerceIn(0.05f, 1.0f),
                orbitSensitivity = (prefs[Keys.RENDERER_3D_ORBIT_SENS] ?: 1.0f).coerceIn(0.25f, 2.5f),
                autoOrbit = prefs[Keys.RENDERER_3D_AUTO_ORBIT] ?: true
            ),
            turboTunnelEnabled = prefs[Keys.TURBO_TUNNEL_ENABLED] ?: false,
            turboRelayRegionId = prefs[Keys.TURBO_RELAY_REGION_ID] ?: "",
            turboRelayLabel = prefs[Keys.TURBO_RELAY_LABEL] ?: "",
            turboRelayHost = prefs[Keys.TURBO_RELAY_HOST] ?: "",
            turboRelayIp = prefs[Keys.TURBO_RELAY_IP] ?: "",
            customRelayHost = prefs[Keys.CUSTOM_RELAY_HOST] ?: "",
            autoTurboOnHighWsPing = prefs[Keys.AUTO_TURBO_ON_HIGH_WS_PING] ?: false,
            wsPingWarningThresholdMs = TunnelAutoTurboDefaults.normalize(
                prefs[Keys.WS_PING_WARNING_THRESHOLD_MS] ?: TunnelAutoTurboDefaults.DEFAULT_WS_PING_THRESHOLD_MS
            ),
            autoReconnectOnWsDrop = prefs[Keys.AUTO_RECONNECT_ON_WS_DROP] ?: true,
            autoRetryFailedMacrosOnLatencySpike = prefs[Keys.AUTO_RETRY_FAILED_MACROS_ON_SPIKE] ?: true,
            macroMaxLatencyRetries = MacroRetryDefaults.normalizeRetries(
                prefs[Keys.MACRO_MAX_LATENCY_RETRIES] ?: MacroRetryDefaults.DEFAULT_MAX_RETRIES
            ),
            macroBackoffStrategy = prefs[Keys.MACRO_BACKOFF_STRATEGY]?.let { raw ->
                runCatching { MacroBackoffStrategy.valueOf(raw) }.getOrNull()
            } ?: MacroBackoffStrategy.EXPONENTIAL,
            macroInitialBackoffMs = MacroRetryDefaults.normalizeBackoffMs(
                prefs[Keys.MACRO_INITIAL_BACKOFF_MS] ?: MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS
            ),
            macroBackoffMultiplier = MacroRetryDefaults.normalizeMultiplier(
                prefs[Keys.MACRO_BACKOFF_MULTIPLIER] ?: MacroRetryDefaults.DEFAULT_BACKOFF_MULTIPLIER
            ),
            macroMaxBackoffMs = MacroRetryDefaults.normalizeMaxBackoffMs(
                prefs[Keys.MACRO_MAX_BACKOFF_MS] ?: MacroRetryDefaults.DEFAULT_MAX_BACKOFF_MS,
                prefs[Keys.MACRO_INITIAL_BACKOFF_MS] ?: MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS
            ),
            macroBackoffJitterPercent = MacroRetryDefaults.normalizeJitterPercent(
                prefs[Keys.MACRO_BACKOFF_JITTER_PCT] ?: 0
            ),
            macroCustomBackoffIntervalsMs = MacroRetryDefaults.normalizeCustomIntervals(
                parseCustomIntervals(prefs[Keys.MACRO_CUSTOM_BACKOFF_INTERVALS_JSON].orEmpty()),
                prefs[Keys.MACRO_MAX_LATENCY_RETRIES] ?: MacroRetryDefaults.DEFAULT_MAX_RETRIES,
                prefs[Keys.MACRO_INITIAL_BACKOFF_MS] ?: MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS
            ),
            tunnelTransportProfile = prefs[Keys.TUNNEL_TRANSPORT_PROFILE]?.let { raw ->
                runCatching { TunnelTransportProfile.valueOf(raw) }.getOrNull()
            } ?: TunnelTransportProfile.AUTO_ADAPTIVE,
            tunnelProxyType = prefs[Keys.TUNNEL_PROXY_TYPE]?.let { raw ->
                runCatching { TunnelProxyType.valueOf(raw) }.getOrNull()
            } ?: TunnelProxyType.SOCKS5,
            tunnelProxyHost = (prefs[Keys.TUNNEL_PROXY_HOST] ?: "").trim(),
            tunnelProxyPort = TunnelReconnectDefaults.normalizeProxyPort(
                raw = prefs[Keys.TUNNEL_PROXY_PORT] ?: TunnelProxyType.SOCKS5.defaultPort,
                fallbackType = prefs[Keys.TUNNEL_PROXY_TYPE]?.let { raw ->
                    runCatching { TunnelProxyType.valueOf(raw) }.getOrNull()
                } ?: TunnelProxyType.SOCKS5
            ),
            tunnelBackoffBaseMs = TunnelReconnectDefaults.normalizeBaseMs(
                prefs[Keys.TUNNEL_BACKOFF_BASE_MS] ?: TunnelReconnectDefaults.DEFAULT_BASE_MS
            ),
            tunnelBackoffMaxMs = TunnelReconnectDefaults.normalizeMaxMs(
                raw = prefs[Keys.TUNNEL_BACKOFF_MAX_MS] ?: TunnelReconnectDefaults.DEFAULT_MAX_MS,
                baseMs = TunnelReconnectDefaults.normalizeBaseMs(
                    prefs[Keys.TUNNEL_BACKOFF_BASE_MS] ?: TunnelReconnectDefaults.DEFAULT_BASE_MS
                )
            ),
            tunnelBackoffJitterPct = TunnelReconnectDefaults.normalizeJitterPct(
                prefs[Keys.TUNNEL_BACKOFF_JITTER_PCT] ?: TunnelReconnectDefaults.DEFAULT_JITTER_PCT
            ),
            themeMode = prefs[Keys.APP_THEME_MODE]?.let { raw ->
                runCatching { AppThemeMode.valueOf(raw) }.getOrNull()
            } ?: ThemeGlassDefaults.DEFAULT_THEME_MODE,
            glassStyle = prefs[Keys.GLASSMORPHISM_STYLE]?.let { raw ->
                runCatching { GlassmorphismStyle.valueOf(raw) }.getOrNull()
            } ?: ThemeGlassDefaults.DEFAULT_GLASS_STYLE,
            flowchartSoundPack = prefs[Keys.FLOWCHART_SOUND_PACK]?.let { raw ->
                runCatching { FlowchartAudioSoundPack.valueOf(raw) }.getOrNull()
            } ?: FlowchartAudioSoundPack.CYBER_SYNTH,
            flowchartAudioEnabled = prefs[Keys.FLOWCHART_AUDIO_ENABLED] ?: true,
            flowchartAudioVolume = FlowchartAudioDefaults.normalizeVolume(
                prefs[Keys.FLOWCHART_AUDIO_VOLUME] ?: FlowchartAudioDefaults.DEFAULT_VOLUME
            ),
            flowchartAudioPitchMultiplier = FlowchartAudioDefaults.normalizePitchMultiplier(
                prefs[Keys.FLOWCHART_AUDIO_PITCH_MULT] ?: FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER
            ),
            flowchartNodeHapticsEnabled = prefs[Keys.FLOWCHART_NODE_HAPTICS_ENABLED] ?: true,
            flowchartMelodicProgressionEnabled = prefs[Keys.FLOWCHART_MELODIC_PROGRESSION_ENABLED] ?: true
        )
    }

    fun generateRelaySecret(): String {
        val bytes = ByteArray(20)
        SecureRandom().nextBytes(bytes)
        return "rmcp_relay_" + bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun ensureInitialized(): ServerConfig {
        val current = context.remoteMcpDataStore.data.first()
        val rawBearer = current[Keys.BEARER_TOKEN]
        val rawTermux = current[Keys.TERMUX_BRIDGE_TOKEN]
        val rawRelaySecret = current[Keys.PERSISTENT_RELAY_SECRET]
        val rawClaudeKey = current[Keys.CLAUDE_API_KEY]
        val rawOpenAiKey = current[Keys.OPENAI_API_KEY]
        val rawGithubToken = current[Keys.GITHUB_UPDATE_TOKEN]
        val rawTunnelToken = current[Keys.TUNNEL_AUTH_TOKEN]
        val needsBearer = rawBearer.isNullOrBlank()
        val needsTermux = rawTermux.isNullOrBlank()
        val needsRelaySecret = rawRelaySecret.isNullOrBlank()
        val hasPlaintextSecret = listOf(rawBearer, rawTermux, rawRelaySecret, rawClaudeKey, rawOpenAiKey, rawGithubToken, rawTunnelToken)
            .any { !it.isNullOrBlank() && !it.startsWith("enc:") }
        val lockUrl = current[Keys.LOCK_SERVER_URL] ?: true
        val needsStableSubdomain = lockUrl && current[Keys.TUNNEL_SUBDOMAIN].isNullOrBlank()
        if (needsBearer || needsTermux || needsRelaySecret || needsStableSubdomain || hasPlaintextSecret) {
            val plainBearer = EncryptedTokenVault.decryptSecretOrPlaintext(rawBearer)
                .ifBlank { "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}" }
            val plainTermux = EncryptedTokenVault.decryptSecretOrPlaintext(rawTermux)
                .ifBlank { generateTermuxToken() }
            val plainRelaySecret = EncryptedTokenVault.decryptSecretOrPlaintext(rawRelaySecret)
                .ifBlank { generateRelaySecret() }
            val stableSub = current[Keys.TUNNEL_SUBDOMAIN]?.takeIf { it.isNotBlank() }
                ?: generateStableSubdomain()
            val keyVer = (current[Keys.OAUTH_VAULT_KEY_VERSION] ?: 1).coerceAtLeast(1)
            context.remoteMcpDataStore.edit {
                it[Keys.BEARER_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(plainBearer, keyVer)
                it[Keys.TERMUX_BRIDGE_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(plainTermux, keyVer)
                it[Keys.PERSISTENT_RELAY_SECRET] = EncryptedTokenVault.encryptSecretIfNeeded(plainRelaySecret, keyVer)
                if (!rawClaudeKey.isNullOrBlank()) {
                    it[Keys.CLAUDE_API_KEY] = EncryptedTokenVault.encryptSecretIfNeeded(
                        EncryptedTokenVault.decryptSecretOrPlaintext(rawClaudeKey),
                        keyVer
                    )
                }
                if (!rawOpenAiKey.isNullOrBlank()) {
                    it[Keys.OPENAI_API_KEY] = EncryptedTokenVault.encryptSecretIfNeeded(
                        EncryptedTokenVault.decryptSecretOrPlaintext(rawOpenAiKey),
                        keyVer
                    )
                }
                if (!rawGithubToken.isNullOrBlank()) {
                    it[Keys.GITHUB_UPDATE_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(
                        EncryptedTokenVault.decryptSecretOrPlaintext(rawGithubToken),
                        keyVer
                    )
                }
                if (!rawTunnelToken.isNullOrBlank()) {
                    it[Keys.TUNNEL_AUTH_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(
                        EncryptedTokenVault.decryptSecretOrPlaintext(rawTunnelToken),
                        keyVer
                    )
                }
                if (needsStableSubdomain) {
                    it[Keys.TUNNEL_SUBDOMAIN] = stableSub
                    it[Keys.LOCK_SERVER_URL] = true
                }
            }
        }
        val config = configFlow.first()
        ServerPersistenceHelper.syncPreferences(
            context = context,
            continuousServerEnabled = config.continuousServerEnabled,
            startOnBootEnabled = config.startOnBootEnabled,
            continuousAccessibilityEnabled = config.continuousAccessibilityEnabled
        )
        AppStateRegistry.updateConfig(config)
        return config
    }

    suspend fun saveConfig(transform: (ServerConfig) -> ServerConfig) {
        val current = configFlow.first()
        val updated = transform(current)
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.PORT] = updated.port.coerceIn(1024, 65535)
            prefs[Keys.BIND_ALL] = updated.bindAllInterfaces
            prefs[Keys.CONTINUOUS_SERVER_ENABLED] = updated.continuousServerEnabled
            prefs[Keys.START_ON_BOOT_ENABLED] = updated.startOnBootEnabled
            prefs[Keys.CONTINUOUS_ACCESSIBILITY_ENABLED] = updated.continuousAccessibilityEnabled
            prefs[Keys.LOCK_SERVER_URL] = updated.lockServerUrl
            prefs[Keys.AUTO_START_TUNNEL_ON_LAUNCH] = updated.autoStartTunnelOnLaunch
            prefs[Keys.AUTO_COPY_CLAUDE_URL_ON_CONNECT] = updated.autoCopyClaudeUrlOnConnect
            prefs[Keys.UNIVERSAL_SINGLE_URL_MODE] = updated.universalSingleUrlMode
            prefs[Keys.CONNECTOR_LINK_AUDIO_ENABLED] = updated.connectorLinkAudioEnabled
            prefs[Keys.CONNECTOR_LINK_HAPTICS_ENABLED] = updated.connectorLinkHapticsEnabled
            val keyVer = updated.oauthSecurity.vaultKeyVersion.coerceAtLeast(1)
            prefs[Keys.AUTH_MODE] = updated.authMode.name
            prefs[Keys.BEARER_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(updated.bearerToken, keyVer)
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
            prefs[Keys.CLAUDE_API_KEY] = EncryptedTokenVault.encryptSecretIfNeeded(updated.claudeApiKey, keyVer)
            prefs[Keys.CLAUDE_MODEL] = updated.claudeModel
            prefs[Keys.OPENAI_API_KEY] = EncryptedTokenVault.encryptSecretIfNeeded(updated.openAiApiKey, keyVer)
            prefs[Keys.OPENAI_MODEL] = updated.openAiModel
            prefs[Keys.GITHUB_UPDATE_REPO] = updated.githubUpdateRepo
            prefs[Keys.GITHUB_UPDATE_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(updated.githubUpdateToken, keyVer)
            prefs[Keys.AUTO_CHECK_UPDATES] = updated.autoCheckUpdatesOnLaunch
            prefs[Keys.SKIPPED_UPDATE_TAG] = updated.skippedUpdateTag
            prefs[Keys.OAUTH_DEFAULT_SCOPES] = updated.oauthSecurity.defaultScopes.map { it.id }.toSet()
            prefs[Keys.OAUTH_REQUIRE_PKCE] = updated.oauthSecurity.requirePkceS256
            prefs[Keys.OAUTH_ALLOW_DCR] = updated.oauthSecurity.allowDynamicRegistration
            prefs[Keys.OAUTH_ALLOW_CLIENT_CREDS] = updated.oauthSecurity.allowClientCredentialsGrant
            prefs[Keys.OAUTH_ACCESS_TTL_MIN] = updated.oauthSecurity.accessTokenTtlMinutes.coerceIn(5, 525_600)
            prefs[Keys.OAUTH_REFRESH_TTL_DAYS] = updated.oauthSecurity.refreshTokenTtlDays.coerceIn(1, 3_650)
            prefs[Keys.OAUTH_ROTATE_REFRESH] = updated.oauthSecurity.rotateRefreshTokens
            prefs[Keys.OAUTH_ENCRYPT_VAULT] = updated.oauthSecurity.encryptTokenVault
            prefs[Keys.OAUTH_AUTO_ROTATE_EXPIRING] = updated.oauthSecurity.autoRotateExpiringTokens
            prefs[Keys.OAUTH_ROTATION_LEAD_MIN] = updated.oauthSecurity.rotationLeadMinutes.coerceIn(5, 60)
            prefs[Keys.OAUTH_ROTATION_SCHEDULE_DAYS] = updated.oauthSecurity.rotationScheduleDays.coerceIn(1, 365)
            prefs[Keys.OAUTH_VAULT_KEY_VERSION] = updated.oauthSecurity.vaultKeyVersion.coerceAtLeast(1)
            updated.oauthSecurity.lastVaultKeyRotationAtMs?.let {
                prefs[Keys.OAUTH_LAST_KEY_ROTATION_MS] = it
            }
            prefs[Keys.GESTURE_AUDIO_ENABLED] = updated.gestureAudioEnabled
            prefs[Keys.GESTURE_HAPTICS_ENABLED] = updated.gestureHapticsEnabled
            prefs[Keys.GESTURE_HAPTIC_INTENSITY] = TouchFeedbackDefaults.normalizeHapticIntensity(updated.gestureHapticIntensity)
            prefs[Keys.GESTURE_CLICK_FREQUENCY_HZ] = TouchFeedbackDefaults.normalizeClickFrequencyHz(updated.gestureClickFrequencyHz)
            prefs[Keys.SCREEN_GESTURE_OVERLAY_ENABLED] = updated.screenGestureOverlayEnabled
            prefs[Keys.GESTURE_TRAILS_ENABLED] = updated.gestureTrailsEnabled
            val (safeWarnMs, safeCritMs) = MacroLatencyThresholdDefaults.normalize(
                updated.macroLatencyWarningMs,
                updated.macroLatencyCriticalMs
            )
            prefs[Keys.MACRO_LATENCY_WARNING_ENABLED] = updated.macroLatencyWarningEnabled
            prefs[Keys.MACRO_LATENCY_WARNING_MS] = safeWarnMs
            prefs[Keys.MACRO_LATENCY_CRITICAL_MS] = safeCritMs
            prefs[Keys.MACRO_LATENCY_AUDIO_ALERT_ENABLED] = updated.macroLatencyAudioAlertEnabled
            prefs[Keys.MACRO_LATENCY_VIBRATION_ALERT_ENABLED] = updated.macroLatencyVibrationAlertEnabled
            prefs[Keys.MOUNTED_PHONE_FOLDERS_JSON] = encodeMountedFolders(updated.mountedPhoneFolders)
            prefs[Keys.MOUNTED_PHONE_FILES_JSON] = encodeMountedFiles(updated.mountedPhoneFiles)
            prefs[Keys.TERMUX_BRIDGE_ENABLED] = updated.termuxBridge.enabled
            prefs[Keys.TERMUX_BRIDGE_PORT] = updated.termuxBridge.port.coerceIn(1024, 65535)
            prefs[Keys.TERMUX_BRIDGE_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(
                updated.termuxBridge.authToken.ifBlank { generateTermuxToken() },
                updated.oauthSecurity.vaultKeyVersion.coerceAtLeast(1)
            )
            prefs[Keys.RENDERER_3D_PRESET] = updated.downloadsRenderer3D.lightingPreset.name
            prefs[Keys.RENDERER_3D_KEY_LIGHT] = updated.downloadsRenderer3D.keyLightIntensity.coerceIn(0.1f, 1.0f)
            prefs[Keys.RENDERER_3D_AZIMUTH] = updated.downloadsRenderer3D.lightAzimuthDeg.coerceIn(0f, 360f)
            prefs[Keys.RENDERER_3D_AMBIENT] = updated.downloadsRenderer3D.ambientGlow.coerceIn(0.05f, 1.0f)
            prefs[Keys.RENDERER_3D_ORBIT_SENS] = updated.downloadsRenderer3D.orbitSensitivity.coerceIn(0.25f, 2.5f)
            prefs[Keys.RENDERER_3D_AUTO_ORBIT] = updated.downloadsRenderer3D.autoOrbit
            prefs[Keys.TURBO_TUNNEL_ENABLED] = updated.turboTunnelEnabled
            prefs[Keys.TURBO_RELAY_REGION_ID] = updated.turboRelayRegionId
            prefs[Keys.TURBO_RELAY_LABEL] = updated.turboRelayLabel
            prefs[Keys.TURBO_RELAY_HOST] = updated.turboRelayHost
            prefs[Keys.TURBO_RELAY_IP] = updated.turboRelayIp
            prefs[Keys.CUSTOM_RELAY_HOST] = updated.customRelayHost
            prefs[Keys.AUTO_TURBO_ON_HIGH_WS_PING] = updated.autoTurboOnHighWsPing
            prefs[Keys.WS_PING_WARNING_THRESHOLD_MS] = TunnelAutoTurboDefaults.normalize(updated.wsPingWarningThresholdMs)
            prefs[Keys.AUTO_RECONNECT_ON_WS_DROP] = updated.autoReconnectOnWsDrop
            prefs[Keys.AUTO_RETRY_FAILED_MACROS_ON_SPIKE] = updated.autoRetryFailedMacrosOnLatencySpike
            val safeRetries = MacroRetryDefaults.normalizeRetries(updated.macroMaxLatencyRetries)
            val safeBase = MacroRetryDefaults.normalizeBackoffMs(updated.macroInitialBackoffMs)
            val safeCap = MacroRetryDefaults.normalizeMaxBackoffMs(updated.macroMaxBackoffMs, safeBase)
            prefs[Keys.MACRO_MAX_LATENCY_RETRIES] = safeRetries
            prefs[Keys.MACRO_BACKOFF_STRATEGY] = updated.macroBackoffStrategy.name
            prefs[Keys.MACRO_INITIAL_BACKOFF_MS] = safeBase
            prefs[Keys.MACRO_BACKOFF_MULTIPLIER] = MacroRetryDefaults.normalizeMultiplier(updated.macroBackoffMultiplier)
            prefs[Keys.MACRO_MAX_BACKOFF_MS] = safeCap
            prefs[Keys.MACRO_BACKOFF_JITTER_PCT] = MacroRetryDefaults.normalizeJitterPercent(updated.macroBackoffJitterPercent)
            prefs[Keys.MACRO_CUSTOM_BACKOFF_INTERVALS_JSON] = encodeCustomIntervals(
                MacroRetryDefaults.normalizeCustomIntervals(
                    updated.macroCustomBackoffIntervalsMs,
                    safeRetries,
                    safeBase
                )
            )
            val safeTunnelBase = TunnelReconnectDefaults.normalizeBaseMs(updated.tunnelBackoffBaseMs)
            val safeTunnelMax = TunnelReconnectDefaults.normalizeMaxMs(updated.tunnelBackoffMaxMs, safeTunnelBase)
            prefs[Keys.TUNNEL_TRANSPORT_PROFILE] = updated.tunnelTransportProfile.name
            prefs[Keys.TUNNEL_PROXY_TYPE] = updated.tunnelProxyType.name
            prefs[Keys.TUNNEL_PROXY_HOST] = updated.tunnelProxyHost.trim()
            prefs[Keys.TUNNEL_PROXY_PORT] = TunnelReconnectDefaults.normalizeProxyPort(
                updated.tunnelProxyPort,
                updated.tunnelProxyType
            )
            prefs[Keys.TUNNEL_BACKOFF_BASE_MS] = safeTunnelBase
            prefs[Keys.TUNNEL_BACKOFF_MAX_MS] = safeTunnelMax
            prefs[Keys.TUNNEL_BACKOFF_JITTER_PCT] = TunnelReconnectDefaults.normalizeJitterPct(
                updated.tunnelBackoffJitterPct
            )
            prefs[Keys.PERSISTENT_RELAY_URL] = updated.persistentRelayUrl.trim()
            val relayPlain = updated.persistentRelaySecret.trim().ifBlank { generateRelaySecret() }
            val vaultVer = updated.oauthSecurity.vaultKeyVersion.coerceAtLeast(1)
            prefs[Keys.PERSISTENT_RELAY_SECRET] = EncryptedTokenVault.encryptSecretIfNeeded(relayPlain, vaultVer)
            prefs[Keys.TUNNEL_AUTH_TOKEN] = EncryptedTokenVault.encryptSecretIfNeeded(updated.tunnelAuthToken, vaultVer)
            prefs[Keys.APP_THEME_MODE] = updated.themeMode.name
            prefs[Keys.GLASSMORPHISM_STYLE] = updated.glassStyle.name
            prefs[Keys.FLOWCHART_SOUND_PACK] = updated.flowchartSoundPack.name
            prefs[Keys.FLOWCHART_AUDIO_ENABLED] = updated.flowchartAudioEnabled
            prefs[Keys.FLOWCHART_AUDIO_VOLUME] = FlowchartAudioDefaults.normalizeVolume(updated.flowchartAudioVolume)
            prefs[Keys.FLOWCHART_AUDIO_PITCH_MULT] = FlowchartAudioDefaults.normalizePitchMultiplier(updated.flowchartAudioPitchMultiplier)
            prefs[Keys.FLOWCHART_NODE_HAPTICS_ENABLED] = updated.flowchartNodeHapticsEnabled
            prefs[Keys.FLOWCHART_MELODIC_PROGRESSION_ENABLED] = updated.flowchartMelodicProgressionEnabled
        }
        ServerPersistenceHelper.syncPreferences(
            context = context,
            continuousServerEnabled = updated.continuousServerEnabled,
            startOnBootEnabled = updated.startOnBootEnabled,
            continuousAccessibilityEnabled = updated.continuousAccessibilityEnabled
        )
        AppStateRegistry.updateConfig(updated)
    }

    private fun parseCustomIntervals(raw: String): List<Long> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optLong(i, -1L)
                    if (v > 0L) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCustomIntervals(intervals: List<Long>): String {
        val arr = JSONArray()
        intervals.forEach { arr.put(it) }
        return arr.toString()
    }

    private fun parseMountedFolders(raw: String): List<MountedPhoneFolder> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri").trim()
                    if (uri.isEmpty()) continue
                    val name = obj.optString("displayName").ifBlank { "Phone Folder" }
                    val addedAt = obj.optLong("addedAtMs", System.currentTimeMillis())
                    add(MountedPhoneFolder(uri = uri, displayName = name, addedAtMs = addedAt))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeMountedFolders(folders: List<MountedPhoneFolder>): String {
        val arr = JSONArray()
        folders.forEach { folder ->
            arr.put(
                JSONObject().apply {
                    put("uri", folder.uri)
                    put("displayName", folder.displayName)
                    put("addedAtMs", folder.addedAtMs)
                }
            )
        }
        return arr.toString()
    }

    private fun parseMountedFiles(raw: String): List<MountedPhoneFile> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri").trim()
                    if (uri.isEmpty()) continue
                    val name = obj.optString("displayName").ifBlank { "Phone File" }
                    val mime = obj.optString("mimeType", "")
                    val size = obj.optLong("sizeBytes", 0L)
                    val addedAt = obj.optLong("addedAtMs", System.currentTimeMillis())
                    val cachedName = obj.optString("cachedBridgeFileName", "")
                    val lastModified = obj.optLong("lastModifiedMs", 0L)
                    val relPath = obj.optString("relativePath", "")
                    add(
                        MountedPhoneFile(
                            uri = uri,
                            displayName = name,
                            mimeType = mime,
                            sizeBytes = size,
                            addedAtMs = addedAt,
                            cachedBridgeFileName = cachedName,
                            lastModifiedMs = lastModified,
                            relativePath = relPath
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeMountedFiles(files: List<MountedPhoneFile>): String {
        val arr = JSONArray()
        files.forEach { f ->
            arr.put(
                JSONObject().apply {
                    put("uri", f.uri)
                    put("displayName", f.displayName)
                    put("mimeType", f.mimeType)
                    put("sizeBytes", f.sizeBytes)
                    put("addedAtMs", f.addedAtMs)
                    if (f.cachedBridgeFileName.isNotBlank()) {
                        put("cachedBridgeFileName", f.cachedBridgeFileName)
                    }
                    if (f.lastModifiedMs > 0L) {
                        put("lastModifiedMs", f.lastModifiedMs)
                    }
                    if (f.relativePath.isNotBlank()) {
                        put("relativePath", f.relativePath)
                    }
                }
            )
        }
        return arr.toString()
    }

    suspend fun loadPersistedDownloadsIndex(): List<DeviceDownloadEntry> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.DEVICE_DOWNLOADS_INDEX_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val uri = obj.optString("uri").trim()
                    val displayName = obj.optString("displayName").trim()
                    if (id.isEmpty() || uri.isEmpty() || displayName.isEmpty()) continue
                    val source = runCatching {
                        DeviceDownloadSource.valueOf(
                            obj.optString("source", DeviceDownloadSource.DOWNLOADS_DIR.name)
                        )
                    }.getOrDefault(DeviceDownloadSource.DOWNLOADS_DIR)
                    add(
                        DeviceDownloadEntry(
                            id = id,
                            uri = uri,
                            displayName = displayName,
                            relativePath = obj.optString("relativePath", "Download").ifBlank { "Download" },
                            mimeType = obj.optString("mimeType", "application/octet-stream")
                                .ifBlank { "application/octet-stream" },
                            sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                            lastModifiedMs = obj.optLong("lastModifiedMs", 0L).coerceAtLeast(0L),
                            source = source,
                            cachedBridgeFileName = obj.optString("cachedBridgeFileName", ""),
                            canRemove = obj.optBoolean("canRemove", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun savePersistedDownloadsIndex(entries: List<DeviceDownloadEntry>) {
        val arr = JSONArray()
        entries.take(200).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("uri", e.uri)
                    put("displayName", e.displayName)
                    put("relativePath", e.relativePath)
                    put("mimeType", e.mimeType)
                    put("sizeBytes", e.sizeBytes)
                    put("lastModifiedMs", e.lastModifiedMs)
                    put("source", e.source.name)
                    if (e.cachedBridgeFileName.isNotBlank()) {
                        put("cachedBridgeFileName", e.cachedBridgeFileName)
                    }
                    put("canRemove", e.canRemove)
                }
            )
        }
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.DEVICE_DOWNLOADS_INDEX_JSON] = arr.toString()
        }
    }

    suspend fun loadOAuthClients(): List<OAuthClientCredential> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.OAUTH_CLIENTS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val clientId = obj.optString("clientId").ifBlank { continue }
                    val clientName = obj.optString("clientName").ifBlank { "OAuth Client" }
                    val type = runCatching {
                        OAuthClientType.valueOf(obj.optString("clientType", OAuthClientType.PUBLIC_PKCE.name))
                    }.getOrDefault(OAuthClientType.PUBLIC_PKCE)
                    val urisArr = obj.optJSONArray("redirectUris")
                    val uris = buildList {
                        if (urisArr != null) {
                            for (j in 0 until urisArr.length()) {
                                val u = urisArr.optString(j).trim()
                                if (u.isNotEmpty()) add(u)
                            }
                        }
                    }
                    val scopesArr = obj.optJSONArray("allowedScopes")
                    val scopes = linkedSetOf<OAuthScope>()
                    if (scopesArr != null) {
                        for (j in 0 until scopesArr.length()) {
                            OAuthScope.fromId(scopesArr.optString(j))?.let { scopes.add(it) }
                        }
                    }
                    add(
                        OAuthClientCredential(
                            clientId = clientId,
                            clientName = clientName,
                            clientType = type,
                            clientSecretHash = obj.optString("clientSecretHash").ifBlank { null },
                            secretPreview = obj.optString("secretPreview").ifBlank { null },
                            redirectUris = uris,
                            allowedScopes = scopes.ifEmpty { setOf(OAuthScope.TOOLS_READ) },
                            enabled = obj.optBoolean("enabled", true),
                            isDynamicRegistration = obj.optBoolean("isDynamicRegistration", false),
                            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveOAuthClients(clients: List<OAuthClientCredential>) {
        val arr = JSONArray()
        clients.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("clientId", c.clientId)
                    put("clientName", c.clientName)
                    put("clientType", c.clientType.name)
                    if (!c.clientSecretHash.isNullOrBlank()) put("clientSecretHash", c.clientSecretHash)
                    if (!c.secretPreview.isNullOrBlank()) put("secretPreview", c.secretPreview)
                    put("redirectUris", JSONArray(c.redirectUris))
                    put("allowedScopes", JSONArray(c.allowedScopes.map { it.id }))
                    put("enabled", c.enabled)
                    put("isDynamicRegistration", c.isDynamicRegistration)
                    put("createdAtMs", c.createdAtMs)
                }
            )
        }
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.OAUTH_CLIENTS_JSON] = arr.toString()
        }
    }

    suspend fun loadEncryptedOAuthSessions(): List<OAuthAuthorizedClient> {
        val prefs = context.remoteMcpDataStore.data.first()
        val blob = prefs[Keys.OAUTH_ENCRYPTED_SESSIONS_BLOB].orEmpty()
        if (blob.isBlank()) return emptyList()
        val plaintext = EncryptedTokenVault.decrypt(blob) ?: return emptyList()
        return EncryptedTokenVault.decodeSessionsJson(plaintext)
    }

    suspend fun saveEncryptedOAuthSessions(sessions: List<OAuthAuthorizedClient>): TokenVaultStatus {
        val prefsNow = context.remoteMcpDataStore.data.first()
        val encryptEnabled = prefsNow[Keys.OAUTH_ENCRYPT_VAULT] ?: true
        val keyVer = (prefsNow[Keys.OAUTH_VAULT_KEY_VERSION] ?: 1).coerceAtLeast(1)
        val serialized = EncryptedTokenVault.encodeSessionsJson(sessions)
        val (storedValue, hardwareBacked) = if (encryptEnabled) {
            EncryptedTokenVault.encrypt(serialized, keyVer)
        } else {
            "" to EncryptedTokenVault.isHardwareKeystoreActive()
        }
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.OAUTH_ENCRYPTED_SESSIONS_BLOB] = storedValue
        }
        return TokenVaultStatus(
            isEncrypted = encryptEnabled,
            backedByAndroidKeystore = hardwareBacked,
            algorithm = "AES-256-GCM",
            keyVersion = keyVer,
            persistedSessionCount = if (encryptEnabled) sessions.size else 0,
            lastKeyRotationAtMs = prefsNow[Keys.OAUTH_LAST_KEY_ROTATION_MS],
            lastTokenRotationAtMs = prefsNow[Keys.OAUTH_LAST_TOKEN_ROTATION_MS]
        )
    }

    suspend fun rotateVaultMasterKey(sessions: List<OAuthAuthorizedClient>): TokenVaultStatus {
        val prefsNow = context.remoteMcpDataStore.data.first()
        val currentVersion = (prefsNow[Keys.OAUTH_VAULT_KEY_VERSION] ?: 1).coerceAtLeast(1)
        val encryptEnabled = prefsNow[Keys.OAUTH_ENCRYPT_VAULT] ?: true
        val now = System.currentTimeMillis()
        val (blob, nextVer, hardwareBacked) = EncryptedTokenVault.rotateMasterKeyAndReencrypt(
            currentVersion = currentVersion,
            sessions = if (encryptEnabled) sessions else emptyList()
        )
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.OAUTH_VAULT_KEY_VERSION] = nextVer
            prefs[Keys.OAUTH_LAST_KEY_ROTATION_MS] = now
            prefs[Keys.OAUTH_ENCRYPTED_SESSIONS_BLOB] = if (encryptEnabled) blob else ""
        }
        saveConfig { cfg ->
            cfg.copy(
                oauthSecurity = cfg.oauthSecurity.copy(
                    vaultKeyVersion = nextVer,
                    lastVaultKeyRotationAtMs = now
                )
            )
        }
        return TokenVaultStatus(
            isEncrypted = encryptEnabled,
            backedByAndroidKeystore = hardwareBacked,
            algorithm = "AES-256-GCM",
            keyVersion = nextVer,
            persistedSessionCount = if (encryptEnabled) sessions.size else 0,
            lastKeyRotationAtMs = now,
            lastTokenRotationAtMs = prefsNow[Keys.OAUTH_LAST_TOKEN_ROTATION_MS]
        )
    }

    suspend fun markTokenRotatedNow() {
        val now = System.currentTimeMillis()
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.OAUTH_LAST_TOKEN_ROTATION_MS] = now
        }
    }

    suspend fun readVaultStatus(sessionCount: Int): TokenVaultStatus {
        val prefs = context.remoteMcpDataStore.data.first()
        val encryptEnabled = prefs[Keys.OAUTH_ENCRYPT_VAULT] ?: true
        val keyVer = (prefs[Keys.OAUTH_VAULT_KEY_VERSION] ?: 1).coerceAtLeast(1)
        return TokenVaultStatus(
            isEncrypted = encryptEnabled,
            backedByAndroidKeystore = EncryptedTokenVault.isHardwareKeystoreActive(),
            algorithm = "AES-256-GCM",
            keyVersion = keyVer,
            persistedSessionCount = if (encryptEnabled) sessionCount else 0,
            lastKeyRotationAtMs = prefs[Keys.OAUTH_LAST_KEY_ROTATION_MS],
            lastTokenRotationAtMs = prefs[Keys.OAUTH_LAST_TOKEN_ROTATION_MS]
        )
    }

    suspend fun regenerateBearerToken(): String {
        val fresh = "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        saveConfig { it.copy(bearerToken = fresh) }
        return fresh
    }

    suspend fun regenerateTermuxBridgeToken(): String {
        val fresh = generateTermuxToken()
        saveConfig { it.copy(termuxBridge = it.termuxBridge.copy(authToken = fresh)) }
        return fresh
    }

    suspend fun loadTermuxCommandHistory(): List<TermuxCommandHistoryItem> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.TERMUX_COMMAND_HISTORY_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cmd = obj.optString("command").trim()
                    if (cmd.isEmpty()) continue
                    add(
                        TermuxCommandHistoryItem(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            command = cmd,
                            target = obj.optString("target", "workspace+/downloads"),
                            exitCode = obj.optInt("exitCode", 0),
                            success = obj.optBoolean("success", true),
                            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L),
                            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                            outputPreview = obj.optString("outputPreview", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveTermuxCommandHistory(items: List<TermuxCommandHistoryItem>) {
        val arr = JSONArray()
        items.take(50).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("command", item.command)
                    put("target", item.target)
                    put("exitCode", item.exitCode)
                    put("success", item.success)
                    put("durationMs", item.durationMs)
                    put("timestampMs", item.timestampMs)
                    if (item.outputPreview.isNotBlank()) {
                        put("outputPreview", item.outputPreview.take(240))
                    }
                }
            )
        }
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.TERMUX_COMMAND_HISTORY_JSON] = arr.toString()
        }
    }

    suspend fun loadGestureMacros(): List<GestureMacro> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.GESTURE_MACROS_JSON].orEmpty()
        return GestureMacroCodec.decodeMacroListJson(raw)
    }

    suspend fun saveGestureMacros(macros: List<GestureMacro>) {
        val encoded = GestureMacroCodec.encodeMacroListJson(macros)
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.GESTURE_MACROS_JSON] = encoded
        }
    }

    suspend fun loadGestureMacroRunHistory(): List<GestureMacroRunRecord> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.GESTURE_MACRO_RUN_HISTORY_JSON].orEmpty()
        return GestureMacroCodec.decodeRunHistoryJson(raw)
    }

    suspend fun saveGestureMacroRunHistory(records: List<GestureMacroRunRecord>) {
        val encoded = GestureMacroCodec.encodeRunHistoryJson(records)
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.GESTURE_MACRO_RUN_HISTORY_JSON] = encoded
        }
    }

    suspend fun loadTelemetryEventLogs(): List<TelemetryEventLog> {
        val raw = context.remoteMcpDataStore.data.first()[Keys.TELEMETRY_EVENT_LOGS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val message = obj.optString("message").trim()
                    if (title.isEmpty() && message.isEmpty()) continue
                    val category = runCatching {
                        TelemetryLogCategory.valueOf(obj.optString("category", TelemetryLogCategory.WS_RECONNECT.name))
                    }.getOrDefault(TelemetryLogCategory.WS_RECONNECT)
                    val severity = runCatching {
                        TelemetryLogSeverity.valueOf(obj.optString("severity", TelemetryLogSeverity.INFO.name))
                    }.getOrDefault(TelemetryLogSeverity.INFO)
                    add(
                        TelemetryEventLog(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                            category = category,
                            severity = severity,
                            title = title.ifBlank { category.label },
                            message = message,
                            source = obj.optString("source", "system"),
                            detail = obj.optString("detail", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun saveTelemetryEventLogs(logs: List<TelemetryEventLog>) {
        val arr = JSONArray()
        logs.take(150).forEach { log ->
            arr.put(
                JSONObject().apply {
                    put("id", log.id)
                    put("timestampMs", log.timestampMs)
                    put("category", log.category.name)
                    put("severity", log.severity.name)
                    put("title", log.title)
                    put("message", log.message)
                    put("source", log.source)
                    if (log.detail.isNotBlank()) {
                        put("detail", log.detail.take(600))
                    }
                }
            )
        }
        context.remoteMcpDataStore.edit { prefs ->
            prefs[Keys.TELEMETRY_EVENT_LOGS_JSON] = arr.toString()
        }
    }

    suspend fun saveFlowchartAudioSettings(
        soundPack: FlowchartAudioSoundPack,
        enabled: Boolean,
        volume: Float,
        pitchMultiplier: Float,
        hapticsEnabled: Boolean,
        melodicProgressionEnabled: Boolean
    ) {
        saveConfig { current ->
            current.copy(
                flowchartSoundPack = soundPack,
                flowchartAudioEnabled = enabled,
                flowchartAudioVolume = FlowchartAudioDefaults.normalizeVolume(volume),
                flowchartAudioPitchMultiplier = FlowchartAudioDefaults.normalizePitchMultiplier(pitchMultiplier),
                flowchartNodeHapticsEnabled = hapticsEnabled,
                flowchartMelodicProgressionEnabled = melodicProgressionEnabled
            )
        }
    }
}
