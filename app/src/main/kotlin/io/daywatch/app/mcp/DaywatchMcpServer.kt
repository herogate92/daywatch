package io.daywatch.app.mcp

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.util.Log
import io.daywatch.app.data.db.DaywatchDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class McpServerState(
    val isRunning: Boolean = false,
    val localIp: String = "127.0.0.1",
    val port: Int = DaywatchMcpServer.PORT,
    /** Identifies this phone's certificate to the PC. Empty until the server has started once. */
    val fingerprint: String = "",
    val lastClientInfo: String? = null
)

/**
 * Local Wi-Fi Read-Only MCP endpoint running inside the Android phone app.
 * Only exposes read-only tools: `search`, `read_transcript`, `read_note`, `list_todos`, `daily_summary`.
 * Write, edit, or delete operations do not exist. Everything travels over TLS with the phone's own
 * certificate ([McpTlsIdentity]) and needs the passcode.
 */
class DaywatchMcpServer(
    private val context: Context,
    private val dao: DaywatchDao,
    private val scope: CoroutineScope
) {
    companion object {
        const val PORT = 38472
        private const val TAG = "DaywatchMcp"
        private val json = Json { ignoreUnknownKeys = true }
    }

    private val _state = MutableStateFlow(McpServerState(localIp = resolveLocalIpv4(context)))
    val state: StateFlow<McpServerState> = _state.asStateFlow()

    @Volatile
    private var activePasscode: String = ""
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun start(passcode: String) {
        activePasscode = passcode
        if (_state.value.isRunning) {
            _state.value = _state.value.copy(localIp = resolveLocalIpv4(context))
            return
        }

        acceptJob = scope.launch(Dispatchers.IO) {
            val fingerprint: String
            val ss: ServerSocket
            try {
                fingerprint = McpTlsIdentity.fingerprint()
                ss = McpTlsIdentity.serverSocketFactory().createServerSocket(PORT)
            } catch (e: Exception) {
                Log.w(TAG, "MCP server could not start", e)
                return@launch
            }
            serverSocket = ss
            _state.value = McpServerState(
                isRunning = true,
                localIp = resolveLocalIpv4(context),
                port = PORT,
                fingerprint = fingerprint
            )
            try {
                while (isActive && !ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        // A port scan, a plain HTTP request, or a dropped connection must not end the app
                        runCatching { handleClient(client) }
                            .onFailure { Log.w(TAG, "MCP request failed: ${it.message}") }
                    }
                }
            } finally {
                stop()
            }
        }
    }

    fun updatePasscode(passcode: String) {
        activePasscode = passcode
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(isRunning = false)
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val output = BufferedOutputStream(s.getOutputStream())

            val rawHeaders = readHeaders(input) ?: return
            val lines = rawHeaders.split("\r\n")
            val requestLine = lines.firstOrNull()?.split(" ") ?: return
            if (requestLine.size < 2) return
            val method = requestLine[0]
            val path = requestLine[1].substringBefore('?')

            val headers = lines.drop(1)
                .mapNotNull { line ->
                    val idx = line.indexOf(':')
                    if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                    else null
                }.toMap()

            val authHeader = headers["authorization"].orEmpty()
            val expected = "Bearer $activePasscode"
            val authorized = activePasscode.isNotBlank() && MessageDigest.isEqual(
                authHeader.toByteArray(Charsets.UTF_8),
                expected.toByteArray(Charsets.UTF_8)
            )
            if (!authorized) {
                writeHttpResponse(output, 401, """{"error":"Unauthorized"}""")
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1_048_576) ?: 0
            val bodyBytes = ByteArray(contentLength)
            var readSoFar = 0
            while (readSoFar < contentLength) {
                val n = input.read(bodyBytes, readSoFar, contentLength - readSoFar)
                if (n <= 0) break
                readSoFar += n
            }
            val bodyText = bodyBytes.toString(Charsets.UTF_8)

            _state.value = _state.value.copy(
                lastClientInfo = "${s.inetAddress.hostAddress} · $path"
            )

            if (method == "GET" && path == "/health") {
                writeHttpResponse(output, 200, """{"ok":true,"mode":"read-only"}""")
                return
            }

            if (method == "POST" && path == "/mcp/tool") {
                val reqObj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
                if (reqObj == null) {
                    writeHttpResponse(output, 400, """{"error":"Invalid JSON"}""")
                    return
                }
                val toolName = reqObj["name"]?.jsonPrimitive?.content.orEmpty()
                val args = reqObj["arguments"] as? JsonObject ?: buildJsonObject {}
                val resultJson = executeReadOnlyTool(toolName, args)
                writeHttpResponse(output, 200, resultJson)
                return
            }

            writeHttpResponse(output, 404, """{"error":"Not Found"}""")
        }
    }

    private suspend fun executeReadOnlyTool(name: String, args: JsonObject): String {
        return when (name) {
            "search" -> {
                val query = args["query"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (query.isEmpty()) {
                    """{"matches":[]}"""
                } else {
                    val hits = dao.searchSegments(escapeLike(query), limit = 25)
                    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)
                    buildJsonObject {
                        put(
                            "matches",
                            buildJsonArray {
                                hits.forEach { hit ->
                                    add(
                                        buildJsonObject {
                                            put("conversationId", hit.conversationId)
                                            put("title", hit.conversationTitle)
                                            put("timestamp", timeFmt.format(Date(hit.startedAtMs + hit.startMs)))
                                            put("text", hit.text)
                                        }
                                    )
                                }
                            }
                        )
                    }.toString()
                }
            }

            "read_transcript" -> {
                val convId = args["conversationId"]?.jsonPrimitive?.content?.trim().orEmpty()
                val conv = dao.getConversation(convId)
                if (conv == null) {
                    """{"error":"Conversation not found"}"""
                } else {
                    val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)
                    buildJsonObject {
                        put("conversationId", conv.conversation.id)
                        put("title", conv.conversation.title)
                        put("startedAt", timeFmt.format(Date(conv.conversation.startedAtMs)))
                        put("summary", conv.conversation.summary)
                        put(
                            "segments",
                            buildJsonArray {
                                conv.segments.sortedBy { it.startMs }.forEach { seg ->
                                    add(
                                        buildJsonObject {
                                            put("startMs", seg.startMs)
                                            put("endMs", seg.endMs)
                                            put("text", seg.text)
                                        }
                                    )
                                }
                            }
                        )
                    }.toString()
                }
            }

            "read_note" -> {
                val id = args["id"]?.jsonPrimitive?.content?.trim().orEmpty()
                val note = dao.getNoteWithTodos(id) ?: dao.getNoteForConversation(id)
                if (note == null) {
                    """{"error":"Note not found"}"""
                } else {
                    buildJsonObject {
                        put("id", note.note.id)
                        put("conversationId", note.note.conversationId)
                        put("title", note.note.title)
                        put("summary", note.note.summary)
                        put(
                            "keyPoints",
                            buildJsonArray {
                                note.note.keyPointsJoined.lines().filter { it.isNotBlank() }.forEach {
                                    add(it)
                                }
                            }
                        )
                        put(
                            "todos",
                            buildJsonArray {
                                note.todos.forEach { todo ->
                                    add(
                                        buildJsonObject {
                                            put("content", todo.content)
                                            put("isCompleted", todo.isCompleted)
                                        }
                                    )
                                }
                            }
                        )
                    }.toString()
                }
            }

            "list_todos" -> {
                val includeCompleted = args["includeCompleted"]?.jsonPrimitive?.booleanOrNull ?: false
                buildJsonObject {
                    put(
                        "todos",
                        buildJsonArray {
                            dao.getAllNotesWithTodos().forEach { note ->
                                note.todos.filter { includeCompleted || !it.isCompleted }.forEach { todo ->
                                    add(
                                        buildJsonObject {
                                            put("content", todo.content)
                                            put("isCompleted", todo.isCompleted)
                                            put("day", note.note.dayKey)
                                            put("noteId", note.note.id)
                                            put("noteTitle", note.note.title)
                                            put("conversationId", note.note.conversationId)
                                        }
                                    )
                                }
                            }
                        }
                    )
                }.toString()
            }

            "daily_summary" -> {
                val day = args["day"]?.jsonPrimitive?.content?.trim().orEmpty()
                    .ifEmpty { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
                val convs = dao.getByDay(day)
                val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)
                buildJsonObject {
                    put("day", day)
                    put("conversationCount", convs.size)
                    put("totalMinutes", convs.sumOf { it.conversation.durationMs } / 60_000L)
                    put(
                        "conversations",
                        buildJsonArray {
                            convs.forEach { c ->
                                add(
                                    buildJsonObject {
                                        put("conversationId", c.conversation.id)
                                        put("time", timeFmt.format(Date(c.conversation.startedAtMs)))
                                        put("title", c.conversation.title)
                                        put("summary", c.conversation.summary)
                                    }
                                )
                            }
                        }
                    )
                }.toString()
            }

            else -> """{"error":"Unknown or disallowed tool (read-only only)"}"""
        }
    }

    /** The query is plain text, so its % and _ must not work as wildcards. */
    private fun escapeLike(text: String): String = text.replace(Regex("[\\\\%_]")) { "\\" + it.value }

    private fun readHeaders(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var match = 0
        while (sb.length < 16_384) {
            val b = input.read()
            if (b == -1) return null
            sb.append(b.toChar())
            match = when {
                match == 0 && b == '\r'.code -> 1
                match == 1 && b == '\n'.code -> 2
                match == 2 && b == '\r'.code -> 3
                match == 3 && b == '\n'.code -> return sb.toString()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun writeHttpResponse(output: BufferedOutputStream, status: Int, jsonBody: String) {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status $statusText\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bodyBytes)
        output.flush()
    }

    private fun resolveLocalIpv4(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = cm?.activeNetwork
        val linkProps: LinkProperties? = cm?.getLinkProperties(activeNetwork)
        val addr = linkProps?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
        return addr?.hostAddress ?: "127.0.0.1"
    }
}
