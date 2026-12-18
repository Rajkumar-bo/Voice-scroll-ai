package com.example.mcp

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppStateRegistry
import com.example.data.AuthMode
import com.example.data.ServerConfig
import com.example.security.OAuthManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectorHandshakeSimulatorTest {

    private lateinit var context: Context
    private lateinit var server: McpHttpServer
    private var boundPort: Int = -1

    private fun clearOAuthState() {
        OAuthManager.revokeAllSessions()
        OAuthManager.getRegisteredClients().forEach { OAuthManager.deleteClientCredential(it.clientId) }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearOAuthState()
        AppStateRegistry.updateConfig(
            ServerConfig(
                port = 18940,
                bindAllInterfaces = false,
                authMode = AuthMode.OPEN_LAN
            )
        )
        val executor = McpToolExecutor(context)
        val rpcHandler = McpJsonRpcHandler(executor)
        server = McpHttpServer(rpcHandler = rpcHandler, appContext = context)
        val bound = server.start(port = 18940, bindAllInterfaces = false).getOrThrow()
        boundPort = bound.port
    }

    @After
    fun tearDown() {
        server.stop()
        clearOAuthState()
    }

    @Test
    fun `parseUrl extracts scheme host port path and query token accurately`() {
        val parsed = ConnectorHandshakeSimulator.parseUrl(
            "https://relay.example.workers.dev/mcp?token=abc_123"
        )
        assertTrue(parsed.validSyntax)
        assertEquals("https", parsed.scheme)
        assertEquals("relay.example.workers.dev", parsed.host)
        assertEquals(443, parsed.port)
        assertEquals("/mcp", parsed.path)
        assertTrue(parsed.hasQueryToken)
        assertEquals("token", parsed.tokenParamName)
        assertFalse(parsed.isLocalOrLan)
        assertFalse(parsed.isTemporaryTunnel)

        val localt = ConnectorHandshakeSimulator.parseUrl("https://demo-app.loca.lt/mcp")
        assertTrue(localt.validSyntax)
        assertTrue(localt.isTemporaryTunnel)

        val malformed = ConnectorHandshakeSimulator.parseUrl("not a valid url")
        assertFalse(malformed.validSyntax)
    }

    @Test
    fun `runSimulation verifies open mode URL OAuth bypass and JSON-RPC 2_0 wire format`() = runBlocking {
        val cfg = ServerConfig(
            port = boundPort,
            bindAllInterfaces = false,
            authMode = AuthMode.OPEN_LAN
        )
        AppStateRegistry.updateConfig(cfg)

        val report = ConnectorHandshakeSimulator.runSimulation(
            targetUrl = "http://127.0.0.1:$boundPort/mcp",
            profile = ConnectorClientProfile.CURSOR_IDE,
            config = cfg,
            serverRunning = true,
            actualBoundPort = boundPort
        )

        assertEquals(CheckSeverity.PASS, report.overallSeverity)
        assertEquals(0, report.failCount)
        assertEquals(McpJsonRpcHandler.PROTOCOL_VERSION, report.protocolVersion)
        assertTrue(report.toolCount > 10)
        assertTrue(report.steps.any { it.id == "oauth_discovery" && it.severity == CheckSeverity.PASS })
        assertTrue(report.steps.any { it.id == "oauth_token_exchange" && it.severity == CheckSeverity.PASS })
        assertTrue(report.steps.any { it.id == "rpc_notif_null" && it.severity == CheckSeverity.PASS })
        assertTrue(report.steps.any { it.id == "rpc_tools_list" && it.severity == CheckSeverity.PASS })
        assertTrue(report.steps.any { it.id == "rpc_call_and_error" && it.severity == CheckSeverity.PASS })
        assertTrue(OAuthManager.getRegisteredClients().isEmpty())
    }

    @Test
    fun `runSimulation exercises OAuth 2_1 discovery DCR PKCE exchange and cleans up`() = runBlocking {
        val cfg = ServerConfig(
            port = boundPort,
            bindAllInterfaces = false,
            authMode = AuthMode.OAUTH_2_1
        )
        AppStateRegistry.updateConfig(cfg)

        val report = ConnectorHandshakeSimulator.runSimulation(
            targetUrl = "http://127.0.0.1:$boundPort/mcp",
            profile = ConnectorClientProfile.GEMINI_CUSTOM,
            config = cfg,
            serverRunning = true,
            actualBoundPort = boundPort
        )

        val oauthDiscovery = report.steps.first { it.id == "oauth_discovery" }
        val oauthExchange = report.steps.first { it.id == "oauth_token_exchange" }
        val authGate = report.steps.first { it.id == "oauth_auth_gate" }
        val toolsStep = report.steps.first { it.id == "rpc_tools_list" }

        assertEquals(CheckSeverity.PASS, oauthDiscovery.severity)
        assertEquals(CheckSeverity.PASS, oauthExchange.severity)
        assertEquals(CheckSeverity.PASS, authGate.severity)
        assertEquals(CheckSeverity.PASS, toolsStep.severity)
        assertTrue(OAuthManager.getRegisteredClients().isEmpty())
    }
}
