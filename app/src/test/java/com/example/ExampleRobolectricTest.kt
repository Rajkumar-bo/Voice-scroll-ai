package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Remote MCP", appName)
    val replicaTitle = context.getString(R.string.a11y_vis_3d_replica_title)
    assertEquals("3D Phone Spatial Replica", replicaTitle)
  }

  @Test
  fun `verify Cloudflare templates contain required bindings and secret`() {
    val secret = "test-secret-abc-123"
    val workerScript = com.example.mcp.PersistentRelayTemplates.cloudflareWorkerScript(secret)
    org.junit.Assert.assertTrue(workerScript.contains(secret))
    org.junit.Assert.assertTrue(workerScript.contains("McpRelayHub"))

    val toml = com.example.mcp.PersistentRelayTemplates.cloudflareWranglerToml("custom-relay")
    org.junit.Assert.assertTrue(toml.contains("name = \"custom-relay\""))
    org.junit.Assert.assertTrue(toml.contains("durable_objects"))

    val cli = com.example.mcp.PersistentRelayTemplates.cloudflareDeployCli()
    org.junit.Assert.assertTrue(cli.contains("npx wrangler deploy"))
  }

  @Test
  fun `verify sample playbooks and execution engine state`() {
    val playbooks = com.example.playbook.SamplePlaybooks.ALL
    org.junit.Assert.assertTrue(playbooks.size >= 3)

    val foodDelivery = com.example.playbook.SamplePlaybooks.FOOD_DELIVERY
    org.junit.Assert.assertEquals("Autonomous Food Delivery Express", foodDelivery.name)
    org.junit.Assert.assertTrue(foodDelivery.nodes.isNotEmpty())
    org.junit.Assert.assertTrue(foodDelivery.edges.isNotEmpty())

    com.example.playbook.PlaybookExecutionEngine.selectPlaybook(foodDelivery)
    org.junit.Assert.assertEquals(foodDelivery.id, com.example.playbook.PlaybookExecutionEngine.activePlaybook.value?.id)

    com.example.playbook.PlaybookExecutionEngine.setSpeed(2.0f)
    org.junit.Assert.assertEquals(2.0f, com.example.playbook.PlaybookExecutionEngine.executionSpeed.value, 0.01f)

    com.example.playbook.PlaybookExecutionEngine.resetPlaybook()
    org.junit.Assert.assertFalse(com.example.playbook.PlaybookExecutionEngine.activePlaybook.value?.isRunning ?: true)
  }

  @Test
  fun `verify multi-app 3d playbook templates integrity and category filters`() {
    val all = com.example.playbook.SamplePlaybooks.ALL
    org.junit.Assert.assertTrue(all.size >= 9)
    org.junit.Assert.assertEquals(all.size, all.map { it.id }.toSet().size)

    val multiApp = com.example.playbook.SamplePlaybooks.MULTI_APP
    org.junit.Assert.assertTrue(multiApp.size >= 6)
    org.junit.Assert.assertTrue(multiApp.all { it.isMultiApp && it.appBadges.size >= 2 })

    for (pb in all) {
      val nodeIds = pb.nodes.map { it.id }.toSet()
      org.junit.Assert.assertTrue("Playbook ${pb.id} must have nodes", nodeIds.isNotEmpty())
      org.junit.Assert.assertTrue("Playbook ${pb.id} must have edges", pb.edges.isNotEmpty())
      for (edge in pb.edges) {
        org.junit.Assert.assertTrue("Missing fromNodeId ${edge.fromNodeId} in ${pb.id}", edge.fromNodeId in nodeIds)
        org.junit.Assert.assertTrue("Missing toNodeId ${edge.toNodeId} in ${pb.id}", edge.toNodeId in nodeIds)
      }
    }

    val filteredMulti = com.example.playbook.SamplePlaybooks.filterByCategory("Multi-App")
    org.junit.Assert.assertEquals(multiApp.size, filteredMulti.size)
    val filteredAll = com.example.playbook.SamplePlaybooks.filterByCategory("All")
    org.junit.Assert.assertEquals(all.size, filteredAll.size)
  }

  @Test
  fun `verify app state registry floating hud and automation pause toggling`() {
    com.example.data.AppStateRegistry.setFloatingHudActive(true)
    org.junit.Assert.assertTrue(com.example.data.AppStateRegistry.isFloatingHudActive.value)

    com.example.data.AppStateRegistry.setHudThought("Analyzing Uber Eats items...")
    org.junit.Assert.assertEquals("Analyzing Uber Eats items...", com.example.data.AppStateRegistry.activeHudThought.value)

    val paused = com.example.data.AppStateRegistry.toggleAutomationPaused()
    org.junit.Assert.assertEquals(paused, com.example.data.AppStateRegistry.isAutomationPaused.value)

    com.example.data.AppStateRegistry.setAutomationPaused(false)
    org.junit.Assert.assertFalse(com.example.data.AppStateRegistry.isAutomationPaused.value)
  }

  @Test
  fun `verify tunnel bandwidth tracker delta rates rolling window and unsupported handling`() {
    var mockRx = 10_240L
    var mockTx = 5_120L
    val tracker = com.example.mcp.TunnelBandwidthTracker(
      maxSamples = 3,
      byteReader = com.example.mcp.UidTrafficByteReader { mockRx to mockTx }
    )

    val p1 = tracker.sample(nowMs = 1_000L, latencyMs = 45L, wsRttMs = 30L, reachable = true)
    assertEquals(0f, p1.rxKbps, 0.01f)
    assertEquals(0f, p1.txKbps, 0.01f)
    assertEquals(45L, p1.effectiveLatencyMs)

    // +20 KB RX, +5 KB TX over 1.0 second -> 20 KB/s RX, 5 KB/s TX
    mockRx += 20L * 1024L
    mockTx += 5L * 1024L
    val p2 = tracker.sample(nowMs = 2_000L, latencyMs = 55L, wsRttMs = null, reachable = true)
    assertEquals(20.0f, p2.rxKbps, 0.05f)
    assertEquals(5.0f, p2.txKbps, 0.05f)

    // Additional two samples verify rolling window maxSamples = 3
    mockRx += 10L * 1024L
    mockTx += 2L * 1024L
    tracker.sample(nowMs = 3_000L, latencyMs = 60L, wsRttMs = null, reachable = true)
    mockRx += 4L * 1024L
    mockTx += 1L * 1024L
    tracker.sample(nowMs = 4_000L, latencyMs = null, wsRttMs = 40L, reachable = true)

    assertEquals(3, tracker.history.size)
    val summary = tracker.summary()
    org.junit.Assert.assertTrue(summary.trafficSupported)
    assertEquals(40L, summary.latestLatencyMs)
    assertEquals(20.0f, summary.peakRxKbps, 0.05f)
    assertEquals(34L * 1024L, summary.sessionRxBytes)

    // Verify rate & compact byte formatters
    assertEquals("14.5 KB/s", com.example.mcp.TunnelBandwidthTracker.formatRateKbps(14.5f))
    assertEquals("2.00 MB/s", com.example.mcp.TunnelBandwidthTracker.formatRateKbps(2048f))
    assertEquals("1.50 MB", com.example.mcp.TunnelBandwidthTracker.formatBytesCompact(1_572_864L))

    // Verify TrafficStats.UNSUPPORTED (-1) returns safe zero rates & trafficSupported = false
    val unsupportedTracker = com.example.mcp.TunnelBandwidthTracker(
      byteReader = com.example.mcp.UidTrafficByteReader { -1L to -1L }
    )
    val uPoint = unsupportedTracker.sample(nowMs = 5_000L, latencyMs = 72L, reachable = true)
    assertEquals(0f, uPoint.rxKbps, 0.01f)
    assertEquals(0f, uPoint.txKbps, 0.01f)
    org.junit.Assert.assertFalse(unsupportedTracker.summary().trafficSupported)
  }

  @Test
  fun `verify gesture feedback engine synthesized waveforms and visual event deduplication`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    val touchDown = com.example.service.GestureFeedbackEngine.synthesizeMirrorTouchDownSample()
    val dragTick = com.example.service.GestureFeedbackEngine.synthesizeMirrorDragTickSample()
    val tapPcm = com.example.service.GestureFeedbackEngine.pcmForGestureType(com.example.service.GestureVisualType.TAP)
    val swipePcm = com.example.service.GestureFeedbackEngine.pcmForGestureType(com.example.service.GestureVisualType.SWIPE)

    org.junit.Assert.assertTrue(touchDown.isNotEmpty())
    org.junit.Assert.assertTrue(dragTick.isNotEmpty())
    org.junit.Assert.assertTrue(tapPcm.isNotEmpty())
    org.junit.Assert.assertTrue(swipePcm.isNotEmpty())

    // Subtle acoustic clicks must remain gently bounded (well below full-scale clipping)
    val maxTouchDownAmp = touchDown.maxOf { kotlin.math.abs(it.toInt()) }
    val maxDragAmp = dragTick.maxOf { kotlin.math.abs(it.toInt()) }
    org.junit.Assert.assertTrue("Touch-down PCM must have signal", maxTouchDownAmp > 100)
    org.junit.Assert.assertTrue("Touch-down PCM must stay subtle", maxTouchDownAmp < 10_000)
    org.junit.Assert.assertTrue("Drag-tick PCM must stay ultra-subtle", maxDragAmp < 6_000)

    val uniqueId = "evt-mirror-${System.nanoTime()}"
    val event = com.example.service.GestureVisualEvent(
      id = uniqueId,
      type = com.example.service.GestureVisualType.TAP,
      label = "Mirror Tap",
      strokes = emptyList(),
      screenWidth = 1080,
      screenHeight = 2400
    )

    // Disabled audio & haptics returns false without consuming eventId
    org.junit.Assert.assertFalse(
      com.example.service.GestureFeedbackEngine.playForVisualEventOnce(
        context = context,
        event = event,
        audioEnabled = false,
        hapticsEnabled = false
      )
    )

    // First enabled play consumes eventId; second play for same eventId is deduplicated
    org.junit.Assert.assertTrue(
      com.example.service.GestureFeedbackEngine.playForVisualEventOnce(
        context = context,
        event = event,
        audioEnabled = false,
        hapticsEnabled = true
      )
    )
    org.junit.Assert.assertFalse(
      com.example.service.GestureFeedbackEngine.playForVisualEventOnce(
        context = context,
        event = event,
        audioEnabled = false,
        hapticsEnabled = true
      )
    )

    // Throttled mirror touch-down & drag tick calls remain crash-free in JVM/Robolectric
    com.example.service.GestureFeedbackEngine.playScreenMirrorTouchDown(
      context = context,
      audioEnabled = false,
      hapticsEnabled = true
    )
    com.example.service.GestureFeedbackEngine.playScreenMirrorDragTick(
      context = context,
      audioEnabled = false,
      hapticsEnabled = true
    )
  }

  @Test
  fun `verify real-time speech-to-intent streaming parser classification and slots`() {
    // 1. Filler phrase stripping + tap intent
    val tapIntent = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "Hey Gemini please can you tap on Submit Order",
      isFinal = false
    )
    org.junit.Assert.assertNotNull(tapIntent)
    assertEquals(com.example.ai.AgentIntentCategory.ACCESSIBILITY_ACTION, tapIntent!!.category)
    assertEquals("click_live_node", tapIntent.suggestedToolName)
    assertEquals("Submit Order", tapIntent.extractedArgs["target"])
    org.junit.Assert.assertFalse(tapIntent.isFinal)

    // 2. Scroll with multiplier
    val scrollIntent = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "scroll down twice",
      isFinal = true
    )
    org.junit.Assert.assertNotNull(scrollIntent)
    assertEquals("scroll", scrollIntent!!.suggestedToolName)
    assertEquals("down", scrollIntent.extractedArgs["direction"])
    assertEquals("2", scrollIntent.extractedArgs["repeat"])
    org.junit.Assert.assertTrue(scrollIntent.isFinal)

    // 3. Macro name resolution against saved gesture macros
    val macroIntent = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "run macro morning check",
      isFinal = true,
      savedMacroNames = listOf("Morning Check-In", "Quick Refresh")
    )
    org.junit.Assert.assertNotNull(macroIntent)
    assertEquals(com.example.ai.AgentIntentCategory.APP_WORKFLOW, macroIntent!!.category)
    assertEquals("play_gesture_macro", macroIntent.suggestedToolName)
    assertEquals("Morning Check-In", macroIntent.extractedArgs["macro"])

    // 4. Device status / battery check
    val batteryIntent = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "check my battery level",
      isFinal = true
    )
    org.junit.Assert.assertNotNull(batteryIntent)
    assertEquals(com.example.ai.AgentIntentCategory.SYSTEM_STATUS, batteryIntent!!.category)
    assertEquals("get_device_info", batteryIntent.suggestedToolName)

    // 5. Open-ended conversational fallback
    val generalIntent = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "summarize why my build failed and suggest a fix",
      isFinal = true
    )
    org.junit.Assert.assertNotNull(generalIntent)
    assertEquals(com.example.ai.AgentIntentCategory.CONVERSATIONAL, generalIntent!!.category)
    org.junit.Assert.assertNull(generalIntent.suggestedToolName)
  }

  @Test
  fun `verify Gemini structured speech-to-intent JSON parser`() {
    val preview = com.example.ai.AgentSpeechIntentParser.parseStreamingIntent(
      rawTranscript = "open chrome and search weather in seattle",
      isFinal = true
    )
    val geminiJson = """
      {
        "category": "APP_WORKFLOW",
        "action_label": "Search Weather in Chrome",
        "suggested_tool": "browser_open",
        "arguments_json": "{\"url\":\"https://www.google.com/search?q=weather+seattle\",\"browser\":\"Chrome\"}",
        "confidence": 0.96,
        "suggested_prompt": "Open Chrome and search for weather in Seattle.",
        "rationale": "Mapped multi-part speech directly to Chrome browser launch & query."
      }
    """.trimIndent()

    val refined = com.example.ai.AgentSpeechIntentParser.parseGeminiIntentJson(
      jsonString = geminiJson,
      rawTranscript = "open chrome and search weather in seattle",
      fallbackPreview = preview
    )

    org.junit.Assert.assertNotNull(refined)
    assertEquals(com.example.ai.AgentIntentCategory.APP_WORKFLOW, refined!!.category)
    assertEquals("Search Weather in Chrome", refined.actionLabel)
    assertEquals("browser_open", refined.suggestedToolName)
    assertEquals("Chrome", refined.extractedArgs["browser"])
    assertEquals(0.96f, refined.confidence, 0.001f)
    org.junit.Assert.assertTrue(refined.refinedByGemini)
    assertEquals("Open Chrome and search for weather in Seattle.", refined.suggestedPrompt)

    // Malformed JSON safely returns null
    org.junit.Assert.assertNull(
      com.example.ai.AgentSpeechIntentParser.parseGeminiIntentJson(
        jsonString = "not-json",
        rawTranscript = "test",
        fallbackPreview = preview
      )
    )
  }

  @Test
  fun `verify universal https ssh tunnel extractors parse pinggy and localhost run urls`() {
    val pinggyJson = """{"urls":["http://rnxyz-1-2-3-4.a.free.pinggy.link","https://rnxyz-1-2-3-4.a.free.pinggy.link"]}"""
    assertEquals(
      "https://rnxyz-1-2-3-4.a.free.pinggy.link",
      com.example.mcp.UniversalSshTunnelClient.extractPinggyUrlsFromJson(pinggyJson)
    )

    val ansiBanner = "\u001B[32mForwarding\u001B[0m https://demo-99.run.pinggy-free.link -> http://127.0.0.1:8765"
    assertEquals(
      "https://demo-99.run.pinggy-free.link",
      com.example.mcp.UniversalSshTunnelClient.extractPublicHttpsUrlFromText(ansiBanner)
    )

    val lhrJson = """{"address":"abcd1234efgh.lhr.life","status":"success","event":"tcpip"}"""
    assertEquals(
      "https://abcd1234efgh.lhr.life",
      com.example.mcp.UniversalSshTunnelClient.extractLocalhostRunUrlFromLine(lhrJson)
    )
  }

  @Test
  fun `verify https enforced in all mcp urls and splash-free default tunnel mode`() {
    org.junit.Assert.assertFalse(
      com.example.data.TunnelMode.BUILT_IN_HTTPS.label.contains("loca.lt", ignoreCase = true)
    )
    org.junit.Assert.assertFalse(
      com.example.data.TunnelMode.BUILT_IN_HTTPS.hint.contains("loca.lt", ignoreCase = true)
    )

    val standbyCfg = com.example.data.ServerConfig(
      tunnelMode = com.example.data.TunnelMode.BUILT_IN_HTTPS,
      port = 8765
    )
    org.junit.Assert.assertTrue(standbyCfg.effectiveBaseUrl("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertTrue(standbyCfg.mcpEndpoint("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertTrue(standbyCfg.sseEndpoint("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertTrue(standbyCfg.universalConnectorUrl("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertFalse(standbyCfg.isSplashWallBlocked(""))

    val lanCfg = standbyCfg.copy(tunnelMode = com.example.data.TunnelMode.LOCAL_LAN)
    org.junit.Assert.assertTrue(lanCfg.effectiveBaseUrl("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertTrue(lanCfg.mcpEndpoint("192.168.1.42", "").startsWith("https://"))
    org.junit.Assert.assertTrue(lanCfg.universalConnectorUrl("192.168.1.42", "").startsWith("https://"))

    // Pinggy and localhost.run are splash-free and never flagged as blocked loca.lt walls
    val livePinggyUrl = "https://abc123.a.free.pinggy.link"
    org.junit.Assert.assertFalse(standbyCfg.isSplashWallBlocked(livePinggyUrl))
    assertEquals(livePinggyUrl, standbyCfg.effectiveBaseUrl("192.168.1.42", livePinggyUrl))
    org.junit.Assert.assertTrue(standbyCfg.universalConnectorUrl("192.168.1.42", livePinggyUrl).startsWith("https://"))

    // Legacy loca.lt URLs still trigger splash-wall warning if explicitly present
    org.junit.Assert.assertTrue(standbyCfg.isSplashWallBlocked("https://legacy-demo.loca.lt"))

    // Normalizer always enforces https://
    assertEquals(
      "https://192.168.1.42:8765",
      com.example.data.ServerConfig.normalizePublicHttpsUrl("http://192.168.1.42:8765/mcp")
    )
    assertEquals(
      "https://relay.example.com",
      com.example.data.ServerConfig.normalizePublicHttpsUrl("http://relay.example.com/sse")
    )

    // Client snippets must never ship http:// URLs or bypass-tunnel-reminder for Pinggy
    val guides = com.example.mcp.ClientConfigGenerator.buildClientGuides(
      config = standbyCfg,
      localIp = "192.168.1.42",
      liveTunnelUrl = livePinggyUrl
    )
    val usbGuide = guides.first { it.id == "adb_usb_reverse" }
    org.junit.Assert.assertTrue(usbGuide.steps.any { it.contains("https://localhost:8765/mcp") })
    org.junit.Assert.assertFalse(usbGuide.steps.any { it.contains("http://localhost:") })
    val curlGuide = guides.first { it.id == "cursor_curl" }
    org.junit.Assert.assertTrue(curlGuide.snippetContent.contains("https://"))
    org.junit.Assert.assertFalse(curlGuide.snippetContent.contains("bypass-tunnel-reminder"))
  }

  @Test
  fun `verify diagnostic archive exporter bundles tunnel stats gesture traces and redacts secrets`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val secretBearer = "arc_mcp_supersecret1234567890"
    val secretRelay = "relay-secret-xyz-999"
    val secretOauthAccess = "arc_at_rawaccesstoken987654"
    val secretOauthRefresh = "arc_rt_rawrefreshtoken654321"

    val config = com.example.data.ServerConfig(
      authMode = com.example.data.AuthMode.OAUTH_2_1,
      bearerToken = secretBearer,
      persistentRelaySecret = secretRelay,
      tunnelMode = com.example.data.TunnelMode.BUILT_IN_HTTPS
    )
    val stats = com.example.data.ServerRuntimeStats(
      isRunning = true,
      localIp = "192.168.1.50",
      liveTunnelUrl = "https://demo-tunnel.a.free.pinggy.link?token=$secretBearer",
      totalRequests = 42,
      totalToolCalls = 19,
      totalPiiRedactions = 3
    )
    val tunnelMetrics = com.example.data.TunnelConnectionMetrics(
      status = com.example.data.TunnelStatus.CONNECTED,
      activeUrl = "https://demo-tunnel.a.free.pinggy.link",
      reconnectCount = 2,
      lastHandshakeLatencyMs = 88L,
      recentEvents = listOf(
        com.example.data.TunnelReconnectEvent(
          kind = com.example.data.TunnelEventKind.CONNECTED,
          title = "Connected to Pinggy",
          detail = "Handshake via https://demo-tunnel.a.free.pinggy.link/?token=$secretBearer",
          latencyMs = 88L
        )
      )
    )
    val probeState = com.example.mcp.TunnelProbeState(
      targetBaseUrl = "https://demo-tunnel.a.free.pinggy.link/?token=$secretBearer",
      health = com.example.mcp.ConnectionHealthState.ONLINE,
      lastLatencyMs = 64L,
      avgLatencyMs = 70L,
      history = listOf(
        com.example.mcp.LatencySample(
          latencyMs = 64L,
          httpCode = 200,
          reachable = true,
          detail = "200 OK"
        )
      )
    )
    val wsState = com.example.mcp.WebSocketPingState(
      status = com.example.mcp.WebSocketMonitorStatus.CONNECTED,
      wsEndpointUrl = "wss://demo-tunnel.a.free.pinggy.link/ws/ping?token=$secretBearer",
      lastRttMs = 45L,
      sentCount = 5,
      receivedCount = 5,
      history = listOf(
        com.example.mcp.WebSocketPingSample(seq = 1L, rttMs = 45L, success = true)
      )
    )
    val a11yTelemetry = com.example.service.AccessibilityTelemetry(
      connected = true,
      foregroundPackage = "com.android.settings",
      activeWindowTitle = "Settings",
      screenWidth = 1080,
      screenHeight = 2400,
      gesturesDispatched = 7,
      lastGestureLabel = "Tap Wi-Fi"
    )
    val gestureEvents = listOf(
      com.example.service.GestureVisualEvent(
        id = "g-1",
        type = com.example.service.GestureVisualType.TAP,
        label = "Tap Wi-Fi",
        strokes = listOf(
          com.example.service.GestureStrokeSpec(
            points = listOf(com.example.service.GesturePoint(540f, 920f)),
            durationMs = 80L
          )
        ),
        screenWidth = 1080,
        screenHeight = 2400,
        status = com.example.service.GestureVisualStatus.COMPLETED
      )
    )
    val auditLogs = listOf(
      com.example.data.AuditLogEntry(
        source = "Claude Desktop",
        method = "tools/call",
        toolName = "tap",
        requestSummary = "Authorization: Bearer $secretBearer {\"x\":540,\"y\":920}",
        responseSummary = "{\"ok\":true}",
        durationMs = 24L,
        success = true
      )
    )
    val oauthSessions = listOf(
      com.example.data.OAuthAuthorizedClient(
        clientId = "client-claude",
        clientName = "Claude",
        accessToken = secretOauthAccess,
        refreshToken = secretOauthRefresh
      )
    )

    val input = com.example.service.DiagnosticArchiveInput(
      config = config,
      runtimeStats = stats,
      tunnelMetrics = tunnelMetrics,
      tunnelProbeState = probeState,
      wsPingState = wsState,
      networkLatency = com.example.data.NetworkLatencyTelemetry(wsStatusLabel = "WS LIVE", lastRttMs = 45L),
      accessibilityTelemetry = a11yTelemetry,
      gestureVisualEvents = gestureEvents,
      gestureMacroRunHistory = emptyList(),
      telemetryEventLogs = emptyList(),
      auditLogs = auditLogs,
      authorizedOAuthSessions = oauthSessions,
      pendingOAuthApprovalsCount = 1,
      tokenVaultStatus = com.example.security.TokenVaultStatus(),
      uidRxBytes = 20_480L,
      uidTxBytes = 8_192L
    )

    val exportResult = com.example.service.DiagnosticArchiveExporter
      .prepareDiagnosticArchiveFile(context, input)
      .getOrThrow()

    org.junit.Assert.assertTrue(exportResult.fileName.endsWith(".json"))
    org.junit.Assert.assertTrue(exportResult.contentUri.toString().startsWith("content://"))
    assertEquals(3, exportResult.tunnelEventCount)
    assertEquals(1, exportResult.gestureTraceCount)
    assertEquals(1, exportResult.auditEventCount)

    // Verify all raw secrets were strictly scrubbed from exported JSON
    org.junit.Assert.assertFalse(exportResult.jsonContent.contains(secretBearer))
    org.junit.Assert.assertFalse(exportResult.jsonContent.contains(secretRelay))
    org.junit.Assert.assertFalse(exportResult.jsonContent.contains(secretOauthAccess))
    org.junit.Assert.assertFalse(exportResult.jsonContent.contains(secretOauthRefresh))
    org.junit.Assert.assertTrue(exportResult.jsonContent.contains("[REDACTED]"))

    // Verify JSON schema sections and bundled values parse cleanly
    val root = org.json.JSONObject(exportResult.jsonContent)
    assertEquals(com.example.service.DiagnosticArchiveExporter.SCHEMA_VERSION, root.getString("schema"))
    val tunnelJson = root.getJSONObject("tunnel_network")
    assertEquals(88L, tunnelJson.getLong("last_handshake_latency_ms"))
    assertEquals(1, tunnelJson.getJSONArray("reconnect_events").length())
    val a11yJson = root.getJSONObject("accessibility_gesture_traces")
    assertEquals("Tap Wi-Fi", a11yJson.getString("last_gesture_label"))
    assertEquals(1, a11yJson.getJSONArray("visual_gesture_traces").length())
    val auditJson = root.getJSONObject("security_audit_events")
    assertEquals(1, auditJson.getInt("pending_oauth_approvals_count"))
    assertEquals(1, auditJson.getJSONArray("audit_entries").length())
  }

  @Test
  fun `verify haptic intensity scaling and dynamic click frequency synthesis`() {
    // 1. TouchFeedbackDefaults normalization clamping
    assertEquals(
      com.example.data.TouchFeedbackDefaults.MIN_HAPTIC_INTENSITY,
      com.example.data.TouchFeedbackDefaults.normalizeHapticIntensity(0.01f),
      0.001f
    )
    assertEquals(
      com.example.data.TouchFeedbackDefaults.MAX_HAPTIC_INTENSITY,
      com.example.data.TouchFeedbackDefaults.normalizeHapticIntensity(1.5f),
      0.001f
    )
    assertEquals(
      com.example.data.TouchFeedbackDefaults.MIN_CLICK_FREQ_HZ,
      com.example.data.TouchFeedbackDefaults.normalizeClickFrequencyHz(120)
    )
    assertEquals(
      com.example.data.TouchFeedbackDefaults.MAX_CLICK_FREQ_HZ,
      com.example.data.TouchFeedbackDefaults.normalizeClickFrequencyHz(4500)
    )

    // 2. Amplitude & duration scale monotonically with haptic intensity
    val lowAmp = com.example.service.GestureFeedbackEngine.computeScaledAmplitude(145, 0.20f)
    val midAmp = com.example.service.GestureFeedbackEngine.computeScaledAmplitude(145, 0.65f)
    val highAmp = com.example.service.GestureFeedbackEngine.computeScaledAmplitude(145, 1.00f)
    org.junit.Assert.assertTrue("Low amplitude < mid < high", lowAmp < midAmp && midAmp < highAmp)
    org.junit.Assert.assertTrue(lowAmp in 22..255 && highAmp in 22..255)

    val lowDur = com.example.service.GestureFeedbackEngine.computeScaledDurationMs(16L, 0.15f)
    val highDur = com.example.service.GestureFeedbackEngine.computeScaledDurationMs(16L, 1.00f)
    org.junit.Assert.assertTrue("Duration scales upward cleanly", lowDur < highDur)

    // 3. Higher click frequency synthesizes measurably higher zero-crossing oscillation count
    fun countZeroCrossings(samples: ShortArray): Int {
      var crossings = 0
      for (i in 1 until samples.size) {
        if ((samples[i - 1] < 0 && samples[i] >= 0) || (samples[i - 1] >= 0 && samples[i] < 0)) {
          crossings++
        }
      }
      return crossings
    }

    val lowPitchPcm = com.example.service.GestureFeedbackEngine.pcmForGestureType(
      type = com.example.service.GestureVisualType.TAP,
      clickFrequencyHz = 750
    )
    val highPitchPcm = com.example.service.GestureFeedbackEngine.pcmForGestureType(
      type = com.example.service.GestureVisualType.TAP,
      clickFrequencyHz = 2400
    )
    val lowCrossings = countZeroCrossings(lowPitchPcm)
    val highCrossings = countZeroCrossings(highPitchPcm)
    org.junit.Assert.assertTrue(
      "Expected 2400 Hz ($highCrossings) to have >2x zero-crossings of 750 Hz ($lowCrossings)",
      highCrossings > lowCrossings * 2
    )
  }

  @Test
  fun `verify TouchFeedbackCustomizerCard preset selection preview and reset CUJ`() {
    var intensityState by androidx.compose.runtime.mutableFloatStateOf(0.65f)
    var freqState by androidx.compose.runtime.mutableIntStateOf(1420)
    var previewCount = 0
    var resetCalled = false

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        Box(
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          com.example.ui.components.TouchFeedbackCustomizerCard(
            gestureAudioEnabled = true,
            gestureHapticsEnabled = true,
            hapticIntensity = intensityState,
            clickFrequencyHz = freqState,
            onToggleGestureAudio = {},
            onToggleGestureHaptics = {},
            onUpdateHapticIntensity = { v, _ -> intensityState = v },
            onUpdateClickFrequencyHz = { hz, _ -> freqState = hz },
            onPreviewFeedback = { previewCount++ },
            onResetDefaults = {
              resetCalled = true
              intensityState = com.example.data.TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY
              freqState = com.example.data.TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
            }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("haptic_preset_90")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(0.90f, intensityState, 0.01f)

    composeTestRule.onNodeWithTag("click_freq_preset_1950")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(1950, freqState)

    composeTestRule.onNodeWithTag("touch_feedback_test_tap_btn")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(1, previewCount)

    composeTestRule.onNodeWithTag("touch_feedback_reset_btn")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(resetCalled)
    assertEquals(com.example.data.TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY, intensityState, 0.01f)
    assertEquals(com.example.data.TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ, freqState)
  }

  @Test
  fun `verify AppThemeMode GlassmorphismStyle tokens and DataStore persistence`() {
    assertEquals(com.example.data.AppThemeMode.DARK, com.example.data.ThemeGlassDefaults.DEFAULT_THEME_MODE)
    assertEquals(com.example.data.GlassmorphismStyle.AURORA_FROST, com.example.data.ThemeGlassDefaults.DEFAULT_GLASS_STYLE)

    assertEquals(
      com.example.data.AppThemeMode.LIGHT,
      com.example.data.ThemeGlassDefaults.nextThemeMode(com.example.data.AppThemeMode.DARK)
    )
    assertEquals(
      com.example.data.AppThemeMode.SYSTEM,
      com.example.data.ThemeGlassDefaults.nextThemeMode(com.example.data.AppThemeMode.LIGHT)
    )
    assertEquals(
      com.example.data.AppThemeMode.DARK,
      com.example.data.ThemeGlassDefaults.nextThemeMode(com.example.data.AppThemeMode.SYSTEM)
    )

    val liquid = com.example.data.GlassmorphismStyle.LIQUID_NEON
    val crystal = com.example.data.GlassmorphismStyle.CRYSTAL_GLASS
    val aurora = com.example.data.GlassmorphismStyle.AURORA_FROST
    val solid = com.example.data.GlassmorphismStyle.SOLID_SLATE
    org.junit.Assert.assertTrue(
      liquid.panelAlphaDark < crystal.panelAlphaDark &&
        crystal.panelAlphaDark < aurora.panelAlphaDark &&
        aurora.panelAlphaDark < solid.panelAlphaDark
    )
    org.junit.Assert.assertTrue(
      liquid.specularAlpha > crystal.specularAlpha &&
        crystal.specularAlpha > aurora.specularAlpha &&
        aurora.specularAlpha > solid.specularAlpha
    )

    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.SettingsRepository(context)
    runBlocking {
      repo.saveConfig {
        it.copy(
          themeMode = com.example.data.AppThemeMode.LIGHT,
          glassStyle = com.example.data.GlassmorphismStyle.LIQUID_NEON
        )
      }
      val loaded = repo.configFlow.first()
      assertEquals(com.example.data.AppThemeMode.LIGHT, loaded.themeMode)
      assertEquals(com.example.data.GlassmorphismStyle.LIQUID_NEON, loaded.glassStyle)

      repo.saveConfig {
        it.copy(
          themeMode = com.example.data.ThemeGlassDefaults.DEFAULT_THEME_MODE,
          glassStyle = com.example.data.ThemeGlassDefaults.DEFAULT_GLASS_STYLE
        )
      }
      val restored = repo.configFlow.first()
      assertEquals(com.example.data.AppThemeMode.DARK, restored.themeMode)
      assertEquals(com.example.data.GlassmorphismStyle.AURORA_FROST, restored.glassStyle)
    }
  }

  @Test
  fun `verify RemoteMcpTheme dynamic glassmorphism switcher UI updates tokens and resets`() {
    var themeModeState by mutableStateOf(com.example.data.AppThemeMode.DARK)
    var glassStyleState by mutableStateOf(com.example.data.GlassmorphismStyle.AURORA_FROST)
    var capturedTokens: com.example.ui.theme.GlassThemeTokens? = null
    var resetCalled = false

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme(
        themeMode = themeModeState,
        glassStyle = glassStyleState
      ) {
        capturedTokens = com.example.ui.theme.LocalGlassThemeStyle.current
        Box(
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          com.example.ui.components.ThemeGlassSwitcherCard(
            themeMode = themeModeState,
            glassStyle = glassStyleState,
            onSelectThemeMode = { themeModeState = it },
            onSelectGlassStyle = { glassStyleState = it },
            onResetDefaults = {
              resetCalled = true
              themeModeState = com.example.data.ThemeGlassDefaults.DEFAULT_THEME_MODE
              glassStyleState = com.example.data.ThemeGlassDefaults.DEFAULT_GLASS_STYLE
            }
          )
        }
      }
    }

    composeTestRule.mainClock.advanceTimeBy(400)
    composeTestRule.waitForIdle()
    org.junit.Assert.assertNotNull(capturedTokens)
    assertEquals(true, capturedTokens?.isDark)
    assertEquals(com.example.data.GlassmorphismStyle.AURORA_FROST, capturedTokens?.glassStyle)
    assertEquals(
      com.example.data.GlassmorphismStyle.AURORA_FROST.panelAlphaDark,
      capturedTokens?.panelAlpha ?: 0f,
      0.02f
    )

    // Switch to Prism Light mode
    composeTestRule.onNodeWithTag("theme_mode_light")
      .performScrollTo()
      .performClick()
    composeTestRule.mainClock.advanceTimeBy(400)
    composeTestRule.waitForIdle()
    assertEquals(com.example.data.AppThemeMode.LIGHT, themeModeState)
    assertEquals(false, capturedTokens?.isDark)
    assertEquals(
      com.example.data.GlassmorphismStyle.AURORA_FROST.panelAlphaLight,
      capturedTokens?.panelAlpha ?: 0f,
      0.02f
    )

    // Switch glass style to Liquid Prism
    composeTestRule.onNodeWithTag("glass_style_liquid_neon")
      .performScrollTo()
      .performClick()
    composeTestRule.mainClock.advanceTimeBy(400)
    composeTestRule.waitForIdle()
    assertEquals(com.example.data.GlassmorphismStyle.LIQUID_NEON, glassStyleState)
    assertEquals(com.example.data.GlassmorphismStyle.LIQUID_NEON, capturedTokens?.glassStyle)
    assertEquals(
      com.example.data.GlassmorphismStyle.LIQUID_NEON.panelAlphaLight,
      capturedTokens?.panelAlpha ?: 0f,
      0.02f
    )
    assertEquals(
      com.example.data.GlassmorphismStyle.LIQUID_NEON.specularAlpha,
      capturedTokens?.specularAlpha ?: 0f,
      0.02f
    )

    // Reset back to default Obsidian Dark + Aurora Frost
    composeTestRule.onNodeWithTag("theme_glass_reset_btn")
      .performScrollTo()
      .performClick()
    composeTestRule.mainClock.advanceTimeBy(400)
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(resetCalled)
    assertEquals(com.example.data.AppThemeMode.DARK, themeModeState)
    assertEquals(com.example.data.GlassmorphismStyle.AURORA_FROST, glassStyleState)
    assertEquals(true, capturedTokens?.isDark)
  }

  @Test
  fun `verify TunnelStatusHeaderBar theme style button triggers quick switcher callback`() {
    var opened = false
    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme(
        themeMode = com.example.data.AppThemeMode.LIGHT,
        glassStyle = com.example.data.GlassmorphismStyle.CRYSTAL_GLASS
      ) {
        com.example.ui.components.TunnelStatusHeaderBar(
          config = com.example.data.ServerConfig(
            themeMode = com.example.data.AppThemeMode.LIGHT,
            glassStyle = com.example.data.GlassmorphismStyle.CRYSTAL_GLASS
          ),
          stats = com.example.data.ServerRuntimeStats(),
          probeState = com.example.mcp.TunnelProbeState(),
          activeSessionCount = 0,
          isSecurityScreenOpen = false,
          onPingNow = {},
          onRunBurstTest = {},
          onToggleAutoMonitor = {},
          onStartServer = {},
          onOpenTunnelConfig = {},
          onOpenSecurityVault = {},
          onOpenThemeSwitcher = { opened = true }
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("header_theme_style_button").performClick()
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(opened)
  }

  @Test
  fun `verify multi-point gesture serialization shareable export and timeline duration scaling`() {
    val pinchStep = com.example.data.GestureMacroStep(
      index = 1,
      type = com.example.data.GestureMacroStepType.MULTI_TOUCH,
      delayBeforeMs = 0L,
      durationMs = 400L,
      startXNorm = 0.25f,
      startYNorm = 0.50f,
      endXNorm = 0.45f,
      endYNorm = 0.50f,
      strokes = listOf(
        com.example.data.NormalizedGestureStroke(
          points = listOf(
            com.example.data.NormalizedTouchPoint(0.25f, 0.50f),
            com.example.data.NormalizedTouchPoint(0.45f, 0.50f)
          ),
          startTimeOffsetMs = 0L,
          durationMs = 400L,
          pointerLabel = "F1"
        ),
        com.example.data.NormalizedGestureStroke(
          points = listOf(
            com.example.data.NormalizedTouchPoint(0.75f, 0.50f),
            com.example.data.NormalizedTouchPoint(0.55f, 0.50f)
          ),
          startTimeOffsetMs = 120L,
          durationMs = 400L,
          pointerLabel = "F2"
        )
      ),
      label = "Staggered Pinch"
    )
    assertEquals(2, pinchStep.strokeCount())
    assertEquals(520L, pinchStep.effectiveDurationMs())

    val encoded = com.example.data.GestureMacroCodec.encodeStepsJson(listOf(pinchStep))
    val decoded = com.example.data.GestureMacroCodec.decodeStepsJson(encoded)
    assertEquals(1, decoded.size)
    val dStep = decoded.first()
    assertEquals(com.example.data.GestureMacroStepType.MULTI_TOUCH, dStep.type)
    assertEquals(2, dStep.strokes.size)
    assertEquals("F2", dStep.strokes[1].pointerLabel)
    assertEquals(120L, dStep.strokes[1].startTimeOffsetMs)
    assertEquals(0.75f, dStep.strokes[1].points.first().x, 0.002f)

    // Shareable JSON export -> import round-trip
    val macro = com.example.data.GestureMacro(
      id = "gmacro_test_multipoint",
      name = "Multi Pinch",
      steps = listOf(pinchStep)
    )
    val bundleJson = com.example.data.GestureMacroCodec.encodeShareableExportJson(listOf(macro))
    val imported = com.example.data.GestureMacroCodec.decodeShareableImportJson(bundleJson)
    org.junit.Assert.assertTrue(imported.isNotEmpty())
    val importedMacro = imported.first()
    assertEquals(1, importedMacro.steps.size)
    assertEquals(2, importedMacro.steps.first().strokeCount())
    assertEquals(120L, importedMacro.steps.first().strokes[1].startTimeOffsetMs)

    // Timeline duration scaling proportionally scales stroke start offsets & durations
    val scaled = com.example.data.GestureMacroTimelineOps.updateStepDuration(
      steps = listOf(pinchStep),
      index = 0,
      durationMs = 1040L // 2x effectiveDurationMs (520 -> 1040)
    )
    assertEquals(1040L, scaled.first().durationMs)
    assertEquals(240L, scaled.first().strokes[1].startTimeOffsetMs)
    assertEquals(800L, scaled.first().strokes[1].durationMs)
  }

  @Test
  fun `verify save_gesture_macro and list_gesture_macros MCP tools with multi_touch strokes`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.data.AppStateRegistry.setGestureMacros(emptyList())
    val executor = com.example.mcp.McpToolExecutor(context)

    val args = JSONObject().apply {
      put("name", "MCP Two Finger Zoom")
      put("description", "Zoom canvas with synchronized multi-touch strokes")
      put(
        "steps",
        JSONArray().put(
          JSONObject().apply {
            put("type", "multi_touch")
            put("label", "Zoom Out")
            put(
              "strokes",
              JSONArray()
                .put(
                  JSONObject().apply {
                    put("start_time_ms", 0)
                    put("duration_ms", 360)
                    put("pointer_label", "F1")
                    put(
                      "points",
                      JSONArray()
                        .put(JSONObject().put("x", 0.44).put("y", 0.5))
                        .put(JSONObject().put("x", 0.22).put("y", 0.5))
                    )
                  }
                )
                .put(
                  JSONObject().apply {
                    put("start_time_ms", 80)
                    put("duration_ms", 360)
                    put("pointer_label", "F2")
                    put(
                      "points",
                      JSONArray()
                        .put(JSONObject().put("x", 0.56).put("y", 0.5))
                        .put(JSONObject().put("x", 0.78).put("y", 0.5))
                    )
                  }
                )
            )
          }
        )
      )
    }

    runBlocking {
      val saveRes = executor.execute("save_gesture_macro", args, "robolectric-test")
      org.junit.Assert.assertTrue("save_gesture_macro should succeed: ${saveRes.text}", saveRes.success)
      val saveJson = JSONObject(saveRes.text)
      org.junit.Assert.assertTrue(saveJson.getBoolean("saved"))
      val savedStep = saveJson.getJSONObject("macro").getJSONArray("steps").getJSONObject(0)
      assertEquals("multi_touch", savedStep.getString("type"))
      assertEquals(2, savedStep.getInt("stroke_count"))

      val listRes = executor.execute("list_gesture_macros", JSONObject(), "robolectric-test")
      org.junit.Assert.assertTrue(listRes.success)
      val macrosArr = JSONObject(listRes.text).getJSONArray("macros")
      org.junit.Assert.assertTrue(macrosArr.length() >= 1)
      val listed = macrosArr.getJSONObject(0).getJSONArray("steps").getJSONObject(0)
      assertEquals(2, listed.getJSONArray("strokes").length())
      assertEquals(80L, listed.getJSONArray("strokes").getJSONObject(1).getLong("start_time_ms"))
    }
  }

  @Test
  fun `verify GestureMacroRecorderDialog live multi-finger capture presets preview and save`() {
    var savedName = ""
    var savedSteps: List<com.example.data.GestureMacroStep> = emptyList()
    var dismissed = false

    val fakeSnapshot = com.example.service.ScreenSnapshot(
      packageName = "com.example.canvas",
      screenWidth = 1080,
      screenHeight = 2400,
      compactText = "Canvas",
      nodeCount = 1,
      rawCharEstimate = 64,
      compactChars = 32,
      nodes = listOf(
        com.example.service.IndexedUiNode(
          refId = "n1",
          centerX = 540,
          centerY = 1200,
          bounds = android.graphics.Rect(100, 300, 980, 1900),
          text = "Drawing Surface",
          contentDesc = "Drawing Surface",
          viewId = "canvas_view",
          className = "View",
          clickable = true,
          editable = false,
          scrollable = false,
          checked = null,
          focused = false
        )
      )
    )

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        com.example.ui.components.GestureMacroRecorderDialog(
          latestScreenSnapshot = fakeSnapshot,
          existingLibraryTags = listOf("multi-touch", "canvas"),
          onSaveMacro = { name, _, _, _, _, steps, _, _ ->
            savedName = name
            savedSteps = steps
          },
          onDismiss = { dismissed = true }
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("gesture_macro_recorder_dialog").assertIsDisplayed()

    // Inject simultaneous 2-finger pinch on the live studio touch pad
    composeTestRule.onNodeWithTag("gesture_recorder_touch_pad")
      .performScrollTo()
      .performTouchInput {
        val w = visibleSize.width.toFloat()
        val h = visibleSize.height.toFloat()
        down(0, Offset(w * 0.20f, h * 0.50f))
        down(1, Offset(w * 0.80f, h * 0.50f))
        moveBy(0, Offset(w * 0.20f, 0f))
        moveBy(1, Offset(-w * 0.20f, 0f))
        up(0)
        up(1)
      }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("gesture_recorder_undo_button")
      .performScrollTo()
      .assertIsEnabled()

    // Toggle A11y Wireframe overlay and append 3-Finger Swipe preset
    composeTestRule.onNodeWithTag("studio_wireframe_chip")
      .performScrollTo()
      .performClick()
    composeTestRule.onNodeWithTag("studio_preset_3f_swipe")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()

    // Run dry-run animated preview across both multi-point steps
    composeTestRule.onNodeWithTag("gesture_recorder_preview_button")
      .performScrollTo()
      .assertIsEnabled()
      .performClick()
    composeTestRule.mainClock.advanceTimeBy(600)
    composeTestRule.waitForIdle()

    // Enter name and save macro
    composeTestRule.onNodeWithTag("gesture_recorder_name_input")
      .performScrollTo()
      .performTextInput("Two Finger Pinch + 3F Swipe")
    composeTestRule.onNodeWithTag("gesture_recorder_save_button")
      .performScrollTo()
      .assertIsEnabled()
      .performClick()
    composeTestRule.waitForIdle()

    org.junit.Assert.assertTrue(dismissed)
    assertEquals("Two Finger Pinch + 3F Swipe", savedName)
    assertEquals(2, savedSteps.size)
    assertEquals(com.example.data.GestureMacroStepType.MULTI_TOUCH, savedSteps[0].type)
    assertEquals(2, savedSteps[0].strokeCount())
    assertEquals(com.example.data.GestureMacroStepType.MULTI_TOUCH, savedSteps[1].type)
    assertEquals(3, savedSteps[1].strokeCount())
  }

  @Test
  fun `verify GestureMacroRecorderDialog Point Composer staggered chord and Save & Replay`() {
    var replayedName = ""
    var replayedSteps: List<com.example.data.GestureMacroStep> = emptyList()
    var dismissed = false

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        com.example.ui.components.GestureMacroRecorderDialog(
          latestScreenSnapshot = null,
          onSaveMacro = { _, _, _, _, _, _, _, _ -> },
          onSaveAndReplayMacro = { name, _, _, _, _, steps, _, _ ->
            replayedName = name
            replayedSteps = steps
          },
          onDismiss = { dismissed = true }
        )
      }
    }

    composeTestRule.waitForIdle()
    // Switch to Point Composer mode, choose +120ms stagger and 320ms hold
    composeTestRule.onNodeWithTag("studio_mode_composer_chip")
      .performScrollTo()
      .performClick()
    composeTestRule.mainClock.advanceTimeBy(350)
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("studio_stagger_120ms")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("studio_stagger_120ms").assertIsSelected()
    composeTestRule.onNodeWithTag("studio_hold_320ms")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()

    // Tap 3 distinct points on the pad to build a staggered 3-point chord
    composeTestRule.onNodeWithTag("gesture_recorder_touch_pad")
      .performScrollTo()
      .performTouchInput {
        val w = visibleSize.width.toFloat()
        val h = visibleSize.height.toFloat()
        click(Offset(w * 0.25f, h * 0.30f))
        click(Offset(w * 0.75f, h * 0.30f))
        click(Offset(w * 0.50f, h * 0.70f))
      }
    composeTestRule.waitForIdle()

    // Commit the drafted 3-point chord, add a 1-point draft that auto-commits on Save & Replay, then replay
    composeTestRule.onNodeWithTag("studio_commit_chord_button")
      .performScrollTo()
      .assertIsEnabled()
      .performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("gesture_recorder_name_input")
      .performScrollTo()
      .performTextInput("Staggered 3-Point Chord")
    composeTestRule.onNodeWithTag("gesture_recorder_save_replay_button")
      .performScrollTo()
      .assertIsEnabled()
      .performClick()
    composeTestRule.waitForIdle()

    org.junit.Assert.assertTrue(dismissed)
    assertEquals("Staggered 3-Point Chord", replayedName)
    assertEquals(1, replayedSteps.size)
    val step = replayedSteps.first()
    assertEquals(com.example.data.GestureMacroStepType.MULTI_TOUCH, step.type)
    assertEquals(3, step.strokes.size)
    assertEquals(0L, step.strokes[0].startTimeOffsetMs)
    assertEquals(120L, step.strokes[1].startTimeOffsetMs)
    assertEquals(240L, step.strokes[2].startTimeOffsetMs)
    assertEquals(320L, step.strokes[0].durationMs)
    assertEquals(320L, step.strokes[2].durationMs)
  }

  @Test
  fun `verify Multi-Point PlaybackMonitor StudioCard and TimelineEditor UI render and edit`() {
    val multiStep = com.example.data.GestureMacroStep(
      index = 1,
      type = com.example.data.GestureMacroStepType.MULTI_TOUCH,
      delayBeforeMs = 0L,
      durationMs = 420L,
      startXNorm = 0.28f,
      startYNorm = 0.70f,
      endXNorm = 0.28f,
      endYNorm = 0.28f,
      strokes = listOf(
        com.example.data.NormalizedGestureStroke(
          points = listOf(
            com.example.data.NormalizedTouchPoint(0.28f, 0.70f),
            com.example.data.NormalizedTouchPoint(0.28f, 0.28f)
          ),
          startTimeOffsetMs = 0L,
          durationMs = 420L,
          pointerLabel = "F1"
        ),
        com.example.data.NormalizedGestureStroke(
          points = listOf(
            com.example.data.NormalizedTouchPoint(0.50f, 0.70f),
            com.example.data.NormalizedTouchPoint(0.50f, 0.28f)
          ),
          startTimeOffsetMs = 0L,
          durationMs = 420L,
          pointerLabel = "F2"
        ),
        com.example.data.NormalizedGestureStroke(
          points = listOf(
            com.example.data.NormalizedTouchPoint(0.72f, 0.70f),
            com.example.data.NormalizedTouchPoint(0.72f, 0.28f)
          ),
          startTimeOffsetMs = 0L,
          durationMs = 420L,
          pointerLabel = "F3"
        )
      ),
      label = "3F Screenshot"
    )
    val macro = com.example.data.GestureMacro(
      id = "gmacro_render_multi",
      name = "3F Screenshot Macro",
      steps = listOf(multiStep)
    )
    val liveTelemetry = com.example.data.GestureStepTelemetry(
      stepIndex = 1,
      type = com.example.data.GestureMacroStepType.MULTI_TOUCH,
      label = "3F Screenshot",
      status = com.example.data.GestureStepExecutionStatus.EXECUTING,
      targetDurationMs = 420L,
      strokes = multiStep.strokes
    )
    var playbackState by mutableStateOf(
      com.example.data.GestureMacroPlaybackState(
        isPlaying = true,
        activeMacroId = macro.id,
        activeMacroName = macro.name,
        currentStepIndex = 1,
        totalSteps = 1,
        currentRepeat = 1,
        totalRepeats = 1,
        backendUsed = "Accessibility",
        statusMessage = "Running multi-point step",
        stepStatuses = listOf(liveTelemetry)
      )
    )

    var showEditor by mutableStateOf(false)
    var editedMacro: com.example.data.GestureMacro? = null

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
          com.example.ui.components.GestureMacroStudioCard(
            macros = listOf(macro),
            playbackState = playbackState,
            readOnlyMode = false,
            onOpenRecorder = {},
            onPlayMacro = {},
            onStopPlayback = { playbackState = playbackState.copy(isPlaying = false) },
            onEditTimeline = { showEditor = true },
            onRunMacroWithAgent = {},
            onDeleteMacro = {}
          )
        }
        if (showEditor) {
          com.example.ui.components.GestureMacroTimelineEditorDialog(
            macro = macro,
            onSaveMacro = {
              editedMacro = it
              showEditor = false
            },
            onDismiss = { showEditor = false }
          )
        }
      }
    }

    composeTestRule.mainClock.advanceTimeBy(350)
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("gesture_playback_monitor").assertIsDisplayed()
    composeTestRule.onNodeWithText("3F Screenshot Macro")
      .performScrollTo()
      .assertIsDisplayed()

    // Stop playback so timeline edit unlocks, then open Timeline Editor and verify multi-point readout
    composeTestRule.onNodeWithTag("gesture_macro_stop_button")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("edit_gesture_timeline_${macro.id}")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("gesture_macro_timeline_editor_dialog").assertIsDisplayed()
    composeTestRule.onNodeWithText("MULTI-POINT • 3 STROKES").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("timeline_save_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()

    org.junit.Assert.assertNotNull(editedMacro)
    assertEquals(3, editedMacro?.steps?.firstOrNull()?.strokeCount())
  }

  @Test
  fun `verify GestureMacroPlayer reports clean failure and preserves strokes without active backend`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.data.AppStateRegistry.clearGestureMacroRunHistory()
    val macro = com.example.data.GestureMacro(
      id = "gmacro_player_multi",
      name = "Multi Pinch Play Check",
      steps = listOf(
        com.example.data.GestureMacroStep(
          index = 1,
          type = com.example.data.GestureMacroStepType.MULTI_TOUCH,
          delayBeforeMs = 0L,
          durationMs = 300L,
          startXNorm = 0.25f,
          startYNorm = 0.50f,
          endXNorm = 0.45f,
          endYNorm = 0.50f,
          strokes = listOf(
            com.example.data.NormalizedGestureStroke(
              points = listOf(
                com.example.data.NormalizedTouchPoint(0.25f, 0.50f),
                com.example.data.NormalizedTouchPoint(0.45f, 0.50f)
              ),
              startTimeOffsetMs = 0L,
              durationMs = 300L,
              pointerLabel = "F1"
            ),
            com.example.data.NormalizedGestureStroke(
              points = listOf(
                com.example.data.NormalizedTouchPoint(0.75f, 0.50f),
                com.example.data.NormalizedTouchPoint(0.55f, 0.50f)
              ),
              startTimeOffsetMs = 0L,
              durationMs = 300L,
              pointerLabel = "F2"
            )
          )
        )
      )
    )

    val result = runBlocking {
      com.example.service.GestureMacroPlayer.play(context = context, macro = macro)
    }

    org.junit.Assert.assertFalse(result.success)
    assertEquals(1, result.totalSteps)
    org.junit.Assert.assertTrue(
      "Expected helpful backend error message, got: ${result.message}",
      result.message.contains("Accessibility", ignoreCase = true) ||
        result.message.contains("Shizuku", ignoreCase = true) ||
        result.message.contains("unavailable", ignoreCase = true)
    )
    val state = com.example.data.AppStateRegistry.gestureMacroPlayback.value
    org.junit.Assert.assertFalse(state.isPlaying)
    assertEquals(1, state.stepStatuses.size)
    assertEquals(2, state.stepStatuses.first().resolvedStrokes().size)
    assertEquals(1, com.example.data.AppStateRegistry.gestureMacroRunHistory.value.size)
  }
}
