package com.mhmdeve.fileserver

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/**
 * Opens a streamed video/audio file in a third-party player app
 * (MX Player, VLC, etc.) via an ACTION_VIEW chooser.
 *
 * The stream is an HTTP URL on the ShareCast server. Third-party players
 * cannot send our password header, so when the server is password
 * protected the password is appended as ?pw= (the server accepts that
 * for browser/external links). The header is also passed in the
 * "headers" extra for players that support it (e.g. MX Player).
 */
object ExternalPlayer {

    fun open(context: Context, url: String, password: String, title: String) {
        val streamUrl = if (password.isEmpty()) {
            url
        } else {
            val sep = if (url.contains('?')) "&" else "?"
            url + sep + "pw=" + Util.encode(password)
        }
        val mime = Util.mimeFor(title).let {
            if (it.startsWith("video/") || it.startsWith("audio/") ||
                it == "application/vnd.apple.mpegurl"
            ) it else "video/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_TITLE, title)
            if (password.isNotEmpty()) {
                putExtra(
                    "headers",
                    Bundle().apply {
                        putString(
                            ApiClient.PASSWORD_HEADER,
                            ApiClient.passwordHeaderValue(password)
                        )
                    }
                )
            }
        }
        try {
            context.startActivity(
                Intent.createChooser(intent, "Open in another player")
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "No other player app found. Install one like VLC or MX Player.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
