package com.example.playbook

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
    val targetAppLabel: String = "",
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
    val emoji: String = "⚡",
    val appBadges: List<String> = emptyList(),
    val accentColorHex: Long = 0xFF38BDF8,
    val estimatedDurationSec: Int = 8,
    val isMultiApp: Boolean = false,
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
        emoji = "🍕",
        appBadges = listOf("Uber Eats", "Search", "Cart"),
        accentColorHex = 0xFF10B981,
        estimatedDurationSec = 10,
        isMultiApp = false,
        nodes = listOf(
            PlaybookNode(
                id = "node_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Launch Food App",
                description = "Open delivery app package or default browser",
                targetPackage = "com.ubercab.eats",
                targetAppLabel = "Uber Eats",
                posX = -150f,
                posY = -125f,
                posZ = 20f
            ),
            PlaybookNode(
                id = "node_2",
                type = PlaybookNodeType.WAIT_FOR_ELEMENT,
                title = "Wait for Search Bar",
                description = "Detect search field in accessibility hierarchy",
                targetAppLabel = "Uber Eats",
                targetSelector = "Search meals, groceries",
                posX = -55f,
                posY = -55f,
                posZ = 48f
            ),
            PlaybookNode(
                id = "node_3",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Enter Favorite Order",
                description = "Inject query text into search bar",
                targetAppLabel = "Keyboard",
                inputValue = "Margherita Pizza with Basil",
                posX = 25f,
                posY = 18f,
                posZ = 15f
            ),
            PlaybookNode(
                id = "node_4",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Select First Restaurant",
                description = "Tap top result in search results",
                targetAppLabel = "Uber Eats",
                targetSelector = "@first_match",
                posX = 95f,
                posY = 86f,
                posZ = 42f
            ),
            PlaybookNode(
                id = "node_5",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Verify Cart & ETA",
                description = "Assert item added and capture estimated arrival",
                targetAppLabel = "Checkout",
                targetSelector = "Checkout",
                posX = 165f,
                posY = 150f,
                posZ = 26f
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
        emoji = "🧠",
        appBadges = listOf("Social", "AI Reader", "Files"),
        accentColorHex = 0xFF38BDF8,
        estimatedDurationSec = 9,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "soc_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Launch News / Social App",
                description = "Bring feed application to foreground",
                targetPackage = "com.twitter.android",
                targetAppLabel = "Social",
                posX = -140f,
                posY = -105f,
                posZ = 18f
            ),
            PlaybookNode(
                id = "soc_2",
                type = PlaybookNodeType.SWIPE_SCROLL,
                title = "Scroll 3 Feed Pages",
                description = "Inject smooth vertical swipe gestures",
                targetAppLabel = "Social",
                inputValue = "pages=3",
                posX = -35f,
                posY = -20f,
                posZ = 52f
            ),
            PlaybookNode(
                id = "soc_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "AI Screen Reading",
                description = "Analyze compact text dump and filter high-signal posts",
                targetAppLabel = "AI Core",
                inputValue = "filter:tech,ai,open-source",
                posX = 55f,
                posY = 55f,
                posZ = 28f
            ),
            PlaybookNode(
                id = "soc_4",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Save Digest to VFS",
                description = "Export curated highlights into sandboxed Downloads",
                targetAppLabel = "Downloads",
                targetSelector = "daily_digest.md",
                posX = 145f,
                posY = 128f,
                posZ = 45f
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
        emoji = "🛡️",
        appBadges = listOf("System", "MCP Tunnel", "GitHub"),
        accentColorHex = 0xFFA855F7,
        estimatedDurationSec = 8,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "sys_1",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Check Battery & Network",
                description = "Ensure battery > 20% and Wi-Fi active",
                targetAppLabel = "System",
                posX = -140f,
                posY = -100f,
                posZ = 22f
            ),
            PlaybookNode(
                id = "sys_2",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Ping MCP Persistent Tunnel",
                description = "Send loopback WebSocket frame through Cloudflare relay",
                targetAppLabel = "MCP Relay",
                posX = -35f,
                posY = -15f,
                posZ = 56f
            ),
            PlaybookNode(
                id = "sys_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Audit Log Compression",
                description = "Compress latest 200 MCP tool calls into secure ZIP",
                targetAppLabel = "Vault",
                posX = 55f,
                posY = 58f,
                posZ = 24f
            ),
            PlaybookNode(
                id = "sys_4",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Verify GitHub Release Check",
                description = "Poll latest workflow run for available OTA updates",
                targetAppLabel = "GitHub",
                posX = 148f,
                posY = 128f,
                posZ = 48f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "sys_1", toNodeId = "sys_2"),
            PlaybookEdge(fromNodeId = "sys_2", toNodeId = "sys_3"),
            PlaybookEdge(fromNodeId = "sys_3", toNodeId = "sys_4")
        )
    )

    // ── Pre-Built Multi-App 3D Animated Workflow Templates ────────────────────

    val MORNING_COMMUTE_BRIEFING = Playbook(
        id = "playbook_morning_commute",
        name = "Morning Commute & Briefing",
        description = "Checks today's first meeting, polls weather & live Maps ETA in parallel, starts your driving playlist, and summarizes your morning.",
        category = "Multi-App",
        emoji = "🌅",
        appBadges = listOf("Calendar", "Weather", "Maps", "Music"),
        accentColorHex = 0xFFF59E0B,
        estimatedDurationSec = 11,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "morn_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Read First Event",
                description = "Open Calendar and extract the earliest meeting location & start time",
                targetPackage = "com.google.android.calendar",
                targetAppLabel = "Calendar",
                posX = 0f,
                posY = -145f,
                posZ = 34f
            ),
            PlaybookNode(
                id = "morn_2",
                type = PlaybookNodeType.AI_REASONING,
                title = "Check Forecast",
                description = "Fetch precipitation risk and hourly temperature for commute window",
                targetPackage = "com.google.android.apps.weather",
                targetAppLabel = "Weather",
                posX = -135f,
                posY = -30f,
                posZ = 56f
            ),
            PlaybookNode(
                id = "morn_3",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Compute Route ETA",
                description = "Launch Maps navigation preview to event address and capture traffic delay",
                targetPackage = "com.google.android.apps.maps",
                targetAppLabel = "Maps",
                posX = 135f,
                posY = -30f,
                posZ = 56f
            ),
            PlaybookNode(
                id = "morn_4",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Queue Commute Mix",
                description = "Open Music player and start saved morning driving playlist",
                targetPackage = "com.google.android.apps.youtube.music",
                targetAppLabel = "Music",
                targetSelector = "Daily Drive Mix",
                posX = -55f,
                posY = 85f,
                posZ = 28f
            ),
            PlaybookNode(
                id = "morn_5",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Post Morning Card",
                description = "Deliver unified briefing card with ETA, rain alerts, and meeting agenda",
                targetAppLabel = "HUD Brief",
                posX = 65f,
                posY = 148f,
                posZ = 44f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "morn_1", toNodeId = "morn_2", conditionLabel = "weather"),
            PlaybookEdge(fromNodeId = "morn_1", toNodeId = "morn_3", conditionLabel = "route"),
            PlaybookEdge(fromNodeId = "morn_2", toNodeId = "morn_4"),
            PlaybookEdge(fromNodeId = "morn_3", toNodeId = "morn_5"),
            PlaybookEdge(fromNodeId = "morn_4", toNodeId = "morn_5")
        )
    )

    val RECEIPT_TO_EXPENSE_SHEET = Playbook(
        id = "playbook_receipt_expense",
        name = "Receipt Scan to Expense Sheet",
        description = "Opens Camera to snap a receipt, extracts vendor & totals with AI, appends a structured row in Sheets, and notifies your team chat.",
        category = "Productivity",
        emoji = "🧾",
        appBadges = listOf("Camera", "AI OCR", "Sheets", "Chat"),
        accentColorHex = 0xFF14B8A6,
        estimatedDurationSec = 12,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "rec_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Launch Camera Scan",
                description = "Switch to document scanner framing mode for paper receipt capture",
                targetPackage = "com.android.camera",
                targetAppLabel = "Camera",
                posX = -150f,
                posY = -115f,
                posZ = 22f
            ),
            PlaybookNode(
                id = "rec_2",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Capture Receipt Frame",
                description = "Wait for edge lock and trigger shutter capture",
                targetAppLabel = "Camera",
                targetSelector = "Shutter",
                posX = -55f,
                posY = -30f,
                posZ = 60f
            ),
            PlaybookNode(
                id = "rec_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Extract Line Items",
                description = "Parse vendor name, date, tax, currency, and grand total into JSON",
                targetAppLabel = "AI OCR",
                inputValue = "schema:expense_row_v2",
                posX = 40f,
                posY = 25f,
                posZ = 34f
            ),
            PlaybookNode(
                id = "rec_4",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Append Expense Row",
                description = "Open Sheets tracker and paste normalized expense values",
                targetPackage = "com.google.android.apps.docs.editors.sheets",
                targetAppLabel = "Sheets",
                inputValue = "Vendor | Date | Total | Category",
                posX = 135f,
                posY = 92f,
                posZ = 54f
            ),
            PlaybookNode(
                id = "rec_5",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Confirm Team Update",
                description = "Verify row saved and send summary ping to finance channel",
                targetPackage = "com.google.android.apps.dynamite",
                targetAppLabel = "Chat",
                posX = 20f,
                posY = 152f,
                posZ = 28f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "rec_1", toNodeId = "rec_2"),
            PlaybookEdge(fromNodeId = "rec_2", toNodeId = "rec_3"),
            PlaybookEdge(fromNodeId = "rec_3", toNodeId = "rec_4"),
            PlaybookEdge(fromNodeId = "rec_4", toNodeId = "rec_5")
        )
    )

    val CROSS_APP_PRICE_WATCH = Playbook(
        id = "playbook_price_watch",
        name = "Cross-App Price Watch",
        description = "Queries a product across two shopping apps in parallel, compares live deals with AI reasoning, saves the winner, and posts a price alert.",
        category = "E-Commerce",
        emoji = "🛍️",
        appBadges = listOf("Browser", "Store A", "Store B", "Notes"),
        accentColorHex = 0xFFEC4899,
        estimatedDurationSec = 13,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "pw_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Read Target Product",
                description = "Grab product title and SKU from active Browser tab",
                targetPackage = "com.android.chrome",
                targetAppLabel = "Browser",
                posX = 0f,
                posY = -152f,
                posZ = 30f
            ),
            PlaybookNode(
                id = "pw_2",
                type = PlaybookNodeType.SWIPE_SCROLL,
                title = "Scan Store A Deals",
                description = "Scroll listings and collect price & shipping estimate",
                targetPackage = "com.amazon.mShop.android.shopping",
                targetAppLabel = "Store A",
                inputValue = "sort:price_asc",
                posX = -145f,
                posY = -36f,
                posZ = 58f
            ),
            PlaybookNode(
                id = "pw_3",
                type = PlaybookNodeType.SWIPE_SCROLL,
                title = "Scan Store B Deals",
                description = "Check alternate marketplace coupons and delivery window",
                targetPackage = "com.ebay.mobile",
                targetAppLabel = "Store B",
                inputValue = "filter:buy_now",
                posX = 145f,
                posY = -36f,
                posZ = 58f
            ),
            PlaybookNode(
                id = "pw_4",
                type = PlaybookNodeType.AI_REASONING,
                title = "Rank Best Value",
                description = "Normalize total cost including shipping and seller ratings",
                targetAppLabel = "AI Core",
                posX = 0f,
                posY = 58f,
                posZ = 72f
            ),
            PlaybookNode(
                id = "pw_5",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Save to Wishlist Note",
                description = "Log winning link and historical low price in Notes",
                targetPackage = "com.google.android.keep",
                targetAppLabel = "Notes",
                targetSelector = "Price Watch List",
                posX = -85f,
                posY = 148f,
                posZ = 24f
            ),
            PlaybookNode(
                id = "pw_6",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Trigger Deal Alert",
                description = "Notify HUD overlay when savings exceed 15%",
                targetAppLabel = "Alerts",
                posX = 95f,
                posY = 148f,
                posZ = 38f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "pw_1", toNodeId = "pw_2", conditionLabel = "store A"),
            PlaybookEdge(fromNodeId = "pw_1", toNodeId = "pw_3", conditionLabel = "store B"),
            PlaybookEdge(fromNodeId = "pw_2", toNodeId = "pw_4"),
            PlaybookEdge(fromNodeId = "pw_3", toNodeId = "pw_4"),
            PlaybookEdge(fromNodeId = "pw_4", toNodeId = "pw_5"),
            PlaybookEdge(fromNodeId = "pw_4", toNodeId = "pw_6")
        )
    )

    val MEETING_NOTES_TO_ACTIONS = Playbook(
        id = "playbook_meeting_actions",
        name = "Meeting Notes to Action Hub",
        description = "Pulls a recorded voice transcript, extracts key decisions and owners via AI, creates Tasks and a recap Email draft simultaneously.",
        category = "Productivity",
        emoji = "📝",
        appBadges = listOf("Recorder", "AI Summary", "Tasks", "Gmail"),
        accentColorHex = 0xFF6366F1,
        estimatedDurationSec = 14,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "mtg_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Open Voice Recorder",
                description = "Select latest completed meeting audio session",
                targetPackage = "com.google.android.apps.recorder",
                targetAppLabel = "Recorder",
                posX = -115f,
                posY = -140f,
                posZ = 24f
            ),
            PlaybookNode(
                id = "mtg_2",
                type = PlaybookNodeType.WAIT_FOR_ELEMENT,
                title = "Read Transcript",
                description = "Wait for full speaker-labeled transcript text node",
                targetAppLabel = "Recorder",
                targetSelector = "Transcript",
                posX = 95f,
                posY = -105f,
                posZ = 48f
            ),
            PlaybookNode(
                id = "mtg_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Extract Action Items",
                description = "Distill bullet summary, blockers, owners, and due dates",
                targetAppLabel = "AI Core",
                inputValue = "mode:decisions_and_todos",
                posX = 0f,
                posY = -8f,
                posZ = 68f
            ),
            PlaybookNode(
                id = "mtg_4",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Create Follow-Up Tasks",
                description = "Populate checklist items with assigned deadlines in Tasks",
                targetPackage = "com.google.android.apps.tasks",
                targetAppLabel = "Tasks",
                posX = -135f,
                posY = 92f,
                posZ = 34f
            ),
            PlaybookNode(
                id = "mtg_5",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Draft Recap Email",
                description = "Compose structured summary draft for meeting attendees",
                targetPackage = "com.google.android.gm",
                targetAppLabel = "Gmail",
                posX = 135f,
                posY = 92f,
                posZ = 34f
            ),
            PlaybookNode(
                id = "mtg_6",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Confirm Sync Ready",
                description = "Verify Tasks & Gmail draft saved cleanly without sending",
                targetAppLabel = "HUD Sync",
                posX = 0f,
                posY = 158f,
                posZ = 46f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "mtg_1", toNodeId = "mtg_2"),
            PlaybookEdge(fromNodeId = "mtg_2", toNodeId = "mtg_3"),
            PlaybookEdge(fromNodeId = "mtg_3", toNodeId = "mtg_4", conditionLabel = "todos"),
            PlaybookEdge(fromNodeId = "mtg_3", toNodeId = "mtg_5", conditionLabel = "recap"),
            PlaybookEdge(fromNodeId = "mtg_4", toNodeId = "mtg_6"),
            PlaybookEdge(fromNodeId = "mtg_5", toNodeId = "mtg_6")
        )
    )

    val FOCUS_MODE_SMART_REPLY = Playbook(
        id = "playbook_focus_reply",
        name = "Focus Mode & Smart Reply",
        description = "Triages incoming messages with AI, flips Do Not Disturb ON, sends a polite busy status draft, and launches a 25-minute deep-work timer.",
        category = "Multi-App",
        emoji = "🎯",
        appBadges = listOf("Messages", "AI Triage", "DND", "Clock"),
        accentColorHex = 0xFF06B6D4,
        estimatedDurationSec = 9,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "foc_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Inspect Unread Threads",
                description = "Open Messages and capture top unread notification senders",
                targetPackage = "com.google.android.apps.messaging",
                targetAppLabel = "Messages",
                posX = -150f,
                posY = -105f,
                posZ = 24f
            ),
            PlaybookNode(
                id = "foc_2",
                type = PlaybookNodeType.AI_REASONING,
                title = "Classify Urgency",
                description = "Separate urgent VIP messages from routine check-ins",
                targetAppLabel = "AI Triage",
                inputValue = "vip_whitelist:enabled",
                posX = -45f,
                posY = -20f,
                posZ = 62f
            ),
            PlaybookNode(
                id = "foc_3",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Enable Focus DND",
                description = "Toggle Do Not Disturb mode allowing priority callers only",
                targetAppLabel = "Settings",
                targetSelector = "Do Not Disturb",
                posX = 50f,
                posY = 42f,
                posZ = 38f
            ),
            PlaybookNode(
                id = "foc_4",
                type = PlaybookNodeType.TYPE_TEXT,
                title = "Queue Smart Reply",
                description = "Stage polite 'In deep focus, back in 25m' message draft",
                targetAppLabel = "Messages",
                inputValue = "In a focus block — replying in ~25 min!",
                posX = 140f,
                posY = 105f,
                posZ = 52f
            ),
            PlaybookNode(
                id = "foc_5",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Start 25m Timer",
                description = "Launch Clock app Pomodoro countdown for uninterrupted work",
                targetPackage = "com.google.android.deskclock",
                targetAppLabel = "Clock",
                posX = -25f,
                posY = 145f,
                posZ = 28f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "foc_1", toNodeId = "foc_2"),
            PlaybookEdge(fromNodeId = "foc_2", toNodeId = "foc_3"),
            PlaybookEdge(fromNodeId = "foc_3", toNodeId = "foc_4"),
            PlaybookEdge(fromNodeId = "foc_4", toNodeId = "foc_5")
        )
    )

    val PHOTO_BACKUP_REEL_STUDIO = Playbook(
        id = "playbook_media_studio",
        name = "Photo Backup & Reel Studio",
        description = "Scans today's Photos gallery, selects top sharp shots, generates crisp social captions, archives originals to Drive, and stages a share draft.",
        category = "Media",
        emoji = "📸",
        appBadges = listOf("Photos", "AI Studio", "Drive", "Share"),
        accentColorHex = 0xFFF97316,
        estimatedDurationSec = 11,
        isMultiApp = true,
        nodes = listOf(
            PlaybookNode(
                id = "med_1",
                type = PlaybookNodeType.LAUNCH_APP,
                title = "Open Photos Today",
                description = "Filter gallery to recent captures from the last 24 hours",
                targetPackage = "com.google.android.apps.photos",
                targetAppLabel = "Photos",
                posX = -148f,
                posY = -110f,
                posZ = 22f
            ),
            PlaybookNode(
                id = "med_2",
                type = PlaybookNodeType.SWIPE_SCROLL,
                title = "Pick Top 5 Shots",
                description = "Sweep carousel and flag sharpest high-contrast frames",
                targetAppLabel = "Photos",
                inputValue = "select:top_5_sharp",
                posX = -48f,
                posY = -28f,
                posZ = 56f
            ),
            PlaybookNode(
                id = "med_3",
                type = PlaybookNodeType.AI_REASONING,
                title = "Draft Reel Caption",
                description = "Generate concise hook, alt-text accessibility descriptions, and tags",
                targetAppLabel = "AI Studio",
                posX = 48f,
                posY = 38f,
                posZ = 66f
            ),
            PlaybookNode(
                id = "med_4",
                type = PlaybookNodeType.ASSERT_CONDITION,
                title = "Archive to Drive",
                description = "Confirm lossless backup uploaded to cloud folder",
                targetPackage = "com.google.android.apps.docs",
                targetAppLabel = "Drive",
                posX = 140f,
                posY = 98f,
                posZ = 34f
            ),
            PlaybookNode(
                id = "med_5",
                type = PlaybookNodeType.TAP_ELEMENT,
                title = "Stage Share Sheet",
                description = "Open system share composer pre-filled with caption draft",
                targetAppLabel = "Share",
                posX = -10f,
                posY = 148f,
                posZ = 44f
            )
        ),
        edges = listOf(
            PlaybookEdge(fromNodeId = "med_1", toNodeId = "med_2"),
            PlaybookEdge(fromNodeId = "med_2", toNodeId = "med_3"),
            PlaybookEdge(fromNodeId = "med_3", toNodeId = "med_4"),
            PlaybookEdge(fromNodeId = "med_4", toNodeId = "med_5")
        )
    )

    val ALL: List<Playbook> = listOf(
        MORNING_COMMUTE_BRIEFING,
        CROSS_APP_PRICE_WATCH,
        MEETING_NOTES_TO_ACTIONS,
        RECEIPT_TO_EXPENSE_SHEET,
        FOCUS_MODE_SMART_REPLY,
        PHOTO_BACKUP_REEL_STUDIO,
        FOOD_DELIVERY,
        SOCIAL_AI_CURATOR,
        SYSTEM_HEALTH_BACKUP,
        Playbook(
            id = "playbook_gemini_web_sync",
            name = "Gemini Web MCP Auto-Connect & Clean",
            description = "Deletes stale remote connectors, opens Gemini Web, pastes live HTTPS MCP URL, and auto-approves all permissions.",
            category = "Productivity",
            emoji = "✨",
            appBadges = listOf("Chrome", "Gemini Web", "Remote MCP", "Accessibility"),
            accentColorHex = 0xFF3B82F6,
            estimatedDurationSec = 9,
            isMultiApp = true,
            nodes = listOf(
                PlaybookNode(
                    id = "gem_1",
                    type = PlaybookNodeType.LAUNCH_APP,
                    title = "Launch Gemini Web",
                    description = "Open extensions management page in browser",
                    targetPackage = "com.android.chrome",
                    targetAppLabel = "Chrome",
                    posX = -120f,
                    posY = -100f,
                    posZ = 20f
                ),
                PlaybookNode(
                    id = "gem_2",
                    type = PlaybookNodeType.TAP_ELEMENT,
                    title = "Clean Old Connector",
                    description = "Detect and delete previous stale MCP connector if present",
                    targetAppLabel = "Gemini Web",
                    targetSelector = "Remote MCP",
                    posX = -30f,
                    posY = -30f,
                    posZ = 45f
                ),
                PlaybookNode(
                    id = "gem_3",
                    type = PlaybookNodeType.TYPE_TEXT,
                    title = "Paste Live HTTPS MCP URL",
                    description = "Enter connector name and paste universal HTTPS URL into endpoint field",
                    targetAppLabel = "Gemini Web",
                    targetSelector = "Add connector",
                    inputValue = "universal_mcp_url",
                    posX = 60f,
                    posY = 40f,
                    posZ = 65f
                ),
                PlaybookNode(
                    id = "gem_4",
                    type = PlaybookNodeType.TAP_ELEMENT,
                    title = "Approve All Permissions",
                    description = "Tap Connect and auto-click 'Allow all permissions'",
                    targetAppLabel = "Gemini Web",
                    targetSelector = "Allow all permissions",
                    posX = 130f,
                    posY = 110f,
                    posZ = 40f
                )
            ),
            edges = listOf(
                PlaybookEdge(fromNodeId = "gem_1", toNodeId = "gem_2"),
                PlaybookEdge(fromNodeId = "gem_2", toNodeId = "gem_3"),
                PlaybookEdge(fromNodeId = "gem_3", toNodeId = "gem_4")
            )
        ),
        Playbook(
            id = "playbook_claude_web_sync",
            name = "Claude.ai MCP Auto-Connect & Clean",
            description = "Deletes stale remote connectors, opens Claude.ai custom connectors modal, pastes live HTTPS MCP URL, and grants access.",
            category = "Productivity",
            emoji = "🧠",
            appBadges = listOf("Chrome", "Claude.ai", "Remote MCP", "Accessibility"),
            accentColorHex = 0xFF8B5CF6,
            estimatedDurationSec = 9,
            isMultiApp = true,
            nodes = listOf(
                PlaybookNode(
                    id = "cld_1",
                    type = PlaybookNodeType.LAUNCH_APP,
                    title = "Launch Claude.ai Connectors",
                    description = "Open custom connectors modal in browser",
                    targetPackage = "com.android.chrome",
                    targetAppLabel = "Chrome",
                    posX = -120f,
                    posY = -100f,
                    posZ = 20f
                ),
                PlaybookNode(
                    id = "cld_2",
                    type = PlaybookNodeType.TAP_ELEMENT,
                    title = "Clean Old Connector",
                    description = "Detect and delete previous stale MCP connector if present",
                    targetAppLabel = "Claude.ai",
                    targetSelector = "Remote MCP",
                    posX = -30f,
                    posY = -30f,
                    posZ = 45f
                ),
                PlaybookNode(
                    id = "cld_3",
                    type = PlaybookNodeType.TYPE_TEXT,
                    title = "Paste Live HTTPS MCP URL",
                    description = "Enter connector name and paste universal HTTPS URL into endpoint field",
                    targetAppLabel = "Claude.ai",
                    targetSelector = "Add custom connector",
                    inputValue = "universal_mcp_url",
                    posX = 60f,
                    posY = 40f,
                    posZ = 65f
                ),
                PlaybookNode(
                    id = "cld_4",
                    type = PlaybookNodeType.TAP_ELEMENT,
                    title = "Approve Permissions",
                    description = "Tap Connect and auto-click 'Allow all permissions'",
                    targetAppLabel = "Claude.ai",
                    targetSelector = "Allow all permissions",
                    posX = 130f,
                    posY = 110f,
                    posZ = 40f
                )
            ),
            edges = listOf(
                PlaybookEdge(fromNodeId = "cld_1", toNodeId = "cld_2"),
                PlaybookEdge(fromNodeId = "cld_2", toNodeId = "cld_3"),
                PlaybookEdge(fromNodeId = "cld_3", toNodeId = "cld_4")
            )
        )
    )

    val MULTI_APP: List<Playbook>
        get() = ALL.filter { it.isMultiApp }

    val CATEGORIES: List<String> = listOf(
        "All",
        "Multi-App",
        "Productivity",
        "E-Commerce",
        "Media",
        "Diagnostics"
    )

    fun filterByCategory(category: String): List<Playbook> = when (category) {
        "All" -> ALL
        "Multi-App" -> ALL.filter { it.isMultiApp }
        else -> ALL.filter { it.category.equals(category, ignoreCase = true) }
    }
}
