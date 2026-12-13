package com.mhmdeve.fileserver

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var serverBanner: TextView
    private lateinit var connectionsSection: LinearLayout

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

        connectionsSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(connectionsSection)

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

        root.addView(modeCard(
            iconRes = R.drawable.ic_share,
            heading = "Share over Internet",
            body = "Not on the same Wi-Fi? Connect directly over the internet " +
                "by exchanging two connection codes. No account, no server, free.",
            buttonText = "Open internet mode"
        ) { startActivity(Intent(this, InternetActivity::class.java)) })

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
        renderConnections()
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

    /** Active connection + previous connections, refreshed on resume. */
    private fun renderConnections() {
        connectionsSection.removeAllViews()

        Connections.active?.let { active ->
            val card = Ui.card(this)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                Ui.iconBadge(
                    this, R.drawable.ic_login,
                    tint = Ui.TEAL, container = Ui.TERTIARY_CONTAINER
                )
            )
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(Ui.label(this, "CONNECTED TO"))
            texts.addView(Ui.title(this, active.name, 19f))
            texts.addView(TextView(this).apply {
                text = active.address
                textSize = 14f
                setTextColor(Ui.MUTED)
            })
            row.addView(texts)
            card.addView(row)
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            actions.addView(Ui.button(this, "Open files").apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { rightMargin = Ui.dp(this@MainActivity, 10) }
                setOnClickListener {
                    startActivity(
                        Intent(this@MainActivity, BrowseActivity::class.java)
                            .putExtra(BrowseActivity.EXTRA_BASE, active.base)
                            .putExtra(BrowseActivity.EXTRA_PASSWORD, active.password)
                            .putExtra(BrowseActivity.EXTRA_NAME, active.name)
                    )
                }
            })
            actions.addView(Ui.smallButton(this, "Disconnect").apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
                setOnClickListener {
                    Connections.active = null
                    renderConnections()
                }
            })
            card.addView(actions)
            connectionsSection.addView(card)
        }

        val history = Connections.history(this)
            .filter { it.address != Connections.active?.address }
        if (history.isNotEmpty()) {
            val card = Ui.card(this)
            card.addView(Ui.label(this, "PREVIOUS CONNECTIONS"))
            history.forEach { saved ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, Ui.dp(this@MainActivity, 8), 0, Ui.dp(this@MainActivity, 8))
                    isClickable = true
                    setOnClickListener {
                        startActivity(
                            Intent(this@MainActivity, JoinActivity::class.java)
                                .putExtra(JoinActivity.EXTRA_ADDRESS, saved.address)
                        )
                    }
                }
                row.addView(
                    Ui.iconBadge(
                        this, R.drawable.ic_dns,
                        tint = Ui.ACCENT, container = Ui.CARD2
                    )
                )
                val texts = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    )
                }
                texts.addView(TextView(this).apply {
                    text = saved.name
                    textSize = 16f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(Ui.TEXT)
                })
                texts.addView(TextView(this).apply {
                    text = saved.address +
                        (if (saved.passwordRequired) "  ·  password" else "") +
                        "  ·  " + relativeTime(saved.lastConnectedAt)
                    textSize = 13f
                    setTextColor(Ui.MUTED)
                })
                row.addView(texts)
                row.addView(Ui.smallButton(this, "Remove").apply {
                    setOnClickListener {
                        Connections.remove(this@MainActivity, saved.address)
                        renderConnections()
                    }
                })
                card.addView(row)
            }
            connectionsSection.addView(card)
        }
    }

    private fun relativeTime(at: Long): String {
        val diff = System.currentTimeMillis() - at
        val minutes = diff / 60_000
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 60 * 24 -> "${minutes / 60} h ago"
            else -> "${minutes / (60 * 24)} d ago"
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
