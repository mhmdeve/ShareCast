package com.mhmdeve.fileserver

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlin.math.abs

/**
 * Streams a video from the server (HTTP Range = instant seeking).
 *
 * Controls:
 *  - Play / pause, seek bar (slide), rewind / fast-forward 10s buttons
 *  - Double-tap left side: back 10s · double-tap right side: forward 10s
 *    (keep double-tapping to stack: 10s, 20s, 30s…)
 *  - Double-tap centre: play / pause
 *  - Swipe left/right anywhere: slide to seek, release to jump
 *  - Single tap: show / hide controls
 *  - Download button saves the video, speed button changes playback speed
 *  - Position is remembered per video and resumed next time
 */
class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var topBar: LinearLayout
    private lateinit var indicator: TextView
    private lateinit var speedButton: TextView

    private var url: String = ""
    private var base: String = ""
    private var path: String = ""
    private var password: String = ""
    private var title: String = ""
    private var size: Long = -1

    private val handler = Handler(Looper.getMainLooper())
    private var hideIndicatorRunnable: Runnable? = null

    // Double-tap stacking (10s, 20s, 30s…)
    private var tapStack = 0
    private var tapStackDirection = 0
    private var lastTapTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        url = intent.getStringExtra(EXTRA_URL) ?: ""
        base = intent.getStringExtra(EXTRA_BASE) ?: ""
        path = intent.getStringExtra(EXTRA_PATH) ?: ""
        password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        title = intent.getStringExtra(EXTRA_TITLE) ?: "Video"
        size = intent.getLongExtra(EXTRA_SIZE, -1)

        playerView = findViewById(R.id.playerView)
        topBar = findViewById(R.id.topBar)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars()
            )
            v.setPadding(v.paddingLeft, bars.top + Ui.dp(this, 8), v.paddingRight, v.paddingBottom)
            insets
        }
        indicator = findViewById(R.id.tvIndicator)
        speedButton = findViewById(R.id.btnSpeed)
        findViewById<TextView>(R.id.tvTitle).text = title
        findViewById<android.view.View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<android.view.View>(R.id.btnDownload).setOnClickListener {
            ApiClient.download(
                this, base, password,
                RemoteFile(title, path, isDir = false, size = size, mime = Util.mimeFor(title))
            )
        }
        speedButton.setOnClickListener { showSpeedDialog() }
        findViewById<android.view.View>(R.id.btnExternalPlayer).setOnClickListener {
            savePosition()
            player?.pause()
            ExternalPlayer.open(this, url, password, title)
        }

        setupGestures(findViewById(R.id.gestureLayer))
        initPlayer()
    }

    private fun initPlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("ShareCast/2.0")
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
        if (password.isNotEmpty()) {
            httpFactory.setDefaultRequestProperties(
                mapOf(ApiClient.PASSWORD_HEADER to ApiClient.passwordHeaderValue(password))
            )
        }

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player = exoPlayer
        playerView.player = exoPlayer
        playerView.controllerShowTimeoutMs = 3000
        playerView.setShowNextButton(false)
        playerView.setShowPreviousButton(false)

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) resumeIfNeeded()
                if (state == Player.STATE_ENDED) clearSavedPosition()
            }
            override fun onPlayerError(error: PlaybackException) {
                AlertDialog.Builder(this@PlayerActivity)
                    .setTitle("Playback error")
                    .setMessage(
                        (error.message ?: error.errorCodeName) +
                            "\n\nThis format may not be supported by the built-in player."
                    )
                    .setPositiveButton("Open in another player") { _, _ ->
                        ExternalPlayer.open(
                            this@PlayerActivity, url, password, title
                        )
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
        })

        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // ------------------------------------------------------------ gestures

    private fun setupGestures(layer: View) {
        var downX = 0f
        var downY = 0f
        var dragging = false
        var dragTargetMs = 0L

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (playerView.isControllerFullyVisible) {
                    playerView.hideController()
                    topBar.visibility = View.GONE
                    hideSystemBars()
                } else {
                    playerView.showController()
                    topBar.visibility = View.VISIBLE
                    showSystemBars()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val width = layer.width.toFloat()
                when {
                    e.x < width * 0.35f -> seekByTap(-1)
                    e.x > width * 0.65f -> seekByTap(+1)
                    else -> togglePlayPause()
                }
                return true
            }
        })

        layer.setOnTouchListener { view, event ->
            detector.onTouchEvent(event)
            val exo = player ?: return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!dragging && abs(dx) > 40 && abs(dx) > abs(dy) * 1.5f && exo.duration > 0) {
                        dragging = true
                    }
                    if (dragging && exo.duration > 0) {
                        // Full-width swipe = up to 3 minutes (or the whole video if shorter)
                        val spanMs = minOf(exo.duration, 180_000L)
                        val deltaMs = (dx / view.width * spanMs).toLong()
                        dragTargetMs = (exo.currentPosition + deltaMs)
                            .coerceIn(0, exo.duration)
                        val sign = if (deltaMs >= 0) "+" else "−"
                        showIndicator(
                            "$sign${formatTime(abs(deltaMs))}\n" +
                                "${formatTime(dragTargetMs)} / ${formatTime(exo.duration)}",
                            sticky = true
                        )
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        exo.seekTo(dragTargetMs)
                        showIndicator(formatTime(dragTargetMs))
                        dragging = false
                    }
                }
            }
            true
        }
    }

    private fun seekByTap(direction: Int) {
        val exo = player ?: return
        val now = System.currentTimeMillis()
        if (direction == tapStackDirection && now - lastTapTime < 800) {
            tapStack++
        } else {
            tapStack = 1
            tapStackDirection = direction
        }
        lastTapTime = now
        val seconds = tapStack * 10
        val target = (exo.currentPosition + direction * 10_000L)
            .coerceIn(0, maxOf(0, exo.duration))
        exo.seekTo(target)
        showIndicator(if (direction > 0) "+${seconds}s" else "-${seconds}s")
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            showIndicator("Paused")
        } else {
            exo.play()
            showIndicator("Playing")
        }
    }

    private fun showIndicator(text: String, sticky: Boolean = false) {
        indicator.text = text
        indicator.visibility = View.VISIBLE
        hideIndicatorRunnable?.let { handler.removeCallbacks(it) }
        if (!sticky) {
            val runnable = Runnable { indicator.visibility = View.GONE }
            hideIndicatorRunnable = runnable
            handler.postDelayed(runnable, 700)
        }
    }

    private fun showSpeedDialog() {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val labels = speeds.map { "${it}x" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Playback speed")
            .setItems(labels) { _, which ->
                val speed = speeds[which]
                player?.setPlaybackSpeed(speed)
                speedButton.text = "${speed}x"
            }
            .show()
    }

    // ------------------------------------------------------------ resume

    private var resumed = false
    private fun resumeIfNeeded() {
        if (resumed) return
        resumed = true
        val exo = player ?: return
        val saved = Util.prefs(this).getLong(positionKey(), 0)
        if (saved > 5_000 && exo.duration > 0 && saved < exo.duration - 10_000) {
            exo.seekTo(saved)
            showIndicator("Resumed at ${formatTime(saved)}")
        }
    }

    private fun savePosition() {
        val exo = player ?: return
        if (exo.duration > 0 && exo.currentPosition > 5_000 &&
            exo.currentPosition < exo.duration - 10_000
        ) {
            Util.prefs(this).edit().putLong(positionKey(), exo.currentPosition).apply()
        }
    }

    private fun clearSavedPosition() {
        Util.prefs(this).edit().remove(positionKey()).apply()
    }

    private fun positionKey(): String = "pos:" + url.hashCode()

    private fun formatTime(ms: Long): String {
        val totalSeconds = ms / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    // ------------------------------------------------------------ lifecycle

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onPause() {
        super.onPause()
        savePosition()
        player?.pause()
    }

    override fun onDestroy() {
        savePosition()
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_BASE = "base"
        const val EXTRA_PATH = "path"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SIZE = "size"
    }
}
