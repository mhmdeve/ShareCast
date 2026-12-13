package com.mhmdeve.fileserver

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * WebRTC peer connection with MANUAL signaling: the offer/answer SDP
 * (with all ICE candidates gathered, non-trickle) is compressed into a
 * text code the users exchange themselves (copy/paste, share sheet, QR).
 * No signaling server, no account, no cost. STUN only (free public
 * servers), so strict-NAT networks may fail to connect — that is
 * reported clearly instead of hanging.
 */
class RtcSession(
    context: Context,
    private val onState: (String) -> Unit,
    private val onOpen: () -> Unit,
    private val onText: (String) -> Unit,
    private val onBinary: (ByteArray) -> Unit,
    private val onIceCandidate: ((org.webrtc.IceCandidate) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var channel: DataChannel? = null
    private var pendingCodeCallback: ((String) -> Unit)? = null
    private var codeDelivered = false
    private val pendingCandidates = mutableListOf<IceCandidate>()
    @Volatile private var remoteSet = false

    val isOpen: Boolean get() = channel?.state() == DataChannel.State.OPEN

    private fun ensurePeer(): PeerConnection {
        peer?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions()
        )
        val f = PeerConnectionFactory.builder().createPeerConnectionFactory()
        factory = f
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            // Free public TURN relay (OpenRelay) for strict NATs where a
            // direct path is impossible. These are the project's public
            // demo credentials, intended for free use; relayed traffic
            // stays encrypted end-to-end (DTLS), the relay only forwards.
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
        }
        val pc = f.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                android.util.Log.d("ShareCastRTC", "ICE state $state")
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED ->
                        onState("Connected")
                    PeerConnection.IceConnectionState.FAILED ->
                        onState(
                            "Connection failed. One of the networks likely blocks " +
                                "peer-to-peer (strict NAT) and free mode has no relay. " +
                                "Try the other phone as host, or use Wi-Fi mode."
                        )
                    PeerConnection.IceConnectionState.DISCONNECTED ->
                        onState("Disconnected")
                    PeerConnection.IceConnectionState.CHECKING ->
                        onState("Connecting directly to the other phone…")
                    else -> {}
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                android.util.Log.d("ShareCastRTC", "ICE gathering $state")
                if (state == PeerConnection.IceGatheringState.COMPLETE) deliverCode()
            }

            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                android.util.Log.d("ShareCastRTC", "Peer connection $state")
            }
            override fun onIceCandidate(candidate: IceCandidate) {
                android.util.Log.d("ShareCastRTC", "local candidate ${candidate.sdp.take(60)}")
                onIceCandidate?.invoke(candidate)
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(dc: DataChannel) = attachChannel(dc)
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
        }) ?: throw IllegalStateException("Could not create peer connection")
        peer = pc
        return pc
    }

    private fun attachChannel(dc: DataChannel) {
        channel = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (dc.state() == DataChannel.State.OPEN) onOpen()
                if (dc.state() == DataChannel.State.CLOSED) onState("Disconnected")
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                if (buffer.binary) onBinary(bytes) else onText(String(bytes, Charsets.UTF_8))
            }
        })
    }

    /** Host: create offer code to share. */
    fun createOfferCode(callback: (String) -> Unit) {
        val pc = ensurePeer()
        attachChannel(pc.createDataChannel("sharecast", DataChannel.Init().apply { ordered = true }))
        pendingCodeCallback = callback
        codeDelivered = false
        pc.createOffer(sdpObserver { description ->
            pc.setLocalDescription(sdpObserver { scheduleCodeFallback() }, description)
        }, MediaConstraints())
    }

    /** Guest: accept host offer code, produce answer code to send back. */
    fun acceptOfferCode(code: String, callback: (String) -> Unit) {
        val pc = ensurePeer()
        val sdp = decode(code, "offer")
        pendingCodeCallback = callback
        codeDelivered = false
        pc.setRemoteDescription(sdpObserver {
            pc.createAnswer(sdpObserver { description ->
                pc.setLocalDescription(sdpObserver { scheduleCodeFallback() }, description)
            }, MediaConstraints())
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    /** Host: accept guest answer code. Connection then establishes. */
    fun acceptAnswerCode(code: String) {
        val pc = ensurePeer()
        val sdp = decode(code, "answer")
        pc.setRemoteDescription(
            sdpObserver { onState("Connecting…") },
            SessionDescription(SessionDescription.Type.ANSWER, sdp)
        )
    }

    private fun scheduleCodeFallback() {
        // If ICE gathering stalls (some networks), deliver the code with
        // whatever candidates we have after a few seconds.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ deliverCode() }, 6000)
    }

    private fun deliverCode() {
        if (codeDelivered) return
        val description = peer?.localDescription ?: return
        val callback = pendingCodeCallback ?: return
        codeDelivered = true
        val type = if (description.type == SessionDescription.Type.OFFER) "offer" else "answer"
        callback(encode(type, description.description))
    }

    // ---- broker signaling (trickle ICE, SDP exchanged immediately) ----

    fun createOfferSdp(callback: (String) -> Unit) {
        val pc = ensurePeer()
        attachChannel(pc.createDataChannel("sharecast", DataChannel.Init().apply { ordered = true }))
        pc.createOffer(sdpObserver { description ->
            if (description.description.isNotEmpty()) {
                pc.setLocalDescription(sdpObserver {}, description)
                callback(description.description)
            }
        }, MediaConstraints())
    }

    fun acceptOfferSdp(sdp: String, callback: (String) -> Unit) {
        val pc = ensurePeer()
        pc.setRemoteDescription(sdpObserver {
            remoteSet = true
            flushCandidates()
            pc.createAnswer(sdpObserver { description ->
                if (description.description.isNotEmpty()) {
                    pc.setLocalDescription(sdpObserver {}, description)
                    callback(description.description)
                }
            }, MediaConstraints())
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    fun acceptAnswerSdp(sdp: String) {
        ensurePeer().setRemoteDescription(
            sdpObserver {
                remoteSet = true
                flushCandidates()
            },
            SessionDescription(SessionDescription.Type.ANSWER, sdp)
        )
    }

    private fun flushCandidates() {
        synchronized(pendingCandidates) {
            pendingCandidates.forEach { candidate ->
                try { peer?.addIceCandidate(candidate) } catch (e: Exception) {}
            }
            pendingCandidates.clear()
        }
    }

    fun addIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
        // Candidates can arrive before the remote description is set
        // (trickle ICE races the answer). Buffer instead of dropping:
        // dropped candidates were a likely cause of connections that
        // never established.
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        if (!remoteSet) {
            synchronized(pendingCandidates) { pendingCandidates.add(ice) }
            return
        }
        try {
            peer?.addIceCandidate(ice)
        } catch (e: Exception) {
        }
    }

    fun sendText(text: String): Boolean {
        val dc = channel ?: return false
        if (dc.state() != DataChannel.State.OPEN) return false
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8)), false))
    }

    fun sendBinary(bytes: ByteArray): Boolean {
        val dc = channel ?: return false
        if (dc.state() != DataChannel.State.OPEN) return false
        return dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true))
    }

    val bufferedAmount: Long get() = channel?.bufferedAmount() ?: 0

    fun close() {
        try { channel?.close() } catch (e: Exception) {}
        try { peer?.close() } catch (e: Exception) {}
        try { factory?.dispose() } catch (e: Exception) {}
        channel = null; peer = null; factory = null
    }

    private fun sdpObserver(onSuccess: (SessionDescription) -> Unit): SdpObserver =
        object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description != null) onSuccess(description)
            }
            override fun onSetSuccess() {
                // setLocal/setRemote success also flows through onSuccess
                // with a dummy description handled by callers below.
                onSuccess(SessionDescription(SessionDescription.Type.OFFER, ""))
            }
            override fun onCreateFailure(error: String?) { onState("WebRTC error: $error") }
            override fun onSetFailure(error: String?) { onState("WebRTC error: $error") }
        }

    companion object {
        private const val PREFIX = "SC1."

        fun encode(type: String, sdp: String): String {
            val json = JSONObject().put("t", type).put("sdp", sdp).toString()
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            deflater.setInput(json.toByteArray(Charsets.UTF_8))
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                out.write(buffer, 0, count)
            }
            deflater.end()
            return PREFIX + Base64.encodeToString(
                out.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
        }

        fun decode(code: String, expectedType: String): String {
            val trimmed = code.trim().replace("\\s".toRegex(), "")
            require(trimmed.startsWith(PREFIX)) { "Not a ShareCast connection code" }
            val compressed = Base64.decode(
                trimmed.removePrefix(PREFIX),
                Base64.URL_SAFE or Base64.NO_WRAP
            )
            val inflater = Inflater()
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) break
                out.write(buffer, 0, count)
            }
            inflater.end()
            val json = JSONObject(String(out.toByteArray(), Charsets.UTF_8))
            require(json.optString("t") == expectedType) {
                "That is a ${json.optString("t")} code; a $expectedType code is needed here"
            }
            return json.getString("sdp")
        }
    }
}
