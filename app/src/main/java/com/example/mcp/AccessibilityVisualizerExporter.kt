package com.example.mcp

import com.example.data.AppStateRegistry
import com.example.data.TokenOptimizationLevel
import com.example.security.PiiPrivacyEngine
import com.example.service.RemoteControlAccessibilityService
import com.example.service.ScreenSnapshot
import com.example.service.WindowSummary
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializes live Android Accessibility node hierarchies to structured JSON for remote MCP clients
 * and renders a self-contained, XSS-safe interactive web visualizer served at GET /visualizer.
 */
object AccessibilityVisualizerExporter {

    fun captureLiveHierarchyJson(
        baseUrl: String,
        level: TokenOptimizationLevel = TokenOptimizationLevel.DETAILED,
        includeAllWindows: Boolean = true,
        maxNodes: Int = 480
    ): JSONObject {
        val config = AppStateRegistry.config.value
        val svc = RemoteControlAccessibilityService.instance
        val visualizerUrl = "${baseUrl.trimEnd('/')}/visualizer"
        if (svc == null) {
            return JSONObject().apply {
                put("connected", false)
                put("captured_at_ms", System.currentTimeMillis())
                put("read_only_mode", config.readOnlyMode)
                put("visualizer_url", visualizerUrl)
                put("error", "Accessibility Service is not connected. Enable Remote MCP Control in Android Settings.")
                put("screen_width", 1080)
                put("screen_height", 2400)
                put("package_name", "")
                put("window_count", 0)
                put("node_count", 0)
                put("windows", JSONArray())
                put("nodes", JSONArray())
            }
        }

        val snapshot = svc.readScreenTree(
            level = level,
            includeAllWindows = includeAllWindows,
            maxNodes = maxNodes
        )
        val windows = svc.listInteractiveWindows()
        return buildHierarchyJson(
            snapshot = snapshot,
            windows = windows,
            visualizerUrl = visualizerUrl,
            readOnlyMode = config.readOnlyMode,
            privacyEnabled = config.privacy.enabled
        )
    }

    fun buildHierarchyJson(
        snapshot: ScreenSnapshot,
        windows: List<WindowSummary>,
        visualizerUrl: String,
        readOnlyMode: Boolean,
        privacyEnabled: Boolean
    ): JSONObject {
        val config = AppStateRegistry.config.value
        fun redact(value: String): String {
            if (!privacyEnabled || value.isBlank()) return value
            return PiiPrivacyEngine.redact(value, config.privacy).text
        }

        val interactiveCount = snapshot.nodes.count { it.clickable || it.editable || it.scrollable || it.longClickable }
        val editableCount = snapshot.nodes.count { it.editable }
        val scrollableCount = snapshot.nodes.count { it.scrollable }
        val maxDepth = snapshot.nodes.maxOfOrNull { it.depth } ?: 0

        val windowsArr = JSONArray()
        windows.forEach { w ->
            windowsArr.put(
                JSONObject().apply {
                    put("window_id", w.windowId)
                    put("type", w.typeLabel)
                    put("package", w.packageName)
                    put("title", redact(w.title))
                    put("active", w.isActive)
                    put("focused", w.isFocused)
                    put("bounds", JSONObject().apply {
                        put("left", w.bounds.left)
                        put("top", w.bounds.top)
                        put("right", w.bounds.right)
                        put("bottom", w.bounds.bottom)
                    })
                }
            )
        }

        val nodesArr = JSONArray()
        snapshot.nodes.forEach { n ->
            nodesArr.put(
                JSONObject().apply {
                    put("ref", n.refId)
                    if (n.parentRefId != null) put("parent_ref", n.parentRefId)
                    put("depth", n.depth)
                    put("child_count", n.childCount)
                    put("window_id", n.windowId)
                    put("class", n.className)
                    put("full_class", n.fullClassName)
                    if (n.roleDescription.isNotEmpty()) put("role", n.roleDescription)
                    if (n.packageName.isNotEmpty()) put("package", n.packageName)
                    if (n.text.isNotEmpty()) put("text", redact(n.text))
                    if (n.contentDesc.isNotEmpty()) put("content_desc", redact(n.contentDesc))
                    if (n.hintText.isNotEmpty()) put("hint", redact(n.hintText))
                    if (n.stateDescription.isNotEmpty()) put("state_desc", redact(n.stateDescription))
                    if (n.viewId.isNotEmpty()) put("view_id", n.viewId)
                    put("bounds", JSONObject().apply {
                        put("left", n.bounds.left)
                        put("top", n.bounds.top)
                        put("right", n.bounds.right)
                        put("bottom", n.bounds.bottom)
                        put("center_x", n.centerX)
                        put("center_y", n.centerY)
                        put("width", n.bounds.width())
                        put("height", n.bounds.height())
                    })
                    put("flags", JSONObject().apply {
                        put("clickable", n.clickable)
                        put("long_clickable", n.longClickable)
                        put("editable", n.editable)
                        put("scrollable", n.scrollable)
                        put("focused", n.focused)
                        put("enabled", n.enabled)
                        put("selected", n.selected)
                        if (n.checked != null) put("checked", n.checked)
                    })
                    put("actions", JSONArray(n.supportedActions))
                }
            )
        }

        return JSONObject().apply {
            put("connected", true)
            put("captured_at_ms", snapshot.capturedAtMs)
            put("package_name", snapshot.packageName)
            put("screen_width", snapshot.screenWidth)
            put("screen_height", snapshot.screenHeight)
            put("window_count", snapshot.windowCount)
            put("node_count", snapshot.nodeCount)
            put("interactive_count", interactiveCount)
            put("editable_count", editableCount)
            put("scrollable_count", scrollableCount)
            put("max_depth", maxDepth)
            put("read_only_mode", readOnlyMode)
            put("privacy_redacted", privacyEnabled)
            put("visualizer_url", visualizerUrl)
            put("windows", windowsArr)
            put("nodes", nodesArr)
        }
    }

    /**
     * Self-contained dark-cyber interactive Web Visualizer for remote MCP clients and browsers.
     * Uses strict DOM textContent rendering (no unescaped innerHTML) to prevent XSS from UI labels.
     */
    fun buildLiveVisualizerHtml(baseUrl: String): String {
        val safeBaseJson = JSONObject.quote(baseUrl.trimEnd('/'))
        return """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Remote MCP — Live Accessibility Node Visualizer</title>
<style>
:root{--bg:#060b14;--panel:#0d1524;--panel2:#131f35;--border:#233554;--cyan:#22d3ee;--emerald:#34d399;--amber:#fbbf24;--coral:#fb7185;--text:#e6edf7;--muted:#8da2c0;--mono:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}
*{box-sizing:border-box}
body{margin:0;background:radial-gradient(circle at 20% 0%,#0d2238 0%,var(--bg) 52%);color:var(--text);font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;min-height:100vh;display:flex;flex-direction:column}
header{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:10px;padding:12px 18px;border-bottom:1px solid var(--border);background:rgba(13,21,36,.92);backdrop-filter:blur(10px);position:sticky;top:0;z-index:20}
.brand{display:flex;align-items:center;gap:10px}.dot{width:10px;height:10px;border-radius:99px;background:var(--emerald);box-shadow:0 0 12px var(--emerald)}.dot.off{background:var(--coral);box-shadow:0 0 10px var(--coral)}
h1{font-size:15px;margin:0;letter-spacing:.3px}.sub{font-size:11px;color:var(--muted);font-family:var(--mono)}
.toolbar{display:flex;flex-wrap:wrap;gap:8px;align-items:center}
button,select,input{font:inherit;color:var(--text);background:var(--panel2);border:1px solid var(--border);border-radius:8px;padding:7px 11px;font-size:12px;outline:none}
button{cursor:pointer;transition:.14s ease;font-weight:600}button:hover{border-color:var(--cyan);background:#172744}
button.primary{background:rgba(34,211,238,.16);border-color:rgba(34,211,238,.55);color:var(--cyan)}
button.emerald{background:rgba(52,211,153,.15);border-color:rgba(52,211,153,.55);color:var(--emerald)}
button.amber{background:rgba(251,191,36,.15);border-color:rgba(251,191,36,.5);color:var(--amber)}
button:disabled{opacity:.45;cursor:not-allowed}
main{flex:1;display:grid;grid-template-columns:minmax(290px,380px) minmax(300px,1fr) minmax(290px,360px);gap:14px;padding:14px;max-width:1680px;width:100%;margin:0 auto}
@media(max-width:1120px){main{grid-template-columns:1fr}}
.card{background:rgba(13,21,36,.9);border:1px solid var(--border);border-radius:14px;display:flex;flex-direction:column;overflow:hidden;min-height:420px}
.card-hd{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:10px 14px;border-bottom:1px solid var(--border);background:rgba(19,31,53,.65);font-size:12px;font-weight:700;letter-spacing:.5px;text-transform:uppercase;color:var(--cyan)}
.viewport-wrap{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:14px;gap:10px}
.phone-frame{position:relative;border:2px solid rgba(34,211,238,.45);border-radius:20px;background:#040811;box-shadow:0 18px 45px rgba(0,0,0,.55),0 0 28px rgba(34,211,238,.12);overflow:hidden;width:100%;max-width:320px;aspect-ratio:9/20}
canvas{width:100%;height:100%;display:block;cursor:crosshair}
.legend{display:flex;flex-wrap:wrap;gap:10px;font-size:11px;color:var(--muted);font-family:var(--mono)}
.lg{display:inline-flex;align-items:center;gap:5px}.sw{width:9px;height:9px;border-radius:3px}
.nav-strip{display:flex;gap:8px;width:100%;max-width:320px}
.nav-strip button{flex:1}
.tree-controls{padding:10px 12px;border-bottom:1px solid var(--border);display:flex;flex-direction:column;gap:8px}
.chips{display:flex;flex-wrap:wrap;gap:6px}
.chip{padding:4px 9px;border-radius:99px;font-size:11px;background:var(--panel2);border:1px solid var(--border);cursor:pointer;color:var(--muted)}
.chip.active{border-color:var(--cyan);color:var(--cyan);background:rgba(34,211,238,.14)}
.tree-list{flex:1;overflow:auto;padding:8px;font-family:var(--mono);font-size:12px;max-height:70vh}
.node-row{display:flex;align-items:center;gap:6px;padding:6px 8px;border-radius:8px;cursor:pointer;border:1px solid transparent;margin-bottom:3px}
.node-row:hover{background:rgba(34,211,238,.08)}
.node-row.sel{background:rgba(34,211,238,.18);border-color:rgba(34,211,238,.6)}
.ref{color:var(--cyan);font-weight:700;min-width:34px}.cls{color:var(--emerald)}.lbl{color:var(--text);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;flex:1}
.badge{font-size:10px;padding:1px 5px;border-radius:4px;background:rgba(255,255,255,.07);color:var(--muted)}
.inspector{padding:12px;display:flex;flex-direction:column;gap:10px;overflow:auto;max-height:78vh}
.kv{display:grid;grid-template-columns:108px 1fr;gap:5px 8px;font-size:12px;font-family:var(--mono);background:rgba(6,11,20,.7);border:1px solid var(--border);border-radius:10px;padding:10px}
.k{color:var(--muted)}.v{color:var(--text);word-break:break-word}
.actions-grid{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.type-row{display:flex;gap:6px}.type-row input{flex:1}
.toast{font-size:12px;font-family:var(--mono);padding:8px 10px;border-radius:8px;background:rgba(52,211,153,.14);border:1px solid rgba(52,211,153,.4);color:var(--emerald);min-height:34px}
.toast.err{background:rgba(251,113,133,.14);border-color:rgba(251,113,133,.45);color:var(--coral)}
</style>
</head>
<body>
<header>
  <div class="brand">
    <span id="liveDot" class="dot"></span>
    <div>
      <h1>Accessibility Node Hierarchy Visualizer</h1>
      <div id="statusSub" class="sub">Connecting to Remote MCP...</div>
    </div>
  </div>
  <div class="toolbar">
    <input id="tokenInput" type="password" placeholder="Bearer token (optional)" style="width:175px"/>
    <select id="modeSelect">
      <option value="detailed" selected>Detailed</option>
      <option value="balanced">Balanced</option>
      <option value="aggressive">Aggressive</option>
    </select>
    <button id="liveToggle" class="emerald">Live Stream: ON</button>
    <button id="refreshBtn" class="primary">Scan Now</button>
  </div>
</header>
<main>
  <section class="card">
    <div class="card-hd"><span>Spatial Wireframe</span><span id="screenDim" class="sub">—</span></div>
    <div class="viewport-wrap">
      <div id="phoneFrame" class="phone-frame"><canvas id="wireCanvas"></canvas></div>
      <div class="legend">
        <span class="lg"><span class="sw" style="background:#22d3ee"></span>Clickable</span>
        <span class="lg"><span class="sw" style="background:#34d399"></span>Editable</span>
        <span class="lg"><span class="sw" style="background:#fbbf24"></span>Scrollable</span>
        <span class="lg"><span class="sw" style="background:#fb7185"></span>Selected</span>
      </div>
      <div class="nav-strip">
        <button data-nav="back">Back</button>
        <button data-nav="home">Home</button>
        <button data-nav="recents">Recents</button>
      </div>
    </div>
  </section>

  <section class="card">
    <div class="card-hd"><span>Node Hierarchy Tree</span><span id="nodeStats" class="sub">0 nodes</span></div>
    <div class="tree-controls">
      <input id="searchInput" type="search" placeholder="Filter by @ref, text, view_id, class..."/>
      <div class="chips" id="filterChips">
        <span class="chip active" data-filter="all">All</span>
        <span class="chip" data-filter="interactive">Interactive</span>
        <span class="chip" data-filter="clickable">Clickable</span>
        <span class="chip" data-filter="editable">Editable</span>
        <span class="chip" data-filter="scrollable">Scrollable</span>
      </div>
    </div>
    <div id="treeList" class="tree-list"></div>
  </section>

  <section class="card">
    <div class="card-hd"><span>Element Inspector &amp; Actions</span><span id="selRefBadge" class="sub">None</span></div>
    <div class="inspector">
      <div id="toast" class="toast">Select any node on the wireframe or tree to inspect &amp; interact.</div>
      <div id="nodeMeta" class="kv"></div>
      <div class="actions-grid">
        <button id="btnClick" class="primary" disabled>Click Node</button>
        <button id="btnLongClick" class="amber" disabled>Long Press</button>
        <button id="btnDoubleTap" disabled>Double Tap</button>
        <button id="btnFocus" disabled>Focus</button>
        <button id="btnScrollFwd" disabled>Scroll Down</button>
        <button id="btnScrollBack" disabled>Scroll Up</button>
      </div>
      <div class="type-row">
        <input id="typeInput" type="text" placeholder="Type text into selected element..."/>
        <button id="btnType" class="emerald" disabled>Send</button>
      </div>
      <button id="btnCopyMcp" disabled>Copy MCP Tool Call JSON</button>
    </div>
  </section>
</main>
<script>
(function(){
  const BASE = $safeBaseJson;
  const params = new URLSearchParams(location.search);
  const tokenInput = document.getElementById('tokenInput');
  tokenInput.value = params.get('token') || params.get('api_key') || '';
  const modeSelect = document.getElementById('modeSelect');
  const searchInput = document.getElementById('searchInput');
  const liveToggle = document.getElementById('liveToggle');
  const refreshBtn = document.getElementById('refreshBtn');
  const wireCanvas = document.getElementById('wireCanvas');
  const phoneFrame = document.getElementById('phoneFrame');
  const treeList = document.getElementById('treeList');
  const nodeMeta = document.getElementById('nodeMeta');
  const toast = document.getElementById('toast');
  const statusSub = document.getElementById('statusSub');
  const liveDot = document.getElementById('liveDot');
  const screenDim = document.getElementById('screenDim');
  const nodeStats = document.getElementById('nodeStats');
  const selRefBadge = document.getElementById('selRefBadge');
  const typeInput = document.getElementById('typeInput');

  let snapshot = null;
  let selectedRef = null;
  let activeFilter = 'all';
  let liveEnabled = true;
  let timer = null;

  function authHeaders(){
    const h = {'Accept':'application/json'};
    const tok = tokenInput.value.trim();
    if(tok){ h['Authorization'] = 'Bearer ' + tok; }
    return h;
  }
  function withTokenQuery(url){
    const tok = tokenInput.value.trim();
    if(!tok) return url;
    return url + (url.includes('?') ? '&' : '?') + 'token=' + encodeURIComponent(tok);
  }
  function setToast(msg, isErr){
    toast.textContent = msg;
    toast.className = isErr ? 'toast err' : 'toast';
  }
  function getNode(ref){
    return snapshot && snapshot.nodes ? snapshot.nodes.find(n => n.ref === ref) || null : null;
  }

  async function fetchTree(){
    try{
      const url = withTokenQuery('/api/accessibility/tree?all_windows=true&mode=' + encodeURIComponent(modeSelect.value));
      const res = await fetch(url, {headers: authHeaders()});
      if(res.status === 401){
        setToast('Unauthorized: paste your Remote MCP bearer token in the top bar.', true);
        liveDot.className = 'dot off';
        return;
      }
      const data = await res.json();
      snapshot = data;
      liveDot.className = data.connected ? 'dot' : 'dot off';
      statusSub.textContent = data.connected
        ? (data.package_name || 'Android') + ' • ' + data.window_count + ' window(s)' + (data.read_only_mode ? ' • READ-ONLY' : '')
        : (data.error || 'Accessibility disconnected');
      screenDim.textContent = data.screen_width + '×' + data.screen_height;
      phoneFrame.style.aspectRatio = Math.max(1,data.screen_width) + '/' + Math.max(1,data.screen_height);
      nodeStats.textContent = data.node_count + ' nodes (' + (data.interactive_count||0) + ' interactive)';
      renderTree();
      renderCanvas();
      renderInspector();
    }catch(err){
      liveDot.className = 'dot off';
      setToast('Failed to fetch hierarchy: ' + err.message, true);
    }
  }

  function filteredNodes(){
    if(!snapshot || !snapshot.nodes) return [];
    const q = searchInput.value.trim().toLowerCase();
    return snapshot.nodes.filter(n => {
      const f = n.flags || {};
      if(activeFilter === 'interactive' && !(f.clickable || f.editable || f.scrollable || f.long_clickable)) return false;
      if(activeFilter === 'clickable' && !f.clickable) return false;
      if(activeFilter === 'editable' && !f.editable) return false;
      if(activeFilter === 'scrollable' && !f.scrollable) return false;
      if(!q) return true;
      return (n.ref||'').toLowerCase().includes(q)
        || (n.text||'').toLowerCase().includes(q)
        || (n.content_desc||'').toLowerCase().includes(q)
        || (n.view_id||'').toLowerCase().includes(q)
        || (n.class||'').toLowerCase().includes(q);
    });
  }

  function renderTree(){
    treeList.textContent = '';
    const nodes = filteredNodes();
    if(!nodes.length){
      const empty = document.createElement('div');
      empty.style.cssText = 'padding:18px;color:var(--muted);text-align:center';
      empty.textContent = snapshot && snapshot.connected ? 'No UI nodes match current filter.' : 'Enable Accessibility Service on the Android device.';
      treeList.appendChild(empty);
      return;
    }
    const frag = document.createDocumentFragment();
    nodes.forEach(n => {
      const row = document.createElement('div');
      row.className = 'node-row' + (n.ref === selectedRef ? ' sel' : '');
      row.style.paddingLeft = (8 + Math.min(n.depth || 0, 10) * 12) + 'px';
      row.addEventListener('click', () => { selectedRef = n.ref; renderTree(); renderCanvas(); renderInspector(); });

      const refEl = document.createElement('span');
      refEl.className = 'ref';
      refEl.textContent = n.ref;
      const clsEl = document.createElement('span');
      clsEl.className = 'cls';
      clsEl.textContent = n.class || 'view';
      const lblEl = document.createElement('span');
      lblEl.className = 'lbl';
      lblEl.textContent = n.text || n.content_desc || (n.view_id ? '#' + n.view_id : '');
      row.append(refEl, clsEl, lblEl);

      const f = n.flags || {};
      if(f.editable){ const b = document.createElement('span'); b.className='badge'; b.textContent='edit'; row.appendChild(b); }
      else if(f.clickable){ const b = document.createElement('span'); b.className='badge'; b.textContent='click'; row.appendChild(b); }
      else if(f.scrollable){ const b = document.createElement('span'); b.className='badge'; b.textContent='scroll'; row.appendChild(b); }
      frag.appendChild(row);
    });
    treeList.appendChild(frag);
  }

  function renderCanvas(){
    const rect = wireCanvas.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    wireCanvas.width = Math.max(1, Math.floor(rect.width * dpr));
    wireCanvas.height = Math.max(1, Math.floor(rect.height * dpr));
    const ctx = wireCanvas.getContext('2d');
    ctx.setTransform(dpr,0,0,dpr,0,0);
    ctx.clearRect(0,0,rect.width,rect.height);
    if(!snapshot || !snapshot.nodes) return;
    const sw = Math.max(1, snapshot.screen_width || 1080);
    const sh = Math.max(1, snapshot.screen_height || 2400);
    const sx = rect.width / sw;
    const sy = rect.height / sh;

    snapshot.nodes.forEach(n => {
      const b = n.bounds; if(!b) return;
      const x = b.left * sx, y = b.top * sy, w = b.width * sx, h = b.height * sy;
      if(w <= 0 || h <= 0) return;
      const f = n.flags || {};
      const isSel = n.ref === selectedRef;
      let stroke = 'rgba(141,162,192,0.28)';
      let fill = 'rgba(141,162,192,0.03)';
      if(f.editable){ stroke = 'rgba(52,211,153,0.75)'; fill = 'rgba(52,211,153,0.10)'; }
      else if(f.clickable){ stroke = 'rgba(34,211,238,0.68)'; fill = 'rgba(34,211,238,0.07)'; }
      else if(f.scrollable){ stroke = 'rgba(251,191,36,0.58)'; fill = 'rgba(251,191,36,0.05)'; }
      if(isSel){ stroke = '#fb7185'; fill = 'rgba(251,113,133,0.24)'; }
      ctx.fillStyle = fill;
      ctx.fillRect(x, y, w, h);
      ctx.strokeStyle = stroke;
      ctx.lineWidth = isSel ? 2.2 : 1;
      ctx.strokeRect(x, y, w, h);
      if(isSel){
        ctx.fillStyle = '#fb7185';
        ctx.font = 'bold 11px monospace';
        ctx.fillText(n.ref, Math.min(rect.width - 36, Math.max(4, x + 3)), Math.max(13, y + 12));
      }
    });
  }

  wireCanvas.addEventListener('click', ev => {
    if(!snapshot || !snapshot.nodes) return;
    const r = wireCanvas.getBoundingClientRect();
    const px = ((ev.clientX - r.left) / r.width) * (snapshot.screen_width || 1080);
    const py = ((ev.clientY - r.top) / r.height) * (snapshot.screen_height || 2400);
    let best = null, bestArea = Infinity;
    snapshot.nodes.forEach(n => {
      const b = n.bounds; if(!b) return;
      if(px >= b.left && px <= b.right && py >= b.top && py <= b.bottom){
        const area = b.width * b.height;
        if(area > 0 && area <= bestArea){ bestArea = area; best = n; }
      }
    });
    if(best){
      selectedRef = best.ref;
      renderTree(); renderCanvas(); renderInspector();
      setToast('Selected ' + best.ref + ' (' + best.class + ') at [' + best.bounds.center_x + ',' + best.bounds.center_y + ']', false);
    }
  });

  function addKv(k, v){
    const ke = document.createElement('div'); ke.className = 'k'; ke.textContent = k;
    const ve = document.createElement('div'); ve.className = 'v'; ve.textContent = v;
    nodeMeta.append(ke, ve);
  }

  function renderInspector(){
    const n = getNode(selectedRef);
    const readOnly = snapshot && snapshot.read_only_mode;
    selRefBadge.textContent = n ? n.ref : 'None';
    nodeMeta.textContent = '';
    const hasSel = !!n;
    ['btnClick','btnLongClick','btnDoubleTap','btnFocus','btnScrollFwd','btnScrollBack','btnType'].forEach(id => {
      document.getElementById(id).disabled = !hasSel || !!readOnly;
    });
    document.getElementById('btnCopyMcp').disabled = !hasSel;
    if(!n){
      addKv('status', 'No node selected');
      return;
    }
    addKv('ref', n.ref + (n.parent_ref ? ' (parent ' + n.parent_ref + ')' : ''));
    addKv('class', n.full_class || n.class);
    if(n.text) addKv('text', n.text);
    if(n.content_desc) addKv('desc', n.content_desc);
    if(n.view_id) addKv('view_id', n.view_id);
    if(n.bounds) addKv('bounds', '['+n.bounds.left+','+n.bounds.top+','+n.bounds.right+','+n.bounds.bottom+'] center ('+n.bounds.center_x+','+n.bounds.center_y+')');
    const flags = Object.entries(n.flags || {}).filter(([,v]) => v === true).map(([k]) => k).join(', ') || 'none';
    addKv('flags', flags);
    addKv('actions', (n.actions || []).join(', ') || 'none');
  }

  async function runAction(action, extra){
    try{
      const payload = Object.assign({action: action}, extra || {});
      const res = await fetch(withTokenQuery('/api/accessibility/action'), {
        method: 'POST',
        headers: Object.assign({'Content-Type':'application/json'}, authHeaders()),
        body: JSON.stringify(payload)
      });
      const data = await res.json();
      setToast(data.message || (data.success ? 'Action completed' : 'Action failed'), !data.success);
      setTimeout(fetchTree, 260);
    }catch(err){
      setToast('Action error: ' + err.message, true);
    }
  }

  document.getElementById('btnClick').onclick = () => selectedRef && runAction('click', {ref: selectedRef});
  document.getElementById('btnLongClick').onclick = () => selectedRef && runAction('long_click', {ref: selectedRef});
  document.getElementById('btnDoubleTap').onclick = () => selectedRef && runAction('double_tap', {ref: selectedRef});
  document.getElementById('btnFocus').onclick = () => selectedRef && runAction('focus', {ref: selectedRef});
  document.getElementById('btnScrollFwd').onclick = () => selectedRef && runAction('scroll_forward', {ref: selectedRef});
  document.getElementById('btnScrollBack').onclick = () => selectedRef && runAction('scroll_backward', {ref: selectedRef});
  document.getElementById('btnType').onclick = () => {
    const txt = typeInput.value;
    if(!selectedRef || !txt) return;
    runAction('type_text', {ref: selectedRef, text: txt, submit: false});
  };
  document.getElementById('btnCopyMcp').onclick = () => {
    if(!selectedRef) return;
    const call = JSON.stringify({name:'accessibility_node_click', arguments:{target:selectedRef, click_type:'click', strategy:'auto'}}, null, 2);
    navigator.clipboard && navigator.clipboard.writeText(call);
    setToast('Copied MCP JSON-RPC tool call for ' + selectedRef, false);
  };
  document.querySelectorAll('[data-nav]').forEach(btn => {
    btn.onclick = () => runAction(btn.getAttribute('data-nav'), {});
  });
  document.getElementById('filterChips').addEventListener('click', ev => {
    const c = ev.target.closest('.chip'); if(!c) return;
    activeFilter = c.getAttribute('data-filter');
    document.querySelectorAll('.chip').forEach(el => el.classList.toggle('active', el === c));
    renderTree();
  });
  searchInput.addEventListener('input', renderTree);
  modeSelect.addEventListener('change', fetchTree);
  refreshBtn.addEventListener('click', fetchTree);
  liveToggle.addEventListener('click', () => {
    liveEnabled = !liveEnabled;
    liveToggle.textContent = liveEnabled ? 'Live Stream: ON' : 'Live Stream: PAUSED';
    liveToggle.className = liveEnabled ? 'emerald' : '';
    syncTimer();
  });
  function syncTimer(){
    if(timer){ clearInterval(timer); timer = null; }
    if(liveEnabled){ timer = setInterval(fetchTree, 1800); }
  }
  window.addEventListener('resize', renderCanvas);
  fetchTree();
  syncTimer();
})();
</script>
</body>
</html>"""
    }
}
