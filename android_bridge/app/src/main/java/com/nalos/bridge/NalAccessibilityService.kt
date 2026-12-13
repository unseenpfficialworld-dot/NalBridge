package com.nalos.bridge

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NalAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NalAccessibilityService? = null
        const val PORT = 8765
    }

    private var serverSocket: ServerSocket? = null
    private val serverExecutor = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var lastPackage = ""

    private val aiKeywords = listOf(
        "chatgpt", "openai", "deepseek", "claude", "anthropic", "gemini", "bard",
        "kimi", "moonshot", "grok", "perplexity", "qwen", "minimax", "vibe",
        "mistral", "indus", "sarvam", "z chat", "z.ai", "zhipu", "glm",
        "keep", "sheets", "notebook", "drive", "flow"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        startLocalServer()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.let { lastPackage = it }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        instance = null
        super.onDestroy()
    }

    private fun startLocalServer() {
        if (running) return
        running = true
        serverExecutor.execute {
            try {
                serverSocket = ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"))
                while (running) {
                    val client = serverSocket?.accept() ?: break
                    serverExecutor.execute { handleClient(client) }
                }
            } catch (_: Exception) {}
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 15000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1]

                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.lowercase().startsWith("content-length:")) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                var body = ""
                if (contentLength > 0) {
                    val buf = CharArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = reader.read(buf, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    body = String(buf, 0, read)
                }

                val responseJson = when {
                    method == "GET" && path == "/health" -> JSONObject().apply {
                        put("status", "ok")
                        put("accessibility_connected", true)
                        put("foreground_package", lastPackage)
                        put("port", PORT)
                    }
                    method == "GET" && path == "/apps" -> JSONObject().apply {
                        put("ok", true)
                        put("apps", JSONArray(discoverAiApps()))
                    }
                    method == "GET" && path == "/dump" -> JSONObject().apply {
                        put("ok", true)
                        put("package", rootInActiveWindow?.packageName?.toString() ?: "")
                        put("nodes", dumpVisibleNodes())
                    }
                    method == "POST" && path == "/prompt" -> {
                        val req = JSONObject(if (body.isBlank()) "{}" else body)
                        executePromptTask(
                            pkg = req.optString("package", ""),
                            prompt = req.optString("prompt", ""),
                            timeoutSec = req.optInt("timeout_sec", 90)
                        )
                    }
                    else -> JSONObject().apply {
                        put("ok", false)
                        put("error", "Unknown endpoint: $method $path")
                    }
                }

                val outBytes = responseJson.toString().toByteArray(StandardCharsets.UTF_8)
                val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${outBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                s.getOutputStream().write(headers.toByteArray(StandardCharsets.UTF_8))
                s.getOutputStream().write(outBytes)
                s.getOutputStream().flush()
            } catch (e: Exception) {
                try {
                    val err = JSONObject().put("ok", false).put("error", e.message ?: "error").toString()
                    val b = err.toByteArray(StandardCharsets.UTF_8)
                    val h = "HTTP/1.1 500 Internal Server Error\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().write(h.toByteArray(StandardCharsets.UTF_8))
                    s.getOutputStream().write(b)
                } catch (_: Exception) {}
            }
        }
    }

    fun discoverAiApps(): List<JSONObject> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        val out = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString()
            val hay = "$pkg $label".lowercase()
            if (aiKeywords.any { hay.contains(it) } && seen.add(pkg)) {
                out.add(JSONObject().put("label", label).put("package", pkg))
            }
        }
        return out.sortedBy { it.optString("label").lowercase() }
    }

    private fun dumpVisibleNodes(): JSONArray {
        val arr = JSONArray()
        val root = rootInActiveWindow ?: return arr
        collectNodes(root) { n ->
            val txt = n.text?.toString() ?: ""
            val desc = n.contentDescription?.toString() ?: ""
            if (txt.isNotBlank() || desc.isNotBlank() || n.isEditable) {
                arr.put(JSONObject().apply {
                    put("cls", n.className?.toString()?.substringAfterLast(".") ?: "")
                    put("id", n.viewIdResourceName ?: "")
                    put("text", txt.take(120))
                    put("desc", desc.take(120))
                    put("editable", n.isEditable)
                    put("clickable", n.isClickable)
                })
            }
        }
        return arr
    }

    private fun executePromptTask(pkg: String, prompt: String, timeoutSec: Int): JSONObject {
        val t0 = System.currentTimeMillis()
        if (pkg.isBlank() || prompt.isBlank()) {
            return JSONObject().put("ok", false).put("error", "package and prompt are required")
        }

        // 1. Launch target AI app
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            ?: return JSONObject().put("ok", false).put("error", "App not installed: $pkg")
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(launchIntent)

        // 2. Wait for EditText / editable input field
        var inputNode: AccessibilityNodeInfo? = null
        val waitEnd = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < waitEnd && inputNode == null) {
            Thread.sleep(400)
            inputNode = findInputNode(rootInActiveWindow)
        }
        if (inputNode == null) {
            return JSONObject().put("ok", false).put("error", "Input box not found in $pkg")
        }

        // 3. Put prompt via ACTION_SET_TEXT (and clipboard fallback)
        setClipboardText(prompt)
        inputNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        Thread.sleep(250)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, prompt)
        }
        val setOk = inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            inputNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        Thread.sleep(500)

        // 4. Find and tap Send button
        val sendBtn = findSendButton(rootInActiveWindow)
        if (sendBtn == null) {
            return JSONObject().put("ok", false).put("error", "Send button not found in $pkg")
        }
        clickNodeOrParent(sendBtn)

        // 5. Wait for AI generation to complete (Stop disappears + text stabilizes)
        Thread.sleep(2000)
        var lastSnapshot = ""
        var stableCount = 0
        val deadline = System.currentTimeMillis() + (timeoutSec * 1000L)
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1500)
            val root = rootInActiveWindow ?: continue
            val isGenerating = hasStopButton(root)
            val snap = extractAllScreenText(root)
            if (!isGenerating && snap.isNotBlank() && snap == lastSnapshot) {
                stableCount++
                if (stableCount >= 2) break
            } else {
                stableCount = 0
                lastSnapshot = snap
            }
        }

        // 6. Prefer clicking the latest Copy button to get 100% full text via Clipboard
        var finalResponse = ""
        val copyBtn = findLastCopyButton(rootInActiveWindow)
        if (copyBtn != null) {
            setClipboardText("")
            clickNodeOrParent(copyBtn)
            Thread.sleep(600)
            val clip = getClipboardText()
            if (clip.isNotBlank() && clip != prompt) {
                finalResponse = clip
            }
        }
        if (finalResponse.isBlank()) {
            finalResponse = extractBestAssistantBlock(rootInActiveWindow, prompt)
        }

        val elapsed = (System.currentTimeMillis() - t0) / 1000.0
        return JSONObject().apply {
            put("ok", finalResponse.isNotBlank())
            put("package", pkg)
            put("response", finalResponse)
            put("method", if (copyBtn != null) "copy_button_clipboard" else "screen_text_fallback")
            put("elapsed_sec", String.format("%.2f", elapsed).toDouble())
        }
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, visitor: (AccessibilityNodeInfo) -> Unit) {
        if (node == null) return
        visitor(node)
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), visitor)
        }
    }

    private fun findInputNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        collectNodes(root) { n ->
            if (found == null && (n.isEditable || n.className?.toString()?.contains("EditText") == true)) {
                found = n
            }
        }
        return found
    }

    private fun findSendButton(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val sendHints = listOf("send", "submit", "ask", "भेजें", "arrow", "enter")
        var best: AccessibilityNodeInfo? = null
        collectNodes(root) { n ->
            val desc = (n.contentDescription?.toString() ?: "").lowercase()
            val txt = (n.text?.toString() ?: "").lowercase()
            val id = (n.viewIdResourceName ?: "").lowercase()
            if (sendHints.any { desc.contains(it) || txt == it || id.contains(it) }) {
                if (n.isClickable || n.parent?.isClickable == true) {
                    best = n
                }
            }
        }
        return best
    }

    private fun hasStopButton(root: AccessibilityNodeInfo?): Boolean {
        var found = false
        collectNodes(root) { n ->
            val desc = (n.contentDescription?.toString() ?: "").lowercase()
            val txt = (n.text?.toString() ?: "").lowercase()
            if (desc.contains("stop") || txt == "stop" || desc.contains("generating") || desc.contains("cancel")) {
                found = true
            }
        }
        return found
    }

    private fun findLastCopyButton(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var last: AccessibilityNodeInfo? = null
        collectNodes(root) { n ->
            val desc = (n.contentDescription?.toString() ?: "").lowercase()
            val txt = (n.text?.toString() ?: "").lowercase()
            if ((desc.contains("copy") || txt == "copy" || desc.contains("कॉपी")) &&
                (n.isClickable || n.parent?.isClickable == true)
            ) {
                last = n
            }
        }
        return last
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo) {
        if (node.isClickable) {
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            node.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun extractAllScreenText(root: AccessibilityNodeInfo?): String {
        val sb = StringBuilder()
        collectNodes(root) { n ->
            val t = n.text?.toString()?.trim()
            if (!t.isNullOrBlank() && !n.isEditable) {
                sb.appendLine(t)
            }
        }
        return sb.toString()
    }

    private fun extractBestAssistantBlock(root: AccessibilityNodeInfo?, prompt: String): String {
        val blocks = mutableListOf<String>()
        collectNodes(root) { n ->
            val t = n.text?.toString()?.trim()
            if (!t.isNullOrBlank() && !n.isEditable && t != prompt && t.length > 12) {
                blocks.add(t)
            }
        }
        return blocks.joinToString("\n\n")
    }

    private fun setClipboardText(text: String) {
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("nal_prompt", text))
            } catch (_: Exception) {}
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
    }

    private fun getClipboardText(): String {
        val ref = AtomicReference("")
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = cm.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    ref.set(clip.getItemAt(0).coerceToText(this)?.toString() ?: "")
                }
            } catch (_: Exception) {}
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        return ref.get()
    }
}
