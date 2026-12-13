package com.mhmdeve.fileserver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Internet mode: WebRTC peer-to-peer with manual code exchange.
 * No server, no account, no cost. Host shares the folder chosen in
 * Create Server; guest can browse, download, mirror and (if the host
 * allows it) control. The connection code IS the access key — anyone
 * with it can connect, so share it privately and generate a fresh
 * code per session.
 */
class InternetActivity : AppCompatActivity() {

    private lateinit var statusLabel: TextView
    private lateinit var content: LinearLayout
    private var session: RtcSession? = null
    private var broker: PeerBroker? = null
    private var remotePeerId: String? = null
    private val sentSignaling = mutableListOf<Pair<String, JSONObject>>()
    @Volatile private var answerReceived = false
    private var folderLabel: TextView? = null

    private val pickFolder = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            Util.prefs(this).edit().putString("folderUri", uri.toString()).apply()
            folderLabel?.text = folderDisplayName()
            setStatus("Folder selected — you are ready to share.")
        }
    }

    private fun folderDisplayName(): String {
        val uri = Util.prefs(this).getString("folderUri", null)?.let { Uri.parse(it) }
            ?: return "No folder selected yet"
        val name = try {
            DocumentFile.fromTreeUri(this, uri)?.name
        } catch (e: Exception) {
            null
        }
        return "Sharing folder: ${name ?: uri.lastPathSegment ?: "selected folder"}"
    }

    private fun hostId(): String {
        val prefs = Util.prefs(this)
        var id = prefs.getString("internetId", null)
        if (id == null) {
            id = (100000000..999999999).random().toString()
            prefs.edit().putString("internetId", id).apply()
        }
        return id
    }

    private fun hostPin(regenerate: Boolean = false): String {
        val prefs = Util.prefs(this)
        var pin = prefs.getString("internetPin", null)
        if (pin == null || regenerate) {
            pin = (1000..9999).random().toString()
            prefs.edit().putString("internetPin", pin).apply()
        }
        return pin
    }

    private fun formatId(id: String): String =
        id.chunked(3).joinToString(" ")
    private var isHost = false
    private val executor = Executors.newCachedThreadPool()

    // guest state
    private var currentPath = ""
    private var downloadStream: OutputStream? = null
    private var downloadName = ""
    private var downloadSize = 0L
    private var downloaded = 0L
    private var mirrorView: ImageView? = null
    private var mirrorOn = false

    // host state
    @Volatile private var mirrorWanted = false
    private val earlyCandidates = mutableListOf<Triple<String, String?, Int>>()
    private var wrongPinAttempts = 0
    private var pinPausedUntil = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (scroll, root) = Ui.scaffold(this, "Share over Internet") { finish() }
        root.addView(
            Ui.subtitle(
                this,
                "Works anywhere, no account. Share your 9-digit ID and PIN, " +
                    "and the phones connect directly and encrypted."
            )
        )
        statusLabel = Ui.status(this, "")
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content)
        root.addView(statusLabel)
        showRolePicker()
        setContentView(scroll)
    }

    override fun onDestroy() {
        mirrorWanted = false
        broker?.close()
        session?.close()
        super.onDestroy()
    }

    private fun setStatus(text: String) = runOnUiThread { statusLabel.text = text }

    private fun newSession(): RtcSession {
        session?.close()
        return RtcSession(
            this,
            onState = { setStatus(it) },
            onOpen = {
                runOnUiThread {
                    setStatus("Connected over the internet")
                    if (isHost) showHostConnected() else showGuestFiles()
                }
            },
            onText = { text -> handleText(text) },
            onBinary = { bytes -> handleBinary(bytes) },
            onIceCandidate = { candidate ->
                val dst = remotePeerId
                if (dst != null) {
                    val candidatePayload = JSONObject()
                            .put(
                                "candidate",
                                JSONObject()
                                    .put("candidate", candidate.sdp)
                                    .put("sdpMid", candidate.sdpMid)
                                    .put("sdpMLineIndex", candidate.sdpMLineIndex)
                            )
                            .put("type", "data")
                            .put("connectionId", "sharecast")
                    if (!isHost) {
                        synchronized(sentSignaling) {
                            sentSignaling.add("CANDIDATE" to candidatePayload)
                        }
                    }
                    broker?.send("CANDIDATE", dst, candidatePayload)
                }
            }
        ).also { session = it }
    }

    // ------------------------------------------------------------ role UI

    private fun showRolePicker() {
        content.removeAllViews()

        // ---- Host card: folder + ID + PIN, one tap to go online ----
        val hostCard = Ui.card(this)
        hostCard.addView(Ui.title(this, "Share this phone", 20f))
        folderLabel = TextView(this).apply {
            text = folderDisplayName()
            textSize = 15f
            setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@InternetActivity, 6), 0, 0)
        }
        hostCard.addView(folderLabel)
        hostCard.addView(Ui.smallButton(this, "Choose folder", iconRes = R.drawable.ic_folder).apply {
            setOnClickListener { pickFolder.launch(null) }
        })
        hostCard.addView(Ui.label(this, "YOUR ID"))
        hostCard.addView(TextView(this).apply {
            text = formatId(hostId())
            textSize = 34f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Ui.TEXT)
            letterSpacing = 0.08f
        })
        hostCard.addView(Ui.label(this, "PIN"))
        val pinLabel = TextView(this).apply {
            text = hostPin()
            textSize = 34f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Ui.TEAL)
            letterSpacing = 0.2f
        }
        hostCard.addView(pinLabel)
        hostCard.addView(Ui.button(this, "Go online and wait for connection").apply {
            setOnClickListener { startHosting() }
        })
        val hostActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hostActions.addView(Ui.smallButton(this, "Share ID + PIN", iconRes = R.drawable.ic_share).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@InternetActivity, 10) }
            setOnClickListener {
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_TEXT,
                                "Connect to my ShareCast: ID ${formatId(hostId())}, PIN ${hostPin()}"
                            )
                        }, "Share ID and PIN"
                    )
                )
            }
        })
        hostActions.addView(Ui.smallButton(this, "New PIN", iconRes = R.drawable.ic_refresh).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { pinLabel.text = hostPin(regenerate = true) }
        })
        hostCard.addView(hostActions)
        content.addView(hostCard)

        // ---- Guest card: ID + PIN, one tap to connect ----
        val guestCard = Ui.card(this)
        guestCard.addView(Ui.title(this, "Connect to another phone", 20f))
        guestCard.addView(Ui.label(this, "HOST ID (9 DIGITS)"))
        val idInput = Ui.input(this, "123 456 789", number = true)
        // Auto-format as 123 456 789 while typing; spaces are cosmetic,
        // connecting works with or without them.
        var formattingId = false
        idInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(editable: android.text.Editable?) {
                if (formattingId || editable == null) return
                val digits = editable.toString().filter { it.isDigit() }.take(9)
                val formatted = digits.chunked(3).joinToString(" ")
                if (formatted != editable.toString()) {
                    formattingId = true
                    idInput.setText(formatted)
                    idInput.edit.setSelection(formatted.length)
                    formattingId = false
                }
            }
        })
        guestCard.addView(idInput)
        guestCard.addView(Ui.label(this, "PIN (4 DIGITS)"))
        val pinInput = Ui.input(this, "1234", number = true)
        guestCard.addView(pinInput)
        guestCard.addView(Ui.button(this, "Connect", iconRes = R.drawable.ic_login).apply {
            setOnClickListener {
                val id = idInput.text.toString().filter { it.isDigit() }
                val pin = pinInput.text.toString().filter { it.isDigit() }
                when {
                    id.length != 9 -> setStatus("Enter the host's 9-digit ID.")
                    pin.length != 4 -> setStatus("Enter the 4-digit PIN.")
                    else -> startJoining(id, pin)
                }
            }
        })
        content.addView(guestCard)

        content.addView(TextView(this).apply {
            text = "Advanced: exchange connection codes manually instead"
            textSize = 14f
            setTextColor(Ui.ACCENT)
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@InternetActivity, 10), 0, Ui.dp(this@InternetActivity, 10))
            isClickable = true
            setOnClickListener { showManualFlow() }
        })
    }

    private fun startHosting() {
        if (Util.prefs(this).getString("folderUri", null) == null) {
            setStatus("Choose a folder first — that is what you will share.")
            pickFolder.launch(null)
            return
        }
        isHost = true
        broker?.close()
        setStatus("Going online…")
        broker = PeerBroker(
            peerId = "sharecast-" + hostId(),
            onOpen = {
                setStatus(
                    "Online. Tell the other person your ID ${formatId(hostId())} " +
                        "and PIN ${hostPin()} — waiting for them to connect…"
                )
            },
            onMessage = { message -> handleBrokerMessage(message) },
            onError = { error ->
                if (error == "ID-TAKEN") {
                    // Someone else registered this ID on the public broker;
                    // pick a fresh one and retry.
                    Util.prefs(this).edit().remove("internetId").apply()
                    runOnUiThread { showRolePicker() }
                    setStatus("That ID was taken — a new ID was generated. Go online again.")
                } else {
                    setStatus(error)
                }
            }
        ).also { it.connect() }
    }

    private fun startJoining(hostId: String, pin: String) {
        isHost = false
        remotePeerId = "sharecast-$hostId"
        broker?.close()
        setStatus("Connecting…")
        val myId = "sharecast-guest-" + (100000000..999999999).random()
        broker = PeerBroker(
            peerId = myId,
            onOpen = {
                // Broker reconnect must not tear down a live session.
                if (session?.isOpen == true) return@PeerBroker
                val rtc = newSession()
                answerReceived = false
                synchronized(sentSignaling) { sentSignaling.clear() }
                rtc.createOfferSdp { sdp ->
                    val offerPayload = JSONObject()
                        .put("sdp", JSONObject().put("type", "offer").put("sdp", sdp))
                        .put("type", "data")
                        .put("connectionId", "sharecast")
                        .put("label", "sharecast")
                        .put("reliable", true)
                        .put("pin", pin)
                    synchronized(sentSignaling) {
                        sentSignaling.add(0, "OFFER" to offerPayload)
                    }
                    broker?.send("OFFER", remotePeerId!!, offerPayload)
                    setStatus("Asking the host to accept… (offer sent)")
                    // Resend offer+candidates until the host answers: covers
                    // the host coming online after the guest, or a dropped
                    // signaling message.
                    val handler = android.os.Handler(android.os.Looper.getMainLooper())
                    var attempts = 0
                    val resend = object : Runnable {
                        override fun run() {
                            if (answerReceived || session?.isOpen == true || attempts >= 6) return
                            attempts++
                            android.util.Log.d("ShareCastRTC", "resending offer attempt $attempts")
                            val messages = synchronized(sentSignaling) { sentSignaling.toList() }
                            messages.forEach { (type, payload) ->
                                broker?.send(type, remotePeerId!!, payload)
                            }
                            handler.postDelayed(this, 5000)
                        }
                    }
                    handler.postDelayed(resend, 5000)
                }
                // Timeout: wrong PIN, host offline, or strict NAT.
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (session?.isOpen != true) {
                        setStatus(
                            "No answer. Check the ID and PIN, make sure the host " +
                                "tapped Go online, and try again."
                        )
                    }
                }, 25000)
            },
            onMessage = { message -> handleBrokerMessage(message) },
            onError = { error -> setStatus(error) }
        ).also { it.connect() }
    }

    private fun handleBrokerMessage(message: JSONObject) {
        android.util.Log.d(
            "ShareCastRTC",
            "broker ${message.optString("type")} from ${message.optString("src")}"
        )
        val src = message.optString("src")
        // Ignore signaling from anyone other than the expected peer
        // (guest: only the host it dialed; host: only the guest whose
        // PIN-checked offer it accepted).
        val expected = remotePeerId
        if (expected != null && src != expected &&
            message.optString("type") != "OFFER"
        ) {
            android.util.Log.w(
                "ShareCastRTC", "Ignoring ${message.optString("type")} from unexpected peer $src"
            )
            return
        }
        if (!isHost && expected != null && src != expected) return
        val payload = message.optJSONObject("payload") ?: JSONObject()
        when (message.optString("type")) {
            "OFFER" -> {
                if (!isHost) return
                if (System.currentTimeMillis() < pinPausedUntil) {
                    setStatus("Too many wrong PIN attempts — new connections paused for 5 minutes.")
                    return
                }
                if (payload.optString("pin") != hostPin()) {
                    wrongPinAttempts++
                    if (wrongPinAttempts >= 5) {
                        pinPausedUntil = System.currentTimeMillis() + 5 * 60 * 1000
                        wrongPinAttempts = 0
                        setStatus(
                            "5 wrong PIN attempts — new connections paused " +
                                "for 5 minutes for safety."
                        )
                    } else {
                        setStatus(
                            "Someone tried to connect with a wrong PIN — refused " +
                                "($wrongPinAttempts/5)."
                        )
                    }
                    return
                }
                wrongPinAttempts = 0
                remotePeerId = src
                setStatus("Guest connecting… (offer received, PIN ok)")
                val sdp = payload.optJSONObject("sdp")?.optString("sdp") ?: return
                val hostSession = newSession()
                synchronized(earlyCandidates) {
                    earlyCandidates.forEach {
                        hostSession.addIceCandidate(it.first, it.second, it.third)
                    }
                    earlyCandidates.clear()
                }
                hostSession.acceptOfferSdp(sdp) { answer ->
                    broker?.send(
                        "ANSWER", src,
                        JSONObject()
                            .put("sdp", JSONObject().put("type", "answer").put("sdp", answer))
                            .put("type", "data")
                            .put("connectionId", "sharecast")
                    )
                }
            }
            "ANSWER" -> {
                answerReceived = true
                val sdp = payload.optJSONObject("sdp")?.optString("sdp") ?: return
                setStatus("Host accepted — connecting directly…")
                session?.acceptAnswerSdp(sdp)
            }
            "CANDIDATE" -> {
                val candidate = payload.optJSONObject("candidate") ?: return
                val triple = Triple(
                    candidate.optString("candidate"),
                    candidate.optString("sdpMid").ifEmpty { null },
                    candidate.optInt("sdpMLineIndex")
                )
                val current = session
                if (current == null) {
                    synchronized(earlyCandidates) { earlyCandidates.add(triple) }
                } else {
                    current.addIceCandidate(triple.first, triple.second, triple.third)
                }
            }
            "LEAVE", "EXPIRE" -> setStatus("The other phone disconnected.")
        }
    }

    private fun showManualFlow() {
        content.removeAllViews()
        val card = Ui.card(this)
        card.addView(Ui.title(this, "Manual code exchange", 20f))
        card.addView(TextView(this).apply {
            text = "Use this only if ID + PIN cannot connect. Host creates a " +
                "code, guest replies with a code, host pastes the reply."
            textSize = 15f; setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@InternetActivity, 6), 0, 0)
        })
        card.addView(Ui.button(this, "I am the host — create code").apply {
            setOnClickListener { showHostFlow() }
        })
        card.addView(Ui.button(this, "I am the guest — I have a code").apply {
            setOnClickListener { showGuestFlow() }
        })
        content.addView(card)
    }

    private fun codeBox(code: String): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply {
            text = code
            textSize = 12f
            setTextColor(Ui.TEXT)
            setTextIsSelectable(true)
            background = Ui.rounded(Ui.CARD2, 16, this@InternetActivity)
            setPadding(
                Ui.dp(this@InternetActivity, 14), Ui.dp(this@InternetActivity, 12),
                Ui.dp(this@InternetActivity, 14), Ui.dp(this@InternetActivity, 12)
            )
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Ui.smallButton(this, "Copy code", iconRes = R.drawable.ic_copy).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@InternetActivity, 10) }
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("ShareCast code", code))
                Toast.makeText(this@InternetActivity, "Code copied", Toast.LENGTH_SHORT).show()
            }
        })
        row.addView(Ui.smallButton(this, "Share code", iconRes = R.drawable.ic_share).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, code)
                        }, "Send connection code"
                    )
                )
            }
        })
        box.addView(row)
        return box
    }

    private fun showHostFlow() {
        isHost = true
        val folderUri = Util.prefs(this).getString("folderUri", null)
        content.removeAllViews()
        val card = Ui.card(this)
        card.addView(Ui.label(this, "STEP 1 — SEND THIS CODE TO THE OTHER PERSON"))
        val codeHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        codeHolder.addView(TextView(this).apply {
            text = "Generating code…"; textSize = 15f; setTextColor(Ui.MUTED)
        })
        card.addView(codeHolder)
        if (folderUri == null) {
            card.addView(TextView(this).apply {
                text = "No folder chosen yet. Pick one in Create Server first, " +
                    "then come back — that folder is what you share."
                textSize = 14f; setTextColor(Ui.AMBER)
                setPadding(0, Ui.dp(this@InternetActivity, 8), 0, 0)
            })
        }
        card.addView(Ui.label(this, "STEP 2 — PASTE THEIR REPLY CODE"))
        val answerInput = Ui.input(this, "Paste reply code here")
        card.addView(answerInput)
        card.addView(Ui.button(this, "Connect").apply {
            setOnClickListener {
                try {
                    session?.acceptAnswerCode(answerInput.text.toString())
                    setStatus("Connecting…")
                } catch (e: Exception) {
                    setStatus(e.message ?: "Invalid code")
                }
            }
        })
        content.addView(card)
        setStatus("Treat the code like a password: anyone with it can connect.")
        newSession().createOfferCode { code ->
            runOnUiThread {
                codeHolder.removeAllViews()
                codeHolder.addView(codeBox(code))
            }
        }
    }

    private fun showGuestFlow() {
        isHost = false
        content.removeAllViews()
        val card = Ui.card(this)
        card.addView(Ui.label(this, "STEP 1 — PASTE THE HOST'S CODE"))
        val offerInput = Ui.input(this, "Paste host code here")
        card.addView(offerInput)
        val replyHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(Ui.button(this, "Create reply code").apply {
            setOnClickListener {
                try {
                    replyHolder.removeAllViews()
                    replyHolder.addView(Ui.label(this@InternetActivity, "STEP 2 — SEND THIS REPLY CODE BACK TO THE HOST"))
                    replyHolder.addView(TextView(this@InternetActivity).apply {
                        text = "Generating reply code…"; textSize = 15f; setTextColor(Ui.MUTED)
                    })
                    newSession().acceptOfferCode(offerInput.text.toString()) { code ->
                        runOnUiThread {
                            replyHolder.removeAllViews()
                            replyHolder.addView(
                                Ui.label(this@InternetActivity, "STEP 2 — SEND THIS REPLY CODE BACK TO THE HOST")
                            )
                            replyHolder.addView(codeBox(code))
                            setStatus("Waiting for the host to enter your reply code…")
                        }
                    }
                } catch (e: Exception) {
                    setStatus(e.message ?: "Invalid code")
                }
            }
        })
        card.addView(replyHolder)
        content.addView(card)
    }

    // ------------------------------------------------------------ connected UI

    private fun showHostConnected() {
        content.removeAllViews()
        val card = Ui.card(this)
        card.addView(Ui.title(this, "Guest connected", 20f))
        card.addView(TextView(this).apply {
            text = "They can browse and download from your shared folder" +
                (if (ScreenShareState.isSharing) " and mirror your screen" else "") +
                ". Remote control follows your Allow remote control setting. " +
                "Leave this screen to end the session."
            textSize = 15f; setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@InternetActivity, 6), 0, 0)
        })
        content.addView(card)
    }

    private fun showGuestFiles() {
        content.removeAllViews()
        val mirrorCard = Ui.card(this)
        mirrorCard.addView(Ui.label(this, "HOST SCREEN"))
        val image = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@InternetActivity, 320)
            )
            background = Ui.rounded(Ui.CARD2, 20, this@InternetActivity)
            visibility = View.GONE
        }
        mirrorView = image
        attachMirrorTouch(image)
        mirrorCard.addView(image)
        mirrorCard.addView(Ui.button(this, "Mirror host screen", iconRes = R.drawable.ic_screen_share).apply {
            setOnClickListener {
                mirrorOn = !mirrorOn
                image.visibility = if (mirrorOn) View.VISIBLE else View.GONE
                text = if (mirrorOn) "Stop mirroring" else "Mirror host screen"
                session?.sendText(JSONObject().put("type", "mirror").put("on", mirrorOn).toString())
            }
        })
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf("Back" to "back", "Home" to "home", "Recents" to "recents").forEach { (label, action) ->
            navRow.addView(Ui.smallButton(this, label).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@InternetActivity, 8) }
                setOnClickListener { sendControl(action, 0f, 0f) }
            })
        }
        mirrorCard.addView(navRow)
        content.addView(mirrorCard)

        val filesCard = Ui.card(this)
        filesCard.addView(Ui.label(this, "SHARED FILES"))
        val listHolder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "fileList"
        }
        filesCard.addView(listHolder)
        content.addView(filesCard)
        requestList("")
    }

    private fun requestList(path: String) {
        currentPath = path
        session?.sendText(JSONObject().put("type", "list").put("path", path).toString())
    }

    private fun renderFileList(entries: JSONArray) {
        val holder = content.findViewWithTag<LinearLayout>("fileList") ?: return
        holder.removeAllViews()
        if (currentPath.isNotEmpty()) {
            holder.addView(Ui.smallButton(this, "Up one folder", iconRes = R.drawable.ic_arrow_back).apply {
                setOnClickListener {
                    requestList(currentPath.substringBeforeLast('/', ""))
                }
            })
        }
        if (entries.length() == 0) {
            holder.addView(TextView(this).apply {
                text = "This folder is empty."
                textSize = 15f; setTextColor(Ui.MUTED)
            })
        }
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val name = entry.optString("name")
            val path = entry.optString("path")
            val isDir = entry.optBoolean("isDir")
            val size = entry.optLong("size", -1)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Ui.dp(this@InternetActivity, 8), 0, Ui.dp(this@InternetActivity, 8))
                isClickable = true
                setOnClickListener {
                    if (isDir) requestList(path)
                    else session?.sendText(
                        JSONObject().put("type", "download").put("path", path).toString()
                    )
                }
            }
            row.addView(
                Ui.iconBadge(
                    this,
                    if (isDir) R.drawable.ic_folder else R.drawable.ic_description,
                    tint = if (isDir) Ui.AMBER else Ui.ACCENT,
                    container = Ui.CARD2
                )
            )
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                text = name; textSize = 16f; setTextColor(Ui.TEXT)
            })
            texts.addView(TextView(this).apply {
                text = if (isDir) "Folder" else Util.formatSize(size) + "  ·  tap to download"
                textSize = 13f; setTextColor(Ui.MUTED)
            })
            row.addView(texts)
            holder.addView(row)
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    private fun attachMirrorTouch(image: ImageView) {
        image.setOnTouchListener { view, event ->
            val drawable = image.drawable ?: return@setOnTouchListener true
            val rect = android.graphics.RectF(
                0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat()
            )
            image.imageMatrix.mapRect(rect)
            fun normalized(x: Float, y: Float): Pair<Float, Float> =
                ((x - rect.left) / rect.width()).coerceIn(0f, 1f) to
                    ((y - rect.top) / rect.height()).coerceIn(0f, 1f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y
                    downAt = System.currentTimeMillis()
                }
                MotionEvent.ACTION_UP -> {
                    val start = normalized(downX, downY)
                    val end = normalized(event.x, event.y)
                    val moved = abs(event.x - downX) + abs(event.y - downY)
                    when {
                        moved < Ui.dp(this, 24) && System.currentTimeMillis() - downAt >= 450 ->
                            sendControl("longpress", start.first, start.second)
                        moved < Ui.dp(this, 24) ->
                            sendControl("tap", end.first, end.second)
                        else -> session?.sendText(
                            JSONObject().put("type", "control").put("action", "swipe")
                                .put("x", start.first.toDouble()).put("y", start.second.toDouble())
                                .put("x2", end.first.toDouble()).put("y2", end.second.toDouble())
                                .put("duration", 300).toString()
                        )
                    }
                }
            }
            true
        }
    }

    private fun sendControl(action: String, x: Float, y: Float) {
        session?.sendText(
            JSONObject().put("type", "control").put("action", action)
                .put("x", x.toDouble()).put("y", y.toDouble()).toString()
        )
    }

    // ------------------------------------------------------------ protocol

    private fun handleText(text: String) {
        val json = try { JSONObject(text) } catch (e: Exception) { return }
        when (json.optString("type")) {
            // guest side
            "list" -> runOnUiThread { renderFileList(json.optJSONArray("entries") ?: JSONArray()) }
            "file-start" -> {
                downloadName = json.optString("name", "file")
                downloadSize = json.optLong("size", 0)
                downloaded = 0
                downloadStream = openDownloadStream(downloadName)
                setStatus("Downloading $downloadName…")
            }
            "file-end" -> {
                try { downloadStream?.close() } catch (e: Exception) {}
                downloadStream = null
                setStatus("Saved $downloadName to Downloads/ShareCast")
            }
            "error" -> setStatus(json.optString("message", "Host error"))
            // host side
            "download" -> if (isHost) executor.execute { hostSendFile(json.optString("path")) }
            "mirror" -> if (isHost) {
                mirrorWanted = json.optBoolean("on")
                if (mirrorWanted) executor.execute { hostSendFrames() }
            }
            "control" -> if (isHost) hostControl(json)
            else -> if (isHost && json.optString("type") == "list") {
                // handled below (same type name both directions)
            }
        }
        if (isHost && json.optString("type") == "list") {
            executor.execute { hostSendList(json.optString("path")) }
        }
    }

    private fun handleBinary(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        when (bytes[0].toInt()) {
            1 -> { // mirror frame
                val bitmap = BitmapFactory.decodeByteArray(bytes, 1, bytes.size - 1)
                if (bitmap != null) runOnUiThread { mirrorView?.setImageBitmap(bitmap) }
            }
            2 -> { // file chunk
                try {
                    downloadStream?.write(bytes, 1, bytes.size - 1)
                    downloaded += bytes.size - 1
                    if (downloadSize > 0) {
                        setStatus(
                            "Downloading $downloadName… " +
                                "${downloaded * 100 / downloadSize}%"
                        )
                    }
                } catch (e: Exception) {
                    setStatus("Download failed: ${e.message}")
                }
            }
        }
    }

    // ------------------------------------------------------------ host serving

    private fun hostRoot(): DocumentFile? {
        val uri = Util.prefs(this).getString("folderUri", null)?.let { Uri.parse(it) }
            ?: return null
        return DocumentFile.fromTreeUri(this, uri)
    }

    private fun hostResolve(relPath: String): DocumentFile? {
        var current = hostRoot() ?: return null
        for (segment in relPath.split('/').filter { it.isNotEmpty() && it != "." }) {
            if (segment == "..") return null
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    private fun hostSendList(relPath: String) {
        val folder = hostResolve(relPath)
        if (folder == null || !folder.isDirectory) {
            session?.sendText(
                JSONObject().put("type", "error")
                    .put("message", "Folder not available on host").toString()
            )
            return
        }
        val entries = JSONArray()
        folder.listFiles()
            .sortedWith(
                compareByDescending<DocumentFile> { it.isDirectory }
                    .thenBy { (it.name ?: "").lowercase() }
            )
            .forEach { child ->
                val name = child.name ?: return@forEach
                entries.put(
                    JSONObject()
                        .put("name", name)
                        .put("path", if (relPath.isEmpty()) name else "$relPath/$name")
                        .put("isDir", child.isDirectory)
                        .put("size", if (child.isDirectory) -1 else child.length())
                )
            }
        session?.sendText(
            JSONObject().put("type", "list").put("path", relPath)
                .put("entries", entries).toString()
        )
    }

    private fun hostSendFile(relPath: String) {
        val doc = hostResolve(relPath)
        if (doc == null || !doc.isFile) {
            session?.sendText(
                JSONObject().put("type", "error").put("message", "File not found").toString()
            )
            return
        }
        val name = doc.name ?: "file"
        session?.sendText(
            JSONObject().put("type", "file-start").put("name", name)
                .put("size", doc.length()).toString()
        )
        try {
            contentResolver.openInputStream(doc.uri)?.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val chunk = ByteArray(read + 1)
                    chunk[0] = 2
                    System.arraycopy(buffer, 0, chunk, 1, read)
                    // Simple flow control: don't let the channel buffer
                    // grow unbounded on slow links.
                    while ((session?.bufferedAmount ?: 0) > 4 * 1024 * 1024) {
                        Thread.sleep(50)
                    }
                    if (session?.sendBinary(chunk) != true) break
                }
            }
        } catch (e: Exception) {
            // guest sees a short file; status on host only
            setStatus("File send interrupted: ${e.message}")
        }
        session?.sendText(JSONObject().put("type", "file-end").toString())
    }

    private fun hostSendFrames() {
        if (!ScreenShareState.isSharing) {
            session?.sendText(
                JSONObject().put("type", "error")
                    .put(
                        "message",
                        "Host is not sharing their screen. Ask them to start " +
                            "screen sharing in Create Server."
                    ).toString()
            )
            return
        }
        var lastSeq = -1L
        while (mirrorWanted && session?.isOpen == true) {
            val seq = ScreenShareState.frameSeq
            val jpeg = ScreenShareState.latestJpeg
            if (jpeg != null && seq != lastSeq && (session?.bufferedAmount ?: 0) < 1024 * 1024) {
                lastSeq = seq
                val frame = ByteArray(jpeg.size + 1)
                frame[0] = 1
                System.arraycopy(jpeg, 0, frame, 1, jpeg.size)
                session?.sendBinary(frame)
            }
            Thread.sleep(120)
        }
    }

    private fun hostControl(json: JSONObject) {
        val allowed = Util.prefs(this).getBoolean("allowControl", false)
        val service = ControlAccessibilityService.instance
        if (!allowed || service == null) {
            session?.sendText(
                JSONObject().put("type", "error")
                    .put(
                        "message",
                        if (!allowed) "Host has remote control turned off."
                        else "Host has not enabled the ShareCast control accessibility service."
                    ).toString()
            )
            return
        }
        val x = json.optDouble("x", 0.0).toFloat()
        val y = json.optDouble("y", 0.0).toFloat()
        when (json.optString("action")) {
            "tap" -> service.tap(x, y)
            "longpress" -> service.tap(x, y, longPress = true)
            "swipe" -> service.swipe(
                x, y,
                json.optDouble("x2", 0.0).toFloat(),
                json.optDouble("y2", 0.0).toFloat(),
                json.optLong("duration", 300)
            )
            "back", "home", "recents" -> service.global(json.optString("action"))
        }
    }

    // ------------------------------------------------------------ guest download

    private fun openDownloadStream(name: String): OutputStream? {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/ShareCast")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                val stream = contentResolver.openOutputStream(uri)
                // Mark complete when the stream closes via a wrapper.
                object : OutputStream() {
                    override fun write(b: Int) { stream?.write(b) }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        stream?.write(b, off, len)
                    }
                    override fun close() {
                        stream?.close()
                        val done = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        contentResolver.update(uri, done, null, null)
                    }
                }
            } else {
                val dir = java.io.File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "ShareCast"
                )
                dir.mkdirs()
                java.io.FileOutputStream(java.io.File(dir, name))
            }
        } catch (e: Exception) {
            setStatus("Could not save download: ${e.message}")
            null
        }
    }
}
