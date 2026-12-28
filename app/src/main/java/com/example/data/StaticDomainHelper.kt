package com.example.data

import java.net.URI
import java.util.Locale

/**
 * Metadata and smart clipboard auto-fill helpers for the three supported
 * reserved static domain providers backed by [com.example.security.EncryptedTokenVault].
 */
data class StaticProviderSpec(
    val mode: TunnelMode,
    val shortName: String,
    val emoji: String,
    val freeBadge: String,
    val isCompletelyFree: Boolean,
    val costNote: String,
    val domainPlaceholder: String,
    val tokenLabel: String,
    val tokenPlaceholder: String,
    val tokenRequired: Boolean,
    val portalUrl: String,
    val portalLabel: String,
    val commandTemplate: (domainHost: String, port: Int) -> String
)

data class ClipboardStaticParseResult(
    val detectedMode: TunnelMode? = null,
    val detectedUrl: String? = null,
    val detectedToken: String? = null,
    val rejectedTempDomain: String? = null
) {
    val hasAnyValue: Boolean
        get() = detectedUrl != null || detectedToken != null || detectedMode != null
}

object StaticDomainHelper {

    val PRIMARY_PROVIDERS: List<StaticProviderSpec> = listOf(
        StaticProviderSpec(
            mode = TunnelMode.NGROK,
            shortName = "ngrok",
            emoji = "🔒",
            freeBadge = "1 FREE DOMAIN",
            isCompletelyFree = true,
            costNote = "Free account includes 1 permanent static domain (*.ngrok-free.app) + authtoken. No credit card needed (bandwidth/request limits apply on free tier).",
            domainPlaceholder = "https://your-name.ngrok-free.app",
            tokenLabel = "ngrok Authtoken (Keystore Encrypted)",
            tokenPlaceholder = "Paste authtoken from dashboard.ngrok.com",
            tokenRequired = true,
            portalUrl = "https://dashboard.ngrok.com/domains",
            portalLabel = "Get free ngrok domain",
            commandTemplate = { host, port ->
                val cleanHost = host.ifBlank { "<your-name>.ngrok-free.app" }
                "ngrok http --url=$cleanHost $port"
            }
        ),
        StaticProviderSpec(
            mode = TunnelMode.CLOUDFLARE,
            shortName = "Cloudflare Tunnel",
            emoji = "🛡️",
            freeBadge = "TUNNEL FREE*",
            isCompletelyFree = false,
            costNote = "Tunnel & unlimited bandwidth are free. *Requires a custom domain you own on Cloudflare DNS (~$10/yr if you don't own one yet).",
            domainPlaceholder = "https://mcp.yourdomain.com",
            tokenLabel = "Cloudflare Tunnel Token (Keystore Encrypted)",
            tokenPlaceholder = "Paste eyJ... token from Zero Trust",
            tokenRequired = true,
            portalUrl = "https://one.dash.cloudflare.com/",
            portalLabel = "Open Cloudflare Zero Trust",
            commandTemplate = { _, _ ->
                "cloudflared tunnel run --token <YOUR_KEYSTORE_TOKEN>"
            }
        ),
        StaticProviderSpec(
            mode = TunnelMode.CUSTOM_E2E,
            shortName = "Tailscale Funnel",
            emoji = "🌐",
            freeBadge = "100% FREE",
            isCompletelyFree = true,
            costNote = "Free Personal plan gives you a permanent HTTPS MagicDNS URL (*.ts.net) with no domain purchase needed. Enable Funnel in Tailscale Admin.",
            domainPlaceholder = "https://your-phone.tailnet.ts.net",
            tokenLabel = "Tailscale Auth Key (optional, Keystore Encrypted)",
            tokenPlaceholder = "Paste tskey-auth-... if using headless key",
            tokenRequired = false,
            portalUrl = "https://login.tailscale.com/admin/machines",
            portalLabel = "Open Tailscale Admin",
            commandTemplate = { _, port ->
                "tailscale funnel --bg $port"
            }
        )
    )

    val PRIMARY_MODES: List<TunnelMode> = PRIMARY_PROVIDERS.map { it.mode }

    fun specFor(mode: TunnelMode): StaticProviderSpec =
        PRIMARY_PROVIDERS.firstOrNull { it.mode == mode } ?: PRIMARY_PROVIDERS.first()

    fun isStaticProvider(mode: TunnelMode): Boolean =
        mode == TunnelMode.NGROK || mode == TunnelMode.CLOUDFLARE || mode == TunnelMode.CUSTOM_E2E

    fun detectProviderFromUrl(rawUrl: String): TunnelMode? {
        val normalized = ServerConfig.normalizePublicHttpsUrl(rawUrl)
        if (normalized.isBlank()) return null
        val host = runCatching { URI(normalized).host }.getOrNull().orEmpty().lowercase(Locale.US)
        return when {
            host.endsWith(".ngrok-free.app") ||
                host.endsWith(".ngrok-free.dev") ||
                host.endsWith(".ngrok.app") ||
                host.endsWith(".ngrok.dev") ||
                host.endsWith(".ngrok.io") -> TunnelMode.NGROK
            host.endsWith(".ts.net") -> TunnelMode.CUSTOM_E2E
            host.endsWith(".workers.dev") -> TunnelMode.PERSISTENT_RELAY
            host.contains(".") && !ServerConfig.isTemporaryTunnelDomain(normalized) -> TunnelMode.CLOUDFLARE
            else -> null
        }
    }

    fun extractHostOnly(rawUrl: String): String {
        val normalized = ServerConfig.normalizePublicHttpsUrl(rawUrl)
        if (normalized.isBlank()) return ""
        return runCatching { URI(normalized).host }.getOrNull().orEmpty()
    }

    /**
     * Parses whatever the user copied from ngrok, Cloudflare Zero Trust, or Tailscale:
     * - Bare static domain or `https://.../mcp` URL
     * - `ngrok http --url=https://foo.ngrok-free.app 3080`
     * - `ngrok config add-authtoken 2abc...`
     * - `cloudflared tunnel run --token eyJ...`
     * - `tailscale up --authkey=tskey-auth-...`
     * - A bare auth token (`eyJ...`, `tskey-...`, or long ngrok token)
     */
    fun parseClipboardForStaticDomain(raw: String): ClipboardStaticParseResult {
        val text = raw.trim()
        if (text.isEmpty()) return ClipboardStaticParseResult()

        var detectedMode: TunnelMode? = null
        var detectedUrl: String? = null
        var detectedToken: String? = null
        var rejectedTemp: String? = null

        // 1. CLI token extractors
        Regex("""--token[=\s]+([A-Za-z0-9._\-]{20,})""").find(text)?.groupValues?.get(1)?.let {
            detectedToken = it.trim()
            detectedMode = TunnelMode.CLOUDFLARE
        }
        Regex("""add-authtoken\s+([A-Za-z0-9._\-]{20,})""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.let {
                detectedToken = it.trim()
                detectedMode = TunnelMode.NGROK
            }
        Regex("""--auth-?key[=\s]+(tskey-[A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.let {
                detectedToken = it.trim()
                detectedMode = TunnelMode.CUSTOM_E2E
            }

        // 2. CLI URL extractor (ngrok --url=... / --domain=...)
        Regex("""--(?:url|domain)[=\s]+(\S+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.let { rawCandidate ->
                val clean = rawCandidate.trim('"', '\'', ',', ';')
                val normalized = ServerConfig.normalizePublicHttpsUrl(clean)
                if (normalized.startsWith("https://")) {
                    if (ServerConfig.isTemporaryTunnelDomain(normalized)) {
                        rejectedTemp = normalized
                    } else {
                        detectedUrl = normalized
                        detectedMode = detectProviderFromUrl(normalized) ?: detectedMode ?: TunnelMode.NGROK
                    }
                }
            }

        // 3. Bare URL or hostname in text
        if (detectedUrl == null) {
            Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE).find(text)?.value?.let { found ->
                val normalized = ServerConfig.normalizePublicHttpsUrl(found.trimEnd('.', ',', ';', ')'))
                if (normalized.startsWith("https://")) {
                    if (ServerConfig.isTemporaryTunnelDomain(normalized)) {
                        rejectedTemp = normalized
                    } else {
                        detectedUrl = normalized
                        detectedMode = detectProviderFromUrl(normalized) ?: detectedMode
                    }
                }
            }
        }
        if (detectedUrl == null && !text.contains(" ") && !text.contains("\n")) {
            val bareHostRegex = Regex("""^[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:/.*)?$""", RegexOption.IGNORE_CASE)
            if (bareHostRegex.matches(text) && !text.startsWith("eyJ")) {
                val normalized = ServerConfig.normalizePublicHttpsUrl(text)
                if (ServerConfig.isTemporaryTunnelDomain(normalized)) {
                    rejectedTemp = normalized
                } else if (normalized.startsWith("https://")) {
                    detectedUrl = normalized
                    detectedMode = detectProviderFromUrl(normalized) ?: detectedMode
                }
            }
        }

        // 4. Bare auth token detection if user copied only the token
        if (detectedToken == null && !text.contains(" ") && !text.contains("\n") && detectedUrl == null) {
            when {
                text.startsWith("tskey-", ignoreCase = true) -> {
                    detectedToken = text
                    detectedMode = TunnelMode.CUSTOM_E2E
                }
                text.startsWith("eyJ") && text.length >= 40 -> {
                    detectedToken = text
                    detectedMode = TunnelMode.CLOUDFLARE
                }
                text.length in 28..96 && text.all { it.isLetterOrDigit() || it == '_' || it == '-' } -> {
                    detectedToken = text
                    detectedMode = TunnelMode.NGROK
                }
            }
        }

        return ClipboardStaticParseResult(
            detectedMode = detectedMode,
            detectedUrl = detectedUrl,
            detectedToken = detectedToken,
            rejectedTempDomain = rejectedTemp
        )
    }

    /**
     * Builds the concise, plain-language summary of whether a provider is free to use.
     */
    fun validateStaticDomain(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "Enter your reserved static domain URL (e.g. https://your-name.ngrok-free.app)."
        val normalized = ServerConfig.normalizePublicHttpsUrl(trimmed)
        if (!normalized.startsWith("https://")) {
            return "Static domain must start with https:// (e.g. https://your-name.ngrok-free.app)."
        }
        val host = extractHostOnly(normalized)
        if (!host.contains(".")) {
            return "Enter a valid full domain name (e.g. your-name.ngrok-free.app or your-phone.tailnet.ts.net)."
        }
        if (ServerConfig.isTemporaryTunnelDomain(normalized)) {
            return "Temporary rotating domain ($host) is blocked. Use a reserved static domain from ngrok, Cloudflare Tunnel, or Tailscale Funnel so your MCP URL never changes."
        }
        return null
    }
}
