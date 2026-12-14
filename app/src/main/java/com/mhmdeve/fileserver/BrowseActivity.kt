package com.mhmdeve.fileserver

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class BrowseActivity : AppCompatActivity() {

    private lateinit var base: String
    private lateinit var password: String
    private lateinit var serverName: String

    private var currentPath: String = ""
    private var allFiles: List<RemoteFile> = emptyList()
    private var shownFiles: List<RemoteFile> = emptyList()

    private lateinit var pathLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: FileAdapter
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Connections.active = ActiveConnection(
            intent.getStringExtra(EXTRA_NAME) ?: "Server",
            intent.getStringExtra(EXTRA_BASE) ?: "",
            intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        )
        base = intent.getStringExtra(EXTRA_BASE) ?: ""
        password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""
        serverName = intent.getStringExtra(EXTRA_NAME) ?: "Files"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        Ui.applyInsets(root)

        val toolbar = Ui.toolbar(this, serverName) {
            onBackPressedDispatcher.onBackPressed()
        }
        toolbar.menu.add(0, 1, 0, "Mirror screen")
            .setIcon(R.drawable.ic_screen_share)
            .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
        toolbar.menu.add(0, 2, 0, "Refresh")
            .setIcon(R.drawable.ic_refresh)
            .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
        toolbar.menu.findItem(1).icon?.setTint(Ui.TEXT)
        toolbar.menu.findItem(2).icon?.setTint(Ui.TEXT)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    startActivity(
                        Intent(this, MirrorActivity::class.java)
                            .putExtra(MirrorActivity.EXTRA_BASE, base)
                            .putExtra(MirrorActivity.EXTRA_PASSWORD, password)
                            .putExtra(MirrorActivity.EXTRA_NAME, serverName)
                    )
                    true
                }
                2 -> {
                    load(currentPath)
                    true
                }
                else -> false
            }
        }
        root.addView(toolbar)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                Ui.dp(this@BrowseActivity, 16), 0,
                Ui.dp(this@BrowseActivity, 16), Ui.dp(this@BrowseActivity, 12)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(content)

        pathLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Ui.MUTED)
            setPadding(0, Ui.dp(this@BrowseActivity, 4), 0, Ui.dp(this@BrowseActivity, 10))
        }
        content.addView(pathLabel)

        val search = Ui.input(this, "Filter this folder")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = applyFilter(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        content.addView(search)

        statusLabel = Ui.status(this, "Loading…")
        content.addView(statusLabel)

        adapter = FileAdapter()
        listView = ListView(this).apply {
            adapter = this@BrowseActivity.adapter
            divider = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            dividerHeight = Ui.dp(this@BrowseActivity, 8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = Ui.dp(this@BrowseActivity, 10) }
            setOnItemClickListener { _, _, position, _ ->
                shownFiles.getOrNull(position)?.let { open(it) }
            }
            setOnItemLongClickListener { _, _, position, _ ->
                val file = shownFiles.getOrNull(position)
                if (file != null && !file.isDir) {
                    showFileOptions(file)
                    true
                } else {
                    false
                }
            }
        }
        content.addView(listView)

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPath.isNotEmpty()) {
                    load(currentPath.substringBeforeLast('/', ""))
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        load("")
    }

    private fun load(path: String) {
        currentPath = path
        pathLabel.text = if (path.isEmpty()) "Home" else "Home / ${path.replace("/", " / ")}"
        statusLabel.text = "Loading…"
        executor.execute {
            try {
                val files = ApiClient.list(base, password, path)
                runOnUiThread {
                    allFiles = files
                    applyFilter("")
                    statusLabel.text = when {
                        files.isEmpty() -> "This folder is empty."
                        else -> "${files.count { it.isDir }} folders · ${files.count { !it.isDir }} files" +
                            "  —  tap a video to play"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusLabel.text = "Could not load this folder: ${e.message}"
                }
            }
        }
    }

    private fun applyFilter(query: String) {
        shownFiles = if (query.isBlank()) {
            allFiles
        } else {
            allFiles.filter { it.name.contains(query, ignoreCase = true) }
        }
        adapter.notifyDataSetChanged()
    }

    private fun open(file: RemoteFile) {
        when {
            file.isDir -> load(file.path)
            Util.isVideo(file.name) || Util.isAudio(file.name) -> play(file)
            else -> showFileOptions(file)
        }
    }

    private fun play(file: RemoteFile) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_URL, ApiClient.fileUrl(base, file.path))
                .putExtra(PlayerActivity.EXTRA_BASE, base)
                .putExtra(PlayerActivity.EXTRA_PATH, file.path)
                .putExtra(PlayerActivity.EXTRA_PASSWORD, password)
                .putExtra(PlayerActivity.EXTRA_TITLE, file.name)
                .putExtra(PlayerActivity.EXTRA_SIZE, file.size)
        )
    }

    private fun showFileOptions(file: RemoteFile) {
        val options = mutableListOf<String>()
        if (Util.isVideo(file.name) || Util.isAudio(file.name)) {
            options.add("Play")
            options.add("Open in another player")
        }
        options.add("Download (${Util.formatSize(file.size)})")
        AlertDialog.Builder(this)
            .setTitle(file.name)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Play" -> play(file)
                    "Open in another player" -> ExternalPlayer.open(
                        this, ApiClient.fileUrl(base, file.path), password, file.name
                    )
                    else -> ApiClient.download(this, base, password, file)
                }
            }
            .show()
    }

    private inner class FileAdapter : BaseAdapter() {
        override fun getCount(): Int = shownFiles.size
        override fun getItem(position: Int): RemoteFile = shownFiles[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val file = shownFiles[position]
            val row = LinearLayout(this@BrowseActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.parseColor("#2238BDF8")
                    ),
                    Ui.rounded(Ui.CARD, 24, this@BrowseActivity),
                    Ui.rounded(Ui.CARD, 24, this@BrowseActivity)
                )
                setPadding(
                    Ui.dp(this@BrowseActivity, 14), Ui.dp(this@BrowseActivity, 12),
                    Ui.dp(this@BrowseActivity, 8), Ui.dp(this@BrowseActivity, 12)
                )
                layoutParams = android.widget.AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            row.addView(
                Ui.iconBadge(
                    this@BrowseActivity,
                    Util.iconResFor(file),
                    tint = when {
                        file.isDir -> Ui.AMBER
                        Util.isVideo(file.name) -> Ui.VIOLET
                        Util.isAudio(file.name) -> Ui.TEAL
                        Util.isImage(file.name) -> Ui.ACCENT
                        else -> Ui.MUTED
                    },
                    container = Ui.CARD2
                )
            )
            val texts = LinearLayout(this@BrowseActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this@BrowseActivity).apply {
                text = file.name
                textSize = 16f
                setTextColor(Ui.TEXT)
                maxLines = 2
            })
            texts.addView(TextView(this@BrowseActivity).apply {
                text = if (file.isDir) "Folder" else Util.formatSize(file.size) +
                    if (Util.isVideo(file.name)) " · tap to play" else ""
                textSize = 13f
                setTextColor(Ui.MUTED)
            })
            row.addView(texts)
            if (!file.isDir) {
                row.addView(Ui.icon(this@BrowseActivity, R.drawable.ic_download, Ui.ACCENT).apply {
                    val pad = Ui.dp(this@BrowseActivity, 10)
                    setPadding(pad, pad, pad, pad)
                    layoutParams = LinearLayout.LayoutParams(
                        Ui.dp(this@BrowseActivity, 44), Ui.dp(this@BrowseActivity, 44)
                    )
                    setOnClickListener {
                        ApiClient.download(this@BrowseActivity, base, password, file)
                    }
                })
            } else {
                row.addView(
                    Ui.icon(this@BrowseActivity, R.drawable.ic_chevron_right, Ui.MUTED)
                )
            }
            return row
        }
    }

    companion object {
        const val EXTRA_BASE = "base"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_NAME = "name"
    }
}
