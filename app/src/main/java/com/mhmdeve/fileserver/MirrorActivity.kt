package com.mhmdeve.fileserver

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Shows the host phone's screen (MJPEG stream) and sends touch control back:
 * tap = tap, long-press = long-press, swipe = swipe, plus Back/Home/Recents.
 * Control only works when the host enabled "Allow remote control" and the
 * accessibility permission on their phone.
 */
class MirrorActivity : AppCompatActivity() {

    private lateinit var base: String
    private lateinit var password: String
    private lateinit var serverName: String

    private lateinit var imageView: ImageView
    private lateinit var statusLabel: TextView
    private var bitmapWidth = 0
    private var bitmapHeight = 0

    @Volatile private var streaming = false
    private var connection: HttpURLConnection? = null
    private val controlExecutor = Executors.newSingleThreadExecutor()
    private var lastControlErrorAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        base = intent.getStringExtra(EXTRA_BASE) ?: ""
        password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        serverName = intent.getStringExtra(EXTRA_NAME) ?: "Server"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val toolbar = Ui.toolbar(this, serverName) { finish() }
        toolbar.menu.add(0, 1, 0, "Reconnect")
            .setIcon(R.drawable.ic_refresh)
            .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
        toolbar.menu.findItem(1).icon?.setTint(Ui.TEXT)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == 1) {
                startStream()
                true
            } else {
                false
            }
        }
        root.addView(toolbar)
        Ui.applyInsets(root)

        statusLabel = TextView(this).apply {
            text = "Connecting…"
            textSize = 14f
            setTextColor(Ui.MUTED)
            setBackgroundColor(Ui.BG)
            setPadding(Ui.dp(this@MirrorActivity, 16), 0, Ui.dp(this@MirrorActivity, 16),
                Ui.dp(this@MirrorActivity, 8))
        }
        root.addView(statusLabel)

        imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setOnTouchListener { _, event -> onMirrorTouch(event); true }
        }
        root.addView(imageView)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(this@MirrorActivity, 999).toFloat()
            }
            setPadding(
                Ui.dp(this@MirrorActivity, 10), Ui.dp(this@MirrorActivity, 8),
                Ui.dp(this@MirrorActivity, 10), Ui.dp(this@MirrorActivity, 8)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.dp(this@MirrorActivity, 8)
                bottomMargin = Ui.dp(this@MirrorActivity, 8)
            }
        }
        controls.addView(controlButton("Back", R.drawable.ic_arrow_back) { sendControl(JSONObject().put("action", "back")) })
        controls.addView(controlButton("Home", R.drawable.ic_home) { sendControl(JSONObject().put("action", "home")) })
        controls.addView(controlButton("Recents", R.drawable.ic_recents) { sendControl(JSONObject().put("action", "recents")) })
        root.addView(controls)

        setContentView(root)
        startStream()
    }

    private fun controlButton(
        text: String,
        iconRes: Int,
        onClick: () -> Unit
    ): com.google.android.material.button.MaterialButton =
        Ui.smallButton(this, text, iconRes = iconRes).apply {
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this@MirrorActivity, 48)
            ).apply { rightMargin = Ui.dp(this@MirrorActivity, 10) }
            setOnClickListener { onClick() }
        }

    // ------------------------------------------------------------ streaming

    private fun startStream() {
        stopStream()
        streaming = true
        statusLabel.text = "Connecting…"
        Thread { streamLoop() }.apply { isDaemon = true; start() }
    }

    private fun stopStream() {
        streaming = false
        try { connection?.disconnect() } catch (_: Exception) {}
        connection = null
    }

    private fun streamLoop() {
        try {
            val conn = URL(ApiClient.screenUrl(base)).openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            if (password.isNotEmpty()) {
                conn.setRequestProperty(
                    ApiClient.PASSWORD_HEADER, ApiClient.passwordHeaderValue(password)
                )
            }
            val code = conn.responseCode
            if (code != 200) {
                val message = when (code) {
                    401 -> "Wrong password for this server."
                    409 -> "Host is not sharing their screen yet. Ask them to tap " +
                        "\"Start screen sharing\" on the Create Server screen, then tap Reconnect."
                    else -> "Server returned HTTP $code"
                }
                runOnUiThread { statusLabel.text = message }
                return
            }
            runOnUiThread {
                statusLabel.text = "Live — tap, long-press or swipe on the screen to control it"
            }
            val input = BufferedInputStream(conn.inputStream)
            while (streaming) {
                val jpeg = readMjpegFrame(input) ?: break
                val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: continue
                bitmapWidth = bitmap.width
                bitmapHeight = bitmap.height
                runOnUiThread { if (streaming) imageView.setImageBitmap(bitmap) }
            }
        } catch (e: Exception) {
            if (streaming) {
                runOnUiThread {
                    statusLabel.text = "Stream stopped (${e.message}). Tap Reconnect."
                }
            }
        }
    }

    /** Reads one part of a multipart/x-mixed-replace MJPEG stream. */
    private fun readMjpegFrame(input: BufferedInputStream): ByteArray? {
        // Skip lines until the boundary, then read part headers.
        var contentLength = -1
        while (true) {
            val line = readLine(input) ?: return null
            if (line.startsWith("--")) {
                // boundary; headers follow
                while (true) {
                    val header = readLine(input) ?: return null
                    if (header.isEmpty()) break
                    if (header.lowercase().startsWith("content-length:")) {
                        contentLength = header.substringAfter(':').trim().toIntOrNull() ?: -1
                    }
                }
                break
            }
        }
        if (contentLength <= 0) return null
        val bytes = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(bytes, read, contentLength - read)
            if (n == -1) return null
            read += n
        }
        return bytes
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString("UTF-8").trim()
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) break
        }
        return out.toString("UTF-8").trim()
    }

    // ------------------------------------------------------------ control

    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    /**
     * Maps a touch point to normalized 0..1 coords inside the shown image,
     * using the ImageView's own image matrix so the rect is exactly where
     * Android drew the frame (letterboxing included).
     */
    private fun normalized(event: MotionEvent): Pair<Float, Float>? {
        val drawable = imageView.drawable ?: return null
        val intrinsicW = drawable.intrinsicWidth.toFloat()
        val intrinsicH = drawable.intrinsicHeight.toFloat()
        if (intrinsicW <= 0 || intrinsicH <= 0) return null
        val rect = android.graphics.RectF(0f, 0f, intrinsicW, intrinsicH)
        imageView.imageMatrix.mapRect(rect)
        // imageMatrix is relative to the view's padding box.
        rect.offset(imageView.paddingLeft.toFloat(), imageView.paddingTop.toFloat())
        if (rect.width() <= 0 || rect.height() <= 0) return null
        val x = (event.x - rect.left) / rect.width()
        val y = (event.y - rect.top) / rect.height()
        if (x < -0.02f || x > 1.02f || y < -0.02f || y > 1.02f) return null
        return x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
    }

    private fun onMirrorTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downAt = System.currentTimeMillis()
            }
            MotionEvent.ACTION_UP -> {
                val start = normalized(
                    MotionEvent.obtain(event).apply { setLocation(downX, downY) }
                ) ?: return
                val end = normalized(event) ?: return
                val elapsed = System.currentTimeMillis() - downAt
                val moved = abs(event.x - downX) + abs(event.y - downY)
                val threshold = Ui.dp(this, 24)
                when {
                    moved < threshold && elapsed >= 450 ->
                        sendControl(
                            JSONObject().put("action", "longpress")
                                .put("x", start.first.toDouble())
                                .put("y", start.second.toDouble())
                        )
                    moved < threshold -> {
                        statusLabel.text = "Tap sent at " +
                            "${(end.first * 100).toInt()}%, ${(end.second * 100).toInt()}% " +
                            "of the host screen"
                        sendControl(
                            JSONObject().put("action", "tap")
                                .put("x", end.first.toDouble())
                                .put("y", end.second.toDouble())
                        )
                    }
                    else ->
                        sendControl(
                            JSONObject().put("action", "swipe")
                                .put("x", start.first.toDouble())
                                .put("y", start.second.toDouble())
                                .put("x2", end.first.toDouble())
                                .put("y2", end.second.toDouble())
                                .put("duration", elapsed.coerceIn(80, 2000))
                        )
                }
            }
        }
    }

    private fun sendControl(json: JSONObject) {
        controlExecutor.execute {
            try {
                ApiClient.control(base, password, json)
            } catch (e: Exception) {
                val now = System.currentTimeMillis()
                if (now - lastControlErrorAt > 4000) {
                    lastControlErrorAt = now
                    runOnUiThread {
                        Toast.makeText(this, e.message ?: "Control failed", Toast.LENGTH_LONG)
                            .show()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        stopStream()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BASE = "base"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_NAME = "name"
    }
}
