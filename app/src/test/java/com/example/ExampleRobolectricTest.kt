package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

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
}
