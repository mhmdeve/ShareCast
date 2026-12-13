package com.mhmdeve.fileserver

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Signaling through the free public PeerJS broker (0.peerjs.com).
 * It only introduces the two phones by ID and forwards the WebRTC
 * offer/answer/ICE messages; file/screen data then flows directly
 * peer-to-peer, encrypted, never through the broker. No account,
 * no server of our own, no cost.
 */
class PeerBroker(
    private val peerId: String,
    private val onOpen: () -> Unit,
    private val onMessage: (JSONObject) -> Unit,
    private val onError: (String) -> Unit
) {
    private var socket: WebSocket? = null
    @Volatile private var closed = false
    @Volatile private var heartbeatStarted = false
    @Volatile private var openedOnce = false
    @Volatile private var reconnectScheduled = false

    fun connect() {
        val token = UUID.randomUUID().toString()
        val url = "wss://0.peerjs.com/peerjs?key=peerjs&id=$peerId&token=$token"
        val client = OkHttpClient.Builder()
            // No OkHttp pingInterval: the PeerJS broker does not answer
            // WebSocket ping frames, so OkHttp killed the socket after
            // 20s ("sent ping but didn't receive pong") and a waiting
            // host silently went offline. App-level HEARTBEAT below
            // keeps the registration alive instead.
            // The broker resolves to IPv6 first; on networks without an
            // IPv6 route the connection fails instead of falling back.
            // Prefer IPv4 addresses so it connects on those networks.
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val all = okhttp3.Dns.SYSTEM.lookup(hostname)
                    val ipv4 = all.filter { it is java.net.Inet4Address }
                    return if (ipv4.isNotEmpty()) ipv4 else all
                }
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            .build()
        socket = client.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val json = try { JSONObject(text) } catch (e: Exception) { return }
                    android.util.Log.d("ShareCastRTC", "broker recv ${json.optString("type")}")
                    when (json.optString("type")) {
                        "OPEN" -> {
                            openedOnce = true
                            startHeartbeat()
                            onOpen()
                        }
                        "ID-TAKEN" -> {
                            if (openedOnce) {
                                // We held this ID before a drop; the broker
                                // still has our old registration. Retry the
                                // SAME id instead of destroying the host's
                                // persistent ID over a transient blip.
                                android.util.Log.w(
                                    "ShareCastRTC",
                                    "ID-TAKEN after reconnect; retrying same ID"
                                )
                                try { socket?.close(1000, null) } catch (e: Exception) {}
                                scheduleReconnect()
                            } else {
                                onError("ID-TAKEN")
                            }
                        }
                        "ERROR" -> onError(json.optString("payload", "Broker error"))
                        else -> onMessage(json)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    android.util.Log.w(
                        "ShareCastRTC",
                        "broker failure http=${response?.code} error=${t.message}"
                    )
                    if (!closed) {
                        onError("Connection service interrupted — reconnecting…")
                        scheduleReconnect()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    android.util.Log.w("ShareCastRTC", "broker closed code=$code reason=$reason")
                    if (!closed) {
                        onError("Connection service closed — reconnecting…")
                        scheduleReconnect()
                    }
                }
            }
        )
    }

    private fun scheduleReconnect() {
        synchronized(this) {
            if (reconnectScheduled) return
            reconnectScheduled = true
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            synchronized(this) { reconnectScheduled = false }
            if (!closed) connect()
        }, 3000)
    }

    private fun startHeartbeat() {
        if (heartbeatStarted) return
        heartbeatStarted = true
        Thread {
            while (!closed) {
                try {
                    Thread.sleep(20000)
                    socket?.send("{\"type\":\"HEARTBEAT\"}")
                } catch (e: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true }.start()
    }

    fun send(type: String, dst: String, payload: JSONObject) {
        val message = JSONObject()
            .put("type", type)
            .put("dst", dst)
            .put("payload", payload)
        val queued = socket?.send(message.toString()) ?: false
        android.util.Log.d("ShareCastRTC", "broker send $type to $dst queued=$queued")
    }

    fun close() {
        closed = true
        try { socket?.close(1000, null) } catch (e: Exception) {}
        socket = null
    }
}
