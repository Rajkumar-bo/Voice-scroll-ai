package com.example.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Protocol
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

enum class ConnectionHealthState(val label: String) {
    OFFLINE("STANDBY"),
    CONNECTING("CONNECTING"),
    CHECKING("PINGING"),
    ONLINE("CONNECTED"),
    DEGRADED("SLOW / WARN"),
    ERROR("UNREACHABLE")
}

data class TlsCertificateInfo(
    val isTls: Boolean = false,
    val verified: Boolean = false,
    val tlsVersion: String? = null,
    val cipherSuite: String? = null,
    val issuerName: String? = null,
    val subjectName: String? = null,
    val validFromMs: Long? = null,
    val expiresAtMs: Long? = null,
    val daysRemaining: Int? = null,
    val hostnameVerified: Boolean = false,
    val errorMessage: String? = null
)

data class LatencySample(
    val timestampMs: Long = System.currentTimeMillis(),
    val latencyMs: Long?,
    val httpCode: Int?,
    val reachable: Boolean,
    val detail: String,
    val tlsInfo: TlsCertificateInfo? = null
)

data class TunnelProbeState(
    val targetBaseUrl: String = "",
    val isPublicTunnel: Boolean = false,
    val health: ConnectionHealthState = ConnectionHealthState.OFFLINE,
    val isProbing: Boolean = false,
    val autoMonitorEnabled: Boolean = true,
    val lastLatencyMs: Long? = null,
    val avgLatencyMs: Long? = null,
    val minLatencyMs: Long? = null,
    val maxLatencyMs: Long? = null,
    val p95LatencyMs: Long? = null,
    val jitterMs: Long? = null,
    val totalProbes: Int = 0,
    val successfulProbes: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastHttpCode: Int? = null,
    val lastCheckedAtMs: Long? = null,
    val lastMessage: String = "Start MCP Server or configure a tunnel URL to test latency.",
    val history: List<LatencySample> = emptyList(),
    val latestTlsInfo: TlsCertificateInfo? = null
) {
    val successRatePercent: Int
        get() = if (totalProbes <= 0) 100 else ((successfulProbes * 100f) / totalProbes).toInt().coerceIn(0, 100)
}

/**
 * Probes the configured MCP tunnel/server /health endpoint over HTTP(S)
 * using a persistent, pre-warmed HTTP/2 + keep-alive connection pool and
 * 120s in-memory IPv4-prioritized DNS caching, with automatic HTTP/1.1
 * Connection: close fallback if a relay resets a pooled socket.
 */
object TunnelLatencyTester {

    const val LOCAL_FAST_MS = 150L
    const val LOCAL_WARN_MS = 400L
    const val PUBLIC_TUNNEL_FAST_MS = 500L
    const val PUBLIC_TUNNEL_WARN_MS = 1500L

    private const val DNS_CACHE_TTL_MS = 120_000L
    private const val WARMUP_TTL_MS = 90_000L

    private data class CachedDnsEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()
    private val warmedEndpoints = ConcurrentHashMap<String, Long>()

    private val fastDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            val cached = dnsCache[hostname]
            if (cached != null && cached.expiresAtMs > now && cached.addresses.isNotEmpty()) {
                return cached.addresses
            }
            val resolved = Dns.SYSTEM.lookup(hostname)
            val prioritized = resolved.sortedBy { if (it is Inet4Address) 0 else 1 }
            if (prioritized.isNotEmpty()) {
                dnsCache[hostname] = CachedDnsEntry(prioritized, now + DNS_CACHE_TTL_MS)
            }
            return prioritized
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .pingInterval(12, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(8, 10, TimeUnit.MINUTES))
            .dns(fastDns)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    private val fallbackHttp1Client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
            .dns(fastDns)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    fun fastThresholdMs(isPublicTunnel: Boolean): Long =
        if (isPublicTunnel) PUBLIC_TUNNEL_FAST_MS else LOCAL_FAST_MS

    fun warnThresholdMs(isPublicTunnel: Boolean): Long =
        if (isPublicTunnel) PUBLIC_TUNNEL_WARN_MS else LOCAL_WARN_MS

    fun classifyHealth(sample: LatencySample, isPublicTunnel: Boolean): ConnectionHealthState {
        if (!sample.reachable) return ConnectionHealthState.ERROR
        val ms = sample.latencyMs ?: return ConnectionHealthState.ONLINE
        return if (ms >= warnThresholdMs(isPublicTunnel)) {
            ConnectionHealthState.DEGRADED
        } else {
            ConnectionHealthState.ONLINE
        }
    }

    fun invalidateEndpoint(baseUrl: String) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isNotEmpty()) {
            warmedEndpoints.remove(cleanBase)
            runCatching { URI(cleanBase).host }.getOrNull()?.let { host ->
                dnsCache.remove(host)
            }
        }
        client.connectionPool.evictAll()
    }

    /**
     * Pre-warms DNS resolution, TLS session resumption, and relay worker sockets
     * with a zero-body HEAD /health request so subsequent calls & probes are fast.
     */
    suspend fun warmUp(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(cleanBase)) return@withContext false
        warmUpSync(cleanBase)
    }

    private fun warmUpSync(cleanBase: String): Boolean {
        val req = Request.Builder()
            .url("$cleanBase/health")
            .head()
            .header("Cache-Control", "no-cache")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-KeepWarm/1.0")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    warmedEndpoints[cleanBase] = System.currentTimeMillis()
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
    }

    suspend fun probeEndpoint(baseUrl: String): LatencySample = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(cleanBase)) {
            return@withContext LatencySample(
                latencyMs = null,
                httpCode = null,
                reachable = false,
                detail = "Invalid tunnel URL (must start with http:// or https://)"
            )
        }

        val lastWarm = warmedEndpoints[cleanBase] ?: 0L
        if (System.currentTimeMillis() - lastWarm > WARMUP_TTL_MS) {
            warmUpSync(cleanBase)
        }

        val probeUrl = "$cleanBase/health"
        val request = Request.Builder()
            .url(probeUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-LatencyTester/1.0")
            .get()
            .build()

        val startNs = System.nanoTime()
        val isHttpsTarget = cleanBase.startsWith("https://", ignoreCase = true)
        try {
            executeProbeCall(client, request, cleanBase, startNs, fallbackUsed = false, isHttpsTarget = isHttpsTarget)
        } catch (e: SSLException) {
            warmedEndpoints.remove(cleanBase)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val msg = e.localizedMessage ?: e.javaClass.simpleName
            LatencySample(
                latencyMs = null,
                httpCode = null,
                reachable = false,
                detail = "TLS Verification Failed: $msg (${elapsedMs}ms)",
                tlsInfo = TlsCertificateInfo(
                    isTls = true,
                    verified = false,
                    hostnameVerified = false,
                    errorMessage = msg
                )
            )
        } catch (e: IOException) {
            // Stale pooled TLS/HTTP2 socket reset: evict pool, refresh DNS, and retry once over fresh HTTP/1.1 socket
            invalidateEndpoint(cleanBase)
            val fallbackRequest = request.newBuilder()
                .header("Connection", "close")
                .build()
            val retryStartNs = System.nanoTime()
            try {
                executeProbeCall(
                    fallbackHttp1Client,
                    fallbackRequest,
                    cleanBase,
                    retryStartNs,
                    fallbackUsed = true,
                    isHttpsTarget = isHttpsTarget
                )
            } catch (sslErr: SSLException) {
                val elapsedMs = ((System.nanoTime() - retryStartNs) / 1_000_000L).coerceAtLeast(1L)
                val msg = sslErr.localizedMessage ?: sslErr.javaClass.simpleName
                LatencySample(
                    latencyMs = null,
                    httpCode = null,
                    reachable = false,
                    detail = "TLS Verification Failed: $msg (${elapsedMs}ms)",
                    tlsInfo = TlsCertificateInfo(
                        isTls = true,
                        verified = false,
                        hostnameVerified = false,
                        errorMessage = msg
                    )
                )
            } catch (retryErr: Exception) {
                val elapsedMs = ((System.nanoTime() - retryStartNs) / 1_000_000L).coerceAtLeast(1L)
                val msg = retryErr.localizedMessage ?: "Connection failed"
                LatencySample(
                    latencyMs = null,
                    httpCode = null,
                    reachable = false,
                    detail = "${retryErr.javaClass.simpleName}: $msg (${elapsedMs}ms)",
                    tlsInfo = if (isHttpsTarget) {
                        TlsCertificateInfo(
                            isTls = true,
                            verified = false,
                            hostnameVerified = false,
                            errorMessage = msg
                        )
                    } else null
                )
            }
        } catch (e: Exception) {
            warmedEndpoints.remove(cleanBase)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val msg = e.localizedMessage ?: "Connection failed"
            LatencySample(
                latencyMs = null,
                httpCode = null,
                reachable = false,
                detail = "${e.javaClass.simpleName}: $msg (${elapsedMs}ms)",
                tlsInfo = if (isHttpsTarget) {
                    TlsCertificateInfo(
                        isTls = true,
                        verified = false,
                        hostnameVerified = false,
                        errorMessage = msg
                    )
                } else null
            )
        }
    }

    private fun executeProbeCall(
        httpClient: OkHttpClient,
        request: Request,
        cleanBase: String,
        startNs: Long,
        fallbackUsed: Boolean,
        isHttpsTarget: Boolean
    ): LatencySample {
        return httpClient.newCall(request).execute().use { resp ->
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val body = resp.body?.string().orEmpty()
            val tlsInfo = extractTlsInfo(resp, isHttpsTarget)
            if (resp.isSuccessful) {
                warmedEndpoints[cleanBase] = System.currentTimeMillis()
                val parsedStatus = runCatching { JSONObject(body).optString("status", "") }.getOrDefault("")
                val protoTag = if (fallbackUsed) " [HTTP/1.1 recovered]" else ""
                val tlsTag = if (tlsInfo.isTls && tlsInfo.verified && !tlsInfo.tlsVersion.isNullOrBlank()) {
                    " • ${tlsInfo.tlsVersion}"
                } else ""
                val detail = if (parsedStatus.equals("ok", ignoreCase = true)) {
                    "HTTP ${resp.code} OK • MCP /health verified (${elapsedMs}ms)$tlsTag$protoTag"
                } else {
                    "HTTP ${resp.code} reachable (${elapsedMs}ms)$tlsTag$protoTag"
                }
                LatencySample(
                    latencyMs = elapsedMs,
                    httpCode = resp.code,
                    reachable = true,
                    detail = detail,
                    tlsInfo = tlsInfo
                )
            } else {
                warmedEndpoints.remove(cleanBase)
                LatencySample(
                    latencyMs = elapsedMs,
                    httpCode = resp.code,
                    reachable = false,
                    detail = "HTTP ${resp.code} ${resp.message.ifBlank { "error" }} (${elapsedMs}ms)",
                    tlsInfo = tlsInfo
                )
            }
        }
    }

    private fun extractTlsInfo(resp: okhttp3.Response, isHttpsTarget: Boolean): TlsCertificateInfo {
        val handshake = resp.handshake
            ?: return TlsCertificateInfo(
                isTls = isHttpsTarget,
                verified = false,
                hostnameVerified = false,
                errorMessage = if (isHttpsTarget) "No TLS handshake metadata" else null
            )
        val leafCert = handshake.peerCertificates.firstOrNull() as? X509Certificate
        val nowMs = System.currentTimeMillis()
        val expiresAtMs = leafCert?.notAfter?.time
        val validFromMs = leafCert?.notBefore?.time
        val daysRemaining = expiresAtMs?.let { ((it - nowMs) / 86_400_000L).toInt() }
        val issuerCn = leafCert?.issuerX500Principal?.name?.let(::extractCommonName)
        val subjectCn = leafCert?.subjectX500Principal?.name?.let(::extractCommonName)
        val notExpired = expiresAtMs == null || expiresAtMs > nowMs
        val notBeforeValid = validFromMs == null || validFromMs <= nowMs
        val isVerified = notExpired && notBeforeValid && leafCert != null
        return TlsCertificateInfo(
            isTls = true,
            verified = isVerified,
            tlsVersion = handshake.tlsVersion.javaName,
            cipherSuite = handshake.cipherSuite.javaName,
            issuerName = issuerCn,
            subjectName = subjectCn,
            validFromMs = validFromMs,
            expiresAtMs = expiresAtMs,
            daysRemaining = daysRemaining,
            hostnameVerified = isVerified,
            errorMessage = when {
                !notExpired -> "TLS certificate expired"
                !notBeforeValid -> "TLS certificate not yet valid"
                leafCert == null -> "No peer certificate presented"
                else -> null
            }
        )
    }

    private fun extractCommonName(dn: String): String {
        val cnMatch = Regex("(?:^|,\\s*)CN=([^,]+)").find(dn)
        val candidate = cnMatch?.groupValues?.getOrNull(1)?.trim()
        return candidate?.takeIf { it.isNotBlank() }
            ?: dn.split(",").firstOrNull()?.trim().orEmpty()
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }
}
