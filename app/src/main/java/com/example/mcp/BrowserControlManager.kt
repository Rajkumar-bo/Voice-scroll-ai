package com.example.mcp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.example.data.AppStateRegistry
import com.example.data.TokenOptimizationLevel
import com.example.security.PiiPrivacyEngine
import com.example.service.IndexedUiNode
import com.example.service.RemoteControlAccessibilityService
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * Browser-aware Android automation engine for Claude and other MCP clients.
 * Handles multi-browser discovery, BAL-safe URL opening, deep WebView/Chrome
 * page extraction, address bar navigation, browser chrome actions (tabs, reload,
 * forward, find-in-page, desktop site), and resilient web form/link interaction.
 */
class BrowserControlManager(private val context: Context) {

    companion object {
        private val KNOWN_BROWSER_PACKAGES = linkedMapOf(
            "com.android.chrome" to "Chrome",
            "com.chrome.beta" to "Chrome Beta",
            "com.chrome.dev" to "Chrome Dev",
            "com.sec.android.app.sbrowser" to "Samsung Internet",
            "org.mozilla.firefox" to "Firefox",
            "org.mozilla.firefox_beta" to "Firefox Beta",
            "com.microsoft.emmx" to "Microsoft Edge",
            "com.brave.browser" to "Brave",
            "com.opera.browser" to "Opera",
            "com.opera.mini.native" to "Opera Mini",
            "com.duckduckgo.mobile.android" to "DuckDuckGo",
            "com.kiwibrowser.browser" to "Kiwi Browser",
            "com.vivaldi.browser" to "Vivaldi"
        )

        private val ADDRESS_BAR_VIEW_IDS = listOf(
            "url_bar",
            "mozac_browser_toolbar_url_view",
            "location_bar_edit_text",
            "url_field",
            "omnibox_text_field",
            "search_box_text",
            "toolbar_url",
            "address_bar"
        )

        private val BROWSER_UI_KEYWORDS = listOf(
            "url_bar", "omnibox", "location_bar", "tab_switcher", "menu_button",
            "toolbar", "forward_button", "back_button", "reload_button", "home_button"
        )
        internal fun isLocalOrLanAuthority(raw: String): Boolean {
            val authority = raw.substringBefore('/').substringBefore('?').substringBefore('#')
            return McpHttpServer.isLocalOrLanHost(authority)
        }

        internal fun normalizeUrlOrSearchRaw(rawInput: String): Pair<String, Boolean> {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return "" to false
            val lower = trimmed.lowercase()
            return when {
                lower.startsWith("http://") || lower.startsWith("https://") -> trimmed to true
                !trimmed.contains(' ') && isLocalOrLanAuthority(trimmed) -> "http://$trimmed" to true
                !trimmed.contains(' ') && trimmed.contains('.') -> "https://$trimmed" to true
                else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}" to false
            }
        }
    }

    private fun launchContext(): Context = RemoteControlAccessibilityService.instance ?: context

    private fun discoverInstalledBrowsers(): List<Pair<String, String>> {
        val pm = context.packageManager
        val discovered = linkedMapOf<String, String>()

        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val handlers = runCatching { pm.queryIntentActivities(viewIntent, PackageManager.MATCH_ALL) }
            .getOrDefault(emptyList())
        for (ri in handlers) {
            val pkg = ri.activityInfo?.packageName ?: continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            discovered[pkg] = label
        }

        for ((pkg, fallbackName) in KNOWN_BROWSER_PACKAGES) {
            if (pkg !in discovered && pm.getLaunchIntentForPackage(pkg) != null) {
                val label = runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(fallbackName)
                discovered[pkg] = label
            }
        }
        return discovered.entries.map { it.key to it.value }
    }

    private fun isBrowserPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (pkg in KNOWN_BROWSER_PACKAGES) return true
        return discoverInstalledBrowsers().any { it.first == pkg }
    }

    private fun resolveBrowserPackage(browserHint: String): String? {
        val hint = browserHint.trim().lowercase()
        if (hint.isEmpty() || hint == "default" || hint == "auto") return null
        val installed = discoverInstalledBrowsers()
        return installed.firstOrNull { (pkg, _) -> pkg.equals(hint, ignoreCase = true) }?.first
            ?: installed.firstOrNull { (pkg, name) ->
                name.lowercase().contains(hint) || pkg.lowercase().contains(hint)
            }?.first
    }

    private fun normalizeUrlOrSearch(rawInput: String): Pair<String, Boolean> {
        val restored = PiiPrivacyEngine.restore(rawInput.trim(), AppStateRegistry.config.value.privacy)
        return normalizeUrlOrSearchRaw(restored)
    }

    fun listBrowsers(): ToolExecutionResult {
        val installed = discoverInstalledBrowsers()
        val pm = context.packageManager
        val defaultResolve = runCatching {
            pm.resolveActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                    .addCategory(Intent.CATEGORY_BROWSABLE),
                PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName
        }.getOrNull()
        val activePkg = RemoteControlAccessibilityService.currentForegroundPackage

        val arr = JSONArray()
        installed.forEach { (pkg, label) ->
            arr.put(
                JSONObject().apply {
                    put("name", label)
                    put("package", pkg)
                    put("is_default", pkg == defaultResolve)
                    put("is_foreground", pkg == activePkg)
                }
            )
        }
        val payload = JSONObject().apply {
            put("count", installed.size)
            put("foreground_package", activePkg.ifBlank { "unknown" })
            put("foreground_is_browser", isBrowserPackage(activePkg))
            put("browsers", arr)
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    suspend fun openUrl(args: JSONObject): ToolExecutionResult {
        val rawUrl = args.optString("url", "").trim()
        if (rawUrl.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'url' is required (e.g. 'https://github.com' or 'wikipedia.org').")
        }
        val (normalizedUrl, _) = normalizeUrlOrSearch(rawUrl)
        val browserPref = args.optString("browser", "default").trim()
        val inCurrentTab = args.optBoolean("in_current_tab", false)

        val svc = RemoteControlAccessibilityService.instance
        if (inCurrentTab && svc != null && isBrowserPackage(RemoteControlAccessibilityService.currentForegroundPackage)) {
            return navigateAddressBar(
                JSONObject().apply {
                    put("query_or_url", normalizedUrl)
                    put("submit", true)
                }
            )
        }

        val parsed = runCatching { Uri.parse(normalizedUrl) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        if (parsed == null || (scheme != "http" && scheme != "https")) {
            return ToolExecutionResult(false, "Invalid URL. Only http:// and https:// URLs are permitted.")
        }

        val targetPkg = resolveBrowserPackage(browserPref)
        val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPkg != null) setPackage(targetPkg)
        }

        val launcher = launchContext()
        val launched = runCatching {
            launcher.startActivity(intent)
            true
        }.getOrElse { err ->
            if (targetPkg != null) {
                // Retry with system default chooser/browser if requested package didn't accept
                val fallbackIntent = Intent(Intent.ACTION_VIEW, parsed).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    launcher.startActivity(fallbackIntent)
                    true
                }.getOrElse {
                    return ToolExecutionResult(false, "Failed to open URL '$normalizedUrl': ${err.localizedMessage}")
                }
            } else {
                return ToolExecutionResult(false, "No browser app could open '$normalizedUrl': ${err.localizedMessage}")
            }
        }

        if (!launched) return ToolExecutionResult(false, "Could not open URL '$normalizedUrl'.")
        delay(650L)

        val fgPkg = RemoteControlAccessibilityService.currentForegroundPackage
        val snapshotHint = if (svc != null) {
            val snap = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true, maxNodes = 480)
            val urlText = extractAddressBarText(snap.nodes)
            buildString {
                append("Opened URL: $normalizedUrl")
                if (snap.packageName.isNotBlank()) append("\nActive app: ${snap.packageName}")
                if (urlText.isNotBlank()) append("\nAddress bar: $urlText")
                append("\nTip: Call browser_read_page to inspect page links, inputs, and controls.")
            }
        } else {
            "Opened URL: $normalizedUrl" + if (fgPkg.isNotBlank()) " (foreground=$fgPkg)" else ""
        }
        return ToolExecutionResult(true, snapshotHint)
    }

    fun readPage(args: JSONObject): ToolExecutionResult {
        val svc = RemoteControlAccessibilityService.instance
            ?: return ToolExecutionResult(
                false,
                "Accessibility Service is not enabled. Enable Remote MCP Accessibility Control in Android Settings to read and control browser pages."
            )

        val maxElements = args.optInt("max_elements", 260).coerceIn(30, 600)
        val linksOnly = args.optBoolean("include_links_only", false)
        val snapshot = svc.readScreenTree(
            level = TokenOptimizationLevel.DETAILED,
            includeAllWindows = true,
            maxNodes = 650
        )

        val nodes = snapshot.nodes
        val hasWebView = nodes.any {
            it.className == "web" || it.fullClassName.contains("WebView", ignoreCase = true)
        }
        val pkg = snapshot.packageName
        val browserActive = isBrowserPackage(pkg) || hasWebView

        if (!browserActive) {
            val browsers = discoverInstalledBrowsers()
            val names = browsers.joinToString(", ") { "${it.second} (${it.first})" }.ifBlank { "none detected" }
            return ToolExecutionResult(
                success = false,
                text = "Current foreground app is '$pkg' (not a browser or WebView). Installed browsers: $names. Call browser_open(url=...) or launch_app first."
            )
        }

        val (_, screenH) = svc.getDisplayDimensions()
        val addressBarNode = findAddressBarNode(nodes, screenH)
        val addressText = addressBarNode?.let { it.text.ifBlank { it.contentDesc } }.orEmpty()

        val chromeControls = mutableListOf<String>()
        val pageElements = mutableListOf<String>()

        for (n in nodes) {
            val isToolbarZone = !n.fullClassName.contains("WebView", ignoreCase = true) &&
                (n.centerY <= (screenH * 0.17f) || BROWSER_UI_KEYWORDS.any { k ->
                    n.viewId.contains(k, ignoreCase = true)
                })

            val label = when {
                n.text.isNotEmpty() && n.contentDesc.isNotEmpty() && n.text != n.contentDesc ->
                    "\"${n.text.take(90)}\" (${n.contentDesc.take(60)})"
                n.text.isNotEmpty() -> "\"${n.text.take(100)}\""
                n.contentDesc.isNotEmpty() -> "(${n.contentDesc.take(80)})"
                n.hintText.isNotEmpty() -> "<hint:${n.hintText.take(60)}>"
                else -> ""
            }

            if (isToolbarZone) {
                if (n.clickable || n.editable || n.viewId.isNotEmpty() || label.isNotEmpty()) {
                    val idSuffix = if (n.viewId.isNotEmpty()) " #${n.viewId}" else ""
                    chromeControls.add("${n.refId} ${n.className} $label [${n.centerX},${n.centerY}]$idSuffix")
                }
                continue
            }

            if (linksOnly) {
                val isLinkOrBtn = n.roleDescription.contains("link", ignoreCase = true) ||
                    n.roleDescription.contains("button", ignoreCase = true) ||
                    n.clickable || n.editable
                if (!isLinkOrBtn) continue
            }

            if (label.isNotEmpty() || n.editable || n.clickable) {
                val roleTag = when {
                    n.roleDescription.isNotEmpty() -> "[${n.roleDescription.lowercase().take(12)}]"
                    n.editable -> "[input]"
                    n.clickable -> "[clickable]"
                    else -> "[${n.className}]"
                }
                val flags = buildList {
                    if (n.editable) add("edit")
                    if (n.focused) add("focus")
                    if (n.checked != null) add(if (n.checked) "checked" else "unchecked")
                    if (!n.enabled) add("disabled")
                }.joinToString(",")
                val flagSuffix = if (flags.isNotEmpty()) " {$flags}" else ""
                pageElements.add("${n.refId} $roleTag $label [${n.centerX},${n.centerY}]$flagSuffix")
                if (pageElements.size >= maxElements) break
            }
        }

        val resultText = buildString {
            appendLine("=== BROWSER PAGE SNAPSHOT ===")
            appendLine("Browser: $pkg (${snapshot.screenWidth}x${snapshot.screenHeight})")
            if (addressBarNode != null) {
                appendLine("Address Bar: ${addressBarNode.refId} | URL/Text: ${addressText.ifBlank { "(empty)" }} [${addressBarNode.centerX},${addressBarNode.centerY}]")
            }
            if (chromeControls.isNotEmpty()) {
                appendLine("\n[Browser Controls (${chromeControls.size})]")
                chromeControls.take(25).forEach { appendLine(it) }
            }
            appendLine("\n[Web Page Elements (${pageElements.size})]")
            if (pageElements.isEmpty()) {
                appendLine("(No visible web DOM nodes reported yet — page may still be loading; try wait_delay or scroll.)")
            } else {
                pageElements.forEach { appendLine(it) }
            }
        }

        return ToolExecutionResult(
            success = true,
            text = resultText.trimEnd(),
            estimatedTokensSaved = snapshot.estimatedTokensSaved
        )
    }

    suspend fun navigateAddressBar(args: JSONObject): ToolExecutionResult {
        val svc = RemoteControlAccessibilityService.instance
            ?: return ToolExecutionResult(
                false,
                "Accessibility Service is not enabled. Enable Remote MCP Accessibility Control first."
            )

        val rawQuery = args.optString("query_or_url", "").trim()
        if (rawQuery.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'query_or_url' is required.")
        }
        val submit = args.optBoolean("submit", true)
        val restored = PiiPrivacyEngine.restore(rawQuery, AppStateRegistry.config.value.privacy)
        val targetText = if (!restored.contains(' ') && restored.contains('.') &&
            !restored.startsWith("http://", ignoreCase = true) &&
            !restored.startsWith("https://", ignoreCase = true)
        ) {
            "https://$restored"
        } else {
            restored
        }

        val (_, screenH) = svc.getDisplayDimensions()
        var snapshot = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 480)
        var barNode = findAddressBarNode(snapshot.nodes, screenH)

        // Chrome hides the top toolbar when scrolled down; gently pull down to reveal it
        if (barNode == null) {
            val (w, h) = svc.getDisplayDimensions()
            svc.performSwipe(w * 0.5f, h * 0.35f, w * 0.5f, h * 0.62f, 260L)
            delay(350L)
            snapshot = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 480)
            barNode = findAddressBarNode(snapshot.nodes, screenH)
        }

        if (barNode == null) {
            // If no browser is open yet, open via ACTION_VIEW
            val (fallbackUrl, _) = normalizeUrlOrSearch(targetText)
            return openUrl(JSONObject().put("url", fallbackUrl))
        }

        val entered = svc.performTextInput(
            text = targetText,
            target = barNode.refId,
            clearFirst = true,
            submit = submit
        )
        if (!entered) {
            return ToolExecutionResult(
                false,
                "Found address bar ${barNode.refId} (${barNode.viewId}), but text input failed. Try browser_open(url='$targetText') instead."
            )
        }

        if (submit) {
            delay(750L)
        } else {
            delay(200L)
        }

        val updated = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true, maxNodes = 480)
        val newUrl = extractAddressBarText(updated.nodes)
        return ToolExecutionResult(
            true,
            buildString {
                append(if (submit) "Navigated in browser to: $targetText" else "Entered in address bar: $targetText")
                if (newUrl.isNotBlank()) append("\nCurrent address bar: $newUrl")
                append("\nActive package: ${updated.packageName}")
            }
        )
    }

    suspend fun performBrowserAction(args: JSONObject): ToolExecutionResult {
        val svc = RemoteControlAccessibilityService.instance
            ?: return ToolExecutionResult(
                false,
                "Accessibility Service is not enabled. Enable Remote MCP Accessibility Control first."
            )

        val action = args.optString("action", "").trim().lowercase()
        val findText = args.optString("find_text", "").trim()
        if (action.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'action' is required.")
        }

        val (_, screenH) = svc.getDisplayDimensions()
        val snapshot = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 480)
        val nodes = snapshot.nodes

        return when (action) {
            "back" -> {
                val btn = findBrowserButton(nodes, screenH, listOf("back_button"), listOf("go back", "back", "navigate up"))
                val ok = if (btn != null) tapNodeReliable(svc, btn) else svc.triggerGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                delay(350L)
                ToolExecutionResult(ok, if (ok) "Navigated browser Back." else "Browser Back failed.")
            }

            "forward" -> {
                val direct = findBrowserButton(nodes, screenH, listOf("forward_button"), listOf("go forward", "forward"))
                val ok = if (direct != null) {
                    tapNodeReliable(svc, direct)
                } else {
                    clickOverflowMenuItem(svc, listOf("forward_menu_id", "forward"), listOf("forward"))
                }
                delay(350L)
                ToolExecutionResult(ok, if (ok) "Navigated browser Forward." else "Forward button is unavailable (no forward history).")
            }

            "refresh", "reload" -> {
                val direct = findBrowserButton(nodes, screenH, listOf("reload_button", "refresh"), listOf("refresh", "reload"))
                val ok = if (direct != null) {
                    tapNodeReliable(svc, direct)
                } else if (clickOverflowMenuItem(svc, listOf("reload_menu_id", "refresh"), listOf("reload", "refresh"))) {
                    true
                } else {
                    val (w, h) = svc.getDisplayDimensions()
                    svc.performSwipe(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.78f, 380L)
                }
                delay(550L)
                ToolExecutionResult(ok, if (ok) "Refreshed current browser page." else "Failed to refresh page.")
            }

            "new_tab" -> {
                val direct = findBrowserButton(nodes, screenH, listOf("new_tab_button"), listOf("new tab"))
                val ok = if (direct != null) {
                    tapNodeReliable(svc, direct)
                } else {
                    clickOverflowMenuItem(svc, listOf("new_tab_menu_id", "new_tab"), listOf("new tab"))
                }
                delay(450L)
                ToolExecutionResult(ok, if (ok) "Opened new browser tab." else "Could not find New Tab button or menu item.")
            }

            "switch_tabs", "tabs" -> {
                val btn = findBrowserButton(
                    nodes,
                    screenH,
                    listOf("tab_switcher_button", "tab_switcher", "tabs_counter", "mozac_browser_toolbar_tabs_button"),
                    listOf("switch or close tabs", "tabs", "tab switcher", "open tabs")
                )
                val ok = btn != null && tapNodeReliable(svc, btn)
                delay(400L)
                ToolExecutionResult(ok, if (ok) "Opened browser tab switcher." else "Could not find browser tabs button.")
            }

            "close_tab" -> {
                val directClose = findBrowserButton(nodes, screenH, listOf("close_button", "close_tab"), listOf("close tab"))
                val ok = if (directClose != null) {
                    tapNodeReliable(svc, directClose)
                } else {
                    val switcher = findBrowserButton(
                        nodes,
                        screenH,
                        listOf("tab_switcher_button", "tab_switcher"),
                        listOf("switch or close tabs", "tabs", "tab switcher")
                    )
                    if (switcher != null && tapNodeReliable(svc, switcher)) {
                        delay(420L)
                        val tabNodes = svc.readScreenTree(TokenOptimizationLevel.DETAILED, true, 480).nodes
                        val closeBtn = tabNodes.firstOrNull {
                            it.viewId.contains("close", ignoreCase = true) ||
                                it.contentDesc.contains("close", ignoreCase = true)
                        }
                        closeBtn != null && tapNodeReliable(svc, closeBtn)
                    } else {
                        false
                    }
                }
                delay(350L)
                ToolExecutionResult(ok, if (ok) "Closed browser tab." else "Could not locate Close Tab control.")
            }

            "find_in_page" -> {
                val opened = clickOverflowMenuItem(svc, listOf("find_in_page_id", "find_in_page"), listOf("find in page", "find on page"))
                if (!opened) {
                    return ToolExecutionResult(false, "Could not open 'Find in page' from browser menu.")
                }
                delay(350L)
                if (findText.isNotEmpty()) {
                    val typed = svc.performTextInput(findText, null, clearFirst = true, submit = true)
                    delay(250L)
                    ToolExecutionResult(typed, if (typed) "Opened Find in page and searched for '$findText'." else "Opened Find in page, but failed to type query.")
                } else {
                    ToolExecutionResult(true, "Opened Find in page search bar.")
                }
            }

            "desktop_site" -> {
                val ok = clickOverflowMenuItem(svc, listOf("request_desktop_site_id"), listOf("desktop site", "request desktop"))
                delay(450L)
                ToolExecutionResult(ok, if (ok) "Toggled Desktop site mode." else "Could not find 'Desktop site' option in browser menu.")
            }

            "bookmarks", "history", "downloads" -> {
                val ok = clickOverflowMenuItem(svc, listOf("${action}_menu_id", action), listOf(action))
                delay(450L)
                ToolExecutionResult(ok, if (ok) "Opened browser $action." else "Could not find '$action' in browser menu.")
            }

            "scroll_down" -> {
                val ok = svc.performScroll("down")
                ToolExecutionResult(ok, if (ok) "Scrolled webpage down." else "Scroll down failed.")
            }

            "scroll_up" -> {
                val ok = svc.performScroll("up")
                ToolExecutionResult(ok, if (ok) "Scrolled webpage up." else "Scroll up failed.")
            }

            "scroll_top" -> {
                var count = 0
                repeat(5) {
                    if (svc.performScroll("up")) count++
                    delay(180L)
                }
                ToolExecutionResult(count > 0, "Scrolled toward top of webpage ($count pass(es)).")
            }

            "scroll_bottom" -> {
                var count = 0
                repeat(5) {
                    if (svc.performScroll("down")) count++
                    delay(180L)
                }
                ToolExecutionResult(count > 0, "Scrolled toward bottom of webpage ($count pass(es)).")
            }

            else -> ToolExecutionResult(false, "Unknown browser_action '$action'.")
        }
    }

    suspend fun interactWebElement(args: JSONObject): ToolExecutionResult {
        val svc = RemoteControlAccessibilityService.instance
            ?: return ToolExecutionResult(
                false,
                "Accessibility Service is not enabled. Enable Remote MCP Accessibility Control first."
            )

        val action = args.optString("action", "click").trim().lowercase()
        val target = args.optString("target", "").trim().ifBlank { null }
        val textInput = args.optString("text", "")
        val clearFirst = args.optBoolean("clear_first", true)
        val submit = args.optBoolean("submit", false)
        val x = if (args.has("x")) args.optDouble("x").toFloat() else null
        val y = if (args.has("y")) args.optDouble("y").toFloat() else null

        return when (action) {
            "fill" -> {
                if (textInput.isEmpty()) {
                    return ToolExecutionResult(false, "Parameter 'text' is required when action='fill'.")
                }
                val restored = PiiPrivacyEngine.restore(textInput, AppStateRegistry.config.value.privacy)
                val ok = svc.performTextInput(restored, target, clearFirst, submit)
                ToolExecutionResult(
                    ok,
                    if (ok) "Filled web input${if (target != null) " ($target)" else ""}${if (submit) " and submitted" else ""}."
                    else "Could not find or edit web input field. Call browser_read_page to get the input's @nodeId."
                )
            }

            "clear" -> {
                val ok = svc.performClearText(target)
                ToolExecutionResult(ok, if (ok) "Cleared web input field." else "No editable input found to clear.")
            }

            "submit" -> {
                val ok = svc.performNodeKeyAction("enter", target)
                ToolExecutionResult(ok, if (ok) "Submitted active web input/form." else "Submit/Enter action was not accepted.")
            }

            "long_click" -> {
                val res = svc.clickAccessibilityNode(
                    target = target,
                    x = x?.toInt(),
                    y = y?.toInt(),
                    clickType = "long_click",
                    strategy = "auto",
                    durationMs = 700L
                )
                ToolExecutionResult(res.success, res.message)
            }

            "click", "scroll_to_and_click" -> {
                val shouldScroll = action == "scroll_to_and_click"
                if (target != null) {
                    var coords = resolveWebCoords(svc, target, null, null, autoScroll = shouldScroll)
                    if (coords == null) {
                        return ToolExecutionResult(
                            false,
                            "Could not find '$target' on the page. Call browser_read_page or use browser_action('scroll_down')."
                        )
                    }
                    svc.performNodeAction("show_on_screen", target)
                    svc.awaitUiSettle(minWaitMs = 55L, maxWaitMs = 180L, quietWindowMs = 45L)
                    // Re-read LIVE coordinates AFTER show_on_screen moved the page!
                    coords = svc.resolveNodeCenter(target)?.let { it.first.toFloat() to it.second.toFloat() } ?: coords
                    val res = svc.clickAccessibilityNode(
                        target = target,
                        x = coords.first.toInt(),
                        y = coords.second.toInt(),
                        clickType = "click",
                        strategy = "auto"
                    )
                    svc.awaitUiSettle(minWaitMs = 55L, maxWaitMs = 200L, quietWindowMs = 45L)
                    ToolExecutionResult(res.success, res.message)
                } else if (x != null && y != null) {
                    val res = svc.clickAccessibilityNode(
                        x = x.toInt(),
                        y = y.toInt(),
                        clickType = "click",
                        strategy = "gesture"
                    )
                    svc.awaitUiSettle(minWaitMs = 55L, maxWaitMs = 200L, quietWindowMs = 45L)
                    ToolExecutionResult(res.success, res.message)
                } else {
                    ToolExecutionResult(
                        false,
                        "Provide 'target' (@nodeId or visible link/button text) or numeric 'x' and 'y'."
                    )
                }
            }

            else -> ToolExecutionResult(false, "Unknown browser_interact action '$action'.")
        }
    }

    private suspend fun resolveWebCoords(
        svc: RemoteControlAccessibilityService,
        target: String?,
        x: Float?,
        y: Float?,
        autoScroll: Boolean
    ): Pair<Float, Float>? {
        if (x != null && y != null) return x to y
        if (target.isNullOrBlank()) return null

        svc.resolveNodeCenter(target)?.let { return it.first.toFloat() to it.second.toFloat() }
        if (!autoScroll || target.startsWith("@")) return null

        repeat(5) {
            svc.performScroll("down")
            delay(420L)
            svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 650)
            svc.resolveNodeCenter(target)?.let { return it.first.toFloat() to it.second.toFloat() }
        }
        return null
    }

    private fun findAddressBarNode(nodes: List<IndexedUiNode>, screenH: Int): IndexedUiNode? {
        for (vid in ADDRESS_BAR_VIEW_IDS) {
            nodes.firstOrNull { it.viewId.contains(vid, ignoreCase = true) }?.let { return it }
        }
        // Fallback: top-bar editable field or top URL-like box
        return nodes.firstOrNull {
            it.editable && it.centerY <= (screenH * 0.28f)
        } ?: nodes.firstOrNull {
            val txt = it.text.lowercase()
            it.centerY <= (screenH * 0.20f) && it.clickable &&
                (txt.contains("http") || txt.contains(".com") || txt.contains(".org") ||
                    txt.contains("search or type") || it.contentDesc.contains("address", ignoreCase = true))
        }
    }

    private fun extractAddressBarText(nodes: List<IndexedUiNode>): String {
        for (vid in ADDRESS_BAR_VIEW_IDS) {
            val match = nodes.firstOrNull { it.viewId.contains(vid, ignoreCase = true) }
            if (match != null) {
                val txt = match.text.ifBlank { match.contentDesc }
                if (txt.isNotBlank()) return txt
            }
        }
        return ""
    }

    private fun findBrowserButton(
        nodes: List<IndexedUiNode>,
        screenH: Int,
        viewIds: List<String>,
        descLabels: List<String>
    ): IndexedUiNode? {
        for (vid in viewIds) {
            nodes.firstOrNull { it.viewId.contains(vid, ignoreCase = true) }?.let { return it }
        }
        // Prefer top/bottom browser chrome controls over arbitrary web text
        val chromeNodes = nodes.filter {
            !it.fullClassName.contains("WebView", ignoreCase = true) &&
                (it.centerY <= (screenH * 0.22f) || it.centerY >= (screenH * 0.85f))
        }
        for (label in descLabels) {
            chromeNodes.firstOrNull {
                it.contentDesc.equals(label, ignoreCase = true) ||
                    it.text.equals(label, ignoreCase = true)
            }?.let { return it }
        }
        for (label in descLabels) {
            chromeNodes.firstOrNull {
                it.contentDesc.contains(label, ignoreCase = true) ||
                    it.text.contains(label, ignoreCase = true)
            }?.let { return it }
        }
        return null
    }

    private suspend fun tapNodeReliable(svc: RemoteControlAccessibilityService, node: IndexedUiNode): Boolean {
        return svc.clickAccessibilityNode(
            target = node.refId,
            clickType = "click",
            strategy = "auto"
        ).success
    }

    private suspend fun clickOverflowMenuItem(
        svc: RemoteControlAccessibilityService,
        menuItemViewIds: List<String>,
        menuItemLabels: List<String>
    ): Boolean {
        val (_, screenH) = svc.getDisplayDimensions()
        val initialNodes = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 480).nodes
        val menuBtn = findBrowserButton(
            initialNodes,
            screenH,
            listOf("menu_button", "more_options", "mozac_browser_toolbar_menu_button", "overflow_button"),
            listOf("more options", "customize and control", "menu")
        ) ?: return false

        if (!tapNodeReliable(svc, menuBtn)) return false
        delay(380L)

        val menuNodes = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true, maxNodes = 480).nodes
        for (vid in menuItemViewIds) {
            val match = menuNodes.firstOrNull { it.viewId.contains(vid, ignoreCase = true) }
            if (match != null && tapNodeReliable(svc, match)) return true
        }
        for (label in menuItemLabels) {
            val match = menuNodes.firstOrNull {
                it.text.equals(label, ignoreCase = true) || it.contentDesc.equals(label, ignoreCase = true)
            } ?: menuNodes.firstOrNull {
                it.text.contains(label, ignoreCase = true) || it.contentDesc.contains(label, ignoreCase = true)
            }
            if (match != null && tapNodeReliable(svc, match)) return true
        }
        // Dismiss menu if requested item wasn't present
        svc.triggerGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        return false
    }
}
