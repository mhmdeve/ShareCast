package com.mhmdeve.fileserver

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var serverBanner: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (scroll, root) = Ui.screen(this)

        root.addView(Ui.title(this, "📡 WiFi File Share", 30f))
        root.addView(
            Ui.subtitle(
                this,
                "Share files and stream videos between phones on the same Wi-Fi. " +
                    "No internet, no cables."
            )
        )

        serverBanner = TextView(this).apply {
            textSize = 15f
            setTextColor(Ui.GREEN)
            setPadding(0, 0, 0, Ui.dp(this@MainActivity, 14))
            visibility = android.view.View.GONE
        }
        root.addView(serverBanner)

        root.addView(modeCard(
            emoji = "🗄️",
            heading = "Create Server",
            body = "Share a folder from this phone. Others can browse, " +
                "stream videos and download files. Optional password.",
            buttonText = "Start sharing"
        ) { startActivity(Intent(this, ServerActivity::class.java)) })

        root.addView(modeCard(
            emoji = "📥",
            heading = "Join Server",
            body = "Connect to another phone sharing on this Wi-Fi. " +
                "Play videos inside the app or download any file.",
            buttonText = "Find a server"
        ) { startActivity(Intent(this, JoinActivity::class.java)) })

        root.addView(Ui.spacer(this, 10))
        root.addView(TextView(this).apply {
            text = "Both phones must be on the same Wi-Fi network " +
                "(or one phone's hotspot). Videos stream instantly — " +
                "seek, double-tap and swipe controls included."
            textSize = 14f
            setTextColor(Ui.MUTED)
            gravity = Gravity.CENTER
        })

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val state = ServerService.State
        if (state.isRunning) {
            val ips = Util.localIpAddresses()
            val address = if (ips.isNotEmpty()) "http://${ips[0]}:${state.port}" else "port ${state.port}"
            serverBanner.text = "● Server running: ${state.serverName} — $address"
            serverBanner.visibility = android.view.View.VISIBLE
        } else {
            serverBanner.visibility = android.view.View.GONE
        }
    }

    private fun modeCard(
        emoji: String,
        heading: String,
        body: String,
        buttonText: String,
        onClick: () -> Unit
    ): LinearLayout {
        val card = Ui.card(this)
        card.addView(Ui.title(this, "$emoji  $heading", 21f))
        card.addView(TextView(this).apply {
            text = body
            textSize = 15f
            setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@MainActivity, 6), 0, 0)
        })
        card.addView(Ui.button(this, buttonText).apply { setOnClickListener { onClick() } })
        card.setOnClickListener { onClick() }
        return card
    }
}
