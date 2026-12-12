package com.mhmdeve.fileserver

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

class ServerActivity : AppCompatActivity() {

    private lateinit var folderLabel: TextView
    private lateinit var nameInput: EditText
    private lateinit var passwordSwitch: Switch
    private lateinit var passwordInput: EditText
    private lateinit var portInput: EditText
    private lateinit var toggleButton: android.widget.Button
    private lateinit var statusLabel: TextView
    private lateinit var qrImage: ImageView
    private lateinit var addressRow: LinearLayout

    private var folderUri: Uri? = null
    private val handler = Handler(Looper.getMainLooper())

    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            folderUri = uri
            Util.prefs(this).edit().putString("folderUri", uri.toString()).apply()
            updateFolderLabel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Util.prefs(this)
        folderUri = prefs.getString("folderUri", null)?.let { Uri.parse(it) }

        val (scroll, root) = Ui.screen(this)
        root.addView(Ui.title(this, "🗄️ Create Server", 26f))
        root.addView(Ui.subtitle(this, "Pick a folder to share on this Wi-Fi network."))

        val card = Ui.card(this)
        card.addView(Ui.label(this, "SHARED FOLDER"))
        folderLabel = TextView(this).apply {
            textSize = 16f
            setTextColor(Ui.TEXT)
        }
        card.addView(folderLabel)
        card.addView(Ui.button(this, "Choose folder", Ui.CARD2).apply {
            setOnClickListener { pickFolder.launch(null) }
        })

        card.addView(Ui.label(this, "SERVER NAME"))
        nameInput = Ui.input(this, "e.g. Hamza's Phone")
        nameInput.setText(prefs.getString("serverName", Build.MODEL ?: "My Phone"))
        card.addView(nameInput)

        val pwRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(this@ServerActivity, 16), 0, Ui.dp(this@ServerActivity, 6))
        }
        pwRow.addView(TextView(this).apply {
            text = "Require password"
            textSize = 15f
            setTextColor(Ui.TEXT)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        passwordSwitch = Switch(this).apply {
            isChecked = prefs.getBoolean("passwordEnabled", false)
        }
        pwRow.addView(passwordSwitch)
        card.addView(pwRow)

        passwordInput = Ui.input(this, "Password", password = true)
        passwordInput.setText(prefs.getString("password", ""))
        passwordInput.visibility = if (passwordSwitch.isChecked) View.VISIBLE else View.GONE
        card.addView(passwordInput)
        passwordSwitch.setOnCheckedChangeListener { _, checked ->
            passwordInput.visibility = if (checked) View.VISIBLE else View.GONE
        }

        card.addView(Ui.label(this, "PORT"))
        portInput = Ui.input(this, "8080", number = true)
        portInput.setText(prefs.getInt("port", 8080).toString())
        card.addView(portInput)

        toggleButton = Ui.button(this, "▶  Start Server", Ui.GREEN)
        toggleButton.setOnClickListener { onToggle() }
        card.addView(toggleButton)
        root.addView(card)

        statusLabel = Ui.status(this)
        root.addView(statusLabel)

        qrImage = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@ServerActivity, 220), Ui.dp(this@ServerActivity, 220))
                .apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = Ui.dp(this@ServerActivity, 16)
                }
            visibility = View.GONE
            setBackgroundColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
        }
        root.addView(qrImage)

        addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        addressRow.addView(Ui.smallButton(this, "Copy address").apply {
            setOnClickListener { copyAddress() }
        })
        addressRow.addView(Ui.smallButton(this, "Share address").apply {
            setOnClickListener { shareAddress() }
        })
        root.addView(addressRow)

        setContentView(scroll)
        updateFolderLabel()
        refreshState()
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    private fun updateFolderLabel() {
        val uri = folderUri
        folderLabel.text = if (uri == null) {
            "No folder selected yet"
        } else {
            val name = try {
                DocumentFile.fromTreeUri(this, uri)?.name
            } catch (_: Exception) {
                null
            }
            "📁 ${name ?: uri.lastPathSegment ?: "Selected folder"}"
        }
    }

    private fun onToggle() {
        if (ServerService.State.isRunning) {
            ServerService.stop(this)
            handler.postDelayed({ refreshState() }, 400)
            return
        }

        val uri = folderUri
        if (uri == null) {
            Toast.makeText(this, "Choose a folder to share first", Toast.LENGTH_LONG).show()
            pickFolder.launch(null)
            return
        }
        val name = nameInput.text.toString().trim().ifEmpty { "File Server" }
        val password = if (passwordSwitch.isChecked) passwordInput.text.toString() else ""
        if (passwordSwitch.isChecked && password.isEmpty()) {
            Toast.makeText(this, "Enter a password, or turn the password off", Toast.LENGTH_LONG).show()
            return
        }
        val port = portInput.text.toString().toIntOrNull() ?: 8080
        if (port !in 1024..65535) {
            Toast.makeText(this, "Port must be between 1024 and 65535", Toast.LENGTH_LONG).show()
            return
        }
        if (Util.localIpAddresses().isEmpty()) {
            Toast.makeText(
                this,
                "No Wi-Fi connection found. Connect to Wi-Fi or turn on hotspot first.",
                Toast.LENGTH_LONG
            ).show()
        }

        Util.prefs(this).edit()
            .putString("serverName", name)
            .putBoolean("passwordEnabled", passwordSwitch.isChecked)
            .putString("password", passwordInput.text.toString())
            .putInt("port", port)
            .apply()

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }

        ServerService.start(this, uri, name, password, port)
        statusLabel.text = "Starting…"
        handler.postDelayed({ refreshState() }, 700)
    }

    private fun currentAddress(): String? {
        val ips = Util.localIpAddresses()
        if (ips.isEmpty()) return null
        return "http://${ips[0]}:${ServerService.State.port}"
    }

    private fun refreshState() {
        val state = ServerService.State
        if (state.isRunning) {
            toggleButton.text = "⏹  Stop Server"
            toggleButton.background = Ui.rounded(Ui.RED, 12, this)
            val ips = Util.localIpAddresses()
            val lines = StringBuilder()
            lines.append("● Server is running")
            if (state.passwordRequired) lines.append(" (password protected)")
            lines.append("\n\nOthers on this Wi-Fi can join at:")
            if (ips.isEmpty()) {
                lines.append("\n(no Wi-Fi IP found — connect to Wi-Fi)")
            } else {
                ips.forEach { lines.append("\nhttp://$it:${state.port}") }
            }
            lines.append("\n\nIn the app: Join Server → pick “${state.serverName}”, ")
            lines.append("or type the address. The address also works in any browser.")
            statusLabel.text = lines.toString()
            statusLabel.setTextColor(Ui.TEXT)

            val address = currentAddress()
            if (address != null) {
                qrImage.setImageBitmap(qrBitmap(address))
                qrImage.visibility = View.VISIBLE
                addressRow.visibility = View.VISIBLE
            }
        } else {
            toggleButton.text = "▶  Start Server"
            toggleButton.background = Ui.rounded(Ui.GREEN, 12, this)
            qrImage.visibility = View.GONE
            addressRow.visibility = View.GONE
            val error = state.error
            statusLabel.text = error ?: "Server is stopped."
            statusLabel.setTextColor(if (error != null) Ui.RED else Ui.MUTED)
        }
    }

    private fun copyAddress() {
        val address = currentAddress() ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("server address", address))
        Toast.makeText(this, "Copied $address", Toast.LENGTH_SHORT).show()
    }

    private fun shareAddress() {
        val address = currentAddress() ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Join my WiFi File Share server: $address")
        }
        startActivity(Intent.createChooser(intent, "Share server address"))
    }

    private fun qrBitmap(content: String): Bitmap? {
        return try {
            val size = 512
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bitmap
        } catch (_: Exception) {
            null
        }
    }
}
