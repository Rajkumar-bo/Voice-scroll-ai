package com.example.data

import com.example.playbook.FlowchartAudioConfig
import com.example.playbook.FlowchartAudioDefaults
import com.example.playbook.FlowchartAudioSoundPack
import java.util.UUID

enum class AuthMode(val label: String, val description: String) {
    OPEN_LAN("No API Key (Direct)", "Instant single-URL connection for Claude, ChatGPT, Cursor, Gemini & any AI custom connector without an API key or OAuth"),
    BEARER_TOKEN("Bearer Token", "Static Authorization header or ?token= for CLI, Cursor & scripts"),
    OAUTH_2_1("OAuth 2.1 + PKCE", "2-digit on-device approval for OAuth-enabled AI Connectors")
}

enum class OAuthScope(
    val id: String,
    val label: String,
    val description: String,
    val isElevated: Boolean = false
) {
    TOOLS_READ(
        id = "mcp:tools:read",
        label = "Read Tools",
        description = "Inspect screen hierarchy, device info, apps, clipboard, and notifications"
    ),
    TOOLS_WRITE(
        id = "mcp:tools:write",
        label = "Control Tools",
        description = "Perform taps, swipes, typing, navigation, volume, and app launches",
        isElevated = true
    ),
    RESOURCES(
        id = "mcp:resources",
        label = "MCP Resources",
        description = "Read android://screen/tree, device/info, and active notifications"
    ),
    PROMPTS(
        id = "mcp:prompts",
        label = "MCP Prompts",
        description = "List and fetch built-in Android automation prompt templates"
    ),
    OFFLINE_ACCESS(
        id = "offline_access",
        label = "Refresh Tokens",
        description = "Allow rotating refresh tokens for long-lived AI connector sessions",
        isElevated = true
    );

    companion object {
        fun fromId(raw: String): OAuthScope? {
            val normalized = raw.trim().lowercase()
            return when (normalized) {
                "mcp:tools" -> null // legacy wildcard handled by parseScopeString
                else -> entries.firstOrNull { it.id == normalized }
            }
        }

        fun parseScopeString(raw: String?): Set<OAuthScope> {
            if (raw.isNullOrBlank()) return emptySet()
            val tokens = raw.trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
            val result = linkedSetOf<OAuthScope>()
            tokens.forEach { token ->
                if (token.equals("mcp:tools", ignoreCase = true)) {
                    result.add(TOOLS_READ)
                    result.add(TOOLS_WRITE)
                } else {
                    fromId(token)?.let { result.add(it) }
                }
            }
            return result
        }
    }
}

enum class OAuthClientType(val label: String, val authMethod: String, val summary: String) {
    CONFIDENTIAL(
        label = "Confidential (Secret)",
        authMethod = "client_secret_basic",
        summary = "Server or trusted AI client authenticated with Client ID + Client Secret"
    ),
    PUBLIC_PKCE(
        label = "Public (PKCE S256)",
        authMethod = "none",
        summary = "Connector or browser client authenticated via OAuth 2.1 PKCE S256"
    )
}

data class OAuthClientCredential(
    val clientId: String,
    val clientName: String,
    val clientType: OAuthClientType = OAuthClientType.PUBLIC_PKCE,
    val clientSecretHash: String? = null,
    val secretPreview: String? = null,
    val redirectUris: List<String> = emptyList(),
    val allowedScopes: Set<OAuthScope> = OAuthScope.entries.toSet(),
    val enabled: Boolean = true,
    val isDynamicRegistration: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class OAuthSecurityPolicy(
    val defaultScopes: Set<OAuthScope> = OAuthScope.entries.toSet(),
    val requirePkceS256: Boolean = true,
    val allowDynamicRegistration: Boolean = true,
    val allowClientCredentialsGrant: Boolean = true,
    val accessTokenTtlMinutes: Int = 43_200, // 30 days
    val refreshTokenTtlDays: Int = 365, // 1 year
    val rotateRefreshTokens: Boolean = false, // Keep same token on refresh so AI clients stay connected
    val encryptTokenVault: Boolean = true,
    val autoRotateExpiringTokens: Boolean = true,
    val rotationLeadMinutes: Int = 15,
    val rotationScheduleDays: Int = 90,
    val vaultKeyVersion: Int = 1,
    val lastVaultKeyRotationAtMs: Long? = null
)

enum class TunnelMode(val label: String, val hint: String) {
    NGROK(
        "ngrok Static Domain",
        "Free default: 1 permanent static HTTPS domain (*.ngrok-free.app) + Keystore-encrypted authtoken"
    ),
    CLOUDFLARE(
        "Cloudflare Tunnel",
        "Free tunnel with unlimited bandwidth — fixed custom HTTPS domain via Keystore-encrypted token"
    ),
    CUSTOM_E2E(
        "Tailscale Funnel",
        "100% free permanent HTTPS URL (*.ts.net) via Tailscale Funnel — no custom domain needed"
    ),
    PERSISTENT_RELAY(
        "Cloudflare Worker Relay",
        "Optional permanent WSS relay on a free *.workers.dev subdomain"
    ),
    BUILT_IN_HTTPS(
        "Legacy Dynamic HTTPS",
        "Not recommended: rotating free subdomain that breaks saved MCP connector URLs"
    ),
    LOCAL_LAN(
        "Local Wi-Fi / ADB",
        "Direct https://<LAN-IP>:<port>/mcp or USB adb reverse (local only)"
    )
}

enum class EndpointDurability(val badge: String, val isTemporary: Boolean) {
    PERMANENT_CLOUD_RELAY("PERMANENT RELAY", false),
    PERMANENT_CUSTOM_HTTPS("PERMANENT HTTPS", false),
    TEMPORARY_LOCA_LT("TEMP loca.lt", true),
    TEMPORARY_QUICK_TUNNEL("AUTO-RENEW HTTPS", true),
    LOCAL_LAN_ONLY("LOCAL LAN", false)
}

enum class TunnelStatus(val label: String) {
    IDLE("STANDBY"),
    CONNECTING("CONNECTING..."),
    CONNECTED("CONNECTED"),
    ERROR("TUNNEL ERROR")
}

enum class TunnelTransportProfile(
    val label: String,
    val badge: String,
    val summary: String
) {
    AUTO_ADAPTIVE(
        label = "Auto Adaptive",
        badge = "AUTO",
        summary = "Automatically cascades Pinggy Port-443, Pinggy Edge & localhost.run SSH with DoH IPv4"
    ),
    ALT_SNI_LOCA_LT(
        label = "Pinggy Edge 443",
        badge = "PINGGY",
        summary = "Prioritizes free.pinggy.io:443 SSH-HTTPS edge route"
    ),
    TLS_1_2_STRICT(
        label = "localhost.run SSH",
        badge = "LHR.LIFE",
        summary = "Prioritizes nokey@localhost.run port-22/443 splash-free HTTPS forwarding"
    ),
    PORT_80_LEASE(
        label = "Pinggy Direct DoH",
        badge = "PINGGY DoH",
        summary = "Resolves Pinggy port-443 endpoint via 1.1.1.1 DoH IPv4 to bypass carrier DNS hijacking"
    ),
    DIRECT_DOH_IPV4(
        label = "Direct DoH IPv4",
        badge = "DIRECT IP",
        summary = "Connects straight to DoH-verified IPv4 without ISP DNS interference"
    ),
    UPSTREAM_PROXY(
        label = "HTTP / SOCKS5 Proxy",
        badge = "PROXY",
        summary = "Routes SSH HTTPS tunnel handshakes and traffic through a custom proxy"
    )
}

enum class TunnelProxyType(val label: String, val defaultPort: Int) {
    SOCKS5("SOCKS5", 9050),
    HTTP_CONNECT("HTTP CONNECT", 7890)
}

object TunnelReconnectDefaults {
    const val DEFAULT_BASE_MS: Long = 1_000L
    const val MIN_BASE_MS: Long = 500L
    const val MAX_BASE_MS: Long = 10_000L

    const val DEFAULT_MAX_MS: Long = 30_000L
    const val MIN_MAX_MS: Long = 4_000L
    const val MAX_MAX_MS: Long = 120_000L

    const val DEFAULT_JITTER_PCT: Int = 25
    const val MIN_JITTER_PCT: Int = 0
    const val MAX_JITTER_PCT: Int = 50

    fun normalizeBaseMs(raw: Long): Long = raw.coerceIn(MIN_BASE_MS, MAX_BASE_MS)

    fun normalizeMaxMs(raw: Long, baseMs: Long): Long =
        raw.coerceIn(maxOf(MIN_MAX_MS, baseMs * 2L), MAX_MAX_MS)

    fun normalizeJitterPct(raw: Int): Int = raw.coerceIn(MIN_JITTER_PCT, MAX_JITTER_PCT)

    fun normalizeProxyPort(raw: Int, fallbackType: TunnelProxyType): Int =
        if (raw in 1..65535) raw else fallbackType.defaultPort
}

enum class TokenOptimizationLevel(val label: String, val summary: String) {
    AGGRESSIVE("Ultra Compact", "Interactive & text nodes only (~85% fewer tokens)"),
    BALANCED("Balanced", "Compact tree with hierarchy hints (~70% fewer tokens)"),
    DETAILED("Detailed", "Full view IDs, bounds, and class names")
}

enum class PiiCategory(val id: String, val label: String, val placeholderPrefix: String) {
    EMAIL("email", "Email Addresses", "EMAIL"),
    PHONE("phone", "Phone Numbers", "PHONE"),
    CREDIT_CARD("card", "Credit / Debit Cards", "CARD"),
    IBAN("iban", "Bank IBANs", "IBAN"),
    NATIONAL_ID("ssn", "SSN / National IDs", "ID"),
    OTP_CODE("otp", "2FA & OTP Codes", "OTP"),
    IP_ADDRESS("ip", "IPv4 Addresses", "IP")
}

enum class ToolCategory(val label: String) {
    SCREEN("Screen & Gestures"),
    BROWSER("Browser Control"),
    SYSTEM("System & Navigation"),
    APPS("Apps & Intents"),
    DEVICE("Device & Utilities"),
    FILES_SHELL("Files & Shell"),
    AI_AGENT("Autonomous AI")
}

enum class AiProvider(val id: String, val label: String, val badge: String) {
    GEMINI_BUILT_IN("gemini", "Gemini", "Built-in"),
    CLAUDE_API("claude", "Claude", "MCP / Optional Key"),
    CHATGPT_API("chatgpt", "ChatGPT", "Optional Key")
}

data class PrivacySettings(
    val enabled: Boolean = true,
    val restoreOnType: Boolean = true,
    val enabledCategories: Set<PiiCategory> = PiiCategory.entries.toSet(),
    val customKeywords: List<String> = emptyList()
)

data class MountedPhoneFolder(
    val uri: String,
    val displayName: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

enum class DeviceDownloadSource(val label: String) {
    DOWNLOADS_DIR("Downloads"),
    SAF_FOLDER("SAF Folder"),
    VAULT_CACHED("Downloads Vault"),
    SAF_PICKED("Picked File")
}

data class DeviceDownloadEntry(
    val id: String,
    val uri: String,
    val displayName: String,
    val relativePath: String = "Download",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val source: DeviceDownloadSource = DeviceDownloadSource.DOWNLOADS_DIR,
    val cachedBridgeFileName: String = "",
    val canRemove: Boolean = false
)

data class MountedPhoneFile(
    val uri: String,
    val displayName: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val addedAtMs: Long = System.currentTimeMillis(),
    val cachedBridgeFileName: String = "",
    val lastModifiedMs: Long = 0L,
    val relativePath: String = ""
)

data class TermuxBridgeConfig(
    val enabled: Boolean = true,
    val port: Int = 8765,
    val authToken: String = "tmx_${UUID.randomUUID().toString().replace("-", "").take(24)}"
)

enum class Lighting3DPreset(
    val label: String,
    val keyLightIntensity: Float,
    val lightAzimuthDeg: Float,
    val ambientGlow: Float
) {
    STUDIO_CYAN("Studio Cyan", 0.78f, 42f, 0.55f),
    SOLAR_WARM("Solar Warm", 0.86f, 132f, 0.62f),
    CYBER_NEON("Cyber Neon", 0.94f, 225f, 0.88f),
    STEALTH_LOW("Stealth", 0.36f, 310f, 0.25f),
    CUSTOM("Custom", 0.78f, 42f, 0.55f)
}

data class DownloadsRenderer3DConfig(
    val lightingPreset: Lighting3DPreset = Lighting3DPreset.STUDIO_CYAN,
    val keyLightIntensity: Float = 0.78f,
    val lightAzimuthDeg: Float = 42f,
    val ambientGlow: Float = 0.55f,
    val orbitSensitivity: Float = 1.0f,
    val autoOrbit: Boolean = true
)

enum class TermuxLinkState(val label: String) {
    STANDBY("STANDBY"),
    PROBING("PROBING"),
    ONLINE("ONLINE"),
    DEGRADED("DEGRADED"),
    AUTH_ERROR("AUTH ERR"),
    OFFLINE("OFFLINE")
}

data class TermuxProbeSample(
    val timestampMs: Long = System.currentTimeMillis(),
    val latencyMs: Long? = null,
    val reachable: Boolean = false,
    val httpCode: Int? = null
)

enum class TermuxPacketChannel(val label: String) {
    TERMUX_HEALTH("HEALTH"),
    TERMUX_EXEC("EXEC"),
    PHONE_SHELL("PHONE SH")
}

data class TermuxPacketLog(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val channel: TermuxPacketChannel,
    val method: String,
    val endpoint: String,
    val statusCode: Int? = null,
    val statusLabel: String,
    val durationMs: Long,
    val requestBytes: Int,
    val responseBytes: Int,
    val success: Boolean,
    val summary: String,
    val requestHeadersPreview: String = "",
    val requestPayloadPreview: String = "",
    val responsePayloadPreview: String = "",
    val errorDetail: String? = null
)

data class TermuxCommandHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val command: String,
    val target: String = "workspace+/downloads",
    val exitCode: Int = 0,
    val success: Boolean = true,
    val durationMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val outputPreview: String = ""
)

data class TermuxBridgeStatus(
    val isTermuxInstalled: Boolean = false,
    val isChecking: Boolean = false,
    val isConnected: Boolean = false,
    val isRunningCommand: Boolean = false,
    val linkState: TermuxLinkState = TermuxLinkState.STANDBY,
    val autoMonitorEnabled: Boolean = true,
    val latencyMs: Long? = null,
    val avgLatencyMs: Long? = null,
    val minLatencyMs: Long? = null,
    val maxLatencyMs: Long? = null,
    val lastCheckedAtMs: Long = 0L,
    val latencyHistory: List<TermuxProbeSample> = emptyList(),
    val totalChecks: Int = 0,
    val successfulChecks: Int = 0,
    val failedChecks: Int = 0,
    val packetTxCount: Int = 0,
    val packetRxCount: Int = 0,
    val uptimePercent: Int = 0,
    val termuxHome: String = "",
    val bridgeCwd: String = "",
    val storageReady: Boolean = false,
    val statusMessage: String = "Bridge standby. Copy setup command and run it in Termux.",
    val lastCommandOutput: String? = null
)

object MacroLatencyThresholdDefaults {
    const val MIN_WARNING_MS = 100L
    const val MAX_WARNING_MS = 60_000L
    const val MIN_GAP_MS = 200L
    const val MAX_CRITICAL_MS = 120_000L
    const val DEFAULT_WARNING_MS = 1500L
    const val DEFAULT_CRITICAL_MS = 3000L

    fun normalize(warningMs: Long, criticalMs: Long): Pair<Long, Long> {
        val safeWarn = warningMs.coerceIn(MIN_WARNING_MS, MAX_WARNING_MS)
        val safeCrit = criticalMs.coerceIn(safeWarn + MIN_GAP_MS, MAX_CRITICAL_MS)
        return safeWarn to safeCrit
    }
}

object TunnelAutoTurboDefaults {
    const val MIN_WS_PING_THRESHOLD_MS = 100L
    const val MAX_WS_PING_THRESHOLD_MS = 10_000L
    const val DEFAULT_WS_PING_THRESHOLD_MS = 4000L

    fun normalize(ms: Long): Long = ms.coerceIn(MIN_WS_PING_THRESHOLD_MS, MAX_WS_PING_THRESHOLD_MS)
}

enum class MacroBackoffStrategy(
    val label: String,
    val shortBadge: String,
    val description: String
) {
    FIXED(
        label = "Fixed",
        shortBadge = "FIXED",
        description = "Waits the same delay before every retry attempt"
    ),
    LINEAR(
        label = "Linear",
        shortBadge = "LINEAR",
        description = "Increases evenly per attempt: base × attempt"
    ),
    EXPONENTIAL(
        label = "Exponential",
        shortBadge = "EXP",
        description = "Scales multiplicatively: base × multiplier^(attempt - 1)"
    ),
    CUSTOM(
        label = "Custom Steps",
        shortBadge = "CUSTOM",
        description = "Uses an explicit millisecond delay for each retry step"
    )
}

data class MacroRetryPolicyConfig(
    val enabled: Boolean = true,
    val maxRetries: Int = MacroRetryDefaults.DEFAULT_MAX_RETRIES,
    val strategy: MacroBackoffStrategy = MacroBackoffStrategy.EXPONENTIAL,
    val initialBackoffMs: Long = MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS,
    val multiplier: Float = MacroRetryDefaults.DEFAULT_BACKOFF_MULTIPLIER,
    val maxBackoffMs: Long = MacroRetryDefaults.DEFAULT_MAX_BACKOFF_MS,
    val jitterPercent: Int = 0,
    val customIntervalsMs: List<Long> = MacroRetryDefaults.DEFAULT_CUSTOM_INTERVALS_MS
)

object MacroRetryDefaults {
    const val MIN_RETRIES = 1
    const val MAX_RETRIES = 10
    const val DEFAULT_MAX_RETRIES = 3

    const val MIN_BACKOFF_MS = 200L
    const val MAX_BACKOFF_MS = 30_000L
    const val MIN_MAX_BACKOFF_MS = 500L
    const val MAX_CAP_BACKOFF_MS = 60_000L
    const val DEFAULT_INITIAL_BACKOFF_MS = 900L

    const val MIN_MULTIPLIER = 1.0f
    const val MAX_MULTIPLIER = 4.0f
    const val DEFAULT_BACKOFF_MULTIPLIER = 1.75f
    const val DEFAULT_MAX_BACKOFF_MS = 10_000L

    const val MIN_JITTER_PERCENT = 0
    const val MAX_JITTER_PERCENT = 30

    val DEFAULT_CUSTOM_INTERVALS_MS = listOf(900L, 1600L, 2400L)

    fun normalizeRetries(retries: Int): Int = retries.coerceIn(MIN_RETRIES, MAX_RETRIES)

    fun normalizeBackoffMs(ms: Long): Long = ms.coerceIn(MIN_BACKOFF_MS, MAX_BACKOFF_MS)

    fun normalizeMaxBackoffMs(maxMs: Long, baseMs: Long): Long {
        val safeBase = normalizeBackoffMs(baseMs)
        val floor = maxOf(safeBase, MIN_MAX_BACKOFF_MS)
        return maxMs.coerceIn(floor, MAX_CAP_BACKOFF_MS)
    }

    fun normalizeMultiplier(multiplier: Float): Float {
        val clamped = multiplier.coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER)
        return kotlin.math.round(clamped * 100f) / 100f
    }

    fun normalizeJitterPercent(percent: Int): Int =
        percent.coerceIn(MIN_JITTER_PERCENT, MAX_JITTER_PERCENT)

    fun normalizeCustomIntervals(
        intervals: List<Long>,
        targetCount: Int,
        fallbackBaseMs: Long
    ): List<Long> {
        val count = normalizeRetries(targetCount)
        val safeBase = normalizeBackoffMs(fallbackBaseMs)
        if (intervals.isEmpty()) {
            return (1..count).map { attempt ->
                if (attempt <= DEFAULT_CUSTOM_INTERVALS_MS.size && safeBase == DEFAULT_INITIAL_BACKOFF_MS) {
                    DEFAULT_CUSTOM_INTERVALS_MS[attempt - 1]
                } else {
                    (safeBase * attempt).coerceIn(MIN_BACKOFF_MS, MAX_CAP_BACKOFF_MS)
                }
            }
        }
        return (0 until count).map { idx ->
            val raw = intervals.getOrNull(idx)
                ?: intervals.lastOrNull()?.let { last ->
                    (last * 1.4f).toLong().coerceAtLeast(safeBase)
                }
                ?: safeBase
            raw.coerceIn(MIN_BACKOFF_MS, MAX_CAP_BACKOFF_MS)
        }
    }

    fun computeNominalDelayForAttempt(
        attemptNumber: Int,
        policy: MacroRetryPolicyConfig
    ): Long {
        val attempt = attemptNumber.coerceIn(1, MAX_RETRIES)
        val base = normalizeBackoffMs(policy.initialBackoffMs)
        val cap = normalizeMaxBackoffMs(policy.maxBackoffMs, base)
        val mult = normalizeMultiplier(policy.multiplier)
        val raw = when (policy.strategy) {
            MacroBackoffStrategy.FIXED -> base
            MacroBackoffStrategy.LINEAR -> base * attempt
            MacroBackoffStrategy.EXPONENTIAL -> {
                var factor = 1.0
                repeat(attempt - 1) { factor *= mult.toDouble() }
                kotlin.math.round(base.toDouble() * factor).toLong()
            }
            MacroBackoffStrategy.CUSTOM -> {
                val list = normalizeCustomIntervals(
                    policy.customIntervalsMs,
                    policy.maxRetries,
                    base
                )
                list.getOrElse(attempt - 1) { list.lastOrNull() ?: base }
            }
        }
        return raw.coerceIn(MIN_BACKOFF_MS, cap)
    }

    fun computeDelayForAttempt(
        attemptNumber: Int,
        policy: MacroRetryPolicyConfig,
        applyJitter: Boolean = true
    ): Long {
        val nominal = computeNominalDelayForAttempt(attemptNumber, policy)
        val jitter = normalizeJitterPercent(policy.jitterPercent)
        if (!applyJitter || jitter <= 0) return nominal
        val base = normalizeBackoffMs(policy.initialBackoffMs)
        val cap = normalizeMaxBackoffMs(policy.maxBackoffMs, base)
        val fraction = (jitter / 100.0) * (kotlin.random.Random.nextDouble(-1.0, 1.0))
        val adjusted = kotlin.math.round(nominal * (1.0 + fraction)).toLong()
        return adjusted.coerceIn(MIN_BACKOFF_MS, cap)
    }

    fun computeBackoffSchedule(policy: MacroRetryPolicyConfig): List<Long> {
        val count = normalizeRetries(policy.maxRetries)
        return (1..count).map { attempt ->
            computeNominalDelayForAttempt(attempt, policy)
        }
    }
}

object TouchFeedbackDefaults {
    const val DEFAULT_HAPTIC_INTENSITY: Float = 0.65f
    const val MIN_HAPTIC_INTENSITY: Float = 0.15f
    const val MAX_HAPTIC_INTENSITY: Float = 1.0f

    const val DEFAULT_CLICK_FREQ_HZ: Int = 1420
    const val MIN_CLICK_FREQ_HZ: Int = 500
    const val MAX_CLICK_FREQ_HZ: Int = 2600

    fun normalizeHapticIntensity(value: Float): Float =
        value.coerceIn(MIN_HAPTIC_INTENSITY, MAX_HAPTIC_INTENSITY)

    fun normalizeClickFrequencyHz(value: Int): Int =
        value.coerceIn(MIN_CLICK_FREQ_HZ, MAX_CLICK_FREQ_HZ)
}

enum class AppThemeMode(
    val label: String,
    val shortBadge: String,
    val summary: String
) {
    DARK(
        label = "Obsidian Dark",
        shortBadge = "DARK",
        summary = "Deep space obsidian panels with glowing cyan/emerald glass rims"
    ),
    LIGHT(
        label = "Prism Light",
        shortBadge = "LIGHT",
        summary = "Luminous frosted slate-crystal panels with high-contrast ink"
    ),
    SYSTEM(
        label = "Auto System",
        shortBadge = "AUTO",
        summary = "Matches Android system night mode automatically"
    )
}

enum class GlassmorphismStyle(
    val label: String,
    val shortBadge: String,
    val summary: String,
    val panelAlphaDark: Float,
    val panelAlphaLight: Float,
    val innerAlphaDark: Float,
    val innerAlphaLight: Float,
    val chromeAlphaDark: Float,
    val chromeAlphaLight: Float,
    val borderGlowAlpha: Float,
    val specularAlpha: Float,
    val accentTintAlpha: Float
) {
    CRYSTAL_GLASS(
        label = "Crystal Glass",
        shortBadge = "CRYSTAL",
        summary = "High-translucency frosted panes with luminous cyan bevels",
        panelAlphaDark = 0.62f,
        panelAlphaLight = 0.68f,
        innerAlphaDark = 0.46f,
        innerAlphaLight = 0.56f,
        chromeAlphaDark = 0.72f,
        chromeAlphaLight = 0.78f,
        borderGlowAlpha = 0.58f,
        specularAlpha = 0.17f,
        accentTintAlpha = 0.11f
    ),
    AURORA_FROST(
        label = "Aurora Frost",
        shortBadge = "AURORA",
        summary = "Balanced translucent frosted glass with crisp contrast",
        panelAlphaDark = 0.78f,
        panelAlphaLight = 0.82f,
        innerAlphaDark = 0.62f,
        innerAlphaLight = 0.72f,
        chromeAlphaDark = 0.84f,
        chromeAlphaLight = 0.88f,
        borderGlowAlpha = 0.44f,
        specularAlpha = 0.12f,
        accentTintAlpha = 0.08f
    ),
    LIQUID_NEON(
        label = "Liquid Prism",
        shortBadge = "LIQUID",
        summary = "Deep holographic glass with vivid spectral edge refraction",
        panelAlphaDark = 0.52f,
        panelAlphaLight = 0.58f,
        innerAlphaDark = 0.36f,
        innerAlphaLight = 0.46f,
        chromeAlphaDark = 0.66f,
        chromeAlphaLight = 0.72f,
        borderGlowAlpha = 0.76f,
        specularAlpha = 0.24f,
        accentTintAlpha = 0.17f
    ),
    SOLID_SLATE(
        label = "Crisp Solid",
        shortBadge = "SOLID",
        summary = "High-opacity matte control panels for bright daylight readability",
        panelAlphaDark = 0.96f,
        panelAlphaLight = 0.98f,
        innerAlphaDark = 0.92f,
        innerAlphaLight = 0.95f,
        chromeAlphaDark = 0.96f,
        chromeAlphaLight = 0.98f,
        borderGlowAlpha = 0.24f,
        specularAlpha = 0.04f,
        accentTintAlpha = 0.02f
    )
}

object ThemeGlassDefaults {
    val DEFAULT_THEME_MODE: AppThemeMode = AppThemeMode.DARK
    val DEFAULT_GLASS_STYLE: GlassmorphismStyle = GlassmorphismStyle.AURORA_FROST

    fun nextThemeMode(current: AppThemeMode): AppThemeMode = when (current) {
        AppThemeMode.DARK -> AppThemeMode.LIGHT
        AppThemeMode.LIGHT -> AppThemeMode.SYSTEM
        AppThemeMode.SYSTEM -> AppThemeMode.DARK
    }
}

data class NetworkLatencyTelemetry(
    val wsStatusLabel: String = "STANDBY",
    val lastRttMs: Long? = null,
    val avgRttMs: Long? = null,
    val jitterMs: Long? = null,
    val packetLossPercent: Int = 0,
    val isPublicWss: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class ServerConfig(
    val port: Int = 3080,
    val bindAllInterfaces: Boolean = true,
    val continuousServerEnabled: Boolean = true,
    val startOnBootEnabled: Boolean = true,
    val continuousAccessibilityEnabled: Boolean = true,
    val lockServerUrl: Boolean = true,
    val autoStartTunnelOnLaunch: Boolean = true,
    val autoCopyClaudeUrlOnConnect: Boolean = true,
    val universalSingleUrlMode: Boolean = true,
    val connectorLinkAudioEnabled: Boolean = true,
    val connectorLinkHapticsEnabled: Boolean = true,
    val authMode: AuthMode = AuthMode.OPEN_LAN,
    val bearerToken: String = "arc_mcp_${UUID.randomUUID().toString().replace("-", "").take(20)}",
    val tunnelMode: TunnelMode = TunnelMode.NGROK,
    val customPublicUrl: String = "",
    val tunnelSubdomain: String = "",
    val persistentRelayUrl: String = "",
    val persistentRelaySecret: String = "",
    val tunnelAuthToken: String = "",
    val tokenOptimization: TokenOptimizationLevel = TokenOptimizationLevel.BALANCED,
    val readOnlyMode: Boolean = false,
    val disabledTools: Set<String> = emptySet(),
    val privacy: PrivacySettings = PrivacySettings(),
    val activeAiProvider: AiProvider = AiProvider.GEMINI_BUILT_IN,
    val claudeApiKey: String = "",
    val claudeModel: String = "claude-sonnet-4-20250514",
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini",
    val githubUpdateRepo: String = "",
    val githubUpdateToken: String = "",
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val skippedUpdateTag: String = "",
    val oauthSecurity: OAuthSecurityPolicy = OAuthSecurityPolicy(),
    val gestureAudioEnabled: Boolean = true,
    val gestureHapticsEnabled: Boolean = true,
    val gestureHapticIntensity: Float = TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY,
    val gestureClickFrequencyHz: Int = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ,
    val screenGestureOverlayEnabled: Boolean = true,
    val gestureTrailsEnabled: Boolean = true,
    val macroLatencyWarningEnabled: Boolean = true,
    val macroLatencyWarningMs: Long = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
    val macroLatencyCriticalMs: Long = MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS,
    val macroLatencyAudioAlertEnabled: Boolean = true,
    val macroLatencyVibrationAlertEnabled: Boolean = true,
    val mountedPhoneFolders: List<MountedPhoneFolder> = emptyList(),
    val mountedPhoneFiles: List<MountedPhoneFile> = emptyList(),
    val termuxBridge: TermuxBridgeConfig = TermuxBridgeConfig(),
    val downloadsRenderer3D: DownloadsRenderer3DConfig = DownloadsRenderer3DConfig(),
    val turboTunnelEnabled: Boolean = false,
    val turboRelayRegionId: String = "",
    val turboRelayLabel: String = "",
    val turboRelayHost: String = "",
    val turboRelayIp: String = "",
    val customRelayHost: String = "",
    val autoTurboOnHighWsPing: Boolean = false,
    val wsPingWarningThresholdMs: Long = TunnelAutoTurboDefaults.DEFAULT_WS_PING_THRESHOLD_MS,
    val autoReconnectOnWsDrop: Boolean = true,
    val autoRetryFailedMacrosOnLatencySpike: Boolean = true,
    val macroMaxLatencyRetries: Int = MacroRetryDefaults.DEFAULT_MAX_RETRIES,
    val macroBackoffStrategy: MacroBackoffStrategy = MacroBackoffStrategy.EXPONENTIAL,
    val macroInitialBackoffMs: Long = MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS,
    val macroBackoffMultiplier: Float = MacroRetryDefaults.DEFAULT_BACKOFF_MULTIPLIER,
    val macroMaxBackoffMs: Long = MacroRetryDefaults.DEFAULT_MAX_BACKOFF_MS,
    val macroBackoffJitterPercent: Int = 0,
    val macroCustomBackoffIntervalsMs: List<Long> = MacroRetryDefaults.DEFAULT_CUSTOM_INTERVALS_MS,
    val tunnelTransportProfile: TunnelTransportProfile = TunnelTransportProfile.AUTO_ADAPTIVE,
    val tunnelProxyType: TunnelProxyType = TunnelProxyType.SOCKS5,
    val tunnelProxyHost: String = "",
    val tunnelProxyPort: Int = TunnelProxyType.SOCKS5.defaultPort,
    val tunnelBackoffBaseMs: Long = TunnelReconnectDefaults.DEFAULT_BASE_MS,
    val tunnelBackoffMaxMs: Long = TunnelReconnectDefaults.DEFAULT_MAX_MS,
    val tunnelBackoffJitterPct: Int = TunnelReconnectDefaults.DEFAULT_JITTER_PCT,
    val themeMode: AppThemeMode = ThemeGlassDefaults.DEFAULT_THEME_MODE,
    val glassStyle: GlassmorphismStyle = ThemeGlassDefaults.DEFAULT_GLASS_STYLE,
    val flowchartSoundPack: FlowchartAudioSoundPack = FlowchartAudioSoundPack.CYBER_SYNTH,
    val flowchartAudioEnabled: Boolean = true,
    val flowchartAudioVolume: Float = FlowchartAudioDefaults.DEFAULT_VOLUME,
    val flowchartAudioPitchMultiplier: Float = FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER,
    val flowchartNodeHapticsEnabled: Boolean = true,
    val flowchartMelodicProgressionEnabled: Boolean = true
) {
    fun toFlowchartAudioConfig(): FlowchartAudioConfig = FlowchartAudioConfig(
        soundPack = flowchartSoundPack,
        enabled = flowchartAudioEnabled,
        volume = FlowchartAudioDefaults.normalizeVolume(flowchartAudioVolume),
        pitchMultiplier = FlowchartAudioDefaults.normalizePitchMultiplier(flowchartAudioPitchMultiplier),
        hapticsEnabled = flowchartNodeHapticsEnabled,
        melodicProgressionEnabled = flowchartMelodicProgressionEnabled
    )
    fun toMacroRetryPolicy(): MacroRetryPolicyConfig {
        val safeRetries = MacroRetryDefaults.normalizeRetries(macroMaxLatencyRetries)
        val safeBase = MacroRetryDefaults.normalizeBackoffMs(macroInitialBackoffMs)
        val safeCap = MacroRetryDefaults.normalizeMaxBackoffMs(macroMaxBackoffMs, safeBase)
        return MacroRetryPolicyConfig(
            enabled = autoRetryFailedMacrosOnLatencySpike,
            maxRetries = safeRetries,
            strategy = macroBackoffStrategy,
            initialBackoffMs = safeBase,
            multiplier = MacroRetryDefaults.normalizeMultiplier(macroBackoffMultiplier),
            maxBackoffMs = safeCap,
            jitterPercent = MacroRetryDefaults.normalizeJitterPercent(macroBackoffJitterPercent),
            customIntervalsMs = MacroRetryDefaults.normalizeCustomIntervals(
                macroCustomBackoffIntervalsMs,
                safeRetries,
                safeBase
            )
        )
    }

    fun normalizedPersistentRelayBase(): String =
        normalizePublicHttpsUrl(persistentRelayUrl)

    fun normalizedCustomPublicBase(): String =
        normalizePublicHttpsUrl(customPublicUrl)

    fun persistentRelayWebSocketUrl(): String {
        val base = normalizedPersistentRelayBase()
        if (base.isBlank()) return ""
        val wsBase = when {
            base.startsWith("https://", ignoreCase = true) -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://", ignoreCase = true) -> "ws://" + base.removePrefix("http://")
            else -> "wss://$base"
        }
        val token = persistentRelaySecret.trim()
        return if (token.isNotBlank()) {
            val encoded = runCatching {
                java.net.URLEncoder.encode(token, "UTF-8")
            }.getOrDefault(token)
            "$wsBase/_relay/connect?token=$encoded"
        } else {
            "$wsBase/_relay/connect"
        }
    }

    fun pinnedTunnelBaseUrl(liveTunnelUrl: String = ""): String {
        val active = normalizePublicHttpsUrl(liveTunnelUrl)
        return if (tunnelMode == TunnelMode.BUILT_IN_HTTPS && active.startsWith("https://")) {
            active
        } else {
            ""
        }
    }

    /**
     * Canonical user-facing base URL displayed and copied across the app.
     * Always enforces `https://` scheme everywhere in the UI and connector snippets.
     */
    fun effectiveBaseUrl(localIp: String, liveTunnelUrl: String = ""): String {
        if (tunnelMode == TunnelMode.PERSISTENT_RELAY) {
            val activeRelay = normalizePublicHttpsUrl(liveTunnelUrl)
            if (activeRelay.startsWith("https://")) return activeRelay
            val configuredRelay = normalizedPersistentRelayBase()
            if (configuredRelay.startsWith("https://")) return configuredRelay
        }
        val activeBuiltIn = normalizePublicHttpsUrl(liveTunnelUrl)
        if (tunnelMode == TunnelMode.BUILT_IN_HTTPS && activeBuiltIn.startsWith("https://")) {
            return activeBuiltIn
        }
        val normalizedCustom = normalizedCustomPublicBase()
        if (tunnelMode != TunnelMode.LOCAL_LAN &&
            tunnelMode != TunnelMode.BUILT_IN_HTTPS &&
            tunnelMode != TunnelMode.PERSISTENT_RELAY &&
            normalizedCustom.startsWith("https://")
        ) {
            return normalizedCustom
        }
        val host = if (bindAllInterfaces && localIp.isNotBlank()) localIp else "127.0.0.1"
        return "https://$host:$port"
    }

    /**
     * Internal OkHttp / WebSocket monitor target URL. Uses the live public `https://` tunnel URL
     * whenever active, and falls back to the on-device `http://127.0.0.1:<port>` loopback socket
     * so carrier CLAT IPs (e.g. `192.0.0.8`) never break local self-checks.
     */
    fun probeTargetBaseUrl(localIp: String, liveTunnelUrl: String = ""): String {
        if (hasPublicHttpsUrl(liveTunnelUrl)) {
            return effectiveBaseUrl(localIp, liveTunnelUrl)
        }
        return "http://127.0.0.1:$port"
    }

    fun hasPublicHttpsUrl(liveTunnelUrl: String = ""): Boolean {
        return when (tunnelMode) {
            TunnelMode.PERSISTENT_RELAY ->
                normalizePublicHttpsUrl(liveTunnelUrl).startsWith("https://") ||
                    normalizedPersistentRelayBase().startsWith("https://")
            TunnelMode.BUILT_IN_HTTPS ->
                normalizePublicHttpsUrl(liveTunnelUrl).startsWith("https://")
            TunnelMode.LOCAL_LAN -> false
            else -> normalizedCustomPublicBase().startsWith("https://")
        }
    }

    /**
     * Returns a verified https://.../mcp URL suitable for Claude.ai / Claude Mobile / Claude Connectors
     * (which strictly reject http:// URLs), or null if no public HTTPS endpoint is currently live.
     */
    fun claudeHttpsMcpEndpoint(liveTunnelUrl: String = ""): String? {
        if (!hasPublicHttpsUrl(liveTunnelUrl)) return null
        val base = effectiveBaseUrl("", liveTunnelUrl)
        return if (base.startsWith("https://", ignoreCase = true)) "$base/mcp" else null
    }

    /**
     * Returns a verified https://.../sse URL when a public HTTPS tunnel is live, or null otherwise.
     */
    fun claudeHttpsSseEndpoint(liveTunnelUrl: String = ""): String? {
        if (!hasPublicHttpsUrl(liveTunnelUrl)) return null
        val base = effectiveBaseUrl("", liveTunnelUrl)
        return if (base.startsWith("https://", ignoreCase = true)) "$base/sse" else null
    }

    fun endpointDurability(liveTunnelUrl: String = ""): EndpointDurability {
        val candidate = effectiveBaseUrl("", liveTunnelUrl).lowercase()
        return when (tunnelMode) {
            TunnelMode.LOCAL_LAN -> EndpointDurability.LOCAL_LAN_ONLY
            TunnelMode.BUILT_IN_HTTPS -> when {
                candidate.contains(".loca.lt") -> EndpointDurability.TEMPORARY_LOCA_LT
                else -> EndpointDurability.TEMPORARY_QUICK_TUNNEL
            }
            TunnelMode.PERSISTENT_RELAY -> when {
                candidate.contains(".loca.lt") -> EndpointDurability.TEMPORARY_LOCA_LT
                candidate.contains(".trycloudflare.com") -> EndpointDurability.TEMPORARY_QUICK_TUNNEL
                normalizedPersistentRelayBase().startsWith("https://") -> EndpointDurability.PERMANENT_CLOUD_RELAY
                else -> EndpointDurability.LOCAL_LAN_ONLY
            }
            TunnelMode.CLOUDFLARE, TunnelMode.NGROK, TunnelMode.CUSTOM_E2E -> when {
                candidate.contains(".loca.lt") -> EndpointDurability.TEMPORARY_LOCA_LT
                candidate.contains(".trycloudflare.com") -> EndpointDurability.TEMPORARY_QUICK_TUNNEL
                normalizedCustomPublicBase().startsWith("https://") -> EndpointDurability.PERMANENT_CUSTOM_HTTPS
                else -> EndpointDurability.LOCAL_LAN_ONLY
            }
        }
    }

    fun isUsingTemporaryTunnel(liveTunnelUrl: String = ""): Boolean =
        endpointDurability(liveTunnelUrl).isTemporary

    fun isSplashWallBlocked(liveTunnelUrl: String = ""): Boolean =
        endpointDurability(liveTunnelUrl) == EndpointDurability.TEMPORARY_LOCA_LT

    fun isStaticDomainMode(): Boolean = StaticDomainHelper.isStaticProvider(tunnelMode)

    fun isManagedOnDeviceTunnel(): Boolean =
        tunnelMode == TunnelMode.BUILT_IN_HTTPS || tunnelMode == TunnelMode.PERSISTENT_RELAY

    fun mcpEndpoint(localIp: String, liveTunnelUrl: String = ""): String =
        "${effectiveBaseUrl(localIp, liveTunnelUrl)}/mcp"

    fun sseEndpoint(localIp: String, liveTunnelUrl: String = ""): String =
        "${effectiveBaseUrl(localIp, liveTunnelUrl)}/sse"

    /**
     * Canonical single MCP URL for pasting into ANY AI custom connector (Claude, ChatGPT,
     * Gemini, Cursor, Windsurf, VS Code, Zapier, n8n, or custom MCP clients).
     * Always begins with https:// and embeds ?token= automatically when Bearer auth is active.
     */
    fun universalConnectorUrl(localIp: String, liveTunnelUrl: String = ""): String {
        val baseMcp = claudeHttpsMcpEndpoint(liveTunnelUrl) ?: mcpEndpoint(localIp, liveTunnelUrl)
        return if (authMode == AuthMode.BEARER_TOKEN) {
            "$baseMcp?token=$bearerToken"
        } else {
            baseMcp
        }
    }

    companion object {
        /**
         * Normalizes any tunnel, relay, or MCP base URL to `https://` so every visible/copied
         * MCP endpoint across the entire app enforces HTTPS.
         */
        fun normalizePublicHttpsUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isBlank()) return ""
            val rawWithoutScheme = when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
                trimmed.startsWith("wss://", ignoreCase = true) -> trimmed.substring(6)
                trimmed.startsWith("ws://", ignoreCase = true) -> trimmed.substring(5)
                else -> trimmed
            }.substringBefore('#').substringBefore('?').trimEnd('/')
            val authority = rawWithoutScheme.substringBefore('/').trim()
            if (authority.isBlank()) return ""
            var cleaned = "https://$rawWithoutScheme".trimEnd('/')
            val suffixes = listOf("/_relay/connect", "/_relay/status", "/mcp", "/sse", "/health")
            var stripped = true
            while (stripped) {
                stripped = false
                for (suffix in suffixes) {
                    if (cleaned.endsWith(suffix, ignoreCase = true)) {
                        cleaned = cleaned.dropLast(suffix.length).trimEnd('/')
                        stripped = true
                    }
                }
            }
            return cleaned
        }

        /**
         * Returns true when [url] belongs to a temporary quick-tunnel provider that does not
         * implement the Persistent WSS Relay `/_relay/connect` endpoint.
         */
        fun isTemporaryTunnelDomain(url: String): Boolean {
            val host = runCatching {
                val normalized = normalizePublicHttpsUrl(url)
                java.net.URI(normalized).host
            }.getOrNull().orEmpty().lowercase(java.util.Locale.US)
            if (host.isBlank()) return false
            return host.endsWith(".loca.lt") ||
                host.endsWith(".trycloudflare.com") ||
                host.endsWith(".pinggy.link") ||
                host.endsWith(".pinggy-free.link") ||
                host.endsWith(".pinggy.online") ||
                host.endsWith(".lhr.life") ||
                host.endsWith(".localhost.run") ||
                host.endsWith(".serveousercontent.com") ||
                host.endsWith(".serveo.net")
        }
    }
}

data class McpToolDescriptor(
    val name: String,
    val title: String,
    val description: String,
    val category: ToolCategory,
    val isWriteAction: Boolean,
    val inputSchemaJson: String,
    val sampleArgsJson: String = "{}"
)

data class AuditLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String,
    val method: String,
    val toolName: String? = null,
    val requestSummary: String,
    val responseSummary: String,
    val durationMs: Long,
    val success: Boolean,
    val piiRedactions: Int = 0,
    val estimatedTokensSaved: Int = 0
)

data class OAuthPendingApproval(
    val requestId: String,
    val clientId: String,
    val clientName: String,
    val redirectUri: String,
    val state: String?,
    val codeChallenge: String?,
    val codeChallengeMethod: String?,
    val verificationCode: String,
    val requestedScopes: Set<OAuthScope> = OAuthScope.entries.toSet(),
    val createdAtMs: Long = System.currentTimeMillis()
)

data class OAuthAuthorizedClient(
    val sessionId: String = UUID.randomUUID().toString(),
    val clientId: String,
    val clientName: String,
    val accessToken: String,
    val refreshToken: String?,
    val grantType: String = "authorization_code",
    val grantedScopes: Set<OAuthScope> = OAuthScope.entries.toSet(),
    val tokenFingerprint: String = "arc_at_••••${accessToken.takeLast(6)}",
    val grantedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 60 * 60_000L,
    val lastUsedAtMs: Long? = null,
    val requestCount: Int = 0
)

enum class OAuthTokenAlertSeverity {
    EXPIRING_SOON,
    REAUTH_REQUIRED
}

data class OAuthReauthNotice(
    val clientId: String,
    val clientName: String,
    val tokenFingerprint: String,
    val reason: String,
    val expiredAtMs: Long = System.currentTimeMillis(),
    val canReissueLocally: Boolean = false
)

data class OAuthTokenAlert(
    val alertId: String,
    val sessionId: String? = null,
    val clientId: String,
    val clientName: String,
    val tokenFingerprint: String,
    val severity: OAuthTokenAlertSeverity,
    val reason: String,
    val expiresAtMs: Long,
    val remainingMs: Long,
    val totalTtlMs: Long,
    val canRefresh: Boolean,
    val canReissueLocally: Boolean
)

data class HealthWatchdogState(
    val foregroundActive: Boolean = false,
    val wakeLockHeld: Boolean = false,
    val wifiLockHeld: Boolean = false,
    val wakeLockTag: String = "RemoteMCP::ContinuousServerLock",
    val watchedPort: Int = 3080,
    val healthy: Boolean = false,
    val consecutiveFailures: Int = 0,
    val totalChecks: Int = 0,
    val healRestartCount: Int = 0,
    val lastCheckAtMs: Long? = null,
    val lastHealthyAtMs: Long? = null,
    val lastHealAtMs: Long? = null,
    val lastLatencyMs: Long? = null,
    val lastStatusCode: Int? = null,
    val lastError: String? = null
)

data class ServerRuntimeStats(
    val isRunning: Boolean = false,
    val boundAddress: String = "",
    val localIp: String = "127.0.0.1",
    val startedAtMs: Long? = null,
    val totalRequests: Int = 0,
    val totalToolCalls: Int = 0,
    val totalPiiRedactions: Int = 0,
    val totalTokensSaved: Int = 0,
    val activeSseClients: Int = 0,
    val lastError: String? = null,
    val liveTunnelUrl: String = "",
    val tunnelStatus: TunnelStatus = TunnelStatus.IDLE,
    val tunnelError: String? = null,
    val tunnelActiveConnections: Int = 0,
    val activeRelayLabel: String = "",
    val lastLinkedClientName: String = "",
    val lastLinkedAtMs: Long? = null,
    val watchdog: HealthWatchdogState = HealthWatchdogState()
)

data class DeviceReadiness(
    val accessibilityEnabled: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val postNotificationsGranted: Boolean = true
)

data class ToolCallTrace(
    val toolName: String,
    val argsJson: String,
    val resultText: String,
    val success: Boolean,
    val piiRedactions: Int = 0,
    val durationMs: Long = 0L
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val providerLabel: String = "",
    val toolTraces: List<ToolCallTrace> = emptyList(),
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class WorkflowRunStatus(val label: String) {
    QUEUED("QUEUED"),
    RUNNING("RUNNING"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    CANCELLED("CANCELLED")
}

data class WorkflowStepTrace(
    val stepNumber: Int,
    val thought: String,
    val toolName: String?,
    val argsJson: String,
    val outputPreview: String,
    val success: Boolean,
    val durationMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AutonomousWorkflowRun(
    val runId: String,
    val goal: String,
    val source: String,
    val status: WorkflowRunStatus,
    val dryRun: Boolean = false,
    val maxSteps: Int = 8,
    val currentStep: Int = 0,
    val activeStepSummary: String = "",
    val steps: List<WorkflowStepTrace> = emptyList(),
    val finalSummary: String = "",
    val errorMessage: String? = null,
    val modelUsed: String = "gemini-4-hydrogen",
    val startedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
)

data class CapturedNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val postTime: Long
)

enum class TelemetryLogCategory(
    val label: String,
    val shortBadge: String
) {
    WS_RECONNECT("WS Reconnects", "WS DROP"),
    WARNING_ALERT("Warning Alerts", "ALERT"),
    MACRO_RETRY("Macro Retries", "RETRY")
}

enum class TelemetryLogSeverity(val label: String) {
    INFO("Info"),
    WARNING("Warning"),
    ERROR("Critical")
}

data class TelemetryEventLog(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val category: TelemetryLogCategory,
    val severity: TelemetryLogSeverity,
    val title: String,
    val message: String,
    val source: String,
    val detail: String = ""
)
