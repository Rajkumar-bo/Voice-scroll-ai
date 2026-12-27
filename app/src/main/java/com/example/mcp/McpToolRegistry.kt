package com.example.mcp

import com.example.data.McpToolDescriptor
import com.example.data.ToolCategory

/**
 * Complete Android Remote Control MCP tool catalog.
 * Exposes standard JSON Schema input definitions for Claude, ChatGPT, Gemini, and Cursor.
 */
object McpToolRegistry {

    val allTools: List<McpToolDescriptor> = listOf(
        // ==================== SCREEN & LIVE INTERACTION (25 tools) ====================
        McpToolDescriptor(
            name = "batch_actions",
            title = "Batch UI Actions (Multi-Step Single Round-Trip)",
            description = "FASTEST MULTI-STEP EXECUTION: Executes up to 12 UI actions sequentially on-device in ONE single MCP round-trip with smart event-driven UI settle between steps (eliminating multi-second cloud LLM round-trips between steps). Supported step actions: click, tap, double_tap, long_press, swipe, fling, type, clear_text, key, scroll, back, home, launch_app, wait, wait_for. Returns per-step results plus the final compact live screen state.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"steps":{"type":"array","minItems":1,"maxItems":12,"description":"Ordered list of UI actions to run on-device","items":{"type":"object","properties":{"action":{"type":"string","enum":["click","tap","double_tap","long_press","swipe","fling","type","clear_text","key","scroll","back","home","launch_app","wait","wait_for"]},"target":{"type":"string","description":"@nodeId, visible text, content_desc, or view_id"},"text":{"type":"string","description":"Text to type, query for wait_for, or visible text to click"},"view_id":{"type":"string"},"app":{"type":"string","description":"App name or package for action=launch_app"},"direction":{"type":"string","enum":["up","down","left","right"]},"x":{"type":"number"},"y":{"type":"number"},"start_x":{"type":"number"},"start_y":{"type":"number"},"end_x":{"type":"number"},"end_y":{"type":"number"},"normalized":{"type":"boolean","default":false},"strategy":{"type":"string","enum":["auto","semantic","gesture"],"default":"auto"},"submit":{"type":"boolean","default":false},"clear_first":{"type":"boolean","default":true},"key":{"type":"string","description":"Key action for action=key (enter, search, paste, dismiss_keyboard)"},"duration_ms":{"type":"integer"},"timeout_ms":{"type":"integer","default":4000},"scroll_if_needed":{"type":"boolean","default":false}},"required":["action"]}},"stop_on_error":{"type":"boolean","default":true,"description":"Abort remaining steps if a step fails"},"settle_ms":{"type":"integer","default":160,"description":"Max UI settle wait in ms between steps"},"return_screen_state":{"type":"boolean","default":true,"description":"Include refreshed compact live screen tree at the end of the batch"}},"required":["steps"],"additionalProperties":false}""",
            sampleArgsJson = """{"steps":[{"action":"click","target":"Search"},{"action":"type","text":"weather","submit":true},{"action":"wait_for","text":"Forecast","timeout_ms":3000}],"return_screen_state":true}"""
        ),
        McpToolDescriptor(
            name = "accessibility_node_click",
            title = "Accessibility Node Click (Semantic + Gesture Fallback)",
            description = "Clicks, long-clicks, or double-taps an Android AccessibilityNodeInfo matched by @nodeId, visible text, content description, resource view_id, widget class, occurrence index, or (x, y) coordinates. Uses strategy='auto' by default (invokes semantic AccessibilityNodeInfo.ACTION_CLICK first, then automatically falls back to exact-center coordinate touch gesture injection), supports scroll_if_needed, and returns structured JSON telemetry with matched node metadata and strategy used.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"@nodeId (e.g. '@4'), visible text, content description, or resource view_id"},"text":{"type":"string","description":"Visible text substring or exact match"},"view_id":{"type":"string","description":"Android resource view_id (e.g. 'search_button')"},"content_desc":{"type":"string","description":"Accessibility content description to match"},"class_name":{"type":"string","description":"Optional widget class filter (e.g. 'Button', 'CheckBox')"},"index":{"type":"integer","default":0,"description":"Zero-based occurrence index when multiple nodes match"},"exact":{"type":"boolean","default":false,"description":"Require exact string match for text/view_id/content_desc"},"x":{"type":"number","description":"Optional hit-test X coordinate (pixels, or 0.0-1.0 if normalized=true)"},"y":{"type":"number","description":"Optional hit-test Y coordinate (pixels, or 0.0-1.0 if normalized=true)"},"normalized":{"type":"boolean","default":false,"description":"Interpret x/y as normalized [0.0-1.0] screen fractions"},"click_type":{"type":"string","enum":["click","long_click","double_tap"],"default":"click","description":"Type of click to perform"},"strategy":{"type":"string","enum":["auto","semantic","gesture"],"default":"auto","description":"auto = semantic ACTION_CLICK with coordinate touch fallback; semantic = AccessibilityNodeInfo action only; gesture = direct touch gesture injection"},"duration_ms":{"type":"integer","description":"Optional touch press duration in ms (default 80 for click, 700 for long_click)"},"scroll_if_needed":{"type":"boolean","default":false,"description":"Scroll the screen automatically if the node is not yet visible"},"scroll_direction":{"type":"string","enum":["down","up"],"default":"down"},"max_scrolls":{"type":"integer","default":5,"minimum":1,"maximum":10},"return_screen_state":{"type":"boolean","default":false,"description":"Wait briefly and return refreshed compact live screen elements"}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1","click_type":"click","strategy":"auto"}"""
        ),
        McpToolDescriptor(
            name = "inject_gesture",
            title = "Inject Touch Gesture (Tap, Swipe, Fling, Drag, Pinch, Multi-Touch)",
            description = "Injects real Android touch gestures via AccessibilityService.dispatchGesture. Supports tap, double_tap, long_press, swipe, fling, drag, pinch_in, pinch_out, and custom_path (single or up to 10-finger multi-touch strokes). Accepts @nodeId/text targets (including element-relative swipes inside a target's bounds or from_target->to_target), raw pixel coordinates, or normalized [0.0-1.0] screen coordinates, and returns structured JSON execution telemetry.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"gesture_type":{"type":"string","enum":["tap","double_tap","long_press","swipe","fling","drag","pinch_in","pinch_out","custom_path"],"description":"Gesture primitive to inject"},"target":{"type":"string","description":"@nodeId, visible text, or view_id — taps/presses/pinches at its center, or swipes/flings INSIDE its bounding box"},"from_target":{"type":"string","description":"Source @nodeId or label for swipe/drag"},"to_target":{"type":"string","description":"Destination @nodeId or label for swipe/drag"},"direction":{"type":"string","enum":["up","down","left","right"],"description":"Swipe/fling direction across screen or inside target bounds"},"distance_ratio":{"type":"number","default":0.65,"minimum":0.15,"maximum":0.92,"description":"Fraction of screen or target bounds covered by directional swipe/fling"},"x":{"type":"number","description":"X coordinate for tap, double_tap, long_press, pinch_in, pinch_out"},"y":{"type":"number","description":"Y coordinate for tap, double_tap, long_press, pinch_in, pinch_out"},"start_x":{"type":"number","description":"Start X for swipe/fling/drag"},"start_y":{"type":"number","description":"Start Y for swipe/fling/drag"},"end_x":{"type":"number","description":"End X for swipe/fling/drag"},"end_y":{"type":"number","description":"End Y for swipe/fling/drag"},"normalized":{"type":"boolean","default":false,"description":"When true, all coordinates (x, y, start/end, stroke points) are normalized [0.0-1.0] fractions of screen width/height"},"duration_ms":{"type":"integer","description":"Gesture duration in ms (defaults: tap=80, long_press=700, swipe=320, fling=120, drag=900, pinch=420)"},"hold_ms":{"type":"integer","default":400,"description":"Hold duration in ms before drag movement begins"},"span_px":{"type":"number","default":260,"description":"Finger travel span in pixels for pinch_in/pinch_out"},"strokes":{"type":"array","description":"Multi-stroke path list for gesture_type=custom_path (up to 10 fingers)","items":{"type":"object","properties":{"points":{"type":"array","items":{"type":"object","properties":{"x":{"type":"number"},"y":{"type":"number"}},"required":["x","y"]}},"start_time_ms":{"type":"integer","default":0},"duration_ms":{"type":"integer","default":300}},"required":["points"]}},"return_screen_state":{"type":"boolean","default":false,"description":"Wait briefly and include refreshed compact live screen elements"}},"required":["gesture_type"],"additionalProperties":false}""",
            sampleArgsJson = """{"gesture_type":"swipe","direction":"up","distance_ratio":0.65,"duration_ms":300}"""
        ),
        McpToolDescriptor(
            name = "live_screen_interact",
            title = "Live Screen Interact (Zero-Vision, Fast UI Automation)",
            description = "High-speed LIVE Android screen interaction without slow, token-heavy screenshots. Operates directly on the live UI tree with 0 vision credits and sub-50ms latency. In a single call, inspects live interactive elements AND optionally executes a live action (tap, click, type, scroll, back, wait_and_tap), returning updated live screen state immediately.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["inspect","tap","click","double_tap","long_press","type","scroll","back","wait_and_tap"],"default":"inspect","description":"Action to perform on live screen"},"target":{"type":"string","description":"@nodeId (e.g. '@4'), visible text/label, or resource ID"},"text":{"type":"string","description":"Text to type when action=type, or text query when action=wait_and_tap"},"direction":{"type":"string","enum":["up","down","left","right"],"default":"down","description":"Scroll direction when action=scroll"},"x":{"type":"number","description":"Optional exact X coordinate"},"y":{"type":"number","description":"Optional exact Y coordinate"},"submit":{"type":"boolean","default":false,"description":"Submit Enter/Search after typing"},"timeout_ms":{"type":"integer","default":4000,"description":"Timeout when action=wait_and_tap"}},"additionalProperties":false}""",
            sampleArgsJson = """{"action":"tap","target":"@1"}"""
        ),
        McpToolDescriptor(
            name = "click_live_node",
            title = "Click Live Node by Ref",
            description = "Instantly clicks a live UI element by its @nodeId reference (e.g. @1, @4) or visible text using smart accessibility node click with automatic touch fallback and live visual ripple feedback. Zero vision credits used.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"ref":{"type":"string","description":"Node reference like @1 or @4"},"target":{"type":"string","description":"Optional alias for ref (@nodeId, visible text, or view_id)"},"click_type":{"type":"string","enum":["tap","click","double_tap","long_press","long_click"],"default":"tap"},"strategy":{"type":"string","enum":["auto","semantic","gesture"],"default":"auto"}},"additionalProperties":false}""",
            sampleArgsJson = """{"ref":"@1","click_type":"tap","strategy":"auto"}"""
        ),
        McpToolDescriptor(
            name = "get_live_screen_state",
            title = "Get Live Screen Interactive Map",
            description = "Returns an instant structured map of all clickable, editable, and scrollable elements currently on the live screen with @nodeIds, bounding centers, text, and active foreground package. Takes ~25ms and consumes 0 vision credits.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"interactive_only":{"type":"boolean","default":true,"description":"Return only clickable/editable/actionable elements"}},"additionalProperties":false}""",
            sampleArgsJson = """{"interactive_only":true}"""
        ),
        McpToolDescriptor(
            name = "get_accessibility_visualizer",
            title = "Live Accessibility Node Hierarchy Visualizer",
            description = "Returns the complete live Accessibility node hierarchy (with parent_ref links, depth, exact screen bounds, widget classes, interactive flags, supported actions, and active windows) plus the live interactive Web Visualizer URL (/visualizer) and SSE stream endpoint (/api/accessibility/stream) so remote MCP clients can visually inspect and interact with Android UI elements.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"mode":{"type":"string","enum":["aggressive","balanced","detailed"],"default":"detailed","description":"Hierarchy detail level"},"all_windows":{"type":"boolean","default":true,"description":"Include dialogs, IME keyboard, overlays, and split-screen windows"},"max_nodes":{"type":"integer","default":360,"minimum":100,"maximum":800,"description":"Maximum UI nodes to include"}},"additionalProperties":false}""",
            sampleArgsJson = """{"mode":"detailed","all_windows":true}"""
        ),
        McpToolDescriptor(
            name = "read_screen",
            title = "Read Compact Screen Tree",
            description = "Captures a token-optimized UI hierarchy of the active Android screen (or all interactive windows) with @nodeIds, labels, bounds centers [x,y], and interactive flags. Applies Privacy Mode PII redaction.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"mode":{"type":"string","enum":["aggressive","balanced","detailed"],"description":"Optional override for token compression level"},"all_windows":{"type":"boolean","default":false,"description":"Include dialogs, IME keyboard, overlays, and split-screen windows"}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "inspect_node",
            title = "Inspect UI Node Details",
            description = "Returns deep AccessibilityNodeInfo metadata for a node matched by @nodeId, visible text, view_id, or (x, y) coordinates — including exact bounds, resource ID, flags, supported actions, parent, and children.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"@nodeId or label"},"text":{"type":"string","description":"Visible text or content description"},"view_id":{"type":"string","description":"Resource view ID substring"},"x":{"type":"integer","description":"Hit-test X coordinate"},"y":{"type":"integer","description":"Hit-test Y coordinate"}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1"}"""
        ),
        McpToolDescriptor(
            name = "list_windows",
            title = "List Interactive Windows",
            description = "Lists all currently visible Android interactive windows (application, dialogs, IME keyboard, system overlays, split-screen) with bounds and focus state.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "find_nodes",
            title = "Find UI Elements",
            description = "Searches the active screen hierarchy by visible text, content description, resource view ID, or widget class name and returns matching @nodeIds and coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string","description":"Text or content description to match"},"view_id":{"type":"string","description":"Resource view ID substring"},"class_name":{"type":"string","description":"Widget class filter (btn, input, txt, toggle)"},"exact":{"type":"boolean","default":false}},"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Search"}"""
        ),
        McpToolDescriptor(
            name = "wait_for_element",
            title = "Wait for UI Element",
            description = "Polls the screen until an element matching text or view_id appears (or times out), returning its @nodeId and coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string"},"view_id":{"type":"string"},"timeout_ms":{"type":"integer","default":5000}},"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Settings","timeout_ms":4000}"""
        ),
        McpToolDescriptor(
            name = "tap",
            title = "Tap Element or Coordinates",
            description = "Taps a UI element by @nodeId (e.g. \"@4\"), visible text/label, resource view_id, or screen coordinates (x, y) — supports normalized [0.0-1.0] coords and automatic semantic/gesture click strategies.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"Node reference like @4 or visible label/text"},"view_id":{"type":"string","description":"Optional Android resource view_id"},"x":{"type":"number","description":"X pixel coordinate (or 0.0-1.0 if normalized=true)"},"y":{"type":"number","description":"Y pixel coordinate (or 0.0-1.0 if normalized=true)"},"normalized":{"type":"boolean","default":false,"description":"Interpret x/y as normalized [0.0-1.0] screen coordinates"},"strategy":{"type":"string","enum":["auto","gesture","semantic"],"default":"auto","description":"Execution strategy: auto (motion-proof semantic ACTION_CLICK with live-tracked touch fallback), gesture (live-tracked touch injection), or semantic"}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1"}"""
        ),
        McpToolDescriptor(
            name = "double_tap",
            title = "Double Tap",
            description = "Performs a rapid double-tap gesture on a @nodeId, visible label, view_id, or (x, y) coordinates (pixel or normalized).",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string"},"view_id":{"type":"string"},"x":{"type":"number"},"y":{"type":"number"},"normalized":{"type":"boolean","default":false}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1"}"""
        ),
        McpToolDescriptor(
            name = "long_press",
            title = "Long Press",
            description = "Performs a long press gesture (700ms default) on a @nodeId, text label, view_id, or (x, y) coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"Node reference or visible text"},"view_id":{"type":"string"},"x":{"type":"number"},"y":{"type":"number"},"normalized":{"type":"boolean","default":false},"duration_ms":{"type":"integer","default":700},"strategy":{"type":"string","enum":["auto","gesture","semantic"],"default":"auto"}},"additionalProperties":false}""",
            sampleArgsJson = """{"target":"@1","duration_ms":700}"""
        ),
        McpToolDescriptor(
            name = "swipe",
            title = "Swipe Gesture",
            description = "Swipes in a cardinal direction (up, down, left, right) across the screen or inside a specific target element's bounds, between from_target/to_target nodes, or between explicit pixel/normalized start and end coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"direction":{"type":"string","enum":["up","down","left","right"]},"target":{"type":"string","description":"Optional @nodeId or label to swipe inside that element's bounds (e.g. carousel, card, slider)"},"from_target":{"type":"string","description":"Optional source @nodeId or label"},"to_target":{"type":"string","description":"Optional destination @nodeId or label"},"distance_ratio":{"type":"number","default":0.65,"minimum":0.15,"maximum":0.92,"description":"Fraction of screen or element bounds to swipe"},"start_x":{"type":"number"},"start_y":{"type":"number"},"end_x":{"type":"number"},"end_y":{"type":"number"},"normalized":{"type":"boolean","default":false,"description":"Interpret start/end coordinates as normalized [0.0-1.0] screen fractions"},"duration_ms":{"type":"integer","default":320}},"additionalProperties":false}""",
            sampleArgsJson = """{"direction":"up"}"""
        ),
        McpToolDescriptor(
            name = "drag_and_drop",
            title = "Drag and Drop",
            description = "Presses and drags from a source @nodeId/coordinates to a destination @nodeId/coordinates (reorder items, move sliders, rearrange icons).",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"from_target":{"type":"string"},"to_target":{"type":"string"},"start_x":{"type":"number"},"start_y":{"type":"number"},"end_x":{"type":"number"},"end_y":{"type":"number"},"duration_ms":{"type":"integer","default":900}},"additionalProperties":false}""",
            sampleArgsJson = """{"start_x":200,"start_y":600,"end_x":800,"end_y":600}"""
        ),
        McpToolDescriptor(
            name = "pinch_zoom",
            title = "Pinch Zoom (Multi-Touch)",
            description = "Performs a two-finger pinch-in or pinch-out zoom gesture on maps, photos, or web views.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"mode":{"type":"string","enum":["in","out"],"default":"in"},"x":{"type":"number"},"y":{"type":"number"},"span_px":{"type":"number","default":260}},"additionalProperties":false}""",
            sampleArgsJson = """{"mode":"in"}"""
        ),
        McpToolDescriptor(
            name = "simulate_gesture",
            title = "Simulate Custom Gesture Path",
            description = "Dispatches arbitrary single-finger polyline paths or synchronized multi-touch strokes (curved swipes, pattern paths, multi-finger swipes) through the AccessibilityService.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"strokes":{"type":"array","description":"List of touch strokes (up to 10 fingers)","items":{"type":"object","properties":{"points":{"type":"array","items":{"type":"object","properties":{"x":{"type":"number"},"y":{"type":"number"}},"required":["x","y"]}},"start_time_ms":{"type":"integer","default":0},"duration_ms":{"type":"integer","default":300}},"required":["points"]}}},"required":["strokes"],"additionalProperties":false}""",
            sampleArgsJson = """{"strokes":[{"points":[{"x":300,"y":900},{"x":540,"y":600},{"x":780,"y":900}],"start_time_ms":0,"duration_ms":450}]}"""
        ),
        McpToolDescriptor(
            name = "perform_node_action",
            title = "Perform Semantic Node Action",
            description = "Executes a direct AccessibilityNodeInfo action (click, long_click, focus, clear_focus, scroll_forward, scroll_backward, expand, collapse, dismiss, set_progress) on a target node without synthetic touch injection.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["click","long_click","focus","clear_focus","scroll_forward","scroll_backward","expand","collapse","dismiss","set_progress"]},"target":{"type":"string","description":"@nodeId, visible text, or resource ID"},"x":{"type":"integer"},"y":{"type":"integer"},"progress":{"type":"number","description":"Progress value when action=set_progress"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"click","target":"@1"}"""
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
            name = "scroll_to_text",
            title = "Scroll Until Text Found",
            description = "Automatically scrolls repeatedly until an element containing the specified text becomes visible, returning its @nodeId and coordinates.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string","description":"Visible text to scroll to"},"direction":{"type":"string","enum":["down","up"],"default":"down"},"max_scrolls":{"type":"integer","default":6}},"required":["text"],"additionalProperties":false}""",
            sampleArgsJson = """{"text":"About phone","direction":"down"}"""
        ),
        McpToolDescriptor(
            name = "type_text",
            title = "Type Text (Privacy-Aware)",
            description = "Enters text into the focused input or specified @nodeId/label (supports Chrome/WebView inputs via clipboard-paste fallback). Privacy Mode placeholders like [EMAIL_1] are locally restored before typing.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string","description":"Text to enter"},"target":{"type":"string","description":"Optional @nodeId or label of target input"},"clear_first":{"type":"boolean","default":true},"submit":{"type":"boolean","default":false,"description":"Automatically press Enter/Search/Go after typing"}},"required":["text"],"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Hello from Remote MCP","clear_first":true,"submit":false}"""
        ),
        McpToolDescriptor(
            name = "clear_text",
            title = "Clear Input Field",
            description = "Clears all text from the focused input field or specified @nodeId/label.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","description":"Optional @nodeId or label of input"}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "press_key_action",
            title = "Keyboard / Edit Action",
            description = "Performs an IME or text edit action on the focused field: enter/submit/search, copy, paste, cut, select_all, or dismiss_keyboard.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["enter","submit","search","paste","copy","cut","select_all","dismiss_keyboard"],"default":"enter"},"target":{"type":"string"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"enter"}"""
        ),
        McpToolDescriptor(
            name = "take_screenshot",
            title = "Capture Screenshot (High-Credit Fallback Only)",
            description = "SECONDARY FALLBACK ONLY: Captures a JPEG image of the screen. CAUTION: Consumes high vision credits/tokens and takes 2-4 seconds. For all interactive tasks, ALWAYS prefer live_screen_interact, read_screen, click_live_node, and tap, which execute live on the accessibility tree with 0 vision credits in <50ms.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"quality":{"type":"integer","minimum":25,"maximum":90,"default":55,"description":"JPEG compression quality (25-90)"}},"additionalProperties":false}""",
            sampleArgsJson = """{"quality":55}"""
        ),

        // ==================== BROWSER CONTROL (6 tools) ====================
        McpToolDescriptor(
            name = "browser_list_browsers",
            title = "List Installed Browsers & Active Tab App",
            description = "Lists all installed Android web browsers (Chrome, Firefox, Edge, Brave, Samsung Internet, Opera, DuckDuckGo, etc.), which one is the system default, and whether a browser is currently open in the foreground.",
            category = ToolCategory.BROWSER,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "browser_open",
            title = "Open URL in Browser (or Current Tab)",
            description = "Opens a website URL or search query in Chrome, Firefox, Edge, Brave, Samsung Internet, or default browser. Set in_current_tab=true to navigate directly inside the currently open browser tab.",
            category = ToolCategory.BROWSER,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"url":{"type":"string","description":"Website URL (e.g. https://github.com or github.com) or search terms"},"browser":{"type":"string","default":"default","description":"Optional browser choice: default, chrome, firefox, edge, brave, samsung, opera, duckduckgo"},"in_current_tab":{"type":"boolean","default":false,"description":"When true and a browser is active, navigates inside the current tab's address bar"}},"required":["url"],"additionalProperties":false}""",
            sampleArgsJson = """{"url":"https://developer.android.com","browser":"default","in_current_tab":false}"""
        ),
        McpToolDescriptor(
            name = "browser_read_page",
            title = "Read Active Browser Page & Controls",
            description = "Inspects the currently open Android browser across all windows: extracts the active URL from the address bar, browser toolbar controls (back, tabs, menu, refresh), and structured web page elements (links, buttons, inputs, headings, text) with @nodeIds.",
            category = ToolCategory.BROWSER,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"max_elements":{"type":"integer","minimum":30,"maximum":600,"default":260,"description":"Maximum web page elements to return"},"include_links_only":{"type":"boolean","default":false,"description":"Return only clickable links, buttons, and form inputs"}},"additionalProperties":false}""",
            sampleArgsJson = """{"max_elements":260,"include_links_only":false}"""
        ),
        McpToolDescriptor(
            name = "browser_navigate_bar",
            title = "Type & Navigate in Browser Address Bar",
            description = "Focuses the active browser's address bar (Chrome Omnibox / Firefox / Samsung Internet), enters a URL or search query, and submits Go/Enter in the current tab.",
            category = ToolCategory.BROWSER,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"query_or_url":{"type":"string","description":"URL (e.g. wikipedia.org) or search query"},"submit":{"type":"boolean","default":true,"description":"Press Go/Enter automatically after entering text"}},"required":["query_or_url"],"additionalProperties":false}""",
            sampleArgsJson = """{"query_or_url":"https://news.ycombinator.com","submit":true}"""
        ),
        McpToolDescriptor(
            name = "browser_action",
            title = "Browser Toolbar, Tabs & Page Actions",
            description = "Controls browser navigation, tabs, menus, and scrolling: back, forward, refresh, new_tab, switch_tabs, close_tab, find_in_page, desktop_site, bookmarks, history, downloads, scroll_down, scroll_up, scroll_top, scroll_bottom.",
            category = ToolCategory.BROWSER,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["back","forward","refresh","new_tab","switch_tabs","close_tab","find_in_page","desktop_site","bookmarks","history","downloads","scroll_down","scroll_up","scroll_top","scroll_bottom"],"description":"Browser action to execute"},"find_text":{"type":"string","description":"Text to search when action=find_in_page"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"scroll_down"}"""
        ),
        McpToolDescriptor(
            name = "browser_interact",
            title = "Click Links or Fill Web Form Inputs",
            description = "Interacts reliably with web links, buttons, and HTML form inputs inside Chrome/WebView: click, scroll_to_and_click, long_click, fill (with clipboard-paste fallback + optional submit), clear, or submit.",
            category = ToolCategory.BROWSER,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["click","scroll_to_and_click","long_click","fill","clear","submit"],"default":"click"},"target":{"type":"string","description":"@nodeId from browser_read_page or visible link/button/input text"},"text":{"type":"string","description":"Text to enter when action=fill"},"clear_first":{"type":"boolean","default":true},"submit":{"type":"boolean","default":false,"description":"Press Enter/Search after action=fill"},"x":{"type":"number"},"y":{"type":"number"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"click","target":"@1"}"""
        ),

        // ==================== SYSTEM & NAVIGATION (10 tools) ====================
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
            description = "Expands the Android status bar notification shade or Quick Settings panel.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"quick_settings":{"type":"boolean","default":false}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "dismiss_notification_shade",
            title = "Close Notification Shade",
            description = "Collapses the expanded Android notification shade or Quick Settings drawer (Android 12+).",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "lock_screen",
            title = "Lock Device Screen",
            description = "Immediately locks the Android display (Android 9+ Accessibility Service).",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "open_power_dialog",
            title = "Open Power Menu",
            description = "Opens the system Power / Restart / Emergency dialog.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "toggle_split_screen",
            title = "Toggle Split Screen",
            description = "Toggles Android multi-window split-screen mode for the active app.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "open_system_settings",
            title = "Open Android Settings Panel",
            description = "Jumps directly to a specific Android Settings screen (wifi, bluetooth, display, sound, battery, apps, location, accessibility, notifications, security, storage, developer, main).",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"section":{"type":"string","enum":["main","wifi","bluetooth","display","sound","battery","apps","location","accessibility","notifications","security","date","airplane","storage","developer"],"default":"main"}},"additionalProperties":false}""",
            sampleArgsJson = """{"section":"wifi"}"""
        ),
        McpToolDescriptor(
            name = "wait_delay",
            title = "Wait / Pause Automation",
            description = "Pauses for duration_ms (100 to 15000ms) to allow animations, app launches, or web pages to settle.",
            category = ToolCategory.SYSTEM,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"duration_ms":{"type":"integer","minimum":100,"maximum":15000,"default":1000}},"additionalProperties":false}""",
            sampleArgsJson = """{"duration_ms":1000}"""
        ),

        // ==================== APPS, INTENTS & ACTIONS (12 tools) ====================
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
            description = "Launches an installed app by exact package name or fuzzy display name (e.g. \"Settings\", \"Chrome\", \"WhatsApp\", \"YouTube\").",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"app":{"type":"string","description":"Package name or app display name"}},"required":["app"],"additionalProperties":false}""",
            sampleArgsJson = """{"app":"Settings"}"""
        ),
        McpToolDescriptor(
            name = "get_current_app",
            title = "Get Active Foreground App",
            description = "Returns the package name and display label of the currently active foreground Android app.",
            category = ToolCategory.APPS,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "open_app_info",
            title = "Open App Info Settings",
            description = "Opens Android App Info page for an app (view permissions, battery usage, clear cache, or force stop).",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"app":{"type":"string","description":"Package name or display name"}},"required":["app"],"additionalProperties":false}""",
            sampleArgsJson = """{"app":"Settings"}"""
        ),
        McpToolDescriptor(
            name = "open_url",
            title = "Open URL in Browser",
            description = "Opens an HTTP/HTTPS URL on the device using the default browser or matching app link handler.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"url":{"type":"string","description":"Valid http:// or https:// URL"}},"required":["url"],"additionalProperties":false}""",
            sampleArgsJson = """{"url":"https://developer.android.com"}"""
        ),
        McpToolDescriptor(
            name = "web_search",
            title = "Run Web Search",
            description = "Opens a Google web search query directly in the device's default browser.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Search query text"}},"required":["query"],"additionalProperties":false}""",
            sampleArgsJson = """{"query":"weather today"}"""
        ),
        McpToolDescriptor(
            name = "open_maps",
            title = "Open Maps / Navigate",
            description = "Opens Google Maps (or default maps app) to search for a place, landmark, address, or coordinates.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Place name, address, or lat,lng"}},"required":["query"],"additionalProperties":false}""",
            sampleArgsJson = """{"query":"nearest coffee shop"}"""
        ),
        McpToolDescriptor(
            name = "dial_number",
            title = "Open Phone Dialer",
            description = "Opens the Android Phone dialer pre-filled with the given phone number (supports Privacy Mode restoration).",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"phone":{"type":"string","description":"Phone number to dial"}},"required":["phone"],"additionalProperties":false}""",
            sampleArgsJson = """{"phone":"+14155550100"}"""
        ),
        McpToolDescriptor(
            name = "compose_sms",
            title = "Compose SMS Message",
            description = "Opens the default Messages app pre-filled with recipient phone number and message text.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"to":{"type":"string","description":"Recipient phone number"},"body":{"type":"string","description":"Message text"}},"required":["to","body"],"additionalProperties":false}""",
            sampleArgsJson = """{"to":"+14155550100","body":"On my way!"}"""
        ),
        McpToolDescriptor(
            name = "compose_email",
            title = "Compose Email",
            description = "Opens the email app pre-filled with recipient address, subject, and message body.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"to":{"type":"string"},"subject":{"type":"string"},"body":{"type":"string"}},"required":["to"],"additionalProperties":false}""",
            sampleArgsJson = """{"to":"hello@example.com","subject":"Quick update","body":"Sent via Remote MCP"}"""
        ),
        McpToolDescriptor(
            name = "share_text",
            title = "Open Android Share Sheet",
            description = "Opens the native Android Share sheet with text/links so you can send to WhatsApp, Telegram, Slack, Notes, etc.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string"},"subject":{"type":"string"}},"required":["text"],"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Shared from Remote MCP"}"""
        ),
        McpToolDescriptor(
            name = "set_alarm_or_timer",
            title = "Set Alarm or Countdown Timer",
            description = "Creates an Android alarm (hour/minute) or countdown timer (seconds) in the Clock app.",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"type":{"type":"string","enum":["timer","alarm"],"default":"timer"},"seconds":{"type":"integer","description":"Countdown duration in seconds (for timer)"},"hour":{"type":"integer","minimum":0,"maximum":23,"description":"24-hour clock hour (for alarm)"},"minute":{"type":"integer","minimum":0,"maximum":59,"default":0},"label":{"type":"string","default":"Remote MCP"},"skip_ui":{"type":"boolean","default":false}},"additionalProperties":false}""",
            sampleArgsJson = """{"type":"timer","seconds":300,"label":"Tea Timer"}"""
        ),

        // ==================== DEVICE, MEDIA & HARDWARE (9 tools) ====================
        McpToolDescriptor(
            name = "get_device_info",
            title = "Device Telemetry & Status",
            description = "Returns device model, Android version, battery %, charging state, RAM/storage, network type, ringer mode, foreground app, IP, and live tunnel URL.",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "get_notifications",
            title = "Read Active Notifications",
            description = "Returns active device notifications with their keys, app names, titles, and bodies (PII redacted when Privacy Mode is on).",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"limit":{"type":"integer","default":15}},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "dismiss_notification",
            title = "Dismiss Notifications",
            description = "Dismisses a specific notification by key (from get_notifications) or clears all dismissible notifications with all=true.",
            category = ToolCategory.DEVICE,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"key":{"type":"string","description":"Notification key from get_notifications"},"all":{"type":"boolean","default":false}},"additionalProperties":false}""",
            sampleArgsJson = """{"all":true}"""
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
            title = "Audio Volume & Ringer Mode",
            description = "Gets or sets volume percentage for music, ring, alarm, notification, or call streams, mutes/unmutes, or switches ringer mode (normal/vibrate/silent).",
            category = ToolCategory.DEVICE,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["get","set","mute","unmute"],"default":"get"},"stream":{"type":"string","enum":["music","ring","alarm","notification","call"],"default":"music"},"level_percent":{"type":"integer","minimum":0,"maximum":100},"ringer_mode":{"type":"string","enum":["normal","vibrate","silent"]}},"additionalProperties":false}""",
            sampleArgsJson = """{"action":"get"}"""
        ),
        McpToolDescriptor(
            name = "media_control",
            title = "Media Playback Controls",
            description = "Controls active media playback (Spotify, YouTube, Podcasts, Music): play_pause, play, pause, next, previous, or stop.",
            category = ToolCategory.DEVICE,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"command":{"type":"string","enum":["play_pause","play","pause","next","previous","stop"],"default":"play_pause"}},"required":["command"],"additionalProperties":false}""",
            sampleArgsJson = """{"command":"play_pause"}"""
        ),
        McpToolDescriptor(
            name = "toggle_flashlight",
            title = "Flashlight / Torch Control",
            description = "Turns the device rear camera LED flashlight ON or OFF.",
            category = ToolCategory.DEVICE,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"enabled":{"type":"boolean","description":"true to turn ON, false to turn OFF"}},"required":["enabled"],"additionalProperties":false}""",
            sampleArgsJson = """{"enabled":true}"""
        ),
        McpToolDescriptor(
            name = "vibrate_device",
            title = "Vibrate / Haptic Alert",
            description = "Triggers a vibration alert on the phone (short, double, sos, or custom duration_ms).",
            category = ToolCategory.DEVICE,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"pattern":{"type":"string","enum":["short","double","sos"],"default":"short"},"duration_ms":{"type":"integer","minimum":50,"maximum":3000,"default":250}},"additionalProperties":false}""",
            sampleArgsJson = """{"pattern":"double"}"""
        ),
        McpToolDescriptor(
            name = "speak_text",
            title = "Speak Text Aloud (TTS)",
            description = "Speaks any message aloud through the phone speaker using on-device Android Text-to-Speech.",
            category = ToolCategory.DEVICE,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"text":{"type":"string","description":"Message to speak aloud"},"speech_rate":{"type":"number","minimum":0.5,"maximum":2.0,"default":1.0}},"required":["text"],"additionalProperties":false}""",
            sampleArgsJson = """{"text":"Remote MCP is ready."}"""
        ),

        // ==================== AUTONOMOUS GEMINI AI WORKFLOWS (5 tools) ====================
        McpToolDescriptor(
            name = "run_autonomous_workflow",
            title = "Run Autonomous Gemini Workflow",
            description = "Runs an on-device Firebase AI (Gemini) autonomous agent loop inside the MCP service to plan and execute a multi-step Android automation goal end-to-end, returning the full step trace and summary.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"goal":{"type":"string","description":"High-level Android automation goal for Gemini to plan and execute autonomously"},"max_steps":{"type":"integer","minimum":1,"maximum":12,"default":8,"description":"Maximum autonomous reasoning and tool steps"},"dry_run":{"type":"boolean","default":false,"description":"When true, generates a step-by-step execution plan without invoking device actions"}},"required":["goal"],"additionalProperties":false}""",
            sampleArgsJson = """{"goal":"Check battery level, network status, and active foreground app","max_steps":4,"dry_run":false}"""
        ),
        McpToolDescriptor(
            name = "start_background_workflow",
            title = "Start Background Gemini Workflow",
            description = "Launches an asynchronous autonomous Firebase AI (Gemini) workflow inside the MCP foreground service and immediately returns a run_id for polling with get_workflow_status.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"goal":{"type":"string","description":"High-level automation goal to run in the background"},"max_steps":{"type":"integer","minimum":1,"maximum":12,"default":8},"dry_run":{"type":"boolean","default":false}},"required":["goal"],"additionalProperties":false}""",
            sampleArgsJson = """{"goal":"Open Wi-Fi settings and verify current screen state","max_steps":6,"dry_run":false}"""
        ),
        McpToolDescriptor(
            name = "get_workflow_status",
            title = "Get Gemini Workflow Status",
            description = "Returns the live status, executed MCP steps, thoughts, and final summary for a specific autonomous Gemini workflow run_id (or lists recent runs when run_id is omitted).",
            category = ToolCategory.AI_AGENT,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"run_id":{"type":"string","description":"Optional workflow run_id returned by start_background_workflow or /agent/run"}},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "cancel_workflow",
            title = "Cancel Autonomous Workflow",
            description = "Cancels a running background Gemini autonomous workflow by run_id, or cancels all active workflows when run_id is omitted.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"run_id":{"type":"string","description":"Optional workflow run_id to cancel; omit to stop all active workflows"}},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "gemini_auto_connect_web",
            title = "Gemini Web Auto-Connect MCP",
            description = "Launches Gemini Web, deletes any stale previous remote connector, enters connector name and pastes the live universal HTTPS MCP URL, and auto-approves all permissions.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "claude_auto_connect_web",
            title = "Claude.ai Auto-Connect MCP",
            description = "Launches Claude.ai custom connector modal, deletes any stale previous remote connector, enters connector name and pastes the live universal HTTPS MCP URL, and grants access.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "gemini_analyze_screen",
            title = "Gemini Multimodal Screen Analysis",
            description = "Uses on-device Firebase AI (Gemini) to analyze the active Android screen hierarchy (and optional screenshot) to answer a question and recommend exact next MCP actions.",
            category = ToolCategory.AI_AGENT,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"question":{"type":"string","description":"Question or objective to evaluate on the active screen"},"include_screenshot":{"type":"boolean","default":false,"description":"Also capture and attach a compressed JPEG screenshot for multimodal vision reasoning"}},"additionalProperties":false}""",
            sampleArgsJson = """{"question":"What is currently on screen and what interactive actions are available?","include_screenshot":false}"""
        ),

        // ==================== WORKSPACE FILES, PROJECTS & SANDBOXED SHELL (11 tools) ====================
        McpToolDescriptor(
            name = "get_workspace_info",
            title = "Get On-Device Workspace Info",
            description = "Returns the persistent on-device Android project workspace root, free storage, existing project folders, supported scaffold templates, and available sandboxed shell commands.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "list_files",
            title = "List Workspace Files & Folders",
            description = "Lists files and directories inside the on-device project workspace (optionally recursively up to max_depth).",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","default":"","description":"Relative path inside workspace (empty for root)"},"recursive":{"type":"boolean","default":false},"max_depth":{"type":"integer","minimum":1,"maximum":8,"default":4},"include_hidden":{"type":"boolean","default":false}},"additionalProperties":false}""",
            sampleArgsJson = """{"path":"","recursive":true,"max_depth":3}"""
        ),
        McpToolDescriptor(
            name = "read_file",
            title = "Read Workspace File",
            description = "Reads a text (UTF-8, optional start_line/end_line range and line numbers) or binary (base64) file from the on-device project workspace.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative file path inside workspace"},"start_line":{"type":"integer","minimum":1},"end_line":{"type":"integer","minimum":1},"line_numbers":{"type":"boolean","default":false},"encoding":{"type":"string","enum":["utf8","base64"],"default":"utf8"}},"required":["path"],"additionalProperties":false}""",
            sampleArgsJson = """{"path":"my-app/README.md","line_numbers":true}"""
        ),
        McpToolDescriptor(
            name = "write_file",
            title = "Create or Write File",
            description = "Creates or overwrites (or appends to) a file inside the on-device Android project workspace, automatically creating parent directories.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative file path inside workspace (e.g. my-app/index.html)"},"content":{"type":"string","description":"UTF-8 text or base64 content to save"},"append":{"type":"boolean","default":false},"encoding":{"type":"string","enum":["utf8","base64"],"default":"utf8"},"create_parents":{"type":"boolean","default":true}},"required":["path","content"],"additionalProperties":false}""",
            sampleArgsJson = """{"path":"notes/hello.txt","content":"Created via Remote MCP on Android!"}"""
        ),
        McpToolDescriptor(
            name = "patch_file",
            title = "Patch / Edit File In Place",
            description = "Applies a surgical search-and-replace edit to an existing workspace file without rewriting the whole file.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative file path inside workspace"},"old_text":{"type":"string","description":"Exact text block to replace"},"new_text":{"type":"string","description":"Replacement text"},"replace_all":{"type":"boolean","default":false}},"required":["path","old_text","new_text"],"additionalProperties":false}""",
            sampleArgsJson = """{"path":"notes/hello.txt","old_text":"Created","new_text":"Updated"}"""
        ),
        McpToolDescriptor(
            name = "create_directory",
            title = "Create Folder (mkdir -p)",
            description = "Creates a directory and any missing parent folders inside the on-device project workspace.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative directory path to create (e.g. my-app/src/components)"}},"required":["path"],"additionalProperties":false}""",
            sampleArgsJson = """{"path":"my-app/src"}"""
        ),
        McpToolDescriptor(
            name = "delete_path",
            title = "Delete File or Folder",
            description = "Deletes a file or directory inside the on-device workspace (pass recursive=true for non-empty directories).",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","description":"Relative file or folder path to delete"},"recursive":{"type":"boolean","default":false}},"required":["path"],"additionalProperties":false}""",
            sampleArgsJson = """{"path":"notes/hello.txt","recursive":false}"""
        ),
        McpToolDescriptor(
            name = "search_files",
            title = "Search Project Files & Code",
            description = "Searches filenames (wildcards supported) and/or file contents (plain text or regex) across the on-device project workspace.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","default":"","description":"Relative starting folder"},"query":{"type":"string","description":"Text or regex to search inside files"},"name_pattern":{"type":"string","description":"Filename filter such as *.kt or *.js"},"regex":{"type":"boolean","default":false},"case_sensitive":{"type":"boolean","default":false},"max_results":{"type":"integer","minimum":1,"maximum":200,"default":60}},"additionalProperties":false}""",
            sampleArgsJson = """{"path":"","name_pattern":"*","query":"Hello"}"""
        ),
        McpToolDescriptor(
            name = "scaffold_project",
            title = "Create & Save App Project",
            description = "Scaffolds a complete multi-file app project on the phone in one call using a starter template (blank, web_app, android_kotlin, python_cli, node_express) and/or a custom files list.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"project_name":{"type":"string","description":"Folder name for the new project (e.g. my-notes-app)"},"template":{"type":"string","enum":["blank","web_app","android_kotlin","python_cli","node_express"],"default":"blank"},"files":{"type":"array","description":"Optional list of custom files to write inside the project","items":{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}}},"required":["project_name"],"additionalProperties":false}""",
            sampleArgsJson = """{"project_name":"demo-web-app","template":"web_app"}"""
        ),
        McpToolDescriptor(
            name = "export_project_zip",
            title = "Export Project ZIP to Downloads",
            description = "Packages a workspace project folder into a .zip archive and saves it directly into the phone's Downloads/RemoteMCP folder (zero storage permissions required).",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"path":{"type":"string","default":"","description":"Relative project folder path to zip (empty exports entire workspace)"},"archive_name":{"type":"string","description":"Optional custom zip filename"},"save_to_downloads":{"type":"boolean","default":true,"description":"Save directly into Android Downloads/RemoteMCP"}},"additionalProperties":false}""",
            sampleArgsJson = """{"path":"demo-web-app","save_to_downloads":true}"""
        ),
        McpToolDescriptor(
            name = "run_shell",
            title = "Run Workspace, /downloads & Termux Shell",
            description = "Executes POSIX shell commands across the on-device workspace AND read-only /downloads & /phone virtual mounts (ls, tree, pwd, cat, head, tail, wc, stat, mkdir, touch, cp, mv, rm, echo, find, grep, zip, unzip, sha256sum, du, df, uname, date, sort, diff, sed, awk, tar, etc.). Pass target='termux' or 'auto' to route whole-phone commands through the authenticated Termux loopback bridge.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"command":{"type":"string","description":"Command line or command name (supports && and ; chains, e.g. 'ls -la /downloads' or 'mkdir -p app/src && tree app')"},"args":{"type":"array","items":{"type":"string"},"description":"Optional explicit argument list when 'command' is a single binary/builtin name"},"cwd":{"type":"string","default":"","description":"Optional working directory (relative workspace path, '/downloads', or Termux path when target=termux)"},"target":{"type":"string","enum":["workspace","termux","auto"],"default":"workspace","description":"Execution target: built-in workspace+/downloads shell, whole-phone Termux bridge, or auto-detect"},"timeout_ms":{"type":"integer","minimum":1000,"maximum":60000,"default":15000}},"required":["command"],"additionalProperties":false}""",
            sampleArgsJson = """{"command":"ls -la /downloads && df"}"""
        ),
        McpToolDescriptor(
            name = "termux_status",
            title = "Whole-Phone Termux Bridge Status",
            description = "Checks whether Termux is installed, whether the authenticated 127.0.0.1 Termux Whole-Phone Shell Bridge is enabled and online, its latency, and whether ~/storage/downloads is ready.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "run_termux_shell",
            title = "Run Whole-Phone Termux Shell Command",
            description = "Runs a shell command across the whole phone inside the user's linked Termux environment (accessing ~/storage/downloads, /sdcard, python3, node, git, pkg, etc.) via the authenticated 127.0.0.1 loopback bridge. Requires Termux Bridge enabled on the dashboard.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"command":{"type":"string","description":"Shell command to execute in Termux (e.g. 'ls -la ~/storage/downloads')"},"cwd":{"type":"string","default":"","description":"Optional Termux working directory (defaults to ~)"},"timeout_ms":{"type":"integer","minimum":1000,"maximum":60000,"default":20000}},"required":["command"],"additionalProperties":false}""",
            sampleArgsJson = """{"command":"ls -la ~/storage/downloads"}"""
        ),
        McpToolDescriptor(
            name = "vfs_status",
            title = "Sandboxed VFS Mounts & Quota",
            description = "Returns mounted virtual file system volumes (/projects, /scratch, /exports, /snapshots), storage quota usage, snapshots, and recent VFS agent operations.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "vfs_batch_write",
            title = "Transactional Batch Write Files",
            description = "Atomically writes multiple project files in a single pre-validated VFS transaction under base_path (e.g. /projects/my-app) with quota and sandbox enforcement.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"base_path":{"type":"string","default":"/projects","description":"Target virtual mount or project directory"},"files":{"type":"array","description":"List of {path, content} files to write atomically","items":{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}}},"required":["files"],"additionalProperties":false}""",
            sampleArgsJson = """{"base_path":"/projects/starter","files":[{"path":"README.md","content":"# Starter\n"},{"path":"src/main.txt","content":"Hello VFS"}]}"""
        ),
        McpToolDescriptor(
            name = "vfs_move_or_copy",
            title = "Move or Copy VFS Paths",
            description = "Safely moves, renames, or copies files and directories within or across writable VFS mounts (/projects, /scratch, /exports).",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"source":{"type":"string","description":"Source virtual path"},"destination":{"type":"string","description":"Destination virtual path"},"mode":{"type":"string","enum":["move","copy"],"default":"move"},"overwrite":{"type":"boolean","default":false}},"required":["source","destination"],"additionalProperties":false}""",
            sampleArgsJson = """{"source":"/scratch/draft.txt","destination":"/projects/draft.txt","mode":"copy","overwrite":true}"""
        ),
        McpToolDescriptor(
            name = "vfs_snapshot",
            title = "VFS Project Snapshots & Rollback",
            description = "Creates, lists, restores, or deletes SHA-256 verified ZIP checkpoints of project folders in the read-only /snapshots mount.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["list","create","restore","delete"],"default":"list"},"path":{"type":"string","default":"/projects","description":"Virtual path to snapshot (when action=create)"},"label":{"type":"string","description":"Optional human-readable label (when action=create)"},"snapshot_id":{"type":"string","description":"Snapshot ID (when action=restore or delete)"},"target_path":{"type":"string","description":"Optional restore destination virtual path (when action=restore)"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"list"}"""
        ),

        // ==================== PHONE-WIDE & APK SEARCH (8 read-only tools) ====================
        McpToolDescriptor(
            name = "search",
            title = "Universal Phone Search (MCP Standard)",
            description = "Standard MCP search tool for Claude/ChatGPT/AI clients. Searches across the entire phone: installed APKs & apps, mounted phone folders (Downloads, Documents, etc.), VFS workspace files, notifications, live screen UI, and clipboard. Returns fetchable item IDs for use with 'fetch'.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Keyword, app/APK name, filename, permission, or text to search across the phone"},"max_results":{"type":"integer","minimum":1,"maximum":80,"default":25}},"required":["query"],"additionalProperties":false}""",
            sampleArgsJson = """{"query":"mcp"}"""
        ),
        McpToolDescriptor(
            name = "fetch",
            title = "Fetch Phone Search Item (MCP Standard)",
            description = "Standard MCP fetch tool. Retrieves complete content or deep metadata for any item ID returned by 'search' or 'search_phone' (supports prefixes apk:, saf:, vfs:, notif:, screen:, clipboard:current).",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"id":{"type":"string","description":"Item ID returned by search (e.g. apk:com.example.app, saf:content://..., vfs:/projects/...)"}},"required":["id"],"additionalProperties":false}""",
            sampleArgsJson = """{"id":"clipboard:current"}"""
        ),
        McpToolDescriptor(
            name = "search_phone",
            title = "Search Entire Phone (Multi-Scope)",
            description = "Unified phone-wide search across installed APKs (and optionally inside APK archives), user-mounted phone folders (SAF), Sandboxed VFS projects, active notifications, live screen nodes, and clipboard.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Text, keyword, package ID, permission, or content to search for"},"name_pattern":{"type":"string","description":"Optional filename/APK entry wildcard filter such as *.apk, *.pdf, *.kt, or *manifest*"},"scopes":{"type":"array","items":{"type":"string","enum":["all","apks","storage","vfs","notifications","screen","clipboard"]},"description":"Optional list of sources to search (defaults to all)"},"search_inside_apks":{"type":"boolean","default":false,"description":"When true, also scans inside installed APK ZIP archives and readable text assets"},"search_file_contents":{"type":"boolean","default":true,"description":"When true, searches inside text/code/log files in mounted phone folders and VFS"},"max_results_per_scope":{"type":"integer","minimum":1,"maximum":80,"default":25}},"additionalProperties":false}""",
            sampleArgsJson = """{"query":"android","search_inside_apks":true}"""
        ),
        McpToolDescriptor(
            name = "search_apks",
            title = "Search Installed Apps & APKs",
            description = "Searches installed Android apps/APKs by name, package ID, permissions, activities/services, and optionally internal APK archive entries (assets, resources, libraries), plus standalone .apk files in mounted phone folders.",
            category = ToolCategory.APPS,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"App name, package ID, permission, component, or text to match (leave empty to list all visible APKs)"},"entry_pattern":{"type":"string","description":"Optional substring to match inside APK ZIP entries (e.g. 'assets/', '.so', 'AndroidManifest.xml')"},"search_inside_archive":{"type":"boolean","default":false,"description":"Scan inside APK ZIP archive entries and readable assets"},"max_results":{"type":"integer","minimum":1,"maximum":100,"default":40}},"additionalProperties":false}""",
            sampleArgsJson = """{"query":"","search_inside_archive":false}"""
        ),
        McpToolDescriptor(
            name = "inspect_apk",
            title = "Deep Inspect APK Package & Contents",
            description = "Inspects an installed app's APK (by package_name or app name) OR a standalone .apk file (via VFS file_path or SAF content_uri): returns version, SDKs, permissions, activities, services, receivers, providers, ZIP archive entries, and searches/reads readable text entries inside the APK.",
            category = ToolCategory.APPS,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"package_name":{"type":"string","description":"Installed package ID or app display name (defaults to this app if omitted)"},"file_path":{"type":"string","description":"Optional workspace VFS path to a .apk file"},"content_uri":{"type":"string","description":"Optional SAF content:// URI to a .apk file from search_phone_storage"},"entry_query":{"type":"string","description":"Optional filter to search archive entry paths and readable text assets inside the APK"},"read_entry":{"type":"string","description":"Optional exact archive entry path to read (e.g. META-INF/MANIFEST.MF or assets/config.json)"},"max_entries":{"type":"integer","minimum":1,"maximum":300,"default":80}},"additionalProperties":false}""",
            sampleArgsJson = """{"entry_query":"assets","max_entries":40}"""
        ),
        McpToolDescriptor(
            name = "list_phone_folders",
            title = "List Mounted Phone Storage Folders",
            description = "Lists all shared Android phone folders (such as Downloads, Documents, or SD/internal folders) that the user has mounted via Android's Storage Access Framework for MCP searching.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}"""
        ),
        McpToolDescriptor(
            name = "search_phone_storage",
            title = "Search Mounted Phone Storage Folders",
            description = "Recursively searches user-mounted phone folders (Downloads, Documents, etc.) by filename wildcard (*.apk, *.pdf, *.txt, etc.) and/or inside text/code/log/JSON file contents.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"folder":{"type":"string","description":"Optional mounted folder name filter (e.g. Downloads)"},"query":{"type":"string","description":"Keyword to match against filenames and text file contents"},"name_pattern":{"type":"string","description":"Optional wildcard pattern such as *.apk or *.pdf"},"search_contents":{"type":"boolean","default":true,"description":"Search inside readable text files"},"max_results":{"type":"integer","minimum":1,"maximum":150,"default":50}},"additionalProperties":false}""",
            sampleArgsJson = """{"name_pattern":"*.apk","max_results":30}"""
        ),
        McpToolDescriptor(
            name = "read_phone_file",
            title = "Read File from Mounted Phone Folder",
            description = "Reads text content (or inspects archive entries if it is a .apk file) for any content_uri returned by search_phone_storage or search_phone.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"content_uri":{"type":"string","description":"SAF content:// URI returned by search_phone_storage"},"entry_query":{"type":"string","description":"Optional entry filter when reading a .apk file"},"max_bytes":{"type":"integer","minimum":1024,"maximum":196608,"default":196608}},"required":["content_uri"],"additionalProperties":false}"""
        ),

        // ==================== SHIZUKU ADB-LEVEL PRIVILEGED TOOLS (6 tools) ====================
        McpToolDescriptor(
            name = "shizuku_status",
            title = "Shizuku ADB Authorization Status",
            description = "Checks whether Shizuku is installed, running, authorized in Shizuku -> Authorized apps, and bound to Remote MCP's privileged ADB UserService (uid=2000 shell or uid=0 root).",
            category = ToolCategory.SYSTEM,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "shizuku_input",
            title = "Shizuku ADB Input Injection (Tap, Swipe, Text, KeyEvent)",
            description = "ADB-level hardware input injection via Shizuku (uid=2000 `input` command). Works even on secure dialogs, games, or moving screens where standard Accessibility gestures are blocked. Supports tap, swipe, text, and keyevent.",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["tap","swipe","text","keyevent"],"description":"ADB input action"},"x":{"type":"integer","description":"X coordinate for tap"},"y":{"type":"integer","description":"Y coordinate for tap"},"start_x":{"type":"integer","description":"Start X for swipe"},"start_y":{"type":"integer","description":"Start Y for swipe"},"end_x":{"type":"integer","description":"End X for swipe"},"end_y":{"type":"integer","description":"End Y for swipe"},"duration_ms":{"type":"integer","default":300,"minimum":50,"maximum":5000},"text":{"type":"string","description":"Text string for action=text"},"keycode":{"type":"string","description":"Android keycode for action=keyevent (e.g. KEYCODE_HOME, KEYCODE_BACK, KEYCODE_ENTER, 66)"},"long_press":{"type":"boolean","default":false}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"keyevent","keycode":"KEYCODE_HOME"}"""
        ),
        McpToolDescriptor(
            name = "shizuku_package_manager",
            title = "Shizuku ADB Package & Permission Manager",
            description = "ADB-level package operations via Shizuku (uid=2000): list user/system/disabled packages (`pm list packages`), grant or revoke runtime permissions (`pm grant`/`pm revoke`), or force-stop apps (`am force-stop`).",
            category = ToolCategory.APPS,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["list","grant_permission","revoke_permission","force_stop"],"default":"list"},"filter":{"type":"string","enum":["third_party","system","enabled","disabled","all"],"default":"third_party"},"query":{"type":"string","description":"Optional substring filter for action=list"},"package_name":{"type":"string","description":"Target Android package ID (e.g. com.android.chrome)"},"permission":{"type":"string","description":"Android permission name for grant_permission/revoke_permission (e.g. android.permission.POST_NOTIFICATIONS)"}},"required":["action"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"list","filter":"third_party"}"""
        ),
        McpToolDescriptor(
            name = "shizuku_settings_control",
            title = "Shizuku ADB System Settings (Get / Put)",
            description = "Reads or modifies Android system, secure, or global settings via Shizuku (`settings get` / `settings put`) without needing a PC cable (e.g. animation scales, stay_on_while_plugged_in, screen_off_timeout).",
            category = ToolCategory.SYSTEM,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"action":{"type":"string","enum":["get","put"],"default":"get"},"namespace":{"type":"string","enum":["system","secure","global"],"default":"global"},"key":{"type":"string","description":"Android Settings key (e.g. window_animation_scale, screen_off_timeout)"},"value":{"type":"string","description":"Value to set when action=put"}},"required":["action","namespace","key"],"additionalProperties":false}""",
            sampleArgsJson = """{"action":"get","namespace":"global","key":"window_animation_scale"}"""
        ),
        McpToolDescriptor(
            name = "shizuku_system_inspect",
            title = "Shizuku ADB System Diagnostics (dumpsys / logcat / getprop)",
            description = "Read-only ADB-level diagnostics via Shizuku: inspect top foreground activity, battery health, memory usage, display metrics, filtered logcat, system properties, running processes, accessibility services, or Doze battery whitelist.",
            category = ToolCategory.SYSTEM,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"target":{"type":"string","enum":["top_activity","battery","meminfo","displays","logcat","props","processes","accessibility","whitelist"],"default":"top_activity"},"filter":{"type":"string","description":"Optional case-insensitive line filter"}},"required":["target"],"additionalProperties":false}""",
            sampleArgsJson = """{"target":"battery"}"""
        ),
        McpToolDescriptor(
            name = "shizuku_shell",
            title = "Shizuku ADB Shell Command (uid=2000)",
            description = "Executes a validated ADB-level shell command inside Shizuku's privileged uid=2000 shell process (requires Shizuku authorization and Read-Only Mode off). Destructive partition/wipe commands are blocked by safety policy.",
            category = ToolCategory.FILES_SHELL,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"command":{"type":"string","description":"ADB shell command to run via Shizuku (e.g. 'wm size', 'dumpsys battery', 'pm list packages -3')"},"timeout_ms":{"type":"integer","default":12000,"minimum":1000,"maximum":30000}},"required":["command"],"additionalProperties":false}""",
            sampleArgsJson = """{"command":"id && wm size"}"""
        ),

        // ==================== RECORDED MULTI-TAP GESTURE MACRO TOOLS (4 tools) ====================
        McpToolDescriptor(
            name = "list_gesture_macros",
            title = "List Saved Touch Gesture Macros",
            description = "Lists all recorded multi-tap, long-press, and swipe touch gesture macros saved by the user so the AI agent can inspect and replay them by name or ID.",
            category = ToolCategory.SCREEN,
            isWriteAction = false,
            inputSchemaJson = """{"type":"object","properties":{"query":{"type":"string","description":"Optional case-insensitive filter by macro name, description, or target package"}},"additionalProperties":false}""",
            sampleArgsJson = """{}"""
        ),
        McpToolDescriptor(
            name = "play_gesture_macro",
            title = "Replay Saved Touch Gesture Macro",
            description = "Replays a recorded multi-tap/swipe touch gesture macro on the live screen by exact or partial name or macro ID. Supports custom repeat count, speed multiplier, and optional target app launch.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"macro":{"type":"string","description":"Saved gesture macro name or ID (from list_gesture_macros)"},"repeat_count":{"type":"integer","minimum":1,"maximum":10,"description":"Optional override for how many times to repeat the sequence"},"speed_multiplier":{"type":"number","minimum":0.25,"maximum":3.0,"description":"Optional playback speed multiplier (e.g. 1.5 for faster, 0.5 for slower)"},"launch_target_app":{"type":"boolean","default":false,"description":"If true and the macro specifies a target_package, launches that app before replaying"}},"required":["macro"],"additionalProperties":false}""",
            sampleArgsJson = """{"macro":"Refresh & Scroll","repeat_count":1,"speed_multiplier":1.0}"""
        ),
        McpToolDescriptor(
            name = "save_gesture_macro",
            title = "Save Reusable Multi-Point Gesture Macro",
            description = "Creates or updates a reusable single-finger or multi-point/multi-finger touch gesture macro with normalized [0..1] screen coordinates and inter-step delays so it can be replayed anytime by the AI agent or user.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"name":{"type":"string","description":"Short macro name (1-80 chars)"},"description":{"type":"string","description":"Optional description of what the gesture sequence automates"},"target_package":{"type":"string","description":"Optional Android package name where this macro is intended to run"},"repeat_count":{"type":"integer","minimum":1,"maximum":10,"default":1},"speed_multiplier":{"type":"number","minimum":0.25,"maximum":3.0,"default":1.0},"steps":{"type":"array","minItems":1,"maxItems":30,"items":{"type":"object","properties":{"type":{"type":"string","enum":["tap","double_tap","long_press","swipe","multi_touch"],"default":"tap"},"x":{"type":"number","minimum":0.0,"maximum":1.0,"description":"Normalized start X (0.0 left to 1.0 right)"},"y":{"type":"number","minimum":0.0,"maximum":1.0,"description":"Normalized start Y (0.0 top to 1.0 bottom)"},"end_x":{"type":"number","minimum":0.0,"maximum":1.0},"end_y":{"type":"number","minimum":0.0,"maximum":1.0},"delay_before_ms":{"type":"integer","minimum":0,"maximum":30000,"default":180},"duration_ms":{"type":"integer","minimum":40,"maximum":10000,"default":85},"strokes":{"type":"array","description":"Optional concurrent/staggered finger strokes for multi_touch steps","items":{"type":"object","properties":{"start_time_ms":{"type":"integer","default":0},"duration_ms":{"type":"integer","default":280},"points":{"type":"array","items":{"type":"object","properties":{"x":{"type":"number"},"y":{"type":"number"}},"required":["x","y"]}}},"required":["points"]}},"label":{"type":"string"}}}}},"required":["name","steps"],"additionalProperties":false}""",
            sampleArgsJson = """{"name":"Double Tap Center & Scroll","steps":[{"type":"double_tap","x":0.5,"y":0.45,"delay_before_ms":0,"duration_ms":85},{"type":"swipe","x":0.5,"y":0.75,"end_x":0.5,"end_y":0.25,"delay_before_ms":250,"duration_ms":300}]}"""
        ),
        McpToolDescriptor(
            name = "delete_gesture_macro",
            title = "Delete Saved Touch Gesture Macro",
            description = "Deletes a saved multi-tap gesture macro by ID or exact name.",
            category = ToolCategory.SCREEN,
            isWriteAction = true,
            inputSchemaJson = """{"type":"object","properties":{"macro":{"type":"string","description":"Macro ID or exact name to delete"}},"required":["macro"],"additionalProperties":false}""",
            sampleArgsJson = """{"macro":"Double Tap Center & Scroll"}"""
        )
    )

    fun findByName(name: String): McpToolDescriptor? = allTools.firstOrNull { it.name == name }
}
