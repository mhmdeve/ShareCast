package com.mhmdeve.fileserver

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tiny HTTP/1.1 file server over a user-picked folder (Storage Access Framework).
 *
 * Routes:
 *   GET /                 small web UI (browse / play / download in any browser)
 *   GET /api/info         server name + whether a password is required (no auth)
 *   GET /api/list?path=   JSON listing of a folder
 *   GET /api/screen       MJPEG stream of the host screen (when sharing)
 *   POST /api/control     remote-control tap/swipe/back/home/recents
 *   GET /api/file?path=   file bytes with HTTP Range support, so video
 *                         players can seek / fast-forward without downloading
 *
 * Auth: when a password is set, /api/list and /api/file require it in the
 * X-FileShare-Password header (the app) or as ?pw= (browser links).
 * This is plain HTTP on the local network — fine for home Wi-Fi, not the internet.
 */
class HttpFileServer(
    private val context: Context,
    private val rootUri: Uri,
    val serverName: String,
    private val password: String,
    val port: Int
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    private var acceptThread: Thread? = null
    private val clients: MutableSet<Socket> =
        Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())

    val isRunning: Boolean get() = running.get()
    val passwordRequired: Boolean get() = password.isNotEmpty()

    fun start() {
        // SO_REUSEADDR must be set before bind, otherwise a quick
        // stop/start can fail with "Address already in use" (TIME_WAIT).
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(port))
        serverSocket = socket
        running.set(true)
        acceptThread = Thread {
            while (running.get()) {
                try {
                    val client = socket.accept()
                    clients.add(client)
                    pool.execute {
                        try {
                            handle(client)
                        } finally {
                            clients.remove(client)
                        }
                    }
                } catch (_: Exception) {
                    if (running.get()) Thread.sleep(100)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        // Close live connections too, so an in-progress stream/download
        // actually stops instead of serving the file to the end.
        for (client in clients) {
            try { client.close() } catch (_: Exception) {}
        }
        clients.clear()
        pool.shutdownNow()
    }

    // ------------------------------------------------------------------ http

    private data class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: ByteArray = ByteArray(0)
    )

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val request = readRequest(input) ?: run { socket.close(); return }

            when {
                request.path == "/api/control" && request.method == "POST" -> {
                    if (!authorized(request)) sendText(output, 401, "Unauthorized", "Password required")
                    else handleControl(output, request)
                }
                request.method != "GET" && request.method != "HEAD" ->
                    sendText(output, 405, "Method Not Allowed", "Only GET is supported")
                request.path == "/" || request.path == "/index.html" ->
                    sendBytes(output, 200, "OK", "text/html; charset=utf-8", WebUi.html(serverName).toByteArray(Charsets.UTF_8))
                request.path == "/api/info" -> {
                    val json = JSONObject()
                        .put("name", serverName)
                        .put("passwordRequired", passwordRequired)
                        .put("screenSharing", ScreenShareState.isSharing)
                        .put("controlAvailable", controlAvailable())
                        .put("version", 2)
                    sendBytes(output, 200, "OK", "application/json", json.toString().toByteArray(Charsets.UTF_8))
                }
                request.path == "/api/list" -> {
                    if (!authorized(request)) sendText(output, 401, "Unauthorized", "Password required")
                    else listFolder(output, request.query["path"] ?: "")
                }
                request.path == "/api/file" -> {
                    if (!authorized(request)) sendText(output, 401, "Unauthorized", "Password required")
                    else serveFile(output, request)
                }
                request.path == "/api/screen" -> {
                    if (!authorized(request)) sendText(output, 401, "Unauthorized", "Password required")
                    else serveScreen(output, socket)
                }
                else -> sendText(output, 404, "Not Found", "Not found")
            }
            output.flush()
        } catch (_: Exception) {
            // Client went away mid-stream (normal when a player stops) — ignore.
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun readRequest(input: InputStream): Request? {
        // Read header block up to the blank line.
        val buffer = StringBuilder()
        var last4 = ""
        while (buffer.length < 64 * 1024) {
            val b = input.read()
            if (b == -1) break
            buffer.append(b.toChar())
            last4 = (last4 + b.toChar()).takeLast(4)
            if (last4 == "\r\n\r\n") break
        }
        val lines = buffer.toString().split("\r\n")
        if (lines.isEmpty()) return null
        val parts = lines[0].split(" ")
        if (parts.size < 2) return null
        val method = parts[0]
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = mutableMapOf<String, String>()
        target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.forEach { pair ->
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            query[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(v, "UTF-8")
        }
        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] =
                    lines[i].substring(idx + 1).trim()
            }
        }
        var body = ByteArray(0)
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength > 0) {
            val toRead = minOf(contentLength, 64 * 1024)
            body = ByteArray(toRead)
            var read = 0
            while (read < toRead) {
                val n = input.read(body, read, toRead - read)
                if (n == -1) break
                read += n
            }
            if (read < toRead) body = body.copyOf(read)
        }
        return Request(method, URLDecoder.decode(path, "UTF-8"), query, headers, body)
    }

    // ---------------------------------------------------------- screen mirror

    private fun controlAllowedByHost(): Boolean =
        Util.prefs(context).getBoolean("allowControl", false)

    private fun controlAvailable(): Boolean =
        controlAllowedByHost() && ControlAccessibilityService.isEnabled

    /** MJPEG stream of the host screen; frames come from ScreenShareService. */
    private fun serveScreen(output: OutputStream, socket: Socket) {
        if (!ScreenShareState.isSharing) {
            sendText(output, 409, "Conflict", "Host is not sharing their screen")
            return
        }
        socket.soTimeout = 0
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
            "Cache-Control: no-cache, no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.flush()

        var lastSeq = -1L
        while (running.get() && ScreenShareState.isSharing && !socket.isClosed) {
            val seq = ScreenShareState.frameSeq
            val jpeg = ScreenShareState.latestJpeg
            if (jpeg == null || seq == lastSeq) {
                Thread.sleep(30)
                continue
            }
            lastSeq = seq
            val part = "--frame\r\nContent-Type: image/jpeg\r\n" +
                "Content-Length: ${jpeg.size}\r\n\r\n"
            output.write(part.toByteArray(Charsets.UTF_8))
            output.write(jpeg)
            output.write("\r\n".toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    /** Remote-control input; host must have enabled it + accessibility. */
    private fun handleControl(output: OutputStream, request: Request) {
        if (!controlAllowedByHost()) {
            sendText(
                output, 403, "Forbidden",
                "Remote control is turned off on the host phone " +
                    "(Create Server > Allow remote control)"
            )
            return
        }
        val service = ControlAccessibilityService.instance
        if (service == null) {
            sendText(
                output, 409, "Conflict",
                "Control permission is not enabled on the host phone " +
                    "(Settings > Accessibility > WiFi File Share control)"
            )
            return
        }
        val json = try {
            JSONObject(String(request.body, Charsets.UTF_8))
        } catch (_: Exception) {
            sendText(output, 400, "Bad Request", "Invalid JSON")
            return
        }
        val ok = when (json.optString("action")) {
            "tap" -> service.tap(
                json.optDouble("x", 0.5).toFloat(),
                json.optDouble("y", 0.5).toFloat()
            )
            "longpress" -> service.tap(
                json.optDouble("x", 0.5).toFloat(),
                json.optDouble("y", 0.5).toFloat(),
                longPress = true
            )
            "swipe" -> service.swipe(
                json.optDouble("x", 0.5).toFloat(),
                json.optDouble("y", 0.5).toFloat(),
                json.optDouble("x2", 0.5).toFloat(),
                json.optDouble("y2", 0.5).toFloat(),
                json.optLong("duration", 300)
            )
            "back", "home", "recents", "notifications" ->
                service.global(json.optString("action"))
            else -> false
        }
        val reply = JSONObject().put("ok", ok)
        sendBytes(
            output, if (ok) 200 else 400, if (ok) "OK" else "Bad Request",
            "application/json", reply.toString().toByteArray(Charsets.UTF_8)
        )
    }

    private fun authorized(request: Request): Boolean {
        if (password.isEmpty()) return true
        val header = request.headers[ApiClient.PASSWORD_HEADER.lowercase()]
        if (header != null) {
            // Clients URL-encode the header so non-ASCII passwords survive
            // HTTP header encoding; also accept the raw value so older
            // builds (raw ASCII password) keep working.
            if (header == password) return true
            val decoded = try {
                URLDecoder.decode(header, "UTF-8")
            } catch (_: Exception) {
                null
            }
            return decoded == password
        }
        // Browser links pass ?pw=, already URL-decoded while parsing.
        return request.query["pw"] == password
    }

    // ------------------------------------------------------------------ files

    private fun resolve(relPath: String): DocumentFile? {
        var current = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        val segments = relPath.split('/').filter { it.isNotEmpty() && it != "." }
        for (segment in segments) {
            if (segment == "..") return null
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    private fun listFolder(output: OutputStream, relPath: String) {
        val folder = resolve(relPath)
        if (folder == null || !folder.isDirectory) {
            sendText(output, 404, "Not Found", "Folder not found")
            return
        }
        val entries = JSONArray()
        val children = folder.listFiles()
            .sortedWith(compareByDescending<DocumentFile> { it.isDirectory }
                .thenBy { (it.name ?: "").lowercase() })
        for (child in children) {
            val name = child.name ?: continue
            val childPath = if (relPath.isEmpty()) name else "$relPath/$name"
            entries.put(
                JSONObject()
                    .put("name", name)
                    .put("path", childPath)
                    .put("isDir", child.isDirectory)
                    .put("size", if (child.isDirectory) -1 else child.length())
                    .put("mime", child.type ?: Util.mimeFor(name))
            )
        }
        val json = JSONObject().put("path", relPath).put("entries", entries)
        sendBytes(output, 200, "OK", "application/json", json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun serveFile(output: OutputStream, request: Request) {
        val relPath = request.query["path"] ?: ""
        val doc = resolve(relPath)
        if (doc == null || !doc.isFile) {
            sendText(output, 404, "Not Found", "File not found")
            return
        }
        val name = doc.name ?: "file"
        val length = doc.length()
        val mime = doc.type ?: Util.mimeFor(name)
        val download = request.query["download"] == "1"

        // Parse Range: bytes=start-end  (players use this to seek)
        var start = 0L
        var end = length - 1
        var partial = false
        val range = request.headers["range"]
        if (range != null && range.startsWith("bytes=") && length > 0) {
            val spec = range.removePrefix("bytes=").substringBefore(',')
            val startStr = spec.substringBefore('-').trim()
            val endStr = spec.substringAfter('-', "").trim()
            when {
                startStr.isEmpty() && endStr.isNotEmpty() -> {
                    // Suffix range: last N bytes
                    val suffix = endStr.toLongOrNull() ?: 0
                    start = maxOf(0, length - suffix)
                }
                startStr.isNotEmpty() -> {
                    start = startStr.toLongOrNull() ?: 0
                    if (endStr.isNotEmpty()) end = minOf(endStr.toLongOrNull() ?: end, length - 1)
                }
            }
            if (start > end || start >= length) {
                val headers = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                    "Content-Range: bytes */$length\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                output.write(headers.toByteArray(Charsets.UTF_8))
                return
            }
            partial = true
        }
        val count = if (length == 0L) 0 else end - start + 1

        val disposition = if (download) "attachment" else "inline"
        val encodedName = Util.encode(name).replace("+", "%20")
        val headers = StringBuilder()
        headers.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        headers.append("Content-Type: $mime\r\n")
        headers.append("Content-Length: $count\r\n")
        headers.append("Accept-Ranges: bytes\r\n")
        if (partial) headers.append("Content-Range: bytes $start-$end/$length\r\n")
        headers.append("Content-Disposition: $disposition; filename*=UTF-8''$encodedName\r\n")
        headers.append("Connection: close\r\n\r\n")
        output.write(headers.toString().toByteArray(Charsets.UTF_8))

        if (request.method == "HEAD" || count == 0L) return

        val input = openAt(doc, start) ?: return
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            var remaining = count
            while (remaining > 0) {
                val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read == -1) break
                output.write(buffer, 0, read)
                remaining -= read
            }
        }
    }

    /**
     * Opens [doc] positioned at [start] for a Range response.
     *
     * Seeking via the file descriptor is O(1) for local files. The old
     * approach — openInputStream + skip — reads and discards everything
     * before [start], so sliding to near the end of a large video made
     * the server re-read gigabytes before sending a byte, easily blowing
     * past the player's 20s read timeout. Falls back to skip for
     * providers whose descriptor is not seekable.
     */
    private fun openAt(doc: DocumentFile, start: Long): InputStream? {
        try {
            val pfd = context.contentResolver.openFileDescriptor(doc.uri, "r")
            if (pfd != null) {
                val stream = ParcelFileDescriptor.AutoCloseInputStream(pfd)
                try {
                    if (start > 0) stream.channel.position(start)
                    return stream
                } catch (_: Exception) {
                    try { stream.close() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
            // Fall through to the plain stream below.
        }
        val input = context.contentResolver.openInputStream(doc.uri) ?: return null
        if (start > 0) skipFully(input, start)
        return input
    }

    private fun skipFully(stream: InputStream, bytes: Long) {
        var remaining = bytes
        val scratch = ByteArray(32 * 1024)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val read = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (read == -1) return
                remaining -= read
            }
        }
    }

    // ------------------------------------------------------------------ responses

    private fun sendText(output: OutputStream, code: Int, reason: String, body: String) =
        sendBytes(output, code, reason, "text/plain; charset=utf-8", body.toByteArray(Charsets.UTF_8))

    private fun sendBytes(output: OutputStream, code: Int, reason: String, type: String, body: ByteArray) {
        val headers = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $type\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.write(body)
    }
}
