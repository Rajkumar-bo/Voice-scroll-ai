package com.example.playbook

import androidx.compose.ui.graphics.Color
import java.util.UUID

enum class PlaybookNodeType(val displayName: String, val iconName: String) {
    LAUNCH_APP("Launch App", "rocket"),
    WAIT_FOR_ELEMENT("Wait for UI Node", "hourglass"),
    TAP_ELEMENT("Tap Element", "touch"),
    TYPE_TEXT("Type Text", "keyboard"),
    SWIPE_SCROLL("Swipe / Scroll", "swipe"),
    ASSERT_CONDITION("Verify Condition", "check"),
    AI_REASONING("AI Agent Reasoning", "brain")
}

enum class PlaybookNodeStatus {
    IDLE,
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    SKIPPED
}

data class PlaybookNode(
    val id: String = UUID.randomUUID().toString(),
    val type: PlaybookNodeType,
    val title: String,
    val description: String,
    val targetPackage: String = "",
    val targetSelector: String = "",
    val inputValue: String = "",
    val delayAfterMs: Long = 600L,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val status: PlaybookNodeStatus = PlaybookNodeStatus.IDLE,
    val executionLog: String? = null
)

data class PlaybookEdge(
    val id: String = UUID.randomUUID().toString(),
    val fromNodeId: String,
    val toNodeId: String,
    val conditionLabel: String = ""
)

data class PlaybookRunLog(
    val timestampMs: Long = System.currentTimeMillis(),
    val nodeId: String,
    val nodeTitle: String,
    val message: String,
    val isError: Boolean = false
)

data class Playbook(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val nodes: List<PlaybookNode>,
    val edges: List<PlaybookEdge>,
    val isRunning: Boolean = false,
    val currentStepIndex: Int = -1,
    val logs: List<PlaybookRunLog> = emptyList()
)

object SamplePlaybooks {
    val FOOD_DELIVERY = Playbook(
        id = "playbook_food_delivery",
        name = "Autonomous Food Delivery Express",
        description = "Automates opening food delivery apps, searching saved items, and reviewing checkout totals.",
        category = "E-Commerce",
        nodes = listOf(
            PlaybookNode(
                id = "node_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Launch Food App",
                description = "Open delivery app package or default browser",
                targetPackage = "com.ubercab.eats",
                posX = -120f,
                posY = -160f
            ),
            PlaybookNode(
                id = "node_2",
                type = PlaybookNodeType.WAIT_FOR_ELEMENT,
                title = "Wait for Search Bar",
                description = "Detect search field in accessibility hierarchy",
                targetSelector = "Search meals, groceries",
                posX = -40f,
                posY = -60f
            ),
            PlaybookNode(
                id = "node_3",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Enter Favorite Order",
                description = "Inject query text into search bar",
                inputValue = "Margherita Pizza with Basil",
                posX = 40f,
                posY = 40f
            ),
            PlaybookNode(
                id = "node_4",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Select First Restaurant",
                description = "Tap top result in search results",
                targetSelector = "@first_match",
                posX = 120f,
                posY = 140f
            ),
            PlaybookNode(
                id = "node_5",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Verify Cart & ETA",
                description = "Assert item added and capture estimated arrival",
                targetSelector = "Checkout",
                posX = 200f,
                posY = 240f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "node_1", toNodeId = "node_2"),
            PlaybookEdge(fromNodeId = "node_2", toNodeId = "node_3"),
            PlaybookEdge(fromNodeId = "node_3", toNodeId = "node_4"),
            PlaybookEdge(fromNodeId = "node_4", toNodeId = "node_5")
        )
    )

    val SOCIAL_AI_CURATOR = Playbook(
        id = "playbook_social_curator",
        name = "Social Feed AI Curator",
        description = "Autonomously scrolls live news feeds, extracts key paragraphs, and drafts summaries.",
        category = "Productivity",
        nodes = listOf(
            PlaybookNode(
                id = "soc_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Launch News / Social App",
                description = "Bring feed application to foreground",
                targetPackage = "com.twitter.android",
                posX = -100f,
                posY = -140f
            ),
            PlaybookNode(
                id = "soc_2",
                type = PlaybookNodeType.SWIPE_SCROLL,
                title = "Scroll 3 Feed Pages",
                description = "Inject smooth vertical swipe gestures",
                inputValue = "pages=3",
                posX = -20f,
                posY = -40f
            ),
            PlaybookNode(
                id = "soc_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Gemini Screen Reading",
                description = "Analyze compact text dump and filter high-signal posts",
                inputValue = "filter:tech,ai,open-source",
                posX = 60f,
                posY = 60f
            ),
            PlaybookNode(
                id = "soc_4",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Save Digest to VFS",
                description = "Export curated highlights into sandboxed Downloads",
                targetSelector = "daily_digest.md",
                posX = 140f,
                posY = 160f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "soc_1", toNodeId = "soc_2"),
            PlaybookEdge(fromNodeId = "soc_2", toNodeId = "soc_3"),
            PlaybookEdge(fromNodeId = "soc_3", toNodeId = "soc_4")
        )
    )

    val SYSTEM_HEALTH_BACKUP = Playbook(
        id = "playbook_health_backup",
        name = "Daily System Health & Backup",
        description = "Runs battery, latency, and MCP tunnel diagnostics then exports encrypted state backup.",
        category = "Diagnostics",
        nodes = listOf(
            PlaybookNode(
                id = "sys_1",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Check Battery & Network",
                description = "Ensure battery > 20% and Wi-Fi active",
                posX = -120f,
                posY = -120f
            ),
            PlaybookNode(
                id = "sys_2",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Ping MCP Persistent Tunnel",
                description = "Send loopback WebSocket frame through Cloudflare relay",
                posX = -30f,
                posY = -30f
            ),
            PlaybookNode(
                id = "sys_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Audit Log Compression",
                description = "Compress latest 200 MCP tool calls into secure ZIP",
                posX = 60f,
                posY = 60f
            ),
            PlaybookNode(
                id = "sys_4",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Verify GitHub Release Check",
                description = "Poll latest workflow run for available OTA updates",
                posX = 150f,
                posY = 150f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "sys_1", toNodeId = "sys_2"),
            PlaybookEdge(fromNodeId = "sys_2", toNodeId = "sys_3"),
            PlaybookEdge(fromNodeId = "sys_3", toNodeId = "sys_4")
        )
    )

    val ALL = listOf(FOOD_DELIVERY, SOCIAL_AI_CURATOR, SYSTEM_HEALTH_BACKUP)
}
