package com.mhmdeve.fileserver

import android.content.Context
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URLEncoder
import java.util.Locale

object Util {

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return "?"
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        return String.format(Locale.US, "%.1f %s", value, units[unit])
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private val videoExt = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "m4v", "3gp", "ts", "m2ts",
        "flv", "wmv", "mpg", "mpeg", "m3u8"
    )
    private val audioExt = setOf("mp3", "m4a", "aac", "ogg", "wav", "flac", "opus")
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.US)
    fun isVideo(name: String): Boolean = ext(name) in videoExt
    fun isAudio(name: String): Boolean = ext(name) in audioExt
    fun isImage(name: String): Boolean = ext(name) in imageExt

    fun iconResFor(file: RemoteFile): Int = when {
        file.isDir -> R.drawable.ic_folder
        isVideo(file.name) -> R.drawable.ic_movie
        isAudio(file.name) -> R.drawable.ic_music
        isImage(file.name) -> R.drawable.ic_image
        ext(file.name) in setOf("zip", "rar", "7z", "tar", "gz") -> R.drawable.ic_archive
        ext(file.name) == "apk" -> R.drawable.ic_apps
        else -> R.drawable.ic_description
    }

    fun mimeFor(name: String): String = when (ext(name)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "ts", "m2ts" -> "video/mp2t"
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "apk" -> "application/vnd.android.package-archive"
        "txt", "md" -> "text/plain"
        "json" -> "application/json"
        "html" -> "text/html"
        else -> "application/octet-stream"
    }

    /** All usable IPv4 addresses of this device (Wi-Fi first). */
    fun localIpAddresses(): List<String> {
        val result = mutableListOf<Pair<Int, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val priority = when {
                    iface.name.startsWith("wlan") -> 0
                    iface.name.startsWith("eth") -> 1
                    iface.name.startsWith("ap") -> 2
                    else -> 3
                }
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        result.add(priority to (addr.hostAddress ?: continue))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result.sortedBy { it.first }.map { it.second }.distinct()
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences("wifi_file_share", Context.MODE_PRIVATE)
}
