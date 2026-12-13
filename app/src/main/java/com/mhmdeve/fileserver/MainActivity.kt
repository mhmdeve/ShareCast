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
        val (scroll, root) = Ui.scaffold(this, "ShareCast")

        root.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            background = Ui.rounded(Ui.ACCENT_DARK, 24, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                Ui.dp(this@MainActivity, 84), Ui.dp(this@MainActivity, 84)
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 16) }
        })
        root.addView(Ui.title(this, "ShareCast", 34f))
        root.addView(
            Ui.subtitle(
                this,
                "Share files, stream videos and mirror & control screens " +
                    "between phones on the same Wi-Fi. No internet, no cables."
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
            iconRes = R.drawable.ic_dns,
            heading = "Create Server",
            body = "Share a folder and your screen from this phone. Others can browse, " +
                "stream videos, download files and — with your permission — " +
                "mirror and control your screen.",
            buttonText = "Start sharing"
        ) { startActivity(Intent(this, ServerActivity::class.java)) })

        root.addView(modeCard(
            iconRes = R.drawable.ic_login,
            heading = "Join Server",
            body = "Connect to another phone sharing on this Wi-Fi. Play videos, " +
                "download files, or mirror and control their screen.",
            buttonText = "Find a server"
        ) { startActivity(Intent(this, JoinActivity::class.java)) })

        root.addView(Ui.spacer(this, 10))
        root.addView(TextView(this).apply {
            text = "Both phones must be on the same Wi-Fi network " +
                "(or one phone's hotspot). Screen control is off until " +
                "the host allows it."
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
            serverBanner.text = "Server running: ${state.serverName} — $address"
            serverBanner.visibility = android.view.View.VISIBLE
        } else {
            serverBanner.visibility = android.view.View.GONE
        }
    }

    private fun modeCard(
        iconRes: Int,
        heading: String,
        body: String,
        buttonText: String,
        onClick: () -> Unit
    ): Ui.CardLayout {
        val card = Ui.card(this)
        val headingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headingRow.addView(Ui.iconBadge(this, iconRes))
        headingRow.addView(Ui.title(this, heading, 21f))
        card.addView(headingRow)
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
