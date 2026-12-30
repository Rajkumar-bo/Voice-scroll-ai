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

  @Test
  fun `verify OAuth 2_1 token lifecycle snapshot countdown timer formatting and lead window detection`() {
    val now = 1_700_000_000_000L
    val session = com.example.data.OAuthAuthorizedClient(
      sessionId = "session_countdown_test",
      clientId = "claude_desktop",
      clientName = "Claude Desktop",
      accessToken = "arc_at_test_abcdef123456",
      refreshToken = "arc_rt_test_refresh123456",
      tokenFingerprint = "arc_at_••••123456",
      grantedAtMs = now - 50 * 60_000L,
      expiresAtMs = now + 10 * 60_000L, // 10 minutes left
      grantedScopes = setOf(com.example.data.OAuthScope.TOOLS_READ, com.example.data.OAuthScope.OFFLINE_ACCESS)
    )
    val policy = com.example.data.OAuthSecurityPolicy(
      accessTokenTtlMinutes = 60,
      autoRotateExpiringTokens = true,
      rotationLeadMinutes = 15 // 15m lead window > 10m remaining -> inside lead window
    )

    val snapshot = com.example.security.OAuthTokenLifecycleHelper.computeSnapshot(
      session = session,
      policy = policy,
      nowMs = now
    )

    assertEquals(60 * 60_000L, snapshot.totalTtlMs)
    assertEquals(10 * 60_000L, snapshot.remainingMs)
    assertEquals(15 * 60_000L, snapshot.leadWindowMs)
    org.junit.Assert.assertTrue("Should be inside lead window", snapshot.isInsideLeadWindow)
    org.junit.Assert.assertTrue("Auto-refresh should be armed", snapshot.autoRefreshArmed)
    org.junit.Assert.assertTrue("Should be in warning window", snapshot.isInWarningWindow)
    org.junit.Assert.assertFalse("Should not be expired", snapshot.isExpired)

    // Verify detailed timer formatting down to seconds
    assertEquals("00:00", com.example.security.OAuthTokenLifecycleHelper.formatDetailedCountdown(0L))
    assertEquals("01:30", com.example.security.OAuthTokenLifecycleHelper.formatDetailedCountdown(90_000L))
    assertEquals("10:00", com.example.security.OAuthTokenLifecycleHelper.formatDetailedCountdown(10 * 60_000L))
    assertEquals("01:05:42", com.example.security.OAuthTokenLifecycleHelper.formatDetailedCountdown(3_942_000L))

    // Tracked session selection picks earliest expiration
    val laterSession = session.copy(
      sessionId = "session_later",
      expiresAtMs = now + 45 * 60_000L
    )
    val picked = com.example.security.OAuthTokenLifecycleHelper.selectTrackedSession(
      listOf(laterSession, session)
    )
    assertEquals("session_countdown_test", picked?.sessionId)
  }

  @Test
  fun `verify OAuthManager autoRotateExpiringSessions respects policy toggle and rotates within lead window`() {
    val now = 1_700_000_000_000L
    com.example.security.OAuthManager.revokeAllSessions()

    val shortSession = com.example.data.OAuthAuthorizedClient(
      sessionId = "session_auto_rot_check",
      clientId = "claude_connector",
      clientName = "Claude.ai Connector",
      accessToken = "arc_at_existing_token_xyz123",
      refreshToken = "arc_rt_existing_refresh_xyz123",
      tokenFingerprint = "arc_at_••••xyz123",
      grantedAtMs = now - 52 * 60_000L,
      expiresAtMs = now + 8 * 60_000L, // 8 minutes remaining
      grantedScopes = setOf(com.example.data.OAuthScope.TOOLS_READ, com.example.data.OAuthScope.OFFLINE_ACCESS)
    )

    // Load active session into OAuthManager
    com.example.security.OAuthManager.loadPersistedSessions(listOf(shortSession))
    org.junit.Assert.assertTrue(com.example.security.OAuthManager.getActiveSessions().isNotEmpty())

    // 1. When auto-refresh is disabled in policy -> does NOT rotate
    com.example.data.AppStateRegistry.updateConfig(
      com.example.data.AppStateRegistry.config.value.let { cfg ->
        cfg.copy(oauthSecurity = cfg.oauthSecurity.copy(autoRotateExpiringTokens = false, rotationLeadMinutes = 15))
      }
    )
    val rotatedWhenOff = com.example.security.OAuthManager.autoRotateExpiringSessions(nowMs = now)
    assertEquals(0, rotatedWhenOff)

    // 2. When auto-refresh is enabled with rotation opt-in and remaining time is inside lead window -> rotates immediately
    com.example.data.AppStateRegistry.updateConfig(
      com.example.data.AppStateRegistry.config.value.let { cfg ->
        cfg.copy(
          oauthSecurity = cfg.oauthSecurity.copy(
            accessTokenTtlMinutes = 60,
            rotateRefreshTokens = true,
            autoRotateExpiringTokens = true,
            rotationLeadMinutes = 15
          )
        )
      }
    )
    val rotatedWhenOn = com.example.security.OAuthManager.autoRotateExpiringSessions(nowMs = now)
    assertEquals(1, rotatedWhenOn)

    val activeSessions = com.example.security.OAuthManager.getActiveSessions()
    assertEquals(1, activeSessions.size)
    val refreshed = activeSessions.first()
    assertEquals("session_auto_rot_check", refreshed.sessionId)
    assertEquals(now, refreshed.grantedAtMs)
    assertEquals(now + 60 * 60_000L, refreshed.expiresAtMs)
    org.junit.Assert.assertNotEquals("arc_at_existing_token_xyz123", refreshed.accessToken)

    // Cleanup
    com.example.security.OAuthManager.revokeAllSessions()
  }

  @Test
  fun `verify OAuthTokenCountdownCard renders live timer progress bar and auto-refresh controls`() {
    val now = 1_700_000_000_000L
    val session = com.example.data.OAuthAuthorizedClient(
      sessionId = "session_ui_countdown",
      clientId = "claude_ui_client",
      clientName = "Claude AI UI",
      accessToken = "arc_at_ui_test_123456",
      refreshToken = "arc_rt_ui_test_123456",
      tokenFingerprint = "arc_at_••••123456",
      grantedAtMs = now - 45 * 60_000L,
      expiresAtMs = now + 15 * 60_000L,
      grantedScopes = setOf(com.example.data.OAuthScope.TOOLS_READ, com.example.data.OAuthScope.OFFLINE_ACCESS)
    )
    var autoRefreshToggled: Boolean? = null
    var leadMinutesUpdated: Int? = null
    var refreshedSessionId: String? = null
    var demoExpiryTriggered = false

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
          com.example.ui.components.OAuthTokenCountdownCard(
            activeSessions = listOf(session),
            policy = com.example.data.OAuthSecurityPolicy(
              autoRotateExpiringTokens = true,
              rotationLeadMinutes = 15
            ),
            onToggleAutoRefresh = { autoRefreshToggled = it },
            onSelectLeadMinutes = { leadMinutesUpdated = it },
            onRefreshSession = { refreshedSessionId = it },
            onTriggerDemoExpiry = { demoExpiryTriggered = true },
            nowMsOverride = now
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("oauth_token_countdown_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("oauth_countdown_timer_text").assertIsDisplayed()
    composeTestRule.onNodeWithTag("oauth_countdown_status_badge").assertIsDisplayed()
    composeTestRule.onNodeWithTag("oauth_countdown_progress_bar").assertIsDisplayed()

    // Test Toggling Auto-Refresh Switch
    composeTestRule.onNodeWithTag("oauth_auto_refresh_toggle")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(false, autoRefreshToggled)

    // Test Selecting Lead Window Chip (30m)
    composeTestRule.onNodeWithTag("oauth_countdown_lead_30")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(30, leadMinutesUpdated)

    // Test Refresh Now Button
    composeTestRule.onNodeWithTag("oauth_countdown_refresh_now")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals("session_ui_countdown", refreshedSessionId)

    // Test Demo 90s TTL Button
    composeTestRule.onNodeWithTag("oauth_countdown_demo_ttl")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(demoExpiryTriggered)
  }

  @Test
  fun `verify OAuthTokenAlertBannerStack renders detailed countdown and quick auto-refresh toggle`() {
    val alert = com.example.data.OAuthTokenAlert(
      alertId = "session_alert_test",
      sessionId = "session_alert_test",
      clientId = "claude_alert_client",
      clientName = "Claude Alert Client",
      tokenFingerprint = "arc_at_••••789012",
      severity = com.example.data.OAuthTokenAlertSeverity.EXPIRING_SOON,
      reason = "OAuth 2.1 access token nearing expiration. Refresh now to keep AI clients connected.",
      expiresAtMs = System.currentTimeMillis() + 90_000L,
      remainingMs = 90_000L,
      totalTtlMs = 600_000L,
      canRefresh = true,
      canReissueLocally = true
    )
    var autoRefreshToggled: Boolean? = null
    var refreshClickedSessionId: String? = null

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
          com.example.ui.components.OAuthTokenAlertBannerStack(
            alerts = listOf(alert),
            autoRefreshEnabled = true,
            onToggleAutoRefresh = { autoRefreshToggled = it },
            onRefreshSession = { refreshClickedSessionId = it },
            onReauthenticateClient = { _, _ -> },
            onOpenSecuritySessions = {},
            onDismissAlert = {}
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("oauth_token_alert_banner_stack").assertIsDisplayed()
    composeTestRule.onNodeWithTag("oauth_token_banner_session_alert_test").assertIsDisplayed()

    // Quick auto-refresh toggle pill on the alert banner
    composeTestRule.onNodeWithTag("oauth_banner_auto_refresh_session_alert_test")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(false, autoRefreshToggled)

    // Refresh action button
    composeTestRule.onNodeWithTag("oauth_banner_refresh_session_alert_test")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals("session_alert_test", refreshClickedSessionId)
  }

  @Test
  fun `verify all flowchart sound packs synthesize non-empty audio within 16-bit PCM bounds and handle muted`() {
    val nodeTypes = com.example.playbook.PlaybookNodeType.entries

    for (pack in com.example.playbook.FlowchartAudioSoundPack.entries) {
      for (nodeType in nodeTypes) {
        val pcm = com.example.playbook.FlowchartAudioEngine.synthesizeNodeSound(
          pack = pack,
          nodeType = nodeType,
          stepIndex = 1,
          totalSteps = 4,
          volume = 0.85f,
          pitchMultiplier = 1.0f,
          melodicProgression = true
        )

        if (pack == com.example.playbook.FlowchartAudioSoundPack.MUTED) {
          assertEquals("MUTED sound pack must produce 0 samples", 0, pcm.size)
        } else {
          org.junit.Assert.assertTrue(
            "Pack ${pack.name} on ${nodeType.name} must produce non-empty PCM samples",
            pcm.isNotEmpty()
          )

          // Verify all samples are valid 16-bit PCM amplitudes
          var maxAmp = 0
          for (sample in pcm) {
            val absAmp = kotlin.math.abs(sample.toInt())
            if (absAmp > maxAmp) maxAmp = absAmp
          }
          org.junit.Assert.assertTrue(
            "Pack ${pack.name} peak amplitude must be audible (>100)",
            maxAmp > 100
          )
        }
      }
    }

    // Verify volume scaling: lower volume produces smaller peak amplitude
    val pcmLow = com.example.playbook.FlowchartAudioEngine.synthesizeNodeSound(
      pack = com.example.playbook.FlowchartAudioSoundPack.CYBER_SYNTH,
      nodeType = com.example.playbook.PlaybookNodeType.TAP_ELEMENT,
      volume = 0.15f
    )
    val pcmHigh = com.example.playbook.FlowchartAudioEngine.synthesizeNodeSound(
      pack = com.example.playbook.FlowchartAudioSoundPack.CYBER_SYNTH,
      nodeType = com.example.playbook.PlaybookNodeType.TAP_ELEMENT,
      volume = 1.00f
    )
    val maxLow = pcmLow.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
    val maxHigh = pcmHigh.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 0
    org.junit.Assert.assertTrue("High volume ($maxHigh) must exceed low volume ($maxLow)", maxHigh > maxLow)
  }

  @Test
  fun `verify flowchart audio settings persistence in SettingsRepository and ServerConfig`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.SettingsRepository(context)

    // Save customized flowchart audio settings
    repo.saveFlowchartAudioSettings(
      soundPack = com.example.playbook.FlowchartAudioSoundPack.ORGANIC_MARIMBA,
      enabled = true,
      volume = 0.72f,
      pitchMultiplier = 1.25f,
      hapticsEnabled = false,
      melodicProgressionEnabled = false
    )

    val updatedConfig = repo.configFlow.first()
    assertEquals(com.example.playbook.FlowchartAudioSoundPack.ORGANIC_MARIMBA, updatedConfig.flowchartSoundPack)
    assertEquals(true, updatedConfig.flowchartAudioEnabled)
    assertEquals(0.72f, updatedConfig.flowchartAudioVolume, 0.01f)
    assertEquals(1.25f, updatedConfig.flowchartAudioPitchMultiplier, 0.01f)
    assertEquals(false, updatedConfig.flowchartNodeHapticsEnabled)
    assertEquals(false, updatedConfig.flowchartMelodicProgressionEnabled)

    // Verify toFlowchartAudioConfig converter
    val audioCfg = updatedConfig.toFlowchartAudioConfig()
    assertEquals(com.example.playbook.FlowchartAudioSoundPack.ORGANIC_MARIMBA, audioCfg.soundPack)
    org.junit.Assert.assertTrue(audioCfg.isEffectivelyAudible)
    assertEquals(false, audioCfg.hapticsEnabled)
    assertEquals(false, audioCfg.melodicProgressionEnabled)
  }

  @Test
  fun `verify FlowchartAudioCustomizerCard UI interaction and sound pack selection`() {
    var selectedPack by mutableStateOf(com.example.playbook.FlowchartAudioSoundPack.CYBER_SYNTH)
    var audioToggled: Boolean? = null
    var auditionedPack: com.example.playbook.FlowchartAudioSoundPack? = null
    var volumeUpdated: Float? = null
    var pitchUpdated: Float? = null

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
          com.example.ui.components.FlowchartAudioCustomizerCard(
            currentSoundPack = selectedPack,
            audioEnabled = true,
            volume = 0.85f,
            pitchMultiplier = 1.00f,
            nodeHapticsEnabled = true,
            melodicProgressionEnabled = true,
            onSelectSoundPack = { selectedPack = it },
            onToggleAudio = { audioToggled = it },
            onUpdateVolume = { volumeUpdated = it },
            onUpdatePitchMultiplier = { pitchUpdated = it },
            onToggleNodeHaptics = {},
            onToggleMelodicProgression = {},
            onResetDefaults = {},
            onAuditionPack = { auditionedPack = it }
          )
        }
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("flowchart_audio_customizer_card").assertIsDisplayed()

    // Test Selecting Arcade 8-Bit pack chip
    composeTestRule.onNodeWithTag("sound_pack_arcade_8bit")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(com.example.playbook.FlowchartAudioSoundPack.ARCADE_8BIT, selectedPack)

    // Test Audition Active Sound Pack Button
    composeTestRule.onNodeWithTag("audition_active_sound_pack_btn")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(com.example.playbook.FlowchartAudioSoundPack.ARCADE_8BIT, auditionedPack)

    // Test Master Audio Switch
    composeTestRule.onNodeWithTag("flowchart_audio_master_switch")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(false, audioToggled)

    // Test Expand Tuning Controls & Preset Clicking
    composeTestRule.onNodeWithTag("toggle_audio_tuning_btn")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("volume_preset_60%")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(0.60f, volumeUpdated ?: 0f, 0.05f)

    composeTestRule.onNodeWithTag("pitch_preset_Bright")
      .performScrollTo()
      .performClick()
    composeTestRule.waitForIdle()
    assertEquals(1.25f, pitchUpdated ?: 0f, 0.05f)
  }

  private fun sendRawHttpRequest(port: Int, rawRequest: String, readFullUntilClose: Boolean = false): String {
    java.net.Socket().use { socket ->
      socket.soTimeout = 2_500
      socket.connect(java.net.InetSocketAddress("127.0.0.1", port), 2_000)
      socket.getOutputStream().apply {
        write(rawRequest.toByteArray(Charsets.UTF_8))
        flush()
      }
      val input = socket.getInputStream()
      if (readFullUntilClose) {
        return input.bufferedReader(Charsets.UTF_8).readText()
      }
      val buf = ByteArray(16 * 1024)
      val out = java.io.ByteArrayOutputStream()
      val firstRead = input.read(buf)
      if (firstRead > 0) {
        out.write(buf, 0, firstRead)
      }
      // Also drain any immediately buffered bytes (e.g., headers + JSON split across packets).
      while (input.available() > 0) {
        val n = input.read(buf)
        if (n <= 0) break
        out.write(buf, 0, n)
      }
      return out.toString("UTF-8")
    }
  }

  @Test
  fun `verify McpHttpServer handles Gemini Streamable HTTP probes and reverse proxy headers without hanging`() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    val prevConfig = com.example.data.AppStateRegistry.config.value
    val prevStats = com.example.data.AppStateRegistry.runtimeStats.value

    val testTunnelUrl = "https://demo-gem.a.free.pinggy.link"
    com.example.data.AppStateRegistry.updateConfig(
      prevConfig.copy(
        authMode = com.example.data.AuthMode.OPEN_LAN,
        tunnelMode = com.example.data.TunnelMode.BUILT_IN_HTTPS
      )
    )
    com.example.data.AppStateRegistry.updateRuntimeStats {
      it.copy(liveTunnelUrl = testTunnelUrl, tunnelStatus = com.example.data.TunnelStatus.CONNECTED)
    }

    val server = com.example.mcp.McpHttpServer(
      rpcHandler = com.example.mcp.McpJsonRpcHandler(com.example.mcp.McpToolExecutor(context)),
      appContext = context
    )
    try {
      val bound = server.start(port = 0, bindAllInterfaces = false).getOrThrow()
      val port = bound.port

      // 1. GET /mcp with Accept: application/json, text/event-stream MUST return 200 JSON immediately (no SSE hang!)
      val getMixedResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET /mcp HTTP/1.1\r\n" +
          "Host: demo-gem.a.free.pinggy.link\r\n" +
          "Accept: application/json, text/event-stream\r\n" +
          "User-Agent: Gemini-MCP-Client/1.0\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(
        "Expected HTTP 200 OK for GET /mcp mixed Accept, got: $getMixedResp",
        getMixedResp.startsWith("HTTP/1.1 200 OK")
      )
      org.junit.Assert.assertTrue(
        "Expected JSON Content-Type for GET /mcp mixed Accept, got: $getMixedResp",
        getMixedResp.contains("Content-Type: application/json", ignoreCase = true)
      )
      org.junit.Assert.assertTrue(
        "Expected Connection: close for Pinggy host, got: $getMixedResp",
        getMixedResp.contains("Connection: close", ignoreCase = true)
      )
      val mixedBody = getMixedResp.substringAfter("\r\n\r\n")
      assertEquals(
        "$testTunnelUrl/mcp",
        org.json.JSONObject(mixedBody).getString("endpoint")
      )

      // 2. localhost.run host MUST also return Connection: close and honor X-Forwarded-For proxy guard
      val lhrResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET /mcp HTTP/1.1\r\n" +
          "Host: 127.0.0.1:$port\r\n" +
          "X-Forwarded-For: 203.0.113.42\r\n" +
          "Accept: */*\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(lhrResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertTrue(lhrResp.contains("Connection: close", ignoreCase = true))
      val lhrBody = lhrResp.substringAfter("\r\n\r\n")
      assertEquals(
        "$testTunnelUrl/mcp",
        org.json.JSONObject(lhrBody).getString("endpoint")
      )

      // 3. OPTIONS /mcp MUST allow X-Pinggy-No-Screen header for browser-based probes
      val optResp = sendRawHttpRequest(
        port = port,
        rawRequest = "OPTIONS /mcp HTTP/1.1\r\n" +
          "Host: abcd1234.lhr.life\r\n" +
          "Origin: https://gemini.google.com\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(optResp.startsWith("HTTP/1.1 204 No Content"))
      org.junit.Assert.assertTrue(optResp.contains("X-Pinggy-No-Screen", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("Connection: close", ignoreCase = true))

      // 4. POST /mcp initialize -> 200 JSON, notifications/initialized -> 202 empty, tools/list -> Gemini-clean schemas
      val initBody = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"gemini","version":"1.0"}}}"""
      val initResp = sendRawHttpRequest(
        port = port,
        rawRequest = "POST /mcp HTTP/1.1\r\n" +
          "Host: demo-gem.a.free.pinggy.link\r\n" +
          "Content-Type: application/json\r\n" +
          "Accept: application/json, text/event-stream\r\n" +
          "Content-Length: ${initBody.toByteArray(Charsets.UTF_8).size}\r\n\r\n" +
          initBody,
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(initResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertTrue(initResp.contains("\"serverInfo\""))

      val notifBody = """{"jsonrpc":"2.0","method":"notifications/initialized"}"""
      val notifResp = sendRawHttpRequest(
        port = port,
        rawRequest = "POST /mcp HTTP/1.1\r\n" +
          "Host: demo-gem.a.free.pinggy.link\r\n" +
          "Content-Type: application/json\r\n" +
          "Content-Length: ${notifBody.toByteArray(Charsets.UTF_8).size}\r\n\r\n" +
          notifBody,
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(notifResp.startsWith("HTTP/1.1 202 Accepted"))

      val listBody = """{"jsonrpc":"2.0","id":2,"method":"tools/list"}"""
      val listResp = sendRawHttpRequest(
        port = port,
        rawRequest = "POST /mcp HTTP/1.1\r\n" +
          "Host: demo-gem.a.free.pinggy.link\r\n" +
          "Content-Type: application/json\r\n" +
          "Accept: application/json, text/event-stream\r\n" +
          "Content-Length: ${listBody.toByteArray(Charsets.UTF_8).size}\r\n\r\n" +
          listBody,
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(listResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertFalse(
        "Gemini rejects additionalProperties in tool schemas",
        listResp.contains("\"additionalProperties\"")
      )
      org.junit.Assert.assertFalse(
        "Gemini rejects \$schema in tool schemas",
        listResp.contains("\"\$schema\"")
      )

      // 5. GET /mcp with Accept: text/event-stream ONLY opens Streamable HTTP SSE with ': connected' (no legacy event: endpoint)
      val sseResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET /mcp HTTP/1.1\r\n" +
          "Host: demo-gem.a.free.pinggy.link\r\n" +
          "Accept: text/event-stream\r\n\r\n",
        readFullUntilClose = false
      )
      org.junit.Assert.assertTrue(sseResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertTrue(sseResp.contains("Content-Type: text/event-stream", ignoreCase = true))
      org.junit.Assert.assertTrue(sseResp.contains(": connected"))
      org.junit.Assert.assertFalse(
        "Streamable HTTP GET /mcp must not emit legacy event: endpoint",
        sseResp.contains("event: endpoint")
      )
      // 6. Serveo reverse-proxy host MUST also emit Connection: close
      val serveoResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET /mcp HTTP/1.1\r\n" +
          "Host: demo.serveousercontent.com\r\n" +
          "Accept: application/json\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(serveoResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertTrue(
        "Expected Connection: close for Serveo host, got: $serveoResp",
        serveoResp.contains("Connection: close", ignoreCase = true)
      )
    } finally {
      server.stop()
      com.example.data.AppStateRegistry.updateConfig(prevConfig)
      com.example.data.AppStateRegistry.updateRuntimeStats { prevStats }
    }
  }

  @Test
  fun `verify McpHttpServer uses modern Streamable HTTP without legacy SSE endpoint events and preserves ngrok CORS headers`() {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val prevConfig = com.example.data.AppStateRegistry.config.value
    val prevStats = com.example.data.AppStateRegistry.runtimeStats.value
    val ngrokBase = "https://my-static-phone.ngrok-free.app"
    com.example.data.AppStateRegistry.updateConfig(
      com.example.data.ServerConfig(
        port = 0,
        bindAllInterfaces = false,
        authMode = com.example.data.AuthMode.OPEN_LAN,
        tunnelMode = com.example.data.TunnelMode.NGROK,
        customPublicUrl = ngrokBase
      )
    )
    com.example.data.AppStateRegistry.updateRuntimeStats {
      it.copy(liveTunnelUrl = ngrokBase, tunnelStatus = com.example.data.TunnelStatus.CONNECTED)
    }

    val server = com.example.mcp.McpHttpServer(
      rpcHandler = com.example.mcp.McpJsonRpcHandler(com.example.mcp.McpToolExecutor(context)),
      appContext = context
    )
    try {
      val bound = server.start(port = 0, bindAllInterfaces = false).getOrThrow()
      val port = bound.port

      // 1. OPTIONS /mcp with ngrok host & browser origin preserves auth, MCP, and ngrok-skip-browser-warning headers
      val optResp = sendRawHttpRequest(
        port = port,
        rawRequest = "OPTIONS /mcp HTTP/1.1\r\n" +
          "Host: my-static-phone.ngrok-free.app\r\n" +
          "Origin: https://claude.ai\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(optResp.startsWith("HTTP/1.1 204 No Content"))
      org.junit.Assert.assertTrue(optResp.contains("Access-Control-Allow-Origin: https://claude.ai", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("ngrok-skip-browser-warning", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("Mcp-Session-Id", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("MCP-Protocol-Version", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("Authorization", ignoreCase = true))
      org.junit.Assert.assertTrue(optResp.contains("Connection: close", ignoreCase = true))

      // 2. Discovery JSON (/.well-known/mcp.json & GET / & GET /mcp) advertises streamable-http only
      val wellKnownResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET /.well-known/mcp.json HTTP/1.1\r\n" +
          "Host: my-static-phone.ngrok-free.app\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(wellKnownResp.startsWith("HTTP/1.1 200 OK"))
      val wellKnownJson = org.json.JSONObject(wellKnownResp.substringAfter("\r\n\r\n"))
      assertEquals("$ngrokBase/mcp", wellKnownJson.getString("endpoint"))
      assertEquals("streamable-http", wellKnownJson.getString("transport"))
      assertEquals("""["streamable-http"]""", wellKnownJson.getJSONArray("transports").toString())

      val rootJsonResp = sendRawHttpRequest(
        port = port,
        rawRequest = "GET / HTTP/1.1\r\n" +
          "Host: my-static-phone.ngrok-free.app\r\n" +
          "Accept: application/json\r\n\r\n",
        readFullUntilClose = true
      )
      val rootJson = org.json.JSONObject(rootJsonResp.substringAfter("\r\n\r\n"))
      assertEquals("streamable-http", rootJson.getString("transport"))
      org.junit.Assert.assertFalse(rootJson.has("sse_endpoint"))

      // 3. GET / and GET /sse with Accept: text/event-stream MUST NOT emit legacy `event: endpoint`
      listOf("/", "/sse", "/mcp").forEach { path ->
        val sseResp = sendRawHttpRequest(
          port = port,
          rawRequest = "GET $path HTTP/1.1\r\n" +
            "Host: my-static-phone.ngrok-free.app\r\n" +
            "Accept: text/event-stream\r\n\r\n",
          readFullUntilClose = false
        )
        org.junit.Assert.assertTrue("Expected 200 OK for GET $path", sseResp.startsWith("HTTP/1.1 200 OK"))
        org.junit.Assert.assertTrue("Expected SSE comment on GET $path", sseResp.contains(": connected"))
        org.junit.Assert.assertFalse(
          "GET $path must not emit legacy `event: endpoint`",
          sseResp.contains("event: endpoint")
        )
      }

      // 4. POST /mcp negotiates 2025-06-18 MCP-Protocol-Version and returns Mcp-Session-Id
      val initBody = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"claude-ai","version":"1.0"}}}"""
      val initResp = sendRawHttpRequest(
        port = port,
        rawRequest = "POST /mcp HTTP/1.1\r\n" +
          "Host: my-static-phone.ngrok-free.app\r\n" +
          "MCP-Protocol-Version: 2025-06-18\r\n" +
          "Content-Type: application/json\r\n" +
          "Accept: application/json, text/event-stream\r\n" +
          "Content-Length: ${initBody.toByteArray(Charsets.UTF_8).size}\r\n\r\n" +
          initBody,
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(initResp.startsWith("HTTP/1.1 200 OK"))
      org.junit.Assert.assertTrue(initResp.contains("MCP-Protocol-Version: 2025-06-18", ignoreCase = true))
      org.junit.Assert.assertTrue(initResp.contains("Mcp-Session-Id:", ignoreCase = true))
      val initResult = org.json.JSONObject(initResp.substringAfter("\r\n\r\n")).getJSONObject("result")
      assertEquals("2025-06-18", initResult.getString("protocolVersion"))

      // 5. Legacy POST /messages returns 410 Gone pointing clients to /mcp
      val legacyPostResp = sendRawHttpRequest(
        port = port,
        rawRequest = "POST /messages?sessionId=abc HTTP/1.1\r\n" +
          "Host: my-static-phone.ngrok-free.app\r\n" +
          "Content-Type: application/json\r\n" +
          "Content-Length: 2\r\n\r\n{}",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(legacyPostResp.startsWith("HTTP/1.1 410 Gone"))
      org.junit.Assert.assertTrue(legacyPostResp.contains("legacy_sse_not_supported"))
    } finally {
      server.stop()
      com.example.data.AppStateRegistry.updateConfig(prevConfig)
      com.example.data.AppStateRegistry.updateRuntimeStats { prevStats }
    }
  }

  @Test
  fun `verify UniversalSshTunnelClient surfaces route progress and transitions to ERROR instead of sticking on CONNECTING`() {
    val client = com.example.mcp.UniversalSshTunnelClient()
    val observed = java.util.Collections.synchronizedList(
      mutableListOf<Pair<com.example.data.TunnelStatus, String?>>()
    )
    val errorLatch = java.util.concurrent.CountDownLatch(1)

    // Use a closed local SOCKS5 proxy so all SSH routes fail fast and deterministically offline.
    val closedPort = java.net.ServerSocket(0).use { it.localPort }
    val proxy = com.example.mcp.TunnelProxyConfig(
      type = com.example.data.TunnelProxyType.SOCKS5,
      host = "127.0.0.1",
      port = closedPort
    )

    try {
      client.start(
        localPort = 8765,
        proxyConfig = proxy,
        backoffPolicy = com.example.mcp.TunnelBackoffPolicy(baseDelayMs = 200L, maxDelayMs = 500L, jitterPercent = 0),
        onStateChanged = { status, _, _, err ->
          observed.add(status to err)
          if (status == com.example.data.TunnelStatus.ERROR && !err.isNullOrBlank()) {
            errorLatch.countDown()
          }
        }
      )

      val gotError = errorLatch.await(15, java.util.concurrent.TimeUnit.SECONDS)
      org.junit.Assert.assertTrue(
        "Expected UniversalSshTunnelClient to transition to ERROR after first failed cascade, observed: $observed",
        gotError
      )
      org.junit.Assert.assertTrue(
        "Expected live per-route progress messages while connecting, observed: $observed",
        observed.any { (status, msg) ->
          status == com.example.data.TunnelStatus.CONNECTING && msg?.contains("Trying ") == true
        }
      )
    } finally {
      client.stop()
    }
  }

  @Test
  fun `verify Serveo and pinggy online URL extraction and all AI client connector profiles`() {
    assertEquals(
      "https://demo.serveo.net",
      com.example.mcp.UniversalSshTunnelClient.extractPublicHttpsUrlFromText(
        "Forwarding HTTP traffic from https://demo.serveo.net\r\n"
      )
    )
    assertEquals(
      "https://abc.serveousercontent.com",
      com.example.mcp.UniversalSshTunnelClient.extractPublicHttpsUrlFromText(
        "\u001B[32mForwarding https://abc.serveousercontent.com\u001B[0m"
      )
    )
    assertEquals(
      "https://xyz.pinggy.online",
      com.example.mcp.UniversalSshTunnelClient.extractPublicHttpsUrlFromText(
        "Tunnel live: https://xyz.pinggy.online/"
      )
    )

    val cfg = com.example.data.ServerConfig(
      authMode = com.example.data.AuthMode.OPEN_LAN,
      tunnelMode = com.example.data.TunnelMode.BUILT_IN_HTTPS
    )
    val liveUrl = "https://demo-mcp.a.free.pinggy.link"
    val guides = com.example.mcp.ClientConfigGenerator.buildClientGuides(
      config = cfg,
      localIp = "192.168.1.10",
      liveTunnelUrl = liveUrl
    ).associateBy { it.id }

    listOf(
      "claude_ai",
      "claude_desktop_native",
      "claude_desktop_bridge",
      "claude_code",
      "gemini_app",
      "gemini_cli",
      "chatgpt",
      "cursor",
      "vscode",
      "windsurf",
      "adb_usb_reverse",
      "direct_auth_url",
      "cursor_curl"
    ).forEach { id ->
      org.junit.Assert.assertTrue("Missing guide profile: $id", guides.containsKey(id))
    }

    assertEquals("$liveUrl/mcp", guides.getValue("claude_ai").snippetContent)
    assertEquals("$liveUrl/mcp", guides.getValue("gemini_app").snippetContent)
    assertEquals("$liveUrl/mcp", guides.getValue("chatgpt").snippetContent)
    listOf("claude_desktop_native", "gemini_cli", "cursor", "vscode", "windsurf").forEach { jsonId ->
      val body = guides.getValue(jsonId).snippetContent
      org.json.JSONObject(body)
      org.junit.Assert.assertTrue("Expected $liveUrl/mcp in $jsonId", body.contains("$liveUrl/mcp"))
    }
    org.junit.Assert.assertTrue(
      com.example.mcp.ClientConfigGenerator.CLAUDE_CONNECTOR_URL.startsWith("https://claude.ai/")
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.ClientConfigGenerator.CHATGPT_CONNECTORS_URL.startsWith("https://chatgpt.com/")
    )
  }

  @Test
  fun `verify URL stability guards keep live Gemini HTTPS URL from rotating on transient blips`() {
    // Single or double wake keepalive failures MUST NOT drop the active SSH session/URL
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.shouldDropSessionAfterKeepAliveFailures(0)
    )
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.shouldDropSessionAfterKeepAliveFailures(1)
    )
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.shouldDropSessionAfterKeepAliveFailures(2)
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.shouldDropSessionAfterKeepAliveFailures(3)
    )

    // Verify honest session lifetime badges for every tunnel provider tier
    assertEquals(
      "Never expires",
      com.example.mcp.UniversalSshTunnelClient.estimateSessionLifetimeBadge(
        publicUrl = "https://mcp.yourdomain.com",
        isPermanent = true
      )
    )
    assertEquals(
      "~60 min session (kept warm)",
      com.example.mcp.UniversalSshTunnelClient.estimateSessionLifetimeBadge(
        publicUrl = "https://abc123.a.free.pinggy.link",
        isPermanent = false
      )
    )
    assertEquals(
      "Long SSH session (kept warm)",
      com.example.mcp.UniversalSshTunnelClient.estimateSessionLifetimeBadge(
        publicUrl = "https://xyz.lhr.life",
        isPermanent = false
      )
    )
    assertEquals(
      "~10 min anonymous (kept warm)",
      com.example.mcp.UniversalSshTunnelClient.estimateSessionLifetimeBadge(
        publicUrl = "https://demo.serveousercontent.com",
        isPermanent = false
      )
    )
  }

  @Test
  fun `verify 502 Bad Gateway detection cooldown failover and Serveo health handling`() {
    // 1. Gateway error classification
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(502))
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(503))
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(504))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(200))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(404))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.isBadGatewayOrUpstreamDown(null))

    // 2. Serveo host classification (including exact user-reported subdomain format)
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.isServeoHost(
        "https://f14d8caf8f2452e6-152-56-142-112.serveousercontent.com"
      )
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.isServeoHost("https://demo.serveo.net")
    )
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.isServeoHost("https://abc.a.free.pinggy.link")
    )
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.isServeoHost("https://xyz.lhr.life")
    )

    // 3. Cooldown pushes broken Serveo route behind healthy Pinggy & localhost.run routes
    val now = 1_000_000L
    val reordered = com.example.mcp.UniversalSshTunnelClient.orderRouteIdsWithCooldowns(
      baseOrderIds = listOf("serveo_22", "pinggy_a_443", "localhost_run_22", "pinggy_free_443"),
      stickyHealthyId = "serveo_22",
      cooldownUntilMs = mapOf("serveo_22" to (now + 180_000L)),
      nowMs = now
    )
    assertEquals(
      listOf("pinggy_a_443", "localhost_run_22", "pinggy_free_443", "serveo_22"),
      reordered
    )

    // 4. Local port reachability returns false on closed port and true on live McpHttpServer
    val closedPort = java.net.ServerSocket(0).use { it.localPort }
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.isLocalPortReachable(closedPort, timeoutMs = 400)
    )

    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    val prevConfig = com.example.data.AppStateRegistry.config.value
    val prevStats = com.example.data.AppStateRegistry.runtimeStats.value
    val server = com.example.mcp.McpHttpServer(
      rpcHandler = com.example.mcp.McpJsonRpcHandler(com.example.mcp.McpToolExecutor(context)),
      appContext = context
    )
    try {
      com.example.data.AppStateRegistry.updateConfig(
        prevConfig.copy(authMode = com.example.data.AuthMode.OPEN_LAN)
      )
      val bound = server.start(port = 0, bindAllInterfaces = false).getOrThrow()
      org.junit.Assert.assertTrue(
        com.example.mcp.UniversalSshTunnelClient.isLocalPortReachable(bound.port, timeoutMs = 500)
      )
      val healthResp = sendRawHttpRequest(
        port = bound.port,
        rawRequest = "GET /health HTTP/1.1\r\n" +
          "Host: f14d8caf8f2452e6-152-56-142-112.serveousercontent.com\r\n" +
          "Accept: application/json\r\n\r\n",
        readFullUntilClose = true
      )
      org.junit.Assert.assertTrue(
        "Expected 200 OK on /health for Serveo host, got: $healthResp",
        healthResp.startsWith("HTTP/1.1 200 OK")
      )
      org.junit.Assert.assertTrue(
        "Expected Connection: close on Serveo /health, got: $healthResp",
        healthResp.contains("Connection: close", ignoreCase = true)
      )
      org.junit.Assert.assertTrue(
        "Expected status ok JSON on /health, got: $healthResp",
        healthResp.contains("\"status\":\"ok\"")
      )
    } finally {
      server.stop()
      com.example.data.AppStateRegistry.updateConfig(prevConfig)
      com.example.data.AppStateRegistry.updateRuntimeStats { prevStats }
    }
  }

  @Test
  fun `verify permanent relay diagnosis normalization and redacted error report builder`() {
    // 1. normalizePublicHttpsUrl strips query/fragment and relay/mcp suffixes cleanly
    assertEquals(
      "https://mcp-relay.demo.workers.dev",
      com.example.data.ServerConfig.normalizePublicHttpsUrl(
        "wss://mcp-relay.demo.workers.dev/_relay/connect?token=secret123#frag"
      )
    )
    assertEquals(
      "https://mcp-relay.demo.workers.dev",
      com.example.data.ServerConfig.normalizePublicHttpsUrl(
        "https://mcp-relay.demo.workers.dev/_relay/status"
      )
    )
    assertEquals(
      "https://mcp-relay.demo.workers.dev",
      com.example.data.ServerConfig.normalizePublicHttpsUrl(
        "https://mcp-relay.demo.workers.dev/health"
      )
    )

    // 2. persistentRelayWebSocketUrl URL-encodes special characters in relay secret
    val cfgWithSpecialSecret = com.example.data.ServerConfig(
      tunnelMode = com.example.data.TunnelMode.PERSISTENT_RELAY,
      persistentRelayUrl = "https://mcp-relay.demo.workers.dev",
      persistentRelaySecret = "a+b/c=d e"
    )
    val wsUrl = cfgWithSpecialSecret.persistentRelayWebSocketUrl()
    org.junit.Assert.assertTrue(
      "Expected URL-encoded token in $wsUrl",
      wsUrl == "wss://mcp-relay.demo.workers.dev/_relay/connect?token=a%2Bb%2Fc%3Dd+e"
    )

    // 3. Temporary tunnel domain detection
    org.junit.Assert.assertTrue(
      com.example.data.ServerConfig.isTemporaryTunnelDomain("https://abc.a.free.pinggy.link")
    )
    org.junit.Assert.assertTrue(
      com.example.data.ServerConfig.isTemporaryTunnelDomain("https://xyz.serveousercontent.com")
    )
    org.junit.Assert.assertTrue(
      com.example.data.ServerConfig.isTemporaryTunnelDomain("https://xyz.lhr.life")
    )
    org.junit.Assert.assertFalse(
      com.example.data.ServerConfig.isTemporaryTunnelDomain("https://mcp-relay.demo.workers.dev")
    )

    // 4. Permanent relay diagnosis separates fatal config errors from transient network drops
    val d401 = com.example.mcp.PersistentRelayTunnelClient.diagnoseConnectionFailure(
      httpCode = 401,
      httpMessage = "Unauthorized",
      responseBody = "relay secret mismatch",
      errorMessage = "Expected HTTP 101",
      publicBaseUrl = "https://mcp-relay.demo.workers.dev"
    )
    org.junit.Assert.assertTrue(d401.isFatalConfigError)
    org.junit.Assert.assertTrue(d401.userMessage.contains("401"))

    val d404 = com.example.mcp.PersistentRelayTunnelClient.diagnoseConnectionFailure(
      httpCode = 404,
      httpMessage = "Not Found",
      responseBody = null,
      errorMessage = "Expected HTTP 101",
      publicBaseUrl = "https://mcp-relay.demo.workers.dev"
    )
    org.junit.Assert.assertTrue(d404.isFatalConfigError)
    org.junit.Assert.assertTrue(d404.userMessage.contains("/_relay/connect"))

    val dTemp = com.example.mcp.PersistentRelayTunnelClient.diagnoseConnectionFailure(
      httpCode = null,
      httpMessage = null,
      responseBody = null,
      errorMessage = null,
      publicBaseUrl = "https://demo.serveousercontent.com"
    )
    org.junit.Assert.assertTrue(dTemp.isFatalConfigError)
    org.junit.Assert.assertTrue(dTemp.userMessage.contains("Universal HTTPS"))

    val d502 = com.example.mcp.PersistentRelayTunnelClient.diagnoseConnectionFailure(
      httpCode = 502,
      httpMessage = "Bad Gateway",
      responseBody = null,
      errorMessage = "Expected HTTP 101",
      publicBaseUrl = "https://mcp-relay.demo.workers.dev"
    )
    org.junit.Assert.assertFalse(d502.isFatalConfigError)
    org.junit.Assert.assertTrue(d502.userMessage.contains("502"))

    // 5. ErrorReportBuilder includes actionable diagnostics and redacts secrets
    val prevConfig = com.example.data.AppStateRegistry.config.value
    try {
      com.example.data.AppStateRegistry.updateConfig(
        prevConfig.copy(
          tunnelMode = com.example.data.TunnelMode.PERSISTENT_RELAY,
          persistentRelayUrl = "https://mcp-relay.demo.workers.dev",
          persistentRelaySecret = "SUPER_SECRET_RELAY_999",
          bearerToken = "SUPER_SECRET_BEARER_888"
        )
      )
      val report = com.example.ui.components.ErrorReportBuilder.buildReport(
        context = null,
        title = "Permanent relay error",
        message = "Failed with token SUPER_SECRET_RELAY_999 and SUPER_SECRET_BEARER_888",
        source = "PersistentRelayClient"
      )
      org.junit.Assert.assertTrue(report.contains("[Remote MCP Error Report]"))
      org.junit.Assert.assertTrue(report.contains("Permanent relay error"))
      org.junit.Assert.assertTrue(report.contains("PersistentRelayClient"))
      org.junit.Assert.assertTrue(report.contains("PERSISTENT_RELAY"))
      org.junit.Assert.assertFalse(
        "Report must redact relay secret: $report",
        report.contains("SUPER_SECRET_RELAY_999")
      )
      org.junit.Assert.assertFalse(
        "Report must redact bearer token: $report",
        report.contains("SUPER_SECRET_BEARER_888")
      )
    } finally {
      com.example.data.AppStateRegistry.updateConfig(prevConfig)
    }
  }

  @Test
  fun `verify cellular SSH keepalive tuning and WebSocket public tunnel pacing backoff`() {
    // Cellular CGNAT drops idle TCP in 30-60s, so SSH keepalive must stay strictly under 20s
    org.junit.Assert.assertTrue(
      "Expected KEEPALIVE_INTERVAL_MS <= 15s for cellular CGNAT stability",
      com.example.mcp.UniversalSshTunnelClient.KEEPALIVE_INTERVAL_MS in 5_000..15_000
    )

    // Repeated silent keep-warm timeouts should drop a dead tunnel after 3 strikes
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.shouldDropAfterWarmTimeouts(0))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.shouldDropAfterWarmTimeouts(2))
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.shouldDropAfterWarmTimeouts(3))

    // Public wss:// tunnels get 10s ping pacing to avoid false cellular drops
    assertEquals(10_000L, com.example.mcp.WebSocketPingMonitor.pingIntervalMsFor(isPublicWss = true))
    assertEquals(2_000L, com.example.mcp.WebSocketPingMonitor.pingIntervalMsFor(isPublicWss = false))
    assertEquals(9_500_000_000L, com.example.mcp.WebSocketPingMonitor.staleTimeoutNsFor(isPublicWss = true))
    assertEquals(8_000_000_000L, com.example.mcp.WebSocketPingMonitor.staleTimeoutNsFor(isPublicWss = false))

    // Exponential reconnect backoff prevents rapid drop #23 storms on Serveo/Pinggy
    assertEquals(3_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 1, isPublicWss = true))
    assertEquals(6_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 2, isPublicWss = true))
    assertEquals(12_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 3, isPublicWss = true))
    assertEquals(24_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 4, isPublicWss = true))
    assertEquals(30_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 8, isPublicWss = true))
    assertEquals(2_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 1, isPublicWss = false))
    assertEquals(10_000L, com.example.mcp.WebSocketPingMonitor.reconnectDelayMsFor(attempt = 9, isPublicWss = false))
  }

  @Test
  fun `verify GlobalAppSearchEngine indexing ranking and GlobalSearchDialog interaction`() {
    val snapshot = com.example.ui.search.GlobalSearchSnapshot(
      isServerRunning = true,
      gestureMacros = listOf(
        com.example.data.GestureMacro(
          id = "m_1",
          name = "Scroll Feed Fast",
          description = "Swipe down twice",
          targetPackage = "com.example.feed",
          tags = listOf("social", "swipe"),
          steps = emptyList()
        )
      ),
      telemetryLogs = listOf(
        com.example.data.TelemetryEventLog(
          id = "tel_502",
          category = com.example.data.TelemetryLogCategory.WS_RECONNECT,
          severity = com.example.data.TelemetryLogSeverity.ERROR,
          title = "Serveo HTTP 502 Bad Gateway",
          message = "Upstream tunnel failed on serveousercontent.com",
          source = "UniversalSshTunnelClient"
        )
      ),
      deviceDownloads = listOf(
        com.example.data.DeviceDownloadEntry(
          id = "dl_1",
          uri = "content://downloads/1",
          displayName = "diagnostic_report.json",
          relativePath = "Download",
          mimeType = "application/json"
        )
      ),
      termuxHistory = listOf(
        com.example.data.TermuxCommandHistoryItem(
          id = "tx_1",
          command = "curl -i https://example.com/health",
          exitCode = 0,
          success = true,
          outputPreview = "HTTP/2 200"
        )
      )
    )

    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(snapshot)
    org.junit.Assert.assertTrue(index.any { it.category == com.example.ui.search.SearchCategory.SCREENS })
    org.junit.Assert.assertTrue(index.any { it.category == com.example.ui.search.SearchCategory.TOOLS })
    org.junit.Assert.assertTrue(index.any { it.category == com.example.ui.search.SearchCategory.PLAYBOOKS })
    org.junit.Assert.assertTrue(index.any { it.id == "macro_m_1" })
    org.junit.Assert.assertTrue(index.any { it.id == "telemetry_tel_502" && it.isErrorEntry })
    org.junit.Assert.assertTrue(index.any { it.id == "download_dl_1" })
    org.junit.Assert.assertTrue(index.any { it.id == "termux_tx_1" })

    val logHits = com.example.ui.search.GlobalAppSearchEngine.search(
      query = "502 serveo",
      categoryFilter = com.example.ui.search.SearchCategory.ALL,
      index = index
    )
    org.junit.Assert.assertTrue(logHits.any { it.id == "telemetry_tel_502" })

    val counts = com.example.ui.search.GlobalAppSearchEngine.countByCategory(index, "diagnostic_report")
    assertEquals(1, counts[com.example.ui.search.SearchCategory.FILES])

    var selectedTarget: com.example.ui.search.SearchActionTarget? = null
    var dismissed = false
    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        com.example.ui.components.GlobalSearchDialog(
          snapshot = snapshot,
          onSelectTarget = { selectedTarget = it },
          onDismiss = { dismissed = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("global_search_dialog").assertIsDisplayed()
    composeTestRule.onNodeWithTag("global_search_input").performTextInput("Scroll Feed Fast")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("global_search_result_macro_m_1").performClick()
    composeTestRule.waitForIdle()

    org.junit.Assert.assertTrue(dismissed)
    assertEquals(com.example.ui.search.SearchActionTarget.PlayGestureMacro("m_1"), selectedTarget)
  }

  @Test
  fun `verify 4G 5G handoff probe detection and extended same-token OAuth refresh`() {
    // 1. 4G <-> 5G handoff events trigger immediate /health verification
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe("IP/link changed (4G/5G handoff)"))
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe("Network route updated (4G/5G)"))
    org.junit.Assert.assertTrue(com.example.mcp.UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe("Network link lost"))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe("Screen woke"))
    org.junit.Assert.assertFalse(com.example.mcp.UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe("Periodic sleep heartbeat"))

    // 2. Extended OAuth defaults keep server authorized longer on the same token
    val defaultPolicy = com.example.data.OAuthSecurityPolicy()
    assertEquals(43_200, defaultPolicy.accessTokenTtlMinutes) // 30 days
    assertEquals(365, defaultPolicy.refreshTokenTtlDays) // 1 year
    org.junit.Assert.assertFalse(defaultPolicy.rotateRefreshTokens)

    val prevCfg = com.example.data.AppStateRegistry.config.value
    try {
      com.example.data.AppStateRegistry.updateConfig(prevCfg.copy(oauthSecurity = defaultPolicy))
      com.example.security.OAuthManager.revokeAllSessions()

      val now = System.currentTimeMillis()
      val session = com.example.data.OAuthAuthorizedClient(
        sessionId = "session_same_token_test",
        clientId = "gemini_long_client",
        clientName = "Gemini Long Session",
        accessToken = "arc_at_stable_same_token_1234",
        refreshToken = "arc_rt_stable_same_refresh_5678",
        grantedAtMs = now - 2_000_000L,
        expiresAtMs = now - 5_000L, // expired access token, valid refresh token
        grantedScopes = setOf(com.example.data.OAuthScope.TOOLS_READ, com.example.data.OAuthScope.OFFLINE_ACCESS)
      )
      com.example.security.OAuthManager.loadPersistedSessions(listOf(session))

      // 3. validateAccessToken auto-extends on the EXACT SAME token instead of halting with null
      val validated = com.example.security.OAuthManager.validateAccessToken("arc_at_stable_same_token_1234")
      org.junit.Assert.assertNotNull("Expected valid auto-extended session on same token", validated)
      assertEquals("arc_at_stable_same_token_1234", validated?.accessToken)
      assertEquals("arc_rt_stable_same_refresh_5678", validated?.refreshToken)
      org.junit.Assert.assertTrue((validated?.expiresAtMs ?: 0L) > now + 20L * 24L * 60L * 60_000L)

      // 4. Explicit refreshSessionById also keeps the SAME access and refresh tokens
      val refreshed = com.example.security.OAuthManager.refreshSessionById("session_same_token_test").getOrThrow()
      assertEquals("arc_at_stable_same_token_1234", refreshed.accessToken)
      assertEquals("arc_rt_stable_same_refresh_5678", refreshed.refreshToken)
    } finally {
      com.example.security.OAuthManager.revokeAllSessions()
      com.example.data.AppStateRegistry.updateConfig(prevCfg)
    }

    // 5. CONNECTION_CLOSED / 502 reverse-proxy error detection and extended Serveo cooldown
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.isConnectionClosedOrGatewayError(502, "CONNECTION_CLOSED")
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.isConnectionClosedOrGatewayError(null, "unexpected end of stream on serveousercontent.com")
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.isConnectionClosedOrGatewayError(null, "Connection reset by peer")
    )
    org.junit.Assert.assertFalse(
      com.example.mcp.UniversalSshTunnelClient.isConnectionClosedOrGatewayError(200, "OK")
    )
    org.junit.Assert.assertTrue(
      com.example.mcp.UniversalSshTunnelClient.SERVEO_BAD_GATEWAY_COOLDOWN_MS >= 10 * 60_000L
    )
  }

  @Test
  fun loopbackHttpAndConnectionClosedHardeningWorks() {
    // 1. TLS ClientHello detection prevents silent CONNECTION_CLOSED when Chrome upgrades HTTP -> HTTPS
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isTlsClientHello(0x16, 0x03))
    org.junit.Assert.assertFalse(com.example.mcp.McpHttpServer.isTlsClientHello('G'.code, 'E'.code))

    // 2. Host normalization handles IPv6 brackets, loopback ranges, trailing dots, and *.localhost
    assertEquals("::1", com.example.mcp.McpHttpServer.extractNormalizedHost("[::1]:3080"))
    assertEquals("localhost", com.example.mcp.McpHttpServer.extractNormalizedHost("LOCALHOST.:3080"))
    assertEquals("127.0.0.1", com.example.mcp.McpHttpServer.extractNormalizedHost("127.0.0.1:3080"))
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isLocalOrLanHost("[::1]:3080"))
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isLocalOrLanHost("127.0.0.1:3080"))
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isLocalOrLanHost("127.0.0.2.:8080"))
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isLocalOrLanHost("dsh.localhost:3080"))
    org.junit.Assert.assertTrue(com.example.mcp.McpHttpServer.isLocalOrLanHost("192.168.1.42:3080"))
    org.junit.Assert.assertFalse(com.example.mcp.McpHttpServer.isLocalOrLanHost("example.com"))

    // 3. BrowserControlManager keeps loopback & LAN addresses on plain http:// (never https://)
    assertEquals("http://127.0.0.1:3080", com.example.mcp.BrowserControlManager.normalizeUrlOrSearchRaw("127.0.0.1:3080").first)
    assertEquals("http://localhost:3080", com.example.mcp.BrowserControlManager.normalizeUrlOrSearchRaw("localhost:3080").first)
    assertEquals("http://[::1]:3080", com.example.mcp.BrowserControlManager.normalizeUrlOrSearchRaw("[::1]:3080").first)
    assertEquals("http://192.168.1.9:3080/mcp", com.example.mcp.BrowserControlManager.normalizeUrlOrSearchRaw("192.168.1.9:3080/mcp").first)
    assertEquals("https://example.com", com.example.mcp.BrowserControlManager.normalizeUrlOrSearchRaw("example.com").first)

    // 4. Termux setup command includes wake lock, address reuse, TLS upgrade guard, and restart watchdog
    val termuxCmd = com.example.mcp.TermuxBridgeClient.buildTermuxSetupCommand(
      com.example.data.TermuxBridgeConfig(enabled = true, port = 3080, authToken = "tok_test_123")
    )
    org.junit.Assert.assertTrue(termuxCmd.contains("termux-wake-lock"))
    org.junit.Assert.assertTrue(termuxCmd.contains("allow_reuse_address = True"))
    org.junit.Assert.assertTrue(termuxCmd.contains("0x16"))
    org.junit.Assert.assertTrue(termuxCmd.contains("restarting in 2s"))

    // 5. Hardened Node.js relay script guards JSON.parse, clientError, uncaughtException, and pending cleanup
    val nodeScript = com.example.mcp.PersistentRelayTemplates.nodeRelayScript("secret123")
    org.junit.Assert.assertTrue(nodeScript.contains("clientError"))
    org.junit.Assert.assertTrue(nodeScript.contains("uncaughtException"))
    org.junit.Assert.assertTrue(nodeScript.contains("try { msg = JSON.parse"))
    org.junit.Assert.assertTrue(nodeScript.contains("connection_closed"))
  }

  @Test
  fun runtimeHealthEvaluatorAndSurvivalChecklistWork() {
    val now = 1_700_000_000_000L
    val healthyConfig = com.example.data.ServerConfig(
      port = 3080,
      continuousServerEnabled = true,
      termuxBridge = com.example.data.TermuxBridgeConfig(enabled = true, port = 3080, authToken = "tok_ok")
    )
    val healthyStats = com.example.data.ServerRuntimeStats(
      isRunning = true,
      tunnelStatus = com.example.data.TunnelStatus.CONNECTED
    )
    val healthyReadiness = com.example.data.DeviceReadiness(
      accessibilityEnabled = true,
      batteryOptimizationIgnored = true
    )
    val healthyTermux = com.example.data.TermuxBridgeStatus(isTermuxInstalled = true, isConnected = true)
    val healthyMemory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2800L, totalRamMb = 6144L, isLowMemory = false)

    // 1. Healthy state emits zero alerts
    assertEquals(
      0,
      com.example.service.RuntimeHealthEvaluator.evaluateAlerts(
        config = healthyConfig,
        stats = healthyStats,
        readiness = healthyReadiness,
        termuxStatus = healthyTermux,
        telemetryLogs = emptyList(),
        memory = healthyMemory,
        nowMs = now
      ).size
    )

    // 2. Degraded state surfaces prioritized alerts with 1-tap actions
    val tlsLog = com.example.data.TelemetryEventLog(
      timestampMs = now - 30_000L,
      category = com.example.data.TelemetryLogCategory.WARNING_ALERT,
      severity = com.example.data.TelemetryLogSeverity.WARNING,
      title = "HTTPS sent to plain HTTP port",
      message = "TLS upgrade detected",
      source = "McpHttpServer",
      detail = "TLS ClientHello (0x16 0x03)"
    )
    val degradedAlerts = com.example.service.RuntimeHealthEvaluator.evaluateAlerts(
      config = healthyConfig,
      stats = healthyStats.copy(
        tunnelStatus = com.example.data.TunnelStatus.ERROR,
        tunnelError = "502 Bad Gateway (CONNECTION_CLOSED)"
      ),
      readiness = healthyReadiness.copy(batteryOptimizationIgnored = false),
      termuxStatus = healthyTermux.copy(isConnected = false),
      telemetryLogs = listOf(tlsLog),
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 900L, totalRamMb = 6144L, isLowMemory = false),
      nowMs = now
    )
    assertEquals(5, degradedAlerts.size)
    assertEquals(com.example.service.HealthAlertSeverity.CRITICAL, degradedAlerts.first().severity)
    val ids = degradedAlerts.map { it.id }.toSet()
    org.junit.Assert.assertTrue(com.example.service.RuntimeHealthEvaluator.ALERT_CHROME_TLS in ids)
    org.junit.Assert.assertTrue(com.example.service.RuntimeHealthEvaluator.ALERT_TUNNEL_ERROR in ids)
    org.junit.Assert.assertTrue(com.example.service.RuntimeHealthEvaluator.ALERT_LOW_RAM in ids)
    org.junit.Assert.assertTrue(com.example.service.RuntimeHealthEvaluator.ALERT_TERMUX_OFFLINE in ids)
    org.junit.Assert.assertTrue(com.example.service.RuntimeHealthEvaluator.ALERT_BATTERY_RESTRICTED in ids)

    // 3. Survival checklist includes all 7 checks and copyable report contains key fields
    val checklist = com.example.service.RuntimeHealthEvaluator.buildSurvivalChecklist(
      config = healthyConfig,
      stats = healthyStats,
      readiness = healthyReadiness,
      termuxStatus = healthyTermux,
      memory = healthyMemory,
      isHyperOsDevice = true
    )
    assertEquals(7, checklist.size)
    org.junit.Assert.assertTrue(checklist.any { it.id == "hyperos_autostart" })
    org.junit.Assert.assertTrue(checklist.any { it.id == "termux_watchdog" && it.status == com.example.service.SurvivalItemStatus.OK })

    val report = com.example.service.RuntimeHealthEvaluator.buildCopyableSurvivalReport(
      config = healthyConfig,
      stats = healthyStats,
      readiness = healthyReadiness,
      termuxStatus = healthyTermux,
      memory = healthyMemory,
      alerts = degradedAlerts
    )
    org.junit.Assert.assertTrue(report.contains("HyperOS & Termux Survival Report"))
    org.junit.Assert.assertTrue(report.contains("2800 MB"))
    org.junit.Assert.assertTrue(report.contains("CONNECTION_CLOSED"))

    // 4. Global search finds HyperOS survival checklist
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val matches = com.example.ui.search.GlobalAppSearchEngine.search("hyperos", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(matches.any { it.target == com.example.ui.search.SearchActionTarget.OpenSurvivalChecklist })
  }

  @Test
  fun localPortMonitorAndRecoveryNotificationActionsWork() = kotlinx.coroutines.runBlocking {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    // 1. Verify notification action constant and 1.2 GB warn-only RAM threshold
    assertEquals("com.example.action.COPY_MCP_URL", com.example.service.McpServerService.ACTION_COPY_URL)
    assertEquals(1200L, com.example.service.RuntimeHealthEvaluator.LOW_RAM_WARNING_THRESHOLD_MB)

    // 2. Port input parsing handles plain numbers and loopback URLs safely
    assertEquals(3080, com.example.service.LocalPortMonitor.parsePortInput("3080"))
    assertEquals(3080, com.example.service.LocalPortMonitor.parsePortInput("http://127.0.0.1:3080"))
    assertEquals(8080, com.example.service.LocalPortMonitor.parsePortInput("127.0.0.1:8080/health"))
    assertEquals(null, com.example.service.LocalPortMonitor.parsePortInput("0"))
    assertEquals(null, com.example.service.LocalPortMonitor.parsePortInput("99999"))
    assertEquals(null, com.example.service.LocalPortMonitor.parsePortInput("not-a-port"))
    assertEquals(null, com.example.service.LocalPortMonitor.parsePortInput("   "))

    // 3. Persistence defaults to port 3080 and deduplicates saved entries
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()
    val defaultPorts = com.example.service.LocalPortMonitor.loadPorts(context)
    assertEquals(1, defaultPorts.size)
    assertEquals(3080, defaultPorts.first().port)

    com.example.service.LocalPortMonitor.savePorts(
      context,
      listOf(
        com.example.service.MonitoredPortEntry(3080, "dsh"),
        com.example.service.MonitoredPortEntry(3080, "duplicate"),
        com.example.service.MonitoredPortEntry(8765, "Bridge")
      )
    )
    val reloaded = com.example.service.LocalPortMonitor.loadPorts(context)
    assertEquals(listOf(3080, 8765), reloaded.map { it.port })
    assertEquals("dsh", reloaded.first().label)

    // 4. Probe real temporary loopback HTTP server (200 OK)
    val serverSocket = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
    val testPort = serverSocket.localPort
    val serverThread = Thread {
      while (!serverSocket.isClosed) {
        val accepted = runCatching { serverSocket.accept() }.getOrNull() ?: break
        runCatching {
          accepted.use { client ->
            client.soTimeout = 1000
            val reader = java.io.BufferedReader(java.io.InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return@use
            while (true) {
              val line = reader.readLine() ?: break
              if (line.isEmpty()) break
            }
            val body = if (requestLine.startsWith("HEAD")) "" else "ok"
            val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
            client.getOutputStream().write(resp.toByteArray())
            client.getOutputStream().flush()
          }
        }
      }
    }
    serverThread.start()
    try {
      val liveResult = com.example.service.LocalPortMonitor.probePort(
        com.example.service.MonitoredPortEntry(testPort, "Test HTTP"),
        connectTimeoutMs = 1500,
        readTimeoutMs = 1500
      )
      assertEquals(com.example.service.PortProbeState.HTTP_OK, liveResult.state)
      assertEquals(200, liveResult.httpCode)
      org.junit.Assert.assertTrue(liveResult.detail.contains("Plain HTTP 200"))
    } finally {
      serverSocket.close()
      serverThread.join(1500)
    }

    // 5. Probe now-closed port -> OFFLINE
    val offlineResult = com.example.service.LocalPortMonitor.probePort(
      com.example.service.MonitoredPortEntry(testPort, "Stopped"),
      connectTimeoutMs = 800,
      readTimeoutMs = 800
    )
    assertEquals(com.example.service.PortProbeState.OFFLINE, offlineResult.state)
  }

  @Test
  fun autoRestartErrorLogsAndTokenExtendWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    // 1. Auto-restart command persistence & cooldown logic
    val entry = com.example.service.MonitoredPortEntry(
      port = 3080,
      label = "dsh",
      restartCommand = "cd ~/dsh && npm start",
      autoRestart = true
    )
    com.example.service.LocalPortMonitor.savePorts(context, listOf(entry))
    val reloaded = com.example.service.LocalPortMonitor.loadPorts(context).first()
    assertEquals("cd ~/dsh && npm start", reloaded.restartCommand)
    assertEquals(true, reloaded.autoRestart)

    val now = 1_700_000_000_000L
    org.junit.Assert.assertTrue(com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(reloaded, lastAttemptAtMs = null, nowMs = now))
    org.junit.Assert.assertFalse(com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(reloaded, lastAttemptAtMs = now - 30_000L, nowMs = now))
    org.junit.Assert.assertTrue(com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(reloaded, lastAttemptAtMs = now - 95_000L, nowMs = now))
    org.junit.Assert.assertFalse(
      com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(reloaded.copy(autoRestart = false), lastAttemptAtMs = null, nowMs = now)
    )
    org.junit.Assert.assertFalse(
      com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(reloaded.copy(restartCommand = "  "), lastAttemptAtMs = null, nowMs = now)
    )

    // 2. Service action and deep-link extra constants
    assertEquals("com.example.action.RESTART_MONITORED_PORT", com.example.service.McpServerService.ACTION_RESTART_PORT)
    assertEquals("com.example.action.EXTEND_OAUTH_SESSION", com.example.service.McpServerService.ACTION_EXTEND_OAUTH)
    assertEquals("extra_open_error_logs", com.example.service.McpServerService.EXTRA_OPEN_ERROR_LOGS)

    // 3. Pre-expiry prompt window bounds (min 5m, 25% TTL, max 30m)
    assertEquals(5L * 60_000L, com.example.security.OAuthTokenLifecycleHelper.preExpiryPromptWindowMs(10L * 60_000L))
    assertEquals(15L * 60_000L, com.example.security.OAuthTokenLifecycleHelper.preExpiryPromptWindowMs(60L * 60_000L))
    assertEquals(30L * 60_000L, com.example.security.OAuthTokenLifecycleHelper.preExpiryPromptWindowMs(4L * 60L * 60_000L))

    // 4. One-tap Extend keeps exact same access & refresh token strings while extending expiresAtMs
    val preview = com.example.security.OAuthManager.issueShortLivedSessionForPreview(
      allowRefresh = true,
      remainingSeconds = 120L
    )
    val extended = com.example.security.OAuthManager.extendSessionById(
      sessionId = preview.sessionId,
      extendMinutes = 60L,
      nowMs = System.currentTimeMillis()
    ).getOrThrow()
    assertEquals(preview.accessToken, extended.accessToken)
    assertEquals(preview.refreshToken, extended.refreshToken)
    org.junit.Assert.assertTrue(extended.expiresAtMs - preview.expiresAtMs >= 59L * 60_000L)

    // 5. Health alerts jump directly to filtered error logs
    val alerts = com.example.service.RuntimeHealthEvaluator.evaluateAlerts(
      config = com.example.data.ServerConfig(termuxBridge = com.example.data.TermuxBridgeConfig(enabled = true)),
      stats = com.example.data.ServerRuntimeStats(
        isRunning = true,
        tunnelStatus = com.example.data.TunnelStatus.ERROR,
        tunnelError = "502 Bad Gateway"
      ),
      readiness = com.example.data.DeviceReadiness(batteryOptimizationIgnored = true),
      termuxStatus = com.example.data.TermuxBridgeStatus(isConnected = false),
      telemetryLogs = emptyList(),
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 900L, totalRamMb = 6144L),
      nowMs = now
    )
    org.junit.Assert.assertTrue(
      alerts.first { it.id == com.example.service.RuntimeHealthEvaluator.ALERT_TUNNEL_ERROR }
        .secondaryAction == com.example.service.HealthAlertAction.OpenErrorLogs
    )
    org.junit.Assert.assertTrue(
      alerts.first { it.id == com.example.service.RuntimeHealthEvaluator.ALERT_LOW_RAM }
        .secondaryAction == com.example.service.HealthAlertAction.OpenErrorLogs
    )

    // 6. Global Search includes filtered Error Logs & Extend Expiring Token shortcuts
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val errorMatches = com.example.ui.search.GlobalAppSearchEngine.search("502 error", com.example.ui.search.SearchCategory.ALL, index)
    val extendMatches = com.example.ui.search.GlobalAppSearchEngine.search("extend token", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(errorMatches.any { it.target == com.example.ui.search.SearchActionTarget.OpenErrorLogs })
    org.junit.Assert.assertTrue(extendMatches.any { it.target == com.example.ui.search.SearchActionTarget.ExtendExpiringToken })
  }

  @Test
  fun threeStrikePauseRecoveryHistoryAndShareSummaryWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    val entry = com.example.service.MonitoredPortEntry(
      port = 3080,
      label = "dsh",
      restartCommand = "cd ~/dsh && npm start",
      autoRestart = true
    )
    com.example.service.LocalPortMonitor.savePorts(context, listOf(entry))

    // 1. Fail twice -> not paused yet; fail third time -> auto-paused
    val t0 = 1_700_000_000_000L
    val fail1 = com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "timeout 1", t0)
    assertEquals(1, fail1.consecutiveFailures)
    assertEquals(false, fail1.isPaused)

    val fail2 = com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "timeout 2", t0 + 100_000L)
    assertEquals(2, fail2.consecutiveFailures)
    assertEquals(false, fail2.isPaused)

    val fail3 = com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "timeout 3", t0 + 200_000L)
    assertEquals(3, fail3.consecutiveFailures)
    assertEquals(true, fail3.isPaused)

    org.junit.Assert.assertFalse(
      com.example.service.LocalPortMonitor.shouldAttemptAutoRestart(entry, fail3, t0 + 999_000L)
    )

    // 2. Recovery history persisted and capped
    val history = com.example.service.LocalPortMonitor.loadRecoveryHistory(context)
    assertEquals(3, history.size)
    assertEquals("timeout 3", history.first().detail)

    // 3. Persistent notification status text formats tunnel + port health count + paused suffix
    assertEquals(
      "Tunnel: Live • Ports: 0/1 online • 1 paused",
      com.example.service.LocalPortMonitor.formatNotificationStatusText(
        tunnelStatus = com.example.data.TunnelStatus.CONNECTED,
        totalPorts = 1,
        onlinePorts = 0,
        pausedPorts = 1
      )
    )
    assertEquals(
      "Tunnel: Error • Ports: 2/2 online",
      com.example.service.LocalPortMonitor.formatNotificationStatusText(
        tunnelStatus = com.example.data.TunnelStatus.ERROR,
        totalPorts = 2,
        onlinePorts = 2,
        pausedPorts = 0
      )
    )

    // 4. Shareable recovery summary contains RAM, tunnel, port, paused marker, and restart attempts
    val summary = com.example.service.LocalPortMonitor.buildShareableRecoverySummary(
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 980L, totalRamMb = 6144L),
      tunnelStatus = com.example.data.TunnelStatus.ERROR,
      activeRelayLabel = "Universal HTTPS",
      tunnelError = "502 Bad Gateway",
      ports = listOf(entry),
      probeResults = mapOf(
        3080 to com.example.service.PortProbeResult(entry, com.example.service.PortProbeState.OFFLINE, detail = "Closed")
      ),
      failureStates = com.example.service.LocalPortMonitor.loadFailureStates(context),
      recoveryHistory = history,
      recentLogs = listOf(
        com.example.data.TelemetryEventLog(
          timestampMs = t0 + 210_000L,
          category = com.example.data.TelemetryLogCategory.WARNING_ALERT,
          severity = com.example.data.TelemetryLogSeverity.WARNING,
          title = "Auto-restart paused",
          message = "Port :3080 failed 3 times",
          source = "LocalPortMonitor"
        )
      )
    )
    org.junit.Assert.assertTrue(summary.contains("980 / 6144 MB free"))
    org.junit.Assert.assertTrue(summary.contains("502 Bad Gateway"))
    org.junit.Assert.assertTrue(summary.contains("[PAUSED 3/3]"))
    org.junit.Assert.assertTrue(summary.contains("timeout 3"))

    // 5. Resume and markPortOnline reset failure state cleanly
    com.example.service.LocalPortMonitor.resumeAutoRestart(context, 3080)
    val resumed = com.example.service.LocalPortMonitor.loadFailureStates(context)[3080]!!
    assertEquals(false, resumed.isPaused)
    assertEquals(0, resumed.consecutiveFailures)

    com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "err", t0 + 300_000L)
    com.example.service.LocalPortMonitor.markPortOnline(context, 3080)
    assertEquals(0, com.example.service.LocalPortMonitor.loadFailureStates(context)[3080]!!.consecutiveFailures)

    // 6. Global Search includes Share Crash & Recovery Summary shortcut
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val matches = com.example.ui.search.GlobalAppSearchEngine.search("share recovery summary", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(matches.any { it.target == com.example.ui.search.SearchActionTarget.ShareRecoverySummary })
  }

  @Test
  fun rebootResetPresetsAndRecoveryCheckWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    // 1. Quick preset chips cover dsh (3080), Node (3000), Python (8000), SSH (8022)
    val presets = com.example.service.LocalPortMonitor.SERVICE_PRESETS
    assertEquals(listOf(3080, 3000, 8000, 8022), presets.map { it.port })
    assertEquals(listOf("dsh", "Node", "Python", "SSH"), presets.map { it.shortName })

    // 2. Direct reboot reset clears paused state & persists reboot status
    val entry = com.example.service.MonitoredPortEntry(
      port = 3080,
      label = "dsh",
      restartCommand = "cd ~/dsh && npm start",
      autoRestart = true
    )
    com.example.service.LocalPortMonitor.savePorts(context, listOf(entry))
    val t0 = 1_700_000_000_000L
    com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "fail 1", t0)
    com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "fail 2", t0 + 1_000L)
    val paused = com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "fail 3", t0 + 2_000L)
    org.junit.Assert.assertTrue(paused.isPaused)

    val t1 = t0 + 60_000L
    val resetCount = com.example.service.LocalPortMonitor.resetAllPausedPortsOnReboot(context, t1)
    assertEquals(1, resetCount)
    val afterReset = com.example.service.LocalPortMonitor.loadFailureStates(context)[3080]!!
    assertEquals(false, afterReset.isPaused)
    assertEquals(0, afterReset.consecutiveFailures)
    org.junit.Assert.assertNull(afterReset.lastAttemptAtMs)
    val rebootStatus = com.example.service.LocalPortMonitor.loadRecoveryCheckStatus(context)
    assertEquals(t1, rebootStatus.lastRebootResetAtMs)
    assertEquals(1, rebootStatus.lastRebootResetCount)

    // 3. ServerBootReceiver resets paused ports on ACTION_BOOT_COMPLETED even when auto-start is off
    com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "f1", t1 + 1_000L)
    com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "f2", t1 + 2_000L)
    val pausedAgain = com.example.service.LocalPortMonitor.recordRestartOutcome(context, entry, false, false, "f3", t1 + 3_000L)
    org.junit.Assert.assertTrue(pausedAgain.isPaused)
    com.example.service.ServerBootReceiver().onReceive(
      context,
      android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED)
    )
    val afterBootBroadcast = com.example.service.LocalPortMonitor.loadFailureStates(context)[3080]!!
    assertEquals(false, afterBootBroadcast.isPaused)
    assertEquals(0, afterBootBroadcast.consecutiveFailures)

    // 4. Network recovery check status persists and appears in shareable recovery summary
    val t2 = t1 + 120_000L
    com.example.service.LocalPortMonitor.recordNetworkRecoveryCheck(context, "1/1 online", t2)
    val fullStatus = com.example.service.LocalPortMonitor.loadRecoveryCheckStatus(context)
    assertEquals(t2, fullStatus.lastNetworkCheckAtMs)
    assertEquals("1/1 online", fullStatus.lastNetworkCheckSummary)

    val summary = com.example.service.LocalPortMonitor.buildShareableRecoverySummary(
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2048L, totalRamMb = 6144L),
      tunnelStatus = com.example.data.TunnelStatus.CONNECTED,
      activeRelayLabel = "Universal HTTPS",
      tunnelError = null,
      ports = listOf(entry),
      probeResults = emptyMap(),
      failureStates = com.example.service.LocalPortMonitor.loadFailureStates(context),
      recoveryHistory = emptyList(),
      recentLogs = emptyList(),
      checkStatus = fullStatus
    )
    org.junit.Assert.assertTrue(summary.contains("Last Reboot Reset:"))
    org.junit.Assert.assertTrue(summary.contains("Last Network Check:"))
    org.junit.Assert.assertTrue(summary.contains("1/1 online"))

    // 5. Recovery check action constant and Global Search shortcut
    assertEquals("com.example.action.RUN_RECOVERY_CHECK", com.example.service.McpServerService.ACTION_RUN_RECOVERY_CHECK)
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val matches = com.example.ui.search.GlobalAppSearchEngine.search("recovery check", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(matches.any { it.target == com.example.ui.search.SearchActionTarget.RunRecoveryCheck })
  }

  @Test
  fun failoverCooldownAndSafePortJsonWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("tunnel_failover_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    // 1. Reliable relay failover rotation (avoids Serveo unless all 3 reliable relays fail)
    assertEquals(
      "https://localhost.run",
      com.example.service.TunnelFailoverController.nextBackupRelay("https://a.pinggy.io")
    )
    assertEquals(
      "https://free.pinggy.io",
      com.example.service.TunnelFailoverController.nextBackupRelay("https://localhost.run")
    )
    assertEquals(
      "https://a.pinggy.io",
      com.example.service.TunnelFailoverController.nextBackupRelay("https://free.pinggy.io")
    )
    assertEquals(
      "https://serveo.net",
      com.example.service.TunnelFailoverController.nextBackupRelay(
        currentRelayHost = "https://free.pinggy.io",
        failedRelaysInCycle = setOf("https://a.pinggy.io", "https://localhost.run")
      )
    )
    assertEquals(
      "https://a.pinggy.io",
      com.example.service.TunnelFailoverController.nextBackupRelay("https://serveo.net")
    )

    // 2. Auto-switch triggers strictly on the 3rd consecutive drop, resets on switch or connect
    assertEquals(false, com.example.service.TunnelFailoverController.recordDrop(context))
    assertEquals(false, com.example.service.TunnelFailoverController.recordDrop(context))
    assertEquals(true, com.example.service.TunnelFailoverController.recordDrop(context))
    val t0 = 1_700_000_000_000L
    val switched = com.example.service.TunnelFailoverController.recordSwitch(
      context = context,
      fromRelay = "https://a.pinggy.io",
      toRelay = "https://localhost.run",
      reason = "3 drops",
      nowMs = t0
    )
    assertEquals(0, switched.consecutiveDrops)
    assertEquals(1, switched.totalSwitches)
    assertEquals("Pinggy Primary (443)", switched.fromRelay)
    assertEquals("localhost.run SSH (22)", switched.toRelay)

    com.example.service.TunnelFailoverController.recordDrop(context)
    com.example.service.TunnelFailoverController.recordConnected(context)
    assertEquals(0, com.example.service.TunnelFailoverController.loadState(context).consecutiveDrops)

    // 3. Grouped alert 5-minute cooldown prevents notification spam
    org.junit.Assert.assertTrue(com.example.service.TunnelFailoverController.shouldSendAlertNow(context, t0))
    com.example.service.TunnelFailoverController.markAlertSent(context, t0)
    org.junit.Assert.assertFalse(com.example.service.TunnelFailoverController.shouldSendAlertNow(context, t0 + 60_000L))
    org.junit.Assert.assertTrue(
      com.example.service.TunnelFailoverController.remainingAlertCooldownSeconds(t0, t0 + 60_000L) in 239L..241L
    )
    org.junit.Assert.assertTrue(
      com.example.service.TunnelFailoverController.shouldSendAlertNow(
        context,
        t0 + com.example.service.TunnelFailoverController.ALERT_COOLDOWN_MS
      )
    )
    val (groupedTitle, groupedBody) = com.example.service.TunnelFailoverController.formatGroupedAlertSummary(
      offlinePorts = listOf(
        com.example.service.MonitoredPortEntry(port = 3080, label = "dsh"),
        com.example.service.MonitoredPortEntry(port = 8000, label = "Python")
      ),
      tunnelDropped = true,
      activeRelayLabel = "localhost.run SSH (22)"
    )
    org.junit.Assert.assertTrue(groupedTitle.contains("Tunnel") && groupedTitle.contains("2 port"))
    org.junit.Assert.assertTrue(groupedBody.contains(":3080") && groupedBody.contains(":8000"))

    // 4. Safe JSON export strips restart commands and forces autoRestart = false
    val exported = com.example.service.LocalPortMonitor.exportPortsJsonSafe(
      listOf(
        com.example.service.MonitoredPortEntry(
          port = 3080,
          label = "dsh",
          restartCommand = "cd ~/dsh && npm start",
          autoRestart = true
        )
      )
    )
    org.junit.Assert.assertFalse(exported.contains("npm start"))
    org.junit.Assert.assertTrue(exported.contains("\"restartCommandsIncluded\": false"))
    org.junit.Assert.assertTrue(exported.contains("\"autoRestart\": false"))

    // 5. Safe JSON import disables autoRestart and strips restartCommand even if present
    val maliciousJson = """
      {
        "ports": [
          { "port": 3080, "label": "dsh", "autoRestart": true, "restartCommand": "rm -rf /" },
          { "port": 3080, "label": "dup" },
          { "port": 99999, "label": "invalid" },
          { "port": 8022, "label": "SSH", "autoRestart": false, "restartCommand": "sshd" }
        ]
      }
    """.trimIndent()
    val imported = com.example.service.LocalPortMonitor.importPortsJsonSafe(maliciousJson).getOrThrow()
    assertEquals(2, imported.ports.size)
    assertEquals(2, imported.skippedCount)
    assertEquals(2, imported.disabledAutoRestartCount)
    org.junit.Assert.assertTrue(imported.ports.all { !it.autoRestart && it.restartCommand.isEmpty() })
    org.junit.Assert.assertTrue(com.example.service.LocalPortMonitor.importPortsJsonSafe("not json").isFailure)

    // 6. Shareable recovery summary includes relay failover stats
    val summary = com.example.service.LocalPortMonitor.buildShareableRecoverySummary(
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 1800L, totalRamMb = 6144L),
      tunnelStatus = com.example.data.TunnelStatus.CONNECTED,
      activeRelayLabel = "localhost.run SSH (22)",
      tunnelError = null,
      ports = imported.ports,
      probeResults = emptyMap(),
      failureStates = emptyMap(),
      recoveryHistory = emptyList(),
      recentLogs = emptyList(),
      failoverState = switched
    )
    org.junit.Assert.assertTrue(summary.contains("Relay Failover:"))
    org.junit.Assert.assertTrue(summary.contains("switches=1"))

    // 7. Service action constant and Global Search shortcuts
    assertEquals(
      "com.example.action.SWITCH_BACKUP_RELAY",
      com.example.service.McpServerService.ACTION_SWITCH_BACKUP_RELAY
    )
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val backupMatches = com.example.ui.search.GlobalAppSearchEngine.search("backup relay", com.example.ui.search.SearchCategory.ALL, index)
    val exportMatches = com.example.ui.search.GlobalAppSearchEngine.search("export ports json", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(backupMatches.any { it.target == com.example.ui.search.SearchActionTarget.SwitchBackupRelay })
    org.junit.Assert.assertTrue(exportMatches.any { it.target == com.example.ui.search.SearchActionTarget.ExportPortsJson })
  }

  @Test
  fun smartFailoverPortUptimeAndMergeImportWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("tunnel_failover_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    val t0 = 1_700_000_000_000L

    // 1. Stay on working backup relay & avoid Serveo until all 3 reliable relays fail
    val s1 = com.example.service.TunnelFailoverController.recordSwitch(
      context, "https://a.pinggy.io", "https://localhost.run", "drop 1", t0
    )
    assertEquals("https://localhost.run", s1.activeBackupRelay)
    org.junit.Assert.assertFalse(s1.isUsingServeoFallback)
    com.example.service.TunnelFailoverController.recordConnected(context, "https://localhost.run")
    val afterConnect = com.example.service.TunnelFailoverController.loadState(context)
    assertEquals("https://localhost.run", afterConnect.activeBackupRelay)
    assertEquals(0, afterConnect.failedRelaysInCycle.size)

    // Fail all 3 reliable relays -> Serveo becomes last resort
    com.example.service.TunnelFailoverController.recordSwitch(
      context, "https://a.pinggy.io", "https://localhost.run", "drop", t0 + 1_000L
    )
    com.example.service.TunnelFailoverController.recordSwitch(
      context, "https://localhost.run", "https://free.pinggy.io", "drop", t0 + 2_000L
    )
    val stateBeforeServeo = com.example.service.TunnelFailoverController.loadState(context)
    assertEquals(
      "https://serveo.net",
      com.example.service.TunnelFailoverController.nextBackupRelay(
        currentRelayHost = "https://free.pinggy.io",
        failedRelaysInCycle = stateBeforeServeo.failedRelaysInCycle
      )
    )
    val serveoState = com.example.service.TunnelFailoverController.recordSwitch(
      context, "https://free.pinggy.io", "https://serveo.net", "all primary failed", t0 + 3_000L
    )
    org.junit.Assert.assertTrue(serveoState.isUsingServeoFallback)

    // 2. Per-port uptime % and last-seen online persistence
    val dsh = com.example.service.MonitoredPortEntry(port = 3080, label = "dsh", restartCommand = "npm start", autoRestart = true)
    com.example.service.LocalPortMonitor.recordProbeStats(
      context,
      listOf(com.example.service.PortProbeResult(dsh, com.example.service.PortProbeState.HTTP_OK, httpCode = 200)),
      nowMs = t0
    )
    com.example.service.LocalPortMonitor.recordProbeStats(
      context,
      listOf(com.example.service.PortProbeResult(dsh, com.example.service.PortProbeState.OFFLINE)),
      nowMs = t0 + 60_000L
    )
    val up = com.example.service.LocalPortMonitor.loadUptimeStats(context)[3080]!!
    assertEquals(2, up.totalProbes)
    assertEquals(1, up.onlineProbes)
    assertEquals(50, up.uptimePercent)
    assertEquals(t0, up.lastOnlineAtMs)

    val summary = com.example.service.LocalPortMonitor.buildShareableRecoverySummary(
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2000L, totalRamMb = 6144L),
      tunnelStatus = com.example.data.TunnelStatus.CONNECTED,
      activeRelayLabel = "localhost.run SSH (22)",
      tunnelError = null,
      ports = listOf(dsh),
      probeResults = emptyMap(),
      failureStates = emptyMap(),
      recoveryHistory = emptyList(),
      recentLogs = emptyList(),
      uptimeStats = mapOf(3080 to up)
    )
    org.junit.Assert.assertTrue(summary.contains("uptime 50% (1/2)"))
    org.junit.Assert.assertTrue(summary.contains("last seen"))

    // 3. Merge import preserves existing port settings while keeping newly imported ports safe
    val (merged, addedCount) = com.example.service.LocalPortMonitor.mergeImportedPorts(
      existing = listOf(dsh),
      imported = listOf(
        com.example.service.MonitoredPortEntry(port = 3080, label = "overwrite attempt"),
        com.example.service.MonitoredPortEntry(port = 8022, label = "SSH", restartCommand = "sshd", autoRestart = true)
      )
    )
    assertEquals(1, addedCount)
    assertEquals(2, merged.size)
    assertEquals(true, merged.first { it.port == 3080 }.autoRestart)
    assertEquals("npm start", merged.first { it.port == 3080 }.restartCommand)
    assertEquals(false, merged.first { it.port == 8022 }.autoRestart)
    assertEquals("", merged.first { it.port == 8022 }.restartCommand)

    // 4. Global Search includes Import Monitored Ports JSON shortcut
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val importMatches = com.example.ui.search.GlobalAppSearchEngine.search("import ports json", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(importMatches.any { it.target == com.example.ui.search.SearchActionTarget.ImportPortsJson })
  }

  @Test
  fun snoozeAlertsResetStatsAndReturnPrimaryWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("tunnel_failover_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    val t0 = 1_700_000_000_000L

    // 1. 1-hour alert snooze suppresses background alerts, reports remaining seconds, expires, and clears
    org.junit.Assert.assertTrue(com.example.service.TunnelFailoverController.shouldSendAlertNow(context, t0))
    val untilMs = com.example.service.TunnelFailoverController.snoozeAlertsFor(context, nowMs = t0)
    assertEquals(t0 + com.example.service.TunnelFailoverController.DEFAULT_SNOOZE_MS, untilMs)
    org.junit.Assert.assertTrue(com.example.service.TunnelFailoverController.isAlertsSnoozed(context, t0 + 10_000L))
    org.junit.Assert.assertFalse(com.example.service.TunnelFailoverController.shouldSendAlertNow(context, t0 + 10_000L))
    assertEquals(
      3590L,
      com.example.service.TunnelFailoverController.remainingSnoozeSeconds(untilMs, t0 + 10_000L)
    )
    org.junit.Assert.assertFalse(
      com.example.service.TunnelFailoverController.isAlertsSnoozed(
        context,
        t0 + com.example.service.TunnelFailoverController.DEFAULT_SNOOZE_MS + 1L
      )
    )
    org.junit.Assert.assertTrue(
      com.example.service.TunnelFailoverController.shouldSendAlertNow(
        context,
        t0 + com.example.service.TunnelFailoverController.DEFAULT_SNOOZE_MS + 1L
      )
    )
    com.example.service.TunnelFailoverController.clearAlertSnooze(context)
    org.junit.Assert.assertFalse(com.example.service.TunnelFailoverController.isAlertsSnoozed(context, t0))
    org.junit.Assert.assertTrue(com.example.service.TunnelFailoverController.shouldSendAlertNow(context, t0))

    // 2. clearUptimeStats removes recorded port uptime metrics
    val dsh = com.example.service.MonitoredPortEntry(port = 3080, label = "dsh")
    com.example.service.LocalPortMonitor.recordProbeStats(
      context,
      listOf(com.example.service.PortProbeResult(dsh, com.example.service.PortProbeState.HTTP_OK, httpCode = 200)),
      nowMs = t0
    )
    org.junit.Assert.assertTrue(com.example.service.LocalPortMonitor.loadUptimeStats(context).containsKey(3080))
    com.example.service.LocalPortMonitor.clearUptimeStats(context)
    org.junit.Assert.assertTrue(com.example.service.LocalPortMonitor.loadUptimeStats(context).isEmpty())

    // 3. resetToPrimaryRelay resets backup pin, drops, and cycle while incrementing totalSwitches
    com.example.service.TunnelFailoverController.recordSwitch(
      context, "https://a.pinggy.io", "https://localhost.run", "drop", t0
    )
    com.example.service.TunnelFailoverController.recordDrop(context)
    val back = com.example.service.TunnelFailoverController.resetToPrimaryRelay(
      context, "https://localhost.run", nowMs = t0 + 5_000L
    )
    assertEquals("https://a.pinggy.io", back.activeBackupRelay)
    assertEquals(0, back.consecutiveDrops)
    assertEquals(0, back.failedRelaysInCycle.size)
    assertEquals(2, back.totalSwitches)
    assertEquals("Pinggy Primary (443)", back.toRelay)

    // 4. Service action constant & Global Search shortcuts
    assertEquals(
      "com.example.action.RETURN_PRIMARY_RELAY",
      com.example.service.McpServerService.ACTION_RETURN_PRIMARY_RELAY
    )
    val index = com.example.ui.search.GlobalAppSearchEngine.buildIndex(com.example.ui.search.GlobalSearchSnapshot())
    val snoozeMatches = com.example.ui.search.GlobalAppSearchEngine.search("mute alerts", com.example.ui.search.SearchCategory.ALL, index)
    val primaryMatches = com.example.ui.search.GlobalAppSearchEngine.search("return primary relay", com.example.ui.search.SearchCategory.ALL, index)
    org.junit.Assert.assertTrue(snoozeMatches.any { it.target == com.example.ui.search.SearchActionTarget.SnoozeAlertsOneHour })
    org.junit.Assert.assertTrue(primaryMatches.any { it.target == com.example.ui.search.SearchActionTarget.ReturnPrimaryRelay })
  }

  @Test
  fun portNotesHealthPathReorderAndIntervalWork() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    // 1. normalizeHealthPath sanitizes safely and rejects SSRF/scheme/host tricks
    assertEquals("", com.example.service.LocalPortMonitor.normalizeHealthPath("   "))
    assertEquals("/health", com.example.service.LocalPortMonitor.normalizeHealthPath("health"))
    assertEquals("/api/status", com.example.service.LocalPortMonitor.normalizeHealthPath("/api/status"))
    assertEquals("", com.example.service.LocalPortMonitor.normalizeHealthPath("http://evil.com/x"))
    assertEquals("", com.example.service.LocalPortMonitor.normalizeHealthPath("//evil.com/x"))
    assertEquals("", com.example.service.LocalPortMonitor.normalizeHealthPath("/a@b"))
    assertEquals("", com.example.service.LocalPortMonitor.normalizeHealthPath("/a\\b"))

    // 2. Background check interval persists valid options and rejects unknown values
    assertEquals(45_000L, com.example.service.LocalPortMonitor.loadMonitorIntervalMs(context))
    assertEquals(120_000L, com.example.service.LocalPortMonitor.saveMonitorIntervalMs(context, 120_000L))
    assertEquals(120_000L, com.example.service.LocalPortMonitor.loadMonitorIntervalMs(context))
    assertEquals("2m", com.example.service.LocalPortMonitor.formatIntervalLabel(120_000L))
    assertEquals(45_000L, com.example.service.LocalPortMonitor.saveMonitorIntervalMs(context, 999L))

    // 3. Reordering moves entries accurately and ignores out-of-bounds moves
    val p1 = com.example.service.MonitoredPortEntry(
      port = 3080,
      label = "dsh",
      healthPath = "/health",
      notes = "Start in Termux",
      restartCommand = "npm start",
      autoRestart = true
    )
    val p2 = com.example.service.MonitoredPortEntry(port = 8000, label = "Python")
    val p3 = com.example.service.MonitoredPortEntry(port = 8022, label = "SSH")
    val moved = com.example.service.LocalPortMonitor.movePort(listOf(p1, p2, p3), 2, 0)
    assertEquals(listOf(8022, 3080, 8000), moved.map { it.port })
    assertEquals(listOf(3080, 8000, 8022), com.example.service.LocalPortMonitor.movePort(listOf(p1, p2, p3), -1, 1).map { it.port })

    // 4. Persistence and safe JSON export/import keep healthPath & notes while stripping restartCommand
    com.example.service.LocalPortMonitor.savePorts(context, listOf(p1, p2))
    val loaded = com.example.service.LocalPortMonitor.loadPorts(context)
    assertEquals("/health", loaded.first { it.port == 3080 }.healthPath)
    assertEquals("Start in Termux", loaded.first { it.port == 3080 }.notes)

    val exported = com.example.service.LocalPortMonitor.exportPortsJsonSafe(listOf(p1))
    org.junit.Assert.assertTrue(exported.contains("/health"))
    org.junit.Assert.assertTrue(exported.contains("Start in Termux"))
    org.junit.Assert.assertFalse(exported.contains("npm start"))

    val imported = com.example.service.LocalPortMonitor.importPortsJsonSafe(exported).getOrThrow()
    assertEquals("/health", imported.ports.first().healthPath)
    assertEquals("Start in Termux", imported.ports.first().notes)
    assertEquals("", imported.ports.first().restartCommand)
    assertEquals(false, imported.ports.first().autoRestart)

    // 5. Shareable summary includes health path and notes
    val summary = com.example.service.LocalPortMonitor.buildShareableRecoverySummary(
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2000L, totalRamMb = 6144L),
      tunnelStatus = com.example.data.TunnelStatus.CONNECTED,
      activeRelayLabel = "Pinggy Primary",
      tunnelError = null,
      ports = listOf(p1),
      probeResults = emptyMap(),
      failureStates = emptyMap(),
      recoveryHistory = emptyList(),
      recentLogs = emptyList()
    )
    org.junit.Assert.assertTrue(summary.contains(":3080 /health"))
    org.junit.Assert.assertTrue(summary.contains("Start in Termux"))

    // 6. AppStateRegistry live monitored ports summary updates cleanly
    val live = com.example.data.MonitoredPortsLiveSummary(
      totalPorts = 3,
      onlinePorts = 2,
      offlinePorts = 1,
      pausedPorts = 1,
      intervalMs = 30_000L,
      lastCheckedAtMs = 1_700_000_000_000L
    )
    com.example.data.AppStateRegistry.updateMonitoredPortsSummary(live)
    assertEquals(live, com.example.data.AppStateRegistry.monitoredPortsSummary.value)
  }

  @Test
  fun importantSettingsAndFunctionsStartAutomatically() = kotlinx.coroutines.runBlocking {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    // 1. Default ServerConfig enables core reliability, tunnel, monitoring, and automation features
    val defaultCfg = com.example.data.ServerConfig()
    org.junit.Assert.assertTrue(defaultCfg.continuousServerEnabled)
    org.junit.Assert.assertTrue(defaultCfg.startOnBootEnabled)
    org.junit.Assert.assertTrue(defaultCfg.continuousAccessibilityEnabled)
    org.junit.Assert.assertTrue(defaultCfg.lockServerUrl)
    org.junit.Assert.assertTrue(defaultCfg.autoStartTunnelOnLaunch)
    org.junit.Assert.assertTrue(defaultCfg.autoCheckUpdatesOnLaunch)
    org.junit.Assert.assertFalse(defaultCfg.autoTurboOnHighWsPing)
    assertEquals(4000L, defaultCfg.wsPingWarningThresholdMs)
    assertEquals(3080, defaultCfg.port)
    org.junit.Assert.assertTrue(defaultCfg.autoReconnectOnWsDrop)
    org.junit.Assert.assertTrue(defaultCfg.autoRetryFailedMacrosOnLatencySpike)
    org.junit.Assert.assertTrue(defaultCfg.oauthSecurity.autoRotateExpiringTokens)
    org.junit.Assert.assertTrue(defaultCfg.termuxBridge.enabled)

    // Safe operational boundaries remain intact
    org.junit.Assert.assertFalse(defaultCfg.readOnlyMode)
    org.junit.Assert.assertFalse(defaultCfg.oauthSecurity.rotateRefreshTokens)

    // 2. Monitors and auto-sync engines default to enabled out of the box
    org.junit.Assert.assertTrue(com.example.mcp.TunnelProbeState().autoMonitorEnabled)
    org.junit.Assert.assertTrue(com.example.mcp.WebSocketPingState().monitoringEnabled)
    org.junit.Assert.assertTrue(com.example.mcp.WebSocketPingState().autoReconnectEnabled)
    org.junit.Assert.assertTrue(com.example.data.TermuxBridgeStatus().autoMonitorEnabled)
    org.junit.Assert.assertTrue(com.example.update.LiveHotSyncSnapshot().autoSyncEnabled)

    // 3. SettingsRepository resolves important automation flags to true when DataStore keys are unset
    val repoConfig = com.example.data.SettingsRepository(context).configFlow.first()
    org.junit.Assert.assertTrue(repoConfig.continuousServerEnabled)
    org.junit.Assert.assertTrue(repoConfig.startOnBootEnabled)
    org.junit.Assert.assertTrue(repoConfig.continuousAccessibilityEnabled)
    org.junit.Assert.assertTrue(repoConfig.autoStartTunnelOnLaunch)
    org.junit.Assert.assertTrue(repoConfig.autoCheckUpdatesOnLaunch)
    org.junit.Assert.assertFalse(repoConfig.autoTurboOnHighWsPing)
    assertEquals(4000L, repoConfig.wsPingWarningThresholdMs)
    org.junit.Assert.assertTrue(repoConfig.termuxBridge.enabled)

    // 4. Fresh ServerPersistenceHelper allows auto-start on boot & keep-alive while respecting explicit stop
    context.getSharedPreferences("remote_mcp_boot_persistence", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()
    org.junit.Assert.assertFalse(com.example.service.ServerPersistenceHelper.wasExplicitlyStoppedByUser(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.isContinuousEnabled(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.isStartOnBootEnabled(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.isContinuousAccessibilityEnabled(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.shouldAutoStartOnBoot(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.shouldKeepAlive(context))

    // Explicit Stop prevents unwanted auto-resume/boot until resumed or rebooted
    com.example.service.ServerPersistenceHelper.markExplicitUserStop(context, true)
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.wasExplicitlyStoppedByUser(context))
    org.junit.Assert.assertFalse(com.example.service.ServerPersistenceHelper.shouldAutoStartOnBoot(context))
    org.junit.Assert.assertFalse(com.example.service.ServerPersistenceHelper.shouldKeepAlive(context))

    // Reboot resets explicit stop so boot recovery runs automatically again
    com.example.service.ServerPersistenceHelper.recordBootStart(context)
    org.junit.Assert.assertFalse(com.example.service.ServerPersistenceHelper.wasExplicitlyStoppedByUser(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.shouldAutoStartOnBoot(context))
    org.junit.Assert.assertTrue(com.example.service.ServerPersistenceHelper.shouldKeepAlive(context))
  }

  @Test
  fun spatial3DEmojisAndImagesRenderAndInteract() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    // 1. All 5 pre-bundled 3D rendered artwork drawables resolve validly
    val expectedResIds = listOf(
      R.drawable.img_hero_3d_core,
      R.drawable.img_3d_emoji_robot,
      R.drawable.img_3d_media_shield,
      R.drawable.img_3d_network_relay,
      R.drawable.img_3d_emoji_squad
    )
    expectedResIds.forEach { resId ->
      org.junit.Assert.assertNotNull(
        "Expected 3D drawable $resId to load",
        androidx.core.content.ContextCompat.getDrawable(context, resId)
      )
    }

    assertEquals(8, com.example.ui.components.Spatial3DShowcaseCatalog.emojis.size)
    assertEquals(5, com.example.ui.components.Spatial3DShowcaseCatalog.artworks.size)

    var clickedEmojiId = ""
    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        androidx.compose.foundation.layout.Column(
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          com.example.ui.components.Hero3DMotionShowcaseCard(
            isServerLive = true,
            onOpenPlaybook = {},
            onOpenVisualizer = {},
            onOpenUpdates = {}
          )
          com.example.ui.components.Emoji3DReactionDock(
            onEmojiSelected = { clickedEmojiId = it.id }
          )
          com.example.ui.components.Spatial3DImageGalleryCard()
        }
      }
    }

    composeTestRule.onNodeWithTag("hero_3d_motion_showcase_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("showcase_3d_squad_orb").assertIsDisplayed()
    composeTestRule.onNodeWithTag("emoji_3d_reaction_dock").assertIsDisplayed()
    composeTestRule.onNodeWithTag("spatial_3d_image_gallery_card").assertIsDisplayed()

    // Tapping a 3D emoji figurine updates selected badge and notifies callback
    composeTestRule.onNodeWithTag("emoji_3d_dock_rocket").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertEquals("rocket", clickedEmojiId)
    composeTestRule.onNodeWithText("Hot-Sync Ready").assertIsDisplayed()

    // Selecting a 3D artwork orb updates the stage caption and tapping stage opens lightbox
    composeTestRule.onNodeWithTag("gallery_3d_thumb_network_relay").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("3D Quantum Relay").assertIsDisplayed()

    composeTestRule.onNodeWithTag("gallery_3d_active_frame").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("spatial_3d_gallery_lightbox").assertIsDisplayed()
    composeTestRule.onNodeWithTag("spatial_3d_gallery_lightbox_close").performClick()
    composeTestRule.waitForIdle()
  }

  @Test
  fun dashboardPortRowsReorderViaUpDownAndDragHandles() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    context.getSharedPreferences("local_port_monitor_prefs", android.content.Context.MODE_PRIVATE)
      .edit().clear().commit()

    val p1 = com.example.service.MonitoredPortEntry(port = 3080, label = "dsh", healthPath = "/health")
    val p2 = com.example.service.MonitoredPortEntry(port = 8000, label = "Python")
    val p3 = com.example.service.MonitoredPortEntry(port = 8022, label = "SSH")
    com.example.service.LocalPortMonitor.savePorts(context, listOf(p1, p2, p3))

    val initialRevision = com.example.data.AppStateRegistry.monitoredPortsRevision.value
    var checklistOpened = false

    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        com.example.ui.components.DashboardMonitoredPortsCard(
          monitoredPortsSummary = com.example.data.MonitoredPortsLiveSummary(
            totalPorts = 3,
            onlinePorts = 2,
            offlinePorts = 1,
            lastCheckedAtMs = 1_700_000_000_000L
          ),
          onOpenSurvivalChecklist = { checklistOpened = true }
        )
      }
    }

    composeTestRule.onNodeWithTag("dashboard_ports_priority_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dashboard_port_row_3080").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dashboard_port_row_8000").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dashboard_port_row_8022").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dashboard_port_drag_handle_3080").assertIsDisplayed()

    // 1. Tap Down handle on first row (3080) -> moves to index 1
    composeTestRule.onNodeWithTag("dashboard_port_move_down_3080").performClick()
    composeTestRule.waitForIdle()
    assertEquals(
      listOf(8000, 3080, 8022),
      com.example.service.LocalPortMonitor.loadPorts(context).map { it.port }
    )

    // 2. Tap Up handle on last row (8022) -> moves to index 1
    composeTestRule.onNodeWithTag("dashboard_port_move_up_8022").performClick()
    composeTestRule.waitForIdle()
    assertEquals(
      listOf(8000, 8022, 3080),
      com.example.service.LocalPortMonitor.loadPorts(context).map { it.port }
    )

    // 3. Drag top port (8000) downward via its drag handle past midpoint -> moves to index 1
    composeTestRule.onNodeWithTag("dashboard_port_drag_handle_8000").performTouchInput {
      down(center)
      moveBy(Offset(0f, 160f))
      up()
    }
    composeTestRule.waitForIdle()
    assertEquals(
      listOf(8022, 8000, 3080),
      com.example.service.LocalPortMonitor.loadPorts(context).map { it.port }
    )
    org.junit.Assert.assertTrue(
      com.example.data.AppStateRegistry.monitoredPortsRevision.value >= initialRevision + 3
    )

    // 4. Header pill still opens Survival Checklist dialog
    composeTestRule.onNodeWithTag("dashboard_live_ports_pill").performClick()
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(checklistOpened)
  }

  @Test
  fun `verify DownloadsBridgeHelper listBridgeFiles and scanDeviceDownloads satisfy strict weak ordering across edge files`() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    val bridgeDir = com.example.mcp.DownloadsBridgeHelper.getSharedBridgeDir(context)
    bridgeDir.listFiles()?.forEach { it.deleteRecursively() }

    val apkOlder = java.io.File(bridgeDir, "alpha-1.0.apk").apply {
      writeBytes(byteArrayOf(1, 2, 3))
      setLastModified(1_700_000_000_000L)
    }
    val apkSameTsUpper = java.io.File(bridgeDir, "Beta-2.0.apk").apply {
      writeBytes(byteArrayOf(4, 5))
      setLastModified(1_700_000_500_000L)
    }
    val apkSameTsLower = java.io.File(bridgeDir, "beta-2.0.apk").apply {
      writeBytes(byteArrayOf(6, 7))
      setLastModified(1_700_000_500_000L)
    }
    val dotfile = java.io.File(bridgeDir, ".mcp_env").apply {
      writeText("TOKEN=1")
      setLastModified(1_700_000_500_000L)
    }
    val zeroByteZeroTs = java.io.File(bridgeDir, "empty.bin").apply {
      createNewFile()
      setLastModified(0L)
    }
    val subdir = java.io.File(bridgeDir, "nested_dir").apply { mkdirs() }

    // Create a broken symlink and a valid symlink when supported by the JVM filesystem
    runCatching {
      val brokenTarget = java.nio.file.Paths.get(bridgeDir.absolutePath, "missing_target.apk")
      val brokenLink = java.nio.file.Paths.get(bridgeDir.absolutePath, "broken_link.apk")
      java.nio.file.Files.createSymbolicLink(brokenLink, brokenTarget)

      val validLink = java.nio.file.Paths.get(bridgeDir.absolutePath, "alias_latest.apk")
      java.nio.file.Files.createSymbolicLink(validLink, apkSameTsUpper.toPath())
    }

    // Mutate timestamps concurrently on a background thread while repeatedly sorting
    val stopMutating = java.util.concurrent.atomic.AtomicBoolean(false)
    val mutator = Thread {
      var tick = 1_700_000_500_001L
      while (!stopMutating.get()) {
        apkOlder.setLastModified(tick++)
        zeroByteZeroTs.setLastModified(if (tick % 2L == 0L) 0L else 1_700_000_100_000L)
        Thread.yield()
      }
    }
    mutator.start()
    try {
      repeat(40) {
        val listed = com.example.mcp.DownloadsBridgeHelper.listBridgeFiles(context)
        org.junit.Assert.assertFalse(listed.any { it.name == subdir.name })
        org.junit.Assert.assertFalse(listed.any { it.name == "broken_link.apk" })
        org.junit.Assert.assertTrue(listed.any { it.name == dotfile.name })
        org.junit.Assert.assertTrue(listed.any { it.name == zeroByteZeroTs.name })
        org.junit.Assert.assertTrue(listed.any { it.name == apkSameTsUpper.name })
        org.junit.Assert.assertTrue(listed.any { it.name == apkSameTsLower.name })
      }
    } finally {
      stopMutating.set(true)
      mutator.join(2_000L)
    }

    // Stop mutator and verify deterministic order on equal timestamps:
    // .mcp_env < Beta-2.0.apk / beta-2.0.apk (normalized case-insensitive tie -> raw uppercase first)
    apkOlder.setLastModified(1_700_000_000_000L)
    zeroByteZeroTs.setLastModified(0L)
    val finalNames = com.example.mcp.DownloadsBridgeHelper.listBridgeFiles(context).map { it.name }
    org.junit.Assert.assertTrue(finalNames.indexOf(".mcp_env") < finalNames.indexOf("Beta-2.0.apk"))
    org.junit.Assert.assertTrue(finalNames.indexOf("alpha-1.0.apk") < finalNames.indexOf("empty.bin"))

    // Verify scanDeviceDownloads handles sentinel negative timestamps & deterministic tie-breaking
    val mounted = listOf(
      com.example.data.MountedPhoneFile(
        uri = "content://downloads/sentinel",
        displayName = "SentinelNeg.apk",
        sizeBytes = 0L,
        addedAtMs = -1L,
        lastModifiedMs = -100L
      )
    )
    val scanned = com.example.mcp.DownloadsBridgeHelper.scanDeviceDownloads(
      context = context,
      mountedFolders = emptyList(),
      mountedFiles = mounted
    )
    org.junit.Assert.assertTrue(scanned.any { it.displayName == "SentinelNeg.apk" })
    org.junit.Assert.assertTrue(scanned.any { it.displayName == ".mcp_env" })

    bridgeDir.listFiles()?.forEach { it.deleteRecursively() }
  }

  @Test
  fun `reliability error sanitization, Keystore secret vault, and 10-drop cap behave deterministically`() {
    val encrypted = com.example.security.EncryptedTokenVault.encryptSecretIfNeeded("ngrok_secret_token_987654")
    org.junit.Assert.assertTrue(encrypted.startsWith("enc:"))
    org.junit.Assert.assertFalse(encrypted.contains("ngrok_secret_token_987654"))
    assertEquals(
      "ngrok_secret_token_987654",
      com.example.security.EncryptedTokenVault.decryptSecretOrPlaintext(encrypted)
    )
    assertEquals("••••7654", com.example.data.ReliabilitySanitizer.maskSecret("ngrok_secret_token_987654"))

    val dirtyStack = """
      java.net.BindException: Address already in use
      	at java.net.PlainSocketImpl.socketBind(Native Method)
      	at com.example.mcp.McpHttpServer.start(McpHttpServer.kt:42)
    """.trimIndent()
    assertEquals(
      "Port 3080 is already used by another process.",
      com.example.data.ReliabilitySanitizer.sanitizeUiMessage(dirtyStack, port = 3080)
    )
    org.junit.Assert.assertTrue(
      com.example.data.AppErrorCode.ACCESSIBILITY_DISABLED.formatMessage()
        .contains("Settings → Accessibility → Remote MCP")
    )
    org.junit.Assert.assertTrue(
      com.example.data.AppErrorCode.TUNNEL_DOMAIN_CHANGED.formatMessage()
        .contains("reserved domain")
    )

    com.example.data.AppStateRegistry.clearDropIncidents()
    repeat(14) { idx ->
      com.example.data.AppStateRegistry.recordDropIncident(
        com.example.data.DropIncidentRecord(
          source = "TestSource",
          errorCode = com.example.data.AppErrorCode.TUNNEL_DOWN,
          cause = "Drop #$idx token=super_secret_value_123",
          endpoint = "https://mcp.example.com/mcp?token=abc999xyz"
        )
      )
    }
    val drops = com.example.data.AppStateRegistry.dropIncidents.value
    assertEquals(10, drops.size)
    org.junit.Assert.assertTrue(drops.first().endpoint.contains("[REDACTED]"))
  }

  @Test
  fun `ToolExecutionPolicy retries read-only tools 1s 2s 4s and never retries write tools`() = kotlinx.coroutines.runBlocking {
    val recordedDelays = mutableListOf<Long>()
    var readAttempts = 0
    val readSuccess = com.example.mcp.ToolExecutionPolicy.executeWithPolicy(
      isWriteAction = false,
      timeoutMs = 2_000L,
      delayFn = { ms -> recordedDelays.add(ms) }
    ) {
      readAttempts++
      if (readAttempts < 4) {
        com.example.mcp.ToolExecutionResult(false, "Temporary read glitch #$readAttempts")
      } else {
        com.example.mcp.ToolExecutionResult(true, "Read succeeded on attempt 4")
      }
    }
    org.junit.Assert.assertTrue(readSuccess.success)
    assertEquals(4, readAttempts)
    assertEquals(listOf(1_000L, 2_000L, 4_000L), recordedDelays)

    var writeAttempts = 0
    val writeDelays = mutableListOf<Long>()
    val writeFailure = com.example.mcp.ToolExecutionPolicy.executeWithPolicy(
      isWriteAction = true,
      timeoutMs = 2_000L,
      delayFn = { ms -> writeDelays.add(ms) }
    ) {
      writeAttempts++
      com.example.mcp.ToolExecutionResult(false, "Tap dispatch failed")
    }
    org.junit.Assert.assertFalse(writeFailure.success)
    assertEquals(1, writeAttempts)
    assertEquals(emptyList<Long>(), writeDelays)

    val timeoutResult = com.example.mcp.ToolExecutionPolicy.executeWithPolicy(
      isWriteAction = true,
      timeoutMs = 40L,
      captureScreenStateOnTimeout = { "[Screen: com.android.settings | 3 nodes]" }
    ) {
      kotlinx.coroutines.delay(250L)
      com.example.mcp.ToolExecutionResult(true, "Should have timed out")
    }
    org.junit.Assert.assertFalse(timeoutResult.success)
    org.junit.Assert.assertTrue(timeoutResult.text.contains("Request timed out after 10 seconds."))
    org.junit.Assert.assertTrue(timeoutResult.text.contains("com.android.settings"))
  }

  @Test
  fun `verify static domain default provider clipboard auto-fill and token redaction`() {
    val defaultCfg = com.example.data.ServerConfig()
    assertEquals(com.example.data.TunnelMode.NGROK, defaultCfg.tunnelMode)
    org.junit.Assert.assertTrue(defaultCfg.isStaticDomainMode())
    assertEquals(
      listOf(
        com.example.data.TunnelMode.NGROK,
        com.example.data.TunnelMode.CLOUDFLARE,
        com.example.data.TunnelMode.CUSTOM_E2E
      ),
      com.example.data.StaticDomainHelper.PRIMARY_MODES
    )

    // ngrok CLI domain extraction
    val ngrokCmd = com.example.data.StaticDomainHelper.parseClipboardForStaticDomain(
      "ngrok http --url=https://my-phone.ngrok-free.app 3080"
    )
    assertEquals(com.example.data.TunnelMode.NGROK, ngrokCmd.detectedMode)
    assertEquals("https://my-phone.ngrok-free.app", ngrokCmd.detectedUrl)

    // ngrok authtoken extraction
    val ngrokTok = com.example.data.StaticDomainHelper.parseClipboardForStaticDomain(
      "ngrok config add-authtoken 2abcDEF12345678901234567890xyz"
    )
    assertEquals(com.example.data.TunnelMode.NGROK, ngrokTok.detectedMode)
    assertEquals("2abcDEF12345678901234567890xyz", ngrokTok.detectedToken)

    // Cloudflare tunnel token extraction
    val cfTok = com.example.data.StaticDomainHelper.parseClipboardForStaticDomain(
      "cloudflared tunnel run --token eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123"
    )
    assertEquals(com.example.data.TunnelMode.CLOUDFLARE, cfTok.detectedMode)
    assertEquals("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123", cfTok.detectedToken)

    // Tailscale Funnel URL detection (strips /mcp)
    val tsUrl = com.example.data.StaticDomainHelper.parseClipboardForStaticDomain(
      "https://pixel-9.tail1234.ts.net/mcp"
    )
    assertEquals(com.example.data.TunnelMode.CUSTOM_E2E, tsUrl.detectedMode)
    assertEquals("https://pixel-9.tail1234.ts.net", tsUrl.detectedUrl)

    // Temp rotating domains must be rejected
    val tempParse = com.example.data.StaticDomainHelper.parseClipboardForStaticDomain(
      "https://random-abc.loca.lt"
    )
    org.junit.Assert.assertNull(tempParse.detectedUrl)
    org.junit.Assert.assertNotNull(tempParse.rejectedTempDomain)
    org.junit.Assert.assertNotNull(
      com.example.data.StaticDomainHelper.validateStaticDomain("https://xyz.trycloudflare.com")
    )
    org.junit.Assert.assertNull(
      com.example.data.StaticDomainHelper.validateStaticDomain("https://my-phone.ngrok-free.app")
    )

    // ErrorReportBuilder must redact tunnelAuthToken
    val secretToken = "ngrok_super_secret_token_987654321"
    com.example.data.AppStateRegistry.updateConfig(
      com.example.data.ServerConfig(tunnelAuthToken = secretToken)
    )
    val report = com.example.ui.components.ErrorReportBuilder.buildReport(
      context = null,
      title = "Tunnel Test",
      message = "Auth failed with $secretToken"
    )
    org.junit.Assert.assertFalse(report.contains(secretToken))
  }

  @Test
  fun `verify workflow error formatting redaction flexible args parsing and CI failure status`() {
    val secret = "sk-workflow-secret-123456"
    com.example.data.AppStateRegistry.updateConfig(
      com.example.data.ServerConfig(openAiApiKey = secret)
    )
    val appCheckMsg = com.example.ai.AutonomousWorkflowEngine.formatWorkflowError(
      IllegalStateException("HTTP 403 App Check token invalid $secret"),
      com.example.ai.AutonomousWorkflowEngine.WorkflowBackend.FIREBASE_GEMINI
    )
    org.junit.Assert.assertTrue(appCheckMsg.contains("App Check"))
    org.junit.Assert.assertFalse(appCheckMsg.contains(secret))

    val jsonErrMsg = com.example.ai.AutonomousWorkflowEngine.formatWorkflowError(
      org.json.JSONException("End of input at character 0"),
      com.example.ai.AutonomousWorkflowEngine.WorkflowBackend.FIREBASE_GEMINI
    )
    org.junit.Assert.assertTrue(jsonErrMsg.contains("incomplete JSON"))

    // Stringified and direct object arguments_json must both parse cleanly
    val fromStr = com.example.ai.AutonomousWorkflowEngine.extractArgsObject(
      org.json.JSONObject().put("arguments_json", """{"query":"wifi"}""")
    )
    assertEquals("wifi", fromStr.getString("query"))
    val fromObj = com.example.ai.AutonomousWorkflowEngine.extractArgsObject(
      org.json.JSONObject().put("arguments_json", org.json.JSONObject().put("query", "bluetooth"))
    )
    assertEquals("bluetooth", fromObj.getString("query"))

    // GitHubWorkflowRun.isFailure detection
    val failedRun = com.example.update.GitHubWorkflowRun(
      id = 1L,
      name = "Build & Release Android APK",
      status = "completed",
      conclusion = "failure",
      htmlUrl = "https://github.com/owner/repo/actions/runs/1",
      updatedAt = "2026-12-28T00:00:00Z",
      commitMessage = "test"
    )
    val okRun = failedRun.copy(conclusion = "success")
    org.junit.Assert.assertTrue(failedRun.isFailure)
    org.junit.Assert.assertFalse(okRun.isFailure)
  }

  @Test
  fun `verify health watchdog probe parsing failure threshold and report builder`() {
    val okProbe = com.example.service.HealthWatchdogHelper.parseHealthResponse(
      httpCode = 200,
      body = """{"status":"ok","port":3080}""",
      latencyMs = 12L
    )
    org.junit.Assert.assertTrue(okProbe.ok)
    assertEquals(200, okProbe.httpCode)

    val badStatusProbe = com.example.service.HealthWatchdogHelper.parseHealthResponse(
      httpCode = 200,
      body = """{"status":"degraded"}""",
      latencyMs = 9L
    )
    org.junit.Assert.assertFalse(badStatusProbe.ok)

    val httpErrProbe = com.example.service.HealthWatchdogHelper.parseHealthResponse(
      httpCode = 503,
      body = "",
      latencyMs = 5L
    )
    org.junit.Assert.assertFalse(httpErrProbe.ok)

    // Tick 1 fails -> consecutiveFailures = 1, shouldHeal = false
    val initial = com.example.data.HealthWatchdogState(
      foregroundActive = true,
      wakeLockHeld = true,
      wifiLockHeld = true,
      watchedPort = 3080
    )
    val (afterFirstFail, heal1) = com.example.service.HealthWatchdogHelper.evaluateTick(
      current = initial,
      probe = httpErrProbe,
      watchedPort = 3080,
      foregroundActive = true,
      wakeLockHeld = true,
      wifiLockHeld = true,
      nowMs = 1_000L,
      failureThreshold = 2
    )
    org.junit.Assert.assertFalse(heal1)
    assertEquals(1, afterFirstFail.consecutiveFailures)
    org.junit.Assert.assertFalse(afterFirstFail.healthy)

    // Tick 2 fails -> threshold reached, triggers heal and increments healRestartCount
    val (afterSecondFail, heal2) = com.example.service.HealthWatchdogHelper.evaluateTick(
      current = afterFirstFail,
      probe = httpErrProbe,
      watchedPort = 3080,
      foregroundActive = true,
      wakeLockHeld = true,
      wifiLockHeld = true,
      nowMs = 2_000L,
      failureThreshold = 2
    )
    org.junit.Assert.assertTrue(heal2)
    assertEquals(1, afterSecondFail.healRestartCount)
    assertEquals(0, afterSecondFail.consecutiveFailures)

    // Recovery tick -> healthy = true, lastError cleared
    val (afterRecovery, heal3) = com.example.service.HealthWatchdogHelper.evaluateTick(
      current = afterSecondFail,
      probe = okProbe,
      watchedPort = 3080,
      foregroundActive = true,
      wakeLockHeld = true,
      wifiLockHeld = true,
      nowMs = 3_000L,
      failureThreshold = 2
    )
    org.junit.Assert.assertFalse(heal3)
    org.junit.Assert.assertTrue(afterRecovery.healthy)
    org.junit.Assert.assertNull(afterRecovery.lastError)

    val report = com.example.service.HealthWatchdogHelper.buildErrorReport(afterSecondFail)
    org.junit.Assert.assertTrue(report.contains("PARTIAL_WAKE_LOCK"))
    org.junit.Assert.assertTrue(report.contains("Port 3080"))
    org.junit.Assert.assertTrue(report.contains("503"))
  }

  @Test
  fun `verify McpHttpServer health endpoint exposes watchdog lock telemetry and RuntimeHealthEvaluator alerts`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    com.example.data.AppStateRegistry.updateRuntimeStats {
      it.copy(
        isRunning = true,
        watchdog = com.example.data.HealthWatchdogState(
          foregroundActive = true,
          wakeLockHeld = true,
          wifiLockHeld = true,
          watchedPort = 3080,
          healthy = true,
          totalChecks = 4,
          healRestartCount = 1,
          lastLatencyMs = 8L
        )
      )
    }

    val toolExecutor = com.example.mcp.McpToolExecutor(context)
    val rpcHandler = com.example.mcp.McpJsonRpcHandler(toolExecutor)
    val httpServer = com.example.mcp.McpHttpServer(rpcHandler, context)
    val startRes = httpServer.start(port = 0, bindAllInterfaces = false, strictPort = false)
    org.junit.Assert.assertTrue(startRes.isSuccess)
    val boundPort = startRes.getOrThrow().port
    try {
      val probe = com.example.service.HealthWatchdogHelper.probeLocalHealth(boundPort, timeoutMs = 2_000)
      org.junit.Assert.assertTrue("Expected /health probe ok, got ${probe.detail}", probe.ok)
      assertEquals(200, probe.httpCode)

      val rawJson = java.net.URL("http://127.0.0.1:$boundPort/health").readText()
      val jsonObj = JSONObject(rawJson)
      assertEquals("ok", jsonObj.getString("status"))
      org.junit.Assert.assertTrue(jsonObj.getBoolean("foreground_service_active"))
      org.junit.Assert.assertTrue(jsonObj.getBoolean("partial_wake_lock_held"))
      org.junit.Assert.assertTrue(jsonObj.getBoolean("wifi_lock_held"))
      val wdObj = jsonObj.getJSONObject("self_watchdog")
      assertEquals(3080, wdObj.getInt("watched_port"))
      assertEquals(1, wdObj.getInt("heal_restarts"))
    } finally {
      httpServer.stop()
    }

    // RuntimeHealthEvaluator includes FGS + WakeLock + Watchdog checklist item and alert when WakeLock drops
    val droppedStats = com.example.data.ServerRuntimeStats(
      isRunning = true,
      watchdog = com.example.data.HealthWatchdogState(
        foregroundActive = true,
        wakeLockHeld = false,
        watchedPort = 3080,
        healthy = false,
        lastError = "Port 3080 timeout"
      )
    )
    val alerts = com.example.service.RuntimeHealthEvaluator.evaluateAlerts(
      config = com.example.data.ServerConfig(port = 3080),
      stats = droppedStats,
      readiness = com.example.data.DeviceReadiness(batteryOptimizationIgnored = true),
      termuxStatus = com.example.data.TermuxBridgeStatus(),
      telemetryLogs = emptyList(),
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2500L, totalRamMb = 8192L)
    )
    org.junit.Assert.assertTrue(
      alerts.any { it.id == com.example.service.RuntimeHealthEvaluator.ALERT_WATCHDOG_UNHEALTHY }
    )
    val checklist = com.example.service.RuntimeHealthEvaluator.buildSurvivalChecklist(
      config = com.example.data.ServerConfig(port = 3080),
      stats = droppedStats,
      readiness = com.example.data.DeviceReadiness(batteryOptimizationIgnored = true),
      termuxStatus = com.example.data.TermuxBridgeStatus(),
      memory = com.example.service.DeviceMemorySnapshot(availableRamMb = 2500L, totalRamMb = 8192L),
      isHyperOsDevice = true
    )
    org.junit.Assert.assertTrue(
      checklist.any {
        it.id == "ram_and_tunnel_health" &&
          it.subtitle.contains("PARTIAL_WAKE_LOCK") &&
          it.status == com.example.service.SurvivalItemStatus.NEEDS_ACTION
      }
    )
  }

  @Test
  fun `verify HyperOsWatchdogGuardCard displays FGS WakeLock health status and copyable error`() {
    var healthCheckTriggered = false
    val watchdogState = com.example.data.HealthWatchdogState(
      foregroundActive = true,
      wakeLockHeld = true,
      wifiLockHeld = true,
      watchedPort = 3080,
      healthy = false,
      totalChecks = 5,
      healRestartCount = 1,
      lastLatencyMs = 14L,
      lastError = "127.0.0.1:3080/health failed: Connection refused"
    )
    composeTestRule.setContent {
      com.example.ui.theme.RemoteMcpTheme {
        androidx.compose.foundation.layout.Box(
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          com.example.ui.components.HyperOsWatchdogGuardCard(
            isServerRunning = true,
            watchedPort = 3080,
            watchdog = watchdogState,
            serverLastError = null,
            onRunHealthCheck = { healthCheckTriggered = true }
          )
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("hyperos_watchdog_guard_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("watchdog_chip_fgs").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("watchdog_chip_wakelock").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("watchdog_chip_health").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("watchdog_guard_error_box").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("watchdog_run_health_check_btn").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    org.junit.Assert.assertTrue(healthCheckTriggered)
  }

  @Test
  fun `verify rolling latest-dev release parsing selection and GitHub release workflow compliance`() {
    val devJson = JSONObject().apply {
      put("tag_name", "latest-dev")
      put("name", "Remote MCP Dev (latest-dev • v2.0.99)")
      put("prerelease", true)
      put("published_at", "2026-12-30T06:00:00Z")
      put("html_url", "https://github.com/owner/repo/releases/tag/latest-dev")
      put(
        "body",
        """
        - **Version Name:** 2.0.99
        - **Version Code:** 31000099
        - **Release Tag:** `latest-dev`
        - **APK SHA-256:** `0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef`
        - **Signing Cert SHA-256:** `AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99`
        """.trimIndent()
      )
      put(
        "assets",
        org.json.JSONArray().put(
          JSONObject().apply {
            put("name", "RemoteMCP-latest-dev.apk")
            put(
              "browser_download_url",
              "https://github.com/owner/repo/releases/download/latest-dev/RemoteMCP-latest-dev.apk"
            )
            put(
              "url",
              "https://api.github.com/repos/owner/repo/releases/assets/987654"
            )
            put("size", 28_000_000L)
            put("download_count", 4)
          }
        )
      )
    }

    val devRelease = com.example.update.AppUpdateChecker.parseReleaseJson(devJson)
    assertEquals("latest-dev", devRelease.tagName)
    assertEquals("2.0.99", devRelease.versionName)
    assertEquals(31000099, devRelease.remoteVersionCode)
    org.junit.Assert.assertTrue(devRelease.isPrerelease)
    assertEquals(
      "https://github.com/owner/repo/releases/download/latest-dev/RemoteMCP-latest-dev.apk",
      devRelease.apkDownloadUrl
    )
    assertEquals(
      "https://api.github.com/repos/owner/repo/releases/assets/987654",
      devRelease.apkApiAssetUrl
    )
    org.junit.Assert.assertTrue(
      com.example.update.AppUpdateChecker.isTrustedGitHubDownloadUrl(devRelease.apkApiAssetUrl!!)
    )

    val newerDevRelease = devRelease.copy(remoteVersionCode = 31000100, versionName = "2.0.100")
    org.junit.Assert.assertNotEquals(
      com.example.update.AppUpdateChecker.releaseIdentityKey(devRelease),
      com.example.update.AppUpdateChecker.releaseIdentityKey(newerDevRelease)
    )

    val olderStable = devRelease.copy(
      tagName = "v2.0.10",
      versionName = "2.0.10",
      remoteVersionCode = 31000010,
      isPrerelease = false
    )
    val newerStable = devRelease.copy(
      tagName = "v2.1.0",
      versionName = "2.1.0",
      remoteVersionCode = 31000105,
      isPrerelease = false
    )
    val sameCodeStable = devRelease.copy(
      tagName = "v2.0.99",
      versionName = "2.0.99",
      remoteVersionCode = 31000099,
      isPrerelease = false
    )

    // Newer rolling latest-dev beats older stable release; non-prerelease beats prerelease at same code
    assertEquals(
      "latest-dev",
      com.example.update.AppUpdateChecker.selectBestRelease(listOf(olderStable, devRelease))?.tagName
    )
    assertEquals(
      "v2.0.99",
      com.example.update.AppUpdateChecker.selectBestRelease(listOf(devRelease, sameCodeStable))?.tagName
    )
    assertEquals(
      "v2.1.0",
      com.example.update.AppUpdateChecker.selectBestRelease(listOf(devRelease, newerStable))?.tagName
    )

    // Verify workflow publishes an official make_latest=true release AND updates rolling latest-dev with NO upload-artifact
    val workflowFile = listOf(
      java.io.File(".github/workflows/build-and-release-apk.yml"),
      java.io.File("../.github/workflows/build-and-release-apk.yml")
    ).firstOrNull { it.isFile }
    org.junit.Assert.assertNotNull("Expected build-and-release-apk.yml to exist", workflowFile)
    val yaml = workflowFile!!.readText()
    org.junit.Assert.assertFalse("actions/upload-artifact must not be used", yaml.contains("actions/upload-artifact"))
    org.junit.Assert.assertTrue(yaml.contains("softprops/action-gh-release@v2"))
    org.junit.Assert.assertTrue(yaml.contains("contents: write"))
    org.junit.Assert.assertTrue(yaml.contains("latest-dev"))
    org.junit.Assert.assertTrue(yaml.contains("prerelease:"))
    org.junit.Assert.assertTrue(yaml.contains("make_latest: true"))
    org.junit.Assert.assertTrue(yaml.contains("target_commitish:"))
  }
}
