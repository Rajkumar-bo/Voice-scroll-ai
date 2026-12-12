package com.example.mcp

import com.example.data.McpToolDescriptor
import com.example.data.ToolCategory

/**
 * Authoritative catalog of on-device Android Remote Control MCP tools.
 * Each tool exposes a standard JSON Schema input definition for Claude, ChatGPT, Gemini, and Cursor.
 */
object McpToolRegistry {

    val allTools: List<McpToolDescriptor> = listOf(
        McpToolDescriptor(
            name = "read_screen",
            title = "Read Compact Screen Tree",
            description = "Captures a token-optimized UI hierarchy of the active Android screen with @nodeIds, labels, bounds centers [x,y], and interactive flags. Automatically applies Privacy Mode PII redaction.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"mode":{"type":"string","enum":["aggressive","balanced","detailed"],"description":"Optional override for token compression level"}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "tap",
            title = "Tap Element or Coordinates",
            description = "Taps a UI element by @nodeId (e.g. \"@4\"), visible text/label, or exact screen coordinates (x, y).",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"Node reference like @4 or visible label/text"},"x":{"type":"number","description":"X pixel coordinate"},"y":{"type":"number","description":"Y pixel coordinate"}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1"}"""
        ),
        McpToolDescriptor(
            name = "long_press",
            title = "Long Press",
            description = "Performs a long press gesture (700ms default) on a @nodeId, text label, or (x, y) coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"Node reference or visible text"},"x":{"type":"number"},"y":{"type":"number"},"duration_ms":{"type":"integer","default":700}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1","duration_ms":700}"""
        ),
        McpToolDescriptor(
            name = "swipe",
            title = "Swipe Gesture",
            description = "Swipes in a cardinal direction (up, down, left, right) or between explicit start and end coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"direction":{"type":"string","enum":["up","down","left","right"]},"start_x":{"type":"number"},"start_y":{"type":"number"},"end_x":{"type":"number"},"end_y":{"type":"number"},"duration_ms":{"type":"integer","default":320}},"additionalProperties":false}""",
            sampleArgsJson = """{"direction":"up"}"""
        ),
        McpToolDescriptor(
            name = "scroll",
            title = "Scroll Container",
            description = "Scrolls the primary scrollable list or page on screen forward (down) or backward (up).",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"direction":{"type":"string","enum":["down","up","forward","backward"],"default":"down"}},"additionalProperties":false}""",
            sampleArgsJson = """{"direction":"down"}"""
        ),
        McpToolDescriptor(
            name = "type_text",
            title = "Type Text (Privacy-Aware)",
            description = "Enters text into the focused input or specified @nodeId/label. Any Privacy Mode placeholders like [EMAIL_1] are locally restored to real values before typing.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string","description":"Text to enter"},"target":{"type":"string","description":"Optional @nodeId or label of target input"},"clear_first":{"type":"boolean","default":true}},"required":["text"],"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Hello from Remote MCP","clear_first":true}"""
        ),
        McpToolDescriptor(
            name = "take_screenshot",
            title = "Capture Screenshot",
            description = "Captures a compressed JPEG screenshot of the current display (Android 11+ Accessibility Service).",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"quality":{"type":"integer","minimum":25,"maximum":90,"default":55}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "press_back",
            title = "Navigate Back",
            description = "Triggers the Android system Back action.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "press_home",
            title = "Go to Home Screen",
            description = "Returns the device to the Android Home launcher.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "press_recents",
            title = "Open Recent Apps",
            description = "Opens the Android Overview / Recent Apps switcher.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "open_notifications",
            title = "Open Notification Shade",
            description = "Expands the Android status bar notification shade or quick settings panel.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"quick_settings":{"type":"boolean","default":false}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "list_installed_apps",
            title = "List Launchable Apps",
            description = "Lists installed launchable Android applications with display names and package IDs. Supports optional search filter.",
            category = ToolCategory.APPS,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Optional substring filter"}},"additionalProperties":false}""",
            sampleArgsJson = """{"query":""}"""
        ),
        McpToolDescriptor(
            name = "launch_app",
            title = "Launch Application",
            description = "Launches an installed app by exact package name or fuzzy application display name (e.g. \"Settings\", \"Chrome\", \"Calculator\").",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"app":{"type":"string","description":"Package name or app display name"}},"required":["app"],"additionalProperties":false}""",
            sampleArgsJson = """{"app":"Settings"}"""
        ),
        McpToolDescriptor(
            name = "open_url",
            title = "Open URL in Browser",
            description = "Opens an HTTP/HTTPS URL on the device using the default browser or matching app handler.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"url":{"type":"string","description":"Valid http:// or https:// URL"}},"required":["url"],"additionalProperties":false}""",
            sampleArgsJson = """{"url":"https://developer.android.com"}"""
        ),
        McpToolDescriptor(
            name = "get_device_info",
            title = "Device Telemetry & Status",
            description = "Returns device model, Android API level, battery percentage & charging status, display size, Wi-Fi IP, and active foreground app package.",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "get_notifications",
            title = "Read Active Notifications",
            description = "Returns active device notifications (requires Notification Access enabled). Automatically redacts PII when Privacy Mode is on.",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"limit":{"type":"integer","default":15}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "clipboard_control",
            title = "Clipboard Read / Write",
            description = "Reads current clipboard text (PII redacted) or sets clipboard text (with Privacy Mode placeholder restoration).",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["get","set"],"default":"get"},"text":{"type":"string","description":"Text to write when action=set"}},"additionalProperties":false}""",
            sampleArgsJson = """{"action":"get"}"""
        ),
        McpToolDescriptor(
            name = "volume_control",
            title = "Audio Volume Control",
            description = "Gets current media/ring/alarm volume levels or sets media volume percentage (0-100).",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["get","set"],"default":"get"},"level_percent":{"type":"integer","minimum":0,"maximum":100}},"additionalProperties":false}""",
            sampleArgsJson = """{"action":"get"}"""
        )
    )

    fun findByName(name: String): McpToolDescriptor? = allTools.firstOrNull { it.name == name }
}
