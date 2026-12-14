# Remote MCP — Android Remote Control & Live Screen Interaction

An on-device Model Context Protocol (MCP) server for Android that enables AI models (Claude, ChatGPT, Gemini) to directly view and interact with your phone in real time with sub-50ms latency.

---

## 🚀 Push to GitHub & Automated APK Releases

This repository includes a pre-configured GitHub Actions workflow (`.github/workflows/build-and-release-apk.yml`) that automatically builds and publishes an installable Android APK on every push:

1. **Push from AI Studio**:
   - Open the **Settings** menu (gear icon in the top right of AI Studio).
   - Select **Push to GitHub** (or **Export to GitHub**).
   - Choose your GitHub account and repository name.
2. **Automated Build**:
   - Every push triggers the GitHub Actions **Build & Release Android APK** workflow.
   - The workflow compiles the Android project using Gradle 9.3.1 and JDK 21.
   - It packages `RemoteMCP-v<VERSION>.apk`.
3. **Download Your APK**:
   - Go to your repository's **Releases** tab (`https://github.com/<owner>/<repo>/releases`).
   - Download the latest `RemoteMCP-v*.apk` directly to your phone.
   - Alternatively, download from the **Actions** tab artifacts.

---

## ⚡ Connecting to Claude

### 1. Claude Desktop (Native SSE)
Add to your `claude_desktop_config.json`:
- **macOS**: `~/Library/Application Support/Claude/claude_desktop_config.json`
- **Windows**: `%APPDATA%\Claude\claude_desktop_config.json`

```json
{
  "mcpServers": {
    "android-remote": {
      "url": "http://<PHONE_IP>:8080/sse"
    }
  }
}
```

### 2. Claude Desktop (Universal stdio Bridge)
If your Claude Desktop version prefers stdio:
```json
{
  "mcpServers": {
    "android-remote": {
      "command": "npx",
      "args": [
        "-y",
        "mcp-remote",
        "http://<PHONE_IP>:8080/sse"
      ]
    }
  }
}
```

### 3. Claude Code CLI
Run in your computer's terminal:
```bash
claude mcp add android-remote "http://<PHONE_IP>:8080/sse"
```

### 4. Claude.ai Web & Mobile (Custom Connector)
1. In the Remote MCP app, tap **Start HTTPS Tunnel** (or use Built-in HTTPS tunnel).
2. In Claude.ai, navigate to **Settings** → **Connectors** → **Add custom connector**.
3. Paste the assigned `https://<subdomain>.loca.lt/mcp` URL.

### 5. USB Cable (Zero-Lag ADB Reverse)
For 100% reliable local connection without Wi-Fi firewalls:
```bash
adb reverse tcp:8080 tcp:8080
```
Then use `"url": "http://localhost:8080/sse"` in `claude_desktop_config.json`.

---

## 📲 Installing on Your Phone

1. Download `RemoteMCP-v*.apk` on your Android device.
2. Open the downloaded file and allow **Install unknown apps** if prompted.
3. Launch **Remote MCP** and grant the **Accessibility Service** permission to enable live screen interaction and on-screen gesture overlays.
4. Tap **Start Server** — your phone is now an AI-controllable MCP node!
