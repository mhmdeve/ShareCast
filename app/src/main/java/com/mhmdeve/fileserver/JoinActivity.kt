package com.mhmdeve.fileserver

import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

data class DiscoveredServer(
    val name: String,
    val host: String,
    val port: Int,
    val passwordRequired: Boolean
) {
    val base: String get() = "http://$host:$port"
}

class JoinActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ADDRESS = "address"
    }

    private lateinit var addressInput: Ui.InputField
    private lateinit var passwordInput: Ui.InputField
    private lateinit var statusLabel: TextView
    private lateinit var discoveredList: ListView
    private lateinit var discoveredAdapter: ArrayAdapter<String>
    private val discovered = mutableListOf<DiscoveredServer>()

    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Android's NSD allows only one resolveService in flight at a time on
    // older versions; resolving every found service immediately makes the
    // extra resolves fail with FAILURE_ALREADY_ACTIVE, and a swallowed
    // failure means that server never appears in the list. Queue resolves
    // and run them one at a time instead. All queue state is touched only
    // on the main thread.
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var discoveryGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Util.prefs(this)
        val (scroll, root) = Ui.scaffold(this, "Join Server") { finish() }
        root.addView(Ui.subtitle(this, "Servers on this Wi-Fi appear below, or type an address."))

        val card = Ui.card(this)
        card.addView(Ui.label(this, "NEARBY SERVERS"))
        discoveredAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        discoveredList = ListView(this).apply {
            adapter = discoveredAdapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@JoinActivity, 180)
            )
            divider = null
            setOnItemClickListener { _, _, position, _ ->
                val server = discovered.getOrNull(position) ?: return@setOnItemClickListener
                addressInput.setText("${server.host}:${server.port}")
                if (server.passwordRequired && passwordInput.text.isEmpty()) {
                    statusLabel.text = "“${server.name}” needs a password — enter it below, then Connect."
                    passwordInput.requestFocus()
                } else {
                    connect(server.base)
                }
            }
        }
        card.addView(discoveredList)
        card.addView(Ui.smallButton(this, "Search again", iconRes = R.drawable.ic_refresh).apply {
            setOnClickListener { startDiscovery() }
        })
        root.addView(card)

        val manual = Ui.card(this)
        manual.addView(Ui.label(this, "SERVER ADDRESS"))
        addressInput = Ui.input(this, "192.168.1.5:8080")
        addressInput.setText(
            intent.getStringExtra(EXTRA_ADDRESS)
                ?: prefs.getString("lastAddress", "")
        )
        manual.addView(addressInput)
        manual.addView(Ui.label(this, "PASSWORD (IF THE SERVER SET ONE)"))
        passwordInput = Ui.input(this, "Leave empty if no password", password = true)
        manual.addView(passwordInput)
        manual.addView(Ui.button(this, "Connect", iconRes = R.drawable.ic_login).apply {
            setOnClickListener {
                val base = ApiClient.normalizeBase(addressInput.text.toString())
                if (base.isEmpty()) {
                    Toast.makeText(this@JoinActivity, "Enter the server address", Toast.LENGTH_SHORT).show()
                } else {
                    connect(base)
                }
            }
        })
        root.addView(manual)

        statusLabel = Ui.status(this, "Searching for servers on this Wi-Fi…")
        root.addView(statusLabel)

        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        startDiscovery()
    }

    override fun onPause() {
        stopDiscovery()
        super.onPause()
    }

    private fun connect(base: String) {
        val password = passwordInput.text.toString()
        statusLabel.text = "Connecting to $base …"
        executor.execute {
            try {
                val info = ApiClient.info(base)
                if (info.passwordRequired && password.isEmpty()) {
                    runOnUiThread {
                        statusLabel.text = "“${info.name}” is password protected. Enter the password and tap Connect."
                        passwordInput.requestFocus()
                    }
                    return@execute
                }
                // Verify password / reachability by listing the root folder.
                ApiClient.list(base, password, "")
                Util.prefs(this).edit()
                    .putString("lastAddress", base.removePrefix("http://"))
                    .apply()
                Connections.record(this, info.name, base, info.passwordRequired)
                Connections.active = ActiveConnection(info.name, base, password)
                runOnUiThread {
                    startActivity(
                        Intent(this, BrowseActivity::class.java)
                            .putExtra(BrowseActivity.EXTRA_BASE, base)
                            .putExtra(BrowseActivity.EXTRA_PASSWORD, password)
                            .putExtra(BrowseActivity.EXTRA_NAME, info.name)
                    )
                }
            } catch (e: ApiException) {
                runOnUiThread {
                    statusLabel.text = if (e.code == 401) {
                        "Wrong password for this server."
                    } else {
                        "Server error: ${e.message}"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusLabel.text = "Could not connect to $base.\n" +
                        "Check both phones are on the same Wi-Fi and the server is running.\n(${e.message})"
                }
            }
        }
    }

    // ------------------------------------------------------------ discovery

    private fun startDiscovery() {
        stopDiscovery()
        discovered.clear()
        discoveredAdapter.clear()
        discoveredAdapter.add("Searching…")
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("WiFiFileShare:discovery").apply {
                setReferenceCounted(false)
                acquire()
            }
            val manager = getSystemService(Context.NSD_SERVICE) as NsdManager
            nsdManager = manager
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) {}
                override fun onDiscoveryStopped(type: String) {}
                override fun onStartDiscoveryFailed(type: String, code: Int) {
                    runOnUiThread {
                        statusLabel.text = "Discovery unavailable — type the address manually."
                    }
                }
                override fun onStopDiscoveryFailed(type: String, code: Int) {}
                override fun onServiceLost(info: NsdServiceInfo) {
                    runOnUiThread {
                        discovered.removeAll { it.name == info.serviceName }
                        refreshDiscovered()
                    }
                }
                override fun onServiceFound(info: NsdServiceInfo) {
                    runOnUiThread { enqueueResolve(manager, info) }
                }
            }
            discoveryListener = listener
            manager.discoverServices(ServerService.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            statusLabel.text = "Discovery unavailable — type the address manually."
        }
    }

    /** Main thread only. */
    private fun enqueueResolve(manager: NsdManager, info: NsdServiceInfo) {
        if (resolveQueue.any { it.serviceName == info.serviceName }) return
        resolveQueue.addLast(info)
        pumpResolveQueue(manager)
    }

    /** Main thread only. Starts the next queued resolve, if none is running. */
    @Suppress("DEPRECATION")
    private fun pumpResolveQueue(manager: NsdManager) {
        if (resolving) return
        val info = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        val generation = discoveryGeneration
        try {
            manager.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(failed: NsdServiceInfo, code: Int) {
                    runOnUiThread {
                        if (generation != discoveryGeneration) return@runOnUiThread
                        resolving = false
                        if (code == NsdManager.FAILURE_ALREADY_ACTIVE) {
                            // Another resolve was still active; retry this
                            // service shortly instead of losing it for good.
                            resolveQueue.addFirst(failed)
                            mainHandler.postDelayed(
                                { if (generation == discoveryGeneration) pumpResolveQueue(manager) },
                                800
                            )
                        } else {
                            pumpResolveQueue(manager)
                        }
                    }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress
                    val pw = resolved.attributes["pw"]?.let { String(it) } == "1"
                    runOnUiThread {
                        if (generation != discoveryGeneration) return@runOnUiThread
                        resolving = false
                        if (host != null) {
                            val server = DiscoveredServer(
                                name = resolved.serviceName ?: "File Server",
                                host = host,
                                port = resolved.port,
                                passwordRequired = pw
                            )
                            discovered.removeAll { it.host == server.host && it.port == server.port }
                            discovered.add(server)
                            refreshDiscovered()
                        }
                        pumpResolveQueue(manager)
                    }
                }
            })
        } catch (_: Exception) {
            resolving = false
            pumpResolveQueue(manager)
        }
    }

    private fun refreshDiscovered() {
        discoveredAdapter.clear()
        if (discovered.isEmpty()) {
            discoveredAdapter.add("No servers found yet…")
            statusLabel.text = "Searching for servers on this Wi-Fi…"
        } else {
            discovered.forEach { server ->
                val lock = if (server.passwordRequired) "  ·  password required" else ""
                discoveredAdapter.add("${server.name}$lock\n${server.host}:${server.port}")
            }
            statusLabel.text = "Tap a server to connect."
        }
        discoveredAdapter.notifyDataSetChanged()
    }

    private fun stopDiscovery() {
        // Invalidate any in-flight resolve callback and drop queued ones,
        // so a stale callback cannot pump a later discovery's queue.
        discoveryGeneration++
        resolveQueue.clear()
        resolving = false
        try {
            discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) }
        } catch (_: Exception) {}
        discoveryListener = null
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {}
        multicastLock = null
    }
}
