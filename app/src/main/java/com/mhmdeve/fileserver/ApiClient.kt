package com.mhmdeve.fileserver

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class RemoteFile(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val mime: String
)

data class ServerInfo(
    val name: String,
    val passwordRequired: Boolean,
    val screenSharing: Boolean = false,
    val controlAvailable: Boolean = false
)

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * Client side of the WiFi File Share protocol.
 *
 *   GET /api/info                  -> {"name": "...", "passwordRequired": bool}
 *   GET /api/list?path=<rel path>  -> {"entries": [ {name,path,isDir,size,mime}, ... ]}
 *   GET /api/file?path=<rel path>  -> file bytes, HTTP Range supported (video seeking)
 *
 * Password (when the server set one) is sent in the X-FileShare-Password header.
 */
object ApiClient {
    const val PASSWORD_HEADER = "X-FileShare-Password"

    /**
     * Password as sent in the header: URL-encoded UTF-8. Raw header values
     * cannot reliably carry non-ASCII characters (or leading/trailing
     * spaces), so an unencoded password with e.g. Urdu characters would
     * never match on the server even when typed correctly. The server
     * URL-decodes the header (and still accepts a raw ASCII password from
     * older builds).
     */
    fun passwordHeaderValue(password: String): String = Util.encode(password)

    /** Normalizes "192.168.1.5", "192.168.1.5:8080" or a full URL to "http://host:port". */
    fun normalizeBase(input: String): String {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return s
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        val uri = Uri.parse(s)
        val host = uri.host ?: return s
        val port = if (uri.port == -1) 8080 else uri.port
        return "${uri.scheme}://$host:$port"
    }

    fun screenUrl(base: String): String = "$base/api/screen"

    /** Sends one remote-control action (tap/swipe/back/home/recents). */
    fun control(base: String, password: String, json: JSONObject) {
        val conn = URL("$base/api/control").openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 5000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (password.isNotEmpty()) {
            conn.setRequestProperty(PASSWORD_HEADER, passwordHeaderValue(password))
        }
        try {
            conn.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val body = try {
                    conn.errorStream?.bufferedReader()?.readText()?.trim()
                } catch (_: Exception) {
                    null
                }
                throw ApiException(code, body?.ifEmpty { null } ?: "Control failed (HTTP $code)")
            }
        } finally {
            conn.disconnect()
        }
    }

    fun fileUrl(base: String, path: String, download: Boolean = false): String =
        "$base/api/file?path=${Util.encode(path)}" + if (download) "&download=1" else ""

    fun info(base: String): ServerInfo {
        val json = JSONObject(get("$base/api/info", ""))
        return ServerInfo(
            name = json.optString("name", "File Server"),
            passwordRequired = json.optBoolean("passwordRequired", false),
            screenSharing = json.optBoolean("screenSharing", false),
            controlAvailable = json.optBoolean("controlAvailable", false)
        )
    }

    fun list(base: String, password: String, path: String): List<RemoteFile> {
        val json = JSONObject(get("$base/api/list?path=${Util.encode(path)}", password))
        val entries = json.optJSONArray("entries") ?: return emptyList()
        val result = mutableListOf<RemoteFile>()
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            result.add(
                RemoteFile(
                    name = e.optString("name"),
                    path = e.optString("path"),
                    isDir = e.optBoolean("isDir"),
                    size = e.optLong("size", -1),
                    mime = e.optString("mime", "")
                )
            )
        }
        return result.sortedWith(
            compareByDescending<RemoteFile> { it.isDir }.thenBy { it.name.lowercase() }
        )
    }

    private fun get(url: String, password: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 15000
        conn.requestMethod = "GET"
        if (password.isNotEmpty()) conn.setRequestProperty(PASSWORD_HEADER, passwordHeaderValue(password))
        try {
            val code = conn.responseCode
            if (code == 401) throw ApiException(401, "Wrong or missing password")
            if (code !in 200..299) throw ApiException(code, "Server returned HTTP $code")
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                return reader.readText()
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads a file (video or anything else) into Downloads/WiFiFileShare via DownloadManager. */
    fun download(ctx: Context, base: String, password: String, file: RemoteFile) {
        try {
            val request = DownloadManager.Request(Uri.parse(fileUrl(base, file.path, download = true)))
                .setTitle(file.name)
                .setDescription("WiFi File Share")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "WiFiFileShare/${file.name}"
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
            if (password.isNotEmpty()) request.addRequestHeader(PASSWORD_HEADER, passwordHeaderValue(password))
            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(ctx, "Downloading ${file.name}…", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(ctx, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
