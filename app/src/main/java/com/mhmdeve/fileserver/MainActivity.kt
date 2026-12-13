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

        // Expressive hero: gradient surface, display type, feature chips.
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    android.graphics.Color.parseColor("#075985"),
                    android.graphics.Color.parseColor("#0F766E"),
                    android.graphics.Color.parseColor("#16233A")
                )
            ).apply { cornerRadius = Ui.dp(this@MainActivity, 32).toFloat() }
            setPadding(
                Ui.dp(this@MainActivity, 24), Ui.dp(this@MainActivity, 24),
                Ui.dp(this@MainActivity, 24), Ui.dp(this@MainActivity, 24)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 16) }
        }
        hero.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            layoutParams = LinearLayout.LayoutParams(
                Ui.dp(this@MainActivity, 72), Ui.dp(this@MainActivity, 72)
            )
        })
        hero.addView(Ui.title(this, "Share. Stream.\nMirror.", 36f).apply {
            setPadding(0, Ui.dp(this@MainActivity, 12), 0, 0)
            setLineSpacing(0f, 1.05f)
        })
        hero.addView(TextView(this).apply {
            text = "Files, videos and full screen control between phones " +
                "on the same Wi-Fi. No internet, no cables."
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#E0F2FE"))
            setLineSpacing(0f, 1.3f)
            setPadding(0, Ui.dp(this@MainActivity, 8), 0, Ui.dp(this@MainActivity, 16))
        })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chips.addView(Ui.chip(this, "Files"))
        chips.addView(Ui.chip(this, "Video"))
        chips.addView(Ui.chip(this, "Mirror"))
        chips.addView(Ui.chip(this, "Control"))
        hero.addView(chips)
        root.addView(hero)

        serverBanner = TextView(this).apply {
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(android.graphics.Color.parseColor("#BBF7D0"))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#14532D"))
                cornerRadius = Ui.dp(this@MainActivity, 999).toFloat()
            }
            setPadding(
                Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 10),
                Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 10)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 14) }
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
